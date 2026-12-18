import json, re, os, sys
P=os.path.dirname(os.path.abspath(__file__))
RES='TMessagesProj/src/main/res/drawable'
ph=json.load(open(P+'/node_modules/@iconify-json/ph/icons.json'))
icons=ph['icons']
def norm(s): return re.sub(r'\s+',' ',s.strip())
bypath={}
for name,v in icons.items():
    ds=re.findall(r' d="([^"]+)"', v['body'])
    bypath.setdefault(norm('|'.join(ds)), []).append(name)
for name,a in ph.get('aliases',{}).items():
    pass
java=open('TMessagesProj/src/main/java/com/solegram/messenger/SolegramIconMaps.java').read()
m=re.search(r'static int\[\] phosphor\(\)\s*\{\s*return new int\[\]\{(.*?)\};', java, re.S)
pairs=re.findall(r'R\.drawable\.(\w+),\s*R\.drawable\.(\w+)', m.group(1))
out={}; miss=[]
files=[(t,f) for t,f in pairs]
# tab files
for f in sorted(os.listdir(RES)):
    if f.startswith('sg_ph_tab'): files.append((f[6:-4], f[:-4]))
for tg,f in files:
    x=open(os.path.join(RES,f+'.xml')).read()
    ds=re.findall(r'android:pathData="([^"]+)"', x)
    key=norm('|'.join(ds))
    names=bypath.get(key)
    if not names: miss.append(tg); continue
    names=sorted(names, key=lambda n:(n.endswith(('-fill','-bold','-light','-thin','-duotone')), len(n)))
    sc=re.search(r'scaleX="([\d.]+)"',x)
    out[tg]={'ph':names[0],'scale':float(sc.group(1)) if sc else 1.0}
json.dump(out,open(P+'/tg2ph.json','w'),indent=0)
print(len(out),'matched; missing',len(miss),miss[:20])
from collections import Counter
print(len(set(v['ph'] for v in out.values())),'unique ph names')
