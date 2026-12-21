"""Derive the double unit-build-speed DP ZIP from a standard AtomicStates ZIP."""
import argparse
import base64
import hashlib
import json
from pathlib import Path
import re
from zipfile import ZIP_DEFLATED, ZipFile


UNIT = "content/units/bulbil.json"


def outline(data: bytes) -> str:
    digest = base64.b32encode(hashlib.sha256(data).digest()).decode().rstrip("=")
    return f"sprites/generated/unit_{digest}/bulbil.png"


def prepare(source: Path, output: Path) -> None:
    if source.resolve() == output.resolve():
        raise ValueError("Use a separate output ZIP")
    with ZipFile(source) as pack:
        data = pack.read(UNIT)
        unit = json.loads(data)
        if unit.get("type") != "missile" or unit.get("lifetime") != 3595:
            raise ValueError("Expected the standard 3595-tick Bulbil")
        # Two 900-tick cycles, with the same five-tick margin as the 1x pack.
        adjusted, count = re.subn(rb'("lifetime"\s*:\s*)3595\b', rb'\g<1>1795', data)
        if count != 1 or json.loads(adjusted) != {**unit, "lifetime": 1795}:
            raise ValueError("Unexpected Bulbil lifetime field")
        cached = [name for name in pack.namelist()
                  if name.startswith("sprites/generated/unit_") and name.endswith("/bulbil.png")]
        if cached != [outline(data)]:
            raise ValueError("Rebuild the standard Bulbil outline in PatchEditor first")
        # The outline pixels are identical. PatchEditor keys the folder by raw JSON.
        with ZipFile(output, "x", compression=ZIP_DEFLATED) as result:
            for entry in pack.infolist():
                name = entry.filename
                result.writestr(outline(adjusted) if name == cached[0] else name,
                                adjusted if name == UNIT else pack.read(entry))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="standard ZIP")
    parser.add_argument("output", type=Path, help="new ZIP for 2x maps")
    args = parser.parse_args()
    prepare(args.source, args.output)
