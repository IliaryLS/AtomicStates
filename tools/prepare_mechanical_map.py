"""Remove only the approved Erekir beam-node patch from a staged Mechanical Advance map."""
import argparse
from io import BytesIO
from pathlib import Path
import re
import zlib


NAME = "原子物态打机械推进"
PATCH = b"patch-fa010ea4-085e-492e-bf69-d434c42e671b.json"
BODY = 'name: 瞬间拆除E电力节点\nblock.beam-node.instantDeconstruct: "true"\n'.encode()
EXTENSION = b"patch-1fa7f686-1a0d-4d0a-82da-7392d7a1f29b.json"


def plain(name):
    return re.sub(r"\[[^\]]*\]", "", name)


def read(stream, count):
    data = stream.read(count)
    if len(data) != count:
        raise ValueError("Truncated map data")
    return data


def number(stream, size=4):
    return int.from_bytes(read(stream, size), "big")


def utf(stream):
    return read(stream, number(stream, 2))


def remove_patch(source: Path) -> bytes:
    if source.suffix != ".msav" or plain(source.stem) != "A-" + NAME:
        raise ValueError("Expected the A- Mechanical Advance map")
    compressed = source.read_bytes()
    inflater = zlib.decompressobj()
    raw = inflater.decompress(compressed, 32 * 1024 * 1024)
    if not inflater.eof or inflater.unused_data or raw[:8] != b"MSAV\0\0\0\r":
        raise ValueError("Expected one complete v13 map under 32 MiB")
    world = BytesIO(raw)
    world.seek(8)
    tags = BytesIO(read(world, number(world)))
    metadata = {utf(tags): utf(tags) for _ in range(number(tags, 2))}
    if (tags.read(1) or plain(metadata.get(b"name", b"").decode()) != NAME
            or metadata.get(b"width") != b"970" or metadata.get(b"height") != b"67"):
        raise ValueError("Unexpected Mechanical Advance map identity")

    start = world.tell()
    region = read(world, number(world))
    end = world.tell()
    for _ in range(5):  # content, world, entities, markers, custom chunks
        read(world, number(world))
    if world.read(1):
        raise ValueError("Unrecognized map regions")

    data = BytesIO(region)
    if number(data) != 2:
        raise ValueError("Unsupported DP format")
    count = number(data)
    target = None
    extension = False
    for _ in range(count):
        offset = data.tell()
        kind, path = number(data, 1), utf(data)
        if kind > 5 or number(data, 1) != 1:
            raise ValueError("Expected embedded DP assets")
        if kind == 1:
            read(data, 2)  # content type
        payload = read(data, number(data))
        if path == PATCH:
            if kind != 0 or target or payload != BODY:
                raise ValueError("Duplicate or modified beam-node patch")
            target = (offset, data.tell())
        elif kind == 0:
            if b"beam-node" in payload and b"instantDeconstruct" in payload:
                raise ValueError("Unrecognized beam-node patch")
            if path == EXTENSION:
                if extension or "原子物态原版扩展CP".encode() not in payload:
                    raise ValueError("Unexpected extension patch")
                extension = True
    if data.read(1) or not extension:
        raise ValueError("Invalid DP region or missing extension patch")
    if target is None:
        return compressed  # Keep the original hash when already clean.

    left, right = target
    cleaned = region[:4] + (count - 1).to_bytes(4, "big") + region[8:left] + region[right:]
    return zlib.compress(raw[:start] + len(cleaned).to_bytes(4, "big") + cleaned + raw[end:], 9)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--output-dir", type=Path, help="Create a new copy in an existing staging directory")
    mode.add_argument("--check", action="store_true", help="Reject any remaining instant deconstruction patch")
    args = parser.parse_args()
    result = remove_patch(args.source)
    if args.check:
        if result != args.source.read_bytes():
            parser.error("The beam-node patch is still present")
    else:
        destination = args.output_dir / args.source.name
        with destination.open("xb") as output:
            output.write(result)
