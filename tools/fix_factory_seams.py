"""Extend factory layers by one hidden texel. Run with --check or --write (Pillow)."""

import argparse
import json
from pathlib import Path

from PIL import Image


ASSETS = Path(__file__).resolve().parents[1] / "assets"

# Ordered lower/upper suffixes. Only the fixed, opaque housing may cover a repair.
# Liquid masks are stationary even when their fill varies. Never pad moving pistons.
LAYERS = {
    "emagnetic-concentrator": [("", "-top")],
    "operator-synthesizer": [("", "-top")],
    "doralian-melter": [("-bottom2", "")],
    "phase-quench-smelter": [("-liquid", ""), ("-doralian", "")],
    "infinite-heat-exchanger": [("-water", ""), ("-steam", "")],
    "infinite-heat-releaser": [("-water", ""), ("-steam", "")],
}


def overlap(lower, upper):
    if lower.size != upper.size or lower.mode != "RGBA" or upper.mode != "RGBA":
        raise ValueError("Expected aligned RGBA layers")
    result = lower.copy()
    width, height = lower.size
    # Read only exposed original pixels. Previously covered pixels cannot grow the band.
    neighbors = ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1))
    src, cover, dst = lower.load(), upper.load(), result.load()
    added = 0
    for y in range(height):
        for x in range(width):
            if src[x, y][3] != 0 or cover[x, y][3] != 255:
                continue
            for dx, dy in neighbors:
                i, j = x + dx, y + dy
                if not (0 <= i < width and 0 <= j < height):
                    continue
                if src[i, j][3] == 255 and cover[i, j][3] == 0:
                    dst[x, y] = src[i, j]
                    added += 1
                    break
    return result, added


def check_layers(block, bottom, top):
    """Only accept the fixed drawers in the reviewed designs, in draw order."""
    drawers = block["drawer"]["drawers"]
    if block.get("rotate") and block.get("rotateDraw", True):
        raise ValueError("Rotating layer")

    def fixed_region(drawer, suffix):
        return (drawer == {"type": "DrawRegion", "suffix": suffix}
                or (not suffix and drawer == {"type": "DrawDefault"}))

    def fixed_mask(drawer):
        return (drawer.get("type") == "DrawLiquidRegion"
                and drawer.get("suffix") == bottom
                and set(drawer) == {"type", "suffix", "drawLiquid"})

    for i, drawer in enumerate(drawers):
        if fixed_region(drawer, top):
            if any(fixed_region(d, bottom) or fixed_mask(d) for d in drawers[:i]):
                return
            break
    raise ValueError("Expected a stationary lower layer followed by a fixed housing")


def repair(name, bottom, top):
    block = json.loads((ASSETS / "content/blocks" / f"{name}.json").read_bytes())
    try:
        check_layers(block, bottom, top)
    except ValueError as error:
        raise ValueError(f"{name}: {error}") from error
    path = ASSETS / "sprites" / f"{name}{bottom}.png"
    with Image.open(path) as src, Image.open(ASSETS / "sprites" / f"{name}{top}.png") as cover:
        result, count = overlap(src, cover)
        if Image.alpha_composite(src, cover).tobytes() != Image.alpha_composite(result, cover).tobytes():
            raise ValueError(f"{path.name}: composite changed")
    return path, result, count


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--write", action="store_true")
    mode.add_argument("--check", action="store_true")
    args = parser.parse_args()
    jobs = [repair(name, *pair) for name, pairs in LAYERS.items() for pair in pairs]
    for path, result, count in jobs:
        if count:
            print(f"{path.name}: {count} covered pixels")
            if args.write:
                result.save(path, optimize=True)
    if args.check and any(count for _, _, count in jobs):
        raise SystemExit("Factory seams need padding")


if __name__ == "__main__":
    main()
