"""Offline MSAV compatibility tests. No server or external map is required."""
import hashlib
import json
from pathlib import Path
import struct
import tempfile
import unittest
import zipfile
import zlib

if __package__:
    from . import assemble
else:
    import assemble


def _region(data):
    return struct.pack(">I", len(data)) + data


def _record(kind, name, value, ctype=None):
    name = name.encode()
    header = struct.pack(">BH", kind, len(name)) + name + b"\x01"
    if ctype is not None:
        header += struct.pack(">H", ctype)
    return header + _region(value)


def _payload(*records):
    return struct.pack(">II", 2, len(records)) + b"".join(records)


def _world(data):
    sections = [b"meta", data, b"content", b"map", b"entities", b"markers", b"custom"]
    return b"MSAV\x00\x00\x00\r" + b"".join(map(_region, sections))


BLOCK = "content/blocks/atomic-transmutator.json"
ITEM = "content/items/doralia.json"


class AssembleTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        root = Path(folder.name)
        self.world = root / "snapshot.msav"
        self.pack = root / "dp.zip"
        self.candidate = root / "candidate.msav"
        self.region = root / "patches.bin"

    def stage(self, raw, extra=None):
        self.world.write_bytes(zlib.compress(raw))
        with zipfile.ZipFile(self.pack, "w") as z:
            for name, data in {BLOCK: b"{}", ITEM: b"{}", **(extra or {})}.items():
                z.writestr(name, data)
        return assemble.prepare(self.world, self.pack, self.candidate, self.region)

    def test_plain_world_and_second_pass(self):
        before = _payload()
        result = self.stage(_world(before))
        after = _payload(_record(1, "doralia.json", b"{}", 0),
                         _record(1, "atomic-transmutator.json", b"{}", 1))
        self.assertEqual(result, dict(added=2, changed=0, kept=0, total=2,
                                      before=hashlib.sha256(before).hexdigest(),
                                      after=hashlib.sha256(after).hexdigest()))
        self.assertEqual(self.region.read_bytes(), after)
        self.assertEqual(zlib.decompress(self.candidate.read_bytes()), _world(after))
        self.assertEqual(zlib.decompress(self.world.read_bytes()), _world(before))
        again = self.stage(_world(after))
        self.assertEqual(again["before"], again["after"])
        self.assertEqual(again["kept"], 2)

    def test_preserves_map_resources_and_warns_about_capacity(self):
        extra = _record(2, "other.properties", b"map=local")
        def anchor(capacity):
            return json.dumps({"itemCapacity": capacity}).encode()

        before = _payload(extra, _record(1, "entangle-anchor.json", anchor(60), 1))
        result = self.stage(_world(before), {"content/blocks/entangle-anchor.json": anchor(20)})
        self.assertEqual((result["added"], result["changed"], result["kept"]), (2, 1, 1))
        self.assertIn("60", result["warning"])
        self.assertIn("20", result["warning"])
        self.assertIn(extra, self.region.read_bytes())
        self.assertIn(_record(1, "entangle-anchor.json", anchor(20), 1), self.region.read_bytes())

    def test_rejects_variant_and_unsafe_changes_before_writing(self):
        item = _record(1, "doralia.json", b"{}", 0)
        for before in [_payload(_record(0, "patch-private.json", b"{}")),
                       _payload(_record(1, "doralia.json", b"{}", 1)),
                       _payload(item, item), _payload(item)[:-1], _payload() + b"trailing",
                       struct.pack(">II", 3, 0), struct.pack(">II", 2, 1) + b"\x03\x00\x01a\x00" + bytes(32)]:
            with self.assertRaises(ValueError):
                self.stage(_world(before), {"patches/patch-incoming.json": b"{}"})
            self.assertFalse(self.candidate.exists())
            self.assertFalse(self.region.exists())

    def test_preserves_identical_generated_sprite_and_refuses_conflicts(self):
        old = (3, "generated/unit_OLD/therap.png")
        new = (3, "generated/unit_NEW/therap.png")
        image = (None, b"identical")
        combined, stats = assemble._merge({old: image}, {new: image})
        self.assertEqual(combined, {old: image})
        self.assertEqual(stats["added"], 0)
        with self.assertRaisesRegex(ValueError, "incompatible generated sprite"):
            assemble._merge({old: image}, {new: (None, b"different")})
        with self.assertRaisesRegex(ValueError, "ambiguous"):
            assemble._merge({old: image, new: image}, {})

    def test_rejects_corrupt_world_and_aliased_paths(self):
        raw = _world(_payload())
        for data in (b"not a save", raw[:-1], raw + b"trailing", raw.replace(b"\r", b"\x0c", 1)):
            with self.assertRaises(ValueError):
                self.stage(data)
        with self.assertRaisesRegex(ValueError, "distinct"):
            assemble.prepare(self.world, self.pack, self.world, self.region)


if __name__ == "__main__":
    unittest.main()
