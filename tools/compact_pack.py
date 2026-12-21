"""Make separate, lossless Atomic States ZIPs and matching v13 map copies."""
import argparse
from functools import partial
import io
from pathlib import Path
import struct
import zipfile
import zlib

from PIL import Image

if __package__:
    from .atomic_dp import assemble
else:
    from atomic_dp import assemble


def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))


def scanlines(data, stride):
    # Filter 0 compresses the long, flat runs in the pixel art well.
    return b"".join(b"\0" + data[i:i + stride] for i in range(0, len(data), stride))


def candidates(image):
    w, h = image.size

    def header(kind):
        return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, kind, 0, 0, 0))

    yield header(6), scanlines(image.tobytes(), w * 4)
    colors = image.getcolors(256)
    if colors:
        # Preserve distinct RGBA tuples, even different RGB under alpha zero.
        # Avoid sub-byte rows: Arc's Java reader mishandles odd widths at 4 bpp.
        palette = [c for _, c in sorted(colors, key=lambda item: (item[1][3] == 255, -item[0]))]
        prefix = header(3) + chunk(b"PLTE", b"".join(bytes(c[:3]) for c in palette))
        alpha = bytes(c[3] for c in palette).rstrip(b"\xff")
        if alpha:
            prefix += chunk(b"tRNS", alpha)
        table = {color: i for i, color in enumerate(palette)}
        pixels = image.get_flattened_data() if hasattr(image, "get_flattened_data") else image.getdata()
        yield prefix, scanlines(bytes(map(table.__getitem__, pixels)), w)


def compact_png(data, strong=None):
    # assemble._pack already validated CRCs and dimensions. Keep annotated,
    # animated and non-RGBA images intact, including already indexed sprites.
    with Image.open(io.BytesIO(data)) as image:
        if data[24:26] != b"\x08\x06" or image.info or image.is_animated:
            return data
        options = [(prefix, raw, zlib.compress(raw, 9)) for prefix, raw in candidates(image)]
        prefix, raw, stream = min(options, key=lambda o: len(o[0]) + len(o[2]))
        if strong:
            stream = min(stream, strong(raw), key=len)
        result = prefix + chunk(b"IDAT", stream) + chunk(b"IEND", b"")
        if len(result) >= len(data):
            return data
        with Image.open(io.BytesIO(result)) as decoded:
            if decoded.size != image.size or decoded.convert("RGBA").tobytes() != image.tobytes():
                raise ValueError("PNG pixels changed")
        return result


def compact_zip(path, sprites, cache, strong):
    # Validate a plain DP ZIP, never extract names onto the filesystem.
    assemble._pack(path)
    output = io.BytesIO()
    expected = {}
    changed = 0
    with zipfile.ZipFile(path) as src, zipfile.ZipFile(output, "w") as dst:
        for member in src.infolist():
            if member.is_dir():
                continue
            name = member.filename
            data = src.read(member)
            if name.startswith("sprites/"):
                if data not in cache:
                    cache[data] = compact_png(data, strong)
                result = cache[data]
                sprites[name.removeprefix("sprites/"), data] = result
                changed += result != data
                data = result
            expected[name] = data
            dst.writestr(zipfile.ZipInfo(name), data, zipfile.ZIP_DEFLATED, compresslevel=9)
    with zipfile.ZipFile(output) as check:
        if check.namelist() != list(expected) or any(check.read(k) != v for k, v in expected.items()):
            raise ValueError("DP ZIP verification failed")
    return output.getvalue(), changed


def compact_map(data, sprites, strong):
    raw, start, end = assemble._read_map(data)
    entries = assemble._entries(raw[start + 4:end])
    matched = changed = 0
    for key, (ctype, blob) in entries.items():
        kind, name = key
        # Even on a mixed map, only touch identical sprites from the supplied packs.
        if kind == 3 and (name, blob) in sprites:
            result = sprites[name, blob]
            matched += 1
            changed += result != blob
            entries[key] = ctype, result
    if not matched:
        raise ValueError("no sprites match the supplied DP ZIPs")
    region = assemble._encode(entries)
    rebuilt = raw[:start] + struct.pack(">I", len(region)) + region + raw[end:]
    compressed = zlib.compress(rebuilt, 9)
    if strong:
        compressed = min(compressed, strong(rebuilt), key=len)
    check, left, right = assemble._read_map(compressed)
    if (check[:left] != raw[:start] or check[right:] != raw[end:]
            or assemble._entries(check[left + 4:right]) != entries):
        raise ValueError("map verification failed")
    return compressed, changed


def build(inputs, directory, strong=None):
    packs = [p for p in inputs if p.suffix.lower() == ".zip"]
    maps = [p for p in inputs if p.suffix.lower() == ".msav"]
    if not packs or len(packs) + len(maps) != len(inputs):
        raise ValueError("provide at least one DP ZIP and optionally matching MSAVs")
    if len({p.name.casefold() for p in inputs}) != len(inputs):
        raise ValueError("duplicate output filenames")
    for path in inputs:
        if (directory / path.name).exists():
            raise FileExistsError(directory / path.name)
    cache, sprites = {}, {}
    directory.mkdir(parents=True, exist_ok=True)
    for path in packs + maps:
        if path in packs:
            result, count = compact_zip(path, sprites, cache, strong)
        else:
            result, count = compact_map(path.read_bytes(), sprites, strong)
        original = path.stat().st_size
        if len(result) >= original:
            result, count = path.read_bytes(), 0
        with (directory / path.name).open("xb") as output:
            output.write(result)
        yield path, original, len(result), count


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", type=Path, nargs="+", help="DP ZIPs and optional MSAVs")
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--strong", action="store_true", help="try slower Zopfli compression as well")
    parser.add_argument("--limit", type=int, default=800_000, help="MSAV byte budget")
    args = parser.parse_args()
    strong = None
    if args.strong:
        try:
            from zopfli.zlib import compress
        except ImportError:
            parser.error("--strong requires zopfli")

        strong = partial(compress, numiterations=5)

    exceeded = False
    try:
        for path, old, new, changed in build(args.inputs, args.output_dir, strong):
            print(f"{path.name}: {old} -> {new} bytes, {changed} PNGs changed", flush=True)
            if path.suffix.lower() == ".msav":
                print(f"  {args.limit - new:+} bytes remaining")
                exceeded |= new > args.limit
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        parser.error(str(error))
    if exceeded:
        parser.exit(1, "MSAV budget exceeded. Inspect the separate output copies.\n")


if __name__ == "__main__":
    main()
