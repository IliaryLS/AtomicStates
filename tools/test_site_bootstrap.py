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

    def test_mechanical_revision(self):
        names = [b"air", b"dirt-wall", b"world-processor", b"dp-peregrine",
                 b"dp-emagnetic-concentrator", b"water-extractor", b"power-node",
                 b"power-source", b"scatter", b"phase-wall"]
        header = struct.pack(">BBH", 1, 1, len(names)) + b"".join(
            struct.pack(">H", len(name)) + name for name in names)
        total = 970 * 67
        floors = struct.pack(">HH", 970, 67) + b"".join(
            struct.pack(">HHB", 0, 0, min(256, total-i)-1) for i in range(0, total, 256))
        cells = [maps.run(0, 1)] * total

        def put(x, y, kind, data):
            cells[y * 970 + x] = struct.pack(">HBB", kind, 1, 1) + maps.sized(data)

        cells[:18] = [site.processor(2, ["stop"])] * 18
        cells[8 * 970 + 25] = site.processor(2, ["stop"])
        launch = [f"setblock block @dp-peregrine {x} 40 2 0" for x in range(100, 190, 10)]
        cells[9 * 970 + 23] = site.processor(2, site.BOOT_PREFIX + launch + site.BOOT_SUFFIX)
        for x, y, block in [(22, 9, 1), (23, 8, 1), (23, 10, 1), (897, 8, 9), (837, 60, 8),
                            (344, 52, 6), (353, 45, 6)]:
            cells[y * 970 + x] = maps.run(block, 1)
        for x in range(351, 354):
            for y in range(40, 43):
                cells[y * 970 + x] = struct.pack(">HBB", 4, 1, 0)
        put(352, 41, 4, struct.pack(">BfBBBBB", 0, 360, 128, 2, 3, 1, 15) + bytes(24))
        for x, y, kind in [(907, 8, 7), (847, 60, 6)]:
            put(x, y, kind, bytes(6) + struct.pack(">BBBBH", 2, 3, 1, 10, 4) + bytes(22))
        for i in range(135):
            put(50 + 3*i, 4, 5, bytes(6) + bytes([2, 3, i < 13, 14]) + bytes(8))
        for x, y, a, b in [(912, 10, 897, 8), (849, 55, 837, 60)]:
            put(x, y, 5, bytes(6) + struct.pack(">BBBBHhh", 2, 3, 0, 14, 1, a, b))
        edited = floors + b"".join(cells)
        result, point, counts = site.revise_mechanical(edited, header)
        self.assertEqual((point, counts), ((23, 9), (20, 9, 0)))
        anchors = {(i % 970, i // 970): (block, result[pos+4:end])
                   for i, block, _, end, pos in mc._block_runs(result) if pos is not None}
        self.assertEqual(sum(kind == 5 and data[8] == 1 for kind, data in anchors.values()), 137)
        self.assertNotIn((352, 41), anchors)
        for pump, supply in [((912, 10), (907, 8)), ((849, 55), (847, 60))]:
            self.assertEqual(struct.unpack_from(">Hhh", anchors[pump][1], 10), (1, *supply))
            self.assertEqual(struct.unpack_from(">hh", anchors[supply][1], 28), pump)
        code = maps.script(list(mc._programs(result, 2))[-1])
        self.assertEqual(code.count(b"setblock block @dp-peregrine "), 9)
        self.assertEqual(code.count(b"setblock block @dp-emagnetic-concentrator 352 41 2 0"), 1)
        with self.assertRaises(ValueError):
            site.revise_mechanical(result, header)
        cells[51 * 970 + 344] = maps.run(1, 1)
        with self.assertRaisesRegex(ValueError, "staging"):
            site.revise_mechanical(floors + b"".join(cells), header)
