# 구현 결정(IM)과 DB 전환 결정(MY)의 기록을 대화 원문과 견준다 (2026-12-25, 10번 세션).
# 차례: extract.py → compare.py → twoway.py. 저장소 밖의 작업 폴더에서 돌린다(대화에서 뽑은 msgs.jsonl은 저장소에 올리지 않는다).
#   mkdir -p <폴더> && cd <폴더> && python3 <저장소>/tools/pdfgen/devlog/conversation/extract.py  (다음 둘도 같은 폴더에서)
# 결과: res.json(선택지 표의 칸, 추천과 이유, 예시, 바로 뒤 답), two.json(기록에만·대화에만 있는 문장). 둘 다 비고 답이 같으면 "같음"이다.
# 시험: 기록을 일부러 망가뜨린 100개(고른 안, 추천, 단점, 선택지, 이유 문장) 가운데 98개를 잡음. 못 잡은 2개는 "이유가 없다"고 적은 줄이라 실제 차이가 아님.
# 대화 원본에서 (시각, 파일, 역할, 글)만 뽑음. 도구 결과는 빼고, 어시스턴트 글은 표가 있거나 결정 번호가 있는 것만
import json,glob,os,sys,re
D=os.path.expanduser('~/.claude/projects/-Volumes-Extreme-SSD-fastcampus-OnlineStorePortfolio2/')
seen=set(); n=[0,0]
out=open('msgs.jsonl','w',encoding='utf-8'); os.chmod('msgs.jsonl',0o600)
for f in sorted(glob.glob(D+'*.jsonl')):
    for l in open(f,encoding='utf-8',errors='replace'):
        if '"text"' not in l and '"content":"' not in l: continue
        try: o=json.loads(l)
        except Exception: continue
        if o.get('isSidechain') or o.get('type') not in('user','assistant') or o.get('isMeta'): continue
        u=o.get('uuid')
        if u in seen: continue
        seen.add(u); c=o['message'].get('content'); 
        t=c if isinstance(c,str) else '\n'.join(b.get('text','') for b in c if b.get('type')=='text') if isinstance(c,list) else ''
        t=re.sub(r'<system-reminder>.*?</system-reminder>','',t,flags=re.S).strip()
        if not t: continue
        if o['type']=='assistant' and not ('|' in t and len(t)>300) : continue
        if o['type']=='user' and len(t)>20000: t=t[:3000]
        n[o['type']=='assistant']+=1
        out.write(json.dumps([o.get('timestamp',''),os.path.basename(f)[:8],o['type'][0],t],ensure_ascii=False)+'\n')
print(n)
