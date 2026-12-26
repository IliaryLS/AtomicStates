"""Build a client-only Mindustry mod from the artist's numbered PNGs."""
import argparse
import json
from io import BytesIO
from pathlib import Path
import re
from zipfile import BadZipFile, ZipFile, ZIP_DEFLATED

from PIL import Image

HERE = Path(__file__).resolve().parent
MOD = "atomicstates-operator-skin"
MAX_FRAMES = 120


def read_frames(source: Path) -> list[bytes]:
    frames = {}
    try:
        with ZipFile(source) as archive:
            for info in archive.infolist():
                if info.is_dir():
                    continue
                match = re.fullmatch(r"entangle-operator(0|[1-9][0-9]{0,2})\.png", info.filename)
                if not match or info.file_size > 65536 or info.flag_bits & 1:
                    raise ValueError(f"Unexpected or oversized entry: {info.filename}")
                index = int(match[1])
                if index in frames or index >= MAX_FRAMES:
                    raise ValueError(f"Duplicate or out-of-range frame: {index}")
                data = archive.read(info)
                with Image.open(BytesIO(data), formats=["PNG"]) as image:
                    if image.size != (32, 32) or image.mode != "RGBA" or image.is_animated:
                        raise ValueError(f"Expected a single 32x32 RGBA PNG: {info.filename}")
                    image.verify()
                with Image.open(BytesIO(data), formats=["PNG"]) as image:
                    image.load()
                frames[index] = data
    except (BadZipFile, OSError, SyntaxError, Image.DecompressionBombError) as exc:
        raise ValueError(f"Invalid artwork archive: {exc}") from exc
    if len(frames) < 2 or set(frames) != set(range(len(frames))):
        raise ValueError("Supply 2–120 consecutive frames starting with entangle-operator0.png")
    return [frames[i] for i in range(len(frames))]


def build(source: Path, output: Path, artist: str = "") -> None:
    frames = read_frames(source)
    meta = {
        "name": MOD,
        "displayName": "[#b67dff]原子物态[] · 纠缠算子材质",
        "author": artist,
        "version": "1.0",
        "minGameVersion": "160.7",
        "hidden": True,
        "description": "仅替换本机纠缠算子的动画。可在「设置 → 图形」切换。"
                       "\nChanges the Entangle Operator animation locally. Toggle in Settings → Graphics.",
    }
    script = (HERE / "main.js").read_text("utf-8").replace("__FRAME_COUNT__", str(len(frames)))
    with ZipFile(output, "x", compression=ZIP_DEFLATED) as mod:
        mod.writestr("mod.json", json.dumps(meta, ensure_ascii=False, indent=2))
        mod.writestr("scripts/main.js", script)
        for name in ("bundle.properties", "bundle_zh_CN.properties"):
            mod.writestr("bundles/" + name, (HERE / name).read_bytes())
        for index, data in enumerate(frames):
            mod.writestr(f"sprites/frame{index}.png", data)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="artist ZIP, numbered from 0")
    parser.add_argument("output", type=Path, help="new mod ZIP")
    parser.add_argument("--artist", default="", help="artwork credit displayed in the mod list")
    args = parser.parse_args()
    try:
        build(args.source, args.output, args.artist)
    except (OSError, ValueError) as err:
        parser.error(str(err))
    print(f"Built {args.output}")
