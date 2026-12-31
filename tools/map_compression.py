"""Lossless layout choices for embedded DP images and v13 world processors."""
from collections import defaultdict, deque
from dataclasses import dataclass
from os.path import commonprefix
import struct
import zlib


def group_images(entries):
    """Move only image slots. The atlas resolves repeated names in load order."""
    groups = defaultdict(list)
    names = defaultdict(deque)
    for (kind, path), (_, data) in entries.items():
        if kind == 3:
            name = path.rsplit("/", 1)[-1].casefold()
            groups[data].append(name)
            names[name].append((kind, path))
    # A duplicate filename can represent several different images. Fill all its
    # slots in their original order, even if grouping by bytes would invert it.
    # Keep similar PNG headers close as well. Sorting whole groups is stable
    # and does not split identical buffers. Byte 25 is the PNG color type,
    # bytes 16..23 are big-endian width and height.
    def image_format(blob):
        return (blob[25:26], blob[16:24]) if blob.startswith(b"\x89PNG\r\n\x1a\n") else (b"", b"")

    buffers = sorted(groups, key=image_format)
    keys = (names[name].popleft() for blob in buffers for name in groups[blob])
    order = (next(keys) if key[0] == 3 else key for key in entries)
    return {key: entries[key] for key in order}


def _block_id(header, name):
    """Look up the saved block index. Content IDs vary between maps."""
    pos = 1
    for _ in range(header[0]):
        kind, count = struct.unpack_from(">BH", header, pos)
        pos += 3
        for index in range(count):
            size, = struct.unpack_from(">H", header, pos)
            pos += 2
            if kind == 1 and header[pos:pos + size] == name:
                return index
            pos += size
    return None


def _processor_id(header):
    return _block_id(header, b"world-processor")


def _block_runs(tiles):
    """Yield the tile index, block ID, byte span and optional building offset."""
    width, height = struct.unpack_from(">HH", tiles)
    total = width * height
    pos = 4
    count = 0
    while count < total:
        count += tiles[pos + 4] + 1  # floor, overlay, run length minus one
        pos += 5
    if count != total:
        raise ValueError("invalid floor run length")
    count = 0
    while count < total:
        first, start, building = count, pos, None
        block, flags = struct.unpack_from(">HB", tiles, pos)
        pos += 3
        count += 1
        if flags & 4:
            pos += 7  # tile, floor, overlay and extra data
        if flags & 1:
            pos += 1
            if tiles[pos - 1]:  # center of a multi-tile block
                length, = struct.unpack_from(">I", tiles, pos)
                end = pos + 4 + length
                if end > len(tiles):
                    raise ValueError("truncated building chunk")
                building = pos
                pos = end
        elif not flags & 4:
            count += tiles[pos]
            pos += 1
        yield first, block, start, pos, building
    if count != total or pos != len(tiles):
        raise ValueError("invalid block runs")


def _buildings(tiles, target):
    """Follow SaveVersion.readMap. Only anchor tiles carry a building chunk."""
    for _, block, _, end, building in _block_runs(tiles):
        if block == target and building is not None:
            yield building, end


@dataclass(frozen=True)
class _Program:
    start: int              # building chunk length
    offset: int             # compressed payload length
    end: int                # first byte after compressed payload
    plain: bytes            # complete uncompressed payload including links
    code_end: int


def _programs(tiles, target):
    total = 0
    for start, end in _buildings(tiles, target):
        pos = start + 4
        # LogicBuild v5, ordinary Building v3/v4 without optional modules.
        # Leave old formats, custom modules and other processors untouched.
        if (end - pos < 16 or tiles[pos] != 5 or not tiles[pos + 5] & 128
                or tiles[pos + 7] not in (3, 4) or tiles[pos + 9] != 8):
            continue
        offset = pos + (20 if tiles[pos + 7] == 4 else 12)
        if offset + 4 > end:
            raise ValueError("truncated world processor")
        length, = struct.unpack_from(">I", tiles, offset)
        stop = offset + 4 + length
        if stop > end:
            raise ValueError("world processor exceeds its building")
        dec = zlib.decompressobj()
        data = dec.decompress(tiles[offset + 4:stop], 1 << 20)
        if not dec.eof or dec.unused_data or len(data) < 9 or data[0] != 1:
            continue
        total += len(data)
        if total > 64 << 20:
            return  # optional optimization, bound work on exceptionally large maps
        code_end = 5 + int.from_bytes(data[1:5], "big")
        if code_end + 4 <= len(data):
            yield _Program(start, offset, stop, data, code_end)


def _encode_group(programs):
    """Use restart points so equal code stays equal in the outer 32 KiB window."""
    codes = [p.plain[5:p.code_end] for p in programs]
    same_code = all(c == codes[0] for c in codes)
    same_links = all(p.plain[p.code_end:] == programs[0].plain[programs[0].code_end:] for p in programs)
    if same_code and same_links:
        return
    if not same_code:
        # Several controllers differ just in the initial constants. Restart
        # at the first whole shared line, after the differing header.
        suffix = commonprefix([code[::-1] for code in codes])[::-1]
        suffix = suffix.partition(b"\n")[2]
        if len(suffix) < 128:
            return
    for p in programs:
        enc = zlib.compressobj(9)
        chunks = []
        start = 0
        if not same_code:
            start = p.code_end - len(suffix)
            chunks.extend((enc.compress(p.plain[:start]), enc.flush(zlib.Z_FULL_FLUSH)))
        if not same_links:
            chunks.extend((enc.compress(p.plain[start:p.code_end]), enc.flush(zlib.Z_SYNC_FLUSH)))
            start = p.code_end
        chunks.extend((enc.compress(p.plain[start:]), enc.flush()))
        yield p, b"".join(chunks)


def _rewrite(tiles, programs, streams):
    out = bytearray()
    cursor = 0
    for p, stream in zip(programs, streams, strict=True):
        if stream == tiles[p.offset + 4:p.end]:
            continue
        if zlib.decompress(stream) != p.plain:
            raise ValueError("processor code or links changed")
        size, = struct.unpack_from(">I", tiles, p.start)
        delta = len(stream) - (p.end - p.offset - 4)
        out.extend(tiles[cursor:p.start])
        out.extend(struct.pack(">I", size + delta))
        out.extend(tiles[p.start + 4:p.offset])
        out.extend(struct.pack(">I", len(stream)))
        out.extend(stream)
        cursor = p.end
    out.extend(tiles[cursor:])
    return bytes(out)


def optimize_processors(tail, strong=None):
    """Accept only the tail after the embedded DP region of a validated v13 map."""
    try:
        header_size, = struct.unpack_from(">I", tail)
        target = _processor_id(tail[4:4 + header_size])
        if target is None:
            return tail
        start = 4 + header_size
        size, = struct.unpack_from(">I", tail, start)
        end = start + 4 + size
        tiles = tail[start + 4:end]
        programs = list(_programs(tiles, target))
    except (IndexError, struct.error, zlib.error) as exc:
        raise ValueError("invalid v13 map or world processor") from exc
    if not programs:
        return tail

    groups = defaultdict(list)
    for p in programs:
        groups[p.plain[max(5, p.code_end - 128):p.code_end]].append(p)
    shared = dict(pair for group in groups.values() for pair in _encode_group(group))
    original = [tiles[p.offset + 4:p.end] for p in programs]
    cache = {}
    streams = []
    for p, old in zip(programs, original, strict=True):
        if p in shared:
            streams.append(shared[p])
        else:
            if p.plain not in cache:
                cache[p.plain] = strong(p.plain) if strong else zlib.compress(p.plain, 9)
            streams.append(min(old, cache[p.plain], key=len))

    # A split can enlarge an individual processor. Only take the layout if the
    # enclosing map region gets smaller, then prove the edit is reversible.
    if streams == original:
        return tail
    candidate = _rewrite(tiles, programs, streams)
    if len(zlib.compress(candidate, 9)) >= len(zlib.compress(tiles, 9)):
        return tail
    updated = list(_programs(candidate, target))
    if _rewrite(candidate, updated, original) != tiles:
        raise ValueError("processor rewrite changed other map data")
    return tail[:start] + struct.pack(">I", len(candidate)) + candidate + tail[end:]
