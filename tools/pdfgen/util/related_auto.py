# 코드 값별 관련 정보 렌더 (주문·결제·배송 정의서 공용, 2026-12-05 사용자 지시
# "회원 컬럼정의서 보면 코드 값에 관련 정보가 깔끔하게 정리되어 있잖아. 재고와 상품 도메인 제외하고 나머지 도메인도 똑같이 정리해줘.", 방식 A)
# 내용은 도메인마다 손으로 적은 <도메인>/related.py의 REL이다 (회원 cols/related.py와 같은 방식).
#   키: (테이블, 코드 컬럼), 값: {코드 값: [항목, ...]}
#   항목 안 {COLUMN}은 같은 테이블 컬럼, {TABLE.COLUMN}은 다른 테이블 컬럼이고, 렌더 때 정의서 번호가 붙는다.
import re

PH = re.compile(r'\{(?:([A-Z][A-Z0-9_]*)\.)?([A-Z][A-Z0-9_]*)\}')

CSS = ('\n.rel { margin-top:4px; border:1px solid #c5d6ea; border-left:4px solid #3d6fa8; background:#fff; border-radius:2px; padding:3px 6px 3px 7px; }'
       '\n.rel .rh { font-size:7.4pt; font-weight:700; color:#3d6fa8; letter-spacing:0.5px; margin-bottom:1px; }'
       '\n.rel ul { margin:0; padding-left:12px; } .rel li { margin:0; font-size:7.8pt; color:#333; }')


def check(rel, num, codes, by_table=None):
    """num: {(테이블, 컬럼): 'i-k'}. 없는 테이블·컬럼·코드 값이 있으면 멈춘다."""
    bad = []
    for (tb, col), d in rel.items():
        if (tb, col) not in num: bad.append(('code column', tb, col)); continue
        known = {v[0] for v in (by_table or {}).get((tb, col), codes.get(col, []))}  # by_table: 같은 이름 칸인데 값 목록이 다른 곳
        for code, xs in d.items():
            if code not in known: bad.append(('code', tb, col, code))
            for x in xs:
                for t2, c2 in PH.findall(x):
                    if ((t2 or tb), c2) not in num: bad.append(('col', tb, col, code, t2 or tb, c2))
    assert not bad, bad


def items(rel, num, tb, col, code):
    def fmt(m):
        t2, c2 = m.group(1) or tb, m.group(2)
        return f'`{c2}` ({num[(t2, c2)]})' if t2 == tb else f'`{t2}.{c2}` ({num[(t2, c2)]})'
    return [PH.sub(fmt, x) for x in rel.get((tb, col), {}).get(code, [])]


def box(il, xs):
    if not xs: return ''
    return '<div class="rel"><div class="rh">관련 정보</div><ul>' + ''.join(f'<li>{il(x)}</li>' for x in xs) + '</ul></div>'
