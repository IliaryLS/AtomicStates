"""Run with python -m unittest discover -s tools -p test_compact_pack.py."""
from io import BytesIO
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile
import zlib

from PIL import Image

from compact_pack import assemble, build, compact_png


def sprite(colors, size=(121, 71)):
    img = Image.new("RGBA", size)
    img.putdata((colors * (size[0] * size[1] // len(colors) + 1))[:size[0] * size[1]])
    buf = BytesIO()
    img.save(buf, format="PNG", compress_level=0)
    return buf.getvalue()


def region(data):
    return struct.pack(">I", len(data)) + data


def fixture(entries):
    raw = assemble.HEADER + region(b"metadata") + region(assemble._encode(entries))
    return zlib.compress(raw + b"".join(region(bytes([i]) * 20) for i in range(5)))


class CompactTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.pack = self.root / "main.zip"
        self.png = sprite([(12, 21, 34, 0), (71, 53, 67, 0), (12, 21, 34, 96), (12, 21, 34, 255)])
        with ZipFile(self.pack, "w") as z:
            for name in sorted(assemble.source.REQUIRED):
                z.writestr(name, b'{ "value": 1 }')
            z.writestr("sprites/example.png", self.png)
        self.dest = self.root / "compact"

    def test_indexed_exact_rgba_odd_width(self):
        result = compact_png(self.png)
        self.assertEqual(result[24:26], b"\x08\x03")
        self.assertLess(len(result), len(self.png))
        self.assertEqual(compact_png(result), result)
        self.assertEqual(Image.open(BytesIO(result)).convert("RGBA").tobytes(),
                         Image.open(BytesIO(self.png)).tobytes())

    def test_large_palette_keeps_all_colors(self):
        original = sprite([(i % 256, i // 256, 0, 123) for i in range(257)])
        result = compact_png(original)
        self.assertEqual(result[24:26], b"\x08\x06")
        self.assertEqual(Image.open(BytesIO(result)).tobytes(), Image.open(BytesIO(original)).tobytes())

    def test_zip_and_mixed_map(self):
        other = sprite([(7, 8, 9, 90)])
        entries = {
            (0, "extension.json"): (None, b"custom patch"),
            (3, "example.png"): (None, self.png),
            (3, "other.png"): (None, self.png),
            (1, "bulbil.json"): (6, b'{ "lifetime": 1795 }'),
        }
        path = self.root / "mixed.msav"
        path.write_bytes(fixture(entries))
        before = self.pack.read_bytes()
        self.assertEqual(len(list(build([path, self.pack], self.dest))), 2)
        self.assertEqual(before, self.pack.read_bytes())
        assets = assemble._pack(self.dest / self.pack.name)
        for key, value in assemble._pack(self.pack).items():
            if key[0] != 3:
                self.assertEqual(assets[key], value)
        raw, start, end = assemble._read_map((self.dest / path.name).read_bytes())
        old, i, t = assemble._read_map(path.read_bytes())
        self.assertEqual((raw[:start], raw[end:]), (old[:i], old[t:]))
        entries[3, "example.png"] = assets[3, "example.png"]
        self.assertEqual(assemble._entries(raw[start + 4:end]), entries)
        self.assertNotEqual(entries[3, "example.png"][1], self.png)
        path.write_bytes(fixture({(3, "example.png"): (None, other)}))
        with self.assertRaisesRegex(ValueError, "no sprites match"):
            list(build([self.pack, path], self.root / "unmatched"))

    def test_refuse_overwrite_and_missing_pack(self):
        with self.assertRaises(FileExistsError):
            list(build([self.pack], self.root))
        with self.assertRaises(ValueError):
            list(build([self.pack, self.pack], self.dest))
        with self.assertRaises(ValueError):
            list(build([self.root / "map.msav"], self.dest))
        self.assertFalse(self.dest.exists())
