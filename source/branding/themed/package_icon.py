#!/usr/bin/env python3
"""Packs a themed launcher icon: python3 package_icon.py <bg.png> <fg.png> <name> <N> <res dir>
-> mipmap-*/sg_icon_{bg,fg}_<name>.webp (108 dp layers), mipmap-*/icon_<N>_launcher{,_round}.webp (legacy),
mipmap-anydpi-v26/icon_<N>_launcher{,_round}.xml (adaptive, shared monochrome mark)."""
import os, sys
from PIL import Image, ImageDraw
bgp, fgp, name, n, res = sys.argv[1:6]
DENS = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
bg = Image.open(bgp).convert("RGBA"); fg = Image.open(fgp).convert("RGBA")
for d, s in DENS.items():
    os.makedirs(f"{res}/mipmap-{d}", exist_ok=True)
    bg.convert("RGB").resize((s, s), Image.LANCZOS).save(f"{res}/mipmap-{d}/sg_icon_bg_{name}.webp", "WEBP", quality=94, method=6)
    fg.resize((s, s), Image.LANCZOS).save(f"{res}/mipmap-{d}/sg_icon_fg_{name}.webp", "WEBP", quality=94, method=6)
full = Image.alpha_composite(bg, fg)
crop = full.crop((72, 72, 360, 360))
for d, s in LEGACY.items():
    pic = crop.resize((s, s), Image.LANCZOS)
    for suffix, round_ in (("", False), ("_round", True)):
        m = Image.new("L", (s * 4, s * 4), 0)
        dr = ImageDraw.Draw(m)
        if round_:
            dr.ellipse((0, 0, s * 4 - 1, s * 4 - 1), fill=255)
        else:
            dr.rounded_rectangle((0, 0, s * 4 - 1, s * 4 - 1), radius=int(s * 4 * 0.23), fill=255)
        m = m.resize((s, s), Image.LANCZOS)
        out = pic.copy(); out.putalpha(m)
        out.save(f"{res}/mipmap-{d}/icon_{n}_launcher{suffix}.webp", "WEBP", quality=94, method=6)
os.makedirs(f"{res}/mipmap-anydpi-v26", exist_ok=True)
for suffix in ("", "_round"):
    open(f"{res}/mipmap-anydpi-v26/icon_{n}_launcher{suffix}.xml", "w").write(
        f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Solegram {name} launcher icon (themed set, raster layers from branding/themed) -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@mipmap/sg_icon_bg_{name}"/>
    <foreground android:drawable="@mipmap/sg_icon_fg_{name}"/>
    <monochrome android:drawable="@drawable/sg_icon_fg_mono"/>
</adaptive-icon>
''')
print("packed", name, n)
