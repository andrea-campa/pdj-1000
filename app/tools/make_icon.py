"""Draws the launcher icon (dark tile, coloured waveform bars) as PNGs without any imaging library."""
import math
import os
import struct
import sys
import zlib


def png(path, size):
    bars = [0.35, 0.6, 0.9, 0.55, 1.0, 0.7, 0.45, 0.8, 0.5, 0.3]
    colours = [(0xF3, 0x5F, 0xB0), (0xEF, 0x44, 0x44), (0xF5, 0x93, 0x31), (0xEB, 0xCB, 0x2F), (0x43, 0xC4, 0x63),
               (0x2E, 0xC4, 0xC9), (0x3D, 0x7F, 0xF2), (0x9D, 0x63, 0xF2), (0x3D, 0x9B, 0xFF), (0xF2, 0xF2, 0xF2)]
    radius = size * 0.18
    rows = []
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            # rounded tile
            dx = max(radius - x, 0, x - (size - 1 - radius))
            dy = max(radius - y, 0, y - (size - 1 - radius))
            inside = math.hypot(dx, dy) <= radius
            r, g, b, a = (0x16, 0x16, 0x16, 255) if inside else (0, 0, 0, 0)
            if inside:
                left, width = size * 0.16, size * 0.68
                i = int((x - left) / (width / len(bars)))
                if 0 <= i < len(bars) and (x - left) % (width / len(bars)) < width / len(bars) * 0.62:
                    half = bars[i] * size * 0.30
                    if abs(y - size / 2) <= half:
                        r, g, b = colours[i]
            row += bytes([r, g, b, a])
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
