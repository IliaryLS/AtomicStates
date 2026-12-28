"""Build just the Everlasting City offshore experiment from a tested vanilla-layout map."""
import argparse
import io
from pathlib import Path
import zlib

if __package__:
    from .atomic_dp import assemble
else:
    from atomic_dp import assemble


ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "maps/S-恒存城-世处替换版.msav"
WAVES = ROOT / "scripts/everlasting-waves-wp.mlog"
OCEAN = ROOT / "scripts/everlasting-ocean.mlog"
DESCRIPTION = (
    "远海对决平衡 · 向光旧坞\n"
    "西南旧坞的南滑道停着一艘潮极和两艘潮涌。灰队封存期间舰艇无敌，无法出战。"
    "为旧坞接通电力，三舰即归黄队，断电后仍可指挥。\n"
    "第 4、6、8、9 波有额外轻舰。敌舰能在外海炮击核心，请尽早复电，在西礁外拦截远程主力。\n\n"
)


def sized(data, size=4):
    return len(data).to_bytes(size, "big") + data


def chunk(stream, size=4):
    return assemble._take(stream, assemble._int(stream, size))


def metadata(data):
    source = io.BytesIO(data)
    count = assemble._int(source, 2)
    tags = {chunk(source, 2): chunk(source, 2) for _ in range(count)}
    if (len(tags) != count or source.read() or tags[b"name"].decode() != "Everylasting City 恒存城"
            or tags[b"rules"].count(b"spawn:") != 98):
        raise ValueError("unexpected base map or rules")
    tags[b"name"] = "恒存城 · 远海试验".encode()
    tags[b"description"] = DESCRIPTION.encode() + tags[b"description"]
    return count.to_bytes(2, "big") + b"".join(sized(k, 2) + sized(v, 2) for k, v in tags.items())


def processor(data):
    # v13 tiles use independent runs for floors and blocks. Only rewrite the build at (8,5).
    stream = io.BytesIO(data)
    if (assemble._int(stream, 2), assemble._int(stream, 2)) != (448, 448):
        raise ValueError("unexpected map dimensions")
    cell = 0
    while cell < 448 * 448:
        cell += assemble._take(stream, 5)[4] + 1
    cell = 0
    while cell <= 5 * 448 + 8:
        flags = assemble._take(stream, 3)[2]
        if flags & 4:
            assemble._take(stream, 7)
        if flags & 1 and assemble._int(stream, 1):
            offset = stream.tell()
            build = chunk(stream)
            if cell == 5 * 448 + 8:
                return data[:offset] + sized(inject(build)) + data[stream.tell():]
        cell += 1 if flags else 1 + assemble._int(stream, 1)
    raise ValueError("missing wave processor at (8,5)")


def inject(build):
    source = io.BytesIO(build)
    head = assemble._take(source, 12)
    code = io.BytesIO(zlib.decompress(chunk(source)))
    original = WAVES.read_text(encoding="utf-8").rstrip() + "\n"
    if assemble._int(code, 1) != 1 or chunk(code) != original.encode():
        raise ValueError("map does not contain the current wave script")
    dock, early = OCEAN.read_text(encoding="utf-8").strip().split("\n\n")
    host = "L_host:\nsetrate 1000\n"
    marker = "# 前九波、75 波前后与终局两波只出规则编队。"
    if original.count(marker) != 1 or original.count(host) != 1:
        raise ValueError("review wave script insertion points")
    edited = original.replace(host, host + dock + "\n")
    edited = edited.replace(marker, early + "\n# 前期其余波次、75 波前后与终局两波只出规则编队。")
    payload = b"\x01" + sized(edited.encode()) + code.read()
    return head + sized(zlib.compress(payload)) + source.read()


def build_map(offshore):
    raw, _, _ = assemble._read_map(BASE.read_bytes())
    stream = io.BytesIO(raw[8:])
    regions = [chunk(stream) for _ in range(7)]
    entries = assemble._entries(regions[1])
    other, start, end = assemble._read_map(offshore.read_bytes())
    alternate = assemble._entries(other[start + 4:end])
    # Keep all other definitions and sprites from the city, including its production tree.
    for name in ("wake", "flux", "momentum", "apex", "flooding", "naval-fire"):
        key = (1, name + ".json")
        if entries[key][0] != alternate[key][0] or entries[key] == alternate[key]:
            raise ValueError(f"missing offshore variant for {name}")
        entries[key] = alternate[key]
    regions[0] = metadata(regions[0])
    regions[1] = assemble._encode(entries)
    regions[3] = processor(regions[3])
    return zlib.compress(assemble.HEADER + b"".join(map(sized, regions)), 9)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("offshore", type=Path, help="试航湾-远海对决.msav")
    parser.add_argument("output", type=Path, help="new experimental map path")
    args = parser.parse_args()
    result = build_map(args.offshore)
    with args.output.open("xb") as output:
        output.write(result)
