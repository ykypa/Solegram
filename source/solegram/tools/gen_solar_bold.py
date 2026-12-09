import json, re, sys, os
icons = json.load(open(sys.argv[1]))['icons']
match = json.load(open(sys.argv[2]))['match']
resdir, javaout = sys.argv[3], sys.argv[4]
manual = {
'sg_sls_msg_openprofile': 'user-circle', 'sg_sls_settings_account': 'user-circle',
 'sg_sls_settings_invite': 'user-plus-rounded', 'sg_sls_msg_addcontact': 'user-plus-rounded', 'sg_sls_msg_contact_add': 'user-plus-rounded',
 'sg_sls_outline_add_account': 'user-plus-rounded', 'sg_sls_filled_profile_member_24': 'user-plus-rounded', 'sg_sls_outline_profile_member_24': 'user-plus-rounded',
 'sg_sls_settings_group': 'users-group-rounded', 'sg_sls_msg_groups': 'users-group-rounded', 'sg_sls_msg_members_list2': 'users-group-rounded',
 'sg_sls_outline_groups_24': 'users-group-rounded', 'sg_sls_settings_language': 'globe', 'sg_sls_settings_faq': 'question-circle',
 'sg_sls_msg_help': 'question-circle', 'sg_sls_msg2_help': 'question-circle', 'sg_sls_msg_emoji_question': 'question-circle',
 'sg_sls_msg_settings': 'settings', 'sg_sls_msg_settings_old': 'settings', 'sg_sls_notifications_settings': 'settings',
 'sg_sls_filled_profile_settings': 'settings', 'sg_sls_outline_profile_settings': 'settings', 'sg_sls_msg_tone_add': 'music-notes',
 'sg_sls_msg_calendar': 'calendar', 'sg_sls_msg_calendar2': 'calendar', 'sg_sls_msg_location': 'map-point', 'sg_sls_msg_payment_address': 'map-point',
 'sg_sls_msg_mute': 'volume-cross', 'sg_sls_notifications_off': 'volume-cross', 'sg_sls_input_smile': 'smile-circle',
 'sg_sls_msg2_smile_status': 'smile-circle', 'sg_sls_msg_emoji_smiles': 'smile-circle', 'sg_sls_msg_smile_status': 'smile-circle',
 'sg_sls_msg_search': 'magnifier', 'sg_sls_outline_header_search': 'magnifier', 'sg_sls_msg_report': 'danger-circle',
 'sg_sls_msg_report_other': 'danger-circle', 'sg_sls_msg_select': 'check-circle', 'sg_sls_msg_contacts': 'user-rounded',
}
# arrows, ticks and crosses: Solar's bold glyphs are as thin as the line ones (or turned another way) — the line glyph stays
def plain(base):
    return base.startswith('arrow') or base in ('close', 'check', 'check-read', 'minimize', 'maximize', 'minimize-square', 'maximize-square')
pairs = {}
for k, (base, score) in match.items():
    if score >= 0.95 and not plain(base):
        pairs[k] = base
for k, base in manual.items():
    if os.path.exists(os.path.join(resdir, k + '.xml')):
        pairs[k] = base
num = r'-?\d*\.?\d+'
def circle_path(cx, cy, r):
    return 'M%s %sm-%s 0a%s %s 0 1 0 %s 0a%s %s 0 1 0 -%s 0' % (cx, cy, r, r, r, 2 * float(r), r, r, 2 * float(r))
def elements(body):
    out = []
    for tag, attrs in re.findall(r'<(path|circle|ellipse|rect)\b([^>]*)/?>', body):
        a = dict(re.findall(r'([\w-]+)="([^"]*)"', attrs))
        if tag == 'path':
            d = a.get('d')
        elif tag == 'circle':
            d = circle_path(a['cx'], a['cy'], a['r'])
        elif tag == 'ellipse':
            rx, ry = a['rx'], a['ry']
            d = 'M%s %sm-%s 0a%s %s 0 1 0 %s 0a%s %s 0 1 0 -%s 0' % (a['cx'], a['cy'], rx, rx, ry, 2 * float(rx), rx, ry, 2 * float(rx))
        else:
            x, y, w, h = float(a.get('x', 0)), float(a.get('y', 0)), float(a['width']), float(a['height'])
            rx = float(a.get('rx', 0))
            if rx > 0:
                d = 'M%g %gh%ga%g %g 0 0 1 %g %gv%ga%g %g 0 0 1 -%g %gh-%ga%g %g 0 0 1 -%g -%gv-%ga%g %g 0 0 1 %g -%gz' % (
                    x + rx, y, w - 2 * rx, rx, rx, rx, rx, h - 2 * rx, rx, rx, rx, rx, w - 2 * rx, rx, rx, rx, rx, h - 2 * rx, rx, rx, rx, rx)
            else:
                d = 'M%g %gh%gv%gh-%gz' % (x, y, w, h, w)
        if not d:
            continue
        stroke = a.get('stroke') not in (None, 'none')
        out.append((d, a.get('opacity') or a.get('fill-opacity'), a.get('fill-rule') == 'evenodd', stroke, a.get('stroke-width')))
    return out
os.makedirs(resdir, exist_ok=True)
made = {}
skipped = []
for k, base in sorted(pairs.items()):
    name = base + '-bold'
    if name not in icons:
        skipped.append(k); continue
    body = icons[name]['body']
    # a group's opacity / fill-rule apply to its paths
    gop = re.search(r'<g[^>]*opacity="([^"]+)"', body)
    els = elements(body)
    if not els:
        skipped.append(k); continue
    res = 'sg_slb_' + re.sub(r'[^a-z0-9]', '_', base.lower())
    if res not in made:
        w = icons[name].get('width', 24); h = icons[name].get('height', 24)
        lines = ['<?xml version="1.0" encoding="utf-8"?>',
                 '<!-- Solegram: Solar «%s» (Bold), 480 Design, CC BY 4.0 — the filled glyph on a settings tile -->' % base,
                 '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="%s" android:viewportHeight="%s">' % (w, h)]
        g_even = bool(re.search(r'<g[^>]*fill-rule="evenodd"', body))
        for d, op, evenodd, stroke, sw in els:
            evenodd = evenodd or g_even
            if stroke:
                lines.append('    <path android:pathData="%s" android:strokeColor="#FFFFFFFF" android:strokeWidth="%s" android:strokeLineCap="round" android:strokeLineJoin="round"%s/>' % (d, sw or '1.5', (' android:strokeAlpha="%s"' % op) if op else ''))
            else:
                lines.append('    <path android:pathData="%s" android:fillColor="#FFFFFFFF"%s%s/>' % (d, ' android:fillType="evenOdd"' if evenodd else '', (' android:fillAlpha="%s"' % op) if op else ''))
        lines.append('</vector>')
        open(os.path.join(resdir, res + '.xml'), 'w').write('\n'.join(lines) + '\n')
        made[res] = base
    pairs[k] = res
java = ['    // generated by solegram/tools/gen_solar_bold.py: a Solar line glyph -> its Solar Bold glyph (filled, for tiles)',
        '    static int[] solarBold() {', '        return new int[]{']
# glyphs drawn for Solegram (no Solar Bold twin fits): kept by hand in res/drawable
custom = {'sg_sls_feature_ai': 'sg_slb_ai_sparkles'}
pairs.update(custom)
for k in sorted(pairs):
    if pairs[k].startswith('sg_slb_'):
        java.append('            R.drawable.%s, R.drawable.%s,' % (k, pairs[k]))
java += ['        };', '    }']
open(javaout, 'w').write('\n'.join(java) + '\n')
print('mapped', sum(1 for v in pairs.values() if v.startswith('sg_slb_')), 'files', len(made), 'skipped', len(skipped), skipped[:10])
