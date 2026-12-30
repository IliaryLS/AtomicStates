"""Try a separate, map-only export for v3.3 maps blocked by the site limit."""
import argparse
import base64
from collections import defaultdict, deque
from concurrent.futures import ProcessPoolExecutor
from difflib import SequenceMatcher
from functools import lru_cache
from itertools import accumulate
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import zlib

import compact_pack as png
import map_compression as mc
import pack_variants as variants
from atomic_dp import assemble

TOKEN = re.compile(rb'"(?:[^"\\]|\\.)*"|[ \t\n\r]+')
GENERATED = re.compile(r"^(generated/(?:block|unit|status)_)([A-Z2-7]{52})(/.*)$")


def digest(data):
    return base64.b32encode(hashlib.sha256(data).digest()).decode().rstrip("=")


def shrink_json(entries):
    """Preserve every token, including numeric spelling, escapes and key order."""
    hashes = {}
    result = {}
    for (kind, name), (ctype, data) in entries.items():
        if kind != 1:
            continue
        obj = assemble.source._object(data)
        small = TOKEN.sub(lambda m: m[0] if m[0].startswith(b'"') else b'', data)
        if assemble.source._object(small) != obj:
            raise ValueError(f"JSON mismatch: {name}")
        hashes[digest(data)] = digest(small)
        result[kind, name] = ctype, small
    # Cache identity is derived from content bytes, not the display name.
    mapped = {}
    for key, value in entries.items():
        kind, name = key
        match = GENERATED.fullmatch(name) if kind == 3 else None
        if match:
            folder, old, suffix = match.groups()
            if old not in hashes:
                raise ValueError(f"unmatched generated region: {name}")
            name = folder + hashes[old] + suffix
        if (kind, name) in mapped:
            raise ValueError(f"cache collision: {name}")
        mapped[kind, name] = result.get(key, value)
    return mapped


def reorder(entries, kind, order):
    """Only permute slots of one kind, preserving basename precedence."""
    names = defaultdict(deque)
    for k in entries:
        if k[0] == kind:
            names[k[1].rsplit("/", 1)[-1].casefold()].append(k)
    slots = iter(names[k[1].rsplit("/", 1)[-1].casefold()].popleft() for k in order)
    keys = (next(slots) if k[0] == kind else k for k in entries)
    return {key: entries[key] for key in keys}


def group_audio(entries):
    # Similar Vorbis setup packets share a 32 KiB DEFLATE window.
    def order(key):
        blob = entries[key][1]
        return blob[300:500], len(blob)
    keys = [k for k in entries if k[0] == 4]
    return reorder(entries, 4, sorted(keys, key=order))


def align_programs(programs, originals):
    """Start equal runs on byte boundaries inside nearby controllers."""
    lines = [p.plain[5:p.code_end].splitlines(keepends=True) for p in programs]
    offsets = [list(accumulate(map(len, code), initial=5)) for code in lines]
    cuts = [set() for _ in lines]
    for i, code in enumerate(lines):
        # Restrict the pair search to substantial programs in the outer window.
        if len(code) < 100:
            continue
        for j in range(i + 1, min(i + 33, len(lines))):
            if programs[j].offset - programs[i].end > 32768:
                break
            if len(lines[j]) < 100 or code == lines[j]:
                continue
            for a, b, count in SequenceMatcher(None, code, lines[j]).get_matching_blocks():
                if count >= 6 and offsets[i][a + count] - offsets[i][a] >= 220:
                    cuts[i].update((offsets[i][a], offsets[i][a + count]))
                    cuts[j].update((offsets[j][b], offsets[j][b + count]))
    streams = list(originals)
    for i, points in enumerate(cuts):
        if not points:
            continue
        encoder = zlib.compressobj(9)
        data = programs[i].plain
        start = 0
        stream = bytearray()
        for end in sorted(points):
            stream.extend(encoder.compress(data[start:end]))
            stream.extend(encoder.flush(zlib.Z_FULL_FLUSH))
            start = end
        streams[i] = bytes(stream) + encoder.compress(data[start:]) + encoder.flush()
    return streams


def repack_programs(tail):
    """Compare storage of short programs with aligned chunks for longer ones."""
    start = 4 + int.from_bytes(tail[:4], "big")
    target = mc._processor_id(tail[4:start])
    stop = start + 4 + int.from_bytes(tail[start:start + 4], "big")
    tiles = tail[start + 4:stop]
    programs = list(mc._programs(tiles, target))
    orig = [tiles[p.offset + 4:p.end] for p in programs]
    streams = [zlib.compress(p.plain, 0) if p.code_end <= 3000 else old
               for p, old in zip(programs, orig, strict=True)]
    options = [tiles, mc._rewrite(tiles, programs, streams),
               mc._rewrite(tiles, programs, align_programs(programs, orig))]
    candidate = min(options, key=lambda buf: len(zlib.compress(buf, 9)))
    if candidate == tiles:
        return tail
    parsed = list(mc._programs(candidate, target))
    if mc._rewrite(candidate, parsed, orig) != tiles:
        raise ValueError("world processor round trip failed")
    return tail[:start] + struct.pack(">I", len(candidate)) + candidate + tail[stop:]


def indexed(blob, pixels, palette, level):
    """An 8-bit indexed PNG with an ordinary zlib stream, including level 0."""
    width = int.from_bytes(blob[16:20], "big")
    header = blob[16:24] + bytes([8, 3, 0, 0, 0])
    prefix = blob[:8] + png.chunk(b'IHDR', header) + png.png_profile(blob)
    prefix += png.chunk(b'PLTE', b''.join(bytes(p[:3]) for p in palette))
    alpha = bytes(p[3] for p in palette).rstrip(b'\xff')
    if alpha:
        prefix += png.chunk(b'tRNS', alpha)
    data = zlib.compress(png.scanlines(pixels, width), level)
    return prefix + png.chunk(b'IDAT', data) + png.chunk(b'IEND', b'')


@lru_cache(maxsize=1024)
def family(frames):
    """Price the entire family in a second DEFLATE stream, not each PNG alone."""
    original = dict(frames)
    if len(set(original.values())) < 2:
        return original
    tables = {}
    for blob in dict.fromkeys(original.values()):
        if png.png_profile(blob) is None:
            return original
        image = png.rgba(blob)
        colors = image.getcolors(256)
        if not colors:
            return original
        pal = [p for count, p in sorted(colors, key=lambda x: (x[1][3] == 255, -x[0], x[1]))]
        table = {p: i for i, p in enumerate(pal)}
        pixels = image.get_flattened_data() if hasattr(image, "get_flattened_data") else image.getdata()
        tables[blob] = pal, bytes(map(table.__getitem__, pixels))
    union = sorted({p for pal, _ in tables.values() for p in pal}, key=lambda p: (p[3], p))
    if len(union) > 256:
        return original
    shared = {p: i for i, p in enumerate(union)}
    options = [original]
    for share, level in ((False, 0), (True, 0), (True, 9)):
        converted = {}
        for blob, (pal, pixels) in tables.items():
            if share:
                lut = bytes(shared[p] for p in pal).ljust(256, b'\0')
                pal, pixels = union, pixels.translate(lut)
            converted[blob] = indexed(blob, pixels, pal, level)
        options.append({k: converted[v] for k, v in frames})

    def price(group):
        wire = assemble._encode({k: (None, v) for k, v in group.items()})
        return len(zlib.compress(wire, 9))

    winner = min(options, key=price)
    if winner is not original:
        for k, blob in winner.items():
            a, b = png.rgba(blob), png.rgba(original[k])
            if a.size != b.size or a.tobytes() != b.tobytes():
                raise ValueError(f"sprite pixels changed: {k}")
    return winner


def share_images(entries):
    by_data = defaultdict(list)
    for key, (_, blob) in entries.items():
        if key[0] == 3:
            by_data[blob].append(key)

    def group(blob):
        stems = (Path(k[1]).stem.removeprefix("block-dp-").removesuffix("-full") for k in by_data[blob])
        stem = min(stems)
        return stem.split("-")[0], blob[16:24], stem

    groups = defaultdict(list)
    for blob in sorted(by_data, key=group):
        groups[group(blob)[:2]].extend((k, blob) for k in by_data[blob])
    images = {}
    for items in groups.values():
        images.update(family(tuple(items)))
    order = sorted(images, key=lambda k: (b'IDATx\x01' in images[k][:1200], images[k][16:24]))
    updated = dict(entries)
    for key, blob in images.items():
        updated[key] = entries[key][0], blob
    return reorder(updated, 3, order)


TUTORIAL = "退潮以后.msav"
BOOM = (4, "as-oblivion.ogg")
ORIGINAL = "6805ee758502376f950317b263476e5f7a8e698f2f81e4eb01a387a5f44c4dc0"
MASTER = "eb85c8e649ec225a024a4c7e6d9cf5c6edc0d8eca332af1b2de66abd83246b9f"


def tutorial_audio(entries):
    """Optional last resort for the tutorial only. Match the master AND map copy."""
    master = Path(__file__).resolve().parents[1] / "audio/issue-188/oblivion.wav"
    if (BOOM not in entries or hashlib.sha256(entries[BOOM][1]).hexdigest() != ORIGINAL
            or variants.fingerprint(master)["sha256"] != MASTER):
        raise ValueError("unrecognized Oblivion recording")
    clip = subprocess.check_output([
        "ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", str(master),
        "-fflags", "+bitexact", "-flags:a", "+bitexact", "-map_metadata", "-1",
        "-ar", "24000", "-ac", "1", "-c:a", "libvorbis", "-q:a", "1", "-f", "ogg", "pipe:1",
    ])
    # Check the Vorbis identification packet and final PCM granule (5.1 seconds).
    last = clip.rfind(b"OggS")
    if (not clip.startswith(b"OggS") or clip[28:35] != b"\x01vorbis" or clip[39] != 1
            or int.from_bytes(clip[40:44], "little") != 24000 or last <= 0
            or int.from_bytes(clip[last + 6:last + 14], "little") != 122400):
        raise ValueError("unexpected tutorial audio format or duration")
    return {**entries, BOOM: (None, clip)}


def encode(path, data, use_audio=False):
    raw, start, end = assemble._read_map(data)
    entries = assemble._entries(raw[start + 4:end])
    if use_audio:
        if path.name != TUTORIAL:
            raise ValueError("audio fallback restricted to tutorial")
        entries = tutorial_audio(entries)
    assets = group_audio(shrink_json(share_images(entries)))
    region = assemble._encode(assets)
    if list(assemble._entries(region).items()) != list(assets.items()):
        raise ValueError("asset order or data changed")
    updated = raw[:start] + struct.pack(">I", len(region)) + region + repack_programs(raw[end:])
    result = png.release_compressor()(updated, numiterations=15 if use_audio else 5,
                                      blocksplittingmax=128)
    if assemble._read_map(result)[0] != updated:
        raise ValueError("compression round trip failed")
    return result


def fit(job):
    batch, key, row, allow_audio = job
    for mode, use_audio in (("Compact", False), ("AudioLite", False), ("Lite", False), ("Lite", True)):
        path = batch / mode / key
        if use_audio and (not allow_audio or path.name != TUTORIAL):
            break
        data = path.read_bytes()
        if hashlib.sha256(data).hexdigest() != row[mode]["sha256"]:
            raise ValueError(f"source changed: {path}")
        result = encode(path, data, use_audio)
        if len(result) <= variants.LIMIT:
            return key, mode, use_audio, result
    return key, None, False, None


def export(batch, output, allow_audio, jobs):
    manifest = variants.verify(batch)
    blocked = {k: r for k, r in manifest["files"].items() if k.startswith("Maps/") and not r["publish"]}
    output.mkdir(parents=True, exist_ok=False)
    work = [(batch, k, row, allow_audio) for k, row in blocked.items()]
    report = {}
    with ProcessPoolExecutor(max_workers=jobs) as pool:
        for key, mode, extra, result in pool.map(fit, work):
            if result is None:
                report[key] = None
                print("BLOCKED", key, flush=True)
                continue
            dest = output / "Publish" / key
            dest.parent.mkdir(parents=True, exist_ok=True)
            with dest.open("xb") as f:
                f.write(result)
            saved = variants.fingerprint(dest)
            if saved["sha256"] != hashlib.sha256(result).hexdigest():
                raise ValueError(f"write mismatch: {key}")
            report[key] = dict(mode=mode, oblivion24k=extra, source=blocked[key][mode], output=saved)
            print(key, mode, "24k" if extra else "", saved["bytes"], flush=True)
    (output / "fit.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def check(batch, output):
    manifest = variants.verify(batch)
    report = json.loads((output / "fit.json").read_bytes())
    keys = {k for k, r in manifest["files"].items() if k.startswith("Maps/") and not r["publish"]}
    if report.keys() != keys:
        raise ValueError("unexpected fallback map set")
    ready = {}
    for key, item in report.items():
        if not item:
            continue
        if (item["mode"] not in variants.VARIANTS or item["source"] != manifest["files"][key][item["mode"]]
                or item["output"]["bytes"] > variants.LIMIT
                or (item["oblivion24k"] and (Path(key).name != TUTORIAL or item["mode"] != "Lite"))):
            raise ValueError(f"invalid selection: {key}")
        ready[key] = item["output"]
    # This supplemental directory contains maps only, no standard resource ZIP.
    folder = output / "Publish"
    actual = {p.relative_to(folder).as_posix(): variants.fingerprint(p)
              for p in folder.rglob("*") if p.is_file()}
    if actual != ready:
        raise ValueError("fallback output changed")
    return len(ready) == len(keys)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("batch", type=Path)
    parser.add_argument("output", type=Path, help="fresh directory outside the verified batch")
    parser.add_argument("--jobs", type=int, default=2)
    parser.add_argument("--tutorial-audio", action="store_true", help="allow 24 kHz Oblivion fallback")
    parser.add_argument("--check", action="store_true", help="re-check source and staged map hashes")
    args = parser.parse_args()
    if args.output.resolve().is_relative_to(args.batch.resolve()):
        parser.error("choose a separate output directory")
    if not args.check:
        export(args.batch, args.output, args.tutorial_audio, args.jobs)
    if not check(args.batch, args.output):
        parser.exit(1, "Some maps remain over the limit and were omitted.\n")


if __name__ == "__main__":
    main()
