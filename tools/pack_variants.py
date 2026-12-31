"""Build Compact, AudioLite and Lite from one Full batch and stage map-site files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import zipfile
import zlib

if __package__:
    from . import compact_pack, lite_audio, lite_sprites, tide_profiles
else:
    import compact_pack
    import lite_audio
    import lite_sprites
    import tide_profiles


STANDARD = "AtomicStatesAssets.zip"
PROCESSORS = "AtomicStates-WorldProcessors.zip"
MANIFEST = "variants.json"
LIMIT = 800_000
VARIANTS = ("Compact", "AudioLite", "Lite")
SERVER = "Compact"


def select_map(compact_size, audio_lite_size, lite_size):
    sizes = (compact_size, audio_lite_size, lite_size)
    return next((name for name, size in zip(VARIANTS, sizes, strict=True) if size <= LIMIT), None)


def files(directory):
    """Only use standard, explicitly named packs and maps from this batch."""
    paths = [Path(STANDARD)]
    if (directory / PROCESSORS).is_file():
        paths.append(Path(PROCESSORS))
    maps = directory / "Maps"
    if maps.exists():
        paths.extend(Path("Maps") / p.name for p in sorted(maps.iterdir()) if p.suffix.lower() == ".msav")
    return paths


def fingerprint(path):
    data = path.read_bytes()
    return {"bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}


def inventory(directory):
    paths = files(directory)
    if directory.name != "Full":
        for p in directory.rglob("*"):
            if p.suffix.lower() in (".zip", ".msav") and p.relative_to(directory) not in paths:
                raise ValueError(f"unexpected file in {directory.name}: {p.name}")
    return {p.as_posix(): fingerprint(directory / p) for p in paths}


def describe(full, root):
    records = {}
    for mode in ("Full", *VARIANTS):
        indexed = inventory(full if mode == "Full" else root / mode)
        if records and indexed.keys() != records.keys():
            raise ValueError(f"{mode} file list differs from Full")
        for key, info in indexed.items():
            records.setdefault(key, {})[mode] = info
    for name, row in records.items():
        row["publish"] = "Compact"
        if name.startswith("Maps/"):
            row["server"] = SERVER
            row["publish"] = select_map(*(row[mode]["bytes"] for mode in VARIANTS))
    return {"mapLimit": LIMIT, "files": records}


def verify(batch):
    """Recheck disk sizes, the source batch and all upload copies before use."""
    manifest = json.loads((batch / MANIFEST).read_text(encoding="utf-8"))
    actual = describe(batch / "Full", batch)
    if actual != manifest:
        raise ValueError("batch changed after packaging, rebuild before publishing")
    expected = {n: row[row["publish"]] for n, row in actual["files"].items() if row["publish"]}
    if inventory(batch / "Publish") != expected:
        raise ValueError("Publish files differ from the verified selection")
    for name in actual["files"]:
        if name.startswith("Maps/"):
            for mode in ("Full", *VARIANTS):
                tide_profiles.process(batch / mode / name)
    return actual


def server_maps(batch):
    """Verified local inputs for the existing per-map sync and backup steps."""
    manifest = verify(batch)
    return {name: {"path": (batch / SERVER / name).resolve().as_posix(), **row[SERVER]}
            for name, row in manifest["files"].items() if name.startswith("Maps/")}


def build_batch(batch, strong=None, *, jobs=1):
    full = batch / "Full"
    outputs = (*VARIANTS, "Publish", MANIFEST)
    for name in outputs:
        if (batch / name).exists():
            raise FileExistsError(batch / name)
    with TemporaryDirectory(dir=batch) as temp:
        work = Path(temp)
        original = inventory(full)
        for name in original:
            if name.startswith("Maps/"):
                tide_profiles.process(full / name)
        if PROCESSORS in original:
            with zipfile.ZipFile(full / PROCESSORS) as scripts:
                if scripts.testzip() is not None:
                    raise ValueError("invalid world processor ZIP")
        audio = None
        for mode in VARIANTS:
            source = full if mode == "Compact" else work / "Compact"
            dest = work / mode
            packs = [source / STANDARD]
            maps = [source / p for p in original if p.startswith("Maps/")]
            # Both fallbacks start from the same lossless pack and use the
            # same whitelist. Never use one lossy output to build another.
            if mode == "AudioLite":
                audio = lite_audio.replacements(source / STANDARD)
                saved = sum(len(before) - len(after) for (_, before), after in audio.items())
                print(f"AudioLite/Lite: {len(audio)} loops matched, {saved} B saved before compression", flush=True)
            cache = lite_sprites.replacements(packs, strong) if mode == "Lite" else None
            for path, old, new, count in compact_pack.build(
                    packs + maps, dest, strong, map_dir=dest / "Maps", replacements=cache,
                    audio=audio, audio_only=mode == "AudioLite", jobs=jobs):
                print(f"{mode} {path.name}: {old} -> {new} B, {count} PNGs changed", flush=True)
            if PROCESSORS in original:
                shutil.copyfile(full / PROCESSORS, dest / PROCESSORS)
        manifest = describe(full, work)
        if original != {n: row["Full"] for n, row in manifest["files"].items()}:
            raise ValueError("Full changed during packaging")
        for key, row in manifest["files"].items():
            if row["publish"]:
                dest = work / "Publish" / key
                dest.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(work / row["publish"] / key, dest)
                if fingerprint(dest) != row[row["publish"]]:
                    raise ValueError(f"failed to stage {key}")
        # Moving a tree out of TemporaryDirectory on Windows preserves its
        # owner-only ACL. New files must inherit the batch directory's access.
        for name in (*VARIANTS, "Publish"):
            shutil.copytree(work / name, batch / name, copy_function=shutil.copyfile)
        with (batch / MANIFEST).open("x", encoding="utf-8") as out:
            json.dump(manifest, out, ensure_ascii=False, indent=2)
            out.write("\n")
    return verify(batch)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("batch", type=Path, help="directory containing Full/ and its optional Maps/ subfolder")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="verify existing outputs without modifying them")
    mode.add_argument("--server-maps", action="store_true", help="verify and list Compact map paths and hashes as JSON")
    mode.add_argument("--fast", action="store_true", help="skip Zopfli for local tests")
    args = parser.parse_args()
    strong = None
    if not (args.fast or args.check or args.server_maps):
        try:
            strong = compact_pack.release_compressor()
        except ImportError:
            parser.error("install zopfli for release builds or use --fast")
    try:
        if args.server_maps:
            print(json.dumps(server_maps(args.batch), ensure_ascii=False, indent=2))
            return
        jobs = min(os.cpu_count() or 1, 4) if strong else 1
        manifest = verify(args.batch) if args.check else build_batch(args.batch, strong, jobs=jobs)
    except (OSError, ValueError, zipfile.BadZipFile, zlib.error, KeyError) as error:
        parser.error(str(error))
    blocked = False
    for name, row in manifest["files"].items():
        if not name.startswith("Maps/"):
            continue
        selected = row["publish"]
        if selected:
            print(f"{name} -> {selected}, {LIMIT - row[selected]['bytes']} B remaining")
        else:
            blocked = True
            sizes = ", ".join(f"{mode} {row[mode]['bytes']} B" for mode in VARIANTS)
            print(f"BLOCKED {name}: {sizes}")
    if blocked:
        parser.exit(1, f"Over {LIMIT} bytes. Blocked maps were excluded from Publish.\n")


if __name__ == "__main__":
    main()
