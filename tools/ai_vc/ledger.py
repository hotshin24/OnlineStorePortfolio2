"""시험 번호 장부: 중복 실행 방지와 다시 실행. 진행자가 begin → (시험) → finish를 부른다.
끊긴 시험은 이어 하지 않는다(브라우저 상태가 사라짐). 환경 오류로 닫고 회차를 올려 새 회원으로 다시 한다.
주문 요청 키는 고객 화면이 스스로 만든다. 여기서 바꾸면 이중 클릭 결함(S12)을 가리게 되므로 건드리지 않는다."""
import json, os, re, sys, time
REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DATA = os.environ.get('VC_DATA') or os.path.expanduser('~/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc')
ROOT = os.path.join(DATA, 'runs')
RID = re.compile(r'^r\d{2}-P[1-8]-S(0[1-9]|1[0-2])-\d+$'); KIND = ('환경 오류', '무결성 결함', '기능 결함', '경험 문제', '모델 실수')
# 시험 회원 이메일은 시험 번호로 만든다(customer.mjs). 기록에는 적지 않는다
path = lambda r, root=None: os.path.join(root or ROOT, r)
def _read(r, root): return json.load(open(os.path.join(path(r, root), 'run.json'), encoding='utf-8'))
def _write(r, d, root):
    p = os.path.join(path(r, root), 'run.json')
    with open(p + '.tmp', 'w', encoding='utf-8') as f: json.dump(d, f, ensure_ascii=False, indent=1)
    os.replace(p + '.tmp', p)
def begin(r, cond, root=None):
    """→ ('new'|'done'|'interrupted', 기록). new일 때만 실행한다"""
    if not RID.match(r): raise ValueError(f'시험 번호 형식이 아님 {r}')
    for k in ('commit', 'model', 'viewport'): assert cond.get(k), f'실행 조건 {k} 없음'
    os.makedirs(root or ROOT, exist_ok=True)
    try: os.mkdir(path(r, root))
    except FileExistsError:
        d = _read(r, root)
        if d['status'] != '진행 중': return 'done', d
        d = finish(r, None, [dict(kind='환경 오류', where='시험 도중 끊김', repro='회차를 올려 다시 실행')], root); return 'interrupted', d
    d = dict(run=r, status='진행 중', condition=cond, started=time.strftime('%F %T'), member_no=None, orders=[], findings=[])
    _write(r, d, root); return 'new', d
def step(r, url, action, why, ms, error=None, root=None):
    with open(os.path.join(path(r, root), 'steps.jsonl'), 'a', encoding='utf-8') as f:
        f.write(json.dumps(dict(at=time.strftime('%T'), url=url, action=action, why=why, ms=ms, error=error), ensure_ascii=False) + '\n')
VERDICT = {'환경 오류': 'ENVIRONMENT', '무결성 결함': 'INTEGRITY', '기능 결함': 'FUNCTION', '경험 문제': 'EXPERIENCE', '모델 실수': 'MODEL_MISTAKE'}   # 6번 화면(frontend/admin/src/lib/aiAdmin.ts)과 같은 값
def limit_cause(r, d, root):
    sys.path.insert(0, REPO + '/tools/pdfgen/ai'); import vc_limit_cause as v   # 7번이 관리하는 규칙을 그대로 씀
    p = os.path.join(path(r, root), 'steps.jsonl'); S = [json.loads(l) for l in open(p, encoding='utf-8') if l.strip()] if os.path.exists(p) else []
    return v.classify(d.get('end'), S, d.get('used') or {}, bool(d.get('keyboard')))
LIMITED = ('CALL_LIMIT', 'TOKEN_LIMIT', 'COST_LIMIT', 'TIMEOUT')
def finish(r, ok, findings=(), root=None, **kw):
    """ok: True 통과, False 실패, None 판정 못 함(환경 오류). end가 상한이면 '상한으로 중단'이고 결함으로 세지 않는다"""
    d = _read(r, root)
    for x in findings:
        assert x['kind'] in KIND and x.get('where') and x.get('repro'), '구분·실패 지점·재현 방법이 모두 있어야 함'
        assert x['kind'] != '무결성 결함' or x.get('evidence'), '무결성 결함은 조회 근거가 있어야 함'
    limited = kw.get('end') in LIMITED and not any(x['kind'] == '무결성 결함' for x in findings)
    d.update(status='상한으로 중단' if limited else {True: '통과', False: '실패', None: '판정 못 함'}[ok], ended=time.strftime('%F %T'), findings=list(findings), **kw)
    d['limitCause'] = limit_cause(r, d, root) if limited else None
    d['verdictCd'] = 'LIMITED' if limited else 'PASSED' if ok else VERDICT[findings[0]['kind']] if findings else 'UNDECIDED'; _write(r, d, root)
    o = [f'# {r}: {d["status"]}', '', f'- 조건: {json.dumps(d["condition"], ensure_ascii=False)}', f'- 주문: {", ".join(d["orders"]) or "없음"}', '']
    for x in findings: o += [f'## {x["kind"]}', f'- 실패 지점: {x["where"]}', f'- 재현: {x["repro"]}', f'- 근거: {x.get("evidence", "-")}', '']
    open(os.path.join(path(r, root), 'report.md'), 'w', encoding='utf-8').write('\n'.join(o)); return d
if len(sys.argv) > 3 and __name__ == '__main__':   # ledger.py begin|finish <시험 번호> <JSON>
    x = json.loads(sys.argv[3]); print(json.dumps(begin(sys.argv[2], x) if sys.argv[1] == 'begin' else finish(sys.argv[2], x.pop('ok'), x.pop('findings', []), **x), ensure_ascii=False)); sys.exit()
if __name__ == '__main__':   # 자체 시험
    import tempfile; t = tempfile.mkdtemp(); c = dict(commit='x', model='fake', viewport='1280x800'); r = 'r01-P1-S05-1'
    assert begin(r, c, t)[0] == 'new'; step(r, '/bag', '누르기 Checkout', '주문하려고', 120, root=t)
    try: finish(r, False, [dict(kind='무결성 결함', where='취소 뒤', repro='S07')], t); raise SystemExit('근거 없는 결함이 통과됨')
    except AssertionError: pass
    finish(r, False, [dict(kind='경험 문제', where='/bag', repro='S05를 두 번')], t); assert begin(r, c, t)[0] == 'done'
    try: begin('r1-P9-S99', c, t); raise SystemExit('잘못된 번호가 통과됨')
    except ValueError: pass
    b = 'r01-P1-S06-1'; begin(b, c, t); k, d = begin(b, c, t); assert k == 'interrupted' and d['status'] == '판정 못 함' and begin(b, c, t)[0] == 'done'
    b = 'r01-P1-S07-1'; begin(b, c, t); d = finish(b, False, (), t, end='TOKEN_LIMIT', used=dict(steps=9, modelCalls=10, retries=1)); assert d['status'] == '상한으로 중단' and d['verdictCd'] == 'LIMITED' and d['limitCause']['cause'] == 'ENVIRONMENT' and d['used']['retries'] == 1
    print('장부 자체 시험 통과')
