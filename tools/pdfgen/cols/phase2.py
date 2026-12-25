# 회원 2차 확정 2개 (C-312 A~C-315 A, 2026-12-24 확정, 2026-12-25 반영): 임직원 연간 할인 한도 27, 회원 제재 36. data.py 끝에서 실행한다.
# 원문은 docs/db/2차재설계/확정설계_회원.md. 컬럼 그룹 순서는 order.py의 COL_GROUPS와 같다. SQL은 `python3 tools/pdfgen/util/p2_sql.py cols`가 ddl/next/sql_cols.py로 옮긴다.
P2_SQL, P2_COUNT, P2_GROUPS = {}, {}, {}
_BY2 = {t['t']: t for t in T}
def _p2(tn, n, basis, groups, check, idx, desc=None):
    t = _BY2[tn]; old = {c[0]: c for c in t['cols']}; used = set(); cols = []
    for g, cs in groups:
        ns = []
        for c in cs:
            if isinstance(c, str): c = old[c]
            elif isinstance(c, dict):
                c = dict(c); o = old[c.pop('n')]; k = dict(zip(('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc'), o)); assert set(c) <= set(k); k.update(c); c = tuple(k.values())
            cols.append(c); used.add(c[0]); ns.append(c[0])
        P2_GROUPS.setdefault(tn, []).append((g, ns))
    assert set(old) <= used, set(old) - used
    assert len(cols) + 6 == n, (tn, len(cols) + 6, n); P2_COUNT[tn] = n
    t['cols'] = cols; t['basis'] += ', ' + basis
    if desc: t['desc'] = desc
    for k, rows in (('ck', check), ('ix', idx)):
        t['check' if k == 'ck' else 'idx'] = [s for s, _ in rows]
        for s, x in rows: assert (tn, k, s) not in P2_SQL; P2_SQL[tn, k, s] = x
def _ck2(tn, n, s, e): return (s, [('CK', f'CK_{tn}_{n}', e)])
def _ix2(tn, n, cols, s='', uk=False): k = 'UK' if uk else 'IX'; return (f'{k} `{k}_{tn}_{n}` ({cols}){" " + s if s else ""}', [(k, f'{k}_{tn}_{n}', cols)])
def _app2(s): return (s, [('APP', s), ('BATCH', s)])
def _am2(p, ko, en, desc='', null='N', d='0', ck='CK (>= 0)'): return (p, ko, en, 'DECIMAL(15,0)', null, d if null == 'N' else '', ck, desc)
def _ts2(p, ko, en, desc='', null='Y', ck=''): return (p, ko, en, TS, null, '', ck, desc)
def _cd2(p, ko, en, desc='', null='N', n=30, ck='CK (값 목록)', d=''): return (p, ko, en, f'VARCHAR({n})', null, d, ck, desc)
def _tx2(p, ko, en, n, desc='', null='Y', ck=''): return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)
def _ad2(p, ko, en, desc='', ck=''): return (p, ko, en, ID, 'Y', '', 'FK → `SYS_ADMIN_USER`' + (', ' + ck if ck else ''), desc)
_RV2 = ('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (>= 0)', '관리자 화면 수정 충돌 검사.')

X = 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'
_p2(X, 27, 'C-312 A, C-313 A', [
 ('식별·상태', ['EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID', 'MEMBER_ID', 'DISCOUNT_YEAR_VAL', _cd2('LIMIT_STATUS_CD', '한도 상태 코드', 'Limit Status Code', '사용 가능, 자격 종료, 병합됨, 마감. 사용 가능일 때만 새 할인을 예약한다. 환불은 어느 상태든 받는다 (C-312 A).', n=20), _ts2('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', null='N')]),
 ('한도', [_am2('BASE_DISCOUNT_LIMIT_AMT', '기준 한도 금액', 'Base Discount Limit Amount', '그해 정책값의 사본. 정책이 바뀌어도 남는다.', d=''), _am2('ADJUSTED_LIMIT_AMT', '한도 조정 금액 (증감)', 'Adjusted Limit Amount', '개인별 증액은 양수, 감액은 음수.', ck=''),
         {'n': 'ANNUAL_DISCOUNT_LIMIT_AMT', 'desc': '적용 한도 = 기준 + 조정 (CK). 주문 때 비교하는 값이다.'}]),
 ('사용', [_am2('RESERVED_DISCOUNT_AMT', '결제 대기 예약 금액', 'Reserved Discount Amount', '결제 전 주문이 잡은 금액 (C-313 A).'), {'n': 'USED_DISCOUNT_AMT', 'cons': 'CK (>= 0)', 'desc': '결제가 끝난 금액. 취소·반품은 언제나 주문한 해의 행에서 뺀다 (클레임 CL-21 A).'},
         _am2('MERGED_USED_DISCOUNT_AMT', '병합으로 넘어온 사용 금액', 'Merged Used Discount Amount', '병합한 계정이 쓴 금액. 이미 쓴 금액이라 한도를 넘을 수 있어 한도 CHECK에 넣지 않는다.'), _am2('RESTORED_DISCOUNT_AMT', '되돌린 금액 누계', 'Restored Discount Amount', '취소·반품으로 돌려준 금액. 대사 근거.')]),
 ('병합·시점', [('MERGED_INTO_DISCOUNT_LIMIT_ID', '합쳐진 한도 식별 번호', 'Merged Into Discount Limit Identifier', ID, 'Y', '', 'FK → `MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT` (자기 참조), CK (테이블 수준)', '병합된 행이 남는 행을 가리킨다. 옛 주문을 환불할 때 두 행을 함께 줄인다.'),
         _ts2('LIMIT_GRANTED_AT', '한도 부여 일시', 'Limit Granted At', '연도 중간에 임직원이 된 때.', 'N'), _ts2('LAST_USED_AT', '마지막 사용 일시', 'Last Used At')]),
 ('조정', [_cd2('LIMIT_ADJUST_REASON_CD', '한도 조정 사유 코드', 'Limit Adjustment Reason Code', '개인 증액, 개인 감액, 입력 정정, 기타. 조정 금액이 0이 아니면 필수 (CK).', 'Y', ck='CK (값 목록), CK (테이블 수준)'), _tx2('LIMIT_ADJUST_REASON_CN', '한도 조정 상세 사유', 'Limit Adjustment Reason Content', 334), _ad2('LIMIT_ADJUSTED_BY_ADMIN_USER_ID', '한도 조정 관리자 식별 번호', 'Limit Adjusted By Administrator Identifier', ck='CK (테이블 수준)'), _ts2('LIMIT_ADJUSTED_AT', '한도 조정 일시', 'Limit Adjusted At', ck='CK (테이블 수준)')]),
 ('대사·버전', [_ts2('LAST_RECONCILED_AT', '마지막 대사 일시', 'Last Reconciled At', '주문 합계와 맞춘 때.'), _RV2])],
 [_ck2(X, 'LIMIT_SUM', '적용 한도 = 기준 한도 + 조정 금액', 'ANNUAL_DISCOUNT_LIMIT_AMT = BASE_DISCOUNT_LIMIT_AMT + ADJUSTED_LIMIT_AMT'),
  _ck2(X, 'USED_WITHIN_LIMIT', '예약 + 사용 ≤ 적용 한도. 병합으로 넘어온 사용 금액은 넣지 않음', 'RESERVED_DISCOUNT_AMT + USED_DISCOUNT_AMT <= ANNUAL_DISCOUNT_LIMIT_AMT'),
  _ck2(X, 'MERGED', '병합됨 상태 ⇔ 합쳐진 한도 ID. 자기 행을 가리키지 않는 것은 앱 검사', "(LIMIT_STATUS_CD = 'MERGED') = (MERGED_INTO_DISCOUNT_LIMIT_ID IS NOT NULL)"),
  _ck2(X, 'ADJUSTMENT', '조정 사유·관리자·일시는 함께 NULL이거나 함께 NOT NULL. 조정 금액이 0이 아니면 필수', '(LIMIT_ADJUST_REASON_CD IS NULL) = (LIMIT_ADJUSTED_BY_ADMIN_USER_ID IS NULL) AND (LIMIT_ADJUST_REASON_CD IS NULL) = (LIMIT_ADJUSTED_AT IS NULL) AND (ADJUSTED_LIMIT_AMT = 0 OR LIMIT_ADJUST_REASON_CD IS NOT NULL)')],
 [_ix2(X, 'MEMBER_YEAR', 'MEMBER_ID, DISCOUNT_YEAR_VAL', '(회원마다 한 해에 1행)', True), _ix2(X, 'MERGED_INTO', 'MERGED_INTO_DISCOUNT_LIMIT_ID', '(FK)'), _ix2(X, 'ADJUSTED_BY', 'LIMIT_ADJUSTED_BY_ADMIN_USER_ID', '(FK)'),
  _app2('예약 + 사용 금액 = 그 한도를 쓴 주문의 임직원 할인 합계에서 취소·반품을 뺀 값')],
 '임직원 한 명의 한 해 할인 한도와 쓴 금액 (11-4 C, C-312 A). 남은 한도 = 적용 한도 − 예약 − 사용 − 병합으로 넘어온 금액이고 0보다 작으면 새 할인을 막는다. 예: 기준 100만 원, 조정 +20만 원, 예약 10만 원, 사용 70만 원이면 40만 원이 남는다.')

X = 'MBR_SANCTION'
_p2(X, 39, 'C-314 A, C-315 A, C-325 A', [
 ('식별·상태', ['SANCTION_ID', 'MEMBER_ID', 'RESTRICTION_TYPE_CD', _cd2('SANCTION_SOURCE_CD', '제재 경로 코드', 'Sanction Source Code', '관리자, 자동 규칙. AI 값은 두지 않는다 (C-314 A).', n=20), 'SANCTION_REASON_CD',
         _cd2('SANCTION_STATUS_CD', '제재 상태 코드', 'Sanction Status Code', '승인 대기, 적용, 반려, 조기 해제, 종료. 유효한 제재는 상태가 적용이고 지금이 기간 안인 것이다.', n=20), _ts2('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', null='N')]),
 ('기간·설명', ['SANCTION_START_AT', {'n': 'SANCTION_END_AT', 'cons': 'CK (테이블 수준)', 'desc': 'NULL이면 무기한. 이 시각은 제재에 들지 않는다.'}, _tx2('CUSTOMER_NOTICE_CN', '회원에게 보이는 사유', 'Customer Notice Content', 334, '적용되면 필수 (앱 검사). 내부 메모와 나눈다. 탈퇴 확정 때 NULL로 바꾼다.'), 'SANCTION_MEMO_DESC']),
 ('근거', [_cd2('EVIDENCE_TARGET_TYPE_CD', '근거 대상 유형 코드', 'Evidence Target Type Code', '주문, 결제, 클레임, 리뷰, 문의.', 'Y', ck='CK (값 목록), CK (테이블 수준)'), ('EVIDENCE_TARGET_ID', '근거 대상 식별 번호', 'Evidence Target Identifier', ID, 'Y', '', 'CK (테이블 수준)', '값 참조 (FK 없음).'),
         ('EVIDENCE_JSON', '판정 근거 값', 'Evidence JSON', 'JSON', 'Y', '', 'CK (테이블 수준)', '규칙 이름, 기준값, 당시 값. 자동이면 필수 (CK). 개인정보를 적지 않는다.'), _tx2('AUTO_RULE_KEY_VAL', '자동 제재 중복 방지 키', 'Automatic Rule Key Value', 100, '자동이면 필수, 아니면 NULL (CK). 예: `PAYMENT_FAIL:1001:7003`.', ck='CK (테이블 수준)'),
         ('PREVIOUS_SANCTION_ID', '이전 제재 식별 번호', 'Previous Sanction Identifier', ID, 'Y', '', 'FK → `MBR_SANCTION` (자기 참조)', '연장하거나 바꾸면 새 행이 이전 행을 가리킨다. 만들 때만 넣는다 (C-315 A).')]),
 ('요청·승인', [_ad2('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', '관리자 경로면 필수 (CK).', 'CK (테이블 수준)'), _ad2('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '요청자와 다른 사람 (CK). 적용 상태의 전체 정지와 무기한은 필수 (CK).', 'CK (테이블 수준)'), _ts2('APPROVED_AT', '승인 일시', 'Approved At', ck='CK (테이블 수준)'), _ts2('NOTICE_SENT_AT', '회원 통지 일시', 'Notice Sent At')]),
 ('이의제기', [('APPEAL_INQUIRY_ID', '이의제기 문의 식별 번호', 'Appeal Inquiry Identifier', ID, 'Y', '', '', '값 참조. 문의가 3차라 그때까지 비운다.'), _ts2('APPEALED_AT', '이의제기 일시', 'Appealed At'), _cd2('APPEAL_RESULT_CD', '이의제기 결과 코드', 'Appeal Result Code', '유지, 변경, 해제.', 'Y', 20, 'CK (값 목록), CK (테이블 수준)'), _ts2('APPEAL_DECIDED_AT', '이의제기 결정 일시', 'Appeal Decided At', ck='CK (테이블 수준)')]),
 ('해제 요청·승인 (지금 기다리는 요청)', [_ad2('RELEASE_REQUESTED_BY_ADMIN_USER_ID', '해제 요청 관리자 식별 번호', 'Release Requested By Administrator Identifier', '중대한 제재(전체 정지, 무기한)의 해제나 기간 단축을 요청한 관리자. 거절되면 비우고, 지난 요청과 거절은 상태 이력에 남긴다 (C-325 A).', 'CK (테이블 수준)'), _ts2('RELEASE_REQUESTED_AT', '해제 요청 일시', 'Release Requested At', ck='CK (테이블 수준)'), _ad2('RELEASE_APPROVED_BY_ADMIN_USER_ID', '해제 승인 관리자 식별 번호', 'Release Approved By Administrator Identifier', '요청자와 다른 사람 (CK). 승인 일시는 해제 일시와 같다.', 'CK (테이블 수준)')]),
 ('조기 해제·버전', ['RELEASED_AT', 'RELEASED_BY_TYPE_CD', 'RELEASED_BY', _cd2('RELEASE_REASON_CD', '제재 조기 해제 사유 코드', 'Sanction Early Release Reason Code', '오판, 이의 수용, 본인 해결, 다른 제재로 교체 [값은 제안].', 'Y', ck='CK (값 목록), CK (테이블 수준)'), {'n': 'RELEASE_REASON_DESC', 'ko': '제재 조기 해제 상세 사유'}, _RV2])],
 [_ck2(X, 'PERIOD', '종료 예정 일시는 시작보다 뒤 (NULL이면 통과)', 'SANCTION_END_AT IS NULL OR SANCTION_END_AT > SANCTION_START_AT'),
  _ck2(X, 'EVIDENCE_TARGET', '근거 대상 유형과 ID는 함께 NULL이거나 함께 NOT NULL', '(EVIDENCE_TARGET_TYPE_CD IS NULL) = (EVIDENCE_TARGET_ID IS NULL)'),
  _ck2(X, 'SOURCE', '자동 ⇔ 중복 방지 키. 자동이면 판정 근거 필수, 관리자면 요청 관리자 필수', "(SANCTION_SOURCE_CD = 'AUTO') = (AUTO_RULE_KEY_VAL IS NOT NULL) AND (SANCTION_SOURCE_CD <> 'AUTO' OR EVIDENCE_JSON IS NOT NULL) AND (SANCTION_SOURCE_CD <> 'ADMIN' OR REQUESTED_BY_ADMIN_USER_ID IS NOT NULL)"),
  _ck2(X, 'APPROVAL', '승인 관리자와 승인 일시는 짝. 요청자와 승인자는 다른 사람', '(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR REQUESTED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)'),
  _ck2(X, 'APPROVER_REQUIRED', '적용 상태이고 전체 정지이거나 무기한이면 승인 관리자 필수 (C-315 A)', "SANCTION_STATUS_CD <> 'ACTIVE' OR (RESTRICTION_TYPE_CD <> 'ACCOUNT_SUSPENSION' AND SANCTION_END_AT IS NOT NULL) OR APPROVED_BY_ADMIN_USER_ID IS NOT NULL"),
  _ck2(X, 'APPEAL', '이의제기 결과와 결정 일시는 짝', '(APPEAL_RESULT_CD IS NULL) = (APPEAL_DECIDED_AT IS NULL)'),
  _ck2(X, 'RELEASE', '해제 일시·행위자 유형·행위자·사유 코드는 함께 NULL이거나 함께 NOT NULL', '(RELEASED_AT IS NULL) = (RELEASED_BY_TYPE_CD IS NULL) AND (RELEASED_AT IS NULL) = (RELEASED_BY IS NULL) AND (RELEASED_AT IS NULL) = (RELEASE_REASON_CD IS NULL)'),
  _ck2(X, 'RELEASED_STATUS', '조기 해제 상태 ⇔ 해제 일시. 기간이 끝난 종료는 해제 칸을 비움', "(SANCTION_STATUS_CD = 'RELEASED') = (RELEASED_AT IS NOT NULL)"),
  _ck2(X, 'RELEASE_REQUEST', '해제 요청 관리자와 요청 일시는 짝. 승인 관리자가 있으면 요청자가 있고 서로 다르며 해제 일시도 있음 (C-325 A)', '(RELEASE_REQUESTED_BY_ADMIN_USER_ID IS NULL) = (RELEASE_REQUESTED_AT IS NULL) AND (RELEASE_APPROVED_BY_ADMIN_USER_ID IS NULL OR (RELEASE_REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND RELEASE_APPROVED_BY_ADMIN_USER_ID <> RELEASE_REQUESTED_BY_ADMIN_USER_ID AND RELEASED_AT IS NOT NULL))'),
  _ck2(X, 'RELEASE_APPROVER_REQUIRED', '중대한 제재(전체 정지, 무기한)가 조기 해제되었으면 해제 승인 관리자 필수 (AD-58 고친 A, C-325 A)', "SANCTION_STATUS_CD <> 'RELEASED' OR (RESTRICTION_TYPE_CD <> 'ACCOUNT_SUSPENSION' AND SANCTION_END_AT IS NOT NULL) OR RELEASE_APPROVED_BY_ADMIN_USER_ID IS NOT NULL")],
 [_ix2(X, 'AUTO_RULE_KEY_VAL', 'AUTO_RULE_KEY_VAL', '(같은 일로 두 번 제한하지 않음)', True), _ix2(X, 'PREVIOUS_SANCTION_ID', 'PREVIOUS_SANCTION_ID', '(한 제재를 잇는 제재는 하나)', True), _ix2(X, 'MEMBER_ID_SANCTION_END_AT', 'MEMBER_ID, SANCTION_END_AT'), _ix2(X, 'SANCTION_END_AT', 'SANCTION_END_AT', '(종료 배치)'),
  _ix2(X, 'EVIDENCE_TARGET', 'EVIDENCE_TARGET_TYPE_CD, EVIDENCE_TARGET_ID', '(값 참조)'), _ix2(X, 'REQUESTED_BY_ADMIN_USER_ID', 'REQUESTED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'APPROVED_BY_ADMIN_USER_ID', 'APPROVED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'RELEASE_REQUESTED_BY', 'RELEASE_REQUESTED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'RELEASE_APPROVED_BY', 'RELEASE_APPROVED_BY_ADMIN_USER_ID', '(FK)'),
  _app2('회원 자격·실적의 제한 Y/N은 유효한 제재로 다시 계산한 값과 같다')],
 '회원 기능 제한이나 전체 정지 1건 = 1행 (12-1 C, C-314 A). 기간이나 유형을 바꾸면 고치지 않고 새 행을 만들어 이전 행을 가리킨다. 예: 반품 남용으로 주문 제한 30일을 요청하고 다른 관리자가 승인.')

CODES.update({'LIMIT_STATUS_CD': [('AVAILABLE', '사용 가능', 'Available', '', 1), ('ELIGIBILITY_ENDED', '자격 종료', 'Eligibility Ended', '새 할인만 막는다', 2), ('MERGED', '병합됨', 'Merged', '남는 행을 가리킨다', 3), ('CLOSED', '마감', 'Closed', '지난해 행. 환불만 받는다', 4)],
 'LIMIT_ADJUST_REASON_CD': [('INDIVIDUAL_INCREASE', '개인 증액', 'Individual Increase', '', 1), ('INDIVIDUAL_DECREASE', '개인 감액', 'Individual Decrease', '', 2), ('INPUT_CORRECTION', '입력 정정', 'Input Correction', '', 3), ('OTHER', '기타', 'Other', '', 4)],
 'SANCTION_SOURCE_CD': [('ADMIN', '관리자', 'Administrator', '', 1), ('AUTO', '자동 규칙', 'Automatic Rule', '정해진 숫자 비교만', 2)],
 'SANCTION_STATUS_CD': [('PENDING', '승인 대기', 'Pending', '', 1), ('ACTIVE', '적용', 'Active', '', 2), ('REJECTED', '반려', 'Rejected', '', 3), ('RELEASED', '조기 해제', 'Released', '', 4), ('ENDED', '종료', 'Ended', '기간이 끝남', 5)],
 'EVIDENCE_TARGET_TYPE_CD': [('ORDER', '주문', 'Order', '', 1), ('PAYMENT', '결제', 'Payment', '', 2), ('CLAIM', '클레임', 'Claim', '', 3), ('REVIEW', '리뷰', 'Review', '', 4), ('INQUIRY', '문의', 'Inquiry', '', 5)],
 'APPEAL_RESULT_CD': [('UPHELD', '유지', 'Upheld', '', 1), ('CHANGED', '변경', 'Changed', '새 제재로 바꿈', 2), ('RELEASED', '해제', 'Released', '', 3)],
 'RELEASE_REASON_CD': [('MISJUDGMENT', '오판', 'Misjudgment', '', 1), ('APPEAL_ACCEPTED', '이의 수용', 'Appeal Accepted', '', 2), ('RESOLVED_BY_MEMBER', '본인 해결', 'Resolved By Member', '', 3), ('REPLACED', '다른 제재로 교체', 'Replaced', '기간이나 유형 변경', 4)]})
