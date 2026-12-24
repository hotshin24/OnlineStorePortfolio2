"""상품평 핵심 6개의 최종 칸 표를 초안_리뷰.md에서 뽑는다 (승인 전 준비 문서). 고칠 것은 FIX에만 적는다.
사용법: python3 docs/db/3차재설계/도구/review_first.py  -> 상품평먼저열기_칸표.md"""
import re, pathlib
D = pathlib.Path(__file__).resolve().parent.parent
t = (D / '초안_리뷰.md').read_text()
SYS = [('CREATED_BY_TYPE_CD', '생성 행위자 유형 코드', 'VARCHAR(20)', 'N', '', 'CK (유형 목록)'), ('CREATED_BY', '생성 행위자', 'VARCHAR(100)', 'N', '', ''),
       ('CREATED_AT', '생성 일시', 'DATETIME(6)', 'N', 'CURRENT_TIMESTAMP(6)', ''), ('UPDATED_BY_TYPE_CD', '수정 행위자 유형 코드', 'VARCHAR(20)', 'Y', '', 'CK (유형 목록)'),
       ('UPDATED_BY', '수정 행위자', 'VARCHAR(100)', 'Y', '', ''), ('UPDATED_AT', '수정 일시', 'DATETIME(6)', 'Y', '', '')]
ORDER = ['PRM_REVIEW', 'PRM_REVIEW_WRITER_SNAPSHOT', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_MEDIA', 'PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL']
# (테이블, 칸): (제약, 먼저 열 때 다른 점). None이면 초안 제약 그대로
FIX = {
 ('PRM_REVIEW', 'CURRENT_REVIEW_MODERATION_ID'): (None, '순환 FK는 여섯 표를 모두 만든 뒤 마지막 문장으로 건다'),
 ('PRM_REVIEW', 'DETAIL_RATING_JSON'): (None, 'IM-1353의 답에 따름. 받지 않으면 비움'),
 ('PRM_REVIEW', 'OPEN_REPORT_CNT'): (None, 'PM-422 A·PM-424 A(확정). PM-410이 A면 뜻을 "처리 전 글 신고를 낸 회원 수"로'),
 ('PRM_REVIEW', 'CONTENT_PURGE_DUE_AT'): ('CK 작성자 삭제면 필수, 작성자 삭제와 파기 중일 때만 허용, IX', '원본은 작성자 삭제일 때만 허용해, 글을 비운 리뷰를 파기 중으로 바꿀 수 없었음 (17번이 모형으로 찾음)'),
 ('PRM_REVIEW', 'REVIEW_GROUP_STYLE_ID'): (None, '목록 인덱스 3개가 이 칸으로 시작해 단독 인덱스는 두지 않음'),
 ('PRM_REVIEW', 'BEST_SELECTED_AT'): (None, '늘 비움. 적립금을 열 때 함께 씀 (IM-1402 A 확정)'),
 ('PRM_REVIEW', 'BEST_SELECTED_BY_ADMIN_USER_ID'): (None, '위와 같음'),
 ('PRM_REVIEW', 'COMPENSATION_TYPE_CD'): (None, '처음에는 "대가 없음"만 들어감. 임직원 할인과 적립이 아직 없음'),
 ('PRM_REVIEW_WRITER_SNAPSHOT', 'SOURCE_CLAIM_ITEM_ID'): (None, '교환이 아직 없어 늘 비움'),
 ('PRM_REVIEW_WRITER_SNAPSHOT', 'BODY_CONSENT_ID'): (None, 'PM-417의 답에 따름. A면 늘 비움'),
 ('PRM_REVIEW_MODERATION', 'MODERATION_TRIGGER_CD'): (None, '"제재"는 회원 자격 표가 생긴 뒤 쓰임'),
 ('PRM_REVIEW_MODERATION', 'MODERATION_STATUS_CD'): ('CK 진행 중·재게시·삭제 확정·작성자 삭제로 종료·다른 제한으로 대체, CK 이의가 있으면 결과를 적어야 재게시나 삭제 확정', '숨긴 본인이 심사 없이 끝내지 못하게 함 (AD-56 A의 조건 2, 17번이 찾음)'),
 ('PRM_REVIEW_MODERATION', 'HIDDEN_REASON_CN'): ('CK 기타이거나 권리침해 임시조치면 필수', 'PM-416 A일 때. 요청받은 날과 방법을 적음. 신청인의 이름과 연락처는 적지 않음'),
 ('PRM_REVIEW_MODERATION', 'RIGHTS_REQUEST_INQUIRY_ID'): ('제약 없음 (IX만)', '**늘 비움.** 문의 표를 만들 때 FK와 "진행 중이면 필수" CHECK를 더함'),
 ('PRM_REVIEW_MEDIA', 'MEDIA_KIND_CD'): (None, 'PM-418 A면 처음에는 사진만 받음'),
 ('PRM_REVIEW_REPORT', 'REVIEW_ID'): ('FK → `PRM_REVIEW`, UK', ''),
 ('PRM_REVIEW_REPORT', 'REPORTER_MEMBER_ID'): ('FK → `MBR_MEMBER`, UK', ''),
}
PII = [('PII_RETENTION_REASON_CD', '개인정보 보유 사유 코드', 'VARCHAR(40)', 'Y', '', 'CK (보유 사유 목록)'), ('PII_RETENTION_BASE_DT', '개인정보 보유 기산 일자', 'DATE', 'Y', '', ''),
       ('PII_RETENTION_END_DT', '개인정보 파기 예정 일자', 'DATE', 'Y', '', 'IX'), ('PII_PURGED_AT', '개인정보 파기 일시', 'DATETIME(6)', 'Y', '', '')]
DEL = [('DELETED_BY_TYPE_CD', '삭제 행위자 유형 코드', 'VARCHAR(20)', 'Y', '', 'CK (유형 목록)'), ('DELETED_BY', '삭제 행위자', 'VARCHAR(100)', 'Y', '', ''), ('DELETED_AT', '삭제 일시', 'DATETIME(6)', 'Y', '', '')]

def tables(t, order, fix, extra=None):
    """초안에서 표마다 최종 칸을 뽑는다. extra: {표: 시스템 컬럼 앞뒤로 더할 공통 칸 이름 'PII' | 'DEL'}. 초안 머리표의 전체 칸 수와 다르면 멈춘다."""
    out, used, total = [], set(), 0
    for name in order:
        m = re.search(r'\n## \d+\. `' + name + r'` (.+?) —.*?\n(.*?)(?=\n## |\Z)', t, re.S); assert m, name
        ko, body = m[1], m[2]
        rows = [[c.strip() for c in l.strip().strip('|').split('|')] for l in body.split('\n') if re.match(r'\| \d+ \|', l)]
        keys = body[body.index('키·제약·인덱스') + len('키·제약·인덱스'):].strip()
        x = (extra or {}).get(name); com = (PII if x == 'PII' else []) + SYS + (DEL if x == 'DEL' else [])
        n = len(rows) + len(com); total += n
        assert re.search(r'\| `' + name + r'` \|.*\*\*' + str(n) + r'\*\* \|', t), (name, n)
        out.append(f'\n## `{name}` {ko} ({n}칸: 업무 {len(rows)}, 공통 {len(com)})\n\n| # | 물리명 | 논리명 | 타입 | NULL | 기본값 | 제약 | 먼저 열 때 다른 점 |\n|--:|---|---|---|---|---|---|---|')
        for r in rows:
            no, grp, phy, lo, ty, nu, df, ck = r[:8]; c = phy.strip('`'); k, note = ck, ''
            if (name, c) in fix:
                used.add((name, c)); nk, note = fix[name, c]; k = ck if nk is None else nk
            out.append(f'| {no} | {phy} | {lo} | {ty} | {nu} | {df} | {k} | {note} |')
        for i, s in enumerate(com): out.append(f'| {len(rows)+i+1} | `{s[0]}` | {s[1]} | {s[2]} | {s[3]} | {s[4]} | {s[5]} | |')
        out.append('\n' + keys)
    assert used == set(fix), set(fix) - used
    return out, total

if __name__ == '__main__':
    out, total = tables(t, ORDER, FIX)
    assert 'POINT_LEDGER' not in '\n'.join(out) and 'REVIEW_REWARD' not in '\n'.join(out)
    B = '''
## PM-409를 B로 답할 때: `PRM_REVIEW_HELPFUL` 리뷰 도움돼요 (8칸, 예외)

| # | 물리명 | 논리명 | 타입 | NULL | 제약 |
|--:|---|---|---|---|---|
| 1 | `REVIEW_ID` | 리뷰 식별 번호 | BIGINT | N | PK, FK → `PRM_REVIEW` |
| 2 | `MEMBER_ID` | 회원 식별 번호 | BIGINT | N | PK, FK → `MBR_MEMBER` |
| 3~8 | 시스템 컬럼 6개 | | | | 위와 같음 |

- PK (`REVIEW_ID`, `MEMBER_ID`), IX (`MEMBER_ID`).
- 누르면 행을 넣고 취소하면 지운다. **리뷰의 `HELPFUL_CNT`는 같은 트랜잭션에서 고친다**(PM-128 A 그대로). 그래서 리뷰 행을 먼저 잠근다.
- 1분마다 수를 모으는 배치와 조작을 가려내는 배치가 필요 없다. 나머지 다섯 표는 한 칸도 바뀌지 않는다.
- 나중에 A로 바꾸면 칸 12개를 더하고, 그때까지 취소한 기록은 되살릴 수 없다.
'''
    head = f'''# 상품평을 먼저 열 때의 최종 칸 표 (9번 세션, 승인 전)

**확정이 아니다.** `도구/review_first.py`가 `초안_리뷰.md`에서 뽑는다. 묶음 1(PM-407, PM-409, PM-410, PM-412)의 답이 모두 A이고 새 질문(PM-413~PM-421)도 추천대로일 때의 모양이다. 설명은 `상품평먼저열기_준비.md`에 있다.

여섯 표 {total}칸이다. PM-409가 B면 {total-12}칸이다. 답이 오면 이 표대로 설계 원본(`tools/pdfgen/rvw/data.py`)을 고친다.
'''
    (D / '상품평먼저열기_칸표.md').write_text(head + '\n'.join(out) + '\n' + B)
    print('칸', total)
