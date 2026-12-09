#!/usr/bin/env python3
"""Solegram "Mask" launcher icon, rendered (not drawn): the mark with its right half under a cracked bone mask,
over a moonlit desert of white sand at night.

Everything is original: the mask is our own (jagged break down the middle, one eye slit, red claw strokes, the
message lines turned into teeth); the background is a generic night desert (dunes from a height map, ray-cast moon
shadows, ripples, a thin crescent, faint stars, two small bare white trees). No character, building or logo of any show.

    python3 mask.py <res dir> <preview dir>
Writes mipmap-*/sg_icon_bg_mask.webp, sg_icon_fg_mask.webp, icon_47_launcher(_round).webp and previews.
Needs numpy, Pillow and Playwright (for the vector masks of the shapes).
"""
import json
import math
import os
import subprocess
import sys
import tempfile

import numpy as np
from PIL import Image, ImageChops, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
MARK = json.load(open(os.path.join(HERE, "markdata.json")))
W = 432
SS = 2
N = W * SS
U = N / 108.0
RNG = np.random.default_rng(1105)

# ---------------------------------------------------------------- helpers


def smooth(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)


def gauss(a, radius):
    if radius <= 0:
        return a
    pad = int(radius * 3) + 1
    big = np.pad(a, pad, mode='edge')
    fy = np.fft.fftfreq(big.shape[0])[:, None]
    fx = np.fft.rfftfreq(big.shape[1])[None, :]
    k = np.exp(-2 * (math.pi * radius) ** 2 * (fx * fx + fy * fy))
    out = np.fft.irfft2(np.fft.rfft2(big) * k, big.shape)
    return out[pad:pad + a.shape[0], pad:pad + a.shape[1]].astype(np.float32)


def value_noise(shape, cells, seed):
    """Smooth value noise: a random grid upscaled bicubically."""
    r = np.random.default_rng(seed).random((cells, cells)).astype(np.float32)
    im = Image.fromarray((r * 65535).astype(np.uint16).astype(np.int32), mode="I").convert("F")
    im = im.resize((shape[1], shape[0]), Image.BICUBIC)
    return np.asarray(im, dtype=np.float32) / 65535.0


def fbm(shape, base, octaves, seed, gain=0.5):
    out = np.zeros(shape, np.float32)
    amp, tot = 1.0, 0.0
    for o in range(octaves):
        out += amp * value_noise(shape, max(2, int(base * 2 ** o)), seed + o * 17)
        tot += amp
        amp *= gain
    return out / tot


def hexrgb(h):
    h = h.lstrip('#')
    return np.array([int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4)], np.float32)


def mix(a, b, t):
    t = np.asarray(t, np.float32)
    colour = np.shape(a)[-1:] == (3,) or np.shape(b)[-1:] == (3,)
    if t.ndim >= 1 and colour and t.shape[-1:] != (3,):
        t = t[..., None]
    return a * (1 - t) + b * t

# ---------------------------------------------------------------- background: a night desert


def desert():
    H = N
    out = np.zeros((H, N, 3), np.float32)
    yy, xx = np.mgrid[0:H, 0:N].astype(np.float32)
    u, v = xx / N, yy / H
    horizon = 0.585

    # sky: black above, cold moonlit haze at the horizon
    sky_top, sky_mid, sky_hor = hexrgb('#020306'), hexrgb('#0b0f17'), hexrgb('#3b4452')
    t = np.clip((v - 0.0) / horizon, 0, 1)
    sky = mix(sky_top, sky_mid, smooth(0, 0.7, t)) * 1.0
    sky = mix(sky, sky_hor, smooth(0.55, 1.0, t) ** 1.6)
    # the moon: a thin crescent, upper left, with a soft halo
    mx, my, mr = 0.285, 0.215, 0.058
    d = np.hypot(u - mx, v - my)
    d2 = np.hypot(u - (mx + 0.024), v - (my - 0.016))
    disk = smooth(mr + 0.0015, mr - 0.0015, d)
    bite = smooth(mr * 0.94 + 0.0015, mr * 0.94 - 0.0015, d2)
    cres = np.clip(disk - bite, 0, 1)
    limb = 0.82 + 0.18 * smooth(mr, mr * 0.3, d)
    moon_col = hexrgb('#f4f1e8')
    halo = 0.30 * np.exp(-np.maximum(d - mr, 0) / 0.045) + 0.11 * np.exp(-np.maximum(d - mr, 0) / 0.16)
    sky = sky + hexrgb('#9fb2c8') * halo[..., None] * 0.55
    # faint stars
    stars = np.zeros((H, N), np.float32)
    n = 260
    sx, sy = RNG.random(n), RNG.random(n) * horizon * 0.95
    sb = RNG.random(n) ** 3
    for x0, y0, b in zip(sx, sy, sb):
        px, py = int(x0 * N), int(y0 * H)
        stars[py, px] = max(stars[py, px], 0.25 + 0.75 * b)
    stars = gauss(stars, 0.6) * 2.2
    stars *= smooth(horizon, horizon * 0.55, v) * (1 - smooth(mr * 3.5, mr * 1.2, d))
    sky = sky + stars[..., None] * hexrgb('#dfe6f2')
    sky = mix(sky, moon_col * limb[..., None], cres)
    out[:] = sky

    # ---- the ground: a height map of dunes, rendered column by column (voxel-space style)
    M = 768
    mz, mxg = np.mgrid[0:M, 0:M].astype(np.float32) / M  # map z (forward), x
    warp = (fbm((M, M), 3, 4, 31) - 0.5) * 0.55
    ang = math.radians(-24)
    s = (mxg * math.cos(ang) + mz * math.sin(ang)) * 5.4 + warp * 1.2
    f = s - np.floor(s)
    prof = np.where(f < 0.72, f / 0.72, (1 - f) / 0.28)          # gentle windward, steep slip face
    prof = prof - 0.55 * (1 - smooth(0.0, 0.2, np.abs(f - 0.72))) * 0  # (crest stays sharp)
    crest = prof ** 1.35
    big = fbm((M, M), 2, 3, 53)
    big2 = fbm((M, M), 2, 2, 211)
    hmap = 0.12 * crest * (0.45 + 0.9 * big) + 0.10 * big + 0.30 * smooth(0.25, 0.95, big2) ** 1.4
    ripples = np.sin((mxg * math.cos(ang + 0.4) + mz * math.sin(ang + 0.4)) * 260 + warp * 30) * 0.0006
    hmap = hmap + ripples * 0.25 * smooth(0.3, 0.9, 1 - crest)
    hmap += (fbm((M, M), 24, 3, 77) - 0.5) * 0.004
    hmap = gauss(hmap.astype(np.float32), 1.6)
    # normals and moon shadows on the map
    gz, gx = np.gradient(hmap, 1.0 / M)
    nrm = np.stack([-gx, np.ones_like(hmap) * 1.0, -gz], -1)
    nrm /= np.linalg.norm(nrm, axis=-1, keepdims=True)
    L = np.array([-0.86, 0.40, -0.12], np.float32)   # moonlight from the left, low
    L /= np.linalg.norm(L)
    lam = np.clip(nrm @ L, 0, 1)
    shadow = np.ones_like(hmap)
    step = 1.0 / M
    hz = hmap.copy()
    for k in range(1, 140):
        dx, dz = L[0] / math.hypot(L[0], L[2]) * k * step * 2, L[2] / math.hypot(L[0], L[2]) * k * step * 2
        ix = int(round(dx * M)); iz = int(round(dz * M))
        sh = np.roll(np.roll(hmap, -iz, axis=0), -ix, axis=1)
        rise = (L[1] / math.hypot(L[0], L[2])) * k * step * 2
        shadow = np.minimum(shadow, smooth(-0.004, 0.010, (hz + rise) - sh))
    shadow = gauss(shadow, 2.5)
    sand_lit, sand_dark = hexrgb('#f3f3f0'), hexrgb('#222834')
    grain = fbm((M, M), 160, 2, 91)
    light = 0.06 + 0.94 * lam * shadow
    sky_fill = 0.10 + 0.14 * np.clip(nrm[..., 1], 0, 1)
    col_map = mix(sand_dark, sand_lit, np.clip(light + sky_fill * 0.4, 0, 1) ** 0.9)
    col_map *= (0.94 + 0.12 * grain)[..., None]

    # camera: one ray per ground pixel, marched over the height map (bilinear), refined at the hit
    fog_col = hexrgb('#2c323d')
    cam_h, fov = 0.24, 1.25
    rows = np.arange(int((horizon - 0.12) * H), H)
    py, px = np.meshgrid(rows, np.arange(N), indexing='ij')
    ry = ((horizon * H - py) / H * fov).astype(np.float32)        # < 0 below the horizon
    rx = ((px / N - 0.5) * fov).astype(np.float32)
    ry, rx = ry.ravel(), rx.ravel()
    blurred = np.stack([gauss(col_map[..., c], 6.0) for c in range(3)], -1)
    hmap_far = gauss(hmap, 4.0)

    def sample(arr, x, z):
        fx = (x * 0.55 + 0.37) * M
        fz = (z * 0.55 + 0.11) * M
        x0 = np.floor(fx).astype(np.int64); z0 = np.floor(fz).astype(np.int64)
        tx = (fx - x0).astype(np.float32); tz = (fz - z0).astype(np.float32)
        x0 %= M; z0 %= M; x1 = (x0 + 1) % M; z1 = (z0 + 1) % M
        if arr.ndim == 3:
            tx = tx[:, None]; tz = tz[:, None]
        return (arr[z0, x0] * (1 - tx) + arr[z0, x1] * tx) * (1 - tz) + (arr[z1, x0] * (1 - tx) + arr[z1, x1] * tx) * tz

    n_px = ry.size
    t_hit = np.full(n_px, np.inf, np.float32)
    alive = np.ones(n_px, bool)
    t_prev = np.full(n_px, 0.02, np.float32)
    d_prev = np.full(n_px, cam_h, np.float32)
    t = 0.02
    while t < 7.0 and alive.any():
        t_next = t * 1.010 + 0.0015
        idx = np.nonzero(alive)[0]
        tt = np.float32(t_next)
        yr = cam_h + ry[idx] * tt
        zz = np.full(idx.size, tt, np.float32)
        wf = float(smooth(0.7, 3.0, np.float32(tt)))
        hh = sample(hmap, rx[idx] * tt, zz) * (1 - wf) + sample(hmap_far, rx[idx] * tt, zz) * wf
        d = yr - hh
        hit = d <= 0
        if hit.any():
            hi = idx[hit]
            # bisection between the last point above and this one below
            lo = t_prev[hi].copy(); up = np.full(hi.size, tt, np.float32)
            for _ in range(7):
                mid = (lo + up) * 0.5
                wm = smooth(0.7, 3.0, mid)
                dm = cam_h + ry[hi] * mid - (sample(hmap, rx[hi] * mid, mid) * (1 - wm) + sample(hmap_far, rx[hi] * mid, mid) * wm)
                above = dm > 0
                lo = np.where(above, mid, lo); up = np.where(above, up, mid)
            t_hit[hi] = (lo + up) * 0.5
            alive[hi] = False
        keep = idx[~hit]
        t_prev[keep] = tt
        d_prev[keep] = d[~hit]
        t = t_next
    got = np.isfinite(t_hit)

    th = np.where(got, t_hit, 7.0)
    hx, hz = rx * th, th
    c_near = sample(col_map, hx, hz)
    c_far = sample(blurred, hx, hz)
    far = smooth(0.5, 2.6, th)[:, None]
    c = c_near * (1 - far) + c_far * far
    fogk = (smooth(0.8, 7.0, th) ** 1.1 * 0.55)[:, None]
    c = c * (1 - fogk) + fog_col * fogk
    c = np.where(got[:, None], c, out[rows[0]:H].reshape(-1, 3))
    g = c.reshape(len(rows), N, 3)
    # distance blur: the far sand is finer than a pixel (no dotted crests or blocks)
    gb = np.stack([gauss(g[..., ch], 2.2) for ch in range(3)], -1)
    gbb = np.stack([gauss(g[..., ch], 5.0) for ch in range(3)], -1)
    dist = th.reshape(len(rows), N)
    w1 = smooth(0.6, 2.0, dist)[..., None]
    w2 = smooth(2.0, 5.0, dist)[..., None]
    hitg = got.reshape(len(rows), N)[..., None]
    g = g * (1 - w1 * hitg) + gb * w1 * hitg
    g = g * (1 - w2 * hitg) + gbb * w2 * hitg
    out[rows[0]:H] = g
    # soften the seam at the horizon with the haze
    hz_band = np.exp(-np.abs(v - horizon) / 0.008) * 0.10
    out = mix(out, fog_col * 1.05, hz_band)

    # small bare white trees on the far dunes
    trees = Image.new("L", (N, H), 0)
    tdraw = ImageDraw.Draw(trees)

    def branch(x, y, a, length, w, depth, r):
        if depth == 0 or length < 1.2:
            return
        x2, y2 = x + math.cos(a) * length, y - math.sin(a) * length
        tdraw.line((x, y, x2, y2), fill=255, width=max(1, int(round(w))))
        kids = 2 if depth > 1 else 1
        for i in range(kids + (1 if r.random() < 0.35 else 0)):
            na = a + (r.random() - 0.5) * 1.3 + (0.42 if i == 0 else -0.42)
            branch(x2, y2, na, length * (0.62 + r.random() * 0.18), w * 0.66, depth - 1, r)

    r = np.random.default_rng(7)
    for tx, ty, size in ((0.15, 0.605, 0.10), (0.845, 0.618, 0.085), (0.235, 0.598, 0.05)):
        x0, y0 = tx * N, ty * H
        branch(x0, y0, math.pi / 2 + (r.random() - 0.5) * 0.2, size * H * 0.38, size * N * 0.05, 6, r)
    tmask = np.asarray(trees, np.float32) / 255.0
    tmask = gauss(tmask, 0.5)
    tree_col = hexrgb('#cfcfca') * (0.75 + 0.25 * (1 - v))[..., None]
    out = mix(out, mix(tree_col, fog_col, np.full((H, N), 0.35, np.float32)), np.clip(tmask * 1.4, 0, 1))

    # film grain and a soft vignette
    out *= (1 - 0.45 * smooth(0.35, 0.95, np.hypot(u - 0.5, v - 0.5) * 1.25))[..., None]
    out += (RNG.random((H, N, 1)).astype(np.float32) - 0.5) * 0.025
    return np.clip(out, 0, 1)

# ---------------------------------------------------------------- foreground: the mark and the mask


MASK = ("M54.6,34.2 A21.25,21.25 0 0 1 75.6,55.6 C75.4,59.4 74.6,61.9 72.6,64.6 C70.4,68.9 67.2,72.3 63.6,74.0 "
        "C60.9,75.0 58.0,75.0 55.4,74.6 L56.3,71.7 L53.4,69.2 L55.9,65.9 L53.0,62.9 L55.7,59.2 L52.8,55.6 "
        "L55.5,51.3 L53.1,47.6 L55.6,43.3 L53.5,39.4 L55.4,36.6 Z")
EYE = "M57.6,49.0 C60.4,45.2 65.8,44.3 70.6,46.3 C67.8,50.8 62.1,52.2 57.6,49.0 Z"
CLAWS = ["M60.0,53.4 C64.0,54.2 68.6,56.5 72.8,59.9 C68.2,57.9 63.8,56.6 60.0,55.0 Z",
         "M61.0,57.1 C64.4,57.9 67.8,59.6 70.9,62.3 C67.3,60.8 64.0,59.8 61.0,58.5 Z",
         "M62.4,37.8 C64.2,40.2 65.1,42.6 65.4,45.1 C64.4,43.0 63.1,40.9 61.4,38.7 Z"]
MOUTH = "M54.2,64.9 C59.0,65.7 64.8,65.5 71.0,63.5 C65.0,66.5 59.2,67.1 54.2,66.8 Z"
TEETH = "".join(f"M{x},{61.2 - (x - 54) * 0.06} L{x + 0.35},{70.4 - (x - 54) * 0.12} " for x in (57.4, 60.6, 63.8, 66.9))
S = 1.12
T = f'translate(54 54) scale({S}) translate(-54 -54)'
SHAPES = {
    "dome": f'<path d="{MARK["sun"]}" fill="#fff"/>',
    "lines": f'<path d="{MARK["lines"]}" fill="#fff"/>',
    "mask": f'<path d="{MASK}" fill="#fff"/>',
    "eye": f'<path d="{EYE}" fill="#fff"/>',
    "claws": "".join(f'<path d="{c}" fill="#fff"/>' for c in CLAWS),
    "mouth": f'<path d="{MOUTH}" fill="#fff"/>',
    "teeth": f'<path d="{TEETH}" stroke="#fff" stroke-width=".42" stroke-linecap="round" fill="none"/>',
}

RENDER = r'''
const { chromium } = require('/opt/node-tools/node_modules/playwright');
const fs = require('fs');
(async () => {
  const jobs = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: jobs.size, height: jobs.size }, deviceScaleFactor: 1 });
  for (const j of jobs.items) {
    await page.setContent(`<html><body style="margin:0;background:#000"><svg xmlns="http://www.w3.org/2000/svg" width="${jobs.size}" height="${jobs.size}" viewBox="0 0 108 108"><g transform="${jobs.t}">${j.svg}</g></svg></body></html>`);
    await page.screenshot({ path: j.out, clip: { x: 0, y: 0, width: jobs.size, height: jobs.size } });
  }
  await browser.close();
})();
'''


def shape_masks(tmp):
    items = [{"svg": svg, "out": os.path.join(tmp, f"m_{k}.png")} for k, svg in SHAPES.items()]
    open(os.path.join(tmp, "jobs.json"), "w").write(json.dumps({"size": N, "t": T, "items": items}))
    open(os.path.join(tmp, "render.js"), "w").write(RENDER)
    subprocess.check_call(["node", os.path.join(tmp, "render.js"), os.path.join(tmp, "jobs.json")])
    return {k: np.asarray(Image.open(os.path.join(tmp, f"m_{k}.png")).convert("L"), np.float32) / 255.0 for k in SHAPES}


def shade(height, albedo, alpha, gloss, spec_k, amb=0.30):
    gy, gx = np.gradient(height)
    nrm = np.stack([-gx, -gy, np.full_like(height, 1.0)], -1)
    nrm /= np.linalg.norm(nrm, axis=-1, keepdims=True)
    L = np.array([-0.55, -0.62, 0.56], np.float32); L /= np.linalg.norm(L)        # the moon, upper left
    F = np.array([0.75, 0.15, 0.64], np.float32); F /= np.linalg.norm(F)          # cold fill from the right
    V = np.array([0, 0, 1], np.float32)
    Hh = (L + V); Hh /= np.linalg.norm(Hh)
    diff = np.clip(nrm @ L, 0, 1)
    fill = np.clip(nrm @ F, 0, 1)
    spec = np.clip(nrm @ Hh, 0, 1) ** gloss * spec_k
    rim = (1 - np.clip(nrm[..., 2], 0, 1)) ** 2.5
    col = albedo * (amb + 0.95 * diff[..., None]) + albedo * hexrgb('#7d8fb0') * (0.28 * fill)[..., None]
    col += spec[..., None] * hexrgb('#ffffff') + rim[..., None] * hexrgb('#9fb4d6') * 0.10
    return col


def foreground(m):
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
    k = U * S  # px per mark unit
    # ---- the mark (left half shows): glossy pale enamel
    mark_a = np.clip(m["dome"] + m["lines"], 0, 1)
    h_mark = np.clip(gauss(mark_a, 1.3 * k), 0, 1) ** 0.7 * 1.6 * k + gauss(mark_a, 5 * k) * 2.0 * k
    alb_mark = np.where(m["dome"][..., None] > 0.5, hexrgb('#f6ece8'), hexrgb('#f2cfc6'))
    alb_mark = alb_mark * (0.97 + 0.06 * fbm((N, N), 40, 3, 5))[..., None]
    col_mark = shade(h_mark, alb_mark, mark_a, 60, 0.55, amb=0.34)

    # ---- the mask: bone with a slight bulge, carved eye/mouth/teeth, red paint, hairline cracks
    ma = m["mask"]
    bulge = gauss(ma, 7 * k) * 5.5 * k
    bevel = np.clip(gauss(ma, 1.1 * k), 0, 1) ** 0.6 * 2.2 * k
    carve = gauss(m["eye"], 0.6 * k) * 4.5 * k + gauss(m["mouth"], 0.45 * k) * 2.2 * k + gauss(m["teeth"], 0.35 * k) * 1.1 * k
    # hairline cracks running in from the broken edge
    cr = Image.new("L", (N, N), 0)
    cd = ImageDraw.Draw(cr)
    rr = np.random.default_rng(23)

    def tx(x, y):
        return ((x - 54) * S + 54) * U, ((y - 54) * S + 54) * U
    for sx, sy, a0, ln in ((55.4, 43.0, -0.25, 7.5), (55.2, 58.6, 0.15, 6.0), (55.6, 51.2, -0.55, 4.2), (70.5, 40.5, 3.6, 4.0)):
        x, y, a = sx, sy, a0
        pts = [tx(x, y)]
        for _ in range(int(ln * 3)):
            a += (rr.random() - 0.5) * 0.9
            x += math.cos(a) * 0.34
            y += math.sin(a) * 0.34
            pts.append(tx(x, y))
        cd.line(pts, fill=255, width=max(1, int(0.16 * k)))
    cracks = np.asarray(cr, np.float32) / 255.0 * ma
    pores = fbm((N, N), 90, 3, 61)
    h_mask = bulge + bevel - carve - gauss(cracks, 0.5) * 0.9 * k + (pores - 0.5) * 0.35 * k
    stain = fbm((N, N), 7, 5, 41)
    bone = mix(hexrgb('#f1ece2'), hexrgb('#cbbfa8'), np.clip((stain - 0.42) * 1.6, 0, 1))
    ao = np.clip(1.0 - (gauss(h_mask, 1.6 * k) - h_mask) / (2.0 * k), 0.45, 1.0)
    bone = bone * ao[..., None]
    # red paint: the claw shapes, frayed by noise like dry brush strokes
    paint = np.clip((gauss(m["claws"], 0.35 * k) - 0.5 + (fbm((N, N), 70, 3, 13) - 0.5) * 0.55) * 4.0 + 0.5, 0, 1) * ma
    bone = mix(bone, hexrgb('#8f1020') * (0.85 + 0.3 * pores)[..., None], paint * 0.92)
    # the eye slit and the gaps between the teeth go dark
    hollow = np.clip(m["eye"] * 1.2, 0, 1)
    gaps = np.clip(m["mouth"] * 0.95 + m["teeth"] * 0.7, 0, 1)
    bone = mix(bone, hexrgb('#120a0b'), np.clip(gaps * 0.9 + gauss(cracks, 0.4) * 0.75, 0, 1))
    col_mask = shade(h_mask, bone, ma, 18, 0.22, amb=0.30)
    col_mask = mix(col_mask, hexrgb('#050304'), hollow * 0.97)
    # a faint red glow deep in the eye
    eg = gauss(m["eye"], 1.6 * k) * m["eye"]
    col_mask += (eg * 0.10)[..., None] * hexrgb('#ff2a3a')

    # ---- composite: shadow, the mark, the mask
    union = np.clip(mark_a + ma, 0, 1)
    sh = gauss(np.roll(np.roll(union, int(1.0 * k), 1), int(2.2 * k), 0), 2.6 * k) * 0.62
    sh2 = gauss(np.roll(union, int(0.6 * k), 0), 0.9 * k) * 0.35
    rgb = np.zeros((N, N, 3), np.float32)
    a = np.clip(sh + sh2 * (1 - sh), 0, 0.85)
    rgb = mix(rgb, col_mark, mark_a)
    a = np.maximum(a, mark_a)
    # the mask's own shadow on the mark
    msh = gauss(np.roll(np.roll(ma, int(0.6 * k), 1), int(1.0 * k), 0), 1.0 * k) * mark_a * (1 - ma) * 0.55
    rgb = rgb * (1 - msh[..., None])
    rgb = mix(rgb, col_mask, ma)
    a = np.maximum(a, ma)
    # premultiplied shadow colour is black: un-premultiply what is only shadow
    return np.clip(rgb, 0, 1), np.clip(a, 0, 1)


DENS = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def shape_mask(size, round_=False):
    m = Image.new("L", (size * 4, size * 4), 0)
    d = ImageDraw.Draw(m)
    if round_:
        d.ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
    else:
        d.rounded_rectangle((0, 0, size * 4 - 1, size * 4 - 1), radius=int(size * 4 * 0.23), fill=255)
    return m.resize((size, size), Image.LANCZOS)


def to_img(rgb, a=None):
    arr = (np.clip(rgb, 0, 1) * 255 + 0.5).astype(np.uint8)
    im = Image.fromarray(arr, "RGB")
    if a is not None:
        im.putalpha(Image.fromarray((np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8), "L"))
    return im.resize((W, W), Image.LANCZOS)


def main(res, preview):
    os.makedirs(preview, exist_ok=True)
    tmp = tempfile.mkdtemp()
    m = shape_masks(tmp)
    bg = to_img(desert())
    rgb, a = foreground(m)
    fg = to_img(rgb, a)
    full = bg.convert("RGBA")
    full.alpha_composite(fg)
    if res:
        for d, size in DENS.items():
            out = os.path.join(res, "mipmap-" + d)
            bg.resize((size, size), Image.LANCZOS).save(os.path.join(out, "sg_icon_bg_mask.webp"), "WEBP", quality=94, method=6)
            fg.resize((size, size), Image.LANCZOS).save(os.path.join(out, "sg_icon_fg_mask.webp"), "WEBP", quality=94, method=6)
        crop = full.crop((72, 72, 360, 360))
        for d, size in LEGACY.items():
            out = os.path.join(res, "mipmap-" + d)
            for suffix, rnd in (("", False), ("_round", True)):
                im = crop.resize((size, size), Image.LANCZOS)
                im.putalpha(ImageChops.multiply(im.getchannel("A"), shape_mask(size, rnd)))
                im.save(os.path.join(out, f"icon_47_launcher{suffix}.webp"), "WEBP", quality=94, method=6)
    bg.save(os.path.join(preview, "mask_bg.png"))
    full.save(os.path.join(preview, "mask_full.png"))
    for nm, rnd in (("mask_round.png", True), ("mask_square.png", False)):
        im = full.crop((36, 36, 396, 396)).resize((360, 360), Image.LANCZOS)
        im.putalpha(ImageChops.multiply(im.getchannel("A"), shape_mask(360, rnd)))
        im.save(os.path.join(preview, nm))


if __name__ == "__main__":
    main(sys.argv[1] if sys.argv[1] != "-" else None, sys.argv[2])
