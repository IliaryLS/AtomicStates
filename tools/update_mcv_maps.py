"""Stage a fresh v13 map with the #247 MCV pair. Never edit a live save in place."""

import argparse
from dataclasses import dataclass
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import re
import struct
import zlib

if __package__:
    from . import map_compression as mc
    from .sandbar_mcv_aim import same_compact_prefix, with_close_aim
    from .atomic_dp.assemble import _int, _read_map, _take
else:
    import map_compression as mc
    from sandbar_mcv_aim import same_compact_prefix, with_close_aim
    from atomic_dp.assemble import _int, _read_map, _take


SCRIPTS = Path(__file__).resolve().parents[1] / "scripts"
# TypeIO tag 11 is a numeric variable in the LogicBuild v5 state.
COUNTER = struct.pack(">H8sBd", 8, b"@counter", 11, 0)


@dataclass(frozen=True)
class Layout:
    dimensions: tuple[int, int]
    controllers: tuple[tuple[int, int, str], ...]
    display: tuple[int, int]
    floor: str
    keep: int = 1

    def info(self, profile, before, move):
        return dict(profile=profile, wp=before if move else before + 1,
                    mcv=len(self.controllers), display=self.display, keep=self.keep)


# Exact programs from f142421:scripts/mcv-core-wp.mlog in their respective
# exports. A local fork must be reviewed before it can be added here.
STANDARD = "d381a79433b3725108754aab8b3c7a1adae94723d6d73731c7a60abd45df9ed5"
MOBILE = "cf8c7b4c9e9faa8db0f1d7bc6d0bcae08860829ce186d86a8b24a77412f7be22"
MOBILE_247 = "12a0958f60f9ce7ea3cc5cfcd9b44138b2ecd021f900c9b6d2f5017581792216"
EXPOSED = (29, 8)
CITY = "dcb598a97b284389491b677994a495914305e5718f4bb0992ad716e984be2ffc"
HARBOR = "960feb28df30a1392be924418e5f1858d3fddbaaaa4c1eb967462d052dc2e729"
BAYS = "3070ef7abf00abf49f92fd69ef9a394ef52f760836a9c4f6c77c67312c8d4696"
TUTORIAL = "7e647610ea75ef2ff1241bef9dae4c1d498d18033d588bc78691d4c84d5c4f3c"
# Sandbar's server map embeds a different v1.9 controller and only three DP items.
SANDBAR = "b1b04ccc4bbe2cd95a4bc7ea4cafbd30a676e2b2ac4386c6b95aab69d72f4765"
LAYOUTS = {
    "sandbar": Layout((500, 500), ((45, 496, SANDBAR),), (66, 498), "sand-floor", 0),
    "radiation": Layout((360, 360), ((0, 0, STANDARD),), (5, 0), "metal-tiles-2"),
    "mechanical": Layout((970, 67), ((25, 8, MOBILE),), (27, 10), "metal-floor", 0),
    "lab": Layout((512, 512), ((322, 507, STANDARD),), (323, 508), "dark-panel-3"),
    "city": Layout((448, 448), ((0, 0, CITY),), (1, 2), "deep-water", 0),
    "harbor": Layout((448, 448), ((1, 12, HARBOR), (6, 12, BAYS)), (4, 12), "dark-panel-3"),
    "tutorial": Layout((512, 384), ((262, 87, TUTORIAL),), (262, 88), "metal-tiles-2"),
}


def sized(data):
    return struct.pack(">I", len(data)) + data


def chunk(stream):
    return _take(stream, _int(stream))


def parts(path):
    raw, _, offset = _read_map(path.read_bytes())
    stream = BytesIO(raw)
    stream.seek(offset)
    header = chunk(stream)
    prefix = raw[:stream.tell()]
    tiles = chunk(stream)
    return prefix, tiles, stream.read(), header


def block_names(header):
    stream = BytesIO(header)
    for _ in range(_int(stream, 1)):
        kind, count = _int(stream, 1), _int(stream, 2)
        names = [_take(stream, _int(stream, 2)) for _ in range(count)]
        if kind == 1:
            return names
    raise ValueError("Missing block dictionary")


def locations(tiles, points):
    """Find just the chosen positions in the floor and block RLE streams."""
    w, h = struct.unpack_from(">HH", tiles)
    pending = {x + y * w: (x, y) for x, y in points}
    floors, blocks = {}, {}
    i, pos = 0, 4
    while i < w * h:
        floor, overlay, repeat = struct.unpack_from(">HHB", tiles, pos)
        pos += 5
        if len(floors) < len(pending):
            for at, point in pending.items():
                if i <= at <= i + repeat:
                    floors[point] = (floor, overlay)
        i += repeat + 1
    i = 0
    while i < w * h and pending:
        block, flags = struct.unpack_from(">HB", tiles, pos)
        start = pos
        pos += 3
        repeat = 0
        if flags & 4:
            pos += 7
        if flags & 1:
            pos += 1
            if tiles[pos - 1]:
                pos += 4 + struct.unpack_from(">I", tiles, pos)[0]
        elif not flags & 4:
            repeat = tiles[pos]
            pos += 1
        for at in list(pending):
            if i <= at <= i + repeat:
                blocks[pending.pop(at)] = (block, flags, start, at - i)
        i += repeat + 1
    if pending:
        raise ValueError("Missing MCV position")
    return floors, blocks


def script(program):
    return program.plain[5:program.code_end]


def links(program):
    stream = BytesIO(program.plain[program.code_end:])
    result = []
    for _ in range(_int(stream)):
        name = _take(stream, _int(stream, 2))
        result.append((name, struct.unpack(">hh", _take(stream, 4))))
    if stream.read(1):
        raise ValueError("Unexpected processor links")
    return result


def identify(tiles, programs):
    hashes = tuple(sha256(script(p)).hexdigest() for p in programs if b"set shard.unit @dp-aleph" in script(p))
    if not hashes:
        return None, False
    displays = [p for p in programs if b"set base 2470000" in script(p)]
    if displays:
        if (struct.unpack_from(">HH", tiles) == LAYOUTS["mechanical"].dimensions
                and hashes == (MOBILE_247,) and len(displays) == 1
                and script(displays[0]) == source("mechanical", display=True)):
            _, blocks = locations(tiles, [EXPOSED])
            if blocks[EXPOSED][2] + 4 == displays[0].start:
                return "mechanical", True
        raise ValueError("Existing display processor or marker ID conflict")
    for name, spec in LAYOUTS.items():
        if spec.dimensions == struct.unpack_from(">HH", tiles) and hashes == tuple(c[2] for c in spec.controllers):
            return name, False
    raise ValueError(f"Unrecognized MCV program or layout {hashes}")


def inspect_map(src: Path):
    _, tiles, _, header = parts(src)
    programs = list(mc._programs(tiles, mc._processor_id(header)))
    name, move = identify(tiles, programs)
    if name is None:
        return None
    return LAYOUTS[name].info(name, len(programs), move)


def config(src, old, new):
    if src.count(old) != 1:
        raise ValueError(f"Check the MCV source at {old!r}")
    return src.replace(old, new)


def sandbar(code, display):
    """Keep the original 0..5 teams and 23-item stock slices, including derelict."""
    code = config(code, "set min.team 1", "set min.team 0")
    code = config(code, "set max.team 6", "set max.team 5")
    if display:
        return config(code, "set gap.to 0", "set gap.to -1")
    # The map already has a 512-slot world-cell. Public 20 + its own three
    # items occupy 250..272. The scratch region follows at 273..295.
    code = config(code, "write @dp-myriad-alloy cell1 273\nwrite @dp-entangle-operator cell1 274\n", "")
    # Legacy Sandbar suspends game-over while a carrier exists, even with
    # a deployed core. Include the scripted convoy when the map is empty.
    code = config(code, "jump mcv_control greaterThan c.core 0", "jump mcv_control equal has.mobile 1")
    code = config(code, "fetch coreCount c.core i.team 0 0\njump guard_next greaterThan c.core 0\n", "")
    code = config(code, "set itemCount 25", "set itemCount 23")
    code = config(code, "op sub team.offset i.team 1", "op sub team.offset i.team min.team")
    for previous, current, count in (
        ("op add wake.slot i.team 209", "op add wake.slot team.offset 210", 4),
        ("slot 275\n", "slot 273\n", 2),
        ("stock 275\n", "stock 273\n", 1),
        ("set tmp 275\n", "set tmp 273\n", 3),
        ("tmp 300\n", "tmp 296\n", 3),
    ):
        if code.count(previous) != count:
            raise ValueError(f"Check Sandbar stock layout at {previous!r}")
        code = code.replace(previous, current)
    return code


def source(name, display=False, bays=False):
    """Mirror the tutorial bridge and Harbor team ranges without changing any other rules."""
    path = "mcv-display-wp.mlog" if display else "mcv-core-wp.mlog"
    code = (SCRIPTS / path).read_text(encoding="utf-8")
    if not LAYOUTS[name].keep:
        code = config(code, "set keep.last 1", "set keep.last 0")
    if name == "sandbar":
        code = sandbar(code, display)
    if name == "tutorial":
        code = config(code, "set max.team 6", "set max.team 1")
        if display:
            code = config(code, "set near.only 0", "set near.only 1")
        else:
            bridge = (SCRIPTS / "tutorial-mcv-recovery.mlog").read_text(encoding="utf-8")
            code = config(code, "pack_type_ok:\n",
                          "pack_type_ok:\ngetblock building home 238 94\njump next_player equal core home\n")
            code = config(code, "setprop @speed MCV MCV.speed", "# The tutorial bridge handles speed.")
            code = config(code, "jump deploy_prompt equal fire.enable 0",
                          "# Long presses on the HUD must not deploy here.")
            code = config(code, "frame_end:\n", "frame_end:\n" + bridge + "\n")
    if name == "harbor" and (bays or display):
        code = config(code, "set max.team 6", "set max.team 13")
        if display:
            code = config(code, "set gap.from 0", "set gap.from 7")
            code = config(code, "set gap.to 0", "set gap.to 9")
        else:
            code = config(code, "set min.team 1", "set min.team 10")
            code = config(code, "op sub team.offset i.team 1", "op sub team.offset i.team min.team")

    # Retain each map's export convention (source, label-only, or numeric jumps).
    lines, labels, clean = [], {}, []
    for raw in code.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        clean.append(line)
        if line.endswith(":"):
            if line[:-1] in labels:
                raise ValueError(f"Duplicate label {line}")
            labels[line[:-1]] = len(lines)
        else:
            lines.append(line)
    if not 1 <= len(lines) <= 1000:
        raise ValueError(f"Invalid {path} instruction count {len(lines)}")

    def target(match):
        key = match[1]
        return "jump " + (key if key.isdecimal() else str(labels[key]))

    numeric = [re.sub(r"^jump (\S+)", target, line) for line in lines]
    if name in ("radiation", "mechanical", "lab", "sandbar"):
        code = "\n".join(numeric) + "\n"
    elif name == "harbor":
        code = "\n".join(clean) + "\n"
    return code.encode("utf-8")


def payload(code, link_data):
    return b"\1" + sized(code) + link_data


def run(block, count):
    return struct.pack(">HBB", block, 0, count - 1) if count else b""


def staged(src):
    prefix, tiles, tail, header = parts(src)
    names = block_names(header)
    processor = names.index(b"world-processor")
    programs = list(mc._programs(tiles, processor))
    name, move = identify(tiles, programs)
    if name is None:
        raise ValueError("No MCV controller")
    if len(programs) != sum(1 for _ in mc._buildings(tiles, processor)):
        raise ValueError("Unsupported world processor record")
    spec = LAYOUTS[name]
    points = [spec.display] + [(x + i, y) for x, y, _ in spec.controllers for i in range(3)]
    if name == "lab":
        points.append((322, 506))
    if name == "mechanical":
        points.extend([EXPOSED, (28, 8), (28, 9), (28, 10), (27, 11)])
    floors, blocks = locations(tiles, points)
    if name == "mechanical":
        for point in ((28, 8), (28, 9), (28, 10), (27, 11)):
            if names[blocks[point][0]] != b"dacite-wall":
                raise ValueError(f"Mechanical perimeter changed at {point}")
        if not move and names[blocks[EXPOSED][0]] != b"air":
            raise ValueError("Unexpected building outside the Mechanical perimeter")
    if name == "sandbar":
        prefix = with_close_aim(prefix)
        # v1.9 has a separate decorated world-cell at (46,496). Require
        # its known blank 512-slot state instead of migrating a live save.
        storage, flags, pos, _ = blocks[46, 496]
        cell = BytesIO(tiles)
        cell.seek(pos + 11)
        data = chunk(cell)
        if (names[storage] != b"world-cell" or flags != 5 or data[6:9] != b"\1\4\1"
                or data[20:] != struct.pack(">I", 512) + (b"\x0b" + bytes(8)) * 512):
            raise ValueError("Expected Sandbar's empty world-cell")
    if any(spec.display == coord or (move and coord == EXPOSED) for p in programs for _, coord in links(p)):
        raise ValueError("Proposed display location is already linked")
    by_offset = {p.start: p for p in programs}
    edits = []
    for x, y, digest in spec.controllers:
        if move:
            digest = MOBILE_247
        block, flags, pos, _ = blocks[x, y]
        # Sandbar retains seven bytes of tile data on the decorated pad.
        decorated = name == "sandbar"
        p = by_offset.get(pos + (11 if decorated else 4))
        cell = (322, 506) if name == "lab" else (x + 1, y)
        storage, _, _, _ = blocks[cell]
        if (block != processor or flags != (5 if decorated else 1) or p is None
                or sha256(script(p)).hexdigest() != digest):
            raise ValueError(f"Unexpected MCV controller at {x}, {y}")
        meta = tiles[p.start + 4:p.offset]
        saved = struct.pack(">I", 2) + COUNTER + struct.pack(">H5sBhh", 5, b"cell1", 12, *cell)
        # LogicBuild v5. Building v4 additionally stores visibility flags.
        size, signature = (20, b"\1\4\1") if decorated else (12, b"\1\3\1")
        if (len(meta) != size or meta[6:9] != signature or not tiles.startswith(saved, p.end)
                or links(p) != [(b"cell1", cell)] or names[storage] not in (b"world-cell", b"memory-bank")
                or names[blocks[x + 2, y][0]] != b"air"):
            raise ValueError(f"Unexpected MCV controller or reserved area at {x}, {y}")
        if move:
            continue  # Preserve the installed controller, links and cache byte for byte.
        code = source(name, bays=digest == BAYS)
        packed = zlib.compress(payload(code, p.plain[p.code_end:]), 9)
        end = p.start + 4 + struct.unpack_from(">I", tiles, p.start)[0]
        edits.append((p.start, end, sized(meta + sized(packed) + tiles[p.end:end])))

    # The only empty tile in Mechanical's pocket is the controller's cache pad.
    # Use a static interior wall tile on both maps, retaining floor and overlay.
    block, flags, start, before = blocks[spec.display]
    expected = {"radiation": b"dark-metal", "mechanical": b"dirt-wall"}.get(name, b"air")
    floor, overlay = floors[spec.display]
    if flags or names[block] != expected or names[floor].decode() != spec.floor or names[overlay] != b"air":
        raise ValueError(f"Display site changed at {spec.display}")
    after = tiles[start + 3] - before
    # A fresh unlinked LogicBuild has just @counter=0. No saved wait or accumulator.
    state = struct.pack(">I", 1) + COUNTER + struct.pack(">IHBHHf", 0, 8, 0, 0, 0, 0)
    if move:
        old, flags, pos, _ = blocks[EXPOSED]
        hud = by_offset[pos + 4]
        end = hud.start + 4 + struct.unpack_from(">I", tiles, hud.start)[0]
        if (old != processor or flags != 1 or links(hud)
                or tiles[hud.start + 4:hud.offset] != meta or tiles[hud.end:end] != state):
            raise ValueError("Expected the original unlinked Mechanical display")
        display = tiles[pos:end]
        edits.append((pos, end, run(names.index(b"air"), 1)))
    else:
        packed = zlib.compress(payload(source(name, display=True), bytes(4)), 9)
        display = struct.pack(">HBB", processor, 1, 1) + sized(meta + sized(packed) + state)
    edits.append((start, start + 4, run(block, before) + display + run(block, after)))

    # Apply back to front so that splitting a run never shifts a later edit.
    out = tiles
    for begin, end, data in sorted(edits, reverse=True):
        out = out[:begin] + data + out[end:]
    info = spec.info(name, len(programs), move)
    return prefix, out, tail, processor, info, edits, tiles


def verify(src: Path, dst: Path, *, compact=True):
    """Accept other compression levels only when all code, links and other bytes agree."""
    prefix, expected, tail, processor, info, edits, original = staged(src)
    left, actual, right, _ = parts(dst)
    allow_images = compact and info["profile"] == "sandbar" and "Full" not in dst.parts
    if right != tail or left != prefix and not (allow_images and same_compact_prefix(prefix, left)):
        raise ValueError("Non-tile regions changed")
    wanted = list(mc._programs(expected, processor))
    saved = list(mc._programs(actual, processor))
    if len(saved) != info["wp"] or [p.plain for p in saved] != [p.plain for p in wanted]:
        raise ValueError("Changed scripts, links or processor count")
    streams = [expected[p.offset + 4:p.end] for p in wanted]
    restored = mc._rewrite(actual, saved, streams)
    for begin, end, data in sorted(edits):
        if restored[begin:begin + len(data)] != data:
            raise ValueError("Controller or display placement mismatch")
        restored = restored[:begin] + original[begin:end] + restored[begin + len(data):]
    if restored != original:
        raise ValueError("Unrelated map bytes changed")
    return info


def update(src: Path, dst: Path):
    prefix, tiles, tail, *_ = staged(src)
    with dst.open("xb") as stream:
        stream.write(zlib.compress(prefix + sized(tiles) + tail, 9))
    return verify(src, dst, compact=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--check", action="store_true", help="verify an existing Full or Compact candidate")
    args = parser.parse_args()
    print((verify if args.check else update)(args.source, args.candidate))
