"""Run with python -m unittest tools.operator_skin.test_build."""
from io import BytesIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
import warnings
from zipfile import ZipFile

from PIL import Image

if __package__:
    from .build import build
else:
    from build import build


def frame(index, size=(32, 32), mode="RGBA"):
    image = Image.new(mode, size)
    image.putpixel((1, 1), (index, 42, 64, 127) if mode == "RGBA" else (index, 42, 64))
    buf = BytesIO()
    image.save(buf, "PNG", compress_level=0)
    return f"entangle-operator{index}.png", buf.getvalue()


class OperatorSkinTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.source = Path(tmp.name) / "frames.zip"
        self.output = Path(tmp.name) / "skin.zip"

    def write_source(self, entries):
        with ZipFile(self.source, "w") as source, warnings.catch_warnings():
            warnings.filterwarnings("ignore", message="Duplicate name:", category=UserWarning)
            for name, data in entries:
                source.writestr(name, data)

    def test_preserves_frames_and_only_packages_client_assets(self):
        for count in (2, 10, 120):
            with self.subTest(count=count):
                frames = [frame(i) for i in range(count)]
                self.write_source([("empty/", b""), *reversed(frames)])
                original = self.source.read_bytes()
                build(self.source, self.output, artist="作者甲")
                self.assertEqual(original, self.source.read_bytes())
                with ZipFile(self.output) as skin:
                    meta = json.loads(skin.read("mod.json"))
                    self.assertIs(meta["hidden"], True)
                    self.assertEqual(meta["author"], "作者甲")
                    script = skin.read("scripts/main.js")
                    self.assertTrue(script)
                    self.assertNotIn(b"__FRAME_COUNT__", script)
                    expected = {"mod.json", "scripts/main.js", "bundles/bundle.properties",
                                "bundles/bundle_zh_CN.properties"}
                    for index, (_, png) in enumerate(frames):
                        name = f"sprites/frame{index}.png"
                        self.assertEqual(skin.read(name), png)
                        expected.add(name)
                    self.assertCountEqual(skin.namelist(), expected)
                self.output.unlink()

    def test_rejects_invalid_sources_before_creating_output(self):
        first, second = frame(0), frame(1)
        for reason, entries in {
            "one frame": [first],
            "too many": [frame(i) for i in range(121)],
            "missing zero": [second, frame(2)],
            "gap": [first, frame(2)],
            "duplicate": [first, second, first],
            "invalid PNG": [first, (second[0], b"not PNG")],
            "wrong size": [first, frame(1, size=(32, 33))],
            "no alpha": [first, frame(1, mode="RGB")],
            "nested": [first, ("sub/" + second[0], second[1])],
            "script": [first, second, ("scripts/main.js", b"unexpected")],
        }.items():
            with self.subTest(reason=reason):
                self.write_source(entries)
                with self.assertRaises(ValueError):
                    build(self.source, self.output)
                self.assertFalse(self.output.exists())

    def test_refuses_to_replace_an_existing_package(self):
        self.write_source([frame(0), frame(1)])
        self.output.write_bytes(b"existing")
        with self.assertRaises(FileExistsError):
            build(self.source, self.output)
        self.assertEqual(self.output.read_bytes(), b"existing")


if __name__ == "__main__":
    unittest.main()
