"""Build both MBO requests from the terrain exported by RuinClusters.java.

Run with an MBO checkout on disk. Only files in the specified work directory
are written. The original map and MBO checkout are not modified.
"""
import argparse
import csv
import json
from dataclasses import asdict
from pathlib import Path
import sys


def job(rows, front):
    if front:
        name, mode, bounds = "front", "compact", (370, 28, 423, 52)
        core, gun = ("core-foundation", 414, 41), ("ripple", 379, 37)
        ammo, rate, factory = "graphite", .6, "multi-press"
        supplies = ["coal"]
    else:
        name, mode, bounds = "rear", "short", (792, 36, 823, 57)
        core, gun = ("core-nucleus", 813, 45), ("foreshadow", 799, 45)
        ammo, rate, factory = "surge-alloy", 1.5, "surge-smelter"
        supplies = ["copper", "lead", "titanium", "silicon"]
    x1, y1, x2, y2 = bounds
    for block, x, y in (core, gun):
        if rows[x, y]["block"] != block:
            raise ValueError(f"Map changed at {(x, y)}")
    tiles = [dict(x=x-x1, y=y-y1, block=b) for b, x, y in (core, gun)]
    # Only the existing cuttable northern grid may energize the two sites.
    nodes = [(383, 41), (395, 46)] if front else [(795, 50), (807, 56), (819, 56)]
    power = dict(node="power-node-large", roots=[], insulated=[], new_only=True)
    for x, y in nodes:
        row = rows[x, y]
        if row["block"] != "power-node-large" or int(row["slots"]) < 0:
            raise ValueError(f"Missing grid anchor at {(x, y)}")
        tiles.append(dict(block=row["block"], x=x-x1, y=y-y1))
        power["roots"].append(dict(at=[x-x1, y-y1], slots=int(row["slots"])))
    data = dict(name="Lost Ring " + name, width=x2-x1+1, height=y2-y1+1,
                tiles=tiles, water=[], blocked=[], power=power, supply_mode="hybrid", cluster_mode=mode, cluster_trials=64,
                requests=[dict(at=[gun[1]-x1, gun[2]-y1], item=ammo, rate=rate)],
                force={ammo: factory}, offers=[
                    dict(at=[core[1]-x1, core[2]-y1], item=item, rate=7) for item in supplies])
    # Model remaining logistics as actual neighbours, so new lines cannot
    # side-load them. Reserve all other footprints, deposits and non-buildable land.
    for x in range(x1, x2 + 1):
        for y in range(y1, y2 + 1):
            r, p = rows[x, y], [x-x1, y-y1]
            b = r["block"]
            if r["insulated"] == "true":
                power["insulated"].append(p)
            if b in (core[0], gun[0]) or (x, y) in nodes:
                continue
            if b in ("unloader", "titanium-conveyor", "router", "bridge-conveyor"):
                tiles.append(dict(block=b, x=p[0], y=p[1], rotation=int(r["rotation"])))
            elif b != "air" or r["resource"] != "-":
                data["blocked"].append(p)
            elif r["water"] == "true":
                data["water"].append(p)
            elif r["buildable"] == "false":
                data["blocked"].append(p)
    return name, data, x1, y1


def save(path, doc):
    path.write_text(json.dumps(doc, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--compare", action="store_true", help="Also score the other policy on each site")
    modes = ("factory", "belt", "hybrid")
    parser.add_argument("--supply-mode", choices=modes, default="hybrid")
    parser.add_argument("workdir", type=Path)
    parser.add_argument("mbo", type=Path, help="MBO checkout with mbo.cluster")
    args = parser.parse_args()
    sys.path.insert(0, str(args.mbo.resolve()))
    from mbo.gamedata import GameData
    from mbo.belt_router import plan

    gd, folder = GameData(), args.workdir
    with (folder / "terrain.tsv").open(encoding="utf-8") as f:
        rows = {(int(r["x"]), int(r["y"])): r for r in csv.DictReader(f, delimiter="\t")}
    placements, links = [], []
    for front in (True, False):
        name, data, ox, oy = job(rows, front)
        data["supply_mode"] = args.supply_mode
        _, added, report = plan(data, gd)
        save(folder / f"{name}.json", data)
        save(folder / f"{name}-report.json", report)
        search = report["cluster"]
        print(name, (ox, oy), search["tried"], search["distinct"], search["best"])
        print(report["logistics"], report["power"])
        links.extend([x+ox, y+oy, tx+ox, ty+oy] for x, y, tx, ty in report["power"]["links"])
        for tile in added:
            spec = asdict(tile)
            x, y = tile.x + ox, tile.y + oy
            spec.update(x=x, y=y, size=gd.size(tile.block))
            if tile.block in ("unloader", "sorter", "inverted-sorter") and tile.config:
                spec["filter"] = gd.item_name(tile.config["id"])
            if tile.block == "bridge-conveyor" and tile.config:
                dx, dy = tile.config["__point__"]
                spec["link"] = [x+dx, y+dy]
            placements.append(spec)
        if args.compare:
            for mode in modes:
                if mode == args.supply_mode:
                    continue
                _, _, result = plan(data | {"supply_mode": mode}, gd)
                save(folder / f"{name}-{mode}.json", result)
                print(name, mode, result["cluster"]["best"], result["logistics"])
            alternative = data | {"cluster_mode": "short" if front else "compact"}
            _, _, other = plan(alternative, gd)
            save(folder / f"{name}-alternative.json", other)
            print(name, alternative["cluster_mode"], other["cluster"]["best"])
    save(folder / "install.json", dict(placements=placements, power=links, supply_mode=args.supply_mode,
                                      stock=dict(coal=660, copper=960, lead=1280, titanium=640)))


if __name__ == "__main__":
    main()
