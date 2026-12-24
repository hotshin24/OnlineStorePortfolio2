# 설계 문서 도우미(#21)의 색인 원본: 결정 기록과 정책명세를 항 단위 JSONL로 낸다 (AI-87 A, 개발 환경 전용)
# 사용: python3 tools/pdfgen/ai/doc_index.py <출력.jsonl>   (저장소에 올리지 않는다. 원본이 바뀌면 다시 만든다)
# 한 줄 = {"id": 결정 번호 또는 "도메인 정책명세 장-조-항", "kind": "decision"|"policy", "title", "text", "source": 저장소 안 파일, "line": 그 파일의 줄(찾지 못하면 null)}
# T-n은 배송과 재고에 같은 번호가 있어 앞에 도메인을 붙인다(INV T-4). 아직 없는 것: 생성기 원본이 PDF뿐인 선행결정 17개·회원결정 본문, 상품·주문·결제의 분야별 결정(prd_decision 등).
# 허용 목록에 있는 것만 읽는다: 대화 원문(orig/), 법률 원문, CLAUDE.md, 진행메모, 설정 파일은 넣지 않는다.
import json, os, re, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
H = os.path.dirname(os.path.abspath(__file__)); G = os.path.dirname(H); ROOT = os.path.dirname(os.path.dirname(G))
PY = ['col_decision/col_decision.py', 'prd/col_review.py', 'ord/col_review.py', 'pay/col_review.py', 'dlv/col_review.py', 'inv/decision.py', 'wms/col_review.py',
      'common/col_review.py', 'adm/col_review.py', 'sys/col_review.py', 'bat/col_review.py', 'ntf/col_review.py', 'stat/col_review.py', 'dsp/col_review.py',
      'prm/col_review.py', 'rvw/col_review.py', 'clm/col_review.py', 'cs/col_review.py', 'stl/col_review.py', 'sou/col_review.py']
TXT = ['scope/decision.txt', 'dbms/decision.txt', 'dgrp/decision.txt', 'impl/decision.txt', 'ai/decision.txt']
NO = re.compile(r'^(?:[A-Z]{1,3}|차수|1차|전제)-\d+(?:-\d+)?$')
# 생성기 모듈마다 이름이 겹치는 모듈(data, decision)이 있어 하나씩 따로 띄워 값만 받는다
DUMP = r'''
import sys, os, json, importlib.util
p = sys.argv[1]; sys.path.insert(0, os.path.dirname(p)); sys.argv = [p]
real = sys.stdout; sys.stdout = open(os.devnull, 'w')
s = importlib.util.spec_from_file_location('m', p); m = importlib.util.module_from_spec(s)
try: s.loader.exec_module(m)
except (SystemExit, IndexError):   # 출력 폴더 인자가 없어 끝나는 것은 정상: 목록은 그 앞에서 만들어진다
    pass
real.write(json.dumps({k: getattr(m, k) for k in sys.stdin.read().split() if hasattr(m, k)}, ensure_ascii=False, default=str))
'''


def dump(path, names):
    r = subprocess.run([sys.executable, '-B', '-c', DUMP, path], input=' '.join(names), capture_output=True, text=True)
    if r.returncode: raise SystemExit(f'읽지 못함 {path}\n{r.stderr[-800:]}')
    return json.loads(r.stdout or '{}')


def flat(v):
    if isinstance(v, str): return [v]
    if isinstance(v, dict): return [x for k, y in v.items() for x in [str(k)] + flat(y)]
    return [x for y in v for x in flat(y)] if isinstance(v, (list, tuple)) else ([] if v is None else [str(v)])


def clean(s): return re.sub(r'[ \t]+', ' ', re.sub(r'<br\s*/?>', '\n', s)).strip()


def line_of(src, key):
    for i, l in enumerate(src, 1):
        if re.search(r'(?<![\w-])' + re.escape(key) + r'(?![\d-])', l) and re.search(r"^\s*(\(|\[|'|\"|@@|#)", l): return i
    return None


def decisions():
    with ThreadPoolExecutor(6) as ex: got = list(ex.map(lambda rel: dump(os.path.join(G, rel), ['C']).get('C') or [], PY))
    for rel, c in zip(PY, got):
        p = os.path.join(G, rel); src = open(p, encoding='utf-8').read().split('\n')
        for row in (c.values() if isinstance(c, dict) else c):
            t = flat(row); i = next((i for i, x in enumerate(t[:3]) if NO.match(x.strip())), None)
            if i is None: continue
            no = t[i].strip()
            yield dict(id=(rel.split('/')[0].upper() + ' ' + no) if no.startswith('T-') else no, kind='decision', title=clean(t[i + 1]), text=clean('\n'.join(t[i + 1:])), source='tools/pdfgen/' + rel, line=line_of(src, t[i].strip()))
    for rel in TXT:
        raw = open(os.path.join(G, rel), encoding='utf-8').read(); n = 1 + raw[:raw.index('@@')].count('\n')
        for b in raw.split('@@')[1:]:
            head = b.split('\n', 1)[0].strip(); m = re.search(r'^#title (.+)$', b, re.M)
            yield dict(id=head, kind='decision', title=clean(m.group(1)) if m else head, text=clean(re.sub(r'^#(\w+) ?', '', b, flags=re.M)), source='tools/pdfgen/' + rel, line=n)
            n += b.count('\n')


def policies():
    d = os.path.join(G, 'policy')
    fs = [f for f in sorted(os.listdir(d)) if f.endswith('content.py') and not f.startswith('._')]
    with ThreadPoolExecutor(6) as ex: got = list(ex.map(lambda f: dump(os.path.join(d, f), ['P']), fs))
    for f, m in zip(fs, got):
        p = os.path.join(d, f); src = open(p, encoding='utf-8').read().split('\n')
        ch = m.get('P')
        if not ch: raise SystemExit(f'장 목록을 찾지 못함: {f}')
        dom = f.replace('_content.py', '').replace('content.py', 'mbr') or 'mbr'
        for i, c in enumerate(ch, 1):
            for j, art in enumerate(c[1], 1):
                for k, cl in enumerate(art[1], 1):
                    t = flat(cl)
                    if t: yield dict(id=f'{dom} 정책명세 {i}-{j}-{k}', kind='policy', title=clean(f'{flat(c[0])[0]} > {flat(art[0])[0]}'), text=clean('\n'.join(t)),
                                     source='tools/pdfgen/policy/' + f, line=next((n for n, l in enumerate(src, 1) if t[0][:18] and t[0][:18] in l), None))


if __name__ == '__main__':
    n = {}
    with open(sys.argv[1], 'w', encoding='utf-8') as o:
        for r in [*decisions(), *policies()]:
            o.write(json.dumps(r, ensure_ascii=False) + '\n'); key = r['source']; a = n.setdefault(key, [0, 0]); a[0] += 1; a[1] += r['line'] is None
    for k, v in n.items(): print(f'{v[0]:5d}건  줄 번호 없음 {v[1]:4d}  {k}')
    print('합계', sum(v[0] for v in n.values()))
