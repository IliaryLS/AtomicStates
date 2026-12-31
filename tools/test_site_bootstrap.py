"""Regression tests for the two #293 layouts, without server access."""
from pathlib import Path
import struct
import unittest

import map_compression as mc
import site_bootstrap as site
import update_mcv_maps as maps


class SiteTests(unittest.TestCase):
    def test_first_strike(self):
        source = next((Path(__file__).resolve().parents[1] / "maps").glob("*重置版*.msav"))
        _, tiles, _, header = maps.parts(source)
        result, point, counts = site.convert(tiles, header)
        self.assertEqual((point, counts), ((374, 2), (28, 23, 150)))
        names = maps.block_names(header)
        wp = names.index(b"world-processor")
        programs = list(mc._programs(result, wp))
        self.assertEqual(len(programs), 29)
        floors, blocks = maps.locations(result, [point, (311, 68), (402, 179)])
        self.assertEqual(names[floors[402, 179][1]], b"air")
        self.assertEqual(names[blocks[311, 68][0]], b"air")
        boot = next(p for p in programs if p.start == blocks[point][2] + 4)
        code = maps.script(boot).splitlines()
        self.assertEqual(sum(s.startswith(b"setblock block ") for s in code), 23)
        self.assertEqual(sum(s.startswith(b"setblock ore ") for s in code), 150)
        self.assertIn(b"setblock block @dp-peregrine 311 68 227 0", code)
        self.assertEqual(maps.links(boot), [])
        with self.assertRaises(ValueError):
            site.convert(result, header)

    def test_mechanical_room(self):
        # The A map is server-owned. Model the wall run, controller, HUD and
        # staging tile here without bundling the server map or its CP.
        names = [b"air", b"dirt-wall", b"world-processor", b"dp-peregrine"]
        header = struct.pack(">BBH", 1, 1, len(names)) + b"".join(
            struct.pack(">H", len(name)) + name for name in names)
        saved = struct.pack(">HH", 970, 67)
        total = 970 * 67
        saved += b"".join(struct.pack(">HHB", 0, 0, min(256, total - i) - 1)
                          for i in range(0, total, 256))
        air = maps.run(0, 1)
        cells = [air] * total
        wp = site.processor(2, ["stop"])
        cells[:16] = [wp] * 16
        for y in range(8, 11):
            cells[y * 970 + 22:y * 970 + 24] = [maps.run(1, 2), b""]
        for x, y in ((25, 8), (24, 9), (27, 10)):
            cells[y * 970 + x] = wp
        for x in range(100, 190, 10):
            for dx in range(-1, 3):
                for dy in range(-1, 3):
                    cells[(40 + dy) * 970 + x + dx] = struct.pack(">HBB", 3, 1, 0)
            cells[40 * 970 + x] = struct.pack(">HBB", 3, 1, 1) + maps.sized(self.empty)
        data, point, counts = site.convert(saved + b"".join(cells), header)
        self.assertEqual((point, counts), ((23, 9), (19, 9, 0)))
        points = [(22, 9), point, (24, 9), (27, 8), (100, 40)]
        _, blocks = maps.locations(data, points)
        self.assertEqual([blocks[p][0] for p in points], [1, 2, 2, 0, 0])
        added = next(p for p in mc._programs(data, 2) if p.start == blocks[point][2] + 4)
        self.assertIn(b"setblock block @dp-peregrine 100 40 2 2", maps.script(added))
        cells[8 * 970 + 27] = wp
        with self.assertRaisesRegex(ValueError, "27, 8"):
            site.convert(saved + b"".join(cells), header)

    empty = struct.pack(">BfBBBBB", 2, 3820, 130, 2, 3, 1, 13) + bytes(10) + struct.pack(">fB", 180, 0)

    def test_loaded_launcher_rejected(self):
        self.assertEqual(site.turret(self.empty), (2, 2))
        with self.assertRaises(ValueError):
            site.turret(self.empty[:-1] + b"\1")
