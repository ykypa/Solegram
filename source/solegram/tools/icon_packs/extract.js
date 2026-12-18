// node extract.js in.json out.json
// in: [{key, body, w, h}] -> out: {key: {w, h, els:[{d, fill, stroke, sw, cap, join, rule, fo, so}], warn}}
const { chromium } = require('playwright');
const fs = require('fs');
(async () => {
  const items = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.setContent('<html><body></body></html>');
  const out = await page.evaluate((items) => {
    const NS = 'http://www.w3.org/2000/svg';
    const res = {};
    const f = (n) => +(+n).toFixed(3);
    function shapeD(el) {
      const t = el.tagName.toLowerCase();
      const a = (n) => parseFloat(el.getAttribute(n) || '0');
      if (t === 'path') return el.getAttribute('d');
      if (t === 'circle') { const cx = a('cx'), cy = a('cy'), r = a('r'); return `M${f(cx - r)} ${f(cy)}a${f(r)} ${f(r)} 0 1 0 ${f(2 * r)} 0a${f(r)} ${f(r)} 0 1 0 ${f(-2 * r)} 0`; }
      if (t === 'ellipse') { const cx = a('cx'), cy = a('cy'), rx = a('rx'), ry = a('ry'); return `M${f(cx - rx)} ${f(cy)}a${f(rx)} ${f(ry)} 0 1 0 ${f(2 * rx)} 0a${f(rx)} ${f(ry)} 0 1 0 ${f(-2 * rx)} 0`; }
      if (t === 'line') return `M${f(a('x1'))} ${f(a('y1'))}L${f(a('x2'))} ${f(a('y2'))}`;
      if (t === 'polyline' || t === 'polygon') {
        const p = (el.getAttribute('points') || '').trim().split(/[\s,]+/).map(Number);
        let d = '';
        for (let i = 0; i + 1 < p.length; i += 2) d += (i ? 'L' : 'M') + f(p[i]) + ' ' + f(p[i + 1]);
        return d + (t === 'polygon' ? 'Z' : '');
      }
      if (t === 'rect') {
        const x = a('x'), y = a('y'), w = a('width'), h = a('height');
        let rx = el.hasAttribute('rx') ? a('rx') : (el.hasAttribute('ry') ? a('ry') : 0);
        let ry = el.hasAttribute('ry') ? a('ry') : rx;
        rx = Math.min(rx, w / 2); ry = Math.min(ry, h / 2);
        if (rx <= 0 || ry <= 0) return `M${f(x)} ${f(y)}h${f(w)}v${f(h)}h${f(-w)}Z`;
        return `M${f(x + rx)} ${f(y)}h${f(w - 2 * rx)}a${f(rx)} ${f(ry)} 0 0 1 ${f(rx)} ${f(ry)}v${f(h - 2 * ry)}a${f(rx)} ${f(ry)} 0 0 1 ${f(-rx)} ${f(ry)}h${f(-(w - 2 * rx))}a${f(rx)} ${f(ry)} 0 0 1 ${f(-rx)} ${f(-ry)}v${f(-(h - 2 * ry))}a${f(rx)} ${f(ry)} 0 0 1 ${f(rx)} ${f(-ry)}Z`;
      }
      return null;
    }
    for (const it of items) {
      const svg = document.createElementNS(NS, 'svg');
      svg.setAttribute('viewBox', `0 0 ${it.w} ${it.h}`);
      svg.setAttribute('width', it.w); svg.setAttribute('height', it.h);
      svg.style.color = '#000';
      svg.innerHTML = it.body;
      document.body.appendChild(svg);
      const els = [];
      let warn = '';
      const base = svg.getCTM();
      svg.querySelectorAll('path,circle,ellipse,line,polyline,polygon,rect').forEach((el) => {
        if (el.closest('defs,mask,clipPath,symbol')) { warn += 'defs '; return; }
        const m = el.getCTM();
        if (m && base && (Math.abs(m.a - base.a) > 1e-6 || Math.abs(m.b - base.b) > 1e-6 || Math.abs(m.c - base.c) > 1e-6 || Math.abs(m.d - base.d) > 1e-6 || Math.abs(m.e - base.e) > 1e-6 || Math.abs(m.f - base.f) > 1e-6)) {
          warn += 'transform ';
        }
        const cs = getComputedStyle(el);
        const d = shapeD(el);
        if (!d) return;
        const op = parseFloat(cs.opacity) || 1;
        const fill = cs.fill !== 'none';
        const stroke = cs.stroke !== 'none';
        if (!fill && !stroke) return;
        els.push({
          d, fill, stroke, sw: parseFloat(cs.strokeWidth) || 1, cap: cs.strokeLinecap, join: cs.strokeLinejoin,
          rule: cs.fillRule, fo: (parseFloat(cs.fillOpacity) || 0) * op, so: (parseFloat(cs.strokeOpacity) || 0) * op,
          // a non-scaling ancestor transform is rare; flagged above
        });
      });
      if (svg.querySelector('mask,clipPath,[mask],[clip-path]')) warn += 'mask ';
      // drawn bounds (stroke included) in viewBox units
      let bb = null;
      try {
        const b = svg.getBBox();
        let sw = 0;
        for (const e of els) if (e.stroke) sw = Math.max(sw, e.sw);
        bb = { x: b.x - sw / 2, y: b.y - sw / 2, w: b.width + sw, h: b.height + sw };
      } catch (e) {}
      res[it.key] = { w: it.w, h: it.h, els, warn: warn.trim(), bb };
      svg.remove();
    }
    return res;
  }, items);
  fs.writeFileSync(process.argv[3], JSON.stringify(out));
  await browser.close();
})();
