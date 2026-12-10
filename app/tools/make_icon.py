"""Draws the launcher icon (a blue CDJ-style waveform, the playhead on a beat) as PNGs without any imaging library."""
import math
import os
import struct
import sys
import zlib

TILE, BLUE, WHITE = (0x16, 0x16, 0x16), (0x2E, 0x6B, 0xF6), (255, 255, 255)  # BLUE as in NowPlayingScreen
BEATS = 2.4  # across the icon
FINE = 4  # samples across one pixel, each way


def sound(beat, u):
    """Height and whiteness, 0 to 1: a kick on each beat that falls away, a hat between them, and a wobble along u."""
    def tone(v):
        return 0.5 + 0.5 * math.sin(v * 61 + 1.3) * math.sin(v * 37 + 0.4)
    p = beat % 1
    kick = math.exp(-p * 2.6) * min(1, p * 40 + 0.45)
    hat = math.exp(-(p - 0.5) * 9) * 0.42 if p >= 0.5 else 0
    height = max(kick * (0.86 + 0.14 * tone(u)), hat * (0.8 + 0.2 * tone(u)), 0.10 + 0.08 * tone(u * 1.7))
    return min(1, height), min(1, math.exp(-p * 7) * 0.95 + hat * 1.6)


def png(path, size):
    middle, radius = size / 2, size * 0.18
    head = max(2, round(size / 24))  # the playhead's width, centred on whole pixels
    head += (size - head) % 2
    left, gap = (size - head) // 2, max(1, round(size / 48))
    start = left + head + gap  # the beat begins right after the playhead
    columns = []
    for x in range(size):
        if left <= x < left + head:
            columns.append((size * 0.42, WHITE))
        elif left - gap <= x < start:
            columns.append((0, TILE))
        else:
            u = (x - start) / size + 2.5
            height, white = sound((x - start) / size * BEATS, u)
            columns.append((height * size * 0.36, tuple(round(a + (b - a) * white * 0.75) for a, b in zip(BLUE, WHITE))))
    rows = []
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            half, colour = columns[x]
            tile = lit = 0
            for j in range(FINE):
                fy = y + (j + 0.5) / FINE
                lit += abs(fy - middle) <= half
                for i in range(FINE):
                    fx = x + (i + 0.5) / FINE
                    tile += math.hypot(max(radius - fx, 0, fx - size + radius), max(radius - fy, 0, fy - size + radius)) <= radius
            row += bytes(round(a + (b - a) * lit / FINE) for a, b in zip(TILE, colour)) + bytes([round(255 * tile / FINE ** 2)])
        rows.append(bytes(row))
    raw = zlib.compress(b"".join(rows), 9)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n")
        f.write(chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)))
        f.write(chunk(b"IDAT", raw))
        f.write(chunk(b"IEND", b""))


if __name__ == "__main__":
    res = sys.argv[1]
    for folder, size in (("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96)):
        png(os.path.join(res, folder, "ic_launcher.png"), size)
