import importlib.util,subprocess,re,os,collections,json
import os
R=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', '..'))
spec=importlib.util.spec_from_file_location('chg',R+'/tools/pdfgen/naming/changes.py'); chg=importlib.util.module_from_spec(spec); spec.loader.exec_module(chg)
def vf(ref,lo,hi):
    fs=subprocess.run(['git','-C',R,'ls-tree','--name-only',ref,'db/migration/'],capture_output=True,text=True).stdout.split()
    out=[]
    for f in sorted(fs,key=lambda f:int(re.search(r'V(\d+)__',f).group(1)) if re.search(r'V(\d+)__',f) else 0):
        m=re.search(r'/V(\d+)__',f)
        if m and lo<=int(m.group(1))<=hi: out.append(subprocess.run(['git','-C',R,'show',f'{ref}:{f}'],capture_output=True,text=True).stdout)
    return out
for ref in ('278b6957','593c1d9d'):
    a=chg.seed(vf(ref,18,25)); b=chg.seed(vf(ref,27,27))
    ca={int(c['CODE_ID']) for c in a['SYS_CODE']}; cb={int(c['CODE_ID']) for c in b.get('SYS_CODE',[])}
    m=a['SYS_CODE_GROUP_COLUMN']; y=collections.Counter(r['CHECK_CONSTRAINT_YN'] for r in m)
    print(ref,'V18-25 groups',len(a['SYS_CODE_GROUP']),'codes',len(ca),'map',len(m),dict(y),'| V27 codes',len(cb),'groups',len(b.get('SYS_CODE_GROUP',[])),'total',len(ca|cb), '100564' ,100564 in ca, 100564 in cb)
    globals()['S'+ref[:3]]=(ca,cb)
ca0,cb0=S278; ca1,cb1=S593
print('added V18-25',sorted(ca1-ca0),'removed',sorted(ca0-ca1)); print('V27 same',cb0==cb1)
NEW={'CLM_CLAIM','CLM_CLAIM_ITEM','CLM_CLAIM_SETTLEMENT','CLM_CLAIM_STATUS_HIST','MBR_DELIVERY_ADDRESS'}
for ref in ('278b6957','593c1d9d'):
    a=chg.seed(vf(ref,18,25)); m=[r for r in a['SYS_CODE_GROUP_COLUMN'] if r['TABLE_NM'] not in NEW]
    print(ref,len(m),dict(collections.Counter(r['CHECK_CONSTRAINT_YN'] for r in m)),'excluded',[ (r['TABLE_NM'],r['COLUMN_NM']) for r in a['SYS_CODE_GROUP_COLUMN'] if r['TABLE_NM'] in NEW])
    g=[x for x in a['SYS_CODE'] if int(x['CODE_ID']) in (101041,101042,101052)]
    print(' 3 codes', [(x['CODE_ID'],x['CODE_GROUP_ID'],x['CODE_CD']) for x in g])
