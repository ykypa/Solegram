// Renders the snow globe icon's layers: node render_globe.js <outdir>
const { chromium } = require('playwright'); const fs = require('fs'), path = require('path');
(async () => {
  const out = process.argv[2] || '.';
  const mark = fs.readFileSync(path.resolve(__dirname, 'markdata.json'), 'utf8');
  const html = fs.readFileSync(path.resolve(__dirname, 'themes4.html'), 'utf8').replace('__MARK__', mark)
    .replace('__MORE__', fs.readFileSync(path.resolve(__dirname, 'themes8.js'), 'utf8'));
  const built = path.join(out, 'globe.built.html'); fs.writeFileSync(built, html);
  const b = await chromium.launch(); const p = await b.newPage({ viewport: { width: 432, height: 432 } });
  p.on('pageerror', e => console.log('error:', e.message)); p.on('console', m => console.log('console:', m.text()));
  await p.goto('file://' + built);
  for (const layer of ['bg', 'fg']) {
    const d = await p.evaluate(([n, l]) => window.render(n, l), ['snowglobe', layer]);
    fs.writeFileSync(path.join(out, `${layer}_snowglobe.png`), Buffer.from(d.split(',')[1], 'base64'));
  }
  await b.close();
})();
