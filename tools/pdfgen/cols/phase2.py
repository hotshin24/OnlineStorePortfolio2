# 회원 2차 확정 2개 (C-312 A~C-315 A, 2026-12-24 확정, 2026-12-25 반영): 임직원 연간 할인 한도 27, 회원 제재 36. data.py 끝에서 실행한다.
# 원문은 docs/db/2차재설계/확정설계_회원.md. 컬럼 그룹 순서는 order.py의 COL_GROUPS와 같다. SQL은 `python3 tools/pdfgen/util/p2_sql.py cols`가 ddl/next/sql_cols.py로 옮긴다.
P2_SQL, P2_COUNT, P2_GROUPS = {}, {}, {}
_BY2 = {t['t']: t for t in T}
def _p2(tn, n, basis, groups, check, idx, desc=None):
    t = _BY2[tn]; old = {c[0]: c for c in t['cols']}; used = set(); cols = []
    for g, cs in groups:
        ns = []
        for c in cs:
            if isinstance(c, str): c = old[c]; used.add(c[0])
            elif isinstance(c, dict):
                c = dict(c); used.add(c['n']); o = old[c.pop('n')]; k = dict(zip(('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc'), o)); assert set(c) <= set(k); k.update(c); c = tuple(k.values())
            cols.append(c); ns.append(c[0])
        P2_GROUPS.setdefault(tn, []).append((g, ns))
    assert set(old) <= used, set(old) - used
    assert len(cols) + (10 if t.get('pii') else 6) == n, (tn, len(cols), n); P2_COUNT[tn] = n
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

# ================================================================ 회원 4개 (C-318 A, C-320 A, C-321 A, C-322 A, C-327 A, C-328 조건부 A, 이름·값 NS-125 A)
_n2 = lambda p, ko, en, desc='': (p, ko, en, 'INT', 'N', '0', 'CK (>= 0)', desc)
X = 'MBR_ACCOUNT_MERGE_HIST'
_p2(X, 40, 'C-318 A, C-338 A, C-327 A, NS-125 A', [
 ('식별·상태', ['ACCOUNT_MERGE_HIST_ID', {'n': 'SOURCE_MEMBER_ID', 'cons': 'FK → `MBR_MEMBER`, 함수 UK'}, {'n': 'TARGET_MEMBER_ID', 'cons': 'FK → `MBR_MEMBER`, CK (테이블 수준)'},
   _tx2('MERGE_REQUEST_KEY_VAL', '병합 요청 중복 방지 키', 'Merge Request Idempotency Key', 64, '화면이 한 번 만들어 보내는 값. 두 번 눌러도 병합은 한 번이다.', 'N', 'UK'),
   _cd2('MERGE_STATUS_CD', '병합 상태 코드', 'Merge Status Code', '신청, 처리 중, 완료, 실패, 취소. 바뀐 때는 범용 상태 이력에도 남긴다.', n=20, ck='CK (값 목록), CK (테이블 수준)', d="'REQUESTED'")]),
 ('확인·요청·승인', [_cd2('MERGE_REQUEST_PATH_CD', '병합 신청 경로 코드', 'Merge Request Path Code', '회원, 관리자. 관리자 경로는 요청한 사람과 승인한 사람이 달라야 한다. 병합의 완료는 관리자 경로만 된다 (C-337 B).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
   _cd2('ACCOUNT_VERIFICATION_METHOD_CD', '흡수 계정 확인 방법 코드', 'Source Account Verification Method Code', '없어지는 계정이 신청자의 것임을 확인한 방법. 이름과 연락처가 같다는 것만으로는 병합하지 않는다.'),
   _ts2('IDENTITY_VERIFIED_AT', '본인인증 완료 일시', 'Identity Verified At', '확인한 때만 적는다. 이름과 CI는 여기에 적지 않는다.', 'N'),
   _ts2('SOURCE_ACCOUNT_VERIFIED_AT', '없어지는 계정 확인 일시', 'Source Account Verified At', '두 계정을 모두 확인했는지 본다. 바로 앞 칸은 남는 계정의 본인인증이다. 완료면 필수 (CK, C-338 A).', ck='CK (테이블 수준)'),
   _cd2('EVIDENCE_TYPE_CD', '증빙 종류 코드', 'Evidence Type Code', '무엇을 보고 두 계정이 같은 사람의 것이라 했는지. 주민등록번호 뒷자리를 가리지 않은 서류는 받지 않는다 (C-338 A).', 'Y', ck='CK (값 목록), CK (테이블 수준)'),
   _tx2('EVIDENCE_FILE_URL', '증빙 파일 경로', 'Evidence File URL', 500, '비공개 저장소의 무작위 파일 이름. 파일은 암호화해 둔다. 지우면 비운다 (CK).', ck='CK (테이블 수준)'),
   ('EVIDENCE_FILE_HASH', '증빙 파일 해시', 'Evidence File Hash', 'BINARY(32)', 'Y', '', 'CK (테이블 수준)', '암호화하기 전 내용의 SHA-256. 요청 때 본 파일과 승인 때 본 파일이 같은지 본다. 파일을 지워도 남긴다.'),
   _ts2('EVIDENCE_FILE_DELETED_AT', '증빙 파일 삭제 일시', 'Evidence File Deleted At', '기한 안에 지웠는지 본다.', ck='CK (테이블 수준)'),
   _cd2('MERGE_REASON_CD', '병합 사유 코드', 'Merge Reason Code', '중복 가입, 회원 이관, 기타.'), {'n': 'MERGE_REASON_DESC', 'p': 'MERGE_REASON_CN', 'ko': '병합 상세 사유', 'en': 'Merge Reason Content', 'cons': 'CK (테이블 수준)', 'desc': '관리자 경로이면 완료하기 전에 적는다 (CK).'},
   _ts2('REQUESTED_AT', '병합 신청 일시', 'Requested At', null='N'), _ad2('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', ck='CK (테이블 수준)'),
   _ad2('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '되돌릴 수 없는 처리라 다른 관리자가 확인한다.', 'CK (테이블 수준)')]),
 ('결과', [{'n': 'MERGED_AT', 'null': 'Y', 'dflt': '', 'cons': 'CK (테이블 수준)', 'desc': '완료일 때만 있다 (CK).'}, _cd2('FAILURE_REASON_CD', '병합 실패 사유 코드', 'Merge Failure Reason Code', '고객에게 보이는 안내의 기준. 실패일 때만 있다 (CK).', 'Y', ck='CK (값 목록), CK (테이블 수준)')]),
 ('옮긴 수와 금액', ['MOVED_POINT_AMT', 'MOVED_DEPOSIT_AMT', 'MOVED_COUPON_CNT', _n2('REVOKED_COUPON_CNT', '한도 초과로 회수한 쿠폰 수', 'Revoked Coupon Count', '두 계정이 같은 쿠폰을 가져 1인 한도를 넘은 만큼.'), 'MOVED_ORDER_CNT', _n2('MOVED_CLAIM_CNT', '옮긴 클레임 수', 'Moved Claim Count'), 'MOVED_REVIEW_CNT',
   _n2('MOVED_INQUIRY_CNT', '옮긴 문의 수', 'Moved Inquiry Count'), _am2('MERGED_EMPLOYEE_DISCOUNT_AMT', '합친 임직원 할인 사용액', 'Merged Employee Discount Amount', '남는 회원의 한도를 넘을 수 있다. 그 근거다 (C-313 A).'),
   ('MERGE_RESULT_JSON', '항목별 처리 수', 'Merge Result', 'JSON', 'Y', '', '', '주소록, 위시리스트, 로그인 수단처럼 작은 항목의 수와, 병합 전에 보여 준 제한의 번호와 끝나는 때. 이름, 연락처, 주소는 넣지 않는다 (앱 검사).')]),
 ('외부 정리·통지·버전', [_cd2('EXTERNAL_CLEANUP_STATUS_CD', '외부 정리 상태 코드', 'External Cleanup Status Code', '빌링키 해지와 소셜 토큰 폐기. 병합은 끝났어도 외부 정리는 남을 수 있다.', n=20, ck='CK (값 목록), CK (테이블 수준)', d="'NOT_REQUIRED'"), _ts2('EXTERNAL_CLEANUP_COMPLETED_AT', '외부 정리 완료 일시', 'External Cleanup Completed At', ck='CK (테이블 수준)'),
   _ts2('NOTICE_SENT_AT', '병합 결과 통지 일시', 'Notice Sent At', '본인 모르게 합쳐졌을 때 알 수 있게 한다.'), _RV2])],
 [_ck2(X, 'TARGET_MEMBER_ID', '흡수되는 회원과 남는 회원은 다름', 'SOURCE_MEMBER_ID <> TARGET_MEMBER_ID'),
  _ck2(X, 'REQUEST_PATH', '관리자 경로 ⇔ 요청 관리자. 회원 경로면 승인 관리자 없음', "(MERGE_REQUEST_PATH_CD = 'ADMIN') = (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL) AND (MERGE_REQUEST_PATH_CD <> 'MEMBER' OR APPROVED_BY_ADMIN_USER_ID IS NULL)"),
  _ck2(X, 'APPROVAL', '승인 관리자는 요청 관리자와 다름. 완료했으면 관리자 경로이고, 승인 관리자와 상세 사유가 있고, 확인 방법이 로그인만은 아님 (C-337 B)', "(APPROVED_BY_ADMIN_USER_ID IS NULL OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)) AND (MERGE_STATUS_CD <> 'COMPLETED' OR (MERGE_REQUEST_PATH_CD = 'ADMIN' AND ACCOUNT_VERIFICATION_METHOD_CD <> 'LOGIN' AND "
   "APPROVED_BY_ADMIN_USER_ID IS NOT NULL AND MERGE_REASON_CN IS NOT NULL))"),
  _ck2(X, 'EVIDENCE', '증빙 종류와 해시는 함께 있거나 함께 비어 있음. 해시가 있으면 파일 경로와 삭제 일시 가운데 정확히 하나가 있음 (C-338 A)', "(EVIDENCE_TYPE_CD IS NULL) = (EVIDENCE_FILE_HASH IS NULL) AND (EVIDENCE_FILE_URL IS NOT NULL) + (EVIDENCE_FILE_DELETED_AT IS NOT NULL) = (EVIDENCE_FILE_HASH IS NOT NULL)"),
  _ck2(X, 'COMPLETED_EVIDENCE', '완료면 증빙 해시와 없어지는 계정 확인 일시가 있음 (C-338 A)', "MERGE_STATUS_CD <> 'COMPLETED' OR (EVIDENCE_FILE_HASH IS NOT NULL AND SOURCE_ACCOUNT_VERIFIED_AT IS NOT NULL)"),
  _ck2(X, 'MERGED_AT', '완료 ⇔ 완료 일시', "(MERGE_STATUS_CD = 'COMPLETED') = (MERGED_AT IS NOT NULL)"),
  _ck2(X, 'FAILURE_REASON', '실패 ⇔ 실패 사유', "(MERGE_STATUS_CD = 'FAILED') = (FAILURE_REASON_CD IS NOT NULL)"),
  _ck2(X, 'EXTERNAL_CLEANUP', '외부 정리 완료 ⇔ 그 일시', "(EXTERNAL_CLEANUP_STATUS_CD = 'COMPLETED') = (EXTERNAL_CLEANUP_COMPLETED_AT IS NOT NULL)")],
 [_ix2(X, 'MERGE_REQUEST_KEY_VAL', 'MERGE_REQUEST_KEY_VAL', uk=True), _ix2(X, 'ACTIVE_SOURCE', "(CASE WHEN MERGE_STATUS_CD IN ('IN_PROGRESS', 'COMPLETED') THEN SOURCE_MEMBER_ID END)", '(한 계정은 한 번만 흡수된다)', True),
  _ix2(X, 'SOURCE_MEMBER_ID', 'SOURCE_MEMBER_ID', '(FK)'), _ix2(X, 'TARGET_MEMBER_ID', 'TARGET_MEMBER_ID', '(FK)'), _ix2(X, 'REQUESTED_BY_ADMIN_USER_ID', 'REQUESTED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'APPROVED_BY_ADMIN_USER_ID', 'APPROVED_BY_ADMIN_USER_ID', '(FK)'),
  _app2('결제가 진행 중이거나, 승인을 기다리는 제재나 해제 요청이 있거나, 끝나지 않은 예치금 출금이 있거나, 전체 정지된 계정이면 병합하지 않는다 (C-317 A, C-327 A)')],
 '계정 병합 1건 = 1행. 신청부터 완료나 실패까지 남긴다 (C-318 A). 관리자가 대신 하는 병합은 두 사람이 확인한다. 제재 행은 남는 회원으로 옮기되 기간과 기능은 그대로 둔다 (C-327 A). 예: 카카오와 이메일로 두 번 가입한 회원이 적립금 3,000원과 주문 2건을 남는 계정으로 모음.')

X = 'MBR_PROFILE_IMAGE'
_p2(X, 40, 'C-320 A, C-328 조건부 A, NS-125 A', [
 ('식별', ['PROFILE_IMAGE_ID', 'MEMBER_ID', _cd2('IMAGE_SOURCE_CD', '이미지 출처 코드', 'Image Source Code', '직접 올림, 소셜에서 받음.', n=20)]),
 ('파일', [{'n': 'IMAGE_URL', 'null': 'Y', 'cons': 'CK (테이블 수준)', 'desc': '파일을 지우면 NULL (CK). 반려, 차단, 교체된 사진은 공개 저장소에서 바로 내린다.'}, _tx2('THUMBNAIL_URL', '작은 이미지 저장소 경로', 'Thumbnail URL', 1000, '파일을 지우면 NULL.', ck='CK (테이블 수준)'),
   _tx2('MIME_TYPE_VAL', '파일 형식', 'MIME Type', 100, '파일 이름이 아니라 내용으로 확인한 형식. JPEG, PNG, WebP만 받는다 (CK).', 'N', 'CK (테이블 수준)'), {'n': 'IMAGE_FILE_SIZE_VAL', 'p': 'FILE_SIZE_BYTE_VAL', 'ko': '파일 크기 (바이트)', 'en': 'File Size in Bytes'},
   {'n': 'IMAGE_WIDTH_VAL', 'p': 'WIDTH_PIXEL_VAL', 'ko': '가로 픽셀', 'en': 'Width in Pixels', 'cons': 'CK (테이블 수준)'}, {'n': 'IMAGE_HEIGHT_VAL', 'p': 'HEIGHT_PIXEL_VAL', 'ko': '세로 픽셀', 'en': 'Height in Pixels', 'cons': 'CK (테이블 수준)'},
   ('FILE_SHA256_HASH', '파일 해시', 'File SHA-256 Hash', 'BINARY(32)', 'N', '', 'IX', '반려한 사진을 다시 올리는지 확인한다.'), _ts2('METADATA_REMOVED_AT', '촬영 정보 제거 일시', 'Metadata Removed At', '사진 속 위치 정보가 드러나지 않게 지운 때. 없으면 승인할 수 없다 (CK).', ck='CK (테이블 수준)'),
   _cd2('FILE_SCAN_RESULT_CD', '파일 검사 결과 코드', 'File Scan Result Code', '대기, 통과, 악성, 검사 실패. 통과가 아니면 승인할 수 없다 (CK).', n=20, ck='CK (값 목록), CK (테이블 수준)', d="'PENDING'"), _ts2('FILE_SCANNED_AT', '파일 검사 일시', 'File Scanned At', ck='CK (테이블 수준)')]),
 ('심사', [{'n': 'INSPECTION_STATUS_CD', 'cons': 'CK (값 목록), CK (테이블 수준)', 'desc': '대기, 승인, 반려, 차단. 차단은 승인된 뒤 신고 등으로 막은 것이다.'}, _ts2('STATUS_CHANGED_AT', '심사 상태 변경 일시', 'Status Changed At', null='N'),
   {'n': 'INSPECTOR_ADMIN_USER_ID', 'p': 'INSPECTED_BY_ADMIN_USER_ID', 'ko': '심사 관리자 식별 번호', 'en': 'Inspected By Administrator Identifier', 'cons': 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)'}, {'n': 'INSPECTED_AT', 'cons': 'CK (테이블 수준)'},
   _cd2('INSPECTION_REJECTION_REASON_CD', '반려 사유 코드', 'Inspection Rejection Reason Code', '회원에게 보이는 안내의 기준. 반려일 때만 있다 (CK).', 'Y', ck='CK (값 목록), CK (테이블 수준)'), {'n': 'INSPECTION_REJECTION_REASON_DESC', 'p': 'INSPECTION_REJECTION_REASON_CN', 'ko': '반려 상세 사유', 'en': 'Inspection Rejection Reason Content'}]),
 ('노출·차단', [{'n': 'CURRENT_YN', 'cons': 'CK (Y/N), 함수 UK, CK (테이블 수준)', 'desc': '회원당 Y는 1개 (함수 UK). 승인된 사진만 Y가 된다 (CK).'}, _ts2('DISPLAY_STARTED_AT', '노출 시작 일시', 'Display Started At', ck='CK (테이블 수준)'), _ts2('DISPLAY_ENDED_AT', '노출 종료 일시', 'Display Ended At', ck='CK (테이블 수준)'),
   _cd2('BLOCK_REASON_CD', '차단 사유 코드', 'Block Reason Code', '차단일 때만 있다 (CK).', 'Y', ck='CK (값 목록), CK (테이블 수준)'), _ad2('BLOCKED_BY_ADMIN_USER_ID', '차단 관리자 식별 번호', 'Blocked By Administrator Identifier'), _ts2('BLOCKED_AT', '차단 일시', 'Blocked At', ck='CK (테이블 수준)'), _ts2('RESULT_NOTICE_SENT_AT', '심사 결과 통지 일시', 'Result Notice Sent At')]),
 ('파일 삭제·버전', [_ts2('FILE_DELETION_DUE_AT', '파일 삭제 예정 일시', 'File Deletion Due At', '반려, 차단, 교체한 때 + 30일. 탈퇴하면 기다리지 않고 지운다.', ck='IX'), _ts2('FILE_DELETED_AT', '파일 삭제 완료 일시', 'File Deleted At', '실제로 지운 때. 있으면 경로 2개는 NULL (CK).', ck='CK (테이블 수준)'), _n2('FILE_DELETION_RETRY_CNT', '파일 삭제 재시도 횟수', 'File Deletion Retry Count'), _RV2]),
 ('이의제기', [('APPEAL_INQUIRY_ID', '이의제기 문의 식별 번호', 'Appeal Inquiry Identifier', ID, 'Y', '', '', '값 참조. 이의 글과 답은 고객센터 문의에 있다.'), _ts2('APPEALED_AT', '이의제기 일시', 'Appealed At', '처리 기한과 최대 보존 기간이 정해질 때까지 이의 받기는 꺼 둔다 (C-330).', ck='CK (테이블 수준)'),
   _cd2('APPEAL_RESULT_CD', '이의제기 결과 코드', 'Appeal Result Code', '유지, 받아들임 둘만 쓴다 (CK).', 'Y', 20, 'CK (테이블 수준)'), _ts2('APPEAL_DECIDED_AT', '이의제기 결정 일시', 'Appeal Decided At', ck='CK (테이블 수준)')])],
 [_ck2(X, 'MIME_TYPE_VAL', '파일 형식은 JPEG, PNG, WebP', "MIME_TYPE_VAL IN ('image/jpeg', 'image/png', 'image/webp')"),
  _ck2(X, 'PIXEL', '가로와 세로 픽셀은 1 이상 (NULL이면 통과)', '(WIDTH_PIXEL_VAL IS NULL OR WIDTH_PIXEL_VAL >= 1) AND (HEIGHT_PIXEL_VAL IS NULL OR HEIGHT_PIXEL_VAL >= 1)'),
  _ck2(X, 'FILE_SCAN', '검사 대기 ⇔ 검사 일시 없음', "(FILE_SCAN_RESULT_CD = 'PENDING') = (FILE_SCANNED_AT IS NULL)"),
  _ck2(X, 'APPROVED', '승인이면 촬영 정보를 지웠고 파일 검사를 통과함', "INSPECTION_STATUS_CD <> 'APPROVED' OR (METADATA_REMOVED_AT IS NOT NULL AND FILE_SCAN_RESULT_CD = 'PASSED')"),
  _ck2(X, 'INSPECTION', '심사 관리자와 심사 일시는 짝. 승인이나 반려이면 필수', "(INSPECTED_BY_ADMIN_USER_ID IS NULL) = (INSPECTED_AT IS NULL) AND (INSPECTION_STATUS_CD NOT IN ('APPROVED', 'REJECTED') OR INSPECTED_AT IS NOT NULL)"),
  _ck2(X, 'REJECTION', '반려 ⇔ 반려 사유', "(INSPECTION_STATUS_CD = 'REJECTED') = (INSPECTION_REJECTION_REASON_CD IS NOT NULL)"),
  _ck2(X, 'BLOCK', '차단 ⇔ 차단 사유, 차단 사유와 차단 일시는 짝', "(INSPECTION_STATUS_CD = 'BLOCKED') = (BLOCK_REASON_CD IS NOT NULL) AND (BLOCK_REASON_CD IS NULL) = (BLOCKED_AT IS NULL)"),
  _ck2(X, 'CURRENT', '보이는 사진은 승인된 사진', "CURRENT_YN <> 'Y' OR INSPECTION_STATUS_CD = 'APPROVED'"),
  _ck2(X, 'DISPLAY', '노출 종료는 노출 시작 뒤', 'DISPLAY_ENDED_AT IS NULL OR (DISPLAY_STARTED_AT IS NOT NULL AND DISPLAY_ENDED_AT >= DISPLAY_STARTED_AT)'),
  _ck2(X, 'FILE_DELETED', '파일을 지웠으면 경로 2개 NULL, 지우지 않았으면 저장소 경로가 있음. 지운 사진은 보이는 사진이 아님', "(FILE_DELETED_AT IS NULL AND IMAGE_URL IS NOT NULL) OR (FILE_DELETED_AT IS NOT NULL AND IMAGE_URL IS NULL AND THUMBNAIL_URL IS NULL AND CURRENT_YN = 'N')"),
  _ck2(X, 'APPEAL', '이의는 반려나 차단 사유가 있을 때만. 받아들여 상태를 바꾸면 사유가 비므로 그때는 결과가 받아들임. 결과와 결정 일시는 짝이고 이의 뒤', "(APPEALED_AT IS NULL OR INSPECTION_REJECTION_REASON_CD IS NOT NULL OR BLOCK_REASON_CD IS NOT NULL OR (APPEAL_RESULT_CD IS NOT NULL AND APPEAL_RESULT_CD = 'RELEASED')) AND (APPEAL_RESULT_CD IS NULL) = (APPEAL_DECIDED_AT IS NULL) AND (APPEAL_DECIDED_AT IS NULL OR (APPEALED_AT IS NOT NULL AND APPEAL_DECIDED_AT >= APPEALED_AT))"),
  _ck2(X, 'APPEAL_RESULT_CD', '이의제기 결과는 유지, 받아들임 (NULL이면 통과)', "APPEAL_RESULT_CD IS NULL OR APPEAL_RESULT_CD IN ('UPHELD', 'RELEASED')")],
 [_ix2(X, 'CURRENT_MEMBER', "(CASE WHEN CURRENT_YN = 'Y' THEN MEMBER_ID END)", '(회원당 보이는 사진 하나)', True), _ix2(X, 'MEMBER_ID_FILE_SHA256_HASH', 'MEMBER_ID, FILE_SHA256_HASH', '(FK, 같은 사진을 다시 올림)'), _ix2(X, 'INSPECTION_STATUS_CD_STATUS_CHANGED_AT', 'INSPECTION_STATUS_CD, STATUS_CHANGED_AT', '(심사 대기 목록)'),
  _ix2(X, 'FILE_DELETION_DUE_AT', 'FILE_DELETION_DUE_AT', '(삭제 배치)'), _ix2(X, 'INSPECTED_BY_ADMIN_USER_ID', 'INSPECTED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'BLOCKED_BY_ADMIN_USER_ID', 'BLOCKED_BY_ADMIN_USER_ID', '(FK)')],
 '회원 프로필 사진 1장 = 1행. 파일 검사, 심사, 노출, 차단, 삭제까지 남긴다 (37-3 C, C-320 A). 교체하면 새 행을 만들고 이전 행은 보이지 않게 바꾼다. 예: 회원 1이 새 사진을 올리면 심사 대기로 들어가고, 승인될 때 이전 사진이 내려가 30일 뒤 지워진다.')

X = 'MBR_LEGAL_GUARDIAN_CONSENT'
_p2(X, 26, 'C-321 A, NS-125 A', [
 ('식별', ['LEGAL_GUARDIAN_CONSENT_ID', 'MEMBER_ID', ('PREVIOUS_LEGAL_GUARDIAN_CONSENT_ID', '이전 동의 식별 번호', 'Previous Legal Guardian Consent Identifier', ID, 'Y', '', 'FK → `MBR_LEGAL_GUARDIAN_CONSENT` (자기 참조), UK', '한도를 바꾸려고 다시 동의했을 때 앞 동의를 가리킨다. 만들 때만 채운다 (C-95).')]),
 ('법정대리인', ['LEGAL_GUARDIAN_RELATION_CD', 'LEGAL_GUARDIAN_NM', 'LEGAL_GUARDIAN_CI_HASH', _tx2('IDENTITY_TRANSACTION_NO', '본인인증 업체 거래번호', 'Identity Verification Transaction Number', 100, '인증 로그는 12개월 뒤 지워지므로 업체에 확인할 값을 여기에 남긴다.', 'N'), _ts2('IDENTITY_VERIFIED_AT', '법정대리인 본인인증 일시', 'Identity Verified At', '동의한 때보다 늦을 수 없다 (CK).', 'N', 'CK (테이블 수준)')]),
 ('동의 내용', [{'n': 'MONTHLY_PURCHASE_LIMIT_AMT', 'cons': 'CK (테이블 수준)'}, 'TERMS_VER']),
 ('동의 기간', ['CONSENTED_AT', 'CONSENT_ENDED_AT', 'CONSENT_END_REASON_CD', _cd2('CONSENT_END_REQUEST_PATH_CD', '동의 종료 요청 경로 코드', 'Consent End Request Path Code', '본인인증, 고객센터, 자동.', 'Y', ck='CK (값 목록), CK (테이블 수준)'), _ad2('CONSENT_ENDED_BY_ADMIN_USER_ID', '동의 종료 처리 관리자 식별 번호', 'Consent Ended By Administrator Identifier', '전화로 받은 철회를 처리한 관리자.', 'CK (테이블 수준)')]),
 ('증빙', ['REQUEST_IP'])],
 [_ck2(X, 'CONSENT_END', '종료 일시, 종료 사유, 종료 경로는 셋 다 있거나 셋 다 비움', '(CONSENT_ENDED_AT IS NULL) = (CONSENT_END_REASON_CD IS NULL) AND (CONSENT_ENDED_AT IS NULL) = (CONSENT_END_REQUEST_PATH_CD IS NULL)'),
  _ck2(X, 'CONSENT_END_ADMIN', '고객센터 경로 ⇔ 처리 관리자', "(CONSENT_END_REQUEST_PATH_CD IS NOT NULL AND CONSENT_END_REQUEST_PATH_CD = 'CUSTOMER_SERVICE') = (CONSENT_ENDED_BY_ADMIN_USER_ID IS NOT NULL)"),
  _ck2(X, 'IDENTITY_VERIFIED_AT', '본인인증은 동의 이전이거나 같은 때', 'IDENTITY_VERIFIED_AT <= CONSENTED_AT'),
  _ck2(X, 'MONTHLY_PURCHASE_LIMIT_AMT', '월 구매 한도는 NULL이거나 0보다 큼 (C-95)', 'MONTHLY_PURCHASE_LIMIT_AMT IS NULL OR MONTHLY_PURCHASE_LIMIT_AMT > 0')],
 [_ix2(X, 'MEMBER_ID', '(CASE WHEN CONSENT_ENDED_AT IS NULL THEN MEMBER_ID END)', '(회원마다 유효한 동의 하나)', True), _ix2(X, 'PREVIOUS_LEGAL_GUARDIAN_CONSENT_ID', 'PREVIOUS_LEGAL_GUARDIAN_CONSENT_ID', '(한 동의를 잇는 동의는 하나)', True),
  _ix2(X, 'MEMBER_ID', 'MEMBER_ID', '(FK)'), _ix2(X, 'CONSENT_ENDED_BY_ADMIN_USER_ID', 'CONSENT_ENDED_BY_ADMIN_USER_ID', '(FK)'),
  _app2('철회하면 결제하지 않은 주문은 만료시킨다. 승인 요청이 이미 나간 주문은 결과를 기다린다 (C-321 A)')])

X = 'MBR_MEMBER_ELIGIBILITY'
_QA = ['QUALIFICATION_APPLICATION_TYPE_CD', 'QUALIFICATION_APPROVAL_STATUS_CD', 'QUALIFICATION_APPLIED_AT']
_p2(X, 38, 'C-322 A, C-314 A, NS-125 A', [
 ('식별', ['MEMBER_ID']),
 ('임직원·특수 자격', ['EMPLOYEE_YN', 'EMPLOYEE_VERIFIED_AT', 'EMPLOYEE_COMPANY_EMAIL_HASH', 'EMPLOYEE_REVERIFICATION_DUE_DT', *_QA, 'INFLUENCER_SNS_CHANNEL_CD', 'INFLUENCER_SNS_ACCOUNT_URL', 'INFLUENCER_FOLLOWER_CNT',
   {'n': 'QUALIFICATION_APPROVER_ADMIN_USER_ID', 'p': 'QUALIFICATION_DECIDED_BY_ADMIN_USER_ID', 'ko': '특수 자격 승인·반려 관리자 식별 번호', 'en': 'Qualification Decided By Administrator Identifier'}, {'n': 'QUALIFICATION_APPROVED_AT', 'p': 'QUALIFICATION_DECIDED_AT', 'ko': '특수 자격 승인·반려 일시', 'en': 'Qualification Decided At'}, 'QUALIFICATION_END_DT',
   {'n': 'QUALIFICATION_REJECTION_REASON_DESC', 'p': 'QUALIFICATION_REJECTION_REASON_CN'}, {'n': 'QUALIFICATION_REVOCATION_REASON_DESC', 'p': 'QUALIFICATION_REVOCATION_REASON_CN'}]),
 ('제재 캐시', ['ORDER_RESTRICTED_YN', 'PAYMENT_RESTRICTED_YN', 'COUPON_POINT_RESTRICTED_YN', 'REVIEW_RESTRICTED_YN', 'INQUIRY_RESTRICTED_YN',
   _ts2('NEXT_RESTRICTION_CHANGE_AT', '다음 제한 변경 일시', 'Next Restriction Change At', '가장 가까운 제재의 시작이나 끝. 이 시각이 지났으면 위 다섯 칸을 믿지 않고 제재를 다시 읽는다.'), _ts2('RESTRICTION_CACHE_UPDATED_AT', '제한 캐시 갱신 일시', 'Restriction Cache Updated At'),
   {'n': 'SANCTION_REVIEW_TARGET_YN', 'cons': 'CK (Y/N), CK (테이블 수준)', 'desc': '반품률이 기준을 넘으면 배치가 Y로 바꾸고 관리자가 확인한다 (12-4 B). 저절로 제재하지 않는다 (C-322 A).'}, _ts2('SANCTION_REVIEW_FLAGGED_AT', '제재 검토 표시 일시', 'Sanction Review Flagged At', '얼마나 오래 검토가 밀렸는지.', ck='CK (테이블 수준)')]),
 ('구매 실적 캐시', ['RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT', 'TOTAL_PURCHASE_CONFIRMED_AMT', 'LAST_PURCHASE_DT', 'FIRST_PURCHASE_DT',
   {'n': 'RETURN_RT', 'desc': '고객 귀책으로 확정된 반품 수량 ÷ 배송 완료 수량, 최근 12개월, 퍼센트. 배송 완료가 0이면 0. 회사 귀책과 아직 판단하지 않은 반품은 넣지 않는다 (C-322 A).'}, 'PURCHASE_STATISTICS_CALCULATED_AT']),
 ('버전', [('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (>= 0)', '관리자가 자격을 고칠 때만 올린다. 배치가 캐시를 고칠 때는 올리지 않는다.')])],
 [_ck2(X, 'EMPLOYEE', '임직원이면 인증 일시, 재인증 기한, 회사 이메일 해시가 있고 아니면 회사 이메일 해시는 NULL (C-44)', "(EMPLOYEE_YN = 'Y' AND EMPLOYEE_VERIFIED_AT IS NOT NULL AND EMPLOYEE_REVERIFICATION_DUE_DT IS NOT NULL AND EMPLOYEE_COMPANY_EMAIL_HASH IS NOT NULL) OR (EMPLOYEE_YN = 'N' AND EMPLOYEE_COMPANY_EMAIL_HASH IS NULL)"),
  _ck2(X, 'QUALIFICATION_APPROVED', '특수 자격 승인이면 결정한 관리자, 결정 일시, 만료 일자가 있음 (신청한 적이 없으면 통과, C-44)', "QUALIFICATION_APPROVAL_STATUS_CD IS NULL OR QUALIFICATION_APPROVAL_STATUS_CD <> 'APPROVED' OR (QUALIFICATION_DECIDED_BY_ADMIN_USER_ID IS NOT NULL AND QUALIFICATION_DECIDED_AT IS NOT NULL AND QUALIFICATION_END_DT IS NOT NULL)"),
  _ck2(X, 'QUALIFICATION_REJECTED', '반려이면 반려 사유가 있음 (C-44)', "QUALIFICATION_APPROVAL_STATUS_CD IS NULL OR QUALIFICATION_APPROVAL_STATUS_CD <> 'REJECTED' OR QUALIFICATION_REJECTION_REASON_CN IS NOT NULL"),
  _ck2(X, 'QUALIFICATION_REVOKED', '해제이면 해제 사유가 있음 (C-46)', "QUALIFICATION_APPROVAL_STATUS_CD IS NULL OR QUALIFICATION_APPROVAL_STATUS_CD <> 'REVOKED' OR QUALIFICATION_REVOCATION_REASON_CN IS NOT NULL"),
  _ck2(X, 'QUALIFICATION_APPLIED', '신청 유형, 승인 상태, 신청 일시는 셋 다 있거나 셋 다 비움 (C-99)', '(QUALIFICATION_APPLICATION_TYPE_CD IS NULL) = (QUALIFICATION_APPROVAL_STATUS_CD IS NULL) AND (QUALIFICATION_APPLICATION_TYPE_CD IS NULL) = (QUALIFICATION_APPLIED_AT IS NULL)'),
  _ck2(X, 'INFLUENCER', '신청 유형이 인플루언서가 아니면 SNS 채널, 주소, 팔로워 수 NULL. 신청한 적이 없어도 막음 (C-40)', "(QUALIFICATION_APPLICATION_TYPE_CD IS NOT NULL AND QUALIFICATION_APPLICATION_TYPE_CD = 'INFLUENCER') OR (INFLUENCER_SNS_CHANNEL_CD IS NULL AND INFLUENCER_SNS_ACCOUNT_URL IS NULL AND INFLUENCER_FOLLOWER_CNT IS NULL)"),
  _ck2(X, 'SANCTION_REVIEW', '제재 검토 대상 ⇔ 표시 일시', "(SANCTION_REVIEW_TARGET_YN = 'Y') = (SANCTION_REVIEW_FLAGGED_AT IS NOT NULL)")],
 [_ix2(X, 'EMPLOYEE_COMPANY_EMAIL_HASH', 'EMPLOYEE_COMPANY_EMAIL_HASH', '(회사 이메일 하나로 여러 계정을 인증하지 못함, C-39)', True), _ix2(X, 'QUALIFICATION_DECIDED_BY_ADMIN_USER_ID', 'QUALIFICATION_DECIDED_BY_ADMIN_USER_ID', '(FK)'),
  _app2('제한 여부 다섯 칸은 유효한 제재로 다시 계산한 값과 같다. 근거가 반품률뿐인 자동 제재는 없다 (C-322 A, C-327 A)')])

X = 'MBR_SAVED_PAYMENT_METHOD'
_p2(X, 34, 'C-319 A, C-329 A', [
 ('식별·상태', ['SAVED_PAYMENT_METHOD_ID', 'MEMBER_ID', {'n': 'SAVED_PAYMENT_METHOD_STATUS_CD', 'desc': '사용 중, 삭제 대기, 사용 불가 (47-1 A, C-319 A). 사용 불가는 PG가 해지를 알려 왔거나 해지된 카드라고 답했을 때만 쓴다. 여러 번 실패했다는 것만으로 바꾸지 않는다.'}, _ts2('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', null='N'), 'DEFAULT_YN']),
 ('빌링키', ['PG_CD', _tx2('PG_MERCHANT_ID_VAL', '빌링 가맹점 ID', 'Billing Merchant Identifier', 50, '빌링키를 발급한 가맹점. 이 가맹점으로만 결제할 수 있다. 결제 처리 정보의 가맹점과 같은 값이다.', 'N'), _tx2('PG_CUSTOMER_KEY_VAL', 'PG 고객 키', 'PG Customer Key', 100, '일부 PG가 결제 때 함께 요구하는 무작위 값. 회원 번호를 쓰지 않는다. [가정]'),
   {'n': 'BILLING_KEY_ENC', 'desc': 'PG가 준 결제 토큰의 암호문. 평문 최대 200바이트 (25-1 A). 카드번호, 유효 기간, 인증번호, 카드 비밀번호는 칸을 만들지 않는다. 화면, 로그, AI 도구에 내보내지 않는다.'}, ('BILLING_KEY_HASH', '빌링키 찾기용 해시', 'Billing Key Search Hash', 'BINARY(32)', 'N', '', 'UK', 'PG의 해지 알림을 이 행과 잇는다. 같은 PG에서 두 번 저장되지 않는다.'),
   ('CARD_IDENTIFIER_HASH', '카드 식별 값 해시', 'Card Identifier Hash', 'BINARY(32)', 'Y', '', 'IX', 'PG가 준 식별 값의 해시. 카드번호가 아니다. 같은 카드 재등록과 반복 실패를 확인한다.'), ('HASH_KEY_VER', '해시 HMAC 키 버전', 'Hash HMAC Key Version', 'VARCHAR(10)', 'N', "'1'", '', '이 행의 해시 2개를 만든 키 버전 (C-25).')]),
 ('결제수단', [{'n': 'PAYMENT_METHOD_CD', 'cons': 'CK (테이블 수준)', 'desc': '저장할 수 있는 카드와 간편결제만 받는다 (C-329 A). 공통코드는 `PAYMENT_METHOD` 그룹.'}, 'CARD_COMPANY_CD', _cd2('CARD_TYPE_CD', '저장 카드 종류 코드', 'Saved Card Type Code', '신용, 체크, 모름. 체크카드는 할부를 막는다.', 'Y', 20), {'n': 'MASKED_CARD_NO', 'cons': 'CK (테이블 수준)', 'desc': 'PG가 가려서 준 번호 그대로. `*`가 없으면 저장되지 않는다 (CK).'}, 'PAYMENT_METHOD_ALIAS_NM',
   ('CONSENT_ID', '저장 동의 식별 번호', 'Storage Consent Identifier', ID, 'Y', '', 'FK → `MBR_CONSENT`', '카드를 저장할 때 받은 동의 `PAYMENT_METHOD_STORAGE`의 행. 언제 어떤 약관에 동의했는지의 근거.')]),
 ('사용·실패', [_ts2('LAST_USED_AT', '마지막 사용 일시', 'Last Used At'), _n2('CONSECUTIVE_FAILURE_CNT', '연속 실패 횟수', 'Consecutive Failure Count', '성공하면 0. 잔액 부족처럼 일시적인 실패는 횟수와 사유만 남기고 카드는 계속 쓸 수 있다.'), _ts2('LAST_FAILED_AT', '마지막 실패 일시', 'Last Failed At', ck='CK (테이블 수준)'),
   _cd2('LAST_FAILURE_REASON_CD', '마지막 실패 사유 코드', 'Last Failure Reason Code', '결제의 실패 사유 그룹 `PAYMENT_FAILURE_REASON` 값.', 'Y', 40, ck='CK (테이블 수준)')]),
 ('빌링키 삭제 재시도', [_ts2('DELETION_REQUESTED_AT', '삭제 요청 일시', 'Deletion Requested At', ck='CK (테이블 수준)'), _cd2('DELETION_REASON_CD', '삭제 사유 코드', 'Deletion Reason Code', '회원 요청, 탈퇴, 계정 병합, 카드 해지.', 'Y', ck='CK (값 목록), CK (테이블 수준)'),
   'BILLING_KEY_DELETION_RETRY_CNT', 'LAST_BILLING_KEY_DELETION_ATTEMPTED_AT', _ts2('NEXT_DELETION_RETRY_AT', '다음 해지 시도 예정 일시', 'Next Deletion Retry At', '배치가 고를 행.', ck='IX'), ('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (>= 0)', '결제와 삭제가 겹치는 것을 막는다.')])],
 [_ck2(X, 'PAYMENT_METHOD_CD', '저장할 수 있는 결제 수단은 카드와 간편결제 (C-329 A)', "PAYMENT_METHOD_CD IN ('CARD', 'EASY_PAY')"),
  _ck2(X, 'MASKED_CARD_NO', "카드 번호는 가린 값만. `*`가 있어야 함 (NULL이면 통과)", "MASKED_CARD_NO IS NULL OR MASKED_CARD_NO LIKE '%*%'"),
  _ck2(X, 'LAST_FAILURE', '마지막 실패 일시와 사유는 짝', '(LAST_FAILED_AT IS NULL) = (LAST_FAILURE_REASON_CD IS NULL)'),
  _ck2(X, 'DELETION', '삭제 대기 ⇔ 삭제 요청 일시, 삭제 요청 일시와 사유는 짝', "(SAVED_PAYMENT_METHOD_STATUS_CD = 'DELETION_PENDING') = (DELETION_REQUESTED_AT IS NOT NULL) AND (DELETION_REQUESTED_AT IS NULL) = (DELETION_REASON_CD IS NULL)")],
 [_ix2(X, 'DEFAULT_YN', "(CASE WHEN DEFAULT_YN = 'Y' AND SAVED_PAYMENT_METHOD_STATUS_CD = 'ACTIVE' THEN MEMBER_ID END)", '(회원당 기본 결제수단 하나, 40-3 B)', True), _ix2(X, 'PG_CD_BILLING_KEY_HASH', 'PG_CD, BILLING_KEY_HASH', '(같은 빌링키를 두 번 저장하지 않음)', True),
  _ix2(X, 'MEMBER_ID', 'MEMBER_ID', '(FK)'), _ix2(X, 'SAVED_PAYMENT_METHOD_STATUS_CD', 'SAVED_PAYMENT_METHOD_STATUS_CD', '(상태별 목록)'), _ix2(X, 'CARD_IDENTIFIER_HASH', 'CARD_IDENTIFIER_HASH', '(반복 실패 카드)'), _ix2(X, 'CONSENT_ID', 'CONSENT_ID', '(FK)'), _ix2(X, 'NEXT_DELETION_RETRY_AT', 'NEXT_DELETION_RETRY_AT', '(해지 배치)'),
  _app2('별칭이나 마스킹 번호에 숫자 13~19자리가 이어지면 저장하지 않는다. 저장 동의는 그 회원의 `PAYMENT_METHOD_STORAGE` 행이다 (C-329 A)')])

CODES['SAVED_PAYMENT_METHOD_STATUS_CD'] = CODES['SAVED_PAYMENT_METHOD_STATUS_CD'] + [('UNAVAILABLE', '사용 불가', 'Unavailable', 'PG가 해지했거나 해지된 카드라고 답함 (C-319 A)', 3)]
CODES['CONSENT_ITEM_CD'] = CODES['CONSENT_ITEM_CD'] + [('PAYMENT_METHOD_STORAGE', '결제수단 저장', 'Payment Method Storage', '선택. 가입 화면에는 나오지 않고 카드를 저장할 때만 묻는다 (C-329 A)', len(CODES['CONSENT_ITEM_CD']) + 1)]
CODES['INSPECTION_STATUS_CD'] = CODES['INSPECTION_STATUS_CD'] + [('BLOCKED', '차단', 'Blocked', '승인된 뒤 신고 등으로 막음 (NS-125 A)', 4)]
_NEW2 = {
 'MERGE_STATUS_CD': ('ACCOUNT_MERGE_STATUS', '계정 병합 상태', 'Account Merge Status', 'MBR_ACCOUNT_MERGE_HIST', [('REQUESTED', '신청', 'Requested'), ('IN_PROGRESS', '처리 중', 'In Progress'), ('COMPLETED', '완료', 'Completed'), ('FAILED', '실패', 'Failed'), ('CANCELED', '취소', 'Canceled')]),
 'MERGE_REQUEST_PATH_CD': ('ACCOUNT_MERGE_REQUEST_PATH', '계정 병합 신청 경로', 'Account Merge Request Path', 'MBR_ACCOUNT_MERGE_HIST', [('MEMBER', '회원', 'Member'), ('ADMIN', '관리자', 'Administrator')]),
 'ACCOUNT_VERIFICATION_METHOD_CD': ('MERGE_ACCOUNT_VERIFICATION_METHOD', '흡수 계정 확인 방법', 'Source Account Verification Method', 'MBR_ACCOUNT_MERGE_HIST', [('LOGIN', '로그인', 'Login'), ('CUSTOMER_SERVICE_DOCUMENT', '고객센터 서류', 'Customer Service Document'), ('MEMBER_TRANSFER', '회원 이관', 'Member Transfer')]),
 'MERGE_REASON_CD': ('ACCOUNT_MERGE_REASON', '계정 병합 사유', 'Account Merge Reason', 'MBR_ACCOUNT_MERGE_HIST', [('DUPLICATE_SIGNUP', '중복 가입', 'Duplicate Signup'), ('MEMBER_TRANSFER', '회원 이관', 'Member Transfer'), ('OTHER', '기타', 'Other')]),
 'FAILURE_REASON_CD': ('ACCOUNT_MERGE_FAILURE_REASON', '계정 병합 실패 사유', 'Account Merge Failure Reason', 'MBR_ACCOUNT_MERGE_HIST', [('PAYMENT_IN_PROGRESS', '결제 진행 중', 'Payment In Progress'), ('SANCTION_REVIEW_PENDING', '제재 승인 대기', 'Sanction Review Pending'),
    ('DEPOSIT_PAYOUT_PENDING', '출금 진행 중', 'Deposit Payout Pending'), ('ACCOUNT_SUSPENDED', '전체 정지', 'Account Suspended'), ('OWNERSHIP_NOT_VERIFIED', '소유 미확인', 'Ownership Not Verified'), ('OTHER', '기타', 'Other')]),
 'EVIDENCE_TYPE_CD': ('ACCOUNT_MERGE_EVIDENCE_TYPE', '계정 병합 증빙 종류', 'Account Merge Evidence Type', 'MBR_ACCOUNT_MERGE_HIST', [('RESIDENT_REGISTRATION_ABSTRACT', '주민등록표 초본', 'Resident Registration Abstract'), ('BASIC_CERTIFICATE', '기본증명서', 'Basic Certificate'), ('OTHER', '기타', 'Other')]),
 'EXTERNAL_CLEANUP_STATUS_CD': ('EXTERNAL_CLEANUP_STATUS', '외부 정리 상태', 'External Cleanup Status', 'MBR_ACCOUNT_MERGE_HIST', [('NOT_REQUIRED', '대상 없음', 'Not Required'), ('IN_PROGRESS', '진행 중', 'In Progress'), ('COMPLETED', '완료', 'Completed')]),
 'IMAGE_SOURCE_CD': ('PROFILE_IMAGE_SOURCE', '프로필 이미지 출처', 'Profile Image Source', 'MBR_PROFILE_IMAGE', [('UPLOAD', '직접 올림', 'Upload'), ('SOCIAL', '소셜', 'Social')]),
 'FILE_SCAN_RESULT_CD': ('PROFILE_IMAGE_SCAN_RESULT', '프로필 이미지 파일 검사 결과', 'Profile Image Scan Result', 'MBR_PROFILE_IMAGE', [('PENDING', '대기', 'Pending'), ('PASSED', '통과', 'Passed'), ('BLOCKED', '악성', 'Blocked'), ('FAILED', '검사 실패', 'Failed')]),
 'INSPECTION_REJECTION_REASON_CD': ('PROFILE_IMAGE_REJECTION_REASON', '프로필 이미지 반려 사유', 'Profile Image Rejection Reason', 'MBR_PROFILE_IMAGE', [('INAPPROPRIATE', '부적절', 'Inappropriate'), ('PERSONAL_INFO_EXPOSED', '개인정보 노출', 'Personal Information Exposed'), ('RIGHTS_VIOLATION', '권리 침해', 'Rights Violation'), ('LOW_QUALITY', '알아볼 수 없음', 'Low Quality'), ('OTHER', '기타', 'Other')]),
 'BLOCK_REASON_CD': ('PROFILE_IMAGE_BLOCK_REASON', '프로필 이미지 차단 사유', 'Profile Image Block Reason', 'MBR_PROFILE_IMAGE', [('INAPPROPRIATE', '부적절', 'Inappropriate'), ('PERSONAL_INFO_EXPOSED', '개인정보 노출', 'Personal Information Exposed'), ('RIGHTS_VIOLATION', '권리 침해', 'Rights Violation'), ('REPORTED', '신고', 'Reported'), ('OTHER', '기타', 'Other')]),
 'CARD_TYPE_CD': ('SAVED_CARD_TYPE', '저장 카드 종류', 'Saved Card Type', 'MBR_SAVED_PAYMENT_METHOD', [('CREDIT', '신용', 'Credit'), ('CHECK', '체크', 'Check'), ('UNKNOWN', '모름', 'Unknown')]),
 'DELETION_REASON_CD': ('SAVED_PAYMENT_METHOD_DELETION_REASON', '저장 결제수단 삭제 사유', 'Saved Payment Method Deletion Reason', 'MBR_SAVED_PAYMENT_METHOD', [('MEMBER_REQUEST', '회원 요청', 'Member Request'), ('MEMBER_WITHDRAWAL', '탈퇴', 'Member Withdrawal'), ('ACCOUNT_MERGE', '계정 병합', 'Account Merge'), ('CARD_INVALID', '카드 해지', 'Card Invalid')]),
 'CONSENT_END_REQUEST_PATH_CD': ('LEGAL_GUARDIAN_CONSENT_END_PATH', '법정대리인 동의 종료 경로', 'Legal Guardian Consent End Path', 'MBR_LEGAL_GUARDIAN_CONSENT', [('IDENTITY_VERIFICATION', '본인인증', 'Identity Verification'), ('CUSTOMER_SERVICE', '고객센터', 'Customer Service'), ('AUTOMATIC', '자동', 'Automatic')]),
}
for _c2, (_g2, _k2, _e2, _t2, _v2) in _NEW2.items():
    assert _c2 not in CODES, _c2
    CODES[_c2] = [(a, b, c, '', i) for i, (a, b, c) in enumerate(_v2, 1)]
