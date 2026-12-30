"""Upgrade only the three legacy Sandbar MCV aim distances inside a v13 DP region."""

from hashlib import sha256
import json
import struct

if __package__:
    from .atomic_dp import assemble
else:
    from atomic_dp import assemble


# The campaign has its own units. Never substitute the current standard DP.
LEGACY = {
    "aleph.json": "8408ba90ee5440aa89e185eefaf083569ebb29cb7e315c2e0fd330a9172a4784",
    "bet.json": "44a6c9adb423a47c57ef20d1ee131f89b7fa5611bac2b494fce98d441e18998a",
    "gimel.json": "bf7c9e92d27d8be371eb047d52e1f567e45d073bea5db3288e958aab8567988f",
}


def split_dp(prefix):
    if not prefix.startswith(assemble.HEADER):
        raise ValueError("Expected v13 MSAV")
    start = len(assemble.HEADER)
    start += 4 + struct.unpack_from(">I", prefix, start)[0]
    end = start + 4 + struct.unpack_from(">I", prefix, start)[0]
    return prefix[:start], assemble._entries(prefix[start + 4:end]), prefix[end:]


def with_close_aim(prefix):
    before, entries, after = split_dp(prefix)
    for name, digest in LEGACY.items():
        key = (1, name)
        kind, data = entries[key]
        if kind != assemble.CONTENT["units"] or sha256(data).hexdigest() != digest:
            raise ValueError(f"Unexpected Sandbar unit {name}")
        if not data.startswith(b'{') or 'aimDst' in json.loads(data):
            raise ValueError(f"Unexpected aim settings for {name}")
        edited = b'{"aimDst":0,' + data[1:]
        if json.loads(edited) != dict(json.loads(data), aimDst=0):
            raise ValueError(f"Unexpected unit changes for {name}")
        entries[key] = kind, edited
    region = assemble._encode(entries)
    return before + struct.pack(">I", len(region)) + region + after


def same_compact_prefix(expected, actual):
    """Allow only lossless sprite encoding and the packer's image grouping."""
    if __package__:
        from . import compact_pack, map_compression
    else:
        import compact_pack
        import map_compression
    head, original, tail = split_dp(expected)
    other_head, compact, other_tail = split_dp(actual)
    if head != other_head or tail != other_tail or original.keys() != compact.keys():
        return False
    for key, (kind, data) in original.items():
        new_kind, saved = compact[key]
        if kind != new_kind:
            return False
        if data == saved:
            continue
        if (key[0] != 3 or compact_pack.png_profile(data) != compact_pack.png_profile(saved)
                or compact_pack.sprite_key(data) != compact_pack.sprite_key(saved)):
            return False
    # Grouping may depend on encoded bytes. Retain all original paths and
    # the order of same-name sprites even when the encoded size changes.
    encoding = {key: compact[key] for key in original}
    return list(compact) in (list(original), list(map_compression.group_images(encoding)))
