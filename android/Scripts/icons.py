#!/usr/bin/env python3
"""The launcher icon, drawn from the Mac app's own artwork. Run it when that changes; needs Pillow.

Android shows the middle 72 of a layer's 108 dp and keeps the rest for movement. Artwork filling the
whole layer is therefore shown half as large again, its edges cut away. So the artwork is the middle 72,
and the sky round it is its own edge, mirrored.
"""
import os, sys
from PIL import Image, ImageDraw

here = os.path.dirname(os.path.abspath(__file__))
SOURCE = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "../../Lumiere/Resources/AppIcon.png")
RES = os.path.join(here, "../app/src/main/res")
SCALES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


# How much of each edge holds nothing but sky: the triangle's points begin just past it.
SKY = 0.16


def reached(art, side, margin):
    """`art` with `margin` more columns at each side, its own edge going out and back as often as it takes."""
    out = Image.new("RGB", (side, art.height))
    out.paste(art, (margin, 0))
    sky = round(art.width * SKY)
    for step in range(margin):
        there = step % (2 * sky)
        there = there if there < sky else 2 * sky - 1 - there
        out.paste(art.crop((there, 0, there + 1, art.height)), (margin - 1 - step, 0))
        far = art.width - 1 - there
        out.paste(art.crop((far, 0, far + 1, art.height)), (margin + art.width + step, 0))
    return out


def layer(art, side):
    """`art` in the middle two thirds of a square of `side`, and sky out to its edges."""
    middle = round(side * 72 / 108)
    margin = (side - middle) // 2
    wide = reached(art.resize((middle, middle), Image.LANCZOS), side, margin)
    return reached(wide.transpose(Image.Transpose.TRANSPOSE), side, margin).transpose(Image.Transpose.TRANSPOSE)


def rounded(art, side):
    """`art` with the corners the Mac app gives it (RenderIcon.swift)."""
    mask = Image.new("L", (side * 4, side * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, side * 4 - 1, side * 4 - 1), radius=side * 4 * 220 / 1024, fill=255)
    out = art.resize((side, side), Image.LANCZOS).convert("RGBA")
    out.putalpha(mask.resize((side, side), Image.LANCZOS))
    return out


if __name__ == "__main__":
    art = Image.open(SOURCE).convert("RGB")
    for name, scale in SCALES.items():
        folder = os.path.join(RES, f"mipmap-{name}")
        layer(art, round(108 * scale)).save(os.path.join(folder, "ic_launcher_background.png"), optimize=True)
        rounded(art, round(48 * scale)).save(os.path.join(folder, "ic_launcher.png"), optimize=True)
    rounded(art, 432).save(os.path.join(RES, "drawable-nodpi", "boot_icon.png"), optimize=True)
    print("drawn from", os.path.normpath(SOURCE))
