"""Upgrade idle boiler records in v13 maps after replacing the embedded DP."""
import argparse
from io import BytesIO
import json
from pathlib import Path
import zlib

if __package__:
    from . import map_compression as mc
    from .atomic_dp import assemble
else:
    import map_compression as mc
    from atomic_dp import assemble


def prepare(data: bytes) -> bytes:
    """Return a staged map. Never infer the remaining burn time of an active boiler."""
    raw, first, last = assemble._read_map(data)
    entries = assemble._entries(raw[first + 4:last])
    definition = entries.get((1, "combustion-boiler.json"))
    if not definition or definition[0] != 1 or json.loads(definition[1]).get("type") != "HeaterGenerator":
        raise ValueError("Expected the new HeaterGenerator combustion-boiler DP first")

    stream = BytesIO(raw)
    stream.seek(last)
    header = assemble._take(stream, assemble._int(stream))
    target = mc._block_id(header, b"dp-combustion-boiler")
    if target is None:
        return data
    size = assemble._int(stream)
    base = stream.tell()
    tiles = assemble._take(stream, size)
    changed = bytearray(raw)
    for start, end in mc._buildings(tiles, target):
        chunk = tiles[start + 4:end]
        if chunk[:1] == b"\x01":
            continue
        # v3.3 Harbor: revision 0, health, rotation, team, base version 3,
        # enabled, item module, no items, no efficiency, three zero floats.
        # HeaterGenerator revision 1 reads all three floats. With revision 0
        # it skips generateTime and leaves four bytes in the tile stream.
        if (len(chunk) != 26 or chunk[0] != 0 or chunk[5] not in range(128, 132)
                or chunk[7:] != b"\x03\x01\x09" + bytes(16)):
            raise ValueError("Unsupported boiler record. Empty and cool the boiler in the old map first.")
        changed[base + start + 4] = 1
    return data if changed == raw else zlib.compress(changed, 9)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--output-dir", type=Path, help="Write to a separate staging directory")
    mode.add_argument("--check", action="store_true", help="Reject old boiler records")
    args = parser.parse_args()
    original = args.source.read_bytes()
    result = prepare(original)
    if args.check:
        if result != original:
            parser.error("Map still contains legacy boiler records")
    else:
        with (args.output_dir / args.source.name).open("xb") as output:
            output.write(result)
