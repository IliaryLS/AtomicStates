"""Resolve additional server maps for packaging, ignoring Mindustry color tags."""
import argparse
from pathlib import Path
import re
import sys


def additional_maps(directory: Path) -> list[Path]:
    if not directory.is_dir():
        raise FileNotFoundError(directory)
    matches = [
        path for path in directory.glob("*.msav")
        if re.sub(r"\[[^\]]*\]", "", path.stem) == "A-原子物态打机械推进"
        and path.is_file()
    ]
    if len(matches) != 1:
        raise ValueError(f"Expected one 原子物态打机械推进 map, found {len(matches)}")
    return matches


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    for target in additional_maps(parser.parse_args().directory):
        print(target)
