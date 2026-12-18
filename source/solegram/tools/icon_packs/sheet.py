import json, os, re, sys, html
P=os.path.dirname(os.path.abspath(__file__))
res=sys.argv[1]; pfx=sys.argv[2]; out=sys.argv[3]; keys=sys.argv[4] if len(sys.argv)>4 else None
tg=json.load(open(P+'/tg2ph.json'))
# one representative Telegram key per phosphor concept
rep={}
for k,v in sorted(tg.items()):
    rep.setdefault(v['ph'],k)
items=sorted(rep.items()) if not keys else [(tg[k]['ph'],k) for k in keys.split(',')]
def svg(path):
    x=open(path).read()
    vw=re.search(r'viewportWidth="([\d.]+)"',x).group(1); vh=re.search(r'viewportHeight="([\d.]+)"',x).group(1)
    gm=re.search(r'<group ([^>]*)>',x).group(1)
    ga=dict(re.findall(r'android:(\w+)="([^"]+)"',gm))
    px,py=float(ga['pivotX']),float(ga['pivotY']); sx,sy=float(ga['scaleX']),float(ga['scaleY']); rot=float(ga.get('rotation',0))
    tr='translate(%g %g) rotate(%g) scale(%g %g) translate(%g %g)'%(px,py,rot,sx,sy,-px,-py)
    ps=''
    for m in re.findall(r'<path ([^>]*)/>',x):
        a=dict(re.findall(r'android:(\w+)="([^"]*)"',m))
        st='fill="%s" '%('#111' if 'fillColor' in a else 'none')
        if 'fillAlpha' in a: st+='fill-opacity="%s" '%a['fillAlpha']
        if a.get('fillType')=='evenOdd': st+='fill-rule="evenodd" '
        if 'strokeColor' in a:
            st+='stroke="#111" stroke-width="%s" stroke-linecap="%s" stroke-linejoin="%s" '%(a['strokeWidth'],a.get('strokeLineCap','butt'),a.get('strokeLineJoin','miter'))
            if 'strokeAlpha' in a: st+='stroke-opacity="%s" '%a['strokeAlpha']
        ps+='<path d="%s" %s/>'%(a['pathData'],st)
    return '<svg viewBox="0 0 %s %s" width="40" height="40"><g transform="%s">%s</g></svg>'%(vw,vh,tr,ps)
cells=''
for ph,k in items:
    f=os.path.join(res,pfx+k+'.xml')
    src=''
    if os.path.exists(f):
        m=re.search(r'«([^»]+)»',open(f).read()); src=m.group(1) if m else ''
        ic=svg(f)
    else: ic='<div style="width:40px;height:40px;background:#fcc"></div>'
    cells+='<div class=c>%s<b>%s</b><i>%s</i></div>'%(ic,html.escape(ph),html.escape(src))
open(out,'w').write('<html><body style="margin:8px;font:9px sans-serif;background:#fff"><style>.c{display:inline-flex;flex-direction:column;align-items:center;width:92px;height:74px;vertical-align:top;border:1px solid #eee;margin:1px;overflow:hidden}.c b{font-weight:normal;color:#555}.c i{color:#b00;font-style:normal}</style><div style="font:bold 16px sans-serif">%s</div>%s</body></html>'%(pfx,cells))
