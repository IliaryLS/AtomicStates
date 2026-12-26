"""Stage the long-range fleet for TideBay without changing standard assets or content IDs."""
import argparse
import base64
import hashlib
import json
import math
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

# HP, armor, speed, hull turn rate, range (tiles), main gun power, dispersion (degrees)
FLEET = {
    "wake": (550, 2, .84, 1.75, 112, 80, 2.5),
    "flux": (1400, 3, 1.03, 2.25, 144, 63, 3),
    "momentum": (4800, 8, .66, 1.35, 192, 128, 3.3),
    "apex": (15000, 18, .43, .58, 256, 680, 4.1),
    "frontier": (32000, 19, .35, .38, 256, None, None),
}


def configure(name, ship):
    hp, armor, speed, turn, reach, power, spread = FLEET[name]
    assert speed < ship["speed"] and turn < ship["rotateSpeed"]
    ship.update(health=hp, armor=armor, speed=speed, rotateSpeed=turn,
                range=reach * 8, maxRange=reach * 8)
    main = 0
    for weapon in ship["weapons"]:
        mount = weapon.get("name")
        if weapon.get("type") == "RepairBeamWeapon":
            continue
        bullet = weapon["bullet"]
        if mount in {"wake-weapon", "momentum-gun", "apex-gun"} or (
                name == "flux" and mount == "flux-gun"):
            assert bullet["type"] == "ArtilleryBulletType"
            weapon["inaccuracy"] = spread
            # Keep scaleLife for range finding. Vary muzzle velocity, never flight
            # time, to place short and long rounds in the same arriving salvo.
            depth = round(1.6 * math.tan(math.radians(spread)), 5)
            bullet.update(lifetime=reach * 8 / bullet["speed"], damage=power, splashDamage=power,
                          velocityScaleRandMin=1 - depth, velocityScaleRandMax=1 + depth)
            if mount in {"momentum-gun", "apex-gun"}:
                weapon["shoot"].pop("firstShotDelay", None)
                weapon["shoot"].pop("shotDelay", None)
            main += 1
        elif mount == "flux-tubes":
            # Budget at most 12 pulses over the full run, in steps of the standard interval.
            lifetime = 136 * 8 / bullet["speed"]
            step = bullet["trailInterval"]
            interval = step * math.ceil(lifetime / (12 * step))
            bullet.update(lifetime=lifetime, damage=2800, trailInterval=interval)
        elif mount == "momentum-ciws":
            bullet.update(damage=200, lifetime=36 * 8 / bullet["speed"])
        elif mount == "tide-aa":
            bullet.update(lifetime=48 * 8 / bullet["speed"])
        elif mount == "flux-gun" and name == "apex":
            weapon.update(inaccuracy=4)
            bullet.update(lifetime=80 * 8 / bullet["speed"], damage=63)
        elif mount == "frontier-catapult":
            weapon["reload"] = 125
            bullet.update(rangeOverride=reach * 8)
            main += 1
        elif mount == "frontier-pointdefence":
            bullet.update(rangeOverride=40 * 8, maxRange=40 * 8)
        elif mount == "frontier-annealing":
            bullet["length"] = 40 * 8
        elif mount == "dc-thrower":
            weapon["reload"] = 55
            bullet.update(rangeOverride=96, maxRange=96, lifetime=96, splashDamage=120)
        elif name == "wake" and not mount:
            bullet.update(rangeOverride=320, splashDamageRadius=320)
            bullet["hitEffect"]["sizeTo"] = 320
    assert main == {"wake": 1, "flux": 2, "momentum": 4, "apex": 3, "frontier": 1}[name]


def sprite_key(data):
    return "unit_" + base64.b32encode(hashlib.sha256(data).digest()).decode().rstrip("=")


def stage(output):
    source, target = ROOT / "assets", output.resolve() / "assets"
    if source in target.parents or target.exists():
        raise ValueError("Choose a fresh output directory outside assets")
    shutil.copytree(source, target)
    cache = target / "sprites/generated"
    for name in FLEET:
        path = target / f"content/units/{name}.json"
        original = path.read_bytes()
        ship = json.loads(original)
        configure(name, ship)
        data = (json.dumps(ship, ensure_ascii=False, indent=2) + "\n").encode()
        # No graphic or mounting changes. Mindustry keys generated sprites by definition bytes.
        old = cache / sprite_key(original)
        if not (old / f"{name}.png").is_file():
            raise ValueError(f"Missing generated sprite for {name}")
        old.rename(cache / sprite_key(data))
        path.write_bytes(data)
    print(target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="Staging root, e.g. dist/fleet-duel")
    stage(parser.parse_args().output)
