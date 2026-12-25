# 배송 2차 확정 설계 13개 (DC-237 A~DC-266 A, 2026-12-24 확정, 2026-12-25 반영). data.py 끝에서 이 파일을 실행한다.
# 원문은 docs/db/2차재설계/확정설계_배송.md. data.py 앞쪽의 정의를 이름으로 가져와 순서와 바뀐 칸만 여기에 적는다.
# CHECK·인덱스 문장과 SQL을 한 자리에 적는다. `python3 tools/pdfgen/util/p2_sql.py dlv`가 SQL을 ddl/next/sql_dlv.py로 옮긴다.
# 이름 변경 후보(결정 대기 38번)는 아직 승인 전이라 지금 이름을 쓴다. 승인되면 rename_p2.py의 대응표로 한 번에 바꾼다.
_BY2 = {t['t']: t for t in T}
P2_SQL = {}   # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
P2_COUNT = {}  # 확정 문서의 컬럼 수 (공통 포함)

def _old(tn, name, **kw):
    c = next(c for g in _BY2[tn]['cols0'] for c in g[1] if c[0] == name)
    k = dict(zip(('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc'), c)); add = kw.pop('add', '')
    assert set(kw) <= set(k), kw
    k.update(kw)
    if add: k['desc'] = (str(k['desc']) + ' ' + add).strip()
    return tuple(k[x] for x in ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc'))

def _apply(tn, n, basis, cols, check, idx, desc=None, pii=None, gone=(), **kw):
    t = _BY2[tn]; t['cols0'] = t['cols']
    names = [c[0] for g in t['cols0'] for c in g[1]]; used = set(); out = []
    for g, cs in cols:
        r = []
        for c in cs:
            if isinstance(c, str): c = _old(tn, c)
            elif isinstance(c, dict): c = _old(tn, c.pop('n'), **c)
            r.append(c); used.add(c[0])
        out.append((g, r))
    assert set(names) - used == set(gone), (tn, set(names) ^ used, gone)
    t['cols'] = out; t['basis'] = t['basis'] + ', ' + basis
    if desc: t['desc'] = desc
    if pii is not None: t['pii'] = pii
    t.update(kw)
    for k, rows in (('ck', check), ('ix', idx)):
        t['check' if k == 'ck' else 'idx'] = [s for s, _ in rows]
        for s, q in rows: assert (tn, k, s) not in P2_SQL, s; P2_SQL[tn, k, s] = q
    P2_COUNT[tn] = n
    got = sum(len(cs) for _, cs in out) + 6 + (4 if t['pii'] else 0) + (3 if t['ldel'] else 0)
    assert got == n, (tn, got, n)

def _adm(p, ko, en, desc='', null='Y'): return fk(p, ko, en, 'SYS_ADMIN_USER', null, '', desc)
def _ts(p, ko, en, desc='', null='Y', d=''): return (p, ko, en, TS, null, d, '', desc)
def _dt(p, ko, en, desc='', null='Y'): return (p, ko, en, 'DATE', null, '', '', desc)
def _vc(p, ko, en, n, desc='', null='Y', ck=''): return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)
def _cdd(p, ko, en, d, desc): c = cd(p, ko, en, desc=desc, n=30); return c[:5] + (d,) + c[6:]
def _ck(tn, n, s, e): return (s, [('CK', f'CK_{tn}_{n}', e)])
def _ix(tn, n, cols, s=''): return (f'IX (`{cols.replace(", ", "`, `")}`){" " + s if s else ""}', [('IX', f'IX_{tn}_{n}', cols)])
_MC = 'CASE WHEN MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND MANUAL_CHECK_RESOLVED_AT IS NULL THEN MANUAL_CHECK_FLAGGED_AT END'
def _mc(tn, col):
    return (_ck(tn, 'MANUAL_CHECK', f'`{col}`와 `MANUAL_CHECK_FLAGGED_AT`은 함께 NULL이거나 함께 NOT NULL. `MANUAL_CHECK_RESOLVED_AT`이 있으면 표시 일시가 있고 그 이후',
                f'({col} IS NULL) = (MANUAL_CHECK_FLAGGED_AT IS NULL) AND (MANUAL_CHECK_RESOLVED_AT IS NULL OR (MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND MANUAL_CHECK_RESOLVED_AT >= MANUAL_CHECK_FLAGGED_AT))'),
            (f'IX `IX_{tn}_MANUAL_CHECK_OPEN` (함수 인덱스, 처리하지 않은 예외만)', [('IX', f'IX_{tn}_MANUAL_CHECK_OPEN', f'({_MC})')]))
def _digits(tn, col, n): return _ck(tn, col, f'`{col}`는 숫자 {n}자리 (NULL이면 통과)', f"{col} REGEXP '^[0-9]{{{n}}}$'")

# ---------------------------------------------------------------- 배송 사고 2개 (DC-237 A, DC-240 A~DC-243 A)
def _acc2(tn, pk, wb, pickup):
    N = lambda n, s, e: _ck(tn, n, s, e)
    ST = "ACCIDENT_STATUS_CD"
    ck = [
     N('NOTICE_REQUIRED', '유형이 일부 멸실·훼손이면 `COURIER_NOTICE_DEADLINE_DT`와 `DEADLINE_BASE_DT` NOT NULL (C1)',
       "ACCIDENT_TYPE_CD NOT IN ('PARTIAL_LOSS', 'DAMAGE') OR (COURIER_NOTICE_DEADLINE_DT IS NOT NULL AND DEADLINE_BASE_DT IS NOT NULL)"),
     N('NOTICE_DEADLINE', '통지 기한이 있으면 기산 일자가 있고 그보다 뒤. 일수는 정책값이라 고정하지 않는다 (C2, DC-242 A)',
       'COURIER_NOTICE_DEADLINE_DT IS NULL OR (DEADLINE_BASE_DT IS NOT NULL AND COURIER_NOTICE_DEADLINE_DT > DEADLINE_BASE_DT)'),
     N('COURIER_CASE', '`COURIER_CASE_NO`와 `COURIER_CASE_ACCEPTED_AT`은 함께 NULL이거나 함께 NOT NULL. 상태가 접수 확인·배상 청구·배상 결정이면 NOT NULL (C3, DC-207 A)',
       f"(COURIER_CASE_NO IS NULL) = (COURIER_CASE_ACCEPTED_AT IS NULL) AND ({ST} NOT IN ('COURIER_ACCEPTED', 'COMPENSATION_CLAIMED', 'COMPENSATION_DECIDED') OR COURIER_CASE_NO IS NOT NULL)"),
     N('NOTIFIED', '상태가 택배사 통지·접수 확인·배상 청구·배상 결정이면 `COURIER_NOTIFIED_AT` NOT NULL (C4, DC-242 A)',
       f"{ST} NOT IN ('COURIER_NOTIFIED', 'COURIER_ACCEPTED', 'COMPENSATION_CLAIMED', 'COMPENSATION_DECIDED') OR COURIER_NOTIFIED_AT IS NOT NULL"),
     N('NEXT_FOLLOWUP_AT', '상태가 `CLOSED`이면 `NEXT_FOLLOWUP_AT` NULL (C5, DC-208 A)', f"{ST} <> 'CLOSED' OR NEXT_FOLLOWUP_AT IS NULL"),
     N('LIABILITY', '`DEADLINE_BASE_DT`와 `LIABILITY_EXPIRY_DT`는 함께 NULL이거나 함께 NOT NULL이고 소멸 일자가 뒤. 기간은 정책값이라 고정하지 않는다 (C6)',
       '(DEADLINE_BASE_DT IS NULL) = (LIABILITY_EXPIRY_DT IS NULL) AND (DEADLINE_BASE_DT IS NULL OR LIABILITY_EXPIRY_DT > DEADLINE_BASE_DT)'),
     N('TOTAL_LOSS', '유형이 전부 멸실이면 `DEADLINE_BASE_DT` NOT NULL (C7)', "ACCIDENT_TYPE_CD <> 'TOTAL_LOSS' OR DEADLINE_BASE_DT IS NOT NULL"),
     N('PROOF', '`PROOF_SUBMITTED_AT`과 `COMPENSATION_DUE_DT`는 함께 NULL이거나 함께 NOT NULL이고 기한이 제출일보다 뒤 (C8)',
       '(PROOF_SUBMITTED_AT IS NULL) = (COMPENSATION_DUE_DT IS NULL) AND (PROOF_SUBMITTED_AT IS NULL OR COMPENSATION_DUE_DT > DATE(PROOF_SUBMITTED_AT))'),
     N('SUPPLEMENT', '`SUPPLEMENT_DUE_DT`나 `SUPPLEMENT_SUBMITTED_AT`이 있으면 `SUPPLEMENT_REQUESTED_AT` NOT NULL. 제출은 요청 이후 (C9, DC-214 B)',
       '(SUPPLEMENT_REQUESTED_AT IS NOT NULL OR (SUPPLEMENT_DUE_DT IS NULL AND SUPPLEMENT_SUBMITTED_AT IS NULL)) AND (SUPPLEMENT_SUBMITTED_AT IS NULL OR SUPPLEMENT_SUBMITTED_AT >= SUPPLEMENT_REQUESTED_AT)'),
     N('CLAIM', '`COMPENSATION_CLAIM_AMT`는 NULL이거나 1 이상. 청구 일시가 있으면 청구액 NOT NULL. 상태가 배상 청구·배상 결정이면 청구 일시 NOT NULL (C10, DC-215 A)',
       f"(COMPENSATION_CLAIM_AMT IS NULL OR COMPENSATION_CLAIM_AMT >= 1) AND (COMPENSATION_CLAIMED_AT IS NULL OR COMPENSATION_CLAIM_AMT IS NOT NULL) AND ({ST} NOT IN ('COMPENSATION_CLAIMED', 'COMPENSATION_DECIDED') OR COMPENSATION_CLAIMED_AT IS NOT NULL)"),
     N('DECISION', '결정 일시·결정 코드·승인액은 함께 NULL이거나 함께 NOT NULL. 상태가 배상 결정이면 NOT NULL. 청구 일시가 없으면 결정 3칸과 받은 금액은 NULL (C11, DC-216 A)',
       '(COMPENSATION_DECIDED_AT IS NULL) = (COMPENSATION_DECISION_CD IS NULL) AND (COMPENSATION_DECIDED_AT IS NULL) = (COMPENSATION_APPROVED_AMT IS NULL) '
       f"AND ({ST} <> 'COMPENSATION_DECIDED' OR COMPENSATION_DECIDED_AT IS NOT NULL) AND (COMPENSATION_CLAIMED_AT IS NOT NULL OR (COMPENSATION_DECIDED_AT IS NULL AND COMPENSATION_RECEIVED_AMT IS NULL))"),
     N('APPROVED', '전액 승인이면 승인액 = 청구액, 일부 승인이면 0 초과 청구액 미만, 전액 거절이면 0이고 거절 사유 NOT NULL. 결정 코드가 NULL이면 통과 (C12, DC-216 A)',
       "COMPENSATION_DECISION_CD IS NULL OR (COMPENSATION_CLAIM_AMT IS NOT NULL AND COMPENSATION_APPROVED_AMT IS NOT NULL AND CASE COMPENSATION_DECISION_CD WHEN 'APPROVED_FULL' THEN COMPENSATION_APPROVED_AMT = COMPENSATION_CLAIM_AMT "
       "WHEN 'APPROVED_PARTIAL' THEN COMPENSATION_APPROVED_AMT > 0 AND COMPENSATION_APPROVED_AMT < COMPENSATION_CLAIM_AMT WHEN 'REJECTED' THEN COMPENSATION_APPROVED_AMT = 0 AND COMPENSATION_REJECTION_REASON_CN IS NOT NULL ELSE FALSE END)"),
     N('RECEIVED', '받은 금액과 갱신 일시는 함께 NULL이거나 함께 NOT NULL. 받은 금액은 0 이상이고 승인액(NOT NULL) 이하 (C13, DC-217 A)',
       '(COMPENSATION_RECEIVED_AMT IS NULL) = (COMPENSATION_RECEIVED_AT IS NULL) AND (COMPENSATION_RECEIVED_AMT IS NULL OR (COMPENSATION_APPROVED_AMT IS NOT NULL AND COMPENSATION_RECEIVED_AMT BETWEEN 0 AND COMPENSATION_APPROVED_AMT))'),
     N('OBJECTION_AT', '`OBJECTION_AT`은 결정 일시가 있을 때만 (C14, DC-240 A)', 'OBJECTION_AT IS NULL OR COMPENSATION_DECIDED_AT IS NOT NULL'),
     N('CLOSED', '상태가 `CLOSED` ⇔ `ACCIDENT_CLOSE_REASON_CD` NOT NULL (C15, DC-218 A, DC-237 A)', f"({ST} = 'CLOSED') = (ACCIDENT_CLOSE_REASON_CD IS NOT NULL)"),
     N('CLOSE_REASON', '종결 사유가 배상 대사 완료면 받은 금액 = 승인액이고 0 초과, 거절 수용이면 결정 코드 전액 거절, 책임 기간 경과면 책임 소멸 일자 NOT NULL. NULL이면 통과 (C16)',
       "ACCIDENT_CLOSE_REASON_CD IS NULL OR CASE ACCIDENT_CLOSE_REASON_CD WHEN 'SETTLEMENT_CONFIRMED' THEN COMPENSATION_RECEIVED_AMT IS NOT NULL AND COMPENSATION_APPROVED_AMT IS NOT NULL AND COMPENSATION_RECEIVED_AMT = COMPENSATION_APPROVED_AMT AND COMPENSATION_RECEIVED_AMT > 0 "
       "WHEN 'REJECTION_ACCEPTED' THEN COMPENSATION_DECISION_CD IS NOT NULL AND COMPENSATION_DECISION_CD = 'REJECTED' WHEN 'LIABILITY_EXPIRED' THEN LIABILITY_EXPIRY_DT IS NOT NULL ELSE TRUE END"),
     N('NO_LOSS', '종결 사유가 손해 없음·중복 접수면 받은 금액은 NULL이거나 0 (C17)',
       "ACCIDENT_CLOSE_REASON_CD IS NULL OR ACCIDENT_CLOSE_REASON_CD NOT IN ('NO_LOSS', 'DUPLICATE_CASE') OR COALESCE(COMPENSATION_RECEIVED_AMT, 0) = 0"),
     N('DATE_ORDER', '일자 단위로 발견 ≤ 통지 ≤ 접수 확인, 통지 ≤ 청구 ≤ 결정, 청구 ≤ 이의 제기, 청구 ≤ 받은 금액 갱신. 둘 중 하나가 NULL이면 통과 (C18)',
       'COALESCE(DATE(COURIER_NOTIFIED_AT) >= DATE(DETECTED_AT), TRUE) AND COALESCE(DATE(COURIER_CASE_ACCEPTED_AT) >= DATE(COURIER_NOTIFIED_AT), TRUE) AND COALESCE(DATE(COMPENSATION_CLAIMED_AT) >= DATE(COURIER_NOTIFIED_AT), TRUE) '
       'AND COALESCE(DATE(COMPENSATION_DECIDED_AT) >= DATE(COMPENSATION_CLAIMED_AT), TRUE) AND COALESCE(DATE(OBJECTION_AT) >= DATE(COMPENSATION_CLAIMED_AT), TRUE) AND COALESCE(DATE(COMPENSATION_RECEIVED_AT) >= DATE(COMPENSATION_CLAIMED_AT), TRUE)'),
    ]
    ix = [(f'UK `UK_{tn}_OPEN` (함수 UK: `{wb}`, `ACCIDENT_TYPE_CD`, 종결이 아니면 1). 같은 박스에 같은 유형의 열린 사고는 하나 (DC-241 A). 운송장 FK 인덱스를 겸한다',
           [('UK', f'UK_{tn}_OPEN', f"{wb}, ACCIDENT_TYPE_CD, (CASE WHEN ACCIDENT_STATUS_CD <> 'CLOSED' THEN 1 END)")])]
    if pickup:
        ix.append((f'UK (`{pk}`, `{wb}`). 회수 운송장 상품이 이 둘로 가리켜 다른 박스의 사고를 연결하지 못한다 (DC-250 A)', [('UK', f'UK_{tn}_{wb}', f'{pk}, {wb}')]))
    ix += [_ix(tn, 'STATUS_NOTICE_DEADLINE', 'ACCIDENT_STATUS_CD, COURIER_NOTICE_DEADLINE_DT', '(통지 기한 감시)'), _ix(tn, 'COURIER_CASE_NO', 'COURIER_CASE_NO', '(택배사 번호로 찾기, DC-207 A)'),
           _ix(tn, 'NEXT_FOLLOWUP_AT', 'NEXT_FOLLOWUP_AT', '(오늘 볼 사고, DC-208 A)'), _ix(tn, 'RESPONSIBLE_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', '(FK, DC-209 A)'), _ix(tn, 'SOURCE_INQUIRY_ID', 'SOURCE_INQUIRY_ID', '(FK, 부모 3차, DC-220 B)')]
    base = '창고에 도착한 날' if pickup else '고객이 받은 날'
    _apply(tn, 40, 'DC-237 A, DC-240 A~DC-243 A, DC-261 A', [
     ('식별', [pk, wb]),
     ('사고', ['ACCIDENT_TYPE_CD', dict(n='ACCIDENT_STATUS_CD', dflt="'RECEIVED'", add='종결은 마지막 상태라 다시 열지 않고 필요하면 새 사고 행을 등록한다 (DC-237 A). 이의를 내면 배상 결정에서 배상 청구로 돌아간다 (DC-243 A).'),
       dict(n='STATUS_CHANGED_AT', add='종결이면 이 값이 종결 일시다. 종결 일시 칸은 늘 같은 값이라 뺐다 (DC-237 A).'),
       dict(n='DETECTION_METHOD_CD', typ='VARCHAR(30)', desc='택배사 통지, 고객 신고, 회수 검수, 내부 확인 중 어디서 알았는지 (DC-242 A).'), 'DETECTED_AT', 'ACCIDENT_CN']),
     ('택배사 접수와 담당', ['COURIER_CASE_NO', 'COURIER_CASE_ACCEPTED_AT', 'RESPONSIBLE_ADMIN_USER_ID', 'NEXT_FOLLOWUP_AT']),
     ('택배사 기한', [dict(n='COURIER_NOTICE_DEADLINE_DT', desc='기산 일자 + 정책값 `DELIVERY_POLICY.ACCIDENT_NOTICE_PERIOD`(14일, 가정). 등록할 때 계산해 저장하고 정책값이 바뀌어도 그대로 둔다. 일부 멸실·훼손이면 NOT NULL (CK, DC-242 A).'),
       dict(n='COURIER_NOTIFIED_AT', desc='기한 안에 통지한 증거. 통지 이후 상태면 NOT NULL (CK, DC-242 A).'),
       dict(n='DEADLINE_BASE_DT', desc=f'일부 멸실·훼손·연착은 {base}, 전부 멸실은 도착 예정일, 오배송은 원래 받을 곳에 도착한 날. 어느 날짜인지는 사고 유형으로 정해져 기산 구분 칸은 두지 않는다 (DC-240 A). 유형을 바꾸는 UPDATE는 이 칸과 통지 기한, 책임 소멸 일자를 함께 다시 계산한다.'),
       dict(n='LIABILITY_EXPIRY_DT', desc='기산 일자 + 정책값 `DELIVERY_POLICY.COURIER_LIABILITY_PERIOD`(12개월, 가정). 기산 일자와 함께 NULL이거나 함께 NOT NULL (CK, DC-242 A).')]),
     ('배상 청구', [dict(n='COMPENSATION_CLAIM_AMT', cons='', add='청구하지 않는 사고는 NULL이고 0은 넣지 않는다 (CK).'), 'COMPENSATION_CLAIMED_AT', 'PROOF_SUBMITTED_AT',
       dict(n='COMPENSATION_DUE_DT', desc='서류 제출일 + 정책값 `DELIVERY_POLICY.COMPENSATION_DUE_PERIOD`(30일, 가정). 제출 일시와 함께 채운다 (CK). 보완 요청으로 다시 세지 않는다 [확인 필요: 법무] (DC-214 B, DC-242 A).'),
       'SUPPLEMENT_REQUESTED_AT', 'SUPPLEMENT_DUE_DT', 'SUPPLEMENT_SUBMITTED_AT']),
     ('배상 결정과 수령', [dict(n='COMPENSATION_DECIDED_AT', add='결정과 이의 한 번마다 범용 상태 이력에 정해진 형식으로 1행을 남긴다 (DC-243 A).'), 'COMPENSATION_DECISION_CD', dict(n='COMPENSATION_APPROVED_AMT', cons=''), 'COMPENSATION_REJECTION_REASON_CN',
       _ts('OBJECTION_AT', '배상 결정 이의 제기 일시', 'Compensation Objection Filed At', '택배사 결정에 다시 다툰 시각. 결정이 있을 때만 (CK). 재심사로 결정 일시가 다시 늦어질 수 있어 결정 일시와 비교하지 않는다 (DC-240 A).'),
       'EXPECTED_COMPENSATION_METHOD_CD', dict(n='COMPENSATION_RECEIVED_AMT', cons=''), 'COMPENSATION_RECEIVED_AT']),
     ('종결', [dict(n='ACCIDENT_CLOSE_REASON_CD', add='상태가 종결이면 NOT NULL, 아니면 NULL (CK).')]),
     ('고객 쪽 연결', ['SOURCE_INQUIRY_ID']), ('동시 갱신', ['ROW_VER'])], ck, ix, gone=('ACCIDENT_CLOSED_AT', 'DEADLINE_BASE_TYPE_CD'))
_acc2('DLV_WAYBILL_ACCIDENT', 'WAYBILL_ACCIDENT_ID', 'SHIPMENT_WAYBILL_ID', False)
_acc2('DLV_PICKUP_WAYBILL_ACCIDENT', 'PICKUP_WAYBILL_ACCIDENT_ID', 'PICKUP_WAYBILL_ID', True)

# ---------------------------------------------------------------- 회수 요청 (DC-257 A, DC-260 A)
_t = 'DLV_PICKUP_REQUEST'; _m, _mi = _mc(_t, 'PICKUP_MANUAL_CHECK_REASON_CD')
_apply(_t, 40, 'DC-244 A~DC-251 A, DC-257 A, DC-260 A', [
 ('식별', ['PICKUP_REQUEST_ID', 'PICKUP_REASON_CD', 'PICKUP_REQUEST_KEY_VAL', 'ORDER_ID', 'CLAIM_ID']),
 ('상태', [dict(n='PICKUP_REQUEST_STATUS_CD', add='박스가 모두 도착하거나 분실로 확정되면 수량 확인 중, 모든 요청 상품이 끝나면 회수 완료 (DC-246 A, DC-257 A).'), 'REQUESTED_AT',
   dict(n='STATUS_CHANGED_AT', add='끝 상태면 이 값이 완료·취소 일시다. 따로 두던 완료 일시와 취소 일시는 늘 같은 값이라 뺐다 (DC-257 A).'), 'INTERNAL_PICKUP_TARGET_DT']),
 ('도착', [_ts('FIRST_BOX_ARRIVED_AT', '첫 박스 창고 도착 일시', 'First Box Arrived At', '회수 운송장이 창고에 도착하는 트랜잭션에서 채운다(세는 때가 아님). 환급 기한 감시가 상태가 아니라 이 일시를 본다 (DC-247 A, DC-257 A).'),
   _ts('LAST_BOX_ARRIVED_AT', '마지막 박스 창고 도착 일시', 'Last Box Arrived At', '첫 박스 도착 일시와 함께 채운다 (CK). 나눠 온 박스가 모두 온 때이고 환급 기산일로 쓰지 않는다 (DC-247 A).'), 'WAREHOUSE_ID']),
 ('회수지', [_dt('DESIRED_PICKUP_DT', '희망 방문 일자', 'Desired Pickup Date', '고객이 고른 날. 택배사가 정한 날은 회수 접수의 방문 예정 일자다.'),
   _vc('SENDER_NM', '보내는 사람 이름', 'Sender Name', 50, '평문 + 저장 암호화 (회원 C-72). 지금 회수지다. 택배사에 보낸 값은 회수 접수 행에 따로 남는다. 접수한 뒤에는 고치지 않는다. 파기 대상이라 NULL 허용 (DC-257 A).'),
   ('SENDER_MOBILE_PHONE_NUMBER_ENC', '보내는 사람 휴대폰 번호 암호문', 'Sender Mobile Phone Number Ciphertext', 'VARBINARY(49)', 'Y', '', '', 'AES-256-GCM (선행 5). 파기 대상.'),
   _vc('POSTAL_CODE_VAL', '회수지 우편번호', 'Pickup Postal Code', 5, 'NULL이면 통과 (파기 뒤).', ck='CK (숫자 5자리)'),
   _vc('LEGAL_DONG_CD', '회수지 법정동 코드', 'Pickup Legal Dong Code', 10, '숫자 10자리 (CK). 우편번호와 함께 도서산간을 판단한다 (DC-254 A).'),
   _vc('ROAD_ADDR', '회수지 도로명 주소', 'Pickup Road Address', 100, '평문 + 저장 암호화 (회원 C-72). 파기 대상.'),
   _vc('LOT_NUMBER_ADDR', '회수지 지번 주소', 'Pickup Lot Number Address', 100, '파기 대상.'),
   ('DETAIL_ADDRESS_ENC', '회수지 상세 주소 암호문', 'Pickup Detail Address Ciphertext', 'VARBINARY(229)', 'Y', '', '', '평문 최대 200바이트. 파기 대상.'),
   cd('PICKUP_PLACE_CD', '회수 장소 코드', 'Pickup Place Code', 'Y', '상품을 내놓는 곳. 회원 수령 장소 코드 그룹(`DELIVERY_PLACE`)을 함께 쓴다.'),
   ('PICKUP_REQUEST_ENC', '회수 요청 사항 암호문', 'Pickup Request Note Ciphertext', 'VARBINARY(329)', 'Y', '', '', '택배 기사에게 전할 말. 평문 최대 300바이트. 회수가 끝나면 다른 칸보다 먼저 지운다.')]),
 ('재접수', ['PICKUP_RETRY_CNT', 'LAST_PICKUP_FAILURE_REASON_CD']),
 ('접수', [fk('CURRENT_PICKUP_ID', '지금 회수 접수 식별 번호', 'Current Pickup Identifier', 'DLV_PICKUP', 'Y', '', '택배사를 부르기 전에 접수 행과 함께 넣고 커밋한다. 응답을 잃어도 어느 접수인지 안다. 새 접수가 생기면 바뀌고 지난 연결은 회수 상태 이력의 접수 연결 행에 남는다 (DC-260 A). 회수 접수는 이 표를 가리키지 않는다.')]),
 ('취소', [dict(n='PICKUP_REQUEST_CANCEL_REASON_CD', desc='상태가 취소이면 NOT NULL, 아니면 NULL (CK).')]),
 ('예외 수동 처리', ['PICKUP_MANUAL_CHECK_REASON_CD', 'MANUAL_CHECK_FLAGGED_AT', 'MANUAL_CHECK_RESOLVED_AT']), ('동시 갱신', ['ROW_VER'])],
 [_ck(_t, 'BOX_ARRIVED', '첫 박스 도착 일시와 마지막 박스 도착 일시는 함께 NULL이거나 함께 NOT NULL이고 마지막이 첫 박스 이후 (DC-257 A)',
      '(FIRST_BOX_ARRIVED_AT IS NULL) = (LAST_BOX_ARRIVED_AT IS NULL) AND (FIRST_BOX_ARRIVED_AT IS NULL OR LAST_BOX_ARRIVED_AT >= FIRST_BOX_ARRIVED_AT)'),
  _ck(_t, 'PICKUP_FAILED', '상태가 회수 실패이면 `LAST_PICKUP_FAILURE_REASON_CD` NOT NULL (DC-22 A)', "PICKUP_REQUEST_STATUS_CD <> 'PICKUP_FAILED' OR LAST_PICKUP_FAILURE_REASON_CD IS NOT NULL"),
  _ck(_t, 'CANCELED', '상태가 취소 ⇔ `PICKUP_REQUEST_CANCEL_REASON_CD` NOT NULL (DC-257 A)', "(PICKUP_REQUEST_STATUS_CD = 'CANCELED') = (PICKUP_REQUEST_CANCEL_REASON_CD IS NOT NULL)"),
  _digits(_t, 'LEGAL_DONG_CD', 10), _m],
 [('UK `PICKUP_REQUEST_KEY_VAL` (생성 중복 방지)', [('UK', f'UK_{_t}_PICKUP_REQUEST_KEY_VAL', 'PICKUP_REQUEST_KEY_VAL')]),
  _ix(_t, 'ORDER_ID', 'ORDER_ID', '(값 참조, 5-1 B)'), _ix(_t, 'CLAIM_ID', 'CLAIM_ID', '(값 참조)'), _ix(_t, 'WAREHOUSE_ID', 'WAREHOUSE_ID', '(FK)'), _ix(_t, 'CURRENT_PICKUP_ID', 'CURRENT_PICKUP_ID', '(FK, DC-260 A)'),
  _ix(_t, 'STATUS_TARGET_DT', 'PICKUP_REQUEST_STATUS_CD, INTERNAL_PICKUP_TARGET_DT', '(목표 초과 감시)'), _ix(_t, 'STATUS_CHANGED_AT', 'PICKUP_REQUEST_STATUS_CD, STATUS_CHANGED_AT', '(정체 감시)'),
  _ix(_t, 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT', '(파기 배치, 선행 7)'), _mi],
 desc='고객에게서 창고로 가져와야 할 것 1건. 클레임이 반품·교환·수선 회수를 접수할 때 만든다 (DC-84 재확인 B). 교환 재발송 출고 요청은 `PRECEDING_PICKUP_REQUEST_ID`로 이 행을 가리켜 회수 완료를 기다린다 (DC-92 A). '
      '주문·클레임 ID는 FK 없이 값으로 가리킨다 (5-1 B). 지금 회수지를 이 행에 두고, 택배사에 보낸 주소는 회수 접수 행이 따로 갖는다 (DC-257 A).',
 pii=True, gone=('PICKUP_COMPLETED_AT', 'CANCELED_AT'),
 keep='행: 이 요청이 만든 회수 접수가 모두 지워진 뒤 지운다. 접수 없이 취소된 요청은 취소된 때(`STATUS_CHANGED_AT`) + 5년이 지나면 일 배치가 지운다 (출고 요청과 같음, DC-173 A). '
      '개인정보: 원래 주문의 보유 사유·기산일·파기 예정일을 복사하고 회수 접수와 같은 트랜잭션에서 지운다. 회수 요청 사항은 먼저 지운다 (DC-257 A)')

# ---------------------------------------------------------------- 회수 요청 상품 (DC-244 A~DC-249 A)
_t = 'DLV_PICKUP_REQUEST_ITEM'
_apply(_t, 32, 'DC-238 A, DC-244 A~DC-249 A', [
 ('식별', ['PICKUP_REQUEST_ITEM_ID', 'PICKUP_REQUEST_ID']),
 ('대상', [dict(n='CLAIM_ITEM_ID', cons='UK, FK 없음', add='클레임 상품 하나는 한 번만 회수한다 (UK, DC-249 A).'),
   fk('ORIGIN_PICKUP_REQUEST_ITEM_ID', '원래 회수 요청 상품 식별 번호', 'Origin Pickup Request Item Identifier', _t, 'Y', '', '빠진 상품을 새 반품으로 나눴을 때 어느 회수에서 나왔는지. 만들 때만 넣는다 (DC-248 A). 자기 행을 가리키지 않는지는 앱 검사와 매일 검증이 본다.')]),
 ('실물', ['SKU_ID', 'FREEBIE_ITEM_ID']),
 ('상태', [_cdd('PICKUP_REQUEST_ITEM_STATUS_CD', '회수 요청 상품 상태 코드', 'Pickup Request Item Status Code', "'WAITING'", '접수 대기, 회수 중, 예외 확인 중(모두 세었으나 부족·초과·사고 처리가 남음), 완료, 취소 (DC-246 A). 완료와 취소는 끝 상태다.'),
   _ts('STATUS_CHANGED_AT', '회수 요청 상품 상태 변경 일시', 'Pickup Request Item Status Changed At', '상태가 바뀔 때만 고친다. 끝 상태면 마감 일시다.', 'N', 'CURRENT_TIMESTAMP(6)')]),
 ('수량', ['REQUEST_QTY', dict(n='CANCELED_QTY', desc='회수하지 않기로 한 수량. 클레임 철회, 새 반품으로 분리 등 (DC-245 A).'), 'BOOKED_QTY',
   qty('PICKED_UP_QTY', '집화 수량', 'Picked Up Quantity', '집화된 박스에 담기로 한 수량 합계의 캐시. 접수 수량 이하 (CK). 고객 철회 가능 여부와 택배사 책임 시작을 안다.'),
   qty('REBOOKED_QTY', '재회수 수량', 'Rebooked Quantity', '방문 실패로 다시 접수한 수량 누계.'),
   qty('ARRIVED_QTY', '창고 도착 수량', 'Arrived Quantity', '센 수량 합계 중 요청 − 취소까지만. 넘는 것은 초과 도착 수량이다 (DC-245 A).'),
   qty('NOT_ARRIVED_QTY', '미도착 수량', 'Not Arrived Quantity', '끝내 오지 않은 수량. 완료일 때만 1 이상 (CK).'),
   qty('EXCESS_ARRIVED_QTY', '초과 도착 수량', 'Excess Arrived Quantity', '요청하지 않은 고객 물건.'),
   qty('COURIER_LOST_QTY', '택배사 분실 수량', 'Courier Lost Quantity', '고객 책임이 아닌 미도착. 회수 운송장 상품 합계의 캐시 (DC-244 A).'),
   qty('COURIER_DAMAGED_QTY', '운송 중 훼손 수량', 'Courier Damaged Quantity', '고객 책임이 아닌 훼손. 회수 운송장 상품 합계의 캐시 (DC-244 A).')]),
 ('도착', [_ts('FIRST_ARRIVED_AT', '이 상품 첫 박스 도착 일시', 'First Arrived At', '도착 + 초과가 1 이상이면 NOT NULL, 0이면 NULL (CK). 환급 기한이 시작되는 때다 (DC-247 A).'),
   _ts('LAST_ARRIVED_AT', '이 상품 마지막 박스 도착 일시', 'Last Arrived At', '첫 박스 도착 일시와 함께 채운다 (CK). 환급 기산일로 쓰지 않는다 (DC-247 A).')]),
 ('취소', [_ts('LAST_CANCELED_AT', '최근 취소 일시', 'Last Canceled At', '취소 수량이 1 이상이면 NOT NULL, 0이면 NULL (CK).'),
   cd('LAST_CANCEL_REASON_CD', '최근 취소 사유 코드', 'Last Cancel Reason Code', 'Y', '고객 철회, 새 반품으로 분리, 원래 회수에서 이미 도착, 기타. 취소 일시와 함께 채운다 (CK, DC-245 A). 출고 요청 상품의 같은 이름 칸과 값 목록이 다르다.', n=30)]),
 ('초과 도착 처리', [cd('EXCESS_HANDLING_CD', '초과 도착 처리 코드', 'Excess Handling Code', 'Y', '고객에게 반송, 새 반품으로 접수. 초과가 있을 때만 넣고 완료 전에 반드시 정한다 (CK).', n=30),
   _ts('EXCESS_HANDLED_AT', '초과 도착 처리 일시', 'Excess Handled At', '처리 코드와 함께 채운다 (CK).'), _adm('EXCESS_HANDLED_BY_ADMIN_USER_ID', '초과 도착 처리 관리자 식별 번호', 'Excess Handled By Administrator Identifier', '처리 코드와 함께 채운다 (CK).')]),
 ('동시 갱신', [rowver()])],
 [_ck(_t, 'PHYSICAL', '실물 2개(`SKU_ID`, `FREEBIE_ITEM_ID`) 중 정확히 하나만 NOT NULL', '(SKU_ID IS NULL) + (FREEBIE_ITEM_ID IS NULL) = 1'),
  _ck(_t, 'ARRIVED', '취소 + 도착 + 미도착 <= 요청. 초과가 있으면 취소 + 도착 = 요청 (DC-249 A)', 'CANCELED_QTY + ARRIVED_QTY + NOT_ARRIVED_QTY <= REQUEST_QTY AND (EXCESS_ARRIVED_QTY = 0 OR CANCELED_QTY + ARRIVED_QTY = REQUEST_QTY)'),
  _ck(_t, 'BOOKED', '취소 + 접수 <= 요청이고 집화 <= 접수. 취소 상태면 접수 0 (DC-154 A, DC-249 A)', "CANCELED_QTY + BOOKED_QTY <= REQUEST_QTY AND PICKED_UP_QTY <= BOOKED_QTY AND (PICKUP_REQUEST_ITEM_STATUS_CD <> 'CANCELED' OR BOOKED_QTY = 0)"),
  _ck(_t, 'COMPLETED', '완료면 취소 + 도착 + 미도착 = 요청, 취소 < 요청, 분실 <= 미도착. 미도착이 있으면 취소 + 접수 = 요청 (DC-249 A, DC-268 A)',
      "PICKUP_REQUEST_ITEM_STATUS_CD <> 'COMPLETED' OR ((NOT_ARRIVED_QTY = 0 OR CANCELED_QTY + BOOKED_QTY = REQUEST_QTY) AND CANCELED_QTY + ARRIVED_QTY + NOT_ARRIVED_QTY = REQUEST_QTY AND CANCELED_QTY < REQUEST_QTY AND COURIER_LOST_QTY <= NOT_ARRIVED_QTY)"),
  _ck(_t, 'CANCELED', '취소 상태 ⇔ 취소 수량 = 요청 수량 (DC-249 A)', "(PICKUP_REQUEST_ITEM_STATUS_CD = 'CANCELED') = (CANCELED_QTY = REQUEST_QTY)"),
  _ck(_t, 'NOT_ARRIVED_ONLY_COMPLETED', '미도착 수량은 완료일 때만 1 이상 (DC-249 A)', "PICKUP_REQUEST_ITEM_STATUS_CD = 'COMPLETED' OR NOT_ARRIVED_QTY = 0"),
  _ck(_t, 'DAMAGED', '훼손 <= 도착 + 초과', 'COURIER_DAMAGED_QTY <= ARRIVED_QTY + EXCESS_ARRIVED_QTY'),
  _ck(_t, 'ARRIVED_AT', '도착 + 초과가 0 ⇔ 첫·마지막 도착 일시 NULL. 마지막은 첫 박스 이후', '(FIRST_ARRIVED_AT IS NULL) = (ARRIVED_QTY + EXCESS_ARRIVED_QTY = 0) AND (FIRST_ARRIVED_AT IS NULL) = (LAST_ARRIVED_AT IS NULL) AND (FIRST_ARRIVED_AT IS NULL OR LAST_ARRIVED_AT >= FIRST_ARRIVED_AT)'),
  _ck(_t, 'LAST_CANCEL', '취소 수량 0 ⇔ 최근 취소 일시·사유 NULL', '(CANCELED_QTY = 0) = (LAST_CANCELED_AT IS NULL) AND (LAST_CANCELED_AT IS NULL) = (LAST_CANCEL_REASON_CD IS NULL)'),
  _ck(_t, 'EXCESS_HANDLING', '초과 처리 3칸은 함께 NULL이거나 함께 NOT NULL이고 초과가 있을 때만. 완료인데 초과가 있으면 NOT NULL',
      "(EXCESS_HANDLING_CD IS NULL) = (EXCESS_HANDLED_AT IS NULL) AND (EXCESS_HANDLING_CD IS NULL) = (EXCESS_HANDLED_BY_ADMIN_USER_ID IS NULL) AND (EXCESS_HANDLING_CD IS NULL OR EXCESS_ARRIVED_QTY >= 1) AND (PICKUP_REQUEST_ITEM_STATUS_CD <> 'COMPLETED' OR EXCESS_ARRIVED_QTY = 0 OR EXCESS_HANDLING_CD IS NOT NULL)")],
 [('UK `CLAIM_ITEM_ID` (클레임 상품마다 회수 한 번, DC-249 A)', [('UK', f'UK_{_t}_CLAIM_ITEM_ID', 'CLAIM_ITEM_ID')]),
  _ix(_t, 'PICKUP_REQUEST_ID', 'PICKUP_REQUEST_ID', '(FK)'), _ix(_t, 'STATUS_CHANGED_AT', 'PICKUP_REQUEST_ITEM_STATUS_CD, STATUS_CHANGED_AT', '(정체 감시, 이름은 64자를 넘지 않게 줄임)'),
  _ix(_t, 'ORIGIN_PICKUP_REQUEST_ITEM_ID', 'ORIGIN_PICKUP_REQUEST_ITEM_ID', '(FK)'), _ix(_t, 'SKU_ID', 'SKU_ID', '(FK)'), _ix(_t, 'FREEBIE_ITEM_ID', 'FREEBIE_ITEM_ID', '(FK, DC-204 A)'),
  _ix(_t, 'EXCESS_HANDLED_BY_ADMIN_USER_ID', 'EXCESS_HANDLED_BY_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 회수 접수 (DC-258 A)
_t = 'DLV_PICKUP'
_apply(_t, 32, 'DC-192 A, DC-257 A, DC-258 A, DC-260 A', [
 ('식별', ['PICKUP_ID', _vc('PICKUP_BOOKING_KEY_VAL', '회수 접수 중복 방지 키', 'Pickup Booking Idempotency Key', 100, '`PICKUP:{회수 요청 ID}:{접수 순번}`. 합칠 때는 가장 작은 요청 ID. 응답을 잃어 다시 보낼 때는 같은 행과 같은 키를 쓰고, 순번은 앞 접수가 끝난 뒤에만 올린다 (DC-258 A).', 'N', 'UK'),
   _vc('COURIER_BOOKING_NO', '택배사 회수 접수 번호', 'Courier Pickup Booking Number', 50, '택배사가 준 접수 번호. 비어 있고 운송장도 없으면 접수 결과 확인 중이다 (DC-258 A). 형식은 [확인 필요: 택배사 계약].')]),
 ('상태·일시', [dict(n='PICKUP_STATUS_CD', add='취소, 분실, 혼합 종결을 더해 7개다. 끝난 결과가 섞이면 혼합 종결 (DC-258 A).'),
   _ts('STATUS_CHANGED_AT', '회수 접수 상태 변경 일시', 'Pickup Status Changed At', '상태가 바뀔 때만 고친다.', 'N', 'CURRENT_TIMESTAMP(6)'), 'PICKUP_BOOKED_AT',
   _dt('SCHEDULED_VISIT_DT', '방문 예정 일자', 'Scheduled Visit Date', '택배사가 알려 준 날. 고객에게 안내한다.'), 'DELIVERED_AT',
   cd('PICKUP_FAILURE_REASON_CD', '회수 실패 사유 코드', 'Pickup Failure Reason Code', 'Y', '상태가 회수 실패이면 NOT NULL, 아니면 NULL (CK). 회수 요청의 마지막 회수 실패 사유와 같은 값 목록.', n=30),
   cd('PICKUP_CANCEL_REASON_CD', '회수 접수 취소 사유 코드', 'Pickup Cancel Reason Code', 'Y', '상태가 취소이면 NOT NULL, 아니면 NULL (CK, DC-258 A).', n=30)]),
 ('고객 쪽 주소', [dict(n='SENDER_NM', desc='평문 + 저장 암호화 (회원 C-72). 접수할 때 회수 요청에서 복사한, 택배사에 보낸 값이다. 고치지 않는다 (DC-257 A). 파기 대상.'), 'SENDER_MOBILE_PHONE_NUMBER_ENC', 'POSTAL_CODE_VAL', 'ROAD_ADDR', 'LOT_NUMBER_ADDR', 'DETAIL_ADDRESS_ENC', 'PICKUP_PLACE_CD', 'PICKUP_REQUEST_ENC']),
 ('도서산간', ['REMOTE_AREA_CD', dict(n='REMOTE_AREA_POSTCODE_ID', desc='제주·도서산간이면 NOT NULL (CK). 해당 없음이면 NULL이거나, 같은 우편번호 안의 일반 지역이라고 적은 법정동 예외 행이다 (DC-254 A, DC-258 A).')]),
 ('도착 창고', ['WAREHOUSE_ID']), ('동시 갱신', ['ROW_VER'])],
 [_ck(_t, 'DELIVERED_AT', '상태가 배송 완료이면 `DELIVERED_AT` NOT NULL', "PICKUP_STATUS_CD <> 'DELIVERED' OR DELIVERED_AT IS NOT NULL"),
  _ck(_t, 'FAILED', '상태가 회수 실패 ⇔ `PICKUP_FAILURE_REASON_CD` NOT NULL (DC-258 A)', "(PICKUP_STATUS_CD = 'PICKUP_FAILED') = (PICKUP_FAILURE_REASON_CD IS NOT NULL)"),
  _ck(_t, 'CANCELED', '상태가 취소 ⇔ `PICKUP_CANCEL_REASON_CD` NOT NULL (DC-258 A)', "(PICKUP_STATUS_CD = 'CANCELED') = (PICKUP_CANCEL_REASON_CD IS NOT NULL)"),
  _ck(_t, 'REMOTE_AREA_POSTCODE_ID', '도서산간 구분이 해당 없음이 아니면 `REMOTE_AREA_POSTCODE_ID` NOT NULL. 해당 없음이면 NULL도 예외 행도 허용 (DC-258 A)', "REMOTE_AREA_CD = 'NONE' OR REMOTE_AREA_POSTCODE_ID IS NOT NULL")],
 [_ix(_t, 'COURIER_BOOKING_NO', 'COURIER_BOOKING_NO', '(택배사 번호로 찾기)'), _ix(_t, 'REMOTE_AREA_POSTCODE_ID', 'REMOTE_AREA_POSTCODE_ID', '(FK)'), _ix(_t, 'WAREHOUSE_ID', 'WAREHOUSE_ID', '(FK)'),
  _ix(_t, 'STATUS_REQUESTED_AT', 'PICKUP_STATUS_CD, PICKUP_BOOKED_AT', '(정체 감시)'), _ix(_t, 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT', '(파기 배치, 선행 7)')])

# ---------------------------------------------------------------- 회수 운송장 (DC-259 A)
_t = 'DLV_PICKUP_WAYBILL'; _m, _mi = _mc(_t, 'PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD')
_apply(_t, 33, 'DC-251 A, DC-259 A', [
 ('식별', ['PICKUP_WAYBILL_ID', 'PICKUP_ID', 'TRACKING_NO', 'EXTERNAL_VENDOR_ID',
   _vc('COURIER_CUSTOMER_CD', '발번 당시 택배사 고객 코드', 'Courier Customer Code Used for Issuance', 30, '송장을 받을 때 도착 창고 행 `SCM_WAREHOUSE.COURIER_CUSTOMER_CD`를 복사하고 고치지 않는다. 어느 계약으로 청구됐는지 안다 (출고 운송장 DC-190 A와 같음, DC-259 A).', 'N')]),
 ('상태', ['PICKUP_WAYBILL_STATUS_CD', 'STATUS_EVENT_OCCURRED_AT', 'REISSUED_FROM_PICKUP_WAYBILL_ID']),
 ('일시', ['WAYBILL_ISSUED_AT', 'PICKED_UP_AT', _dt('EXPECTED_DELIVERY_DT', '창고 도착 예정 일자', 'Expected Warehouse Arrival Date', '집화할 때 집화 일자(집화 소식 없이 이동 이벤트가 먼저 오면 그 이벤트의 날짜, DC-269 A) + 기본 2일(가정) + 지역별 회수 추가 일수로 계산한다. 택배 집화가 없는 날은 건너뛴다. 집화 전에는 NULL. 전부 멸실 사고의 기산 일자다 (DC-255 A, DC-259 A).'),
   dict(n='DELIVERED_AT', add='상태가 배송 완료가 아니면 NULL (CK, DC-259 A).')]),
 ('도착 근거', ['DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL', 'MANUAL_DELIVERY_BASIS_CN', 'MANUAL_DELIVERY_INPUT_AT', 'MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID']),
 ('상자', ['BOX_SIZE_CD', 'WEIGHT_GRAM_VAL', amt('DECLARED_VALUE_AMT', '회수 박스 신고 가액', 'Pickup Declared Value', '담기로 한 상품의 환불 기준 금액 합이 기준(50만 원, 가정)을 넘을 때만 접수할 때 넣는다. 실제로 든 상품이 적으면 청구할 때 줄인다 (DC-259 A).', 'Y', '', 'CK (> 0)')]),
 ('운임', ['COURIER_RATE_ID', 'BASE_FREIGHT_AMT', 'SURCHARGE_FREIGHT_AMT', dict(n='FREIGHT_BEARER_CD', add='한 박스에 고객 부담과 회사 부담이 섞이면 혼합이고, 누가 얼마를 내는지는 클레임마다 있는 반품 배송비를 읽는다. 혼합은 회수 운송장에만 있다 (DC-259 A).')]),
 ('예외 수동 처리', ['PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD', 'MANUAL_CHECK_FLAGGED_AT', 'MANUAL_CHECK_RESOLVED_AT']), ('동시 갱신', ['ROW_VER'])],
 [_ck(_t, 'DELIVERED_AT', '상태가 배송 완료 ⇔ `DELIVERED_AT` NOT NULL. `DELIVERED_AT`이 NULL이면 근거 이벤트 코드도 NULL. 집화 일시와 둘 다 있으면 도착이 집화 이후 (DC-259 A)',
      "(PICKUP_WAYBILL_STATUS_CD = 'DELIVERED') = (DELIVERED_AT IS NOT NULL) AND (DELIVERED_AT IS NOT NULL OR DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL IS NULL) AND (DELIVERED_AT IS NULL OR PICKED_UP_AT IS NULL OR DELIVERED_AT >= PICKED_UP_AT)"),
  _ck(_t, 'MANUAL_DELIVERY', '수기 도착 3칸(근거, 입력 일시, 입력 관리자)은 함께 NULL이거나 함께 NOT NULL이고, NOT NULL이면 `DELIVERED_AT` NOT NULL (DC-70 A)',
      '(MANUAL_DELIVERY_BASIS_CN IS NULL) = (MANUAL_DELIVERY_INPUT_AT IS NULL) AND (MANUAL_DELIVERY_INPUT_AT IS NULL) = (MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID IS NULL) AND (MANUAL_DELIVERY_INPUT_AT IS NULL OR DELIVERED_AT IS NOT NULL)'),
  _ck(_t, 'FREIGHT', '운임 4칸(운임표, 기본, 할증, 부담 주체)은 함께 NULL이거나 함께 NOT NULL', '((COURIER_RATE_ID IS NULL) + (BASE_FREIGHT_AMT IS NULL) + (SURCHARGE_FREIGHT_AMT IS NULL) + (FREIGHT_BEARER_CD IS NULL)) IN (0, 4)'), _m],
 [_ix(_t, 'PICKUP_ID', 'PICKUP_ID', '(FK)'), _ix(_t, 'EXTERNAL_VENDOR_ID', 'EXTERNAL_VENDOR_ID', '(FK)'), _ix(_t, 'COURIER_RATE_ID', 'COURIER_RATE_ID', '(FK)'),
  _ix(_t, 'MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID', 'MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID', '(FK, DC-196 A)'), _ix(_t, 'STATUS_EVENT_OCCURRED_AT', 'PICKUP_WAYBILL_STATUS_CD, STATUS_EVENT_OCCURRED_AT', '(추적 멈춤 감지)'), _mi])

# ---------------------------------------------------------------- 회수 운송장 상품 (DC-244 A, DC-250 A)
_t = 'DLV_PICKUP_WAYBILL_ITEM'
def _gen(p, ko, en, e, desc): return (p, ko, en, QTY, 'Y', '', '생성 컬럼 (VIRTUAL)', f'`GENERATED ALWAYS AS ({e}) VIRTUAL`. {desc}')
_apply(_t, 29, 'DC-238 A, DC-244 A, DC-250 A', [
 ('식별', ['PICKUP_WAYBILL_ID', 'PICKUP_REQUEST_ITEM_ID',
   ('PREVIOUS_PICKUP_WAYBILL_ID', '이전 회수 운송장 식별 번호', 'Previous Pickup Waybill Identifier', ID, 'Y', '', '복합 FK', '방문에 실패한 어느 박스를 다시 접수했는지. (이전 운송장, 요청 상품)이 이 표의 행을 가리킨다. 회수 실패나 송장 취소인 운송장이어야 한다 (앱 검사, DC-248 A).')]),
 ('접수', ['BOOKED_QTY']),
 ('세기', [('COUNTED_QTY', '창고에서 센 수량', 'Counted Quantity', QTY, 'Y', '', 'CK (>= 0)', '박스에 실제로 든 수량. NULL이면 아직 세지 않음. 도착했거나 분실로 확정된 박스만 센다 (DC-244 A).'),
   cd('COUNT_METHOD_CD', '세기 방법 코드', 'Count Method Code', 'Y', '바코드 스캔, 수기 확인, 박스 분실. 박스 분실이면 센 수량은 0 (CK).'), _ts('COUNTED_AT', '수량 확인 일시', 'Counted At', '박스 도착 일시와 다르다. 센 수량과 함께 채운다 (CK).'),
   _adm('COUNTED_BY_ADMIN_USER_ID', '수량 확인 관리자 식별 번호', 'Counted By Administrator Identifier', '센 수량과 함께 채운다 (CK).')]),
 ('차이', [_gen('SHORTAGE_QTY', '부족 수량', 'Shortage Quantity (Generated)', 'GREATEST(BOOKED_QTY - COUNTED_QTY, 0)', '접수 수량 − 센 수량, 음수면 0. 세기 전에는 NULL.'),
   _gen('EXCESS_QTY', '이 박스의 초과 수량', 'Excess Quantity (Generated)', 'GREATEST(COUNTED_QTY - BOOKED_QTY, 0)', '센 수량 − 접수 수량, 음수면 0. 다른 박스 몫이 섞였을 수 있다.'),
   qty('COURIER_LOST_QTY', '택배사 분실 수량', 'Courier Lost Quantity', '부족한 수량 중 배상 청구 대상. 분실 + 미동봉 + 다른 박스 <= 부족 (CK).'), qty('NOT_PACKED_QTY', '고객 미동봉 수량', 'Not Packed Quantity', '고객이 넣지 않은 수량. 새 반품으로 받는다.'),
   qty('OTHER_BOX_QTY', '다른 박스에서 나온 수량', 'Found in Other Box Quantity', '미도착으로 잘못 세지 않게 한다.'), qty('COURIER_DAMAGED_QTY', '운송 중 훼손 수량', 'Courier Damaged Quantity', '센 수량 이하 (CK). 배상 청구 대상.'),
   _ts('DIFFERENCE_RESOLVED_AT', '차이 확정 일시', 'Difference Resolved At', '분실 + 미동봉 + 다른 박스 = 부족일 때만 (CK).'), _adm('DIFFERENCE_RESOLVED_BY_ADMIN_USER_ID', '차이 확정 관리자 식별 번호', 'Difference Resolved By Administrator Identifier', '확정 일시와 함께 채운다 (CK).')]),
 ('사고', [('LOSS_PICKUP_WAYBILL_ACCIDENT_ID', '분실 사고 식별 번호', 'Loss Pickup Waybill Accident Identifier', ID, 'Y', '', '복합 FK', '(사고, 회수 운송장)으로 가리켜 다른 박스의 사고면 DB가 거절한다. 분실 1 이상일 때만 (CK). 한 번 넣으면 바꾸지 않는다 (DC-250 A).'),
   ('DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID', '훼손 사고 식별 번호', 'Damage Pickup Waybill Accident Identifier', ID, 'Y', '', '복합 FK', '분실 사고와 같은 방식. 훼손 1 이상일 때만이고 분실 사고와 다른 행이다 (CK). 분실과 훼손이 한 줄에 함께 있을 수 있다 (DC-250 A).')]),
 ('정정', [('PREVIOUS_COUNTED_QTY', '정정 직전 센 수량', 'Previous Counted Quantity', QTY, 'Y', '', 'CK (>= 0)', '정정 4칸은 함께 채우고 지금 센 수량과 다르다 (CK). 두 번 고치면 직전 값만 남고 그 전 값은 데이터 변경 로그에 있다.'),
   _ts('COUNT_CORRECTED_AT', '센 수량 정정 일시', 'Count Corrected At'), _adm('COUNT_CORRECTED_BY_ADMIN_USER_ID', '센 수량 정정 관리자 식별 번호', 'Count Corrected By Administrator Identifier'), _vc('COUNT_CORRECTION_REASON_CN', '센 수량 정정 사유', 'Count Correction Reason', 167)]),
 ('동시 갱신', [rowver()])],
 [_ck(_t, 'COUNTED', '센 수량, 세기 방법, 수량 확인 일시, 확인 관리자는 함께 NULL이거나 함께 NOT NULL (DC-250 A)', '((COUNTED_QTY IS NULL) + (COUNT_METHOD_CD IS NULL) + (COUNTED_AT IS NULL) + (COUNTED_BY_ADMIN_USER_ID IS NULL)) IN (0, 4)'),
  _ck(_t, 'SHORTAGE', '분실 + 미동봉 + 다른 박스 <= 부족 수량. 세기 전에는 모두 0 (DC-250 A)', 'COURIER_LOST_QTY + NOT_PACKED_QTY + OTHER_BOX_QTY <= COALESCE(SHORTAGE_QTY, 0)'),
  _ck(_t, 'RESOLVED', '차이 확정 일시와 확정 관리자는 함께 NULL이거나 함께 NOT NULL. 확정하면 분실 + 미동봉 + 다른 박스 = 부족 수량이고 세기를 마친 줄 (DC-250 A)',
      '(DIFFERENCE_RESOLVED_AT IS NULL) = (DIFFERENCE_RESOLVED_BY_ADMIN_USER_ID IS NULL) AND (DIFFERENCE_RESOLVED_AT IS NULL OR (COUNTED_QTY IS NOT NULL AND COURIER_LOST_QTY + NOT_PACKED_QTY + OTHER_BOX_QTY = SHORTAGE_QTY))'),
  _ck(_t, 'DAMAGED', '훼손 <= 센 수량. 세기 전에는 0', 'COURIER_DAMAGED_QTY <= COALESCE(COUNTED_QTY, 0)'),
  _ck(_t, 'BOX_LOST', '세기 방법이 박스 분실이면 센 수량 0. NULL이면 통과', "COUNT_METHOD_CD IS NULL OR COUNT_METHOD_CD <> 'BOX_LOST' OR COUNTED_QTY = 0"),
  _ck(_t, 'ACCIDENT', '분실 사고는 분실 1 이상, 훼손 사고는 훼손 1 이상일 때만이고 두 사고는 서로 다른 행 (DC-250 A)',
      '(LOSS_PICKUP_WAYBILL_ACCIDENT_ID IS NULL OR COURIER_LOST_QTY >= 1) AND (DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID IS NULL OR COURIER_DAMAGED_QTY >= 1) AND (LOSS_PICKUP_WAYBILL_ACCIDENT_ID IS NULL OR DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID IS NULL OR LOSS_PICKUP_WAYBILL_ACCIDENT_ID <> DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID)'),
  _ck(_t, 'COUNT_CORRECTED', '정정 4칸은 함께 NULL이거나 함께 NOT NULL. NOT NULL이면 센 수량이 있고 직전 값과 다르다 (DC-250 A)',
      '((PREVIOUS_COUNTED_QTY IS NULL) + (COUNT_CORRECTED_AT IS NULL) + (COUNT_CORRECTED_BY_ADMIN_USER_ID IS NULL) + (COUNT_CORRECTION_REASON_CN IS NULL)) IN (0, 4) AND (PREVIOUS_COUNTED_QTY IS NULL OR (COUNTED_QTY IS NOT NULL AND PREVIOUS_COUNTED_QTY <> COUNTED_QTY))'),
  _ck(_t, 'PREVIOUS_PICKUP_WAYBILL_ID', '이전 회수 운송장은 이 운송장과 다르다. NULL이면 통과', 'PREVIOUS_PICKUP_WAYBILL_ID IS NULL OR PREVIOUS_PICKUP_WAYBILL_ID <> PICKUP_WAYBILL_ID')],
 [('복합 FK (`PREVIOUS_PICKUP_WAYBILL_ID`, `PICKUP_REQUEST_ITEM_ID`) → 이 표의 PK. 같은 요청 상품의 이전 박스만 (DC-250 A)', [('FK', f'FK_{_t}_PREVIOUS', 'PREVIOUS_PICKUP_WAYBILL_ID, PICKUP_REQUEST_ITEM_ID', _t, 'PICKUP_WAYBILL_ID, PICKUP_REQUEST_ITEM_ID')]),
  ('복합 FK (`LOSS_PICKUP_WAYBILL_ACCIDENT_ID`, `PICKUP_WAYBILL_ID`) → `DLV_PICKUP_WAYBILL_ACCIDENT` (DC-250 A)', [('FK', f'FK_{_t}_LOSS_ACCIDENT', 'LOSS_PICKUP_WAYBILL_ACCIDENT_ID, PICKUP_WAYBILL_ID', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'PICKUP_WAYBILL_ACCIDENT_ID, PICKUP_WAYBILL_ID')]),
  ('복합 FK (`DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID`, `PICKUP_WAYBILL_ID`) → `DLV_PICKUP_WAYBILL_ACCIDENT` (DC-250 A)', [('FK', f'FK_{_t}_DAMAGE_ACCIDENT', 'DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID, PICKUP_WAYBILL_ID', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'PICKUP_WAYBILL_ACCIDENT_ID, PICKUP_WAYBILL_ID')]),
  _ix(_t, 'PICKUP_REQUEST_ITEM_ID', 'PICKUP_REQUEST_ITEM_ID', '(FK, PK 두 번째 컬럼)'), _ix(_t, 'PREVIOUS', 'PREVIOUS_PICKUP_WAYBILL_ID, PICKUP_REQUEST_ITEM_ID', '(FK)'),
  _ix(_t, 'LOSS_ACCIDENT', 'LOSS_PICKUP_WAYBILL_ACCIDENT_ID, PICKUP_WAYBILL_ID', '(FK)'), _ix(_t, 'DAMAGE_ACCIDENT', 'DAMAGE_PICKUP_WAYBILL_ACCIDENT_ID, PICKUP_WAYBILL_ID', '(FK)'),
  _ix(_t, 'COUNTED_BY_ADMIN_USER_ID', 'COUNTED_BY_ADMIN_USER_ID', '(FK)'), _ix(_t, 'RESOLVED_BY_ADMIN_USER_ID', 'DIFFERENCE_RESOLVED_BY_ADMIN_USER_ID', '(FK)'), _ix(_t, 'CORRECTED_BY_ADMIN_USER_ID', 'COUNT_CORRECTED_BY_ADMIN_USER_ID', '(FK)'),
  _ix(_t, 'COUNTED_AT_RESOLVED_AT', 'COUNTED_AT, DIFFERENCE_RESOLVED_AT', '(세기·차이 확정 지연 감시)')])

# ---------------------------------------------------------------- 택배사 운임표 (DC-252 A)
_VER = [_adm('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', '이 행을 넣은 사람.', 'N'),
  _adm('VERIFIED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', 'Verified By Administrator Identifier', '등록자가 아닌 관리자 (CK). 확인 전 행은 쓰지 않는다.'),
  _ts('VERIFIED_AT', '확인 일시', 'Verified At', '확인 관리자, 확인한 행 버전과 함께 채운다 (CK).'),
  ('VERIFIED_ROW_VER', '확인한 행 버전', 'Verified Row Version', 'BIGINT', 'Y', '', '', '확인할 때의 행 버전. 지금 행 버전과 같아야 한다 (CK). 확인한 뒤 고치려면 확인 3칸을 비우거나 다시 확인한다.')]
def _verck(tn): return _ck(tn, 'VERIFIED', '확인 관리자·확인 일시·확인한 행 버전은 함께 NULL이거나 함께 NOT NULL. NOT NULL이면 등록자와 다른 사람이고 확인한 행 버전 = 지금 행 버전',
    '((VERIFIED_BY_ADMIN_USER_ID IS NULL) + (VERIFIED_AT IS NULL) + (VERIFIED_ROW_VER IS NULL)) IN (0, 3) AND (VERIFIED_BY_ADMIN_USER_ID IS NULL OR (VERIFIED_BY_ADMIN_USER_ID <> REGISTERED_BY_ADMIN_USER_ID AND VERIFIED_ROW_VER = ROW_VER))')
_t = 'DLV_COURIER_RATE'
_apply(_t, 34, 'DC-239 A, DC-252 A', [
 ('식별', ['COURIER_RATE_ID']),
 ('계약', [dict(n='EXTERNAL_VENDOR_ID', cons=f'FK → `{VENDOR}`'), _vc('COURIER_CONTRACT_NO', '택배사 계약 번호', 'Courier Contract Number', 50, '같은 택배사와 다시 계약하면 구분한다. 형식은 [확인 필요: 택배사 계약].', 'N')]),
 ('조건', [dict(n='SHIP_PICKUP_TYPE_CD', cons='CK (값 목록)'), dict(n='DELIVERY_SERVICE_TYPE_CD', cons='CK (값 목록)'), dict(n='BOX_SIZE_CD', cons='CK (값 목록)'), dict(n='REMOTE_AREA_CD', cons='CK (값 목록)'),
   ('MIN_WEIGHT_GRAM_VAL', '무게 하한 (그램, 초과)', 'Minimum Weight in Grams (Exclusive)', QTY, 'N', '0', 'CK (>= 0)', '"하한 초과, 상한 이하"인 박스에 쓴다. 5,000g은 0~5,000 구간이다 (DC-252 A).'),
   ('MAX_WEIGHT_GRAM_VAL', '무게 상한 (그램, 이하)', 'Maximum Weight in Grams (Inclusive)', QTY, 'Y', '', '', '하한보다 크다 (CK). NULL이면 제한 없음.')]),
 ('금액', ['BASE_FREIGHT_AMT', 'SURCHARGE_FREIGHT_AMT', amt('COURIER_RETURN_FREIGHT_AMT', '반송 운임', 'Courier Return Freight Amount', '고객이 받지 않아 되돌아온 박스의 비용. 출고 행이면 NOT NULL, 회수 행이면 NULL (CK).', 'Y', ''),
   yn('VAT_INCLUDED_YN', '부가세 포함 여부', 'VAT Included Flag', 'N', '금액에 부가세가 들어 있는지. 청구서와 비교할 때 두 쪽을 공급가로 맞춘다.')]),
 ('적용 기간', [dict(n='APPLY_START_DT', cons=''), dict(n='APPLY_END_DT', desc='NULL이면 계속 적용. 같은 조건에서 기간과 무게 구간이 함께 겹치는 행은 택배사 행을 잠근 뒤 앱이 막고 매일 검증이 다시 본다. 이미 쓴 단가는 종료 일자만 앞당길 수 있다 (DC-252 A).')]),
 ('변경', [fk('PREVIOUS_COURIER_RATE_ID', '이전 운임표 식별 번호', 'Previous Courier Rate Identifier', _t, 'Y', '', '얼마에서 얼마로 바뀌었는지. 만들 때만 넣는다. 자기 행을 가리키지 않는지는 앱 검사와 매일 검증이 본다.'),
   cd('RATE_CHANGE_REASON_CD', '운임 변경 사유 코드', 'Rate Change Reason Code', n=30, desc='최초 등록, 재계약, 단가 조정, 입력 정정. 입력 정정이면 이전 운임표를 가리키고, 가리킨 행은 새 운송장에 쓰지 않는다 (앱 검사, DC-252 A).'),
   _vc('RATE_CHANGE_REASON_CN', '운임 변경 상세 사유', 'Rate Change Reason Detail', 334, '입력 정정이면 NOT NULL (CK).')]),
 ('근거', [_vc('CONTRACT_DOCUMENT_REF_VAL', '계약 근거 문서 참조 값', 'Contract Document Reference', 200, '정산 분쟁 때 볼 계약서. NULL이면 화면에 가정으로 보인다.')]),
 ('확인', _VER + [_ts('FIRST_APPLIED_AT', '최초 적용 일시', 'First Applied At', '운송장이 이 단가를 처음 쓴 때. 값이 있으면 금액과 조건을 고치지 못한다 (앱 검사).')]), ('동시 갱신', [rowver()])],
 [_ck(_t, 'APPLY_PERIOD', '적용 종료 일자는 시작 일자 이후 (NULL이면 통과)', 'APPLY_END_DT IS NULL OR APPLY_END_DT >= APPLY_START_DT'),
  _ck(_t, 'WEIGHT', '무게 상한은 하한보다 크다 (NULL이면 통과)', 'MAX_WEIGHT_GRAM_VAL IS NULL OR MAX_WEIGHT_GRAM_VAL > MIN_WEIGHT_GRAM_VAL'),
  _ck(_t, 'SURCHARGE_NONE', '지역 구분이 해당 없음이면 할증 운임 0', "REMOTE_AREA_CD <> 'NONE' OR SURCHARGE_FREIGHT_AMT = 0"),
  _ck(_t, 'RETURN_FREIGHT', '구분이 출고 ⇔ 반송 운임 NOT NULL', "(SHIP_PICKUP_TYPE_CD = 'SHIP') = (COURIER_RETURN_FREIGHT_AMT IS NOT NULL)"),
  _ck(_t, 'INPUT_CORRECTION', '변경 사유가 입력 정정이면 상세 사유 NOT NULL', "RATE_CHANGE_REASON_CD <> 'INPUT_CORRECTION' OR RATE_CHANGE_REASON_CN IS NOT NULL"), _verck(_t)],
 [('UK `UK_DLV_COURIER_RATE_CONDITION` (함수 UK: `EXTERNAL_VENDOR_ID`, 계약 번호, 출고·회수, 배송 서비스, 박스, 지역, 무게 하한, 시작 일자, 이전 운임표(없으면 0), 삭제되지 않음). 이전 운임표가 들어 있어 같은 기간의 정정 행을 넣을 수 있다 (DC-252 A). 택배사 FK 인덱스를 겸한다',
   [('UK', f'UK_{_t}_CONDITION', 'EXTERNAL_VENDOR_ID, COURIER_CONTRACT_NO, SHIP_PICKUP_TYPE_CD, DELIVERY_SERVICE_TYPE_CD, BOX_SIZE_CD, REMOTE_AREA_CD, MIN_WEIGHT_GRAM_VAL, APPLY_START_DT, (COALESCE(PREVIOUS_COURIER_RATE_ID, 0)), (CASE WHEN DELETED_AT IS NULL THEN 1 END)')]),
  ('UK `UK_DLV_COURIER_RATE_CORRECTION` (함수 UK: 입력 정정이면 이전 운임표). 한 행을 두 갈래로 정정하지 못한다 (DC-252 A)', [('UK', f'UK_{_t}_CORRECTION', "(CASE WHEN RATE_CHANGE_REASON_CD = 'INPUT_CORRECTION' THEN PREVIOUS_COURIER_RATE_ID END)")]),
  _ix(_t, 'PREVIOUS_COURIER_RATE_ID', 'PREVIOUS_COURIER_RATE_ID', '(FK)'), _ix(_t, 'REGISTERED_BY_ADMIN_USER_ID', 'REGISTERED_BY_ADMIN_USER_ID', '(FK)'), _ix(_t, 'VERIFIED_BY_ADMIN_USER_ID', 'VERIFIED_BY_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 도서산간 우편번호 기준표 (DC-253 B, DC-254 A)
_t = 'DLV_REMOTE_AREA_POSTCODE'
def _yn2(p, ko, en, desc): return (p, ko, en, YN, 'Y', '', 'CK (Y/N)', desc)
_un = '근거 출처가 확인 필요이면 NULL, 다른 출처이면 NOT NULL (CK).'
_apply(_t, 31, 'DC-239 A, DC-253 B, DC-254 A~DC-256 A, DC-265 A', [
 ('식별', ['REMOTE_AREA_POSTCODE_ID']),
 ('지역', [dict(n='POSTAL_CODE_VAL', cons='CK (숫자 5자리)'), _vc('LEGAL_DONG_CD', '법정동 코드', 'Legal Dong Code', 10, '숫자 10자리 (CK). NULL이면 우편번호 전체. 한 우편번호에 육지와 섬이 섞인 예외를 적는다. 고르는 순서는 우편번호 + 법정동 행 → 우편번호 전체 행 (DC-254 A).'),
   dict(n='REMOTE_AREA_CD', null='Y', desc=_un + ' 해당 없음은 법정동을 적은 예외 행에만 쓴다 (CK, DC-254 A).'), _vc('REGION_NM', '지역 이름', 'Region Name', 100, '관리자가 번호만 보고 틀리지 않게 적는다.', 'N')]),
 ('적용 기간', [dict(n='APPLY_START_DT', cons=''), dict(n='APPLY_END_DT', desc='NULL이면 계속 적용. 같은 우편번호와 법정동의 기간 겹침은 앱이 막고 매일 검증이 다시 본다.')]),
 ('배송 조건', [_yn2('DELIVERY_AVAILABLE_YN', '배송 가능 여부', 'Delivery Available Flag', _un), _yn2('PICKUP_AVAILABLE_YN', '회수 가능 여부', 'Pickup Available Flag', _un + ' 회수가 안 되면 고객 직접 발송을 안내한다.'),
   cd('UNAVAILABLE_REASON_CD', '배송·회수 불가 사유 코드', 'Unavailable Reason Code', 'Y', '배송과 회수 중 하나라도 N이면 NOT NULL, 아니면 NULL (CK).', n=30),
   ('DELIVERY_ADDITIONAL_DAY_CNT', '배송 추가 소요일 수', 'Additional Delivery Days', QTY, 'Y', '', '', _un + ' 0~30, 배송 불가면 0 (CK).'),
   ('PICKUP_ADDITIONAL_DAY_CNT', '회수 추가 소요일 수', 'Additional Pickup Days', QTY, 'Y', '', '', _un + ' 0~30, 회수 불가면 0 (CK).'),
   _yn2('GUARANTEED_ARRIVAL_AVAILABLE_YN', '도착 보장 가능 여부', 'Guaranteed Arrival Available Flag', _un + ' 배송 불가면 N (CK).')]),
 ('근거', [cd('BASIS_SOURCE_CD', '근거 출처 코드', 'Basis Source Code', n=30, desc='택배사 계약, 택배사 고지, 가정, 확인 필요. 실제 주문에는 계약과 고지이고 다른 관리자가 확인한 행만 쓴다. 가정은 시연 설정에서만 쓴다 (DC-253 B).'),
   _vc('BASIS_DOCUMENT_REF_VAL', '근거 문서 참조 값', 'Basis Document Reference', 200, '택배사 기준표 버전, 계약서. 출처가 계약·고지면 NOT NULL (CK).'), 'BASIS_DESC', _dt('BASIS_VERIFIED_DT', '근거 확인 일자', 'Basis Checked Date', '근거를 마지막으로 확인한 날. 오래된 행을 찾는다.', 'N')]),
 ('확인', _VER), ('동시 갱신', [rowver()])],
 [_digits(_t, 'LEGAL_DONG_CD', 10), _ck(_t, 'APPLY_PERIOD', '적용 종료 일자는 시작 일자 이후 (NULL이면 통과)', 'APPLY_END_DT IS NULL OR APPLY_END_DT >= APPLY_START_DT'),
  _ck(_t, 'UNVERIFIED', '근거 출처가 확인 필요이면 구분·배송 가능·회수 가능·추가 소요일 2개·도착 보장이 모두 NULL, 다른 출처이면 모두 NOT NULL (DC-253 B)',
      "((REMOTE_AREA_CD IS NULL) + (DELIVERY_AVAILABLE_YN IS NULL) + (PICKUP_AVAILABLE_YN IS NULL) + (DELIVERY_ADDITIONAL_DAY_CNT IS NULL) + (PICKUP_ADDITIONAL_DAY_CNT IS NULL) + (GUARANTEED_ARRIVAL_AVAILABLE_YN IS NULL)) = (CASE WHEN BASIS_SOURCE_CD = 'UNVERIFIED' THEN 6 ELSE 0 END)"),
  _ck(_t, 'NONE_LEGAL_DONG', '구분이 해당 없음이면 `LEGAL_DONG_CD` NOT NULL (NULL이면 통과, DC-254 A)', "REMOTE_AREA_CD IS NULL OR REMOTE_AREA_CD <> 'NONE' OR LEGAL_DONG_CD IS NOT NULL"),
  _ck(_t, 'UNAVAILABLE_REASON', '배송이나 회수가 N ⇔ `UNAVAILABLE_REASON_CD` NOT NULL. 확인 필요 행은 NULL', "(COALESCE(DELIVERY_AVAILABLE_YN, 'Y') = 'N' OR COALESCE(PICKUP_AVAILABLE_YN, 'Y') = 'N') = (UNAVAILABLE_REASON_CD IS NOT NULL)"),
  _ck(_t, 'ADDITIONAL_DAY', '추가 소요일은 0~30이고 배송 불가면 배송 쪽 0, 회수 불가면 회수 쪽 0 (NULL이면 통과)',
      "(DELIVERY_ADDITIONAL_DAY_CNT IS NULL OR (DELIVERY_ADDITIONAL_DAY_CNT BETWEEN 0 AND 30 AND (DELIVERY_AVAILABLE_YN = 'Y' OR DELIVERY_ADDITIONAL_DAY_CNT = 0))) AND (PICKUP_ADDITIONAL_DAY_CNT IS NULL OR (PICKUP_ADDITIONAL_DAY_CNT BETWEEN 0 AND 30 AND (PICKUP_AVAILABLE_YN = 'Y' OR PICKUP_ADDITIONAL_DAY_CNT = 0)))"),
  _ck(_t, 'GUARANTEED_ARRIVAL', '배송 불가면 도착 보장 N (NULL이면 통과)', "GUARANTEED_ARRIVAL_AVAILABLE_YN IS NULL OR GUARANTEED_ARRIVAL_AVAILABLE_YN = 'N' OR DELIVERY_AVAILABLE_YN = 'Y'"),
  _ck(_t, 'BASIS_DOCUMENT', '출처가 택배사 계약·고지면 `BASIS_DOCUMENT_REF_VAL` NOT NULL (DC-253 B)', "BASIS_SOURCE_CD NOT IN ('COURIER_CONTRACT', 'COURIER_NOTICE') OR BASIS_DOCUMENT_REF_VAL IS NOT NULL"), _verck(_t)],
 [("UK `UK_DLV_REMOTE_AREA_POSTCODE_REGION` (함수 UK: 우편번호, 법정동 코드(없으면 빈 글자), 시작 일자, 삭제되지 않음, DC-254 A)", [('UK', f'UK_{_t}_REGION', "POSTAL_CODE_VAL, (COALESCE(LEGAL_DONG_CD, '')), APPLY_START_DT, (CASE WHEN DELETED_AT IS NULL THEN 1 END)")]),
  _ix(_t, 'REGISTERED_BY_ADMIN_USER_ID', 'REGISTERED_BY_ADMIN_USER_ID', '(FK)'), _ix(_t, 'VERIFIED_BY_ADMIN_USER_ID', 'VERIFIED_BY_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 회수 상태 이력 (DC-262 A)
_t = 'DLV_PICKUP_STATUS_HIST'
_cnt = lambda p, ko, en, desc='': (p, ko, en, QTY, 'Y', '', 'CK (>= 0)', desc or '접수 대상 행이면 NOT NULL, 요청 대상 행이면 NULL (CK, DC-262 A).')
_RQ = "'PICKUP_READY', 'PICKUP_BOOKED', 'PICKUP_FAILED', 'ARRIVAL_CHECKING', 'PICKUP_COMPLETED', 'CANCELED'"; _PK = "'PICKUP_REQUESTED', 'PICKUP_FAILED', 'IN_TRANSIT', 'DELIVERED', 'CANCELED', 'LOST', 'CLOSED_MIXED'"
_apply(_t, 29, 'DC-257 A, DC-258 A, DC-260 A, DC-262 A', [
 ('식별', ['PICKUP_STATUS_HIST_ID']), ('대상', ['PICKUP_REQUEST_ID', 'PICKUP_ID', 'TARGET_ROW_VER']),
 ('변경', [dict(n='HISTORY_EVENT_TYPE_CD', desc='최초 생성, 상태 전이, 정정에 회수지 변경과 접수 연결을 더해 5개다. 두 사건은 요청 대상이고 상태가 바뀌지 않는다 (CK, DC-262 A).'), 'BEFORE_STATUS_CD', 'AFTER_STATUS_CD', 'PICKUP_STATUS_CHANGE_REASON_CD', 'CHANGE_REASON_CN', 'CHANGED_AT',
   ('CHANGED_ITEMS_JSON', '바뀐 회수지 항목 이름 목록', 'Changed Item Names', 'JSON', 'Y', '', '', '회수지 변경이면 NOT NULL, 다른 사건이면 NULL (CK). 항목 이름만 적고 주소 같은 값은 적지 않는다 (DC-257 A).')]),
 ('판정 당시 박스 수', [_cnt('VALID_WAYBILL_CNT', '판정 당시 유효 박스 수', 'Valid Waybill Count at Decision'), _cnt('ARRIVED_WAYBILL_CNT', '판정 당시 도착 박스 수', 'Arrived Waybill Count at Decision'),
   _cnt('LOST_WAYBILL_CNT', '판정 당시 분실 박스 수', 'Lost Waybill Count at Decision'), _cnt('FAILED_WAYBILL_CNT', '판정 당시 회수 실패 박스 수', 'Failed Waybill Count at Decision', '도착 + 분실 + 회수 실패 <= 유효 (CK, DC-262 A).')]),
 ('원인', [dict(n='SOURCE_PICKUP_ID', add='접수 연결이면 연결한 접수다 (CK, DC-260 A).'), fk('SOURCE_PICKUP_REQUEST_ITEM_ID', '원인 회수 요청 상품 식별 번호', 'Source Pickup Request Item Identifier', 'DLV_PICKUP_REQUEST_ITEM', 'Y', '', '회수 완료를 정한 마지막 상품 (DC-262 A).'),
   'SOURCE_PICKUP_WAYBILL_ID', 'SOURCE_PICKUP_TRACKING_EVENT_ID', 'SOURCE_PICKUP_WAYBILL_ACCIDENT_ID', 'BATCH_RUN_ID']), ('정정', ['CORRECTED_PICKUP_STATUS_HIST_ID', 'STATUS_CORRECTION_TYPE_CD'])],
 [_ck(_t, 'TARGET', '`PICKUP_REQUEST_ID`와 `PICKUP_ID` 중 정확히 하나만 NOT NULL (선행 6)', '(PICKUP_REQUEST_ID IS NULL) + (PICKUP_ID IS NULL) = 1'),
  _ck(_t, 'STATUS', '전·후 상태 값: 요청 대상이면 회수 요청 상태 6개, 접수 대상이면 회수 접수 상태 7개 (`BEFORE_STATUS_CD`가 NULL이면 통과)',
      f"(PICKUP_REQUEST_ID IS NOT NULL AND AFTER_STATUS_CD IN ({_RQ}) AND (BEFORE_STATUS_CD IS NULL OR BEFORE_STATUS_CD IN ({_RQ}))) OR (PICKUP_ID IS NOT NULL AND AFTER_STATUS_CD IN ({_PK}) AND (BEFORE_STATUS_CD IS NULL OR BEFORE_STATUS_CD IN ({_PK})))"),
  _ck(_t, 'EVENT', '최초 생성 ⇔ `BEFORE_STATUS_CD` NULL. 상태 전이이면 전 ≠ 후. 회수지 변경·접수 연결이면 요청 대상이고 전 = 후. 접수 연결이면 `SOURCE_PICKUP_ID` NOT NULL (DC-262 A)',
      "(HISTORY_EVENT_TYPE_CD = 'CREATED') = (BEFORE_STATUS_CD IS NULL) AND (HISTORY_EVENT_TYPE_CD <> 'STATUS_CHANGED' OR BEFORE_STATUS_CD <> AFTER_STATUS_CD) AND (HISTORY_EVENT_TYPE_CD NOT IN ('SENDER_ADDRESS_CHANGED', 'PICKUP_LINKED') OR (PICKUP_REQUEST_ID IS NOT NULL AND BEFORE_STATUS_CD = AFTER_STATUS_CD)) AND (HISTORY_EVENT_TYPE_CD <> 'PICKUP_LINKED' OR SOURCE_PICKUP_ID IS NOT NULL)"),
  _ck(_t, 'CORRECTION', '정정 ⇔ `CORRECTED_PICKUP_STATUS_HIST_ID`, `STATUS_CORRECTION_TYPE_CD` 둘 다 NOT NULL, 아니면 둘 다 NULL (DC-147 A)',
      "(HISTORY_EVENT_TYPE_CD = 'CORRECTION') = (CORRECTED_PICKUP_STATUS_HIST_ID IS NOT NULL) AND (CORRECTED_PICKUP_STATUS_HIST_ID IS NULL) = (STATUS_CORRECTION_TYPE_CD IS NULL)"),
  _ck(_t, 'CHANGED_ITEMS_JSON', '회수지 변경 ⇔ `CHANGED_ITEMS_JSON` NOT NULL (DC-262 A)', "(HISTORY_EVENT_TYPE_CD = 'SENDER_ADDRESS_CHANGED') = (CHANGED_ITEMS_JSON IS NOT NULL)"),
  _ck(_t, 'WAYBILL_CNT', '접수 대상이면 박스 수 4칸 NOT NULL, 요청 대상이면 모두 NULL. 도착 + 분실 + 회수 실패 <= 유효 (DC-262 A)',
      '((VALID_WAYBILL_CNT IS NULL) + (ARRIVED_WAYBILL_CNT IS NULL) + (LOST_WAYBILL_CNT IS NULL) + (FAILED_WAYBILL_CNT IS NULL)) = (CASE WHEN PICKUP_ID IS NULL THEN 4 ELSE 0 END) AND (VALID_WAYBILL_CNT IS NULL OR ARRIVED_WAYBILL_CNT + LOST_WAYBILL_CNT + FAILED_WAYBILL_CNT <= VALID_WAYBILL_CNT)'),
  _ck(_t, 'SOURCE', '접수 대상이면 `SOURCE_PICKUP_ID` NULL. `SOURCE_PICKUP_TRACKING_EVENT_ID`가 NOT NULL이면 `SOURCE_PICKUP_WAYBILL_ID` NOT NULL (DC-147 A)',
      '(PICKUP_ID IS NULL OR SOURCE_PICKUP_ID IS NULL) AND (SOURCE_PICKUP_TRACKING_EVENT_ID IS NULL OR SOURCE_PICKUP_WAYBILL_ID IS NOT NULL)')],
 [('UK1 (`PICKUP_REQUEST_ID`, `TARGET_ROW_VER`), UK2 (`PICKUP_ID`, `TARGET_ROW_VER`) (DC-147 A)', [('UK', f'UK_{_t}_REQUEST_ROW_VER', 'PICKUP_REQUEST_ID, TARGET_ROW_VER'), ('UK', f'UK_{_t}_PICKUP_ROW_VER', 'PICKUP_ID, TARGET_ROW_VER')]),
  ('IX (`PICKUP_REQUEST_ID`, `CHANGED_AT`), (`PICKUP_ID`, `CHANGED_AT`) (FK)', [('IX', f'IX_{_t}_REQUEST_CHANGED_AT', 'PICKUP_REQUEST_ID, CHANGED_AT'), ('IX', f'IX_{_t}_PICKUP_CHANGED_AT', 'PICKUP_ID, CHANGED_AT')]),
  _ix(_t, 'SOURCE_PICKUP_ID', 'SOURCE_PICKUP_ID', '(FK)'), _ix(_t, 'SOURCE_PICKUP_REQUEST_ITEM_ID', 'SOURCE_PICKUP_REQUEST_ITEM_ID', '(FK)'), _ix(_t, 'SOURCE_PICKUP_WAYBILL_ID', 'SOURCE_PICKUP_WAYBILL_ID', '(FK)'),
  _ix(_t, 'SOURCE_ACCIDENT', 'SOURCE_PICKUP_WAYBILL_ACCIDENT_ID', '(FK)'), _ix(_t, 'CORRECTED', 'CORRECTED_PICKUP_STATUS_HIST_ID', '(FK)'), _ix(_t, 'SOURCE_TRACKING_EVENT', 'SOURCE_PICKUP_TRACKING_EVENT_ID', '(값 참조)'), _ix(_t, 'BATCH_RUN_ID', 'BATCH_RUN_ID', '(값 참조)')])

# ---------------------------------------------------------------- 추적 이벤트 2개 (DC-263 A)
def _trk(tn, n, wb, st, prev, fail, extra):
    x = [
     _ck(tn, 'SOURCE', '출처가 택배사이면 `COURIER_EVENT_CD`, `COURIER_INGEST_CHANNEL_CD` NOT NULL. 다른 출처이면 `COURIER_INGEST_CHANNEL_CD`, `SOURCE_INTERFACE_LOG_ID`, `SOURCE_INTERFACE_REQUESTED_AT` NULL (DC-132 A)',
       "(EVENT_SOURCE_CD = 'COURIER' AND COURIER_EVENT_CD IS NOT NULL AND COURIER_INGEST_CHANNEL_CD IS NOT NULL) OR (EVENT_SOURCE_CD <> 'COURIER' AND COURIER_INGEST_CHANNEL_CD IS NULL AND SOURCE_INTERFACE_LOG_ID IS NULL AND SOURCE_INTERFACE_REQUESTED_AT IS NULL)"),
     _ck(tn, 'RECEIVE', '`SOURCE_INTERFACE_LOG_ID`, `SOURCE_INTERFACE_REQUESTED_AT`는 둘 다 NULL이거나 둘 다 NOT NULL. `DUPLICATE_RECEIVED_CNT = 0` ⇔ `LAST_DUPLICATE_RECEIVED_AT` NULL (DC-132 A)',
       '(SOURCE_INTERFACE_LOG_ID IS NULL) = (SOURCE_INTERFACE_REQUESTED_AT IS NULL) AND (DUPLICATE_RECEIVED_CNT = 0) = (LAST_DUPLICATE_RECEIVED_AT IS NULL)'),
     _ck(tn, 'DECISION', f'`{st}`가 NULL이면 판정은 반영이 아니다. 출처가 택배사이고 `{st}`가 NULL ⇔ 판정 `UNMAPPED_CODE` (DC-134 A, 반영 여부 칸은 판정과 늘 같아 뺌 DC-263 A)',
       f"({st} IS NOT NULL OR STATUS_DECISION_CD <> 'APPLIED') AND (EVENT_SOURCE_CD = 'COURIER' AND {st} IS NULL) = (STATUS_DECISION_CD = 'UNMAPPED_CODE')"),
     _ck(tn, 'CORRECTION', '출처가 관리자 정정이면 `CORRECTION_TARGET_TYPE_CD`, `CORRECTION_ACTION_CD`, `CORRECTION_REASON_CN` NOT NULL. 다른 출처이면 정정 6개 모두 NULL (DC-135 A, DC-136 A)',
       "(EVENT_SOURCE_CD = 'ADMIN_CORRECTION' AND CORRECTION_TARGET_TYPE_CD IS NOT NULL AND CORRECTION_ACTION_CD IS NOT NULL AND CORRECTION_REASON_CN IS NOT NULL) OR (EVENT_SOURCE_CD <> 'ADMIN_CORRECTION' AND CORRECTION_TARGET_TYPE_CD IS NULL AND CORRECTED_EVENT_ID IS NULL AND CORRECTED_EVENT_OCCURRED_AT IS NULL AND CORRECTION_ACTION_CD IS NULL AND CORRECTION_REASON_CN IS NULL AND CORRECTION_EVIDENCE_REF_VAL IS NULL)"),
     _ck(tn, 'CORRECTION_TARGET', '정정 대상이 보존 이벤트이면 대상 ID·발생 일시 NOT NULL, 운송장 기록이면 둘 다 NULL (NULL이면 통과). 조치가 이벤트 무효이면 대상은 보존 이벤트 (DC-135 A, DC-136 A)',
       "(CORRECTED_EVENT_ID IS NULL) = (CORRECTED_EVENT_OCCURRED_AT IS NULL) AND (CORRECTION_TARGET_TYPE_CD IS NULL OR (CORRECTION_TARGET_TYPE_CD = 'STORED_EVENT') = (CORRECTED_EVENT_ID IS NOT NULL)) AND (CORRECTION_ACTION_CD IS NULL OR CORRECTION_ACTION_CD <> 'INVALIDATE_EVENT' OR CORRECTION_TARGET_TYPE_CD = 'STORED_EVENT')"),
    ] + extra
    old = _BY2[tn]['cols']; grp = [(g, [c[0] for c in cs if c[0] != 'STATUS_APPLIED_YN']) for g, cs in old]
    ev = next(g for g in grp if 'COURIER_EVENT_CD' in g[1])[1]
    ev[ev.index('COURIER_EVENT_CD') + 1:ev.index('COURIER_EVENT_CD') + 1] = [_vc('COURIER_EVENT_NM', '택배사 이벤트 이름 (가린 값)', 'Courier Event Name (Masked)', 100, '택배사가 보낸 이름에서 사람 이름과 전화번호를 가린 뒤 저장한다. 모르는 코드가 와도 무슨 뜻인지 안다 (DC-263 A).')]
    ev[ev.index('EVENT_OCCURRED_AT')] = dict(n='EVENT_OCCURRED_AT', add='택배사 이벤트는 초 단위로 맞춰 저장한다. 소수점이 다른 같은 이벤트가 두 번 들어가지 않는다. 미래 시각이나 발번보다 오래된 시각은 이벤트로 저장하지 않고 연동 로그에 사유를 남긴다 (DC-263 A).')
    for g, cs in grp:
        if 'STATUS_DECIDED_AT' in cs: cs[cs.index('STATUS_DECIDED_AT')] = dict(n='STATUS_DECIDED_AT', add='먼저 일어난 이벤트가 늦게 오면 그 운송장의 모든 이벤트를 발생 순서로 다시 판정하고, 상태가 달라지면 출처가 시스템인 행을 하나 남긴다 (DC-263 A).')
    _apply(tn, n, 'DC-258 A, DC-263 A', grp, x,
     [(f'UK (`{wb}`, `EVENT_DEDUP_KEY_VAL`, `EVENT_OCCURRED_AT`) (중복 수신 방지). 파티션 키 `EVENT_OCCURRED_AT`이 들어 있어 파티션 테이블에 걸 수 있다 (DC-133 A)', [('UK', f'UK_{tn}_DEDUP', f'{wb}, EVENT_DEDUP_KEY_VAL, EVENT_OCCURRED_AT')]),
      _ix(tn, 'COURIER_EVENT_ID_VAL', f'{wb}, COURIER_EVENT_ID_VAL', '(같은 식별값 시각 변경 감지, DC-133 A)'), _ix(tn, 'CORRECTED_EVENT_ID', 'CORRECTED_EVENT_ID', '(값 참조)'), _ix(tn, 'DECISION_RECEIVED_AT', 'STATUS_DECISION_CD, RECEIVED_AT', '(대응 없는 코드 다시 판정·감시, DC-134 A)')], gone=('STATUS_APPLIED_YN',))
def _only(tn, n, st, val, cols, s):
    return _ck(tn, n, s, f"{st} IS NULL OR {st} = '{val}' OR (" + ' AND '.join(f'{c} IS NULL' for c in cols) + ')')
_t = 'DLV_SHIPMENT_TRACKING_EVENT'
_trk(_t, 40, 'SHIPMENT_WAYBILL_ID', 'WAYBILL_STATUS_CD', None, None, [
  _only(_t, 'DELIVERY_FAILED', 'WAYBILL_STATUS_CD', 'DELIVERY_FAILED', ('COURIER_FAILURE_REASON_CD', 'DELIVERY_FAILURE_REASON_CD', 'DELIVERY_ATTEMPT_NO', 'REDELIVERY_SCHEDULED_DT'), '대응 상태가 배송 실패가 아니면 실패 사유 2개·배달 차수·재배송 예정 일자 모두 NULL (대응 상태가 NULL이면 통과, DC-137 A)'),
  _only(_t, 'DELIVERED', 'WAYBILL_STATUS_CD', 'DELIVERED', ('RECEIPT_METHOD_CD', 'DELIVERY_PROOF_REF_VAL'), '대응 상태가 배송 완료가 아니면 수령 방법·인도 증빙 NULL (대응 상태가 NULL이면 통과, DC-138 A)')])
_t = 'DLV_PICKUP_TRACKING_EVENT'
_trk(_t, 38, 'PICKUP_WAYBILL_ID', 'PICKUP_WAYBILL_STATUS_CD', None, None, [
  _only(_t, 'PICKUP_FAILED', 'PICKUP_WAYBILL_STATUS_CD', 'PICKUP_FAILED', ('COURIER_FAILURE_REASON_CD', 'PICKUP_FAILURE_REASON_CD', 'PICKUP_ATTEMPT_NO', 'REVISIT_SCHEDULED_DT'), '대응 상태가 회수 실패가 아니면 실패 사유 2개·방문 차수·재방문 예정 일자 모두 NULL (대응 상태가 NULL이면 통과, DC-139 A)')])

# ---------------------------------------------------------------- 택배사 연동 로그 (DC-264 A)
_t = 'DLV_COURIER_INTERFACE_LOG'
_ec = lambda p, ko, en, desc='': (p, ko, en, QTY, 'Y', '', 'CK (>= 0)', desc or '추적 수신과 추적 조회만. 이벤트 수 4칸은 함께 채운다 (CK, DC-264 A).')
_apply(_t, 34, 'DC-258 A, DC-264 A, DC-266 A', [
 ('식별', ['COURIER_INTERFACE_LOG_ID', 'REQUESTED_AT', 'EXTERNAL_VENDOR_ID', dict(n='COURIER_API_TYPE_CD', desc='회수 접수 조회를 더해 8개다. 접수 응답을 잃으면 새로 접수하지 않고 먼저 조회한다 (DC-258 A).'), 'REQUEST_KEY_VAL',
   ('ATTEMPT_NO', '같은 키의 시도 차수', 'Attempt Number', QTY, 'N', '1', 'CK (>= 1)', '같은 요청 키로 몇 번째 부른 것인지 (DC-264 A).')]),
 ('결과', [dict(n='API_CALL_RESULT_CD', desc='부르기 전에 호출 중으로 저장하고 커밋한 뒤 응답을 받으면 고친다. 오래 호출 중인 행은 중단된 호출이다 (DC-264 A). 웹훅 수신이면 우리 쪽 처리 결과.'), 'HTTP_STATUS_VAL', 'COURIER_RESULT_CD', 'COURIER_RESULT_MESSAGE_CN', 'RESPONDED_AT', 'ELAPSED_MILLISECOND_CNT',
   cd('PROCESS_FAILURE_REASON_CD', '우리 쪽 처리 실패 사유 코드', 'Processing Failure Reason Code', 'Y', '서명 불일치, 형식 오류, 모르는 송장번호, 이상한 시각, 식별 값 불일치, 처리 오류 (DC-264 A).', n=30)]),
 ('웹훅', ['SIGNATURE_VERIFICATION_RESULT_CD', ('SENDER_IP', '웹훅 보낸 IP', 'Webhook Sender IP', 'VARCHAR(45)', 'Y', '', '', '추적 수신만 (CK). 서명에 실패한 웹훅은 본문 대신 해시와 이 값만 남긴다.'),
   ('BODY_HASH', '본문 해시', 'Body Hash', 'BINARY(32)', 'Y', '', '', 'SHA-256. 같으면 같은 본문의 재전송이다 (DC-264 A).')]),
 ('이벤트 수', [_ec('RECEIVED_EVENT_CNT', '받은 이벤트 수', 'Received Event Count', '추적 수신과 추적 조회만. 저장 + 중복 + 저장하지 않음과 같다 (CK, DC-264 A).'), _ec('STORED_EVENT_CNT', '새로 저장한 이벤트 수', 'Stored Event Count'), _ec('DUPLICATE_EVENT_CNT', '중복 이벤트 수', 'Duplicate Event Count'), _ec('REJECTED_EVENT_CNT', '저장하지 않은 이벤트 수', 'Rejected Event Count')]),
 ('대상', ['SHIPMENT_REQUEST_ID', 'SHIPMENT_WAYBILL_ID', 'PICKUP_REQUEST_ID', ref('PICKUP_ID', '관련 회수 접수 식별 번호', 'Related Pickup Identifier', desc='접수 결과를 모를 때 어느 접수를 불렀는지 (DC-258 A, DC-264 A).'), 'PICKUP_WAYBILL_ID', 'TRACKING_NO',
   ref('BATCH_RUN_ID', '배치 실행 식별 번호', 'Batch Run Identifier', desc='주기 조회가 부른 호출. `SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조.')]),
 ('원문 추적', ['EXTERNAL_LOG_TRACE_VAL'])],
 [_ck(_t, 'SIGNATURE', '연동 종류가 추적 수신 ⇔ `SIGNATURE_VERIFICATION_RESULT_CD` NOT NULL. 다른 종류이면 `SENDER_IP`도 NULL (DC-264 A)', "(COURIER_API_TYPE_CD = 'TRACKING_WEBHOOK') = (SIGNATURE_VERIFICATION_RESULT_CD IS NOT NULL) AND (SENDER_IP IS NULL OR COURIER_API_TYPE_CD = 'TRACKING_WEBHOOK')"),
  _ck(_t, 'SIDE', '출고 쪽(`SHIPMENT_REQUEST_ID`, `SHIPMENT_WAYBILL_ID`) 중 하나라도 NOT NULL이면 회수 쪽(`PICKUP_REQUEST_ID`, `PICKUP_ID`, `PICKUP_WAYBILL_ID`)은 모두 NULL. 모두 NULL이면 통과 (DC-95 A, DC-264 A)',
      '(SHIPMENT_REQUEST_ID IS NULL AND SHIPMENT_WAYBILL_ID IS NULL) OR (PICKUP_REQUEST_ID IS NULL AND PICKUP_ID IS NULL AND PICKUP_WAYBILL_ID IS NULL)'),
  _ck(_t, 'RESPONDED_AT', '응답 일시는 요청 일시 이후 (NULL이면 통과)', 'RESPONDED_AT IS NULL OR RESPONDED_AT >= REQUESTED_AT'),
  _ck(_t, 'EVENT_CNT', '이벤트 수 4칸은 함께 NULL이거나 함께 NOT NULL. NOT NULL이면 추적 수신·추적 조회이고 받음 = 저장 + 중복 + 저장하지 않음 (DC-264 A)',
      "((RECEIVED_EVENT_CNT IS NULL) + (STORED_EVENT_CNT IS NULL) + (DUPLICATE_EVENT_CNT IS NULL) + (REJECTED_EVENT_CNT IS NULL)) IN (0, 4) AND (RECEIVED_EVENT_CNT IS NULL OR (COURIER_API_TYPE_CD IN ('TRACKING_WEBHOOK', 'TRACKING_INQUIRY') AND RECEIVED_EVENT_CNT = STORED_EVENT_CNT + DUPLICATE_EVENT_CNT + REJECTED_EVENT_CNT))")],
 [('IX: `SHIPMENT_REQUEST_ID`, `SHIPMENT_WAYBILL_ID`, `PICKUP_REQUEST_ID`, `PICKUP_ID`, `PICKUP_WAYBILL_ID`, `BATCH_RUN_ID`, `EXTERNAL_VENDOR_ID` (값 참조), `TRACKING_NO`, `REQUEST_KEY_VAL`, `BODY_HASH` (같은 본문 재전송 확인)',
   [('IX', f'IX_{_t}_{c}', c) for c in ('SHIPMENT_REQUEST_ID', 'SHIPMENT_WAYBILL_ID', 'PICKUP_REQUEST_ID', 'PICKUP_ID', 'PICKUP_WAYBILL_ID', 'BATCH_RUN_ID', 'EXTERNAL_VENDOR_ID', 'TRACKING_NO', 'REQUEST_KEY_VAL', 'BODY_HASH')]),
  _ix(_t, 'API_RESULT_REQUESTED_AT', 'COURIER_API_TYPE_CD, API_CALL_RESULT_CD, REQUESTED_AT', '(연동 실패와 오래 호출 중인 행 감시)')])

# ---------------------------------------------------------------- 사고 승인 요청 (DC-281 A 12:41, DC-282 A 13:03, 2026-12-25. 31칸)
# 앞선 사고 번호는 배송·회수 2칸이다. 한 칸으로는 두 표를 함께 참조할 수 없어 잘못된 번호를 DB가 막지 못한다.
_t = 'DLV_ACCIDENT_APPROVAL_REQUEST'
_REQ = "APPROVAL_STATUS_CD"
_N = lambda n, s, e: _ck(_t, n, s, e)
_rows = {'ck': [
 _N('ONE_ACCIDENT', '`WAYBILL_ACCIDENT_ID`와 `PICKUP_WAYBILL_ACCIDENT_ID` 중 정확히 하나만 NOT NULL (DC-281 A 조건 1)', '(WAYBILL_ACCIDENT_ID IS NULL) <> (PICKUP_WAYBILL_ACCIDENT_ID IS NULL)'),
 _N('PREVIOUS_ACCIDENT', '유형이 다시 청구이면 같은 쪽의 앞선 사고 하나만 NOT NULL이고 이 사고와 다름. 다른 유형이면 앞선 사고 2칸 모두 NULL (DC-281 A 조건 1)',
    "(APPROVAL_TYPE_CD <> 'DUPLICATE_CLAIM' AND PREVIOUS_WAYBILL_ACCIDENT_ID IS NULL AND PREVIOUS_PICKUP_WAYBILL_ACCIDENT_ID IS NULL) OR (APPROVAL_TYPE_CD = 'DUPLICATE_CLAIM' AND (WAYBILL_ACCIDENT_ID IS NULL) = (PREVIOUS_WAYBILL_ACCIDENT_ID IS NULL) AND (PICKUP_WAYBILL_ACCIDENT_ID IS NULL) = (PREVIOUS_PICKUP_WAYBILL_ACCIDENT_ID IS NULL) AND (WAYBILL_ACCIDENT_ID IS NULL OR WAYBILL_ACCIDENT_ID <> PREVIOUS_WAYBILL_ACCIDENT_ID) AND (PICKUP_WAYBILL_ACCIDENT_ID IS NULL OR PICKUP_WAYBILL_ACCIDENT_ID <> PREVIOUS_PICKUP_WAYBILL_ACCIDENT_ID))"),
 _N('AMOUNT', '0 ≤ `CURRENT_CLAIM_AMT` ≤ `MAX_CLAIM_AMT`, 0 ≤ `AGREED_AMT` ≤ `MAX_CLAIM_AMT`, `MAX_CLAIM_AMT` ≥ 1', 'MAX_CLAIM_AMT >= 1 AND CURRENT_CLAIM_AMT BETWEEN 0 AND MAX_CLAIM_AMT AND AGREED_AMT BETWEEN 0 AND MAX_CLAIM_AMT'),
 _N('AMOUNT_BY_TYPE', '덜 받기는 합의 금액 < 가장 크게 청구한 금액, 청구액 낮추기는 1 이상이고 지금 청구액보다 작음, 청구 철회는 0, 다시 청구와 배상금 돌려주기는 1 이상',
    "(CASE APPROVAL_TYPE_CD WHEN 'REDUCED_SETTLEMENT' THEN AGREED_AMT < MAX_CLAIM_AMT WHEN 'CLAIM_AMOUNT_REDUCTION' THEN AGREED_AMT >= 1 AND AGREED_AMT < CURRENT_CLAIM_AMT WHEN 'CLAIM_WITHDRAWAL' THEN AGREED_AMT = 0 ELSE AGREED_AMT >= 1 END) IS TRUE"),
 _N('CLOSE_REASON', '덜 받기와 청구 철회 ⇔ `ACCIDENT_CLOSE_REASON_CD` NOT NULL. 다른 유형이면 NULL (DC-282 A)', "(APPROVAL_TYPE_CD IN ('REDUCED_SETTLEMENT', 'CLAIM_WITHDRAWAL')) = (ACCIDENT_CLOSE_REASON_CD IS NOT NULL)"),
 _N('RECOVERED', '유형이 배상금 돌려주기 ⇔ `RECOVERED_DT`와 `RECOVERED_ITEM_CONDITION_CN` NOT NULL. 다른 유형이면 둘 다 NULL (DC-280 A)',
    "(APPROVAL_TYPE_CD = 'COMPENSATION_REPAYMENT') = (RECOVERED_DT IS NOT NULL) AND (APPROVAL_TYPE_CD = 'COMPENSATION_REPAYMENT') = (RECOVERED_ITEM_CONDITION_CN IS NOT NULL)"),
 _N('EVIDENCE', '`EVIDENCE_JSON`은 배열이고 한 개 이상', "JSON_TYPE(EVIDENCE_JSON) = 'ARRAY' AND JSON_LENGTH(EVIDENCE_JSON) >= 1"),
 _N('SELF_APPROVAL', '승인이나 반려이면 결정 관리자가 있고 요청 관리자와 다름 (자기 승인 금지)', f"{_REQ} NOT IN ('APPROVED', 'REJECTED') OR (DECIDED_BY_ADMIN_USER_ID IS NOT NULL AND DECIDED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)"),
 _N('DECISION', '대기이면 결정 관리자·결정 일시·결정 사유 모두 NULL. 그 밖이면 결정 일시가 있고 요청 이후. 반려와 무효는 결정 사유 필수',
    f"({_REQ} = 'PENDING' AND DECIDED_BY_ADMIN_USER_ID IS NULL AND DECIDED_AT IS NULL AND DECISION_REASON_CN IS NULL) OR ({_REQ} <> 'PENDING' AND DECIDED_AT IS NOT NULL AND DECIDED_AT >= REQUESTED_AT AND ({_REQ} NOT IN ('REJECTED', 'INVALIDATED') OR DECISION_REASON_CN IS NOT NULL))"),
 _N('APPLIED', '상태가 승인 ⇔ `ACCIDENT_STATUS_HIST_ID` NOT NULL (승인과 사고 반영은 한 트랜잭션)', f"({_REQ} = 'APPROVED') = (ACCIDENT_STATUS_HIST_ID IS NOT NULL)"),
], 'ix': [
 ('UK (`APPROVAL_REQUEST_KEY_VAL`) (단추를 두 번 눌러도 한 건)', [('UK', f'UK_{_t}_APPROVAL_REQUEST_KEY_VAL', 'APPROVAL_REQUEST_KEY_VAL')]),
 ('UK (함수 인덱스, 대기 중이면 `WAYBILL_ACCIDENT_ID`) (배송 사고 하나에 대기 요청 하나)', [('UK', f'UK_{_t}_PENDING_SHIPMENT', f"(CASE WHEN {_REQ} = 'PENDING' THEN WAYBILL_ACCIDENT_ID END)")]),
 ('UK (함수 인덱스, 대기 중이면 `PICKUP_WAYBILL_ACCIDENT_ID`) (회수 사고 하나에 대기 요청 하나)', [('UK', f'UK_{_t}_PENDING_PICKUP', f"(CASE WHEN {_REQ} = 'PENDING' THEN PICKUP_WAYBILL_ACCIDENT_ID END)")]),
 ('UK (`ACCIDENT_STATUS_HIST_ID`) (이력 하나는 승인 하나에만, FK)', [('UK', f'UK_{_t}_ACCIDENT_STATUS_HIST_ID', 'ACCIDENT_STATUS_HIST_ID')]),
 _ix(_t, 'STATUS_REQUESTED_AT', 'APPROVAL_STATUS_CD, REQUESTED_AT', '(승인 대기 목록)'),
 ('IX: `WAYBILL_ACCIDENT_ID`, `PICKUP_WAYBILL_ACCIDENT_ID`, `PREVIOUS_WAYBILL_ACCIDENT_ID`, `PREVIOUS_PICKUP_WAYBILL_ACCIDENT_ID`, `REQUESTED_BY_ADMIN_USER_ID`, `DECIDED_BY_ADMIN_USER_ID` (FK)',
  [('IX', f'IX_{_t}_PREVIOUS_PICKUP', 'PREVIOUS_PICKUP_WAYBILL_ACCIDENT_ID')] + [('IX', f'IX_{_t}_{c}', c) for c in ('WAYBILL_ACCIDENT_ID', 'PICKUP_WAYBILL_ACCIDENT_ID', 'PREVIOUS_WAYBILL_ACCIDENT_ID', 'REQUESTED_BY_ADMIN_USER_ID', 'DECIDED_BY_ADMIN_USER_ID')]),
]}
table(t=_t, ko='배송 사고 승인 요청', en='Delivery Accident Approval Request',
 desc='청구보다 덜 받거나, 청구액을 낮추거나, 청구를 철회하거나, 다시 청구하거나, 받은 배상금을 돌려줄 때의 승인 요청 1건 = 1행. 출고 사고와 회수 사고를 함께 담는다. 승인하면 같은 트랜잭션에서 사고에 저장한다 (DC-281 A). 예: 80,000원 청구에 50,000원 합의를 이서준이 요청하고 정하윤이 승인.',
 basis='DC-281 A, DC-282 A, DC-271 A, DC-280 A', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete=CORE_DEL, part=CORE_PART, keep='행: 그 사고와 함께 지운다. 사고의 상태 이력과 사고보다 먼저 지운다',
 cols=[
 ('식별', [('ACCIDENT_APPROVAL_REQUEST_ID', '사고 승인 요청 고유 식별 번호', 'Accident Approval Request Unique Identifier', ID, 'N', '', 'PK', ''),
   _vc('APPROVAL_REQUEST_KEY_VAL', '승인 요청 중복 방지 키', 'Approval Request Idempotency Key', 64, '같은 키가 다시 오면 처음 요청을 돌려준다.', 'N', 'UK')]),
 ('대상', [fk('WAYBILL_ACCIDENT_ID', '출고 배송 사고 식별 번호', 'Delivery Accident Identifier', 'DLV_WAYBILL_ACCIDENT', 'Y', '', '회수 배송 사고 번호와 둘 중 하나만 (CK).'),
   fk('PICKUP_WAYBILL_ACCIDENT_ID', '회수 배송 사고 식별 번호', 'Pickup Accident Identifier', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'Y', '', '출고 배송 사고 번호와 둘 중 하나만 (CK).'),
   ('ACCIDENT_ROW_VER', '요청 때 사고의 행 버전', 'Accident Row Version at Request', 'BIGINT', 'N', '', 'CK (>= 0)', '승인할 때 사고의 행 버전이 이 값과 다르면 승인하지 않고 무효로 바꾼다.')]),
 ('승인', [cd('APPROVAL_TYPE_CD', '승인 유형 코드', 'Approval Type Code', 'N', '무엇을 승인받는지.', n=30), cd('APPROVAL_STATUS_CD', '승인 상태 코드', 'Approval Status Code', 'N', '대기에서만 다른 상태로 바뀐다. 끝난 요청은 고치지 않고 새로 요청한다.'),
   _ts('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '오래 기다린 요청을 찾는다.', 'N')]),
 ('금액', [amt('MAX_CLAIM_AMT', '가장 크게 청구한 금액', 'Maximum Claimed Amount', '이 사고에서 청구한 금액 가운데 가장 큰 것. 청구액을 먼저 낮추고 받는 우회를 막는 기준 (DC-271 A). 다시 청구이면 이번에 청구할 금액.', d='', ck='CK (>= 1)'),
   amt('CURRENT_CLAIM_AMT', '요청 때의 청구액', 'Claim Amount at Request', '아직 청구하지 않았으면 0.', d=''), amt('AGREED_AMT', '합의 금액', 'Agreed Amount', '받을 금액, 낮춘 청구액, 다시 청구할 금액, 돌려줄 금액. 청구 철회는 0 (CK).', d='')]),
 ('유형별', [fk('PREVIOUS_WAYBILL_ACCIDENT_ID', '앞선 출고 배송 사고 식별 번호', 'Previous Delivery Accident Identifier', 'DLV_WAYBILL_ACCIDENT', 'Y', '', '다시 청구이고 출고 사고일 때만 (CK).'),
   fk('PREVIOUS_PICKUP_WAYBILL_ACCIDENT_ID', '앞선 회수 배송 사고 식별 번호', 'Previous Pickup Accident Identifier', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'Y', '', '다시 청구이고 회수 사고일 때만 (CK).'),
   cd('ACCIDENT_CLOSE_REASON_CD', '배송 사고 종결 사유 코드', 'Accident Close Reason Code', 'Y', '승인하면 사고에 저장할 종결 사유. 덜 받기와 청구 철회만 (CK, DC-282 A).', n=30),
   _dt('RECOVERED_DT', '상품을 되찾은 일자', 'Item Recovered Date', '배상금 돌려주기만 (CK, DC-280 A).'), _vc('RECOVERED_ITEM_CONDITION_CN', '되찾은 상품의 상태', 'Recovered Item Condition', 500, '검수한 결과. 배상금 돌려주기만 (CK, DC-280 A).')]),
 ('요청', [_vc('REQUEST_REASON_CN', '요청 사유', 'Request Reason', 500, '왜 이 금액에 합의하는지.', 'N'),
   ('EVIDENCE_JSON', '증빙 목록', 'Evidence List', 'JSON', 'N', '', '', '한 개 이상 (CK). 종류, 비공개 저장소의 파일 자리, 파일 해시. 개인정보는 넣지 않는다.'),
   _adm('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', '', 'N'), _ts('REQUESTED_AT', '요청 일시', 'Requested At', '', 'N')]),
 ('결정', [_adm('DECIDED_BY_ADMIN_USER_ID', '결정 관리자 식별 번호', 'Decided By Administrator Identifier', '승인이나 반려이면 요청 관리자와 다르다 (CK). 시스템이 무효로 바꾸면 NULL일 수 있다.'), _ts('DECIDED_AT', '결정 일시', 'Decided At', '승인, 반려, 철회, 무효가 된 때.'),
   _vc('DECISION_REASON_CN', '결정 사유', 'Decision Reason', 500, '반려와 무효는 필수 (CK).'),
   fk('ACCIDENT_STATUS_HIST_ID', '사고에 반영한 상태 이력 식별 번호', 'Applied Accident Status History Identifier', 'SYS_STATUS_HIST', 'Y', '', '승인만 (CK). 승인한 금액이 사고에 저장된 이력과 이어진다.')]),
 ('제어', [rowver()]),
 ], idx=[s for s, _ in _rows['ix']], check=[s for s, _ in _rows['ck']])
for _k in ('ck', 'ix'): P2_SQL.update({(_t, _k, s): q for s, q in _rows[_k]})
P2_COUNT[_t] = 31
assert sum(len(cs) for _, cs in T[-1]['cols']) + 6 == 31
TABLE_GROUPS[-1][1].append(_t)   # 다른 표의 순서가 밀리지 않게 끝에 둔다
CODES['APPROVAL_TYPE_CD'] = [('REDUCED_SETTLEMENT', '덜 받기', 'Reduced Settlement', '청구한 금액보다 적게 받고 끝냄. 전액 거절을 받아들이는 것도 포함 (DC-271 A)', 1), ('CLAIM_AMOUNT_REDUCTION', '청구액 낮추기', 'Claim Amount Reduction', '청구한 뒤 청구액을 낮춤 (DC-271 A)', 2),
 ('CLAIM_WITHDRAWAL', '청구 철회', 'Claim Withdrawal', '청구한 사고를 청구하지 않은 것으로 닫음 (DC-271 A)', 3), ('DUPLICATE_CLAIM', '다시 청구', 'Duplicate Claim', '같은 박스와 유형을 다시 청구 (DC-271 A)', 4), ('COMPENSATION_REPAYMENT', '배상금 돌려주기', 'Compensation Repayment', '배상받은 뒤 상품을 되찾음 (DC-280 A)', 5)]
CODES['APPROVAL_STATUS_CD'] = [('PENDING', '대기', 'Pending', '사고 하나에 하나만 (UK)', 1), ('APPROVED', '승인', 'Approved', '같은 트랜잭션에서 사고에 저장. 끝 상태', 2), ('REJECTED', '반려', 'Rejected', '사유 필수. 끝 상태', 3),
 ('WITHDRAWN', '철회', 'Withdrawn', '요청한 사람이 결정 전에 거둠. 끝 상태', 4), ('INVALIDATED', '무효', 'Invalidated', '요청한 뒤 사고가 바뀌어 승인할 수 없음. 사유 필수. 끝 상태', 5)]
GROUP_NAME.update({'APPROVAL_TYPE_CD': 'ACCIDENT_APPROVAL_TYPE', 'APPROVAL_STATUS_CD': 'ACCIDENT_APPROVAL_STATUS'})

# ---------------------------------------------------------------- 공통코드
# 확정 문서는 값의 한글 이름과 개수를 정했다. 영문 값은 1차의 같은 뜻 값을 따르거나 새로 지은 것이다 [제안].
CODES['DETECTION_METHOD_CD'] = CODES['DETECTION_METHOD_CD'] + [('INTERNAL_CHECK', '내부 확인', 'Internal Check', '창고의 반송 검수나 추적 정체 감시로 먼저 안 사고 (DC-242 A)', 4)]
del CODES['DEADLINE_BASE_TYPE_CD']  # DC-240 A: 번호 104041~104042는 빈 자리로 둔다 (cmm.py)
CODES['PICKUP_REQUEST_STATUS_CD'] = CODES['PICKUP_REQUEST_STATUS_CD'] + [('ARRIVAL_CHECKING', '수량 확인 중', 'Arrival Checking', '박스가 모두 도착하거나 분실로 확정되어 세는 중 (DC-246 A)', 6)]
CODES['PICKUP_STATUS_CD'] = CODES['PICKUP_STATUS_CD'] + [('CANCELED', '취소', 'Canceled', '모든 운송장이 송장 취소이거나 택배사에 접수되지 않음 (DC-258 A)', 5), ('LOST', '분실', 'Lost', '모든 박스가 분실 (DC-258 A)', 6), ('CLOSED_MIXED', '혼합 종결', 'Closed Mixed', '끝난 결과가 섞임 (DC-258 A)', 7)]
CODES['PICKUP_STATUS_CHANGE_REASON_CD'] = CODES['PICKUP_STATUS_CHANGE_REASON_CD'] + [
 ('COUNT_STARTED', '수량 확인 시작', 'Count Started', '', 12), ('COUNT_COMPLETED', '수량 확인 완료', 'Count Completed', '', 13), ('PICKUP_CANCELED', '접수 취소', 'Pickup Canceled', '', 14), ('SENDER_ADDRESS_CHANGED', '회수지 변경', 'Sender Address Changed', '바뀐 항목 이름만 남긴다 (DC-257 A)', 15),
 ('NOT_BOOKED_CONFIRMED', '접수되지 않음 확인', 'Not Booked Confirmed', '응답을 잃은 접수를 조회해 확인 (DC-258 A)', 16), ('LOSS_CONFIRMED', '분실 확정', 'Loss Confirmed', '', 17), ('PICKUP_LINKED', '접수 연결', 'Pickup Linked', 'DC-260 A', 18)]
CODES['COURIER_API_TYPE_CD'] = CODES['COURIER_API_TYPE_CD'] + [('PICKUP_BOOKING_INQUIRY', '회수 접수 조회', 'Pickup Booking Inquiry', '접수 응답을 잃었을 때 (DC-258 A)', 8)]
CODES['API_CALL_RESULT_CD'] = CODES['API_CALL_RESULT_CD'] + [('IN_PROGRESS', '호출 중', 'In Progress', '택배사를 부르기 전에 저장한 행. 배송 로그만 쓴다 (DC-264 A)', 5)]
CODES['PICKUP_CANCEL_REASON_CD'] = [('CLAIM_WITHDRAWN', '고객 철회', 'Claim Withdrawn', '', 1), ('ADDRESS_CHANGED', '회수지 변경', 'Address Changed', '접수를 취소하고 새 주소로 다시 접수 (DC-257 A)', 2), ('SPLIT_TO_NEW_RETURN', '새 반품으로 분리', 'Split To New Return', '', 3), ('NOT_BOOKED_AT_COURIER', '택배사에 접수되지 않음', 'Not Booked At Courier', 'DC-258 A', 4), ('CUSTOMER_SEND', '고객이 직접 보냄', 'Customer Send', '반품은 그대로 두고 택배 회수만 취소. 철회로 세지 않는다 (DC-273 B)', 5), ('OTHER', '기타', 'Other', '까닭을 글로 꼭 적는다. 글은 회수 상태 이력에 (DC-273 B, 앱 검사)', 6)]
CODES['PICKUP_REQUEST_ITEM_STATUS_CD'] = [('WAITING', '접수 대기', 'Waiting', '', 1), ('IN_PROGRESS', '회수 중', 'In Progress', '첫 박스를 접수함', 2), ('EXCEPTION_CHECKING', '예외 확인 중', 'Exception Checking', '모든 박스를 세었으나 부족·초과·사고 처리가 남음 (DC-246 A)', 3), ('COMPLETED', '완료', 'Completed', '끝 상태', 4), ('CANCELED', '취소', 'Canceled', '끝 상태. 취소 수량 = 요청 수량', 5)]
CODES['EXCESS_HANDLING_CD'] = [('RETURN_TO_CUSTOMER', '고객에게 반송', 'Return To Customer', '', 1), ('REGISTER_NEW_RETURN', '새 반품으로 접수', 'Register New Return', '', 2)]
CODES['COUNT_METHOD_CD'] = [('BARCODE_SCAN', '바코드 스캔', 'Barcode Scan', '포장 확인 방식과 같은 값', 1), ('MANUAL_COUNT', '수기 확인', 'Manual Count', '포장 확인 방식과 같은 값', 2), ('BOX_LOST', '박스 분실', 'Box Lost', '박스가 오지 않아 0개로 확정', 3)]
CODES['RATE_CHANGE_REASON_CD'] = [('INITIAL', '최초 등록', 'Initial', '', 1), ('RENEWAL', '재계약', 'Renewal', '이전 행은 자기 기간에 계속 유효', 2), ('RATE_ADJUSTMENT', '단가 조정', 'Rate Adjustment', '', 3), ('INPUT_CORRECTION', '입력 정정', 'Input Correction', '이전 행은 새 운송장에 쓰지 않는다. 상세 사유 필수', 4)]
CODES['UNAVAILABLE_REASON_CD'] = [('FERRY_ONLY', '여객선만 운항', 'Ferry Only', '', 1), ('COURIER_NOT_SERVED', '택배사 미운행', 'Courier Not Served', '', 2), ('PICKUP_NOT_OFFERED', '회수 미제공', 'Pickup Not Offered', '배송은 되고 회수만 안 됨', 3), ('OTHER', '기타', 'Other', '', 4)]
CODES['BASIS_SOURCE_CD'] = [('COURIER_CONTRACT', '택배사 계약', 'Courier Contract', '문서 필수. 실제 주문에 쓴다', 1), ('COURIER_NOTICE', '택배사 고지', 'Courier Notice', '문서 필수. 실제 주문에 쓴다', 2), ('ASSUMPTION', '가정', 'Assumption', '시연 설정에서만 쓴다 (DC-253 B)', 3), ('UNVERIFIED', '확인 필요', 'Unverified', '조건 칸을 모두 비우고 주문을 받지 않는다 (DC-255 A)', 4)]
CODES['PROCESS_FAILURE_REASON_CD'] = [('SIGNATURE_MISMATCH', '서명 불일치', 'Signature Mismatch', '', 1), ('INVALID_FORMAT', '형식 오류', 'Invalid Format', '', 2), ('UNKNOWN_TRACKING_NO', '모르는 송장번호', 'Unknown Tracking Number', '주기 조회로 다시 찾는다', 3), ('INVALID_EVENT_TIME', '이상한 시각', 'Invalid Event Time', '미래 시각, 발번보다 오래된 시각', 4), ('EVENT_ID_MISMATCH', '식별 값 불일치', 'Event ID Mismatch', '같은 식별 값인데 시각이 다름', 5), ('PROCESSING_ERROR', '처리 오류', 'Processing Error', '', 6)]
GROUP_NAME.update({'PICKUP_CANCEL_REASON_CD': 'PICKUP_BOOKING_CANCEL_REASON', 'EXCESS_HANDLING_CD': 'PICKUP_EXCESS_HANDLING', 'COUNT_METHOD_CD': 'PICKUP_COUNT_METHOD', 'RATE_CHANGE_REASON_CD': 'COURIER_RATE_CHANGE_REASON',
                   'UNAVAILABLE_REASON_CD': 'REMOTE_AREA_UNAVAILABLE_REASON', 'BASIS_SOURCE_CD': 'REMOTE_AREA_BASIS_SOURCE', 'PROCESS_FAILURE_REASON_CD': 'COURIER_PROCESS_FAILURE_REASON'})
# 1차 테이블과 컬럼 이름이 같지만 값 목록이 다른 회수 쪽 칸. 1차 CHECK는 그대로 둔다. 새 값은 같은 그룹에 더하고, 회수 요청 상품의 취소 사유만 새 그룹이다.
_h = {v[0]: v for v in CODES['HISTORY_EVENT_TYPE_CD']}
CODES_BY_TABLE = {
 ('DLV_PICKUP_STATUS_HIST', 'HISTORY_EVENT_TYPE_CD'): [_h['CREATED'], _h['STATUS_CHANGED'], _h['CORRECTION'], ('SENDER_ADDRESS_CHANGED', '회수지 변경', 'Sender Address Changed', '회수 요청 대상만 (DC-262 A)', 8), ('PICKUP_LINKED', '접수 연결', 'Pickup Linked', '회수 요청 대상만. 연결한 접수를 원인으로 가리킨다 (DC-260 A)', 9)],
 ('DLV_PICKUP_WAYBILL', 'FREIGHT_BEARER_CD'): CODES['FREIGHT_BEARER_CD'] + [('MIXED', '혼합', 'Mixed', '한 박스에 고객 부담과 회사 부담이 섞임. 회수 운송장만 (DC-259 A)', 3)],
 ('DLV_PICKUP_REQUEST_ITEM', 'LAST_CANCEL_REASON_CD'): [('CLAIM_WITHDRAWN', '고객 철회', 'Claim Withdrawn', '', 1), ('SPLIT_TO_NEW_RETURN', '새 반품으로 분리', 'Split To New Return', '', 2), ('ALREADY_ARRIVED', '원래 회수에서 이미 도착', 'Already Arrived', '', 3), ('OTHER', '기타', 'Other', '', 4), ('CUSTOMER_SEND', '고객이 직접 보냄', 'Customer Send', '반품은 그대로 두고 택배 회수만 취소. 철회로 세지 않는다 (DC-273 B)', 5)]}
GROUP_BY_TABLE = {('DLV_PICKUP_REQUEST_ITEM', 'LAST_CANCEL_REASON_CD'): ('PICKUP_REQUEST_ITEM_CANCEL_REASON', '회수 요청 상품 취소 사유', 'Pickup Request Item Cancel Reason')}
for _x in T: _x.pop('cols0', None)
