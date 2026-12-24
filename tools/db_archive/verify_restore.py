#!/usr/bin/env python3
"""되살린 DB를 읽기 전용으로 켜서 확인한다: verify_restore.py <이름> <볼륨> <DB 이름> <설정 폴더 또는 -> <포트>
쓰기를 막고(super_read_only) 이벤트를 끈 채로: 기동 오류, 표·행 수, FK마다 고아 행, 재고 = 원장, 표 전체 읽기."""
import subprocess as S, sys, time, json, re, os
from concurrent.futures import ThreadPoolExecutor
N,V,DB,CONF,PORT=sys.argv[1:6]; D=os.path.dirname(os.path.abspath(__file__)); C='chk-'+V
env={l.split('=',1)[0]:l.split('=',1)[1].strip().strip('"\'') for l in open('/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/.env') if '=' in l and not l.startswith('#')}
PW=env['MYSQL_ROOT_PASSWORD']; run=lambda a,**k:S.run(a,capture_output=True,text=True,**k)
m=['-v',f'{V}:/var/lib/mysql']
if CONF!='-':
    c=f'{D}/conf/{CONF}'; m+=['-v',f'{V}-keyring:/var/lib/mysql-keyring','-v',f'{c}/conf/my.cnf:/etc/mysql/conf.d/shop.cnf:ro','-v',f'{c}/keyring/encryption.cnf:/etc/mysql/conf.d/shop-encryption.cnf:ro','-v',f'{c}/keyring/mysqld.my:/usr/sbin/mysqld.my:ro','-v',f'{c}/keyring/component_keyring_file.cnf:/usr/lib64/mysql/plugin/component_keyring_file.cnf:ro']
run(['docker','rm','-f',C]); t0=time.time()
r=run(['docker','run','-d','--name',C,'--memory','1200m','--cpus','4','-u','mysql','-e','TZ=Asia/Seoul','-p',f'127.0.0.1:{PORT}:3306','--label','shop.owner=1','--label','shop.purpose=restore-check','--label','shop.expires=2026-12-25',*m,'mysql:8.4','--event-scheduler=OFF','--super-read-only=ON','--innodb-buffer-pool-size=512M','--performance-schema=OFF']); assert r.returncode==0,r.stderr
def q(s,db=DB):
    r=run(['docker','exec','-i','-e','MYSQL_PWD='+PW,C,'mysql','--default-character-set=utf8mb4','-uroot','-N','--raw',db],input=s)
    if r.returncode: raise RuntimeError(r.stderr.strip()[:200])
    return [l.split('\t') for l in r.stdout.split('\n') if l]
for i in range(90):
    try: q('select 1','mysql'); break
    except RuntimeError as e: last=str(e); time.sleep(2)
else: print('켜지지 않음',last); print(run(['docker','logs','--tail','15',C]).stderr); sys.exit(1)
out={'이름':N,'기동초':round(time.time()-t0)}
out['설정']=q("select @@version,@@super_read_only,@@event_scheduler,@@lower_case_table_names,@@innodb_redo_log_encrypt")[0]
log=run(['docker','logs',C]).stderr; out['기동오류']=[l[:200] for l in log.split('\n') if '[ERROR]' in l]
T=[r[0] for r in q(f"select table_name from information_schema.tables where table_schema='{DB}' and table_type='BASE TABLE' order by 1")]; out['표']=len(T)
def cnt(t):
    try: return t,int(q(f'select count(*) from `{t}`')[0][0])
    except Exception as e: return t,'오류 '+str(e)
with ThreadPoolExecutor(3) as ex: R=dict(ex.map(cnt,T))
out['행수합']=sum(v for v in R.values() if isinstance(v,int)); out['읽기오류표']=[k for k,v in R.items() if not isinstance(v,int)]
F={}
for c,t,col,rt,rc in q(f"select constraint_name,table_name,column_name,referenced_table_name,referenced_column_name from information_schema.key_column_usage where table_schema='{DB}' and referenced_table_name is not null order by constraint_name,ordinal_position"): F.setdefault((t,c),(rt,[]))[1].append((col,rc))
def orp(x):
    (t,c),(rt,p)=x; s=f"select count(*) from `{t}` a left join `{rt}` b on "+' and '.join(f'a.`{u}`=b.`{w}`' for u,w in p)+' where '+' and '.join(f'a.`{u}` is not null' for u,_ in p)+f' and b.`{p[0][1]}` is null'
    try: return c,int(q(s)[0][0])
    except Exception as e: return c,'오류 '+str(e)
with ThreadPoolExecutor(3) as ex: O=dict(ex.map(orp,F.items()))
out['FK']=len(O); out['고아']={k:v for k,v in O.items() if v}
try: out['재고≠원장']=int(q("select count(*) from INV_STOCK s left join (select STOCK_ID,sum(NORMAL_DELTA_QTY) q from INV_STOCK_LEDGER group by 1) l on l.STOCK_ID=s.STOCK_ID where s.NORMAL_QTY<>coalesce(l.q,0)")[0][0])
except Exception as e: out['재고≠원장']=str(e)
out['주요행수']={k:R[k] for k in R if k in('ORD_ORDER','ORD_ORDER_ITEM','MBR_MEMBER','PAY_PAYMENT','DLV_SHIPMENT','INV_STOCK','INV_STOCK_LEDGER','PRD_STYLE','PRD_SKU')}
out['총초']=round(time.time()-t0); json.dump({**out,'행수':R},open(f'{D}/verify_{N}.json','w'),ensure_ascii=False,indent=1); print(json.dumps(out,ensure_ascii=False,indent=1))
run(['docker','stop','-t','60',C]); run(['docker','rm',C])
