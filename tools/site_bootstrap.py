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


BOOT_PREFIX = ["# Atomic States site bootstrap", "setrate 1000", "jump done equal @client 1",
               "jump done equal booted 1", "jump done strictEqual @dp-peregrine null"]
BOOT_SUFFIX = ["set booted 1", "done:", "setrate 1", "stop"]


def initial_state(lines):
    # v160.8 spends the saved accumulator *before* crediting this tick.
    # Preload one run so the launchers exist on tick one, even at high FPS.
    return struct.pack(">I", 1) + maps.COUNTER + struct.pack(">IHBHHf", 0, 1000, 0, 0, 0, len(lines))


def processor(block, lines):
    # LogicBuild v5 / Building v3: sharded, full HP, enabled, no links.
    meta = struct.pack(">Bf7B", 5, 40, 128, 1, 3, 1, 8, 0, 0)
    code = ("\n".join(lines) + "\n").encode()
    packed = zlib.compress(maps.payload(code, bytes(4)), 9)
    return struct.pack(">HBB", block, 1, 1) + maps.sized(meta + maps.sized(packed) + initial_state(lines))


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
    lines = BOOT_PREFIX.copy()
    if ores:
        lines.append("jump done strictEqual @dp-ore-doralia-poor null")
    lines.extend(f"setblock ore @dp-ore-doralia-poor {i % width} {i // width} @derelict 0" for i in ores)
    for (x, y), (team, facing) in launchers.items():
        lines.append(f"setblock block @dp-peregrine {x} {y} {team} {facing}")
    lines.extend(BOOT_SUFFIX)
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


def revise_mechanical(tiles, header):
    """Update the edited A map with an existing #293 bootstrap, never a live save."""
    names = maps.block_names(header)
    width, height = struct.unpack_from(">HH", tiles)
    if (width, height) != (970, 67):
        raise ValueError("Expected the Mechanical A layout")
    i, pos = 0, 4
    while i < width * height:
        floor, ore, repeat = struct.unpack_from(">HHB", tiles, pos)
        if names[floor].startswith(b"dp-") or names[ore].startswith(b"dp-"):
            raise ValueError(f"Unexpected DP floor or ore at {i}")
        pos += 5
        i += repeat + 1
    point = (23, 9)
    wp = names.index(b"world-processor")
    expected = {point: b"world-processor", (27, 8): b"air", (25, 8): b"world-processor",
                (22, 9): b"dirt-wall", (23, 8): b"dirt-wall", (23, 10): b"dirt-wall",
                (344, 51): b"air", (344, 52): b"power-node", (353, 45): b"power-node",
                (897, 8): b"phase-wall", (837, 60): b"scatter"}
    _, blocks = maps.locations(tiles, expected)
    if any(names[blocks[p][0]] != kind for p, kind in expected.items()):
        raise ValueError("Changed room, network or staging tile")
    programs = list(mc._programs(tiles, wp))
    boot, = (p for p in programs if p.start == blocks[point][2] + 4)
    lines = maps.script(boot).decode().splitlines()
    if (len(programs) != 20 or len(lines) != 18 or maps.links(boot)
            or lines[:5] != BOOT_PREFIX
            or not all(s.startswith("setblock block @dp-peregrine ") for s in lines[5:14])
            or lines[14:] != BOOT_SUFFIX):
        raise ValueError("Expected the nine-launcher bootstrap")

    # Both original endpoints now point to non-power blocks. Use unobstructed
    # in-range connections and retain all other links on the two suppliers.
    repairs = {(912, 10): ((897, 8), (907, 8)), (849, 55): ((837, 60), (847, 60))}
    suppliers = {(907, 8): (b"power-source", 4), (847, 60): (b"power-node", 4)}
    reverse = {target: pump for pump, (_, target) in repairs.items()}
    edits, footprint, repaired = [], set(), set()
    pumps = 0
    for index, block, start, end, anchor in mc._block_runs(tiles):
        xy = index % width, index // width
        kind = names[block]
        if kind.startswith(b"dp-"):
            if kind != b"dp-emagnetic-concentrator" or tiles[start+2] != 1:
                raise ValueError(f"Unexpected DP block at {xy}")
            if anchor is not None:
                empty = struct.pack(">BfBBBBB", 0, 360, 128, 2, 3, 1, 15) + bytes(24)
                if xy != (352, 41) or tiles[anchor+4:end] != empty:
                    raise ValueError("Expected an empty Crux concentrator")
            elif xy == (352, 41):
                raise ValueError("Missing concentrator anchor")
            footprint.add(xy)
            edits.append((start, end, maps.run(names.index(b"air"), 1)))
        if anchor is None:
            continue
        data = tiles[anchor+4:end]
        if anchor == boot.start:
            original = processor(wp, lines)
            if (tiles[start:start+4] != original[:4] or tiles[anchor+4:boot.offset] != original[8:20]
                    or tiles[boot.end:end] != initial_state(lines)):
                raise ValueError("Bootstrap is not in its original idle state")
            lines.insert(5, "jump done strictEqual @dp-emagnetic-concentrator null")
            # The node at (353,45) already points to the factory. Refresh
            # that grid once after setblock so it connects before any reload.
            lines[-4:-4] = ["setblock block @dp-emagnetic-concentrator 352 41 2 0",
                            "getblock block pad 344 51", "jump gridReady notEqual pad @air",
                            "setblock block @power-node 344 51 2 0",
                            "setblock block @air 344 51 @derelict 0", "gridReady:"]
            edits.append((start, end, processor(wp, lines)))
        elif kind == b"water-extractor" and data[6] == 2:
            if data[7:10] not in (b"\3\0\x0e", b"\3\1\x0e"):
                raise ValueError(f"Unsupported pump at {xy}")
            pumps += 1
            if not data[8]:
                edits.append((anchor+12, anchor+13, b"\1"))
            if xy in repairs:
                old, new = repairs[xy]
                if data[10:16] != struct.pack(">Hhh", 1, *old):
                    raise ValueError(f"Changed pump connection at {xy}")
                edits.append((anchor+16, anchor+20, struct.pack(">hh", *new)))
                repaired.add(xy)
        elif xy in suppliers:
            expected_kind, count = suppliers[xy]
            if (kind != expected_kind or data[6:12] != struct.pack(">BBBBH", 2, 3, 1, 10, count)
                    or len(data) != 18 + 4 * count):
                raise ValueError(f"Changed power supplier at {xy}")
            links = data[12:12+4*count]
            updated = data[:10] + struct.pack(">H", count + 1) + links + struct.pack(">hh", *reverse[xy])
            edits.append((anchor, end, maps.sized(updated + data[12+4*count:])))
            repaired.add(xy)
    if (pumps != 137 or repaired != repairs.keys() | suppliers.keys()
            or footprint != {(x, y) for x in range(351, 354) for y in range(40, 43)}):
        raise ValueError("Unexpected extractor count, wiring or concentrator footprint")
    result = bytearray(tiles)
    for start, end, replacement in sorted(edits, reverse=True):
        result[start:end] = replacement
    records = list(mc._programs(result, wp))
    # Power links earlier in the map can shift the byte offsets.
    if len(records) != len(programs) or any(
            old.plain != new.plain for old, new in zip(programs, records) if old is not boot):
        raise ValueError("Changed unrelated world processor or links")
    return bytes(result), point, (len(programs), 9, 0)


def stage(source, destination, *, mechanical_revision=False):
    prefix, tiles, tail, header = maps.parts(source)
    convert_map = revise_mechanical if mechanical_revision else convert
    changed, point, counts = convert_map(tiles, header)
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
    parser.add_argument("--mechanical-revision", action="store_true",
                        help="Update the edited A map with one Crux concentrator and its original bootstrap")
    args = parser.parse_args()
    stage(args.source, args.output_dir / args.source.name, mechanical_revision=args.mechanical_revision)
