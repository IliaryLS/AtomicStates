"""Prepare a v160.7/v160.8 save with just its embedded DP region updated."""
import hashlib
import io
import json
from pathlib import Path
import stat
import struct
import zipfile
import zlib

if __package__:
    from . import source
else:
    import source


HEADER = b"MSAV\x00\x00\x00\r"  # Save version 13, seven length-prefixed regions.
MAX_SNAPSHOT = 32 * source.MIB
MAX_RAW = 64 * source.MIB
FOLDERS = ("patches", "content", "bundles", "sprites", "sounds", "music")
CONTENT = {"items": 0, "blocks": 1, "liquids": 4, "statuses": 5, "units": 6, "weather": 7}
ANCHOR = (1, "entangle-anchor.json")


def _take(stream, count):
    data = stream.read(count)
    if len(data) != count:
        raise ValueError("truncated MSAV")
    return data


def _int(stream, size=4):
    return int.from_bytes(_take(stream, size), "big")


def _read_map(data):
    decoder = zlib.decompressobj()
    try:
        raw = decoder.decompress(data, MAX_RAW + 1)
    except zlib.error as exc:
        raise ValueError("bad MSAV compression") from exc
    if not decoder.eof or decoder.unused_data or len(raw) > MAX_RAW or not raw.startswith(HEADER):
        raise ValueError("invalid, oversized or unsupported MSAV")
    stream = io.BytesIO(raw)
    stream.seek(len(HEADER))
    # Reject short/trailing regions before staging any output.
    for idx in range(7):
        start = stream.tell()
        size = _int(stream)
        if size > len(raw) - stream.tell():
            raise ValueError("truncated MSAV region")
        stream.seek(size, 1)
        if idx == 1:
            first, last = start, stream.tell()
    if stream.tell() != len(raw):
        raise ValueError("unexpected MSAV regions")
    return raw, first, last


def _entries(data):
    stream = io.BytesIO(data)
    version, count = _int(stream), _int(stream)
    if version != 2 or count > source.MAX_ENTRIES:
        raise ValueError("unsupported DP region")
    entries = {}
    for _ in range(count):
        kind = _int(stream, 1)
        name = _take(stream, _int(stream, 2)).decode("utf-8")
        if (kind >= len(FOLDERS) or "\\" in name or "\x00" in name or ":" in name
                or any(p in ("", ".", "..") for p in name.split("/"))):
            raise ValueError("invalid embedded DP path or type")
        if _int(stream, 1) != 1:
            raise ValueError("external DP asset, snapshot must embed all resources")
        ctype = _int(stream, 2) if kind == 1 else None
        key = (kind, name)
        if key in entries:
            raise ValueError("duplicate embedded asset")
        entries[key] = (ctype, _take(stream, _int(stream)))
    if stream.read(1):
        raise ValueError("unexpected DP region bytes")
    return entries


def _pack(pack):
    result = {}
    size = 0
    with zipfile.ZipFile(pack) as z:
        if len(z.infolist()) > source.MAX_ENTRIES:
            raise ValueError("too many pack entries")
        for info in z.infolist():
            if info.is_dir():
                continue
            size += info.file_size
            if (info.file_size > source.MAX_ASSET or size > source.MAX_ASSETS
                    or info.flag_bits & 1 or stat.S_IFMT(info.external_attr >> 16) not in (0, stat.S_IFREG)
                    or info.compress_type not in (zipfile.ZIP_DEFLATED, zipfile.ZIP_STORED)):
                raise ValueError("unsupported DP ZIP entry")
            name = info.orig_filename
            blob = z.read(info)
            source.validate(name, blob)
            folder, path = name.split("/", 1)
            ctype = None
            if folder == "content":
                category, path = path.split("/", 1)
                ctype = CONTENT[category]
            key = (FOLDERS.index(folder), path)
            if key in result:
                raise ValueError("duplicate pack asset")
            result[key] = (ctype, blob)
        if not source.REQUIRED.issubset(z.namelist()):
            raise ValueError("Atomic States content missing")
    return result


def _encode(entries):
    if len(entries) > source.MAX_ENTRIES:
        raise ValueError("too many combined DP entries")
    buf = io.BytesIO()
    buf.write(struct.pack(">II", 2, len(entries)))
    for (tid, path), (ctype, blob) in entries.items():
        encoded = path.encode("utf-8")
        buf.write(struct.pack(">BH", tid, len(encoded)))
        buf.write(encoded)
        buf.write(b"\x01")
        if tid == 1:
            buf.write(struct.pack(">H", ctype))
        buf.write(struct.pack(">I", len(blob)))
        buf.write(blob)
    return buf.getvalue()


def _generated(entries):
    by_name = {}
    for key in entries:
        tid, name = key
        if tid == 3 and name.startswith("generated/"):
            region = name.rsplit("/", 1)[-1].casefold()
            if region in by_name:
                raise ValueError("ambiguous generated sprite")
            by_name[region] = key
    return by_name


def _merge(original, incoming):
    # The mechanical-advance map has its own CP patches and generated atlas.
    # Another CP UUID can target the same fields with different operations.
    old_patches = {k for k in original if k[0] == 0}
    new_patches = {k for k in incoming if k[0] == 0}
    if old_patches - new_patches:
        raise ValueError("incompatible patch set")
    existing = _generated(original)
    for region, key in _generated(incoming).items():
        prev = existing.get(region)
        if prev and prev != key:
            if original[prev] != incoming[key]:
                raise ValueError("incompatible generated sprite")
            # Retain the old path for an identical generated region.
            del incoming[key]
    combined = original.copy()
    added = changed = 0
    # Keep established asset order. Append new entries in native type order.
    for key in sorted(incoming, key=lambda k: (k[0], incoming[k][0], k[1])):
        entry = incoming[key]
        if key not in original:
            added += 1
        elif entry[0] != original[key][0]:
            raise ValueError("incompatible content type")
        elif entry != original[key]:
            changed += 1
        combined[key] = entry
    stats = dict(added=added, changed=changed, kept=len(original) - changed, total=len(combined))
    if ANCHOR in original and ANCHOR in incoming:
        try:
            old = int(json.loads(original[ANCHOR][1])["itemCapacity"])
            new = int(json.loads(incoming[ANCHOR][1])["itemCapacity"])
        except (KeyError, TypeError, ValueError, OverflowError, RecursionError):
            stats["warning"] = "无法核对纠缠发送节点容量，地图世处保持不变"
        else:
            if old != new:
                stats["warning"] = f"纠缠发送节点容量 {old} → {new}，地图世处保持不变"
                if new <= 30:
                    stats["warning"] += "，v0.12 无法达到单项 31 件的发送条件"
    return combined, stats


def prepare(snapshot: Path, pack: Path, candidate: Path, region: Path) -> dict:
    """Produce a full save and the bare DP payload in separate staging files."""
    if len({p.resolve() for p in (snapshot, pack, candidate, region)}) != 4:
        raise ValueError("distinct staging paths required")
    if snapshot.stat().st_size > MAX_SNAPSHOT or pack.stat().st_size > source.MAX_ARCHIVE:
        raise ValueError("oversized input")
    raw, first, last = _read_map(snapshot.read_bytes())
    before = raw[first + 4:last]
    try:
        incoming = _pack(pack)
    except (zipfile.BadZipFile, zlib.error, NotImplementedError, EOFError) as exc:
        raise ValueError("invalid DP ZIP") from exc
    entries, stats = _merge(_entries(before), incoming)
    after = _encode(entries)
    if len(raw) - len(before) + len(after) > MAX_RAW:
        raise ValueError("combined save too large")
    output = zlib.compress(raw[:first] + struct.pack(">I", len(after)) + after + raw[last:])
    if len(output) > MAX_SNAPSHOT:
        raise ValueError("compressed save too large")
    candidate.write_bytes(output)
    region.write_bytes(after)
    stats.update(before=hashlib.sha256(before).hexdigest(), after=hashlib.sha256(after).hexdigest())
    return stats
