"""Exercise production variants and the map-site selection boundary."""
from contextlib import redirect_stderr, redirect_stdout
from hashlib import sha256
from io import StringIO
import json
from pathlib import Path
import random
import struct
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
import wave
from zipfile import ZipFile

from compact_pack import assemble, rgba
import lite_audio
from lite_sprites import palette, pixels
import pack_variants as variants
from test_compact_pack import fixture, sprite


def many_colors():
    # Near-identical colors are separated by a contrasting gap.
    colors = [(i * 6, 0, 50, 255) for i in range(34)]
    colors += [(0, 0, 0, 0)] * 4 + [(2, 1, 50, 255)] + [(0, 0, 0, 0)] * 4
    return sprite(colors, (len(colors), 16))


class PaletteTest(unittest.TestCase):
    def test_preserve_alpha_edges_and_low_color_art(self):
        simple = rgba(sprite([(8, 2, 1, 255), (10, 2, 1, 255)], (8, 1)))
        self.assertFalse(palette([simple]))
        img = rgba(many_colors())
        table = palette([img])
        near = (2, 1, 50, 255)
        first = (0, 0, 50, 255)
        self.assertEqual(table[near], table[first])
        for a, b in table.items():
            self.assertEqual(a[3], b[3])
            self.assertLessEqual(max(abs(x - y) for x, y in zip(a, b)), 4)
        # Two pixels apart still share the same antialias kernel. This also
        # tests that a second expression constrains the shared palette.
        adjacent = rgba(sprite([first, (0, 0, 0, 0), near], (3, 1)))
        shared = palette([img, adjacent])
        self.assertNotEqual(shared[near], shared[first])

    def test_hidden_colors_do_not_merge_across_a_visible_corner(self):
        a, b = (5, 9, 10, 0), (8, 9, 11, 0)
        center = (85, 54, 32, 255)
        image = rgba(sprite([a, center, b], (3, 1)))
        table = palette([image])
        self.assertNotEqual(table[a], table[b])
        self.assertEqual(table[center], center)


class LoopTest(unittest.TestCase):
    def test_loop_rates_and_duration_match_masters(self):
        index = json.loads((lite_audio.LITE / "sha256.json").read_text(encoding="utf-8"))
        self.assertEqual(set(index), set(lite_audio.LOOPS))
        for name, source in lite_audio.LOOPS.items():
            with self.subTest(name=name):
                master = lite_audio.MASTERS / source
                self.assertEqual(sha256(master.read_bytes()).hexdigest(), index[name]["master"])
                with wave.open(str(master)) as wav:
                    duration = wav.getnframes() / wav.getframerate()
                blob = (lite_audio.LITE / name).read_bytes()
                header = blob.index(b"\x01vorbis")
                channels, rate = struct.unpack_from("<BI", blob, header + 11)
                self.assertEqual((channels, rate), (1, 24000))
                # The final Ogg page's granule position is the total decoded sample count.
                samples, = struct.unpack_from("<Q", blob, blob.rindex(b"OggS") + 6)
                self.assertLessEqual(abs(samples - duration * rate), 1)


class BatchTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.batch = Path(temp.name)
        self.full = self.batch / "Full"
        self.maps = self.full / "Maps"
        self.maps.mkdir(parents=True)
        self.png = many_colors()
        self.mask = sprite([(0, 0, 0, 0), (10, 10, 10, 0), (0, 0, 0, 0), (40, 40, 40, 255)])
        with ZipFile(self.full / variants.STANDARD, "w") as z:
            for name in sorted(assemble.source.REQUIRED):
                z.writestr(name, b'{"value":1}')
            z.writestr("content/units/bulbil.json", b'{"lifetime":3595}')
            z.writestr("sprites/art.png", self.png)
            z.writestr("sprites/core-team.png", self.mask)
        self.entries = {(0, "extension.json"): (None, b"unrelated CP"),
                        (1, "bulbil.json"): (6, b'{"lifetime":1795}'),
                        (3, "art.png"): (None, self.png),
                        (3, "local.png"): (None, self.mask)}
        self.map = self.maps / "P-[blue]test.msav"
        self.map.write_bytes(fixture(self.entries))

    def build(self):
        with redirect_stdout(StringIO()):
            return variants.build_batch(self.batch)

    def test_limit_is_per_map_and_inclusive(self):
        self.assertEqual(variants.select_map(800000, 700000, 600000), "Compact")
        self.assertEqual(variants.select_map(800001, 800000, 600000), "AudioLite")
        self.assertEqual(variants.select_map(800001, 800001, 800000), "Lite")
        self.assertIsNone(variants.select_map(800001, 800001, 800001))

    def test_batch_preserves_map_overrides_and_drops_double_pack(self):
        with ZipFile(self.full / variants.PROCESSORS, "w") as z:
            z.writestr("example.mlog", "end")
        old = self.full / "AtomicStatesAssets-2x.zip"
        old.write_bytes(b"old archive")
        before = self.map.read_bytes()
        manifest = self.build()
        self.assertEqual(variants.verify(self.batch), manifest)
        self.assertEqual(self.map.read_bytes(), before)
        self.assertEqual(old.read_bytes(), b"old archive")
        for mode in ("Compact", "AudioLite", "Lite", "Publish"):
            directory = self.batch / mode
            self.assertFalse((directory / old.name).exists())
            self.assertEqual((directory / variants.PROCESSORS).read_bytes(),
                             (self.full / variants.PROCESSORS).read_bytes())
            pack = assemble._pack(directory / variants.STANDARD)
            self.assertEqual(pack[1, "bulbil.json"], (6, b'{"lifetime":3595}'))
            self.assertEqual(pixels(rgba(self.mask)), pixels(rgba(pack[3, "core-team.png"][1])))
            raw, x, y = assemble._read_map((directory / "Maps" / self.map.name).read_bytes())
            entries = assemble._entries(raw[x + 4:y])
            self.assertEqual(list(entries), list(self.entries))
            for key in self.entries:
                if key != (3, "art.png"):
                    self.assertEqual(entries[key], self.entries[key])
        self.assertEqual((self.batch / "Publish/Maps" / self.map.name).read_bytes(),
                         (self.batch / "Compact/Maps" / self.map.name).read_bytes())
        with self.assertRaises(FileExistsError):
            self.build()

    def test_audio_lite_keeps_all_images_and_shares_only_approved_loops_with_lite(self):
        sounds = {p.name: p.read_bytes() for p in (lite_audio.ROOT / "assets/sounds").iterdir()
                  if p.is_file()}
        with ZipFile(self.full / variants.STANDARD, "a") as z:
            for name, blob in sounds.items():
                z.writestr("sounds/" + name, blob)
                self.entries[4, name] = (None, blob)
        self.map.write_bytes(fixture(self.entries))
        self.build()
        approved = {"as-annealing.ogg", "as-mantle-drill.ogg", "as-quench.ogg",
                    "as-reactor.ogg", "as-cutstream.ogg", "as-stirling.ogg"}
        self.assertEqual(set(lite_audio.LOOPS), approved)
        for mode in ("Full", "Compact", "AudioLite", "Lite", "Publish"):
            directory = self.batch / mode
            pack = assemble._pack(directory / variants.STANDARD)
            raw, start, end = assemble._read_map((directory / "Maps" / self.map.name).read_bytes())
            entries = assemble._entries(raw[start + 4:end])
            self.assertEqual(list(self.entries), list(entries))
            if mode == "Compact":
                lossless = (pack, entries)
                original_layout = (raw[:start], raw[end:])
            if mode == "AudioLite":
                self.assertEqual((raw[:start], raw[end:]), original_layout)
                for base, updated in zip(lossless, (pack, entries), strict=True):
                    self.assertEqual(list(base), list(updated))
                    for key in base:
                        if key[0] != 4:
                            self.assertEqual(updated[key], base[key])
            for data in (pack, entries):
                clips = {n: b for (kind, n), (_, b) in data.items() if kind == 4}
                self.assertEqual(set(clips), set(sounds))
                changed = {n for n in clips if clips[n] != sounds[n]}
                self.assertEqual(changed, approved if mode in ("AudioLite", "Lite") else set())
                for n in changed:
                    self.assertEqual(clips[n], (lite_audio.LITE / n).read_bytes())
                    self.assertLess(len(clips[n]), len(sounds[n]))

    def test_loop_must_match_both_standard_and_embedded_sound(self):
        sounds = lite_audio.ROOT / "assets/sounds"
        first, second, third = ("as-annealing.ogg", "as-reactor.ogg", "as-stirling.ogg")
        other = (sounds / "as-gate-in.ogg").read_bytes()
        with ZipFile(self.full / variants.STANDARD, "a") as z:
            z.writestr("sounds/" + first, (sounds / first).read_bytes())
            z.writestr("sounds/" + second, other)
        # Local override, custom standard ZIP, absent from the ZIP, same audio in music.
        self.entries.update({(4, first): (None, other),
                             (4, second): (None, (sounds / second).read_bytes()),
                             (4, third): (None, (sounds / third).read_bytes()),
                             (5, first): (None, (sounds / first).read_bytes())})
        self.map.write_bytes(fixture(self.entries))
        self.build()
        for mode in ("AudioLite", "Lite"):
            pack = assemble._pack(self.batch / mode / variants.STANDARD)
            self.assertEqual(pack[4, second][1], other)
            self.assertEqual(pack[4, first][1], (lite_audio.LITE / first).read_bytes())
            raw, start, end = assemble._read_map((self.batch / mode / "Maps" / self.map.name).read_bytes())
            entries = assemble._entries(raw[start + 4:end])
            for key, pair in self.entries.items():
                if key[0] in (4, 5):
                    self.assertEqual(entries[key], pair)

    def test_loop_savings_can_qualify_a_map_without_changing_the_standard_download(self):
        name = "as-mantle-drill.ogg"
        original = (lite_audio.ROOT / "assets/sounds" / name).read_bytes()
        with ZipFile(self.full / variants.STANDARD, "a") as z:
            z.writestr("sounds/" + name, original)
        self.entries[4, name] = (None, original)
        self.entries[4, "local.ogg"] = (None, b"OggS" + random.Random(183).randbytes(771000))
        self.map.write_bytes(fixture(self.entries))
        files = self.build()["files"]
        key = "Maps/" + self.map.name
        self.assertGreater(files[key]["Compact"]["bytes"], variants.LIMIT)
        self.assertLessEqual(files[key]["AudioLite"]["bytes"], variants.LIMIT)
        self.assertLessEqual(files[key]["Lite"]["bytes"], variants.LIMIT)
        self.assertEqual(files[key]["publish"], "AudioLite")
        self.assertEqual((self.batch / "Publish" / key).read_bytes(),
                         (self.batch / "AudioLite" / key).read_bytes())
        self.assertEqual(files[key]["server"], "Compact")
        server = variants.server_maps(self.batch)[key]
        self.assertEqual(server, {"path": (self.batch / "Compact" / key).resolve().as_posix(),
                                  **files[key]["Compact"]})
        self.assertEqual(assemble._pack(self.batch / "Publish" / variants.STANDARD)[4, name][1], original)

    def test_corrupt_loop_cannot_leave_publishable_files(self):
        name = "as-mantle-drill.ogg"
        with ZipFile(self.full / variants.STANDARD, "a") as z:
            z.writestr("sounds/" + name, (lite_audio.ROOT / "assets/sounds" / name).read_bytes())
        with TemporaryDirectory() as tmp:
            folder = Path(tmp)
            (folder / "sha256.json").write_bytes((lite_audio.LITE / "sha256.json").read_bytes())
            (folder / name).write_bytes(b"OggS" + bytes(32))
            with patch.object(lite_audio, "LITE", folder), self.assertRaisesRegex(ValueError, name):
                self.build()
        self.assertEqual(list(self.batch.iterdir()), [self.full])

    def test_published_map_and_sources_must_still_match(self):
        self.build()
        published = self.batch / "Publish/Maps" / self.map.name
        original = published.read_bytes()
        published.write_bytes(bytes(len(original)))
        with self.assertRaisesRegex(ValueError, "Publish"):
            variants.verify(self.batch)
        published.write_bytes(original)
        self.map.write_bytes(b"changed input")
        with self.assertRaisesRegex(ValueError, "batch changed"):
            variants.verify(self.batch)

    def test_verify_catches_unselected_audio_lite_changes_and_old_manifests(self):
        manifest = self.build()
        key = "Maps/" + self.map.name
        self.assertEqual(manifest["files"][key]["publish"], "Compact")
        audio = self.batch / "AudioLite" / key
        original = audio.read_bytes()
        audio.write_bytes(bytes(len(original)))
        with self.assertRaisesRegex(ValueError, "batch changed"):
            variants.server_maps(self.batch)
        audio.write_bytes(original)
        del manifest["files"][key]["AudioLite"]
        (self.batch / variants.MANIFEST).write_text(json.dumps(manifest), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "batch changed"):
            variants.verify(self.batch)

    def test_preexisting_audio_lite_is_never_overwritten(self):
        dest = self.batch / "AudioLite"
        dest.mkdir()
        with self.assertRaises(FileExistsError):
            self.build()
        self.assertEqual(set(self.batch.iterdir()), {dest, self.full})

    def test_lite_selected_only_for_map_over_budget(self):
        # Use incompressible data to straddle the actual website limit and
        # a sprite with redundant hidden RGB to make the two outputs differ.
        rng = random.Random(1042)
        colors = [(c, 6, 50, 0) for c in rng.randbytes(160 * 160)]
        colors[0] = (180, 32, 15, 255)
        png = sprite(colors, (160, 160))
        with ZipFile(self.full / variants.STANDARD, "a") as z:
            z.writestr("sprites/large.png", png)
        extra = {(3, "large.png"): (None, png), (4, "sample.mp3"): (None, rng.randbytes(790000))}
        larger = self.maps / "larger.msav"
        larger.write_bytes(fixture({**self.entries, **extra}))
        files = self.build()["files"]
        self.assertGreater(files["Maps/larger.msav"]["Compact"]["bytes"], 800000)
        self.assertEqual(files["Maps/larger.msav"]["Compact"], files["Maps/larger.msav"]["AudioLite"])
        self.assertLessEqual(files["Maps/larger.msav"]["Lite"]["bytes"], 800000)
        for name, mode in ((larger.name, "Lite"), (self.map.name, "Compact")):
            self.assertEqual(files["Maps/" + name]["publish"], mode)
            self.assertEqual((self.batch / "Publish/Maps" / name).read_bytes(),
                             (self.batch / mode / "Maps" / name).read_bytes())
        self.assertEqual(files[variants.STANDARD]["publish"], "Compact")
        (self.batch / "Publish/AtomicStatesAssets-2x.zip").write_bytes(b"stale")
        with self.assertRaisesRegex(ValueError, "unexpected file"):
            variants.verify(self.batch)

    def test_all_three_too_big_only_blocks_that_map_on_the_map_site(self):
        other = self.maps / "too-big.msav"
        other.write_bytes(fixture({**self.entries, (4, "extra.mp3"): (None, random.Random(42).randbytes(801000))}))
        manifest = self.build()
        self.assertIsNone(manifest["files"]["Maps/too-big.msav"]["publish"])
        self.assertFalse((self.batch / "Publish/Maps" / other.name).exists())
        self.assertTrue((self.batch / "Publish/Maps" / self.map.name).is_file())
        self.assertTrue((self.batch / "Lite/Maps" / other.name).is_file())
        with patch("sys.argv", ["pack_variants", str(self.batch), "--check"]), \
                redirect_stdout(StringIO()), redirect_stderr(StringIO()):
            with self.assertRaises(SystemExit) as exc:
                variants.main()
        self.assertEqual(exc.exception.code, 1)
        with patch("sys.argv", ["pack_variants", str(self.batch), "--server-maps"]), \
                redirect_stdout(StringIO()) as out:
            variants.main()
        listed = json.loads(out.getvalue())
        self.assertEqual(set(listed), {"Maps/" + self.map.name, "Maps/" + other.name})
        for name, row in listed.items():
            self.assertEqual(Path(row["path"]), (self.batch / "Compact" / name).resolve())
            self.assertEqual(variants.fingerprint(Path(row["path"])), manifest["files"][name]["Compact"])

    def test_pack_only_still_stages_compact_and_has_no_server_targets(self):
        self.map.unlink()
        manifest = self.build()
        self.assertEqual(set(manifest["files"]), {variants.STANDARD})
        self.assertEqual(variants.server_maps(self.batch), {})
        self.assertEqual((self.batch / "Publish" / variants.STANDARD).read_bytes(),
                         (self.batch / "Compact" / variants.STANDARD).read_bytes())

    def test_bad_input_cannot_leave_publishable_files(self):
        self.map.write_bytes(b"broken")
        with self.assertRaises(ValueError):
            self.build()
        self.assertEqual(list(self.batch.iterdir()), [self.full])
