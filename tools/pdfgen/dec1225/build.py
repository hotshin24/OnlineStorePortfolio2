#!/usr/bin/env python3
"""12-25에 답한 결정의 PDF (24번 세션). 원문 originals.json(collect.py가 모음)과 답 01_승인묶음.md를 이어 붙이기만 한다.
사용: python3 tools/pdfgen/dec1225/build.py <출력 폴더>   → 결정 하나당 HTML 하나와 names.txt(폴더/파일 이름)
      각 HTML을 util/wkpdf.swift portrait 12 10 → docs/pdf/결정/<폴더>/
회원, 상품, 주문, 결제, 명명규칙은 결정별 PDF 없이 기록 한 권이라 record(도메인)이 그 기록의 끝에 붙을 HTML을 준다.
원문을 줄이거나 고치지 않는다. 원문에 추천 이유가 없으면 없다고 두고 지어 넣지 않는다."""
import html, json, os, re, sys
H = os.path.dirname(os.path.abspath(__file__)); R = os.path.join(H, '..', '..', '..')
sys.path[:0] = [os.path.join(H, '..', d) for d in ('devlog', 'ledger')]
import study_pdf as sp
import answers_1225 as A

O = json.load(open(os.path.join(H, 'originals.json'), encoding='utf-8'))
DOM = {'AI': ('AI', 'AI결정'), 'IM': ('구현', '구현결정'), 'F': ('구현', '구현결정'), 'DC': ('배송', '배송결정'), 'IC': ('재고', '재고결정'), 'CL': ('클레임', '고객지원결정'), 'PM': ('마케팅', '마케팅전시결정'), 'WC': ('공급정산', '공급정산결정'),
       'AD': ('관리자', '운영기반결정'), 'SY': ('시스템', '운영기반결정'), 'CM': ('공통코드', '운영기반결정')}
RECORD = {'C': '회원', 'PC': '상품', 'OC': '주문', 'PYC': '결제', 'NS': '명명규칙'}
NOTE = {'CL-221': '처음에는 CL-219로 여쭈었다. 번호가 겹쳐 옮겼다.', 'CL-222': '처음에는 CL-220으로 여쭈었다. 번호가 겹쳐 옮겼다.', 'PM-199': '처음에는 PM-404로 여쭈었다. 번호가 겹쳐 옮겼다.', 'PM-207': '처음에는 PM-204로 여쭈고 답을 받았다. 임직원 할인율과 번호가 겹쳐 옮겼다.',
        'PYC-250': '추천이 둘로 갈렸다. 설계한 8번은 A, 여쭌 1번은 약관법을 대조한 뒤 B를 추천했다.'}
# 같은 번호로 다른 것을 물은 글이 섞이는 곳: 쓰지 않을 토막
SKIP = {('PM-204', 'shown'), ('PM-404', 'shown')}
OPEN = {'PYC-249': '모든 적립금을 현금으로 바꾸는 것은 법률과 회계 검토 전까지 확정이 아니다.', 'PYC-250': '1,000원 미만을 알리지 않는 기준은 확정이 아니다(별도 검토).', 'PYC-244': '구매 적립금을 탈퇴 때 없애는 정책은 법률 확인 전까지 확정이 아니다.',
        'C-340': '서류 30일, 승인 기록 10년, 열람 기록 3년은 법률 검토 전까지 확정이 아니다.', 'C-338': '증빙 30일과 열람 기록 10년은 법적 근거를 확인한 뒤 확정한다.', 'C-342': '5일은 파기 상한의 후보이고 확정이 아니다.', 'CL-228': '조건부 설계 승인. 법률 검토 전에는 켜지 않는다.', 'CL-229': '조건부 설계 승인. 법률 검토 전에는 켜지 않는다.'}
CSS = sp.CSS + '.pick{border:2px solid #2f6db3;background:#eef5fc;padding:6px 12px;margin:10px 0}.meta{color:#5b6878;font-size:9pt;margin:-6px 0 8px}.src{color:#5b6878;font-size:8.8pt}tr.on td{background:#dcebfa}.q{font-size:9.6pt}'


def prefix(k):
    """파일 이름의 앞말: 묶음 안의 도메인(지금 있는 파일 이름과 같게)"""
    d, f = DOM[k.split('-')[0]]; pol = next((g[2] + ' ' + g[3] for g in A.G if k in [x.partition('=')[0] for x in g[0].split()]), '')
    pick = {'CL': (('고객센터', '고객센터'), ('', '클레임')), 'PM': (('리뷰', '리뷰'), ('전시', '전시'), ('', '프로모션')), 'WC': (('생산', '생산소싱'), ('정산', '정산'), ('', '창고'))}.get(k.split('-')[0])
    return next(n for w, n in pick if w in pol) if pick else d


def answers():
    """번호 → [(때, 고른 안, 그때의 답 글)]. 다시 답한 것은 모두 남긴다"""
    t = open(os.path.join(R, 'docs/db/2-4차구현/01_승인묶음.md'), encoding='utf-8').read(); sec = {}
    for b in re.split(r'(?m)^(?=(?:#+ .*?|\*\*2026-)12-25 \d\d:\d\d|\*\*묶음 1은)', t):
        m = re.match(r'(?:#+ .*?|\*\*2026-)12-25 (\d\d:\d\d)', b)
        if m: sec.setdefault(m[1], []).append('\n'.join(l for l in b.split('\n') if l.startswith('>')))
    for m in re.finditer(r'(?m)^\| 2026-12-25 (\d\d:\d\d) \| ([^|]*) \| ([^|]*) \| (.*) \|$', t):   # 이른 답은 표의 한 줄로만 남아 있다
        if m[1] < '07:30': sec.setdefault({'06:35': '06:38'}.get(m[1], m[1]), []).append('> ' + ' / '.join(m.groups()[1:]))
    by = {x.partition('=')[0] for g in A.G for x in g[0].split()}; out = {}
    for w, k, p in A.answers(by): out.setdefault(k, []).append((w, p, max(sec.get(w, ['']), key=lambda s: (k in s, len(s)))))
    return out


def title(k, o):
    for w in ('shown', 'design', 'chat'):
        if w not in o or (k, w) in SKIP or (w == 'shown' and o[w][1].startswith('|') and 'design' in o): continue
        h = re.sub(r'[#*`]', '', o[w][1].split('\n')[0])
        if h.startswith('|'):
            c = sp.cells(o[w][1].split('\n')[2]); return re.sub(r'[*`]', '', c[1])
        h = re.sub(rf'^.*?{re.escape(k)}[.:)\s]*', '', h) if re.match(rf'^[\d.\s가-힣]*{re.escape(k)}', h.strip()) else re.sub(rf'\(?{re.escape(k)}( [ABC])?\)?', '', h)
        h = re.sub(r'\((질문 \d+|답 대기[^)]*|비교안|\d차|\d+번[^)]*|[^)]*2026-12-25|[A-Z]+-\d+[^)]*)\)|새 질문 ?', '', h); h = re.sub(r'^[\d.\s]+', '', h).strip(' .:?*')
        if len(h) > 3: return h
    return k


def paint(h, p):
    """고른 안의 줄을 파랗게"""
    g = re.search(r'[ABC]', p)
    return re.sub(rf'<tr>(?=<td class="[r]?">(?:<b>)?{g[0]}(?:</b>)?(?:\b|[ (<]))', '<tr class="on">', h) if g else h


def body(k, a):
    o, x = O[k], a[k]; ti = title(k, o); p = x[-1][1]; b = []
    b.append(f'<h1>{html.escape(k)}. {sp.inline(ti)}</h1><p class="meta">2026-12-25 {x[-1][0]} 사용자 답. 이 글은 결정의 기록이다. 만들었는지, 시험했는지는 뜻하지 않는다.</p>')
    b.append(f'<div class="pick"><p><b>고른 안: {html.escape(p)}</b></p>' + (f'<p>{html.escape(NOTE[k])}</p>' if k in NOTE else '') + (f'<p><b>아직 확정이 아닌 것:</b> {html.escape(OPEN[k])}</p>' if k in OPEN else '') + '</div>')
    if 'shown' in o and (k, 'shown') not in SKIP: b.append('<h2>사용자에게 여쭌 글</h2><div class="q">' + paint(sp.convert(re.sub(r'^#+ |^\*\*(.*)\*\*', r'\1', o['shown'][1], count=1)), p) + '</div>')
    if 'chat' in o and 'design' not in o: b.append('<h2>질문의 글</h2><div class="q">' + paint(sp.convert(o['chat'][1]), p) + '</div>')
    if 'design' in o: b.append(f'<h2>담당 세션이 쓴 자세한 글</h2><p class="src">자리: {html.escape(o["design"][0])}</p><div class="q">' + paint(sp.convert('\n'.join(o['design'][1].split('\n')[1:])), p) + '</div>')
    b.append('<h2>답의 원문</h2><p class="src">함께 답한 다른 질문의 조건도 들어 있다. 자리: docs/db/2-4차구현/01_승인묶음.md</p>')
    for w, p, q in x:
        q = '\n'.join(l for l in q.split('\n') if not re.search(r'홈서버|STB-118|API 키', l)) or '> (답의 원문을 옮긴 글이 없음)'
        b.append(f'<p><b>{w}: {html.escape(p)}</b></p><div class="q">' + sp.convert(q) + '</div>')
    return ti, '\n'.join(b)


def order(k): m = re.match(r'([A-Z]+)-(\d+)', k); return m[1], int(m[2])


def record(name):
    """기록 한 권의 끝에 붙을 글: 회원, 상품, 주문, 결제, 명명규칙"""
    a = answers(); ks = sorted((k for k in O if RECORD.get(k.split('-')[0]) == name and k in a), key=order)
    if not ks: return ''
    css = CSS; scope = re.sub(r'(^|\})([^{}@]+)\{', lambda m: m[1] + ','.join('.d25 ' + s.strip() for s in m[2].split(',')) + '{', css.replace('\n', ' '))
    return f'<style>{scope}</style><div class="d25" style="page-break-before:always"><h1>2026-12-25에 답한 결정 {len(ks)}개</h1><p>하루에 많은 질문에 답해, 이 부분은 질문의 원문과 답의 원문을 그대로 이어 붙였다. 앞부분과 모양이 다르다.</p>' + ''.join('<div>' + body(k, a)[1] + '</div>' for k in ks) + '</div>'


def main(out):
    os.makedirs(out, exist_ok=True); a = answers(); names, miss = [], []
    for k in sorted(O, key=order):
        if k.split('-')[0] in RECORD: continue
        if k not in a: miss.append(k); continue
        ti, h = body(k, a); d, f = DOM[k.split('-')[0]]
        n = f"{prefix(k)}결정_{k}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti)[:40]}"
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><meta charset="utf-8"><title>{html.escape(k)}</title><style>{CSS}</style>{h}</html>'); names.append(f'{f}/{n}')
    assert len(set(names)) == len(names); open(os.path.join(out, 'names.txt'), 'w', encoding='utf-8').write('\n'.join(names) + '\n')
    print('결정별', len(names), '답을 못 찾음', miss, {r: record(r).count('class="pick"') for r in RECORD.values()})


if __name__ == '__main__': main(sys.argv[1])
