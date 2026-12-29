#!/usr/bin/env python3
"""Generate WiFiScope launcher icons (square + circular) for every density bucket.

Pure standard library (zlib/struct) so it runs anywhere; supersampling gives smooth edges.
Usage: python tools/gen_icons.py <res_dir>
"""
import math
import os
import struct
import sys
import zlib

BG = (61, 90, 254)          # indigo #3D5AFE
BG_DARK = (26, 35, 120)
FG = (255, 255, 255)
DOT = (255, 214, 0)         # amber dot

SUPERSAMPLE = 4


def lerp(a, b, t):
    return a + (b - a) * t


def sample(x, y, size, round_icon):
    """Return RGBA for a point in [0,size) x [0,size) supersampled space."""
    u = x / size
    v = y / size

    # --- background shape ---
    if round_icon:
        dx, dy = u - 0.5, v - 0.5
        if math.hypot(dx, dy) > 0.5:
            return (0, 0, 0, 0)
        # subtle vertical gradient
        t = v
        bg = tuple(int(lerp(c1, c2, t * 0.55)) for c1, c2 in zip(BG, BG_DARK))
    else:
        radius = 0.20
        cx = min(max(u, radius), 1.0 - radius)
        cy = min(max(v, radius), 1.0 - radius)
        if math.hypot(u - cx, v - cy) > radius:
            return (0, 0, 0, 0)
        t = v
        bg = tuple(int(lerp(c1, c2, t * 0.55)) for c1, c2 in zip(BG, BG_DARK))

    # --- Wi-Fi arcs, centred near the bottom ---
    cx, cy = 0.5, 0.74
    dx, dy = u - cx, v - cy
    # only the upper half counts
    if dy < 0:
        r = math.hypot(dx, dy)
        angle = math.atan2(-dy, dx)  # 0 .. 90 deg from horizontal
        if 18 <= angle <= 162:
            for radius, thickness, alpha in ((0.315, 0.075, 255), (0.205, 0.075, 235), (0.095, 0.075, 210)):
                if abs(r - radius) <= thickness / 2:
                    return (FG[0], FG[1], FG[2], alpha)
    # --- amber source dot ---
    if math.hypot(dx, dy) <= 0.048:
        return (DOT[0], DOT[1], DOT[2], 255)

    return (bg[0], bg[1], bg[2], 255)


def render(size, round_icon):
    hi = size * SUPERSAMPLE
    rows = []
    for py in range(size):
        row = bytearray()
        for px in range(size):
            acc_r = acc_g = acc_b = acc_a = 0
            for sy in range(SUPERSAMPLE):
                for sx in range(SUPERSAMPLE):
                    r, g, b, a = sample(px * SUPERSAMPLE + sx + 0.5, py * SUPERSAMPLE + sy + 0.5, hi, round_icon)
                    acc_r += r
                    acc_g += g
                    acc_b += b
                    acc_a += a
            n = SUPERSAMPLE * SUPERSAMPLE
            row += bytes((acc_r // n, acc_g // n, acc_b // n, acc_a // n))
        rows.append(bytes(row))
    return rows


def write_png(path, size, rows):
    raw = b"".join(b"\x00" + row for row in rows)

    def chunk(tag, data):
        return (struct.pack(">I", len(data)) + tag + data +
                struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    header = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) +
           chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))
    with open(path, "wb") as handle:
        handle.write(png)


DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}


def main():
    if len(sys.argv) < 2:
        print("usage: gen_icons.py <res_dir>")
        return 1
    res_dir = sys.argv[1]
    for density, size in DENSITIES.items():
        folder = os.path.join(res_dir, "mipmap-%s" % density)
        os.makedirs(folder, exist_ok=True)
        write_png(os.path.join(folder, "ic_launcher.png"), size, render(size, round_icon=False))
        write_png(os.path.join(folder, "ic_launcher_round.png"), size, render(size, round_icon=True))
        print("wrote %s (%dx%d)" % (folder, size, size))
    return 0


if __name__ == "__main__":
    sys.exit(main())
