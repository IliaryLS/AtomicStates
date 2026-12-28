"""Check MSAV layout compression without relying on a particular saved content ID."""
import struct
import unittest
import zlib

import map_compression as layout
from test_compact_pack import region, sprite


def utf(data):
    return struct.pack(">H", len(data)) + data


def header(*blocks):
    return region(b"\x01" + struct.pack(">BH", 1, len(blocks)) + b"".join(map(utf, blocks)))


def tiles(*blocks):
    return region(struct.pack(">HHHHB", len(blocks), 1, 0, 0, len(blocks) - 1) + b"".join(blocks))


def processor(block, code, x, *, visible=False, module=8, revision=5):
    links = struct.pack(">I", 1) + utf(b"cell1") + struct.pack(">hh", x, -1)
    payload = b"\x01" + region(code) + links
    base = struct.pack(">BfBBBBBH", revision, 40, 128, 1, 4 if visible else 3, 1, module, 0)
    # Ordinary building efficiency and optional visibility flags.
    if visible:
        base += bytes(8)
    return (struct.pack(">HBB", block, 1, 1)
            + region(base + region(zlib.compress(payload)) + b"processor state"))


class ImagesTest(unittest.TestCase):
    def test_image_format_groups_do_not_separate_matching_bytes(self):
        a = sprite([(255, 1, 2, 255)], (3, 3))
        b = sprite([(8, 9, 10, 255)], (1, 1))
        c = sprite([(4, 3, 2, 255)], (3, 3))
        items = {(3, "a.png"): (None, a), (3, "b.png"): (None, b),
                 (3, "c.png"): (None, c), (3, "dup.png"): (None, a)}
        ordered = layout.group_images(items)
        self.assertEqual(items, ordered)
        self.assertEqual([blob for _, blob in ordered.values()], [b, a, a, c])

    def test_group_identical_buffers_and_keep_non_images_and_alias_order(self):
        items = {(3, "a/x.png"): (None, b"match"),
                 (1, "test.json"): (2, b"content"),
                 (3, "b/Y.png"): (None, b"other"),
                 (3, "c/y.png"): (None, b"match"),
                 (4, "as-loop.ogg"): (None, b"audio"),
                 (3, "d/last.png"): (None, b"match")}
        ordered = layout.group_images(items)
        self.assertEqual(ordered, items)
        self.assertEqual([name for _, name in ordered],
                         ["a/x.png", "test.json", "b/Y.png", "d/last.png", "as-loop.ogg", "c/y.png"])


class ProcessorTest(unittest.TestCase):
    code = b"".join(f"set result{i} {i * i}\n".encode() for i in range(400))
    other_regions = region(b"entities") + region(b"markers") + region(b"custom")

    def test_shared_code_and_distinct_links_or_constants_round_trip(self):
        for vary_code, vary_links in ((False, True), (True, False), (True, True)):
            with self.subTest(vary_code=vary_code, vary_links=vary_links):
                content = header(b"air", b"other", b"world-processor")
                untouched = [processor(1, self.code, 1), processor(2, self.code, 2, module=9),
                             processor(2, self.code, 3, revision=4),
                             b"\0\1\1\0", b"\0\0\4" + bytes(7), bytes(4)]
                blocks = [processor(2, (f"set id {i}\n".encode() if vary_code else b"") + self.code,
                                    i if vary_links else 1, visible=i % 2) for i in range(10)]
                original = tiles(*untouched, *blocks)
                tail = content + original + self.other_regions
                result = layout.optimize_processors(tail)
                self.assertLess(len(zlib.compress(result)), len(zlib.compress(tail)))
                self.assertTrue(result.startswith(content))
                self.assertTrue(result.endswith(self.other_regions))
                encoded = result[len(content):-len(self.other_regions)]
                self.assertEqual(len(encoded) - 4, int.from_bytes(encoded[:4], "big"))
                before, after = original[4:], encoded[4:]
                old = list(layout._programs(before, 2))
                new = list(layout._programs(after, 2))
                self.assertEqual(len(old), len(blocks))
                self.assertEqual([p.plain for p in new], [p.plain for p in old])
                restored = layout._rewrite(after, new, [before[p.offset + 4:p.end] for p in old])
                self.assertEqual(restored, before)

    def test_no_processor_or_no_savings_preserves_original(self):
        for blocks in ((b"air", b"other"), (b"air", b"world-processor")):
            tail = header(*blocks) + tiles(processor(1, b"end", 1)) + self.other_regions
            self.assertEqual(layout.optimize_processors(tail), tail)

    def test_larger_shared_layout_is_discarded(self):
        code = b"set a 1\n" * 32
        tail = header(b"world-processor") + tiles(processor(0, code, 1), processor(0, code, 2))
        self.assertEqual(layout.optimize_processors(tail), tail)

    def test_truncated_processor_is_rejected(self):
        tail = header(b"air", b"world-processor") + tiles(processor(1, self.code, 0)[:-1])
        with self.assertRaisesRegex(ValueError, "truncated building"):
            layout.optimize_processors(tail)
