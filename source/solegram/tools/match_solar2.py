import json, re, sys, os, glob
icons = json.load(open(sys.argv[1]))['icons']
resdir = sys.argv[2]
num = re.compile(r'-?\d*\.?\d+(?:e-?\d+)?')
def nums(paths):
    out = set()
    for p in paths:
        for m in num.findall(p):
            try:
                out.add(round(float(m), 2))
            except ValueError:
                pass
    return out
lin = {}
for name, v in icons.items():
    if name.endswith('-linear'):
        lin[name] = nums(re.findall(r'\sd="([^"]+)"', v['body']))
res, low = {}, []
for f in sorted(glob.glob(os.path.join(resdir, 'sg_sls_*.xml'))):
    a = nums(re.findall(r'android:pathData="([^"]+)"', open(f).read()))
    if not a:
        continue
    best, bs = None, 0
    for name, b in lin.items():
        if not b:
            continue
        s = len(a & b) / len(a | b)
        if s > bs:
            best, bs = name, s
    key = os.path.basename(f)[:-4]
    if bs >= 0.6 and best[:-7] + '-bold' in icons:
        res[key] = (best[:-7], round(bs, 2))
    else:
        low.append((key, best, round(bs, 2)))
print('matched', len(res), 'low', len(low))
json.dump({'match': res, 'low': low}, open(sys.argv[3], 'w'), indent=0)
for x in low[:25]:
    print(x)
