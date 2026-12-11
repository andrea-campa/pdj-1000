"""Draws the start-up picture and its animation: the name on a fourteen-segment display, in the app's colours.

The characters scramble and lock in one by one. The still picture is the animation's first frame.
"""
import io
import os
import random
import zipfile

from PIL import Image, ImageDraw

W, H, SCALE = 480, 360, 3
FPS, FRAMES = 20, 76
NAME = "YDJ-1000"
CELL_W, CELL_H, GAP, BAR, SLANT = 45, 104, 10, 8, 0.09
LEFT, TOP = (W - len(NAME) * CELL_W - (len(NAME) - 1) * GAP) / 2 - 4, 112
LIT = {"Y": "f b g1 g2 l", "P": "a b e f g1 g2", "D": "a b c d i l", "J": "b c d e", "-": "g1 g2", "1": "b c", "0": "a b c d e f"}
SEGMENTS = "a b c d e f g1 g2 h i j k l m".split()


def mix(a, b, t):
    t = max(0, min(1, t))
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


# as in app/src/app/ydj1000/ui/Ui.java: SCREEN, FG, ACCENT, SEL_STRONG, and a faint SEL for what is off
SCREEN, FG, BLUE, NOISE = (0x16, 0x16, 0x16), (0xF2, 0xF2, 0xF2), (0x3D, 0x9B, 0xFF), (0x2F, 0x56, 0x85)
OFF = mix(SCREEN, (0x25, 0x40, 0x5F), 0.42)


def shapes(x, y):
    """The outline of each segment of the character at x, y."""
    k, g, w, h = BAR, 1.3, CELL_W, CELL_H
    left, right, centre = x + k / 2, x + w - k / 2, x + w / 2
    top, middle, bottom = y + k / 2, y + h / 2, y + h - k / 2

    def across(a, b, v):
        return [(a + g, v), (a + g + k / 2, v - k / 2), (b - g - k / 2, v - k / 2), (b - g, v), (b - g - k / 2, v + k / 2), (a + g + k / 2, v + k / 2)]

    def down(u, a, b):
        return [(u, a + g), (u + k / 2, a + g + k / 2), (u + k / 2, b - g - k / 2), (u, b - g), (u - k / 2, b - g - k / 2), (u - k / 2, a + g + k / 2)]

    def slanting(x1, x2, flip):
        s, way, y1, y2 = k * 0.62, 1 if x2 > x1 else -1, top + e, middle - e
        pts = [(x1, y1), (x1 + way * s * 0.75, y1), (x2, y2 - s * 1.9), (x2, y2), (x2 - way * s * 0.75, y2), (x1, y1 + s * 1.9)]
        return [(u, 2 * middle - v) for u, v in pts] if flip else pts

    e = k / 2 + g * 1.4
    out = {"a": across(left, right, top), "d": across(left, right, bottom), "g1": across(left, centre, middle), "g2": across(centre, right, middle),
           "f": down(left, top, middle), "b": down(right, top, middle), "e": down(left, middle, bottom), "c": down(right, middle, bottom),
           "i": down(centre, top + k * 0.35, middle), "l": down(centre, middle, bottom - k * 0.35),
           "h": slanting(left + e, centre - e, False), "j": slanting(right - e, centre + e, False),
           "k": slanting(left + e, centre - e, True), "m": slanting(right - e, centre + e, True)}
    return {s: [((u + (y + h - v) * SLANT) * SCALE, v * SCALE) for u, v in pts] for s, pts in out.items()}


def frame(n=0):
    """Picture n of the loop: the name, 0 to 2; it breaks up; a scramble; a character locks every 5 frames from 18."""
    im = Image.new("RGB", (W * SCALE, H * SCALE), SCREEN)
    d = ImageDraw.Draw(im)
    for i, ch in enumerate(NAME):
        lock, chance = 18 + i * 5, random.Random(i * 977 + n // 2)
        own, locked = LIT[ch].split(), n < 3 or n >= lock
        flash = 1 - (n - lock) / 7 if n >= lock else 0
        if locked:
            lit, colour = own, mix(BLUE, FG, flash)
        elif n < 8:
            lit, colour = [s for s in own if chance.random() > (n - 2) / 6], BLUE
        else:
            lit, colour = [s for s in SEGMENTS if chance.random() < 0.42], NOISE
        x = LEFT + i * (CELL_W + GAP)
        outlines = shapes(x, TOP)
        for s in sorted(SEGMENTS, key=lambda s: s in lit):  # the lit ones on top
            d.polygon(outlines[s], fill=colour if s in lit else OFF)
        y = TOP + CELL_H + 26
        d.rounded_rectangle([v * SCALE for v in (x, y, x + CELL_W, y + 7)], 3 * SCALE, fill=mix(BLUE, FG, flash) if locked else OFF)
    return im.resize((W, H), Image.LANCZOS)


def rgb565(im):
    """The still picture's format. Its few shades would tint the dark grey, so neighbouring pixels share the rounding (dithering)."""
    order = (0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    out = bytearray()
    for i, (r, g, b) in enumerate(im.getdata()):
        up = (order[i // W % 4 * 4 + i % W % 4] + 0.5) / 16
        v = int(r * 31 / 255 + up) << 11 | int(g * 63 / 255 + up) << 5 | int(b * 31 / 255 + up)
        out += bytes((v & 255, v >> 8))
    return bytes(out)


def animation():
    """bootanimation.zip: stored, not compressed, or Android will not play it."""
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as z:
        def add(name, data):
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), data)
        add("desc.txt", "%d %d %d\np 0 0 part0\n" % (W, H, FPS))
        for n in range(FRAMES):
            png = io.BytesIO()
            frame(n).quantize(64, dither=Image.Dither.NONE).save(png, "PNG", optimize=True)
            add("part0/%03d.png" % n, png.getvalue())
    return out.getvalue()


if __name__ == "__main__":
    import sys
    folder = sys.argv[1]
    ims = [frame(n) for n in range(FRAMES)]
    ims[0].save(os.path.join(folder, "start-up.png"))
    ims[0].save(os.path.join(folder, "start-up.gif"), save_all=True, append_images=ims[1:], duration=1000 // FPS, loop=0)
