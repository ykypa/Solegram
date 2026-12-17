// ------------------------------------------------------------------------------------------------ snowglobe
// A cosy New Year room, slightly out of focus: warm wall, a garland of lights, a frosty window with snow, a tree
// with its lights, a candle, a wooden table. On the table (the foreground) a snow globe on a turned wooden base with
// a gold band; inside it the mark in warm coral with snow lying on it, snowflakes floating round it.
// The mark inside is scaled 0.72 about (54, 56): the colour readers' points (54,46) and (54,61) stay on the sun and
// the first line.
const GLOBE = { cx: 54, cy: 47, r: 24 };
const MARK_K = 0.72, MARK_C = 56;
const TABLE_Y = 78;
const BAND_X = 38.4, BAND_Y = 68.1, BAND_W = 31.2;

function markInGlobe(g, fn) {
  g.save(); g.translate(cx, MARK_C); g.scale(MARK_K, MARK_K); g.translate(-cx, -MARK_C); fn(); g.restore();
}
function sphere() { const p = new Path2D(); p.arc(GLOBE.cx, GLOBE.cy, GLOBE.r, 0, Math.PI * 2); return p; }
function offscreen() { const c = document.createElement('canvas'); c.width = W; c.height = W; const cg = c.getContext('2d'); cg.setTransform(S, 0, 0, S, 0, 0); return [c, cg]; }
function bokeh(g, x, y, r, color, alpha) {
  const gr = g.createRadialGradient(x, y, 0, x, y, r);
  gr.addColorStop(0, color); gr.addColorStop(0.55, color); gr.addColorStop(0.8, color.replace(/[\d.]+\)$/, '0.55)')); gr.addColorStop(1, color.replace(/[\d.]+\)$/, '0)'));
  g.save(); g.globalAlpha = alpha; g.globalCompositeOperation = 'lighter'; g.fillStyle = gr; g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.fill(); g.restore();
}
// the base's outline (a turned wooden foot, wider at the bottom)
function basePath() {
  const p = new Path2D();
  p.moveTo(39.0, 68.6);
  p.bezierCurveTo(39.0, 72.2, 37.0, 73.4, 36.3, 77.0);
  p.lineTo(35.3, 82.4);
  p.quadraticCurveTo(35.2, 84.3, 37.2, 84.4);
  p.lineTo(70.8, 84.4);
  p.quadraticCurveTo(72.8, 84.3, 72.7, 82.4);
  p.lineTo(71.7, 77.0);
  p.bezierCurveTo(71.0, 73.4, 69.0, 72.2, 69.0, 68.6);
  p.closePath();
  return p;
}

THEMES.snowglobe = {
  bg(g) {
    const n1 = noise2(801), n2 = noise2(802), n3 = noise2(803);
    // ---- the room, drawn sharp on its own canvas, then laid down blurred
    const [rc, r] = offscreen();
    // warm wall: plum-brown, lighter where the lamp light falls
    const wall = r.createLinearGradient(0, 0, 0, TABLE_Y);
    wall.addColorStop(0, '#2b1620'); wall.addColorStop(0.55, '#3c1f1f'); wall.addColorStop(1, '#4a2a1f');
    r.fillStyle = wall; r.fillRect(0, 0, 108, 108);
    const lamp = r.createRadialGradient(30, 58, 2, 30, 58, 62);
    lamp.addColorStop(0, 'rgba(255,170,90,0.42)'); lamp.addColorStop(0.5, 'rgba(230,120,60,0.14)'); lamp.addColorStop(1, 'rgba(0,0,0,0)');
    r.fillStyle = lamp; r.fillRect(0, 0, 108, 108);
    // wallpaper: faint vertical stripes with a little texture
    pixels(r, (x, y) => [0, 0, 0, 0]);
    r.save(); r.globalAlpha = 0.07; r.fillStyle = '#ffd9a8';
    for (let x = 2; x < 108; x += 7) r.fillRect(x, 0, 1.1, TABLE_Y);
    r.restore();
    // the window at the right: night blue, frost in the corners, snow outside
    const wx = 68, wy = 6, ww = 34, wh = 44;
    r.save();
    const night = r.createLinearGradient(0, wy, 0, wy + wh); night.addColorStop(0, '#16284f'); night.addColorStop(1, '#3a5d8f');
    r.fillStyle = night; r.fillRect(wx, wy, ww, wh);
    // snowy roofs / hills outside
    r.fillStyle = '#c9dcf2'; r.beginPath(); r.moveTo(wx, wy + wh); r.lineTo(wx, wy + 36); r.quadraticCurveTo(wx + 12, wy + 31, wx + 20, wy + 35);
    r.quadraticCurveTo(wx + 28, wy + 30, wx + ww, wy + 33); r.lineTo(wx + ww, wy + wh); r.fill();
    // falling snow outside
    const rs = rng(808);
    r.fillStyle = 'rgba(235,245,255,0.9)';
    for (let i = 0; i < 46; i++) { r.beginPath(); r.arc(wx + rs() * ww, wy + rs() * wh * 0.85, 0.35 + rs() * 0.7, 0, Math.PI * 2); r.fill(); }
    // frost creeping in from the corners
    const frost = r.createRadialGradient(wx, wy + wh, 0, wx, wy + wh, 22); frost.addColorStop(0, 'rgba(230,240,255,0.75)'); frost.addColorStop(1, 'rgba(230,240,255,0)');
    r.fillStyle = frost; r.fillRect(wx, wy, ww, wh);
    const frost2 = r.createRadialGradient(wx + ww, wy, 0, wx + ww, wy, 16); frost2.addColorStop(0, 'rgba(230,240,255,0.6)'); frost2.addColorStop(1, 'rgba(230,240,255,0)');
    r.fillStyle = frost2; r.fillRect(wx, wy, ww, wh);
    r.restore();
    // window frame and cross bars (painted white wood, warm in the lamp light)
    r.save(); r.strokeStyle = '#e9d8c4'; r.lineWidth = 2.6; r.strokeRect(wx, wy, ww, wh);
    r.lineWidth = 1.6; r.beginPath(); r.moveTo(wx + ww / 2, wy); r.lineTo(wx + ww / 2, wy + wh); r.moveTo(wx, wy + wh * 0.45); r.lineTo(wx + ww, wy + wh * 0.45); r.stroke();
    r.fillStyle = '#d8c2a8'; r.fillRect(wx - 3, wy + wh, ww + 6, 2.6);
    r.restore();
    // the tree at the left: dark green tiers with its own lights
    r.save();
    r.fillStyle = '#16351f';
    r.beginPath();
    for (const [top, bot, half] of [[4, 30, 11], [16, 46, 15], [30, 66, 20], [46, 80, 24]]) {
      r.moveTo(14, top); r.lineTo(14 + half, bot); r.lineTo(14 - half, bot); r.closePath();
    }
    r.fill();
    const tg = r.createLinearGradient(-10, 0, 40, 0); tg.addColorStop(0, 'rgba(0,0,0,0.35)'); tg.addColorStop(1, 'rgba(255,180,100,0.10)');
    r.fillStyle = tg; r.fill();
    r.restore();
    // ---- lay the room down out of focus
    g.save(); g.filter = `blur(${2.1 * S}px)`; g.drawImage(rc, -6, -6, 120, 120); g.restore();

    // ---- lights: out-of-focus discs (drawn after the blur, they are the blur)
    // the garland sagging across the top
    const warm = ['rgba(255,190,90,1)', 'rgba(255,120,80,1)', 'rgba(255,214,130,1)', 'rgba(140,220,150,1)', 'rgba(255,150,170,1)'];
    const rb = rng(812);
    for (let i = 0; i < 9; i++) {
      const t = i / 8, x = 4 + t * 100, y = 9 + Math.sin(t * Math.PI) * 9 + (i % 2) * 2;
      bokeh(g, x, y, 3.2 + rb() * 1.6, warm[i % warm.length], 0.55 + rb() * 0.2);
    }
    // the tree's lights
    for (let i = 0; i < 16; i++) {
      const ty = 12 + rb() * 62, half = 3 + (ty - 4) * 0.28;
      bokeh(g, 14 + (rb() * 2 - 1) * half * 0.85, ty, 1.6 + rb() * 1.4, warm[(i + 2) % warm.length], 0.5 + rb() * 0.3);
    }
    // a candle far right on the table
    g.save(); g.filter = `blur(${1.4 * S}px)`;
    const cg = g.createLinearGradient(88, 0, 96, 0); cg.addColorStop(0, '#e9d5bb'); cg.addColorStop(1, '#b89a7c');
    g.fillStyle = cg; g.fillRect(88, 62, 8, 17);
    g.restore();
    bokeh(g, 92, 58.5, 3.8, 'rgba(255,200,110,1)', 0.85);
    bokeh(g, 92, 58.5, 11, 'rgba(255,150,70,1)', 0.22);

    // ---- the table: a wooden top seen a little from above, the far edge softly out of focus
    pixels(g, (x, y) => {
      if (y < TABLE_Y - 0.6) return [0, 0, 0, 0];
      const d = (y - TABLE_Y) / (108 - TABLE_Y);                 // 0 far edge … 1 near
      const grain = fbm(n1, x * 0.08 + fbm(n2, x * 0.05, y * 0.6, 3) * 3, y * 0.9, 5);
      const ring = 0.5 + 0.5 * Math.sin((grain * 9 + y * 0.35) * 2.2);
      let rr = 122 - d * 46 + ring * 14 + (grain - 0.5) * 30, gg = 72 - d * 30 + ring * 8 + (grain - 0.5) * 18, bb = 42 - d * 18 + ring * 4 + (grain - 0.5) * 10;
      // warm sheen from the lamp at the left and the candle at the right
      const sheen = Math.exp(-((x - 30) * (x - 30)) / 900 - (d * d) / 0.15) * 34 + Math.exp(-((x - 92) * (x - 92)) / 60 - (d * d) / 0.05) * 26;
      rr += sheen; gg += sheen * 0.7; bb += sheen * 0.35;
      const edge = Math.min(1, (y - (TABLE_Y - 0.6)) / 1.2);
      return [Math.min(255, rr), Math.min(255, gg), Math.min(255, bb), 255 * edge];
    });
    // the far edge a touch lighter (the board's rounded lip)
    g.save(); g.filter = `blur(${0.5 * S}px)`; g.fillStyle = 'rgba(255,200,150,0.35)'; g.fillRect(0, TABLE_Y - 0.4, 108, 0.9); g.restore();
    // reflections of the lights in the polish
    g.save(); g.filter = `blur(${1.6 * S}px)`; g.globalAlpha = 0.35; g.globalCompositeOperation = 'lighter';
    g.fillStyle = 'rgba(255,170,90,1)'; g.fillRect(89, 80, 6, 14);
    g.fillStyle = 'rgba(255,150,90,0.8)'; g.fillRect(8, 80, 14, 8);
    g.restore();
    // the globe's shadow and its warm reflection on the table
    g.save(); g.filter = `blur(${1.3 * S}px)`; g.fillStyle = 'rgba(25,8,4,0.75)';
    g.beginPath(); g.ellipse(55, 85.0, 21.5, 3.2, 0, 0, Math.PI * 2); g.fill(); g.restore();
    g.save(); g.filter = `blur(${1.6 * S}px)`; g.globalAlpha = 0.22;
    g.fillStyle = '#7a3a22'; g.beginPath(); g.ellipse(54, 89.5, 15, 4.2, 0, 0, Math.PI * 2); g.fill(); g.restore();
    // a soft vignette
    const vg = g.createRadialGradient(54, 52, 30, 54, 52, 80); vg.addColorStop(0, 'rgba(0,0,0,0)'); vg.addColorStop(1, 'rgba(10,3,6,0.5)');
    g.fillStyle = vg; g.fillRect(0, 0, 108, 108);
  },

  fg(g) {
    const sp = sphere();
    const n1 = noise2(821);
    const { cx: gx, cy: gy, r: gr } = GLOBE;
    // ---- the base: dark walnut, turned, with a gold band at the top
    const base = basePath();
    g.save();
    const wood = g.createLinearGradient(34, 0, 74, 0);
    wood.addColorStop(0, '#2a120a'); wood.addColorStop(0.22, '#6b3519'); wood.addColorStop(0.42, '#8f4c25'); wood.addColorStop(0.62, '#5e2d15'); wood.addColorStop(1, '#22100a');
    g.fillStyle = wood; g.fill(base);
    within(g, base, () => {
      // grain across the turned wood
      g.globalAlpha = 0.18; g.strokeStyle = '#1a0904'; g.lineWidth = 0.35;
      for (let y = 69; y < 85; y += 1.15) { g.beginPath(); g.moveTo(30, y + Math.sin(y * 3.1) * 0.25); g.bezierCurveTo(44, y + 0.5, 64, y - 0.4, 78, y + 0.2); g.stroke(); }
      g.globalAlpha = 1;
      // the light from the lamp (left) and the candle (right)
      const hl = g.createLinearGradient(34, 0, 74, 0); hl.addColorStop(0.25, 'rgba(255,190,130,0)'); hl.addColorStop(0.33, 'rgba(255,200,140,0.42)'); hl.addColorStop(0.42, 'rgba(255,190,130,0)');
      hl.addColorStop(0.86, 'rgba(255,170,90,0)'); hl.addColorStop(0.92, 'rgba(255,170,90,0.3)'); hl.addColorStop(0.97, 'rgba(255,170,90,0)');
      g.fillStyle = hl; g.fillRect(30, 60, 50, 30);
      // a bevelled step low on the foot
      g.fillStyle = 'rgba(255,210,160,0.18)'; g.fillRect(30, 79.4, 50, 0.6);
      g.fillStyle = 'rgba(0,0,0,0.3)'; g.fillRect(30, 80.0, 50, 0.6);
    });
    // the gold band where the glass sits
    const band = new Path2D(); band.rect(BAND_X, BAND_Y, BAND_W, 3.0);
    const gold = g.createLinearGradient(BAND_X, 0, BAND_X + BAND_W, 0);
    gold.addColorStop(0, '#6b4a12'); gold.addColorStop(0.25, '#e8c36a'); gold.addColorStop(0.33, '#fff1c2'); gold.addColorStop(0.45, '#c99a3a'); gold.addColorStop(0.8, '#8a6418'); gold.addColorStop(0.93, '#e0b45a'); gold.addColorStop(1, '#5a3c0c');
    g.fillStyle = gold; g.fill(band);
    g.fillStyle = 'rgba(255,255,255,0.35)'; g.fillRect(BAND_X, BAND_Y, BAND_W, 0.45);
    g.fillStyle = 'rgba(60,30,0,0.45)'; g.fillRect(BAND_X, BAND_Y + 2.6, BAND_W, 0.4);
    g.restore();

    // ---- inside the glass: clear water with a faint cool tint, darker toward the bottom and the rim
    within(g, sp, () => {
      const water = g.createRadialGradient(gx - 6, gy - 8, 2, gx, gy, gr);
      water.addColorStop(0, 'rgba(210,228,255,0.10)'); water.addColorStop(0.7, 'rgba(160,190,235,0.18)'); water.addColorStop(1, 'rgba(90,120,180,0.42)');
      g.fillStyle = water; g.fill(sp);
      const deep = g.createLinearGradient(0, gy - gr, 0, gy + gr); deep.addColorStop(0, 'rgba(255,255,255,0)'); deep.addColorStop(1, 'rgba(40,60,110,0.22)');
      g.fillStyle = deep; g.fill(sp);
      // the warm room seen through the glass, turned upside down (a soft glow low on the sphere)
      const room = g.createRadialGradient(gx + 4, gy + 14, 1, gx + 4, gy + 14, 20); room.addColorStop(0, 'rgba(255,170,100,0.30)'); room.addColorStop(1, 'rgba(255,170,100,0)');
      g.fillStyle = room; g.fill(sp);

      // the snow on the bottom: a lumpy drift the mark stands in
      const drift = new Path2D();
      drift.moveTo(gx - gr - 2, gy + gr + 2);
      for (let x = gx - gr - 2; x <= gx + gr + 2; x += 0.5) {
        const y = 65.9 + Math.sin((x - 30) * 0.42) * 0.55 + (fbm(n1, x * 0.35, 3, 3) - 0.5) * 1.6 - Math.exp(-((x - gx) * (x - gx)) / 160) * 1.6;
        drift.lineTo(x, y);
      }
      drift.lineTo(gx + gr + 2, gy + gr + 2); drift.closePath();
      const snowG = g.createLinearGradient(0, 64, 0, 72); snowG.addColorStop(0, '#ffffff'); snowG.addColorStop(1, '#c4d4ec');
      g.fillStyle = snowG; g.fill(drift);
      g.save(); g.clip(drift); g.filter = `blur(${0.7 * S}px)`; g.fillStyle = 'rgba(120,150,200,0.35)'; g.fillRect(gx - 4, 65.6, 22, 4); g.restore();
    });

    // ---- the mark, in warm coral, with snow on it
    markInGlobe(g, () => {
      glow(g, both, '#ff8a6a', 2.4, 0.35);
      const sg = g.createLinearGradient(0, sunTop, 0, sunBot); sg.addColorStop(0, '#ffb69c'); sg.addColorStop(0.5, '#ff8a6a'); sg.addColorStop(1, '#ec6247');
      g.fillStyle = sg; g.fill(sun);
      const lg = g.createLinearGradient(0, 59, 0, 71.2); lg.addColorStop(0, '#ffc0aa'); lg.addColorStop(1, '#f2866a');
      g.fillStyle = lg; g.fill(lines);
      bevel(g, 'rgba(255,240,230,0.95)', 'rgba(150,40,20,0.8)', 0.9, 1.4);
      // a glossy highlight across the dome
      within(g, sun, () => {
        const hl = g.createRadialGradient(cx - 7, sunTop + 5, 0.5, cx - 7, sunTop + 5, 13);
        hl.addColorStop(0, 'rgba(255,255,255,0.55)'); hl.addColorStop(1, 'rgba(255,255,255,0)');
        g.fillStyle = hl; g.fillRect(L, sunTop, R - L, 20);
      });
      // snow lying on the dome: a soft cap over the top 2/3, thickest at the crown, lumpy on top, a few soft drips below
      const cap = new Path2D();
      const steps = 120, sm = t => t * t * (3 - 2 * t);
      const thick = i => { const a = Math.PI + (i / steps) * Math.PI, up = -Math.sin(a); return sm(Math.max(0, Math.min(1, (up - 0.38) / 0.5))); };
      for (let i = 0; i <= steps; i++) {
        const a = Math.PI + (i / steps) * Math.PI, th = thick(i);
        const lump = 1 + 0.16 * Math.sin(i * 0.31 + 0.7) + 0.1 * Math.sin(i * 0.83 + 2.1);
        const rOut = sunR - 0.05 + 2.9 * th * lump;
        const x = cx + Math.cos(a) * rOut, y = sunCy + Math.sin(a) * rOut;
        i === 0 ? cap.moveTo(x, y) : cap.lineTo(x, y);
      }
      for (let i = steps; i >= 0; i--) {
        const a = Math.PI + (i / steps) * Math.PI, th = thick(i);
        const drip = Math.pow(Math.max(0, Math.sin(i * 0.21 + 0.9)), 14) * 1.5 + Math.pow(Math.max(0, Math.sin(i * 0.13 + 2.6)), 20) * 1.1;
        const rIn = sunR - (1.0 + drip) * th;
        cap.lineTo(cx + Math.cos(a) * rIn, sunCy + Math.sin(a) * rIn);
      }
      cap.closePath();
      // its soft shadow on the coral
      within(g, sun, () => { g.filter = `blur(${0.7 * S}px)`; g.fillStyle = 'rgba(150,40,25,0.45)'; g.translate(0, 1.0); g.fill(cap); });
      const capG = g.createLinearGradient(0, sunTop - 3, 0, sunTop + 13); capG.addColorStop(0, '#ffffff'); capG.addColorStop(0.55, '#f4f7ff'); capG.addColorStop(1, '#d6e0f2');
      g.fillStyle = capG; g.fill(cap);
      // a cool shade along the underside, light on the crown
      within(g, cap, () => {
        g.save(); g.filter = `blur(${0.8 * S}px)`; g.strokeStyle = 'rgba(150,175,215,0.6)'; g.lineWidth = 1.6; g.translate(0, 1.1); g.stroke(sun); g.restore();
        const crown = g.createRadialGradient(cx - 5, sunTop - 1, 0.5, cx - 5, sunTop - 1, 9); crown.addColorStop(0, 'rgba(255,255,255,0.9)'); crown.addColorStop(1, 'rgba(255,255,255,0)');
        g.fillStyle = crown; g.fillRect(L - 4, sunTop - 5, 50, 14);
      });
      // snow on the two lines (a soft roll on each top edge)
      for (const [x0, x1, y] of [[38.345, 69.655, 59.115], [45.165, 62.835, 66.555]]) {
        const roll = new Path2D();
        const xa = x0 + 1.0, xb = x1 - 1.0;
        roll.moveTo(xa, y + 0.7);
        for (let x = xa; x <= xb + 0.01; x += 0.4) {
          const e = Math.min(1, (x - xa) / 1.6, (xb - x) / 1.6);
          roll.lineTo(x, y + 0.7 - (1.25 + 0.22 * Math.sin(x * 0.7 + y)) * Math.sqrt(Math.max(0, e)));
        }
        roll.lineTo(xb, y + 0.7); roll.quadraticCurveTo((xa + xb) / 2, y + 1.3, xa, y + 0.7); roll.closePath();
        g.save(); g.filter = `blur(${0.4 * S}px)`; g.fillStyle = 'rgba(120,40,30,0.3)'; g.translate(0, 0.5); g.fill(roll); g.restore();
        const rg = g.createLinearGradient(0, y - 1.5, 0, y + 1.5); rg.addColorStop(0, '#ffffff'); rg.addColorStop(1, '#d3deef');
        g.fillStyle = rg; g.fill(roll);
      }
    });

    // ---- snowflakes floating in the water (sharp near ones, soft far ones), more toward the bottom
    within(g, sp, () => {
      const rf = rng(831);
      for (let i = 0; i < 70; i++) {
        const a = rf() * Math.PI * 2, d = Math.sqrt(rf()) * (gr - 1.5);
        const x = gx + Math.cos(a) * d, y = gy + Math.sin(a) * d * 0.95 + rf() * 3;
        if (y > 65.5) continue;
        const onMark = x > 39 && x < 69 && y > 39.5 && y < 67;
        if (onMark && (i % 6 !== 0)) continue;
        const far = onMark || rf() < 0.45, s = onMark ? 0.3 : far ? 0.35 + rf() * 0.35 : 0.3 + rf() * 0.5;
        g.save(); if (far) g.filter = `blur(${0.35 * S}px)`;
        g.fillStyle = far ? 'rgba(235,242,255,0.65)' : 'rgba(255,255,255,0.95)';
        g.beginPath(); g.arc(x, y, s, 0, Math.PI * 2); g.fill(); g.restore();
      }
      // three tiny crystal flakes in front
      for (const [x, y, s] of [[41.5, 33.5, 1.5], [66.5, 39.5, 1.2], [60.5, 29.0, 0.9]]) {
        g.save(); g.translate(x, y); g.strokeStyle = 'rgba(255,255,255,0.95)'; g.lineWidth = 0.32; g.lineCap = 'round';
        for (let k = 0; k < 3; k++) { g.rotate(Math.PI / 3); g.beginPath(); g.moveTo(-s, 0); g.lineTo(s, 0);
          g.moveTo(s * 0.55, 0); g.lineTo(s * 0.8, -s * 0.22); g.moveTo(s * 0.55, 0); g.lineTo(s * 0.8, s * 0.22);
          g.moveTo(-s * 0.55, 0); g.lineTo(-s * 0.8, -s * 0.22); g.moveTo(-s * 0.55, 0); g.lineTo(-s * 0.8, s * 0.22); g.stroke(); }
        g.restore();
      }
    });

    // ---- the glass itself: edge darkening (fresnel), the lamp's window-shaped highlight, rim lights
    within(g, sp, () => {
      const fres = g.createRadialGradient(gx, gy, gr * 0.72, gx, gy, gr);
      fres.addColorStop(0, 'rgba(255,255,255,0)'); fres.addColorStop(0.8, 'rgba(200,220,255,0.10)'); fres.addColorStop(1, 'rgba(230,240,255,0.45)');
      g.fillStyle = fres; g.fill(sp);
      // the lamp's light: a soft crescent along the upper-left inside of the glass, and a small round glint
      g.save(); g.filter = `blur(${0.7 * S}px)`;
      const cres = new Path2D(); cres.arc(gx, gy, gr - 2.2, Math.PI * 1.02, Math.PI * 1.42); cres.arc(gx + 1.6, gy + 1.6, gr - 2.0, Math.PI * 1.38, Math.PI * 1.06, true); cres.closePath();
      g.fillStyle = 'rgba(255,255,255,0.75)'; g.fill(cres); g.restore();
      g.save(); g.filter = `blur(${0.25 * S}px)`; g.fillStyle = 'rgba(255,255,255,0.95)'; g.beginPath(); g.arc(gx - 12.8, gy - 13.2, 1.35, 0, Math.PI * 2); g.fill(); g.restore();
      g.save(); g.filter = `blur(${1.2 * S}px)`; g.fillStyle = 'rgba(255,255,255,0.18)'; g.beginPath(); g.ellipse(gx - 7, gy - 11, 8, 5, -0.7, 0, Math.PI * 2); g.fill(); g.restore();
      // warm rim light at the lower right (the candle) and a cool one at the upper right (the window)
      g.save(); g.filter = `blur(${0.6 * S}px)`; g.lineWidth = 1.8;
      g.strokeStyle = 'rgba(255,170,90,0.85)'; g.beginPath(); g.arc(gx, gy, gr - 0.9, 0.05, 0.85); g.stroke();
      g.strokeStyle = 'rgba(190,215,255,0.7)'; g.beginPath(); g.arc(gx, gy, gr - 0.9, -1.25, -0.45); g.stroke();
      g.restore();
    });
    // the glass's crisp outline
    g.save(); g.lineWidth = 0.5; g.strokeStyle = 'rgba(255,255,255,0.5)'; g.stroke(sp); g.restore();
    // the gold band's shadow on the glass bottom (the glass sits in the band)
    g.save(); g.beginPath(); g.rect(BAND_X - 1, BAND_Y, BAND_W + 2, 3.0); g.clip();
    const band2 = g.createLinearGradient(BAND_X, 0, BAND_X + BAND_W, 0);
    band2.addColorStop(0, '#6b4a12'); band2.addColorStop(0.25, '#e8c36a'); band2.addColorStop(0.33, '#fff1c2'); band2.addColorStop(0.45, '#c99a3a'); band2.addColorStop(0.8, '#8a6418'); band2.addColorStop(0.93, '#e0b45a'); band2.addColorStop(1, '#5a3c0c');
    g.fillStyle = band2; g.fillRect(BAND_X, BAND_Y, BAND_W, 3.0);
    g.fillStyle = 'rgba(255,255,255,0.35)'; g.fillRect(BAND_X, BAND_Y, BAND_W, 0.45);
    g.fillStyle = 'rgba(60,30,0,0.45)'; g.fillRect(BAND_X, BAND_Y + 2.6, BAND_W, 0.4);
    g.restore();
  },
};
