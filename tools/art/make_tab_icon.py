"""Creative tab icons for Cozy Tales: Fishing, in the style of vanilla's top-level tab icons.

Vanilla (Common/Icons/ItemCategories/<Name>.png and <Name>Active.png, 88 x 88):
  normal  flat cool grey, vertical gradient (113,117,124) at y=8 to (89,94,102) at y=80, no outline
  active  1 px pale gold rim on every edge (cuts included) over a gold fill that is brightest a little
          above the middle and darkens toward the top, the sides and the bottom
Subcategory icons are white 48 x 48 silhouettes the client tints.

The client finds the selected icon by adding "Active" to the tab's icon name, so the category JSON names only
CozyTalesFishing.png.

Usage: python tools/art/make_tab_icon.py [out_dir]   (default: the mod's Common/Icons/ItemCategories)
"""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

S = 8            # supersampling
N = 88           # icon size
W = N * S


def P(x, y):
    return (x * S, y * S)


def bez(p0, p1, p2, p3, n=40):
    out = []
    for i in range(n + 1):
        t = i / n
        a = (1 - t) ** 3
        b = 3 * (1 - t) ** 2 * t
        c = 3 * (1 - t) * t ** 2
        d = t ** 3
        out.append((a * p0[0] + b * p1[0] + c * p2[0] + d * p3[0], a * p0[1] + b * p1[1] + c * p2[1] + d * p3[1]))
    return out


def rot(pts, cx, cy, deg):
    r = math.radians(deg)
    cs, sn = math.cos(r), math.sin(r)
    return [(cx + (x - cx) * cs - (y - cy) * sn, cy + (x - cx) * sn + (y - cy) * cs) for x, y in pts]


def new():
    return Image.new("L", (W, W), 0)


def fill(img, pts):
    ImageDraw.Draw(img).polygon([P(*p) for p in pts], fill=255)


def stroke(img, pts, width, value=255):
    """A round-capped stroke drawn as discs stamped along the path (PIL's wide lines leave holes in curves)."""
    d = ImageDraw.Draw(img)
    r = width * S / 2
    step = 0.25
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        n = max(1, int(math.hypot(x1 - x0, y1 - y0) / step))
        for i in range(n + 1):
            x = (x0 + (x1 - x0) * i / n) * S
            y = (y0 + (y1 - y0) * i / n) * S
            d.ellipse((x - r, y - r, x + r, y + r), fill=value)


def circle(img, cx, cy, r, value=255):
    ImageDraw.Draw(img).ellipse((P(cx - r, cy - r)[0], P(cx - r, cy - r)[1], P(cx + r, cy + r)[0], P(cx + r, cy + r)[1]), fill=value)


def arr(img):
    return np.array(img) > 127


def dilate(m, px):
    """Grow a boolean mask by px supersampled pixels (square)."""
    out = m.copy()
    for _ in range(px):
        p = np.pad(out, 1)
        out = p[1:-1, 1:-1] | p[:-2, 1:-1] | p[2:, 1:-1] | p[1:-1, :-2] | p[1:-1, 2:]
    return out


# ---------------------------------------------------------------- shapes (88-unit coordinates)
FISH_TILT = 0
FCX, FCY = 32, 54        # fish pivot
FISH_DX = -3             # fish moved left, clear of the hook
CUT = 3.4                # width of the cuts between parts, as vanilla's


def T(pts):
    return [(x + FISH_DX, y) for x, y in rot(pts, FCX, FCY, FISH_TILT)]


def fish_parts():
    nose = (61, 53)
    tail_base = (21, 54)
    upper = bez(nose, (57, 27), (31, 26), tail_base)
    lower = bez(tail_base, (31, 83), (57, 81), nose)
    body = upper + lower[1:]
    tail = [(25, 54), (5, 32), (12, 54), (5, 76)]
    # dorsal fin: leading edge from the head up to a tip swept back, concave trailing edge down to the back
    dorsal = bez((50, 37), (45, 27), (33, 21), (21, 20), 20) + bez((21, 20), (27, 26), (28, 33), (32, 39), 14)[1:] + [(42, 40)]
    return T(body), T(tail), T(dorsal)


def build_mask():
    body, tail, dorsal = fish_parts()

    fish = new()
    fill(fish, body)
    fill(fish, tail)
    fill(fish, dorsal)
    fish_m = arr(fish)

    # cuts: tail from body, gill arc; eye hole
    cuts = new()
    stroke(cuts, T(bez((24, 39), (20, 48), (20, 60), (24, 69), 14)), CUT)
    stroke(cuts, T(bez((47.5, 36), (42, 46), (42, 62), (47.5, 72), 18)), CUT)
    ex, ey = T([(53, 47)])[0]
    circle(cuts, ex, ey, 3.7)
    cuts_m = arr(cuts)

    # the hook, beside the fish's mouth: eye at the top, shank, bend, point with barb rising toward the mouth
    hook = new()
    sw = 9.5                     # stroke width
    sx = 81.5                    # shank centre line
    cx, cy, r = 73.5, 57, 8      # bend
    h = sw / 2
    stroke(hook, [(sx, 15), (sx, cy)], sw)
    bend = [(cx + r * math.cos(math.radians(a)), cy + r * math.sin(math.radians(a))) for a in range(0, 181, 5)]
    stroke(hook, bend, sw)
    ax = cx - r
    # point: the outer edge runs straight up to the tip, the barb flares inward toward the shank
    fill(hook, [(ax - h, cy), (ax - h, cy - 9), (ax - 0.5, cy - 20), (ax + h + 2.5, cy - 8), (ax + h, cy - 7), (ax + h, cy)])
    circle(hook, sx, 8.5, 6.8)
    hook_m = arr(hook)
    hole = new()
    circle(hole, sx, 8.5, 3.0)
    hook_m &= ~arr(hole)

    # the fish sits in front: clear a gap around it in the hook
    hook_m &= ~dilate(fish_m, int(CUT * S))

    return (fish_m & ~cuts_m) | hook_m


def downsample(m, size):
    img = Image.fromarray((m * 255).astype(np.uint8))
    return np.array(img.resize((size, size), Image.Resampling.BOX)).astype(float) / 255.0


def grey_icon(alpha):
    h, w = alpha.shape
    out = np.zeros((h, w, 4), float)
    top, bot = np.array([113, 117, 124], float), np.array([89, 94, 102], float)
    for y in range(h):
        t = min(max((y - 8) / 72.0, 0), 1)
        out[y, :, :3] = top + (bot - top) * t
    out[..., 3] = alpha * 255
    return out


GOLD = [  # (r, colour) along the distance from the bright spot
    (0.00, (255, 226, 146)),
    (0.30, (253, 213, 128)),
    (0.60, (244, 194, 100)),
    (1.00, (216, 158, 52)),
]
RIM = np.array([247, 217, 152], float)


def gold_at(r):
    r = min(max(r, 0.0), 1.0)
    for (r0, c0), (r1, c1) in zip(GOLD, GOLD[1:]):
        if r <= r1:
            t = (r - r0) / (r1 - r0)
            return np.array(c0, float) + (np.array(c1, float) - np.array(c0, float)) * t
    return np.array(GOLD[-1][1], float)


def gold_icon(alpha):
    h, w = alpha.shape
    out = np.zeros((h, w, 4), float)
    solid = alpha >= 0.98
    # rim: opaque texels touching a texel that is not opaque (8-neighbourhood), plus every partial texel
    p = np.pad(solid, 1, constant_values=False)
    inner = np.ones_like(solid)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            inner &= p[1 + dy:1 + dy + h, 1 + dx:1 + dx + w]
    for y in range(h):
        for x in range(w):
            r = math.hypot((x + 0.5 - 44) / 46.0, (y + 0.5 - 40) / 44.0)
            out[y, x, :3] = gold_at(r)
    rim = ~inner
    out[rim, :3] = RIM
    out[..., 3] = alpha * 255
    return out


def white_icon(alpha):
    out = np.zeros(alpha.shape + (4,), float)
    out[..., :3] = 255
    out[..., 3] = alpha * 255
    return out


def save(arr4, path):
    a = np.clip(np.round(arr4), 0, 255).astype(np.uint8)
    Image.fromarray(a, "RGBA").save(path, optimize=True)


def main():
    default = Path(__file__).resolve().parents[2] / "src/main/resources/Common/Icons/ItemCategories"
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else default
    out.mkdir(parents=True, exist_ok=True)
    m = build_mask()
    a88 = downsample(m, 88)
    save(grey_icon(a88), out / "CozyTalesFishing.png")
    save(gold_icon(a88), out / "CozyTalesFishingActive.png")
    # 48 px subcategory icon: vanilla children keep a 4 px margin (content about 40 px)
    a40 = downsample(m, 40)
    a48 = np.zeros((48, 48))
    a48[4:44, 4:44] = a40
    save(white_icon(a48), out / "CozyTalesFishing-Items.png")
    print("wrote", out)


if __name__ == "__main__":
    main()
