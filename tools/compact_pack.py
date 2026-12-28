"""Lossless PNG and v13 map compression. Use pack_variants.py for release batches."""
import argparse
from concurrent.futures import ProcessPoolExecutor
from functools import partial
import hashlib
import io
from pathlib import Path
import re
import struct
import zipfile
import zlib

from PIL import Image, ImageChops

if __package__:
    from .atomic_dp import assemble
    from . import map_compression
else:
    from atomic_dp import assemble
    import map_compression


def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))


def scanlines(data, stride):
    # Filter 0 compresses the long, flat runs in the pixel art well.
    return b"".join(b"\0" + data[i:i + stride] for i in range(0, len(data), stride))


def palette_rows(indices, w, h):
    """Compare flat runs against PNG's Up filter on tall, detailed sprites."""
    plain = scanlines(indices, w)
    yield plain
    # With one byte per pixel the Up residual is a byte-wise subtraction.
    current = Image.frombytes("L", (w, h), indices)
    previous = Image.new("L", (w, h))
    previous.paste(current, (0, 1))
    delta = ImageChops.subtract_modulo(current, previous).tobytes()
    rows = [b"\x02" + delta[i:i + w] for i in range(0, len(delta), w)]
    yield b"".join(rows)
    for y, row in enumerate(rows):
        other = plain[y * (w + 1):(y + 1) * (w + 1)]
        if other.count(0) >= row.count(0):
            rows[y] = other
    yield b"".join(rows)


def candidates(image, profile=b""):
    w, h = image.size

    def header(kind):
        return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, kind, 0, 0, 0)) + profile

    yield header(6), scanlines(image.tobytes(), w * 4)
    colors = image.getcolors(256)
    if colors:
        # Preserve distinct RGBA tuples, even different RGB under alpha zero.
        # Avoid sub-byte rows: Arc's Java reader mishandles odd widths at 4 bpp.
        palette = [c for _, c in sorted(colors, key=lambda item: (item[1][3] == 255, -item[0], item[1]))]
        prefix = header(3) + chunk(b"PLTE", b"".join(bytes(c[:3]) for c in palette))
        alpha = bytes(c[3] for c in palette).rstrip(b"\xff")
        if alpha:
            prefix += chunk(b"tRNS", alpha)
        table = {color: i for i, color in enumerate(palette)}
        pixels = image.get_flattened_data() if hasattr(image, "get_flattened_data") else image.getdata()
        for rows in palette_rows(bytes(map(table.__getitem__, pixels)), w, h):
            yield prefix, rows


def png_profile(data):
    """Accept only static, non-interlaced, 8-bit sprites with known chunks."""
    assemble.source._png(data)
    if data[24] != 8 or data[25] not in (3, 6) or data[26:29] != bytes(3):
        return None
    profile = b""
    offset = 33
    while offset < len(data):
        size, tag = struct.unpack_from(">I4s", data, offset)
        end = offset + 12 + size
        if tag == b"sRGB" and size == 1 and not profile:
            profile = data[offset:end]
        elif tag not in (b"PLTE", b"tRNS", b"IDAT", b"IEND"):
            return None
        offset = end
    return profile


def rgba(data):
    with Image.open(io.BytesIO(data)) as image:
        return image.convert("RGBA")


def filtered_rows(data):
    # Reuse the artist's row filters, especially for gradients and shadows.
    offset = 33
    prefix = None
    compressed = bytearray()
    while offset < len(data):
        size, tag = struct.unpack_from(">I4s", data, offset)
        if tag == b"IDAT":
            if prefix is None:
                prefix = data[:offset]
            compressed += data[offset + 8:offset + 8 + size]
        offset += size + 12
    w, h = struct.unpack_from(">II", data, 16)
    expected = h * (1 + w * (4 if data[25] == 6 else 1))
    decoder = zlib.decompressobj()
    rows = decoder.decompress(compressed, expected + 1)
    if not decoder.eof or decoder.unused_data or len(rows) != expected:
        raise ValueError("invalid PNG scanline length")
    return prefix, rows


def encode_png(image, strong, profile=b"", original=None):
    options = list(candidates(image, profile))
    if original:
        options.append(filtered_rows(original))
    trials = [(p, rows, zlib.compress(rows, 9)) for p, rows in options]
    prefix, raw, stream = min(trials, key=lambda o: len(o[0]) + len(o[2]))
    if strong:
        stream = min(stream, strong(raw), key=len)
    result = prefix + chunk(b"IDAT", stream) + chunk(b"IEND", b"")
    if original and len(result) >= len(original):
        return original
    decoded = rgba(result)
    if decoded.size != image.size or decoded.tobytes() != image.tobytes():
        raise ValueError("PNG pixels changed")
    return result


def compact_png(data, strong=None):
    profile = png_profile(data)
    if profile is None:
        return data
    return encode_png(rgba(data), strong, profile, data)


def sprite_path(name):
    # PatchEditor uses a base32 JSON digest as part of the generated folder.
    # A text edit may move a cache without changing its region or pixels.
    return re.sub(r"^generated/(block|unit|status)_[A-Z2-7]{52}/", r"generated/\1/", name)


def sprite_key(data):
    profile = png_profile(data)
    if profile is None:
        return ("original", hashlib.sha256(data).digest())
    image = rgba(data)
    return image.size, hashlib.sha256(image.tobytes()).digest()


def compact_zip(path, sprites, cache, strong, audio=None):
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
            if sprites is not None and name.startswith("sprites/"):
                if data not in cache:
                    cache[data] = compact_png(data, strong)
                result = cache[data]
                choices = sprites.setdefault(sprite_path(name.removeprefix("sprites/")), {})
                key = sprite_key(data)
                choices[key] = min(choices.get(key, result), result, key=len)
                changed += result != data
                data = result
            elif audio and name.startswith("sounds/"):
                data = audio.get((name.removeprefix("sounds/"), data), data)
            expected[name] = data
            # ZIP uses raw DEFLATE (without the six-byte zlib wrapper).
            method = zipfile.ZIP_STORED if len(zlib.compress(data, 9)) - 6 >= len(data) else zipfile.ZIP_DEFLATED
            dst.writestr(zipfile.ZipInfo(name), data, method, compresslevel=9)
    with zipfile.ZipFile(output) as check:
        if check.namelist() != list(expected) or any(check.read(k) != v for k, v in expected.items()):
            raise ValueError("DP ZIP verification failed")
    return output.getvalue(), changed


def compact_map(data, sprites, strong, audio=None, *, layout=True):
    raw, start, end = assemble._read_map(data)
    entries = assemble._entries(raw[start + 4:end])
    matched = changed = 0
    for key, (ctype, blob) in entries.items():
        kind, name = key
        if audio and kind == 4:
            entries[key] = ctype, audio.get((name, blob), blob)
        if kind != 3 or sprites is None:
            continue
        choices = sprites.get(sprite_path(name))
        if not choices:
            continue
        # A mixed map may have a different PNG encoding of the same asset.
        # Never match on pixels alone, or overwrite a local skin at the same path.
        result = choices.get(sprite_key(blob))
        if result is not None:
            matched += 1
            if png_profile(result) != png_profile(blob):
                # A cached image may have acquired (or lost) the sRGB chunk.
                # Keep the map's color interpretation, even for identical RGBA.
                result = compact_png(blob, strong)
            if len(result) <= len(blob):
                changed += result != blob
                entries[key] = ctype, result
    if sprites is not None and not matched:
        raise ValueError("no sprites match the supplied DP ZIPs")
    region = assemble._encode(entries)
    tail = raw[end:]
    if layout:
        grouped = map_compression.group_images(entries)
        if list(entries) != list(grouped):
            candidate = assemble._encode(grouped)
            if len(zlib.compress(candidate, 9)) < len(zlib.compress(region, 9)):
                if assemble._entries(candidate) != entries:
                    raise ValueError("image grouping changed embedded assets")
                region = candidate
        tail = map_compression.optimize_processors(tail, strong)
    rebuilt = raw[:start] + struct.pack(">I", len(region)) + region + tail
    if rebuilt == raw and not layout:
        return data, 0
    compressed = zlib.compress(rebuilt, 9)
    if strong:
        compressed = min(compressed, strong(rebuilt), key=len)
    check, _, _ = assemble._read_map(compressed)
    if check != rebuilt:
        raise ValueError("map verification failed")
    return compressed, changed


def _save(path, dest, result, count):
    original = path.stat().st_size
    if len(result) >= original:
        result, count = path.read_bytes(), 0
    with dest.open("xb") as output:
        output.write(result)
    return path, original, len(result), count


def _build_map(path, *, destinations, sprites, strong, audio, layout):
    result, count = compact_map(path.read_bytes(), sprites, strong, audio, layout=layout)
    return _save(path, destinations[path], result, count)


def build(inputs, directory, strong=None, *, map_dir=None, replacements=None, audio=None,
          audio_only=False, jobs=1):
    packs = [p for p in inputs if p.suffix.lower() == ".zip"]
    maps = [p for p in inputs if p.suffix.lower() == ".msav"]
    if not packs or len(packs) + len(maps) != len(inputs):
        raise ValueError("provide at least one DP ZIP and optionally matching MSAVs")
    if len({p.name.casefold() for p in inputs}) != len(inputs):
        raise ValueError("duplicate output filenames")
    destinations = {p: (map_dir if p in maps and map_dir else directory) / p.name for p in inputs}
    for dest in destinations.values():
        if dest.exists():
            raise FileExistsError(dest)
    # Derived variants inherit the verified Compact layout. AudioLite never
    # decodes, re-encodes or reorders an image, even a custom map sprite.
    layout = replacements is None and not audio_only
    cache = dict(replacements or {})
    sprites = None if audio_only else {}
    directory.mkdir(parents=True, exist_ok=True)
    if maps and map_dir:
        map_dir.mkdir(parents=True, exist_ok=True)
    for path in packs:
        result, count = compact_zip(path, sprites, cache, strong, audio)
        yield _save(path, destinations[path], result, count)

    # Map outputs are independent once the shared pack has been encoded.
    encode = partial(_build_map, destinations=destinations, sprites=sprites,
                     strong=strong, audio=audio, layout=layout)
    if jobs > 1 and len(maps) > 1:
        with ProcessPoolExecutor(max_workers=min(jobs, len(maps))) as pool:
            yield from pool.map(encode, maps)
    else:
        yield from map(encode, maps)


def release_compressor():
    from zopfli.zlib import compress
    # One map mixes PNGs, sound, JSON, terrain and compressed programs. Permit
    # more DEFLATE blocks than the default 15 without unbounded splitting.
    return partial(compress, numiterations=5, blocksplittingmax=64)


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
            strong = release_compressor()
        except ImportError:
            parser.error("--strong requires zopfli")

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
