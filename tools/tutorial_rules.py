"""Keep the lab's finite build costs when a server applies the sandbox preset.

Mindustry v160.8 omits false defaults on editor export. A sandbox host applies
its preset *before* parsing map rules, so the two defaults must be explicit.
Write a separate file and load-test it before replacing the tutorial map.
"""
import argparse
from pathlib import Path
import re
import struct
import zlib


def pin_rules(data: bytes) -> bytes:
    raw = zlib.decompress(data)
    magic, version, size, count = struct.unpack_from(">4sIIH", raw)
    if (magic, version) != (b"MSAV", 13):
        raise ValueError("Expected a v160.8 map")
    # Only read the metadata section. Preserve modified UTF-8 strings verbatim.
    offset = 14
    tags = {}
    for _ in range(count):
        pair = []
        for _ in range(2):
            length, = struct.unpack_from(">H", raw, offset)
            offset += 2
            pair.append(raw[offset:offset + length])
            offset += length
        key, val = pair
        if key in tags:
            raise ValueError("Duplicate metadata tag")
        tags[key] = val
        if key == b"rules":
            start, end = offset - length - 2, offset
    if offset != 12 + size or tags.get(b"name") != "退潮以后".encode():
        raise ValueError("Unexpected metadata or map name")
    rules = tags[b"rules"]
    if not rules.startswith(b"{") or b"canGameOver:false" not in rules:
        raise ValueError("Unexpected map rules")
    missing = []
    for key in (b"infiniteResources", b"waves"):
        # Refuse conflicting or ambiguous settings, including team overrides.
        flags = re.findall(rb"(?:\{|,)" + key + rb":([^,}]+)", rules)
        if flags and flags != [b"false"]:
            raise ValueError(f"Check {key.decode()} in the editor")
        if not flags:
            missing.append(key + b":false,")
    if not missing:
        return data
    fields = b"".join(missing)
    value = b"{" + fields + rules[1:]
    return zlib.compress(raw[:8] + struct.pack(">I", size + len(fields)) + raw[12:start]
                         + struct.pack(">H", len(value)) + value + raw[end:])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    result = pin_rules(args.source.read_bytes())
    with args.output.open("xb") as output:
        output.write(result)
