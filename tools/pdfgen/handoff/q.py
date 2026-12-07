"""2026-12-07 통합 뒤 넘김 정리 질문 원문(orig_2026-12-07.md)을 질문별로 나눈다. 결정 기록 생성기에 붙여 넣을 때 쓴 도구."""
import re, os
P = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'orig_2026-12-07.md')
def load():
    s = open(P, encoding='utf-8').read()
    out = {}
    for m in re.finditer(r'^### 질문 (\d+)[ .][^\n]*\n(.*?)(?=^### |^---|^그룹 \d 답|^## \[|\Z)', s, re.S | re.M):
        out[int(m.group(1))] = m.group(0).strip()
    rc = s.index('**질문 1 재확인')
    out['R'] = s[rc:s.index('이 답(A/B/C)을 받으면', rc)].strip()
    return out
def split(q):
    """질문 원문 → (본문(표 앞), 선택지 [(기호, 방식, 장점, 단점)], 추천 기호, 추천 이유)"""
    body, opts, why, rec = [], [], '', ''
    intab, hdr = False, None
    for ln in q.split('\n')[1:]:
        if ln.startswith('|'):
            c = [x.strip() for x in ln.strip('|').split('|')]
            if set(''.join(c)) <= set('-: '): continue
            if c[0] == '안': intab = True; continue
            if intab: opts.append((c[0].strip('*'), c[1], c[2], c[3])); continue
            if hdr is None: hdr = c; continue
            body.append('- ' + '; '.join(f'{h} {v}' for h, v in zip(hdr, c)) + ';')  # 선택지가 아닌 표는 "열 이름 값;" 문장으로
            continue
        hdr = None
        m = re.match(r'\*\*추천 ([A-C])\.\*\* ?(.*)', ln)
        if m: rec, why = m.group(1), m.group(2); continue
        if not intab: body.append(ln)
        elif ln.strip() and not rec: body.append(ln)
    return '\n'.join(body).strip(), opts, rec, why
if __name__ == '__main__':
    d = load()
    for k in sorted(d, key=str):
        b, o, r, w = split(d[k]) if k != 'R' else split('x\n' + d[k])
        print(k, len(b), [x[0] for x in o], r, w[:40])
