"""Build both Harbor maps with the seed's embedded DP and Harbor's local palette."""
import argparse
import os
from pathlib import Path
import struct
import subprocess
import sys
import zlib

WT = Path(__file__).resolve().parent.parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--seed", type=Path, default=WT / "dist/AtomicStates-v3.12/compact-latest/S-原子物态-恒存城（测试）.msav")
parser.add_argument("--output-dir", type=Path, default=WT / "dist/harbor")
parser.add_argument("--jar", type=Path, default=os.getenv("MINDUSTRY_JAR", "D:/Develop/Ap66/build/downloads/mindustry-v160.8-client.jar"))
parser.add_argument("--strong", action="store_true", help="use lossless zopfli compression")
args = parser.parse_args()
seed_map = args.seed.resolve(strict=True)
JAR = str(args.jar.resolve(strict=True))
OUT_DIR = args.output_dir.resolve()
SCRATCH = OUT_DIR / ".build"
if args.strong:
    from zopfli.zlib import compress
java_home = os.getenv("JAVA_HOME")
JAVA = str(Path(java_home) / "bin/java") if java_home else "java"
JAVAC = str(Path(java_home) / "bin/javac") if java_home else "javac"
CLS = SCRATCH / "cls-harbor"
CLS.mkdir(parents=True, exist_ok=True)

env = os.environ.copy()
env["MINDUSTRY_DATA_DIR"] = str(SCRATCH / "mdt-data-terrain")

# 1. Compile HarborMapBuilder.java
print(f"Compiling HarborMapBuilder.java from {WT}...")
subprocess.run([JAVAC, "-encoding", "UTF-8", "-cp", JAR, "-d", str(CLS), str(WT / "tools/HarborMapBuilder.java")], check=True)

raw_direct = SCRATCH / "C-原子物态-避风港.raw.msav"
raw_wp = SCRATCH / "C-避风港-世处替换版.raw.msav"

# 2. Run HarborMapBuilder
print("Running HarborMapBuilder.java...")
res = subprocess.run(
    [JAVA, "-cp", f"{CLS}{os.pathsep}{JAR}", "HarborMapBuilder", str(seed_map), str(WT / "scripts"), str(raw_direct), str(raw_wp)],
    env=env, encoding="utf-8", errors="replace", capture_output=True
)
print((res.stdout or "").strip())
if res.returncode != 0:
    print((res.stderr or "").strip())
    raise RuntimeError("HarborMapBuilder failed!")

# 3. Keep the seed's DP and add only Harbor's palette and About-page QR.
sys.path[:0] = [str(WT), str(WT / "tools")]
from tools.atomic_dp import assemble as a

seed_raw, s_start, s_end = a._read_map(seed_map.read_bytes())
dp_entries = a._entries(seed_raw[s_start + 4 : s_end])
palette_bytes = (WT / "tools/harbor-sandbox-palette.json").read_bytes()
dp_entries[(0, "patch-harbor-sandbox-palette.json")] = (None, palette_bytes)
qr = WT / "tools/harbor-dpsg-130.png"
dp_entries[(3, qr.name)] = (None, qr.read_bytes())
new_reg = a._encode(dp_entries)
dp_chunk = struct.pack(">I", len(new_reg)) + new_reg

LIMIT = 780_000
for src_raw, out_name in [
    (raw_direct, "C-原子物态-避风港.msav"),
    (raw_wp, "C-避风港-世处替换版.msav"),
]:
    raw_bytes = src_raw.read_bytes()
    mraw, m_start, m_end = a._read_map(raw_bytes)
    rebuilt = mraw[:m_start] + dp_chunk + mraw[m_end:]
    comp = compress(rebuilt, numiterations=5) if args.strong else zlib.compress(rebuilt, 9)
    # Reserve the slower pass for compressed maps close to the upload budget.
    if args.strong and LIMIT < len(comp) <= 800_000:
        comp = min(comp, compress(rebuilt, numiterations=50), key=len)
    if zlib.decompress(comp) != rebuilt:
        raise ValueError(f"Map roundtrip failed: {out_name}")
    dst = OUT_DIR / out_name
    if dst == seed_map:
        raise ValueError("Output would overwrite the seed")
    dst.write_bytes(comp)
    print(f"PACKED {out_name}: {len(comp):,d} B (headroom vs 800 KB: {800_000 - len(comp):+,d} B)")
    if len(comp) > LIMIT:
        print(f"WARNING: {out_name} exceeded soft target {LIMIT:,d} B!")
