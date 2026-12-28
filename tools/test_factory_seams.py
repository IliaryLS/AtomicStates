"""Run with python -m unittest discover -s tools -p test_factory_seams.py."""

import unittest

from PIL import Image

from fix_factory_seams import check_layers, overlap


class SeamTest(unittest.TestCase):
    def test_hidden_band_only_once(self):
        lower = Image.new("RGBA", (5, 4))
        upper = Image.new("RGBA", lower.size, "white")
        lower.putpixel((0, 1), (120, 46, 77, 255))
        upper.putpixel((0, 1), (0, 0, 0, 0))
        result, count = overlap(lower, upper)
        self.assertEqual(count, 5)  # Includes 45-degree corners, never wraps across edges.
        self.assertEqual(result.getbbox(), (0, 0, 2, 3))
        self.assertEqual(result.getpixel((1, 2)), lower.getpixel((0, 1)))
        self.assertEqual(lower.getbbox(), (0, 1, 1, 2))
        self.assertEqual(Image.alpha_composite(lower, upper).tobytes(),
                         Image.alpha_composite(result, upper).tobytes())
        self.assertEqual(overlap(result, upper)[1], 0)

    def test_windows_and_existing_pixels(self):
        lower = Image.new("RGBA", (3, 3))
        upper = Image.new("RGBA", lower.size)
        lower.putpixel((1, 1), (255, 0, 0, 255))
        upper.putpixel((1, 0), (0, 0, 0, 254))
        upper.putpixel((0, 1), (0, 0, 0, 255))
        lower.putpixel((0, 1), (0, 255, 0, 1))
        result, count = overlap(lower, upper)
        self.assertEqual(count, 0)
        self.assertEqual(result.tobytes(), lower.tobytes())

    def test_no_misaligned_or_moving_cover(self):
        with self.assertRaises(ValueError):
            overlap(Image.new("RGBA", (1, 2)), Image.new("RGBA", (2, 1)))
        base = {"type": "DrawDefault"}
        top = {"type": "DrawRegion", "suffix": "-top"}
        for layers in ([top, base], [base, dict(top, rotateSpeed=1)],
                       [base, dict(top, color="ffffff49")], [dict(base, x=1), top]):
            with self.subTest(layers=layers), self.assertRaises(ValueError):
                check_layers({"drawer": {"drawers": layers}}, "", "-top")


if __name__ == "__main__":
    unittest.main()
