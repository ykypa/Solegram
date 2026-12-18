#!/usr/bin/env python3
"""Builds Solegram UI icon packs from iconify JSON sets.

python3 gen.py <res/drawable dir> <java out> [pack ...]
Telegram id -> Phosphor name (tg2ph.json, recovered from the Phosphor pack) -> concept candidates (concepts.py)
-> the set's own names; missing ones come from the pack's fallback set. Vectors: 24dp, the set's viewport,
white (tinted at runtime), scaled per Telegram id like the existing packs.
"""
import json, os, re, subprocess, sys
P = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, P)
from resolve import SETS, load, resolve

# key: (iconify set, resource prefix, Java name, credit, stroke width (None = the set's own), fallback set)
PACKS = {
    'tabler':   ('tabler', 'sg_tb_', 'tabler', 'Tabler Icons (MIT)', 1.5, None),
    'lucide':   ('lucide', 'sg_lu_', 'lucide', 'Lucide (ISC)', 1.75, 'tabler'),
    'fluent':   ('fluent', 'sg_fl_', 'fluent', 'Fluent UI System Icons, Microsoft (MIT)', None, 'material-symbols'),
    'remix':    ('ri', 'sg_rx_', 'remix', 'Remix Icon (Apache 2.0)', None, 'material-symbols'),
    'material': ('material-symbols', 'sg_ms_', 'material', 'Material Symbols, Google (Apache 2.0)', None, 'fluent'),
    'bootstrap': ('bi', 'sg_bs_', 'bootstrap', 'Bootstrap Icons (MIT)', None, 'material-symbols'),
    'ionicons': ('ion', 'sg_ion_', 'ionicons', 'Ionicons (MIT)', None, 'material-symbols'),
}
NATIVE_STROKE = {'tabler': 2.0, 'lucide': 2.0, 'iconoir': 1.5}

def body_of(d, name):
    """(body, w, h, rotate quarter-turns, hflip, vflip) with aliases followed."""
    rot = 0; hf = False; vf = False
    seen = 0
    while name in d.get('aliases', {}) and seen < 5:
        a = d['aliases'][name]
        rot += a.get('rotate', 0); hf ^= a.get('hFlip', False); vf ^= a.get('vFlip', False)
        name = a['parent']; seen += 1
    ic = d['icons'][name]
    rot += ic.get('rotate', 0); hf ^= ic.get('hFlip', False); vf ^= ic.get('vFlip', False)
    w = ic.get('width', d.get('width', 16))  # iconify's default size is 16
    h = ic.get('height', d.get('height', 16))
    return ic['body'], w, h, rot % 4, hf, vf

def g(x):
    s = ('%.3f' % x).rstrip('0').rstrip('.')
    return s if s not in ('-0', '') else '0'

def main():
    resdir, javaout = sys.argv[1], sys.argv[2]
    which = sys.argv[3:] or list(PACKS)
    tg = json.load(open(P + '/tg2ph.json'))
    java_maps = open(os.environ.get('SG_ICON_MAPS', 'TMessagesProj/src/main/java/com/solegram/messenger/SolegramIconMaps.java')).read()
    m = re.search(r'static int\[\] phosphor\(\)\s*\{\s*return new int\[\]\{(.*?)\};', java_maps, re.S)
    order = [t for t, _ in re.findall(r'R\.drawable\.(\w+),\s*R\.drawable\.(\w+)', m.group(1))]
    tab_names = re.search(r'TAB_NAMES = \{(.*?)\}', java_maps).group(1)
    tab_names = [x.strip().strip('"').lower() for x in tab_names.split(',')]
    sets = {}
    report = {}
    # how big each glyph looks in the Phosphor pack (its drawn box x the pack's scale, as a part of the icon)
    phd = load('ph')[0]
    ph_items = [{'key': t, 'body': body_of(phd, v['ph'])[0], 'w': 256, 'h': 256} for t, v in tg.items()]
    json.dump(ph_items, open(P + '/_in.json', 'w'))
    subprocess.check_call(['node', P + '/extract.js', P + '/_in.json', P + '/_ph.json'], cwd=P)
    phx = json.load(open(P + '/_ph.json'))
    phsize = {}
    for t, v in tg.items():
        bb = phx[t]['bb']
        phsize[t] = (max(bb['w'], bb['h']) / 256.0 if bb else 0.8) * v['scale']
    java = []
    for key in which:
        sname, pfx, jname, credit, sw_target, fb = PACKS[key]
        if sname not in sets:
            sets[sname] = load(sname)
        if fb and fb not in sets:
            sets[fb] = load(fb)
        items = []; chosen = {}
        for tkey, v in tg.items():
            name = resolve(sname, sets[sname][1], v['ph']); src = sname
            if not name and fb:
                name = resolve(fb, sets[fb][1], v['ph']); src = fb
            if not name:
                continue
            body, w, h, rot, hf, vf = body_of(sets[src][0], name)
            chosen[tkey] = (src, name, w, h, rot, hf, vf, v['scale'])
            items.append({'key': tkey, 'body': body, 'w': w, 'h': h})
        json.dump(items, open(P + '/_in.json', 'w'))
        subprocess.check_call(['node', P + '/extract.js', P + '/_in.json', P + '/_out.json'], cwd=P)
        ext = json.load(open(P + '/_out.json'))
        made = 0; warns = []
        for tkey, (src, name, w, h, rot, hf, vf, scale) in chosen.items():
            e = ext[tkey]
            if not e['els'] or 'mask' in e['warn'] or 'transform' in e['warn']:
                warns.append('%s(%s:%s %s)' % (tkey, src, name, e['warn'] or 'empty'))
                continue
            k = 1.0
            if src in NATIVE_STROKE:
                # the pack's own stroke width; a fallback glyph gets the pack's (or its set's) width too
                target = sw_target or NATIVE_STROKE.get(sname) or NATIVE_STROKE[src]
                k = target / NATIVE_STROKE[src]
            bb = e.get('bb')
            if bb and bb['w'] > 0 and bb['h'] > 0:
                # the same visual size as the Phosphor glyph, never past the icon's edges
                scale = phsize[tkey] / (max(bb['w'], bb['h']) / max(w, h))
                cx, cy = w / 2.0, h / 2.0
                reach = max(cx - bb['x'], bb['x'] + bb['w'] - cx, 0.01) / cx
                reach = max(reach, max(cy - bb['y'], bb['y'] + bb['h'] - cy, 0.01) / cy)
                scale = min(scale, 0.98 / reach)
            attrs = ['android:pivotX="%s" android:pivotY="%s"' % (g(w / 2), g(h / 2)),
                     'android:scaleX="%s" android:scaleY="%s"' % (g(scale * (-1 if hf else 1)), g(scale * (-1 if vf else 1)))]
            if rot:
                attrs.append('android:rotation="%d"' % (rot * 90))
            lines = ['<?xml version="1.0" encoding="utf-8"?>',
                     '<!-- Solegram icon pack: %s «%s» -->' % (credit if src == sname else PACKS_BY_SET[src], name),
                     '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
                     '    android:width="24dp"', '    android:height="24dp"',
                     '    android:viewportWidth="%s"' % g(w), '    android:viewportHeight="%s">' % g(h),
                     '    <group %s>' % ' '.join(attrs)]
            for el in e['els']:
                a = ['android:pathData="%s"' % el['d'].replace('\n', ' ')]
                if el['fill']:
                    a.append('android:fillColor="#FFFFFFFF"')
                    if el['rule'] == 'evenodd':
                        a.append('android:fillType="evenOdd"')
                    if el['fo'] < 0.999:
                        a.append('android:fillAlpha="%s"' % g(el['fo']))
                if el['stroke']:
                    a.append('android:strokeColor="#FFFFFFFF"')
                    a.append('android:strokeWidth="%s"' % g(el['sw'] * k))
                    a.append('android:strokeLineCap="%s"' % {'round': 'round', 'square': 'square'}.get(el['cap'], 'butt'))
                    a.append('android:strokeLineJoin="%s"' % {'round': 'round', 'bevel': 'bevel'}.get(el['join'], 'miter'))
                    if el['so'] < 0.999:
                        a.append('android:strokeAlpha="%s"' % g(el['so']))
                lines.append('        <path %s/>' % ' '.join(a))
            lines += ['    </group>', '</vector>']
            open(os.path.join(resdir, pfx + tkey + '.xml'), 'w').write('\n'.join(lines) + '\n')
            made += 1
        have = set(t for t in chosen if os.path.exists(os.path.join(resdir, pfx + t + '.xml')))
        own = sum(1 for t in have if chosen[t][0] == sname)
        report[key] = (made, own, len(tg), warns)
        # Java
        java.append('    /** %s — generated by solegram/tools/icon_packs/gen.py. */' % credit)
        java.append('    static int[] %s() {' % jname)
        java.append('        return new int[]{')
        for t in order:
            if t in have:
                java.append('            R.drawable.%s, R.drawable.%s%s,' % (t, pfx, t))
        java.append('        };')
        java.append('    }')
        java.append('')
        for sel, nm in (('tab_', 'Tabs'), ('tabf_', 'TabsSelected')):
            ids = ', '.join(('R.drawable.%s%s%s' % (pfx, sel, n)) if (sel + n) in have else '0' for n in tab_names)
            java.append('    static int[] %s%s() {' % (jname, nm))
            java.append('        return new int[]{%s};' % ids)
            java.append('    }')
            java.append('')
    open(javaout, 'w').write('\n'.join(java) + '\n')
    for k, (made, own, tot, warns) in report.items():
        print('%-10s files %3d/%d (own set %3d)  skipped: %s' % (k, made, tot, own, ' '.join(warns[:8])))

PACKS_BY_SET = {v[0]: v[3] for v in PACKS.values()}
if __name__ == '__main__':
    main()
