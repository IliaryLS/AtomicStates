"""Guard map-specific fleets when replacing the common Atomic States pack."""
import argparse
import io
import json
from pathlib import Path
import struct
import zlib

if __package__:
    from .atomic_dp import assemble
    from . import tide_duel
    from .prepare_mechanical_map import plain, number, utf
else:
    from atomic_dp import assemble
    import tide_duel
    from prepare_mechanical_map import plain, number, utf


ROOT = Path(__file__).resolve().parents[1]
# Use the title inside the save. Server filenames and release filenames differ.
NEWPORT = "保卫纽波特海军基地-远海行动.msav"
CITY = "S-恒存城-远海试验版.msav"
WOWS = "S-保卫纽波特海军基地-WOWS行动.msav"
STRAIT = "P-远海对决-三汐海峡.msav"
PROFILES = {
    "原子物态 · 保卫纽波特海军基地 · WOWS 行动": WOWS,
    "原子物态 · 三汐海峡 · 远海对决": STRAIT,
    "保卫纽波特海军基地 · 原子物态-远海行动": NEWPORT,
    "原子物态 · 保卫纽波特海军基地 · 远海行动": NEWPORT,
    "恒存城 · 远海试验": CITY,
    "原子物态 · 试航湾 · 远海对决": "试航湾-远海对决.msav",
}


def profile(header):
    tags = io.BytesIO(header[len(assemble.HEADER) + 4:])
    metadata = {utf(tags): utf(tags) for _ in range(number(tags, 2))}
    name = plain(metadata.get(b"name", b"").decode("utf-8", "replace"))
    role = PROFILES.get(name)
    rules = metadata.get(b"rules", b"")
    if b"@mapScript" in rules and b"430185" in rules:
        expected = [r for tag, r in ((b"newport-v1", WOWS), (b"strait-v1", STRAIT)) if tag in rules]
        if len(expected) != 1 or role not in (None, expected[0]):
            raise ValueError(f"{name}: inconsistent 430185 map profile")
        return expected[0]
    if role in (WOWS, STRAIT):
        raise ValueError(f"{name}: missing 430185 binding")
    return role


def definitions(role):
    # The city scenario predates the diving buff and has its own carrier balance.
    units = [*tide_duel.FLEET, "cyanonorm", "frontier-saiun", "frontier-equinox"]
    if role in (STRAIT, WOWS):
        units.append("frontier-wreck")
    for name in units:
        yield "unit", name
    for name in ("naval-fire", "flooding", "diving"):
        if role != CITY or name != "diving":
            yield "status", name


def check_fleet(role, entries, *, restore=False):
    raw, start, end = assemble._read_map((ROOT / "maps" / role).read_bytes())
    reference = assemble._entries(raw[start + 4:end])
    if role in (WOWS, STRAIT):
        patch = "patch-newport-wows-core.json" if role == WOWS else "patch-strait-core.json"
        if (0, patch) not in entries or (1, "strait-vision.json") not in entries:
            raise ValueError(f"{role}: missing server patch or spotting unit")
    moved = {}
    result = entries.copy()
    for kind, name in definitions(role):
        key = (1, name + ".json")
        if key not in entries or entries[key][0] != reference[key][0]:
            raise ValueError(f"{role}: missing or incompatible {name}")
        actual, expected = entries[key][1], reference[key][1]
        if role in (WOWS, STRAIT) and name in tide_duel.TURRETS:
            bullets = [gun.get("bullet", {}) for gun in json.loads(expected)["weapons"]]
            guns = sum(b.get("type") == "EmptyBulletType" and not b.get("underwater")
                       and b.get("fragBullet", {}).get("type") == "ArtilleryBulletType" for b in bullets)
            if guns != sum(len(barrels) for _, barrels in tide_duel.TURRETS[name]):
                raise ValueError(f"{role}: invalid reference guns for {name}")
        old = tide_duel.sprite_key(actual, kind)
        if (3, f"generated/{old}/{name}.png") not in entries:
            raise ValueError(f"{role}: missing generated sprite for {name}")
        if actual == expected:
            continue
        stock = ROOT / "assets/content" / ("units" if kind == "unit" else "statuses") / key[1]
        if not restore or actual != stock.read_bytes():
            raise ValueError(f"{role}: mismatched fleet definition {name}, check tools/tide_profiles.py")
        result[key] = reference[key]
        # Keep the current image bytes, including any lossless PNG optimization.
        moved[old] = tide_duel.sprite_key(expected, kind)
    if not moved:
        return entries
    updated = {}
    for (kind, name), value in result.items():
        if kind == 3 and name.startswith("generated/"):
            folder, sep, rest = name[len("generated/"):].partition("/")
            if folder in moved:
                name = "generated/" + moved[folder] + sep + rest
        if (kind, name) in updated:
            raise ValueError(f"{role}: duplicate {name}")
        updated[kind, name] = value
    return updated


def process(path, *, restore=False):
    data = path.read_bytes()
    raw, start, end = assemble._read_map(data)
    role = profile(raw[:start])
    if role is None:
        if restore:
            raise ValueError(f"{path.name}: unknown map")
        return data
    entries = assemble._entries(raw[start + 4:end])
    updated = check_fleet(role, entries, restore=restore)
    if updated is entries:
        return data
    region = assemble._encode(updated)
    return zlib.compress(raw[:start] + struct.pack(">I", len(region)) + region + raw[end:], 9)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("maps", type=Path, nargs="+")
    parser.add_argument("--restore-to", type=Path, help="write corrected copies, accepting only known stock definitions")
    args = parser.parse_args()
    for path in args.maps:
        data = process(path, restore=args.restore_to is not None)
        if args.restore_to is not None:
            args.restore_to.mkdir(exist_ok=True, parents=True)
            with (args.restore_to / path.name).open("xb") as output:
                output.write(data)
        print(path.name, len(data))
