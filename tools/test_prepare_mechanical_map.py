"""Run with python -m unittest discover -s tools -p test_prepare_mechanical_map.py."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
import zlib

from prepare_mechanical_map import BODY, EXTENSION, NAME, PATCH, remove_patch


def chunk(data, size=4):
    return len(data).to_bytes(size, "big") + data


def entry(path, data, kind=0):
    return bytes([kind]) + chunk(path, 2) + b"\x01" + chunk(data)


TARGET = entry(PATCH, BODY)
CP = entry(EXTENSION, '{"name":"原子物态原版扩展CP"}'.encode())
IMAGE = entry(b"beam-node.png", b"instantDeconstruct", 3)


def fixture(*assets, name=NAME):
    tags = [(b"name", name.encode()), (b"width", b"970"), (b"height", b"67")]
    meta = b"\0\3" + b"".join(chunk(k, 2) + chunk(v, 2) for k, v in tags)
    dp = b"\0\0\0\2" + len(assets).to_bytes(4, "big") + b"".join(assets)
    rest = b"".join(map(chunk, (b"content", b"world", b"entities", b"markers", b"private")))
    return zlib.compress(b"MSAV\0\0\0\r" + chunk(meta) + chunk(dp) + rest)


class MechanicalMapTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.source = Path(tmp.name) / f"A-[red]{NAME}.msav"

    def test_only_target_removed_and_second_pass_keeps_hash(self):
        original = fixture(CP, TARGET, IMAGE)
        self.source.write_bytes(original)
        output = remove_patch(self.source)
        self.assertEqual(zlib.decompress(output), zlib.decompress(fixture(CP, IMAGE)))
        self.assertEqual(self.source.read_bytes(), original)
        self.source.write_bytes(output)
        self.assertEqual(remove_patch(self.source), output)

    def test_reject_other_maps(self):
        for prefix in ("P-", "C-", ""):
            path = self.source.with_name(f"{prefix}{NAME}.msav")
            path.write_bytes(fixture(TARGET, CP))
            with self.assertRaises(ValueError):
                remove_patch(path)

    def test_reject_ambiguous_or_altered_input(self):
        for data in (fixture(TARGET), fixture(TARGET, CP, name="Other"),
                     fixture(CP, TARGET, TARGET), fixture(CP, entry(PATCH, BODY + b" ")),
                     fixture(CP, entry(b"renamed.json", BODY)), fixture(CP, TARGET)[:-2]):
            self.source.write_bytes(data)
            with self.assertRaises(ValueError):
                remove_patch(self.source)


if __name__ == "__main__":
    unittest.main()
