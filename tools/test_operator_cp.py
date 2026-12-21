from io import BytesIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
import warnings
from zipfile import ZipFile

from PIL import Image

from .operator_cp import build


def png(index, size=(32, 32), mode="RGBA"):
    buffer = BytesIO()
    Image.new(mode, size, (index, 42, 83)).save(buffer, format="PNG", compress_level=0)
    return buffer.getvalue()


class OperatorCPTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.source = Path(temp.name) / "frames.zip"
        self.output = Path(temp.name) / "overlay.zip"

    def write_frames(self, indices, extra=()):
        with ZipFile(self.source, "w") as archive:
            for index in indices:
                archive.writestr(f"entangle-operator{index}.png", png(index))
            for name, data in extra:
                archive.writestr(name, data)

    def check_overlay(self, expected, frame_time):
        with ZipFile(self.output) as archive:
            patch, = [name for name in archive.namelist() if name.endswith(".json")]
            self.assertRegex(patch, r"^patches/patch-[^/]+\.json$")
            sprites = [f"sprites/entangle-operator{i}.png" for i in range(1, 25)]
            main = "sprites/entangle-operator.png"
            self.assertCountEqual(archive.namelist(), [patch, main, *sprites])
            cp = json.loads(archive.read(patch))
            self.assertEqual(set(cp), {"name", "item"})
            self.assertEqual(cp["item"], {"dp-entangle-operator": {"frameTime": frame_time}})
            self.assertEqual(archive.read(main), png(0))
            self.assertEqual([archive.read(path) for path in sprites], [png(i) for i in expected])
            return cp["name"]

    def test_ten_frames_preserve_bytes_and_credit(self):
        self.write_frames(reversed(range(10)))
        build(self.source, self.output, artist="测试画师", frame_time=2.5)
        # Midpoints of the 24 slots land in these ten source frames.
        name = self.check_overlay([int(i) for i in "001112233344556667788899"], 2.5)
        self.assertIn("测试画师", name)

    def test_two_frames_default_speed(self):
        self.write_frames(range(2))
        build(self.source, self.output)
        self.check_overlay([0] * 12 + [1] * 12, 4.0)

    def test_full_sequence_in_numeric_order(self):
        self.write_frames(reversed(range(24)))
        build(self.source, self.output)
        self.check_overlay(range(24), 4.0)

    def assert_rejected(self, **kwargs):
        with self.assertRaises(ValueError):
            build(self.source, self.output, **kwargs)
        self.assertFalse(self.output.exists())

    def test_duplicate_frame(self):
        with warnings.catch_warnings():
            warnings.filterwarnings("ignore", message="Duplicate name:", category=UserWarning)
            self.write_frames([0, 1, 1])
        self.assert_rejected()

    def test_invalid_sequence(self):
        for indices in ([], [0], [1, 2], [0, 2], range(25)):
            with self.subTest(indices=indices):
                self.write_frames(indices)
                self.assert_rejected()

    def test_invalid_archive(self):
        self.source.write_bytes(b"broken zip")
        self.assert_rejected()

    def test_bad_image_or_unexpected_entry(self):
        frame = "entangle-operator2.png"
        for name, data in ((frame, b"broken png"), (frame, png(2, (32, 31))),
                           (frame, png(2, mode="RGB")), (frame, png(2) + bytes(65536)),
                           ("scripts/main.js", b""), ("../" + frame, png(2)),
                           ("entangle-operator02.png", png(2))):
            with self.subTest(name=name, length=len(data)):
                self.write_frames(range(2), [(name, data)])
                self.assert_rejected()

    def test_invalid_frame_time(self):
        self.write_frames(range(2))
        for value in (0, -1, float("nan"), float("inf"), -float("inf")):
            with self.subTest(frame_time=value):
                self.assert_rejected(frame_time=value)

    def test_existing_output_is_never_overwritten(self):
        self.write_frames(range(2))
        self.output.write_bytes(b"keep intact")
        with self.assertRaises(FileExistsError):
            build(self.source, self.output)
        self.assertEqual(self.output.read_bytes(), b"keep intact")


if __name__ == "__main__":
    unittest.main()
