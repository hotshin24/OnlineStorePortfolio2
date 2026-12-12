"""2026-12-10 운영 기반 넘김 받기 질문 원문(orig_2026-12-10.md)을 결정 기록 튜플 칸으로 나눈다.
배치(BT-46~BT-48)·관리자(AD-30~AD-31)·알림(NT-44~NT-48) 결정 기록이 읽는다. 시스템·공통코드는 각 orig 폴더의 md를 읽는다.
질문 안 선택지가 아닌 표는 "열 이름 값;" 문장으로 옮긴다(결정 기록 규칙)."""
import re, os
P = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'orig_2026-12-10.md')
_RX = r'^### ((?:SY|BT|CM|AD|NT|OC|IC|PYC|PC|PM|CL|DC|C)-\d+)\.? ([^\n]+)\n(.*?)(?=^### |^---|^## |^그룹 \d 답을|^답을 받으면|\Z)'
_S = open(P, encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    _RX, _S, re.S | re.M)}
_i = _S.index('**전체 질문 목록**')
LIST = _S[_i:_S.index('---', _i)].strip()
CONTEXT = ('경위: 2026-12-09~10 wyffashion 계정. 고객센터 마무리 커밋(`6915c91`) 뒤 사용자 "다음 작업 제안 (구현 제외)" → 제안 A(넘김 받기 1: 전시·리뷰·고객센터가 운영 기반(시스템·배치·알림·공통코드·관리자)에 넘긴 줄) "a" → '
           '질문 17개 3개 그룹, 답 그룹 1 "a, a, a, a, a, a", 그룹 2 "a, a, a, a, a, a", 그룹 3 "a, a, a, a, a" (2026-12-10), 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-10.md`.\n\n')
def _split(body):
    why, opts, rec, rs = [], [], '', ''
    hdr, intab = None, False
    lines = body.split('\n')
    k = 0
    while k < len(lines):
        ln = lines[k]
        if ln.startswith('|'):
            c = [x.strip() for x in ln.strip().strip('|').split(' | ')]
            if set(''.join(c)) <= set('-: |'): k += 1; continue
            if c[0] in ('안', '기호'): intab = True; k += 1; continue
            if intab: assert len(c) == 4, ln; opts.append((c[0].strip('*'), c[1], c[2], c[3])); k += 1; continue
            if hdr is None: hdr = c; k += 1; continue
            why.append('- ' + '; '.join(f'{h} {v}' for h, v in zip(hdr, c)) + ';'); k += 1; continue
        hdr = None
        m = re.match(r'\*\*추천 ([A-C])[.:]\*\* ?(.*)', ln) or re.match(r'\*\*추천은 ([A-C])입니다\.\*\* ?(.*)', ln)  # 통계 넘김 받기(orig_2026-12-10e.md) 형식
        if m:
            rec = m.group(1); rs = '\n'.join([m.group(2)] + lines[k + 1:]).strip(); break
        if intab:
            intab = False
        why.append(ln); k += 1
    _u = lambda t: t.replace('**', '')  # 굵은 글씨 표시는 기록에 옮기지 않음 (기록 형식에 굵은 글씨 없음)
    return _u('\n'.join(why).strip()), [tuple(_u(x) for x in o) for o in opts], rec, _u(rs)
def make(path, context):
    """다른 원문 파일(예: orig_2026-12-10b.md)을 읽는 entry 함수를 만든다. 넘김 받기 2-1(OC-351~OC-357, IC-523~IC-524, PYC-209~PYC-211)이 쓴다."""
    s = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), path), encoding='utf-8').read().replace('<br>', ' ')  # 표 안 줄바꿈은 공백 (넘김 받기 2-2)
    secs = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(_RX, s, re.S | re.M)}
    i = s.index('**전체 질문 목록**') if '**전체 질문 목록**' in s else s.index('## 질문 목록') if '## 질문 목록' in s else s.index('**질문 목록**')  # 2-2 원문은 "## 질문 목록", 통계 넘김 받기는 "**질문 목록**"
    lst = s[i:s.index('---', i)].strip()
    return lambda no, target, sel, ans, ref, first=None: _entry(secs, lst, context, no, target, sel, ans, ref, first)
def entry(no, target, sel, ans, ref, first=None):
    return _entry(SECS, LIST, CONTEXT, no, target, sel, ans, ref, first)
def _entry(SECS, LIST, CONTEXT, no, target, sel, ans, ref, first=None):
    """first: 그룹 첫 결정이면 경위와 질문 목록을 붙임, 아니면 첫 결정 번호를 가리키는 문장"""
    ti, body = SECS[no]
    w, opts, rec, rs = _split(body)
    pre = (CONTEXT + '[질문 목록 원문]\n' + LIST + '\n\n[질문 원문]\n') if first is None else f'경위·질문 목록은 {first} 경위.\n\n[질문 원문]\n'
    assert opts and rec, no
    return (no, ti, target, pre + w, opts, rec, rs, sel, ans + (', 추천안' if sel == rec else ''), ref)
