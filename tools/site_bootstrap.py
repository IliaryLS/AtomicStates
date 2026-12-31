"""Stage v3.31 First Strike / Mechanical site copies without static DP tiles."""
import argparse
from pathlib import Path
import struct
import zlib

if __package__:
    from . import compact_pack, map_compression as mc, update_mcv_maps as maps
else:
    import compact_pack
    import map_compression as mc
    import update_mcv_maps as maps


def processor(block, lines):
    # LogicBuild v5 / Building v3: sharded, full HP, enabled, no links.
    meta = struct.pack(">Bf7B", 5, 40, 128, 1, 3, 1, 8, 0, 0)
    code = ("\n".join(lines) + "\n").encode()
    packed = zlib.compress(maps.payload(code, bytes(4)), 9)
    # v160.8 spends the saved accumulator *before* crediting this tick.
    # Preload one run so the launchers exist on tick one, even at high FPS.
    state = struct.pack(">I", 1) + maps.COUNTER + struct.pack(">IHBHHf", 0, 1000, 0, 0, 0, len(lines))
    return struct.pack(">HBB", block, 1, 1) + maps.sized(meta + maps.sized(packed) + state)


def placement(tiles, names):
    size = struct.unpack_from(">HH", tiles)
    if size == (750, 560):
        point = (374, 2)
        border = {(x, y): b"colored-wall" for x in range(368, 383) for y in range(1, 7)
                  if x in (368, 382) or y in (1, 6)}
        expected = {point: b"air", (373, 2): b"world-cell", **border}
        counts = (28, 23, 150)
    elif size == (970, 67):
        # Extend the controller room one tile into the dirt. (27,8) must
        # remain clear for the MCV at (25,8), even in an empty editor map.
        point = (23, 9)
        expected = {p: b"dirt-wall" for p in (point, (22, 9), (23, 8), (23, 10))}
        expected.update({(24, 9): b"world-processor", (25, 8): b"world-processor",
                         (27, 8): b"air", (27, 10): b"world-processor"})
        counts = (19, 9, 0)
    else:
        raise ValueError(f"Unknown layout {size}")
    floors, blocks = maps.locations(tiles, expected)
    for p, kind in expected.items():
        if names[blocks[p][0]] != kind:
            raise ValueError(f"Unexpected room tile at {p}")
    if blocks[point][1] or names[floors[point][1]] != b"air":
        raise ValueError("Occupied bootstrap location")
    return point, blocks[point], counts


def turret(data):
    # Reject live saves: setblock only recreates idle, empty, full-health
    # launchers. Restore the block rotation; the engine aims the barrel.
    if len(data) != 25:
        raise ValueError("Unexpected launcher record")
    ver, hp, facing, team = struct.unpack_from(">BfBB", data)
    if (ver != 2 or hp != 3820 or facing not in range(128, 132)
            or data[7:20] != b"\3\1\x0d" + bytes(10) or data[24]
            or struct.unpack_from(">f", data, 20)[0] not in (0, 90, 180)):
        raise ValueError("Expected an empty v3.31 launcher")
    return team, facing - 128


def convert(tiles, header):
    names = maps.block_names(header)
    wp, air = names.index(b"world-processor"), names.index(b"air")
    point, (old, _, start, before), counts = placement(tiles, names)
    previous = list(mc._programs(tiles, wp))
    if len(previous) != sum(1 for _ in mc._buildings(tiles, wp)):
        raise ValueError("Unsupported world processor record")
    if any(p == point for prog in previous for _, p in maps.links(prog)):
        raise ValueError("A controller links to the bootstrap location")
    width, height = struct.unpack_from(">HH", tiles)
    result = bytearray(tiles)
    ores = []
    i = 0
    pos = 4
    while i < width * height:
        floor, overlay, repeat = struct.unpack_from(">HHB", tiles, pos)
        if names[floor].startswith(b"dp-"):
            raise ValueError(f"Unreviewed DP floor at {i}")
        if names[overlay].startswith(b"dp-"):
            if names[overlay] != b"dp-ore-doralia-poor":
                raise ValueError(f"Unreviewed DP ore at {i}")
            ores.extend(range(i, i + repeat + 1))
            struct.pack_into(">H", result, pos + 2, air)
        i += repeat + 1
        pos += 5

    pads, launchers, edits = set(), {}, []
    for index, block, begin, end, anchor in mc._block_runs(tiles):
        if not names[block].startswith(b"dp-"):
            continue
        if names[block] != b"dp-peregrine" or tiles[begin + 2] != 1:
            raise ValueError(f"Unsupported DP block at {index}")
        xy = index % width, index // width
        pads.add(xy)
        if anchor is not None:
            launchers[xy] = turret(tiles[anchor + 4:end])
        edits.append((begin, end, maps.run(air, 1)))
    if (len(previous), len(launchers), len(ores)) != counts:
        raise ValueError(f"Expected {counts} processors, launchers, ore tiles")
    footprint = {(x + dx, y + dy) for x, y in launchers
                 for dx in range(-1, 3) for dy in range(-1, 3)}
    if pads != footprint or len(pads) != 16 * len(launchers):
        raise ValueError("Incomplete or overlapping 4x4 launchers")

    # The flag persists across save/load. Joining clients receive the host's
    # blocks; they must never recreate a launcher that was already destroyed.
    lines = ["# Atomic States site bootstrap", "setrate 1000", "jump done equal @client 1",
             "jump done equal booted 1", "jump done strictEqual @dp-peregrine null"]
    if ores:
        lines.append("jump done strictEqual @dp-ore-doralia-poor null")
    lines.extend(f"setblock ore @dp-ore-doralia-poor {i % width} {i // width} @derelict 0" for i in ores)
    for (x, y), (team, facing) in launchers.items():
        lines.append(f"setblock block @dp-peregrine {x} {y} {team} {facing}")
    lines.extend(["set booted 1", "done:", "setrate 1", "stop"])
    after = tiles[start + 3] - before
    edits.append((start, start + 4, maps.run(old, before) + processor(wp, lines) + maps.run(old, after)))
    chunks = []
    pos = 0
    for begin, end, replacement in sorted(edits):
        chunks.extend((result[pos:begin], replacement))
        pos = end
    chunks.append(result[pos:])
    result = b"".join(chunks)

    records = list(mc._programs(result, wp))
    _, blocks = maps.locations(result, [point])
    placed = blocks[point][2] + 4
    if (len(records) != len(previous) + 1 or
            [p.plain for p in records if p.start != placed] != [p.plain for p in previous]):
        raise ValueError("Changed existing world processor or links")
    return result, point, counts


def stage(source, destination):
    prefix, tiles, tail, header = maps.parts(source)
    changed, point, counts = convert(tiles, header)
    # Never reserialize Rules via an editor before the DP is registered:
    # doing so can silently substitute copper for crystal thorium in loadout.
    raw = prefix + maps.sized(changed) + tail
    data = compact_pack.release_compressor()(raw, numiterations=6, blocksplittingmax=128)
    if zlib.decompress(data) != raw or len(data) > 800_000:
        raise ValueError(f"Failed map-site check ({len(data)} bytes)")
    with destination.open("xb") as stream:
        stream.write(data)
    print(f"{source.name}: WP {point}, {counts[1]} launchers, {counts[2]} ore tiles, {len(data)} bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    stage(args.source, args.output_dir / args.source.name)
