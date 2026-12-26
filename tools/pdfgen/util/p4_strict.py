"""4차 정의서와 확정판 문서에 실제 DB와 같은 검사를 보인다 (27번 bb02fb880: V328, V329, V335).
data.py와 phase4*.py의 CHECK 문장은 고치지 않는다. next의 SQL 생성기(ddl/gen_next.py)가 그 문장을 찾는 열쇠로 쓰고, 만들 때 아래 두 규칙을 스스로 건다.
 1. 형식 검사의 끝 `$`는 끝 줄바꿈 앞도 끝으로 본다. DB에는 글자의 진짜 끝 `\\z`로 들어간다. 1차에 만든 검사(P1)는 `$` 그대로다(STB-137).
    선반 창고 표의 검사 여섯(V310~V313, 가지 s17-shelf23)의 DB 파일은 2026-12-26 현재 아직 `$`다. next에 합칠 때 같은 생성기로 다시 만들어야 이 문서와 같아진다.
 2. 돈을 다루는 표(MONEY)의 값 목록 검사는 뒤 빈칸도 막는다: 칸 NOT LIKE '% '. 행위자 유형 두 칸은 뺀다."""
import copy, re
P1 = {'SCM_WAREHOUSE', 'SCM_WAREHOUSE_LOCATION', 'CLM_CLAIM', 'CLM_CLAIM_ITEM', 'CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM_STATUS_HIST'}
MONEY = re.compile(r'(?:SCM_SETTLEMENT_\w+|SCM_SUPPLIER_PAYMENT|SCM_PURCHASE_LEDGER|CLM_POST_SALE_REFUND_DETAIL)$')
SPACE = "값 목록 칸은 모두 `칸 IN (…) AND 칸 NOT LIKE '% '` (뒤에 빈칸이 붙은 값도 막음. 행위자 유형 두 칸은 뺌, 27번 V322·V326~V328)"


def end(s): return re.sub(r"(?<!')\$'", lambda _: "\\z'", s)


def show(T):
    """보여 줄 사본을 만든다. 넘겨받은 T는 고치지 않는다"""
    R = []
    for t in T:
        t = copy.deepcopy(t)
        if t['t'] not in P1:
            t['check'] = [end(c) for c in t['check']]
            t['cols'] = [(g, [tuple(end(x) if isinstance(x, str) else x for x in c) for c in cs]) for g, cs in t['cols']]
        if MONEY.match(t['t']): t['check'] = list(t['check']) + [SPACE]
        R.append(t)
    return R
