"""Measure full deployments exported by FractalCheck and plot the three layouts."""
import argparse
import csv
import math
from collections import defaultdict
from pathlib import Path

SAMPLES = 20  # per tile, including the origin
RADIUS = 15
BLAST = 3
HALF_WIDTH = 0.75
LAYOUTS = {"old": "上版三叉", "compact": "等半径三叉", "spiral": "回旋三叉"}


def trajectories(tsv):
    tracks = defaultdict(lambda: defaultdict(list))
    with tsv.open(encoding="utf-8") as source:
        for row in csv.DictReader(source, delimiter="\t"):
            if row["cut"] != "0" or row["stage"] == "0":
                continue
            key = int(row["stage"]), int(row["id"])
            tracks[row["kind"]][key].append((float(row["x"]), float(row["y"])))
    for name in LAYOUTS:
        paths = tracks[name]
        edges = [(p[0], p[-1]) for (stage, _), p in paths.items() if stage < 4]
        nodes = [p[0] for (stage, _), p in paths.items() if stage == 4]
        if len(edges) != 39 or len(nodes) != 27:
            raise ValueError(f"{name}: expected 39 straight segments and 27 oscillators")
        yield name, edges, nodes


def samples(a, b, width):
    """Grid points in a capsule. For a disk, give the same endpoint twice."""
    x, y = a
    u, v = b
    dx, dy = u - x, v - y
    length2 = dx * dx + dy * dy

    def span(lo, hi):
        return range(math.ceil((min(lo, hi) - width) * SAMPLES),
                     math.floor((max(lo, hi) + width) * SAMPLES) + 1)

    for i in span(x, u):
        for j in span(y, v):
            if i * i + j * j > (RADIUS * SAMPLES) ** 2:
                continue
            rx, ry = i / SAMPLES - x, j / SAMPLES - y
            t = min(1, max(0, (rx * dx + ry * dy) / length2)) if length2 else 0
            if (rx - t * dx) ** 2 + (ry - t * dy) ** 2 <= width ** 2:
                yield i, j


def panel(index, name, edges, nodes, total):
    blast, overlap, sweep = set(), set(), set()
    for p in nodes:
        disk = set(samples(p, p, BLAST))
        overlap.update(blast & disk)
        blast.update(disk)
    for a, b in edges:
        sweep.update(samples(a, b, HALF_WIDTH))
    radii = [math.hypot(x, y) for x, y in nodes]
    first, last = min(radii), max(radii)
    pct = len(blast) / total
    combined = len(blast | sweep) / total
    print(f"{name:8}  {first:5.2f}..{last:5.2f}  blast={pct:.1%}  "
          f"with cuts={combined:.1%}  overlap={len(overlap) / total:.1%}")

    def coord(p):
        return f"{p[0] * 8:.2f},{-p[1] * 8:.2f}"

    lines = " ".join(f"M{coord(a)} L{coord(b)}" for a, b in edges)
    svg = [
        f'<g transform="translate({200 + index * 400},250)" stroke-linecap="round">',
        f'<text y="-207" font-size="22" font-weight="bold">{LAYOUTS[name]}</text>',
        f'<path d="{lines}" fill="none" stroke="#66cde7" stroke-opacity=".28" stroke-width="{16 * HALF_WIDTH:g}"/>',
        f'<path d="{lines}" fill="none" stroke="#93d6f2" stroke-width="1.6"/>',
    ]
    for x, y in nodes:
        svg.append(f'<circle cx="{x * 8:.2f}" cy="{-y * 8:.2f}" r="{8 * BLAST}" '
                   'fill="#8fe781" fill-opacity=".20" stroke="#93d581" stroke-width="1.3"/>')
    tips = " ".join(f"M{coord(p)} m0,-3 l3,3 -3,3 -3,-3 z" for p in nodes)
    svg.extend([
        f'<path d="{tips}" fill="#fce796"/>',
        f'<circle r="{8 * RADIUS}" fill="none" stroke="#d6e1ef" stroke-dasharray="4 5" stroke-width="1.3"/>',
        '<path d="M-5 0 H5 M0 -5 V5" stroke="#fff" stroke-width="2"/>',
        f'<text y="207" font-size="17">共振 {pct:.1%}　含切割 {combined:.1%}</text>',
        f'<text y="235" font-size="15" fill="#b4c6cd">落点距中心 {first:.2f} – {last:.2f} 格</text>',
        '</g>',
    ])
    return "\n".join(svg)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tsv", type=Path)
    parser.add_argument("svg", type=Path)
    args = parser.parse_args()
    total = sum(1 for _ in samples((0, 0), (0, 0), RADIUS))
    print(f"{total} sample points")
    parts = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="552" viewBox="0 0 1200 552">',
        '<title>分形 · 相同瞄准点下的晶振落点和切割轨迹</title>',
        '<rect width="1200" height="552" fill="#101820"/>',
        '<g text-anchor="middle" font-family="Microsoft YaHei, sans-serif" fill="#ebf3f7">',
        '<g fill="none" stroke="#354652"><path d="M400 22 V492 M800 22 V492 M24 504 H1176"/></g>',
    ]
    for i, (name, edges, nodes) in enumerate(trajectories(args.tsv)):
        parts.append(panel(i, name, edges, nodes, total))
    parts.extend([
        '<text x="600" y="534" font-size="16" fill="#b4c6cd">虚线圈半径 15 格　·　蓝线为切割范围　·　绿圈为共振范围　·　重叠只计一次</text>',
        '</g></svg>',
    ])
    args.svg.write_bytes(("\n".join(parts) + "\n").encode("utf-8"))


if __name__ == "__main__":
    main()
