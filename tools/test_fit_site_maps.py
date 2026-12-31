"""Checks for the separate v3.3 map-site export."""
import json
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
import zlib

import fit_site_maps as site
import map_compression as mc
from test_compact_pack import region, sprite
from test_map_compression import header, processor, tiles


class SiteMapTest(unittest.TestCase):
    def test_json_strings_order_and_cache_identity(self):
        text = br'{ "z": "a \" b \\ c \t", "a": [1.0, 2e-6] }'
        expected = br'{"z":"a \" b \\ c \t","a":[1.0,2e-6]}'
        old = (3, f"generated/block_{site.digest(text)}/sprite.png")
        new = (3, f"generated/block_{site.digest(expected)}/sprite.png")
        entries = {old: (None, b"image"), (1, "a.json"): (1, text), (0, "cp.json"): (None, text)}
        result = site.shrink_json(entries)
        self.assertEqual(list(result), [new, (1, "a.json"), (0, "cp.json")])
        self.assertEqual(result[1, "a.json"], (1, expected))
        self.assertEqual(result[0, "cp.json"], (None, text))
        with self.assertRaisesRegex(ValueError, "unmatched"):
            site.shrink_json({old: entries[old]})
        with self.assertRaises(ValueError):
            site.shrink_json({(1, "a.json"): (1, b'{"a":1,"a":2}')})

    def test_shared_png_and_duplicate_names(self):
        colors = [(22, 23, 24, 0), (12, 22, 32, 128), (55, 56, 57, 255)]
        a = sprite(colors, (29, 30))
        b = sprite(colors[::-1], (29, 30))
        single = (2, "bundle.properties")
        entries = {(3, "base/x.png"): (None, b), single: (None, b"text"),
                   (3, "x.png"): (None, a), (3, "x-full.png"): (None, a)}
        result = site.share_images(entries)
        self.assertEqual(list(result)[1], single)
        self.assertEqual([k for k in result if k[1].endswith("x.png")],
                         [(3, "base/x.png"), (3, "x.png")])
        self.assertEqual(result.keys(), entries.keys())
        for key in entries:
            if key != single:
                self.assertEqual(site.png.rgba(result[key][1]).tobytes(),
                                 site.png.rgba(entries[key][1]).tobytes())

    def test_audio_precedence_and_unrecognized_recording(self):
        entries = {(4, "a/loop.ogg"): (None, b"x" * 600),
                   (4, "b/loop.ogg"): (None, b"a" * 400), site.BOOM: (None, b"other")}
        result = site.group_audio(entries)
        self.assertEqual(entries, result)
        self.assertEqual([k for k in result if k != site.BOOM], list(entries)[:2])
        with self.assertRaisesRegex(ValueError, "recording"):
            site.tutorial_audio(entries)

    def test_short_programs_are_reversible(self):
        head = header(b"air", b"world-processor")
        shared = b"".join(f"set v{i} {i*i}\n".encode() for i in range(32))
        body = tiles(*(processor(1, f"set number {i}\n".encode() + shared, i) for i in range(60)))
        original = head + body + region(b"markers")
        updated = site.repack_programs(original)
        self.assertLess(len(zlib.compress(updated, 9)), len(zlib.compress(original, 9)))
        start = len(head) + 4
        size, = struct.unpack_from(">I", updated, start - 4)
        data = updated[start:start + size]
        old = list(mc._programs(body[4:], 1))
        new = list(mc._programs(data, 1))
        self.assertEqual([p.plain for p in old], [p.plain for p in new])
        self.assertEqual(mc._rewrite(data, new, [body[p.offset + 8:p.end + 4] for p in old]), body[4:])

    def test_maps_only_hash_check(self):
        with TemporaryDirectory() as root:
            folder = Path(root)
            key = "Maps/a.msav"
            path = folder / "Publish" / key
            path.parent.mkdir(parents=True)
            path.write_bytes(b"sample")
            meta = site.variants.fingerprint(path)
            report = {key: dict(mode="Lite", source=meta, output=meta, oblivion24k=False)}
            (folder / "fit.json").write_text(json.dumps(report), encoding="utf-8")
            manifest = {"files": {key: {"publish": None, "Lite": meta}}}
            with patch.object(site.variants, "verify", return_value=manifest):
                self.assertTrue(site.check(None, folder))
                path.write_bytes(b"change")
                with self.assertRaisesRegex(ValueError, "changed"):
                    site.check(None, folder)

    def test_export_and_recheck_blocked_batch(self):
        # Large but valid whitespace is removed without touching a string value.
        data = b'{"a":' + b" \t\n\r" * 205000 + b'"x y"}'
        entries = {(1, "a.json"): (1, data)}
        tail = header(b"air") + tiles(b"\0\0\0\0") + region(b"") * 3
        raw = site.assemble.HEADER + region(struct.pack(">H", 0)) + region(site.assemble._encode(entries)) + tail
        key = "Maps/example.msav"
        with TemporaryDirectory() as root:
            batch, output = Path(root) / "batch", Path(root) / "output"
            for mode in ("Full", *site.variants.VARIANTS, "Publish"):
                d = batch / mode
                d.mkdir(parents=True)
                (d / site.variants.STANDARD).write_bytes(b"sample")
                if mode != "Publish":
                    (d / "Maps").mkdir()
                    (d / key).write_bytes(zlib.compress(raw, 0))
            manifest = site.variants.describe(batch / "Full", batch)
            (batch / site.variants.MANIFEST).write_text(json.dumps(manifest), encoding="utf-8")
            site.export(batch, output, False, 1)
            self.assertTrue(site.check(batch, output))
            result, i, j = site.assemble._read_map((output / "Publish" / key).read_bytes())
            self.assertEqual(result[j:], tail)
            self.assertEqual(site.assemble._entries(result[i+4:j])[1, "a.json"][1], b'{"a":"x y"}')


if __name__ == "__main__":
    unittest.main()
