"""Build bounded, palette-reduced PNGs from the lossless DP sprites."""
from collections import Counter, defaultdict
import re

from PIL import Image

if __package__:
    from .compact_pack import assemble, encode_png, png_profile, rgba
else:
    from compact_pack import assemble, encode_png, png_profile, rgba


RGB_LIMIT = 4
PROTECTED = re.compile(r"(?:^|[-_/])(?:team|mask|qr|dpsg|ninepatch)(?:[-_./]|$)|\.9\.png$", re.I)
PORTRAIT = re.compile(r"(?:^|/)(?:block-dp-)?Yumu(?:-|\.)", re.I)


def pixels(image):
    return image.get_flattened_data() if hasattr(image, "get_flattened_data") else tuple(image.getdata())


def neighbors(image, edges, hidden_only):
    """Keep distinct colors in any 3×3 neighborhood that can affect the edge."""
    w, h = image.size
    data = pixels(image)
    for i, c in enumerate(data):
        x, y = i % w, i // w
        include_hidden = True
        if not c[3]:
            # Arc can extend a visible corner onto a transparent center only
            # when both a horizontal and a vertical neighbor are visible.
            horizontal = (x and data[i - 1][3]) or (x + 1 < w and data[i + 1][3])
            vertical = (y and data[i - w][3]) or (y + 1 < h and data[i + w][3])
            include_hidden = horizontal and vertical
            if not include_hidden and hidden_only:
                continue
        colors = set()
        for row in range(max(0, y - 1), min(h, y + 2)):
            for pixel in data[row * w + max(0, x - 1):row * w + min(w, x + 2)]:
                if (pixel[3] and not hidden_only) or (not pixel[3] and include_hidden):
                    colors.add(pixel)
        if len(colors) > 1:
            for pixel in colors:
                edges[pixel].update(colors)


def palette(images):
    counts = Counter()
    for image in images:
        # Avoid building a large adjacency graph for photographic textures.
        colors = image.getcolors(4096)
        if colors is None:
            return {}
        counts.update({pixel: count for count, pixel in colors})
        if len(counts) > 4096:
            return {}
    visible = sum(c[3] != 0 for c in counts)
    if visible <= 32 and len(counts) - visible < 2:
        return {}

    edges = defaultdict(set)
    for image in images:
        neighbors(image, edges, visible <= 32)
    groups = defaultdict(list)
    mapping = {}
    for c in sorted(counts, key=lambda p: (-counts[p], p)):
        alpha = c[3]
        if alpha and visible <= 32:
            mapping[c] = c
            continue
        # Use an original color as representative and keep alpha exact.
        best, distance = None, float("inf")
        for anchor, blocked in groups[alpha]:
            if c in blocked:
                continue
            if not alpha:
                best = anchor, blocked
                break
            delta = [abs(x - y) for x, y in zip(c[:3], anchor[:3])]
            error = sum(d * d for d in delta)
            if max(delta) <= RGB_LIMIT and error < distance:
                best, distance = (anchor, blocked), error
        if best is None:
            best = c, set()
            groups[alpha].append(best)
        anchor, blocked = best
        blocked.update(edges[c])
        mapping[c] = anchor
    return mapping


def optimize(group, strong):
    images = {b: rgba(b) for b in group}
    table = palette(images.values())
    if not table:
        return {}
    result = {}
    for data, image in images.items():
        values = pixels(image)
        if all(table[c] == c for c in values):
            continue
        # Apply the cutoff per frame even if a shared palette contains more colors.
        visible = {c for c in values if c[3]}
        if len(visible) <= 32 and any(table[c] != c for c in visible):
            continue
        if any(c[3] != table[c][3] or (c[3] and max(abs(x - y) for x, y in zip(c, table[c])) > RGB_LIMIT)
               for c in set(values)):
            raise ValueError("Lite color or alpha bounds exceeded")
        mapped = Image.new("RGBA", image.size)
        mapped.putdata([table[c] for c in values])
        candidate = encode_png(mapped, strong, png_profile(data))
        if len(candidate) < len(data):
            result[data] = candidate
    return result


def replacements(packs, strong=None):
    """Use a shared palette for portraits. Protect every copy of a mask."""
    names = defaultdict(set)
    for path in packs:
        for (kind, name), (_, blob) in assemble._pack(path).items():
            if kind == 3:
                names[blob].add(name)
    portraits = []
    result = {}
    for data, paths in names.items():
        result[data] = data
        if any(PROTECTED.search(n) for n in paths) or png_profile(data) is None:
            continue
        if any(PORTRAIT.search(n) for n in paths):
            portraits.append(data)
        else:
            result.update(optimize([data], strong))
    if portraits:
        result.update(optimize(portraits, strong))
    return result
