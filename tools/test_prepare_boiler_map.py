"""Run with python -m unittest discover -s tools -p test_prepare_boiler_map.py."""
import struct
import unittest
import zlib

from prepare_boiler_map import assemble, prepare


def region(data):
    return struct.pack(">I", len(data)) + data


def world(*records, kind=b"HeaterGenerator"):
    definition = b'{"type":"' + kind + b'"}'
    payload = assemble._encode({(1, "combustion-boiler.json"): (1, definition)})
    blocks = (b"air", b"world-processor", b"dp-combustion-boiler")
    header = b"\x01\x01\x00\x03" + b"".join(struct.pack(">H", len(n)) + n for n in blocks)
    tiles = struct.pack(">HHHHB", len(records), 1, 0, 0, len(records) - 1)
    tiles += b"".join(struct.pack(">HBB", block, 1, 1) + region(data) for block, data in records)
    sections = (b"meta", payload, header, tiles, b"entities", b"markers", b"custom")
    return zlib.compress(assemble.HEADER + b"".join(map(region, sections)))


class BoilerMapTests(unittest.TestCase):
    legacy = bytes.fromhex("00432000008001030109") + bytes(16)

    def test_only_empty_boiler_revision_changes(self):
        for rotation in range(4):
            old = self.legacy[:5] + bytes([128 + rotation]) + self.legacy[6:]
            new = b"\x01" + old[1:]
            source = world((1, old), (2, old), (2, new), (1, old))
            expected = world((1, old), (2, new), (2, new), (1, old))
            result = prepare(source)
            self.assertEqual(zlib.decompress(result), zlib.decompress(expected))
            self.assertEqual(prepare(result), result)

    def test_untouched_when_not_placed(self):
        source = world((1, self.legacy))
        self.assertEqual(prepare(source), source)

    def test_refuse_unconverted_dp_or_unknown_records(self):
        with self.assertRaisesRegex(ValueError, "HeaterGenerator"):
            prepare(world((2, self.legacy), kind=b"HeatProducer"))
        for unsafe in (self.legacy[:-1], self.legacy[:-4] + struct.pack(">f", 6),
                       self.legacy[:11] + b"\x01" + self.legacy[12:], b"\x02" + self.legacy[1:]):
            with self.assertRaisesRegex(ValueError, "Unsupported boiler"):
                prepare(world((2, self.legacy), (2, unsafe)))
