import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from concepts import C, OVERRIDES
P=os.path.dirname(os.path.abspath(__file__))
SETS = {
 'tabler': (lambda c:[c], lambda c:[c+'-filled', c]),
 'lucide': (lambda c:[c], lambda c:[c]),
 'fluent': (lambda c:[c+'-24-regular', c+'-20-regular', c+'-28-regular', c+'-16-regular'], lambda c:[c+'-24-filled', c+'-20-filled', c+'-28-filled', c+'-24-regular']),
 'ri': (lambda c:[c+'-line', c], lambda c:[c+'-fill', c+'-line', c]),
 'iconoir': (lambda c:[c], lambda c:[c+'-solid', c]),
 'material-symbols': (lambda c:[c+'-outline-rounded', c+'-rounded'], lambda c:[c+'-rounded']),
 'carbon': (lambda c:[c], lambda c:[c+'-filled', c]),
 'bi': (lambda c:[c], lambda c:[c+'-fill', c]),
 'ion': (lambda c:[c+'-outline', c], lambda c:[c, c+'-sharp']),
 'akar-icons': (lambda c:[c], lambda c:[c+'-fill', c]),
 'uil': (lambda c:[c], lambda c:[c]),
 'f7': (lambda c:[c], lambda c:[c+'-fill', c]),
 'mynaui': (lambda c:[c], lambda c:[c+'-solid', c]),
 'basil': (lambda c:[c+'-outline', c], lambda c:[c+'-solid', c]),
 'lets-icons': (lambda c:[c, c+'-light'], lambda c:[c+'-fill', c]),
 'proicons': (lambda c:[c], lambda c:[c]),
}
def load(s):
    d=json.load(open('%s/node_modules/@iconify-json/%s/icons.json'%(P,s)))
    names=set(d['icons'])|set(d.get('aliases',{}))
    return d,names
def resolve(setname, names, ph):
    o = OVERRIDES.get(setname, {}).get(ph)
    if o and o in names:
        return o
    filled = ph.endswith('-fill')
    base = ph[:-5] if filled else ph
    out, fill = SETS[setname]
    for c in C.get(base, [base]):
        for n in (fill if filled else out)(c):
            if n in names:
                return n
    return None
if __name__=='__main__':
    tg=json.load(open(P+'/tg2ph.json'))
    phs=sorted(set(v['ph'] for v in tg.values()))
    for s in SETS:
        d,names=load(s)
        miss=[p for p in phs if not resolve(s,names,p)]
        tgmiss=sum(1 for v in tg.values() if not resolve(s,names,v['ph']))
        print('%-17s %3d/%d concepts, tg icons missing %3d/%d  %s'%(s,len(phs)-len(miss),len(phs),tgmiss,len(tg),' '.join(miss[:40])))
