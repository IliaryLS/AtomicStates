"""Regression checks for overwriting the long-range fleet with stock DP files."""
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
import zlib

import pack_variants
import tide_profiles as fleet
from atomic_dp import assemble
from tide_duel import sprite_key


class FleetTest(unittest.TestCase):
    def test_each_shipped_profile(self):
        for role in set(fleet.PROFILES.values()):
            with self.subTest(role=role):
                path = fleet.ROOT / "maps" / role
                raw, first, _ = assemble._read_map(path.read_bytes())
                self.assertEqual(fleet.profile(raw[:first]), role)
                self.assertEqual(fleet.process(path), path.read_bytes())

    def test_overwritten_fleet_blocks_pack_and_repairs_only_known_definitions(self):
        source = fleet.ROOT / "maps" / fleet.WOWS
        raw, first, last = assemble._read_map(source.read_bytes())
        entries = assemble._entries(raw[first + 4:last])
        key = (1, "apex.json")
        old = sprite_key(entries[key][1])

        def replace_apex(data):
            replaced = {}
            for (kind, name), entry in entries.items():
                if kind == 3:
                    name = name.replace(old, sprite_key(data))
                if (kind, name) == key:
                    entry = entry[0], data
                replaced[kind, name] = entry
            region = assemble._encode(replaced)
            return zlib.compress(raw[:first] + struct.pack(">I", len(region)) + region + raw[last:])

        with TemporaryDirectory() as tmp:
            batch = Path(tmp)
            renamed = batch / "Full/Maps/renamed.msav"
            renamed.parent.mkdir(parents=True)
            (batch / "Full" / pack_variants.STANDARD).touch()
            renamed.write_bytes(replace_apex((fleet.ROOT / "assets/content/units/apex.json").read_bytes()))
            with self.assertRaisesRegex(ValueError, "mismatched fleet definition apex"):
                pack_variants.build_batch(batch)
            self.assertFalse((batch / "Publish").exists())
            self.assertEqual(zlib.decompress(fleet.process(renamed, restore=True)), raw)
            renamed.write_bytes(replace_apex(b'{"local":true}'))
            with self.assertRaisesRegex(ValueError, "mismatched fleet definition apex"):
                fleet.process(renamed, restore=True)

    def test_incomplete_sprite_set_rejected(self):
        raw, first, last = assemble._read_map((fleet.ROOT / "maps" / fleet.STRAIT).read_bytes())
        entries = assemble._entries(raw[first + 4:last])
        name = sprite_key(entries[1, "flux.json"][1])
        del entries[3, f"generated/{name}/flux.png"]
        with self.assertRaisesRegex(ValueError, "missing generated sprite for flux"):
            fleet.check_fleet(fleet.STRAIT, entries)
