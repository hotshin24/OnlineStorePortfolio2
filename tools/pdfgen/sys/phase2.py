# 시스템 2차: 증빙 보관 연장 24칸 (회원 C-343 A, 2026-12-25 14:18 승인). data.py 끝에서 실행한다 (15번).
# 원문은 docs/db/2차구현/질문_8번_2026-12-25_1430.md의 C-343, 규칙은 docs/db/2차재설계/확정설계_회원.md. SQL은 `python3 tools/pdfgen/util/p2_sql.py sys`가 ddl/next/sql_sys.py로 옮긴다.
# 한 번의 최대 일수와 횟수(C-350)는 답 대기라 DB 검사로 넣지 않는다. 답 전에는 서버가 연장을 받지 않는다.
P2_SQL = {}
_X = 'SYS_EVIDENCE_RETENTION_EXTENSION'
def _ck(n, s, e): return (s, [('CK', f'CK_{_X}_{n}', e)])
def _ix(n, cols, s, uk=False): k = 'UK' if uk else 'IX'; return (f'{k} `{k}_{_X}_{n}` ({cols}) {s}', [(k, f'{k}_{_X}_{n}', cols)])
def _app(s): return (s, [('APP', s), ('BATCH', s)])
def _adm(p, ko, en, null, desc): return (p, ko, en, ID, null, '', 'FK → `SYS_ADMIN_USER`', desc)
_CKS = [
 _ck('TARGET_TABLE_NM', '대상 테이블은 신원 서류를 두는 세 곳만: `MBR_ACCOUNT_MERGE_HIST`, `MBR_LEGAL_GUARDIAN_CONSENT`, `CLM_INQUIRY_ATTACHMENT`. 다른 이름이 들어오면 지우는 작업이 찾지 못한다 (C-343 A)',
     "TARGET_TABLE_NM IN ('MBR_ACCOUNT_MERGE_HIST', 'MBR_LEGAL_GUARDIAN_CONSENT', 'CLM_INQUIRY_ATTACHMENT')"),
 _ck('FILLED', '까닭과 끝나는 조건은 빈 글일 수 없음 (C-342 A)', "TRIM(EXTENSION_REASON_CN) <> '' AND TRIM(END_CONDITION_CN) <> ''"),
 _ck('PURGE_DUE_DT', '지울 날짜는 요청한 날보다 뒤 (C-343 A)', 'PURGE_DUE_DT > CAST(REQUESTED_AT AS DATE)'),
 _ck('APPROVER', '승인한 관리자와 승인 일시는 함께 NULL이거나 함께 NOT NULL. 요청한 관리자는 승인할 수 없고, 승인은 요청보다 앞설 수 없음 (C-343 A)',
     '(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID) AND (APPROVED_AT IS NULL OR APPROVED_AT >= REQUESTED_AT)'),
 _ck('ENDED', '끝낸 일시 ⇔ 끝낸 까닭 NOT NULL. 끝낸 관리자는 끝난 행만. 끝낸 때는 요청과 승인보다 앞설 수 없음 (C-343 A)',
     "(ENDED_AT IS NULL) = (END_REASON_CN IS NULL) AND (ENDED_AT IS NOT NULL OR ENDED_BY_ADMIN_USER_ID IS NULL) AND (ENDED_AT IS NULL OR (ENDED_AT >= REQUESTED_AT AND (APPROVED_AT IS NULL OR ENDED_AT >= APPROVED_AT)))"),
 _ck('PURGED', '서류를 지웠으면 연장도 끝나 있고, 지운 때는 끝낸 때보다 앞설 수 없음 (C-343 A)', 'EVIDENCE_PURGED_AT IS NULL OR (ENDED_AT IS NOT NULL AND EVIDENCE_PURGED_AT >= ENDED_AT)'),
 _app('승인된 연장(`APPROVED_AT` NOT NULL, `ENDED_AT` NULL, `PURGE_DUE_DT` 오늘 이후)만 서류를 지우는 날을 미룬다. 요청만 있으면 원래 날에 지운다. 지우는 작업은 이 행과 대상 행을 잠근 뒤 다시 확인한다'),
 _app('대상 행이 실제로 있고 서류가 아직 남아 있을 때만 요청을 받는다. 앞의 연장이 끝나 있어야 다시 연장한다. 담당 관리자가 퇴사하거나 정지되면 매일 점검이 알린다'),
]
_IXS = [
 _ix('OPEN_TARGET', '(CASE WHEN ENDED_AT IS NULL THEN TARGET_TABLE_NM END), (CASE WHEN ENDED_AT IS NULL THEN TARGET_ROW_ID END)', '(함수 인덱스: 끝나지 않은 연장은 서류마다 하나, C-343 A)', True),
 _ix('TARGET', 'EVIDENCE_RETENTION_EXTENSION_ID, TARGET_TABLE_NM, TARGET_ROW_ID', '(앞의 연장이 같은 서류인지 복합 FK가 확인)', True),
 _ix('PREVIOUS', 'PREVIOUS_EVIDENCE_RETENTION_EXTENSION_ID, TARGET_TABLE_NM, TARGET_ROW_ID', '(한 연장을 두 번 이어 갈 수 없음, FK, NULL은 여러 행)', True),
 ('복합 FK (`PREVIOUS_EVIDENCE_RETENTION_EXTENSION_ID`, `TARGET_TABLE_NM`, `TARGET_ROW_ID`) → 같은 테이블 (`EVIDENCE_RETENTION_EXTENSION_ID`, `TARGET_TABLE_NM`, `TARGET_ROW_ID`): 앞의 연장은 같은 서류의 것만',
  [('FK', f'FK_{_X}_PREVIOUS', 'PREVIOUS_EVIDENCE_RETENTION_EXTENSION_ID, TARGET_TABLE_NM, TARGET_ROW_ID', _X, 'EVIDENCE_RETENTION_EXTENSION_ID, TARGET_TABLE_NM, TARGET_ROW_ID')]),
 _ix('TARGET_ROW', 'TARGET_TABLE_NM, TARGET_ROW_ID', '(서류의 연장 이력, 대상 기록을 지울 때 함께 지움)'),
 _ix('OPEN_PURGE_DUE_DT', '(CASE WHEN ENDED_AT IS NULL THEN PURGE_DUE_DT END)', '(함수 인덱스: 오늘 끝낼 연장 찾기)'),
] + [_ix(c, c, '(FK)') for c in ('RESPONSIBLE_ADMIN_USER_ID', 'REQUESTED_BY_ADMIN_USER_ID', 'APPROVED_BY_ADMIN_USER_ID', 'ENDED_BY_ADMIN_USER_ID')]
for _k, _rows in (('ck', _CKS), ('ix', _IXS)):
    for _s, _r in _rows: P2_SQL[_X, _k, _s] = _r
table(t=_X, ko='증빙 보관 연장', en='Evidence Retention Extension',
 desc='확인이 끝나면 바로 지워야 하는 신원 서류를 더 두기로 한 요청 1건마다 1행 (C-343 A). 까닭, 담당자, 끝나는 조건, 지울 날짜가 하나라도 비면 저장되지 않는다. '
      '승인된 연장만 지우는 날을 미룬다. 승인 없이 끝난 요청은 거절이다. 예: 계정 합치기 거절에 이의를 내 가족관계 서류를 1월 15일까지 두고, 담당자는 정하늘, 심사가 끝나면 그 전이라도 지운다.',
 basis='C-342 A, C-343 A', pk='대리 PK `AUTO_INCREMENT`', delete='대상 기록을 지우는 트랜잭션이 함께 지운다. 이 기록 자체의 보관 기간은 법률 확인 뒤에 정한다', part='없음', keep='대상 기록과 같음',
 cols=[
 ('식별과 대상', [
  ('EVIDENCE_RETENTION_EXTENSION_ID', '증빙 보관 연장 ID', 'Evidence Retention Extension Identifier', ID, 'N', '', 'PK', ''),
  ('TARGET_TABLE_NM', '대상 테이블 물리명', 'Target Table Physical Name', 'VARCHAR(64)', 'N', '', '', '서류를 둔 기록의 테이블. 값은 세 곳뿐이다 (테이블 수준 CHECK).'),
  ('TARGET_ROW_ID', '대상 행 ID', 'Target Row Identifier', ID, 'N', '', 'FK 없음', '서류를 둔 기록의 PK 값. 여러 테이블을 가리켜 FK를 걸 수 없으므로 저장할 때와 매일 검증이 확인한다.')]),
 ('연장의 까닭과 끝', [
  ('EXTENSION_REASON_CD', '연장 사유 코드', 'Extension Reason Code', 'VARCHAR(30)', 'N', '', 'CK (값 목록)', ''),
  ('EXTENSION_REASON_CN', '연장 사유 내용', 'Extension Reason Content', 'VARCHAR(500)', 'N', '', '', '왜 더 두어야 하는지. 서류의 내용이나 주민등록번호를 적지 않는다.'),
  ('END_CONDITION_CN', '종료 조건', 'End Condition Content', 'VARCHAR(500)', 'N', '', '', '무엇이 끝나면 지우는지. 예: 이의 심사 결과를 알린 때.'),
  ('PURGE_DUE_DT', '파기 예정일', 'Purge Due Date', 'DATE', 'N', '', '', '늦어도 이 날에는 지운다. 끝나는 조건이 먼저 되면 바로 지운다.'),
  _adm('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자 ID', 'Responsible Administrator Identifier', 'N', '끝나는 조건이 되었는지 살피는 사람.')]),
 ('요청과 승인', [
  _adm('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 ID', 'Requesting Administrator Identifier', 'N', ''),
  ('REQUESTED_AT', '요청 일시', 'Requested At', TS, 'N', '', '', ''),
  _adm('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 ID', 'Approving Administrator Identifier', 'Y', '요청한 사람과 달라야 한다.'),
  ('APPROVED_AT', '승인 일시', 'Approved At', TS, 'Y', '', '', '비어 있으면 지우는 날이 미뤄지지 않는다.')]),
 ('종료와 파기', [
  ('ENDED_AT', '연장 종료 일시', 'Extension Ended At', TS, 'Y', '', '', ''),
  _adm('ENDED_BY_ADMIN_USER_ID', '종료 관리자 ID', 'Ending Administrator Identifier', 'Y', '날짜가 되어 저절로 끝나면 비운다.'),
  ('END_REASON_CN', '종료 사유 내용', 'End Reason Content', 'VARCHAR(500)', 'Y', '', '', ''),
  ('PREVIOUS_EVIDENCE_RETENTION_EXTENSION_ID', '이전 증빙 보관 연장 ID', 'Previous Evidence Retention Extension Identifier', ID, 'Y', '', '복합 FK', '다시 연장했으면 앞의 연장.'),
  ('EVIDENCE_PURGED_AT', '증빙 파기 일시', 'Evidence Purged At', TS, 'Y', '', '', '서류를 실제로 지운 때.')]),
 ('관리', [('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (>= 0)', '화면에서 본 값과 다르면 저장하지 않는다. 고칠 때마다 1 올린다.')]),
 ],
 check=[s for s, _ in _CKS], idx=[s for s, _ in _IXS])
TABLE_GROUPS.append(('증빙 보관', [_X]))
assert sum(len(c) for _, c in T[-1]['cols']) + 6 == 24
CODES['EXTENSION_REASON_CD'] = vals(('OBJECTION', '이의', 'Objection', '처리 결과에 이의를 냄'), ('DISPUTE', '분쟁', 'Dispute', '분쟁 조정이나 다툼이 있음'),
                                    ('LEGAL_PROCEEDING', '법적 절차', 'Legal Proceeding', '소송, 수사 등 법이 정한 절차'), ('OTHER', '기타', 'Other', '까닭을 글로 적음'))
