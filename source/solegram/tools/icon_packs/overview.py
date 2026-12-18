import os,re,sys
P=os.path.dirname(os.path.abspath(__file__))
RES='TMessagesProj/src/main/res/drawable'
def svg(path,color):
    x=open(path).read()
    vw=re.search(r'viewportWidth="([\d.]+)"',x).group(1); vh=re.search(r'viewportHeight="([\d.]+)"',x).group(1)
    gm=re.search(r'<group([^>]*)>',x); tr=''
    if gm:
        ga=dict(re.findall(r'android:(\w+)="([^"]+)"',gm.group(1)))
        if 'pivotX' in ga:
            px,py=float(ga['pivotX']),float(ga['pivotY']); sx,sy=float(ga.get('scaleX',1)),float(ga.get('scaleY',1)); rot=float(ga.get('rotation',0))
            tr='translate(%g %g) rotate(%g) scale(%g %g) translate(%g %g)'%(px,py,rot,sx,sy,-px,-py)
    ps=''
    for m in re.findall(r'<path\s([^>]*?)/>',x,re.S):
        a=dict(re.findall(r'android:(\w+)="([^"]*)"',m))
        st='fill="%s" '%(color if a.get('fillColor','#00000000')!='#00000000' else 'none')
        if 'fillAlpha' in a: st+='fill-opacity="%s" '%a['fillAlpha']
        if a.get('fillType')=='evenOdd': st+='fill-rule="evenodd" '
        if 'strokeColor' in a and a['strokeColor']!='#00000000':
            st+='stroke="%s" stroke-width="%s" stroke-linecap="%s" stroke-linejoin="%s" '%(color,a.get('strokeWidth','1'),a.get('strokeLineCap','butt'),a.get('strokeLineJoin','miter'))
        ps+='<path d="%s" %s/>'%(a['pathData'],st)
    return '<svg viewBox="0 0 %s %s" width="34" height="34" overflow="hidden"><g transform="%s">%s</g></svg>'%(vw,vh,tr,ps)
icons=['msg_discussion','msg_notifications','msg_settings','menu_reply','msg_pin','msg_delete','msg_copy','msg_search','msg_camera','msg_secret','msg_contacts','msg_calls','msg_gift_premium','msg_edit']
packs=[('Phosphor','sg_ph_',0),('Hugeicons','sg_hg_',0),('MingCute','sg_mc_',0),('Majesticons','sg_mj_',0),('Solar','sg_sl_',0),
       ('Tabler','sg_tb_',1),('Lucide','sg_lu_',1),('Fluent','sg_fl_',1),('Remix','sg_rx_',1),('Material','sg_ms_',1),('Bootstrap','sg_bs_',1),('Ionicons','sg_ion_',1)]
rows=''
for name,p,new in packs:
    cells=''.join('<div class=i>%s</div>'%svg(os.path.join(RES,p+i+'.xml'),'#EDEFF5') for i in icons)
    rows+='<div class="row%s"><div class=n>%s%s</div><div class=ic>%s</div></div>'%(' new' if new else '',name,'<span>новый</span>' if new else '',cells)
html='''<html><head><meta charset=utf-8><style>
body{margin:0;background:#0f1115;font-family:Inter,Roboto,sans-serif;color:#EDEFF5;width:1320px}
h1{font-size:34px;margin:36px 40px 6px;font-weight:700} p{margin:0 40px 22px;color:#9aa1b2;font-size:18px}
.row{display:flex;align-items:center;margin:0 28px 10px;padding:12px 18px;border-radius:22px;background:#181b22}
.row.new{background:linear-gradient(90deg,#1d2330,#181b22)}
.n{width:210px;font-size:21px;font-weight:600;display:flex;align-items:center;gap:10px}
.n span{font-size:12px;font-weight:700;color:#0f1115;background:#FF8A65;border-radius:8px;padding:3px 7px;text-transform:uppercase}
.ic{display:flex;gap:22px}.i{width:44px;height:44px;display:flex;align-items:center;justify-content:center}
</style></head><body><h1>Пакеты иконок Solegram</h1><p>Настройки Solegram → Оформление → Иконки. 7 новых наборов, у всех открытая лицензия.</p>%s<div style="height:24px"></div></body></html>'''%rows
open(P+'/packs_overview.html','w').write(html)
