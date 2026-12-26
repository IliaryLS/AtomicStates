"""Create a script-free map asset overlay for the Atomic States Entangle Operator."""
import argparse
from io import BytesIO
import json
import math
from pathlib import Path
import re
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile

from PIL import Image

# A stable path lets a new version replace the same CP rather than stacking patches.
PATCH = "patches/patch-86a58b64-e4e0-4e3f-acf6-2ba2a7d67d84.json"
SLOTS = 24


def read_frames(source: Path) -> list[bytes]:
    frames = {}
    try:
        with ZipFile(source) as archive:
            for info in archive.infolist():
                if info.is_dir():
                    continue
                name = re.fullmatch(r"entangle-operator(0|[1-9][0-9]?)\.png", info.filename)
                if not name or info.file_size > 65536 or info.flag_bits & 1:
                    raise ValueError(f"Unexpected or oversized file: {info.filename}")
                n = int(name[1])
                if n in frames or n >= SLOTS:
                    raise ValueError(f"Duplicate or out-of-range frame: {n}")
                data = archive.read(info)
                with Image.open(BytesIO(data), formats=["PNG"]) as image:
                    if image.size != (32, 32) or image.mode != "RGBA" or image.is_animated:
                        raise ValueError(f"Expected a single 32x32 RGBA PNG: {info.filename}")
                    image.verify()
                with Image.open(BytesIO(data), formats=["PNG"]) as image:
                    image.load()
                frames[n] = data
    except (BadZipFile, OSError, SyntaxError, Image.DecompressionBombError) as exc:
        raise ValueError(f"Invalid artwork archive: {exc}") from exc
    if len(frames) < 2 or set(frames) != set(range(len(frames))):
        raise ValueError(f"Supply 2–{SLOTS} frames numbered consecutively from 0")
    return [frames[i] for i in range(len(frames))]


def build(source: Path, output: Path, artist: str = "", frame_time: float = 4.0):
    if not math.isfinite(frame_time) or frame_time <= 0:
        raise ValueError("frame_time must be finite and positive")
    frames = read_frames(source)
    patch = {
        "name": "原子物态 · 纠缠算子材质" + (f" · {artist}" if artist else ""),
        "item": {"dp-entangle-operator": {"frameTime": frame_time}},
    }
    with ZipFile(output, "x", compression=ZIP_DEFLATED) as z:
        z.writestr(PATCH, json.dumps(patch, ensure_ascii=False, indent=2) + "\n")
        z.writestr("sprites/entangle-operator.png", frames[0])
        # Item.loadIcon caches the numbered array before map CPs are applied.
        # Sample the middle of each existing time slot; never rewrite any pixels.
        for i in range(SLOTS):
            index = (2 * i + 1) * len(frames) // (2 * SLOTS)
            z.writestr(f"sprites/entangle-operator{i + 1}.png", frames[index])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--artist", default="")
    parser.add_argument("--frame-time", type=float, default=4.0, help="ticks per slot (24 slots)")
    args = parser.parse_args()
    try:
        build(args.source, args.output, args.artist, args.frame_time)
    except (ValueError, OSError) as exc:
        parser.error(str(exc))
