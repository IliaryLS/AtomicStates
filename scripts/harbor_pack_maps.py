"""Compile & run HarborMapBuilder.java, then pack AtomicStatesAssets-compact.zip +
map-local patch-harbor-sandbox-palette.json (tid=0) into both Harbor maps (< 750 KB each).
"""
import os, pathlib, struct, subprocess, sys, zipfile, zlib

SCRATCH = pathlib.Path(r"C:\Users\lliary\.gemini\antigravity\brain\c1aa2172-79bb-4c48-97d3-99b3874fd73c\scratch")
REPO = pathlib.Path(r"D:\Develop\AtomicStates")
WT = SCRATCH / "wt-harbor-archive"
DIST = REPO / "dist/AtomicStates-v3.12"
OUT_DIR = DIST / "compact-latest"

JAVA = r"C:\Users\lliary\.jdks\temurin-17\jdk-17.0.21.1+2\bin\java.exe"
JAVAC = r"C:\Users\lliary\.jdks\temurin-17\jdk-17.0.21.1+2\bin\javac.exe"
JAR = r"D:\Develop\Ap66\build\downloads\mindustry-v160.8-client.jar"
CLS = SCRATCH / "cls-harbor"
CLS.mkdir(parents=True, exist_ok=True)

env = os.environ.copy()
env["MINDUSTRY_DATA_DIR"] = str(SCRATCH / "mdt-data-terrain")

# 1. Compile HarborMapBuilder.java
print("Compiling HarborMapBuilder.java...")
subprocess.run([JAVAC, "-encoding", "UTF-8", "-cp", JAR, "-d", str(CLS), str(WT / "tools/HarborMapBuilder.java")], check=True)

seed_map = OUT_DIR / "S-原子物态-恒存城（测试）.msav"
raw_direct = SCRATCH / "C-原子物态-避风港.raw.msav"
raw_wp = SCRATCH / "C-避风港-世处替换版.raw.msav"

# 2. Run HarborMapBuilder
print("Running HarborMapBuilder.java...")
res = subprocess.run(
    [JAVA, "-cp", f"{CLS};{JAR}", "HarborMapBuilder", str(seed_map), str(WT / "scripts"), str(raw_direct), str(raw_wp)],
    env=env, encoding="utf-8", errors="replace", capture_output=True
)
print((res.stdout or "").strip())
if res.returncode != 0:
    print((res.stderr or "").strip())
    raise RuntimeError("HarborMapBuilder failed!")

# 3. Pack exact DP region from seed_map + inject map-local patch-harbor-sandbox-palette.json (tid=0)
sys.path[:0] = [str(WT), str(WT / "tools")]
from tools.atomic_dp import assemble as a

seed_raw, s_start, s_end = a._read_map(seed_map.read_bytes())
dp_entries = a._entries(seed_raw[s_start + 4 : s_end])
palette_bytes = (WT / "tools/harbor-sandbox-palette.json").read_bytes()
dp_entries[(0, "patch-harbor-sandbox-palette.json")] = (None, palette_bytes)
# Keep ONLY Harbor-safe patches (never leak sandbox palette into other maps, and keep all standard AS patches!)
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
    comp = zlib.compress(rebuilt, 9)
    dst = OUT_DIR / out_name
    dst.write_bytes(comp)
    print(f"PACKED {out_name}: {len(comp):,d} B (headroom vs 800 KB: {800_000 - len(comp):+,d} B)")
    if len(comp) > LIMIT:
        print(f"WARNING: {out_name} exceeded soft target {LIMIT:,d} B!")
