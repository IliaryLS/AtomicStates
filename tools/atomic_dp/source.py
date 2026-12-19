"""Build an Atomic States DP ZIP from an immutable GitHub snapshot, without extracting it."""
import hashlib
import http.client
import io
import json
import math
import os
from pathlib import Path
import re
import stat
import struct
import tempfile
import time
import urllib.request
import zipfile
import zlib

REPO = "IliaryLS/AtomicStates"
BRANCHES = ("main", "develop")
MIB = 1024 * 1024
MAX_ARCHIVE = 16 * MIB
MAX_ASSET = 4 * MIB
MAX_ASSETS = 32 * MIB
MAX_ENTRIES = 8192
REQUIRED = {"content/blocks/atomic-transmutator.json", "content/items/doralia.json"}
TYPES = {"blocks", "items", "liquids", "statuses", "units", "weather"}
EXTENSIONS = {"content": {".json"}, "patches": {".json"}, "bundles": {".properties"},
              "sprites": {".png"}, "sounds": {".mp3", ".ogg"}, "music": {".mp3", ".ogg"}}

# PR #31 changed raw images without refreshing derived regions. Only replace the
# known stale pairs, using corresponding v160.8-generated assets shipped locally.
# Values are SHA-256 of the new source, stale cache and refreshed cache, in order.
THERAP = {
    "therap.png": (
        "a7b5df9bbe20bc17621d00df8218fefd337db6134f0a56aa94ee8cfa5e8e9290",
        "94cc1deb01ac27e5842fb2b1bc4f2639758975a1cc0d3b4a8db11623e2bbbfa0",
        "79a3bab014c772c02d49d107bc05bc2c09f17f95fa00c1ec62e71d3e152c9cf5"),
    "therap-leg.png": (
        "f4220f96628f30ca40e8dff2c8e2d8e35f74202deeda8914fc745ac5fa017d2a",
        "2f9c33ef7de8a70870f7864c723dc3b2c4c406a73b859b49ce0b9c9f552ea57b",
        "4aa829165bb1c2f8e1be3cb86232dd7bdc2af2732133e8422b37190240ead6fd"),
    "therap-leg-base.png": (
        "c910384e07ace5bf69ff439423d5f989e543cd0d4a089582032e1c44da809770",
        "d747222a4814697d4487d0f821b188870d64ec861b01a959200776526d42e70e",
        "ceb92e479a5222563da30d52a6584a33790228ca38c76bb7d76e6c7f23d74626"),
}


def _unique(pairs):
    obj = dict(pairs)
    if len(obj) != len(pairs):
        raise ValueError("duplicate JSON field")
    return obj


def _finite(value):
    number = float(value)
    if not math.isfinite(number):
        raise ValueError("non-finite JSON value")
    return number


def _object(data: bytes) -> dict:
    obj = json.loads(data.decode("utf-8-sig"), object_pairs_hook=_unique,
                     parse_constant=_finite, parse_float=_finite)
    if not isinstance(obj, dict):
        raise ValueError("JSON object required")
    return obj


def _png(data: bytes):
    if not data.startswith(b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR") or len(data) < 45:
        raise ValueError("PNG header missing")
    width, height = struct.unpack_from(">II", data, 16)
    if not (0 < width <= 2000 and 0 < height <= 2000):
        raise ValueError("PNG dimensions outside v160.8 limits")
    offset = 8
    image = False
    while offset + 12 <= len(data):
        size, tag = struct.unpack_from(">I4s", data, offset)
        end = offset + 8 + size
        if end + 4 > len(data) or zlib.crc32(data[offset + 4:end]) != struct.unpack_from(">I", data, end)[0]:
            raise ValueError("PNG chunk corrupt")
        offset = end + 4
        if tag == b"IDAT" and size:
            image = True
        if tag == b"IEND":
            if image and not size and offset == len(data):
                return
            break
    raise ValueError("PNG data or end marker missing")


def validate(name: str, data: bytes) -> None:
    """Check a file relative to assets/. This repository uses strict JSON."""
    parts = name.split("/")
    suffix = Path(name).suffix
    if (not 0 < len(name) <= 256 or not 0 < len(data) <= MAX_ASSET
            or any(not re.fullmatch(r"[A-Za-z0-9_-][A-Za-z0-9_.-]*", p) for p in parts)
            or suffix not in EXTENSIONS.get(parts[0], ())
            or (parts[0] == "content" and (len(parts) != 3 or parts[1] not in TYPES))):
        raise ValueError("invalid DP file type, size or path")
    try:
        if suffix == ".json":
            _object(data)
        elif suffix == ".properties":
            if "\x00" in data.decode("utf-8-sig"):
                raise ValueError("invalid properties")
        elif suffix == ".png":
            _png(data)
        elif suffix == ".ogg" and not data.startswith(b"OggS"):
            raise ValueError("expected Ogg")
        elif suffix == ".mp3" and not (data.startswith(b"ID3") or
                                      (len(data) >= 2 and data[0] == 255 and data[1] & 224 == 224)):
            raise ValueError("expected MP3")
    except (ValueError, RecursionError) as exc:
        raise ValueError(f"invalid DP resource {name}") from exc


def _assets(z: zipfile.ZipFile, sha: str) -> dict[str, bytes]:
    prefix = f"AtomicStates-{sha}/"
    seen = set()
    result = {}
    total = 0
    if len(z.infolist()) > MAX_ENTRIES:
        raise ValueError("too many ZIP entries")
    for entry in z.infolist():
        path = entry.orig_filename
        kind = stat.S_IFMT(entry.external_attr >> 16)
        if (not path.startswith(prefix) or "\\" in path or ":" in path or "\x00" in path
                or any(p in ("", ".", "..") for p in path.removesuffix("/").split("/"))
                or kind not in (0, stat.S_IFDIR if entry.is_dir() else stat.S_IFREG)
                or entry.flag_bits & 1):
            raise ValueError("unsafe ZIP member or wrong revision")
        if entry.is_dir() or not path.startswith(prefix + "assets/"):
            continue
        name = path[len(prefix + "assets/"):]
        total += entry.file_size
        if (name.casefold() in seen or entry.file_size > MAX_ASSET or total > MAX_ASSETS
                or entry.compress_type not in (zipfile.ZIP_DEFLATED, zipfile.ZIP_STORED)):
            raise ValueError("duplicate, oversized or unsupported resource")
        seen.add(name.casefold())
        data = z.read(entry)
        if len(data) != entry.file_size:
            raise ValueError("truncated ZIP member")
        validate(name, data)
        result[name] = data
    if not REQUIRED.issubset(result):
        raise ValueError("Atomic States content missing")
    return result


def build(archive: bytes, sha: str, generated: dict[str, bytes] | None = None) -> bytes:
    """Convert the pinned codeload ZIP into a deterministic, importable DP ZIP."""
    if len(archive) > MAX_ARCHIVE or not re.fullmatch("[0-9a-f]{40}", sha):
        raise ValueError("invalid archive size or revision")
    try:
        with zipfile.ZipFile(io.BytesIO(archive)) as z:
            assets = _assets(z, sha)
    except (zipfile.BadZipFile, zlib.error, EOFError, NotImplementedError) as exc:
        raise ValueError("damaged repository archive") from exc
    for key, current in assets.items():
        name = key.rsplit("/", 1)[-1]
        if key.startswith("sprites/generated/unit_") and name in THERAP:
            raw, stale, fresh = THERAP[name]
            if (hashlib.sha256(assets.get("sprites/" + name, b"")).hexdigest() == raw
                    and hashlib.sha256(current).hexdigest() == stale):
                data = (generated or {}).get(name, b"")
                if hashlib.sha256(data).hexdigest() != fresh:
                    raise ValueError(f"missing or corrupt generated sprite {name}")
                validate(key, data)
                assets[key] = data
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as z:
        for name in sorted(assets):
            info = zipfile.ZipInfo(name)
            info.create_system = 3
            z.writestr(info, assets[name], compress_type=zipfile.ZIP_DEFLATED)
    return output.getvalue()


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def _download(url: str, limit: int) -> bytes:
    try:
        return _read_response(url, limit)
    except http.client.HTTPException as exc:
        raise OSError("invalid GitHub HTTP response") from exc


def _read_response(url: str, limit: int) -> bytes:
    deadline = time.monotonic() + 240
    request = urllib.request.Request(url, headers={"User-Agent": "AtomicStates-DP"})
    with urllib.request.build_opener(_NoRedirect()).open(request, timeout=240) as response:
        expected = response.headers.get("Content-Length")
        if response.status != 200 or (expected and not 0 < int(expected) <= limit):
            raise ValueError("invalid response status or length")
        data = bytearray()
        while True:
            block = response.read1(65536)
            if len(data) + len(block) > limit or time.monotonic() > deadline:
                raise ValueError("GitHub response exceeded size or time limit")
            if not block:
                break
            data.extend(block)
        if expected and len(data) != int(expected):
            raise ValueError("incomplete GitHub response")
        return bytes(data)


def fetch(branch: str, output: Path) -> str:
    """Resolve a public branch once, build the DP, then atomically publish the ZIP."""
    if branch not in BRANCHES:
        raise ValueError("expected main or develop")
    commit = _object(_download(f"https://api.github.com/repos/{REPO}/commits/{branch}", 4 * MIB))
    sha = commit.get("sha")
    if not isinstance(sha, str) or not re.fullmatch("[0-9a-f]{40}", sha):
        raise ValueError("invalid commit SHA")
    archive = _download(f"https://codeload.github.com/{REPO}/zip/{sha}", MAX_ARCHIVE)
    directory = Path(__file__).parent / "generated"
    generated = {name: (directory / name).read_bytes() for name in THERAP if (directory / name).is_file()}
    payload = build(archive, sha, generated)
    output.parent.mkdir(parents=True, exist_ok=True)
    stream = tempfile.NamedTemporaryFile(dir=output.parent, delete=False)
    temp = Path(stream.name)
    try:
        with stream:
            stream.write(payload)
        os.replace(temp, output)
    finally:
        temp.unlink(missing_ok=True)
    return sha
