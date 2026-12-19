"""2026-12-19 회원 계정 대신 처리 질문(orig_2026-12-19-mreq.md). 구현 결정 IM-882~IM-885는 impl/decision.txt에 있고,
관리자 메뉴를 바꾸는 IM-882만 관리자 AD-55로도 남긴다 (choineiu24 계정)."""
import os, re
T = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'orig_2026-12-19-mreq.md'), encoding='utf-8').read()
def entry(no, im, target, sel, ref):
    m = re.search(rf'### {im}\. (.*?)\n(.*?)(?=\n### IM-|\n`a, a, a, b`)', T, re.S); c = lambda s: s.replace('**', '').strip()
    opts = [tuple(c(x) for x in r) for r in re.findall(r'^\| ([A-C]) \| (.*?) \| (.*?) \| (.*?) \|$', m[2], re.M)]
    r = re.search(r'\*\*추천: ([A-C])\.\*\* (.*)', m[2]); assert len(opts) >= 2 and r
    why = (f'경위: 2026-12-19 choineiu24 계정의 구현 결정 {im}과 같은 질문이다(경위·질문 목록은 구현 결정 IM-882, 원문 `tools/pdfgen/handoff/orig_2026-12-19-mreq.md`). 관리자 메뉴를 바꾸는 부분이라 이 번호로도 남긴다.\n\n'
           + c(re.search(r'\*\*무엇을 정하나:\*\* .*', m[2])[0]) + '\n\n' + c(re.search(r'\*\*예시:\*\* .*', m[2])[0]))
    return (no, m[1].strip(), target, why, opts, r[1], c(r[2]), sel, '"a, a, a, b" (IM-882~IM-885), 추천안', ref)
