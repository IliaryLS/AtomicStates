"""Stage the long-range WOWS-balanced fleet for TideBay without changing standard assets or content IDs."""
import argparse
import base64
import copy
import hashlib
import json
import math
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

# HP, armor, speed, hull turn rate, range (tiles), main gun power, dispersion (degrees), base reload (ticks)
FLEET = {
    "wake": (750, 3, .84, 1.75, 112, 80, 2.5, 80),
    "flux": (1800, 4, 1.03, 2.25, 144, 75, 3, 120),
    "momentum": (5600, 9, .66, 1.35, 192, 135, 3.3, 230),
    "apex": (18000, 24, .43, .58, 256, 760, 4.1, 600),
    "frontier": (16000, 12, .35, .38, 256, None, None, None),
}

# Per barrel (angle fraction, reload offset in ticks, interception HP).
# Turrets run bow to stern. The visible mount goes first and reloads last
# so a green lamp denotes a fully ready turret after a simultaneous salvo.
# Interception HP is tuned against 250-damage CIWS (Momentum: 1-2 hits, Apex railgun: 7-10 hits).
BARRELS = {
    "wake": (((1.0, 0, 80),),),
    "flux": (((.52, -1, 68),), ((1.0, 1, 82),)),
    "momentum": (
        ((.40, 4, 265), (1.0, -4, 112)),
        ((.94, 2, 128), (.46, -2, 118)),
        ((.52, 1, 106), (.88, -1, 275)),
        ((.82, 3, 122), (.58, -3, 138)),
    ),
    "apex": (
        ((.71, 4, 1680), (.32, -4, 1940), (1.0, 0, 2320)),
        ((.97, 3, 1860), (.39, -2, 1620), (.65, -1, 2150)),
        ((.60, 2, 2410), (.44, 1, 1740), (.93, -3, 2060)),
    ),
}


def set_barrel(weapon, spread, base_reload, settings):
    factor, offset, hp = settings
    angle = spread * factor
    weapon["inaccuracy"] = round(angle, 5)
    weapon["reload"] = base_reload + offset
    # Artillery only deals splash. Interceptors deplete its direct damage.
    # Keep most of the range variation in velocity to limit arrival jitter.
    depth = round(1.6 * math.tan(math.radians(angle)), 5)
    weapon["bullet"].update(damage=hp, velocityScaleRandMin=1 - depth, velocityScaleRandMax=1 + depth,
                            lifeScaleRandMin=.9925, lifeScaleRandMax=1.0075)
    frag = weapon["bullet"].get("fragBullet")
    if frag and frag.get("status") == "dp-naval-fire":
        frag["statusDuration"] = 1200


def split_turret(weapon, spread, base_reload, barrels, extra):
    if len(barrels) == 1:
        set_barrel(weapon, spread, base_reload, barrels[0])
        return

    # ShootBarrel has offsets but shares one accuracy value. Keep one drawn
    # mount per turret and give its other barrels the same pivot and controls.
    pattern = weapon["shoot"]
    offsets = pattern["barrels"]
    assert pattern["type"] == "ShootBarrel" and pattern["shots"] == len(barrels)
    assert len(offsets) == 3 * len(barrels) and not weapon["mirror"]
    for index, settings in enumerate(barrels):
        gun = weapon if index == 0 else copy.deepcopy(weapon)
        if index:
            gun.pop("name")
            gun["display"] = False
            extra.append(gun)
        gun["shoot"] = dict(type="ShootBarrel", shots=1, barrels=offsets[3*index:3*index+3])
        set_barrel(gun, spread, base_reload, settings)


def configure(name, ship):
    hp, armor, speed, turn, reach, power, spread, base_reload = FLEET[name]
    assert speed < ship["speed"] and turn < ship["rotateSpeed"]
    ship.update(health=hp, armor=armor, speed=speed, rotateSpeed=turn,
                range=reach * 8, maxRange=reach * 8)
    main = 0
    extra = []
    for weapon in ship["weapons"]:
        mount = weapon.get("name")
        if weapon.get("type") == "RepairBeamWeapon":
            continue
        bullet = weapon["bullet"]
        if mount in {"wake-weapon", "momentum-gun", "apex-gun"} or (
                name == "flux" and mount == "flux-gun"):
            assert bullet["type"] == "ArtilleryBulletType" and not bullet["collides"] and bullet["despawnHit"]
            bullet.update(lifetime=reach * 8 / bullet["speed"], splashDamage=power)
            split_turret(weapon, spread, base_reload, BARRELS[name][main], extra)
            main += 1
        elif mount == "flux-tubes":
            # Budget at most 12 pulses over the full run, in steps of the standard interval.
            lifetime = 136 * 8 / bullet["speed"]
            step = bullet["trailInterval"]
            interval = step * math.ceil(lifetime / (12 * step))
            bullet.update(lifetime=lifetime, damage=3250, trailInterval=interval, statusDuration=900)
        elif mount == "momentum-ciws":
            bullet.update(damage=250, lifetime=36 * 8 / bullet["speed"])
        elif mount == "tide-aa":
            bullet.update(lifetime=round(56 * 8 / bullet["speed"], 3), splashDamage=90, splashDamageRadius=56, explodeRange=34)
        elif mount == "flux-gun" and name == "apex":
            weapon.update(inaccuracy=4)
            bullet.update(lifetime=80 * 8 / bullet["speed"], damage=75)
        elif mount == "frontier-catapult":
            weapon["reload"] = 240
            bullet.update(rangeOverride=reach * 8)
            main += 1
        elif mount == "frontier-pointdefence":
            bullet.update(rangeOverride=40 * 8, maxRange=40 * 8)
        elif mount == "frontier-annealing":
            bullet["length"] = 40 * 8
            bullet["statusDuration"] = 720.0
        elif mount == "dc-thrower":
            weapon["reload"] = 55
            charge = bullet["bullets"][0]
            fuse = charge["fragBullet"]
            blast = fuse["fragBullet"]
            bullet.update(rangeOverride=96, maxRange=96, speed=round(96 / (96 + fuse["lifetime"]), 5))
            charge.update(rangeOverride=96, maxRange=96, lifetime=96)
            blast.update(splashDamage=120)
        elif name == "wake" and not mount:
            bullet.update(rangeOverride=320, splashDamageRadius=320)
            bullet["hitEffect"]["sizeTo"] = 320
    if name == "frontier":
        for ab in ship.get("abilities", []):
            if ab.get("type") == "UnitSpawnAbility" and ab.get("unit") == "dp-frontier-equinox":
                ab["spawnTime"] = 780.0
    assert main == {"wake": 1, "flux": 2, "momentum": 4, "apex": 3, "frontier": 1}[name]
    # Reload lights, anti-air and point defense depend on existing indices.
    ship["weapons"].extend(extra)


def configure_sub(sub):
    sub.update(health=650, armor=2, speed=0.78)
    weapon = sub["weapons"][0]
    weapon.update(reload=210.0, shootStatusDuration=220.0)
    weapon["bullet"].update(splashDamage=900.0, speed=2.0, lifetime=224.0, homingRange=64.0, statusDuration=900)


def configure_saiun(jet):
    jet.update(health=900.0)
    jet["weapons"][0]["bullet"].update(damage=110.0, statusDuration=1200.0)
    jet["weapons"][2]["bullet"].update(splashDamage=950.0, statusDuration=900.0)


def configure_equinox(jet):
    jet.update(health=650.0)


def configure_statuses(target):
    # WOWS mode: diving grants full damage immunity (surface gunfire/torpedoes deal ~0),
    # while sonar/depth charges strip Diving via Echoing.
    diving_path = target / "content/statuses/diving.json"
    diving = json.loads(diving_path.read_bytes())
    diving["healthMultiplier"] = 1000000.0
    diving_path.write_bytes((json.dumps(diving, ensure_ascii=False, indent=2) + "\n").encode())

    # WOWS naval fire: 60 DPS armor-piercing (1200 damage over 20s).
    fire_path = target / "content/statuses/naval-fire.json"
    fire = json.loads(fire_path.read_bytes())
    fire["damage"] = 1.0
    fire_path.write_bytes((json.dumps(fire, ensure_ascii=False, indent=2) + "\n").encode())

    # WOWS flooding: 96 DPS armor-piercing (1440 damage over 15s) + 25% speed loss.
    flood_path = target / "content/statuses/flooding.json"
    flood = json.loads(flood_path.read_bytes())
    flood["damage"] = 1.6
    flood["speedMultiplier"] = 0.75
    flood_path.write_bytes((json.dumps(flood, ensure_ascii=False, indent=2) + "\n").encode())


def sprite_key(data):
    return "unit_" + base64.b32encode(hashlib.sha256(data).digest()).decode().rstrip("=")


def rewrite_unit(target, cache, name, updater, exact_cache=True):
    path = target / f"content/units/{name}.json"
    original = path.read_bytes()
    unit = json.loads(original)
    updater(unit)
    data = (json.dumps(unit, ensure_ascii=False, indent=2) + "\n").encode()
    # Visible mounts are unchanged. Sprites are keyed by the full definition bytes.
    old = cache / sprite_key(original)
    if not (old / f"{name}.png").is_file():
        if exact_cache:
            raise ValueError(f"Missing generated sprite for {name}")
        matches = [p for p in cache.iterdir() if p.is_dir() and (p / f"{name}.png").is_file()]
        if len(matches) != 1:
            raise ValueError(f"Missing generated sprite for {name}")
        old = matches[0]
    old.rename(cache / sprite_key(data))
    path.write_bytes(data)


def stage(output):
    source, target = ROOT / "assets", output.resolve() / "assets"
    if source in target.parents or target.exists():
        raise ValueError("Choose a fresh output directory outside assets")
    shutil.copytree(source, target)
    cache = target / "sprites/generated"
    for name in FLEET:
        rewrite_unit(target, cache, name, lambda unit, n=name: configure(n, unit))
    rewrite_unit(target, cache, "cyanonorm", configure_sub, exact_cache=False)
    rewrite_unit(target, cache, "frontier-saiun", configure_saiun, exact_cache=False)
    rewrite_unit(target, cache, "frontier-equinox", configure_equinox, exact_cache=False)
    configure_statuses(target)
    print(target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="Staging root, e.g. dist/fleet-duel")
    stage(parser.parse_args().output)
