"""Stage the long-range fleet for Tide Bay, Newport or the scripted Strait PvP map."""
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

# Bow to stern: (turret reload offset in ticks, ((spread factor, shell HP), ...)).
# All barrels share the turret clock. Their aim dispersion and CIWS durability differ.
TURRETS = {
    "wake": ((0, ((1.0, 80),)),),
    "flux": ((-1, ((.52, 68),)), (1, ((1.0, 82),))),
    "momentum": (
        (4, ((.40, 265), (1.0, 112))),
        (-2, ((.94, 128), (.46, 118))),
        (2, ((.52, 106), (.88, 275))),
        (-4, ((.82, 122), (.58, 138))),
    ),
    "apex": (
        (4, ((.71, 1680), (.32, 1940), (1.0, 2320))),
        (-4, ((.97, 1860), (.39, 1620), (.65, 2150))),
        (0, ((.60, 2410), (.44, 1740), (.93, 2060))),
    ),
}


def set_barrel(weapon, spread, settings):
    factor, hp = settings
    angle = spread * factor
    weapon["inaccuracy"] = round(angle, 5)
    # Artillery only deals splash. Interceptors deplete its direct damage.
    # Keep most of the range variation in velocity to limit arrival jitter.
    depth = round(1.6 * math.tan(math.radians(angle)), 5)
    weapon["bullet"].update(damage=hp, velocityScaleRandMin=1 - depth, velocityScaleRandMax=1 + depth,
                            lifeScaleRandMin=.9925, lifeScaleRandMax=1.0075)
    frag = weapon["bullet"].get("fragBullet")
    if frag and frag.get("status") == "dp-naval-fire":
        frag["statusDuration"] = 1200


def split_turret(weapon, spread, base_reload, turret, extra):
    offset, barrels = turret
    weapon["reload"] = base_reload + offset
    if len(barrels) == 1:
        set_barrel(weapon, spread, barrels[0])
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
        set_barrel(gun, spread, settings)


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
            split_turret(weapon, spread, base_reload, TURRETS[name][main], extra)
            main += 1
        elif mount == "flux-tubes":
            # Budget at most 12 pulses over the full run, in steps of the standard interval.
            lifetime = 136 * 8 / bullet["speed"]
            step = bullet["trailInterval"]
            interval = step * math.ceil(lifetime / (12 * step))
            # 18,000 HP / 24 armor: six direct hits sink Apex even without flooding.
            # Five plus a full 15 s flood leave it afloat.
            bullet.update(lifetime=lifetime, damage=3050, trailInterval=interval, statusDuration=900)
        elif mount == "momentum-ciws":
            bullet.update(damage=250, lifetime=36 * 8 / bullet["speed"])
        elif mount == "tide-aa":
            bullet.update(lifetime=round(56 * 8 / bullet["speed"], 3), splashDamage=90, splashDamageRadius=56, explodeRange=34)
        elif mount == "flux-gun" and name == "apex":
            weapon.update(inaccuracy=4)
            bullet.update(lifetime=80 * 8 / bullet["speed"], damage=75)
        elif mount == "frontier-catapult":
            weapon["reload"] = 340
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
                ab["spawnTime"] = 960.0
    assert main == {"wake": 1, "flux": 2, "momentum": 4, "apex": 3, "frontier": 1}[name]
    # Reload lights, anti-air and point defense depend on existing indices.
    ship["weapons"].extend(extra)


def configure_sub(sub):
    sub.update(health=650, armor=2, speed=0.78)
    weapon = sub["weapons"][0]
    weapon.update(reload=210.0, shootStatusDuration=220.0)
    weapon["bullet"].update(damage=600.0, speed=2.0, lifetime=224.0, homingRange=64.0, statusDuration=900)


def configure_saiun(jet):
    jet.update(health=320.0)
    jet["weapons"][0]["bullet"].update(damage=60.0, statusDuration=1200.0)
    bomb = jet["weapons"][2]["bullet"]
    bomb["splashDamage"] = 520.0
    bomb["fragBullet"]["statusDuration"] = 900.0


def configure_equinox(jet):
    jet.update(health=220.0)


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


def sprite_key(data, kind="unit"):
    return kind + "_" + base64.b32encode(hashlib.sha256(data).digest()).decode().rstrip("=")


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


def network_visual(shell):
    """A client can fly and intercept the shell, but only a host packet plays the impact."""
    # EmptyBulletType runs despawn effects at its exact spawn position. The railgun's
    # lightning already has a non-colliding, zero-damage type. Never copy the fire frag.
    impact = dict(type="EmptyBulletType", speed=0, lifetime=1, damage=0, collides=False,
                  absorbable=False, hittable=False, despawnHit=True, setDefaults=False,
                  hitShake=1, hitSound="explosionArtillery")
    for key in ("hitColor", "hitEffect", "hitShake", "hitSound", "despawnEffect", "despawnSound",
                "lightning", "lightningLength", "lightningLengthRand", "lightningDamage",
                "lightningColor", "lightningType"):
        if key in shell:
            impact[key] = shell[key]
    flight = dict(type="ArtilleryBulletType", collides=False, collidesTiles=False, collidesAir=False,
                  hittable=True, keepVelocity=False, setDefaults=False, despawnHit=False,
                  hitEffect="none", despawnEffect="none", hitSound="none", hitShake=0,
                  fragOnHit=False, fragOnDespawn=False, fragOnAbsorb=False, fragBullets=0,
                  fragBullet=impact)
    for key in ("damage", "speed", "lifetime", "scaleLife", "width", "height", "shrinkInterp",
                "trailInterp", "trailRotation", "trailMult", "trailSize", "trailLength", "trailWidth",
                "trailColor", "trailEffect", "frontColor", "backColor", "hitColor"):
        if key in shell:
            flight[key] = shell[key]
    return flight


def network_tube(torpedo):
    """Keep steering and launch effects local. Only the server creates the live torpedo."""
    assert torpedo["type"] == "BasicBulletType" and torpedo["underwater"] and not torpedo["keepVelocity"]
    inert = dict(damage=0, collides=False, collidesAir=False, collidesGround=False,
                 collidesTiles=False, absorbable=False, hittable=False, keepVelocity=False,
                 setDefaults=False, hitEffect="none", hitSound="none", despawnEffect="none",
                 fragBullets=0, fragOnHit=False, fragOnAbsorb=False, fragOnDespawn=False)
    impact = dict(inert, type="EmptyBulletType", speed=0, lifetime=1, despawnHit=True,
                  hitColor=torpedo["hitColor"], hitEffect=torpedo["hitEffect"], hitShake=torpedo["hitShake"])
    splash = dict(inert, type="EmptyBulletType", speed=0, lifetime=1, despawnEffect=torpedo["despawnEffect"])
    # Short visual runs never collide or roll flooding. A per-tick chance keeps bubbles
    # sparse even when a new run starts with a fresh or pooled trail timer.
    flight = dict(inert, type="BasicBulletType", fragBullet=impact, lightning=0, lightningType=splash,
                  trailChance=1 / torpedo["trailInterval"], trailInterval=0)
    for key in ("sprite", "width", "height", "shrinkX", "shrinkY", "frontColor", "backColor",
                "speed", "lifetime", "underwater", "trailLength", "trailSpread", "trailEffect"):
        flight[key] = torpedo[key]
    # collidesGround is also the original weapon's targeting flag. collides stays false.
    return dict(inert, type="EmptyBulletType", underwater=True, collidesGround=True,
                speed=torpedo["speed"], lifetime=torpedo["lifetime"], hitColor=torpedo["hitColor"],
                shootEffect=torpedo["shootEffect"], smokeEffect=torpedo["smokeEffect"],
                fragBullet=torpedo, lightning=0, lightningType=flight)


def network_guns(ship):
    """The scripted PvP map samples one invisible shot per barrel.

    The server releases its nested artillery type with the already sampled velocity
    and lifetime. Clients run the local muzzle animation but never spawn that shell
    themselves. Keep the real shell in map data so its network ID exists on both ends.
    """
    for weapon in ship["weapons"]:
        shell = weapon.get("bullet", {})
        if weapon.get("name") == "flux-tubes":
            weapon["bullet"] = network_tube(shell)
            continue
        if shell.get("type") != "ArtilleryBulletType":
            continue
        proxy = dict(type="EmptyBulletType", damage=0, splashDamage=0, collides=False,
                     collidesAir=False, collidesGround=False, collidesTiles=False,
                     absorbable=False, hittable=False, hitEffect="none", despawnEffect="none",
                     hitSound="none", fragBullets=0, fragOnHit=False, fragOnDespawn=False,
                     fragOnAbsorb=False, fragBullet=shell)
        for key in ("speed", "lifetime", "scaleLife", "keepVelocity", "hitColor", "shootEffect",
                    "smokeEffect", "velocityScaleRandMin", "velocityScaleRandMax",
                    "lifeScaleRandMin", "lifeScaleRandMax"):
            if key in shell:
                proxy[key] = shell[key]
        shell.update(keepVelocity=False, velocityScaleRandMin=1, velocityScaleRandMax=1,
                     lifeScaleRandMin=1, lifeScaleRandMax=1)
        # Register a second nested type without creating it from the local muzzle.
        # Only the script sends this type and its disabled frag to connected clients.
        proxy.update(lightning=0, lightningType=network_visual(shell))
        weapon["bullet"] = proxy


def strait_vision(target, cache):
    # All units reachable on this map must leave spotting to the server. In particular
    # the carrier's aircraft and wreck would otherwise get the game's default vision.
    for name in (*FLEET, "cyanonorm", "frontier-saiun", "frontier-equinox", "frontier-wreck"):
        rewrite_unit(target, cache, name, lambda unit: unit.update(fogRadius=0), exact_cache=False)

    # The spotting player owns this stationary flying unit. The script moves it to a
    # visible point of the enemy hull, or parks it on its own core when contact is lost.
    vision = dict(
        type="flying", flying=True, fogRadius=1, hitSize=1, speed=0, rotateSpeed=0, wobble=False,
        hidden=True, hideDatabase=True, hoverable=False, playerControllable=False, logicControllable=False,
        useUnitCap=False, isEnemy=False, allowedInPayloads=False, physics=False,
        killable=False, hittable=False, targetable=False, targetAir=False, targetGround=False,
        autoFindTarget=False, canAttack=False, weapons=[], abilities=[],
        drawBody=False, drawCell=False, drawItems=False, drawShields=False, drawSoftShadow=False,
        drawMinimap=False, outlines=False, engineSize=0, trailLength=0, lightRadius=0, lightOpacity=0,
        createWreck=False, createScorch=False, deathShake=0, deathSound="none", loopSound="none",
        deathExplosionEffect="none", fallEffect="none", fallEngineEffect="none",
    )
    (target / "content/units/strait-vision.json").write_text(
        json.dumps(vision, indent=2) + "\n", encoding="utf-8", newline="\n")
    # Reuse the transparent 1x1 hull so no shadow or unit icon can reveal the spotter.
    shutil.copyfile(target / "sprites/apex-sinking.png", target / "sprites/strait-vision.png")


def stage(output, strait=False):
    source, target = ROOT / "assets", output.resolve() / "assets"
    if source in target.parents or target.exists():
        raise ValueError("Choose a fresh output directory outside assets")
    shutil.copytree(source, target)
    cache = target / "sprites/generated"
    for name in FLEET:
        rewrite_unit(target, cache, name, lambda unit, n=name: configure(n, unit))
        if strait and name in TURRETS:
            rewrite_unit(target, cache, name, network_guns)
    rewrite_unit(target, cache, "cyanonorm", configure_sub, exact_cache=False)
    rewrite_unit(target, cache, "frontier-saiun", configure_saiun, exact_cache=False)
    rewrite_unit(target, cache, "frontier-equinox", configure_equinox, exact_cache=False)
    if strait:
        strait_vision(target, cache)
    configure_statuses(target)
    print(target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="Staging root, e.g. dist/fleet-duel")
    parser.add_argument("--strait", action="store_true", help="Server-controlled guns and spotting for Strait PvP")
    args = parser.parse_args()
    stage(args.output, args.strait)
