"""회원 2차 표의 보관 기간이 지난 행을 지우는 단계 (15번). MBR_PII_PURGE에 넣는다. 조립은 ddl/next/procs.py.
제재: 끝난 때 + 3년 (C-245 A). 끝난 때는 종료 예정 일시와 해제 일시 중 이른 것, 반려는 상태 변경 일시. 승인 대기와 적용 중인 제재는 지우지 않는다.
  다른 제재가 가리키는 행은 그 행이 먼저 지워질 때까지 남는다. 연장이 이어진 제재는 뒤의 것부터 지워지므로 지울 것이 없을 때까지 되풀이한다.
법정대리인 동의: 파기 예정일이 지난 것 (C-89, C-93, C-96). 주문이 근거로 가리키면 남긴다.
계정 병합 이력: 병합 + 10년 (C-181 B). 실패하거나 취소한 신청은 병합 일시가 없어 신청 일시부터 센다. 제재와 병합 이력은 그 행의 상태 이력도 같은 트랜잭션에서 지운다.
프로필 이미지는 저장소 파일을 먼저 지워야 해서 앱 배치가 맡는다."""
SLOT = "    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL, JSON_OBJECT('rejoinCiHashCleared', v_rejoin,"


def _step(tab, pk, tmp, cond, var, hist):
    h = f"      DELETE h FROM SYS_STATUS_HIST h JOIN {tmp} t ON t.ID = h.TARGET_ROW_ID WHERE h.TARGET_TABLE_NM = '{tab}';\n" if hist else ''
    return f"""    REPEAT
      DELETE FROM {tmp};
      START TRANSACTION;
      INSERT INTO {tmp} SELECT x.{pk} FROM {tab} x
       WHERE {cond} ORDER BY x.{pk} LIMIT 1000;
{h}      DELETE x FROM {tab} x JOIN {tmp} t ON t.ID = x.{pk};
      SET n = ROW_COUNT(); SET {var} = {var} + n;
      COMMIT;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n = 0 END REPEAT;
"""


SQL = ("    SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;   -- 대상 고르기가 원본 행을 잠그지 않게 (DB 이벤트의 기본은 REPEATABLE READ)\n    DROP TEMPORARY TABLE IF EXISTS TMP_MBR_PURGE;\n    CREATE TEMPORARY TABLE TMP_MBR_PURGE (ID BIGINT PRIMARY KEY) ENGINE = InnoDB;\n"
       "    -- 제재: 끝난 때 + 3년 (C-245 A)\n"
       + _step('MBR_SANCTION', 'SANCTION_ID', 'TMP_MBR_PURGE',
               "((x.SANCTION_STATUS_CD IN ('ENDED', 'RELEASED') AND LEAST(COALESCE(x.SANCTION_END_AT, x.RELEASED_AT), COALESCE(x.RELEASED_AT, x.SANCTION_END_AT)) < CURDATE() - INTERVAL 3 YEAR)\n"
               "              OR (x.SANCTION_STATUS_CD = 'REJECTED' AND x.STATUS_CHANGED_AT < CURDATE() - INTERVAL 3 YEAR))\n"
               "         AND NOT EXISTS (SELECT 1 FROM MBR_SANCTION y WHERE y.PREVIOUS_SANCTION_ID = x.SANCTION_ID)", 'v_sanction', True)
       + "    -- 법정대리인 동의: 파기 예정일이 지난 것 (C-89, C-93, C-96)\n"
       + _step('MBR_LEGAL_GUARDIAN_CONSENT', 'LEGAL_GUARDIAN_CONSENT_ID', 'TMP_MBR_PURGE',
               "x.PII_RETENTION_END_DT < CURDATE()\n         AND NOT EXISTS (SELECT 1 FROM ORD_ORDER_SUPPLEMENT s WHERE s.LEGAL_GUARDIAN_CONSENT_ID = x.LEGAL_GUARDIAN_CONSENT_ID)", 'v_guardian', False)
       + "    -- 계정 병합 이력: 병합 + 10년 (C-181 B)\n"
       + _step('MBR_ACCOUNT_MERGE_HIST', 'ACCOUNT_MERGE_HIST_ID', 'TMP_MBR_PURGE', "x.MERGE_STATUS_CD IN ('COMPLETED', 'FAILED', 'CANCELED') AND COALESCE(x.MERGED_AT, x.REQUESTED_AT) < CURDATE() - INTERVAL 10 YEAR", 'v_merge', True)
       + "    DROP TEMPORARY TABLE IF EXISTS TMP_MBR_PURGE;\n")
# C-338 A: 증빙 파일이 아직 남아 있으면(경로가 있으면) 이력 행을 지우지 않는다. 행을 먼저 지우면 파일을 찾아 지울 길이 없다
_C = "COALESCE(x.MERGED_AT, x.REQUESTED_AT) < CURDATE() - INTERVAL 10 YEAR"
assert SQL.count(_C) == 1
SQL_EVIDENCE = SQL.replace(_C, _C + " AND x.EVIDENCE_FILE_URL IS NULL")
# C-343 A, C-350 A: 보관 연장 기록은 대상 기록과 함께 지운다. 이어진 연장은 앞의 것을 가리키므로 뒤의 것부터 지운다.
# 법정대리인 동의는 승인된 연장이 살아 있는 동안 지우지 않는다. 승인을 기다리는 요청은 막지 않는다. 병합 이력은 파일이 남아 있으면 이미 건너뛴다
_X = "x.PII_RETENTION_END_DT < CURDATE()\n"
assert SQL_EVIDENCE.count(_X) == 1
SQL_EXTENSION = SQL_EVIDENCE.replace(_X, _X + """         AND NOT EXISTS (SELECT 1 FROM SYS_EVIDENCE_RETENTION_EXTENSION e WHERE e.TARGET_TABLE_NM = 'MBR_LEGAL_GUARDIAN_CONSENT' AND e.TARGET_ROW_ID = x.LEGAL_GUARDIAN_CONSENT_ID
                          AND e.APPROVED_AT IS NOT NULL AND e.ENDED_AT IS NULL AND e.PURGE_DUE_DT >= CURDATE())
""")
for _t in ('MBR_LEGAL_GUARDIAN_CONSENT', 'MBR_ACCOUNT_MERGE_HIST'):
    _d = f"      DELETE x FROM {_t} x JOIN"
    assert SQL_EXTENSION.count(_d) == 1
    SQL_EXTENSION = SQL_EXTENSION.replace(_d, f"      DELETE FROM SYS_EVIDENCE_RETENTION_EXTENSION WHERE TARGET_TABLE_NM = '{_t}' AND TARGET_ROW_ID IN (SELECT ID FROM TMP_MBR_PURGE) ORDER BY EVIDENCE_RETENTION_EXTENSION_ID DESC;\n" + _d)
DECL = ("  DECLARE v_consent INT DEFAULT 0;\n", "  DECLARE v_consent INT DEFAULT 0;\n  DECLARE v_sanction INT DEFAULT 0;\n  DECLARE v_guardian INT DEFAULT 0;\n  DECLARE v_merge INT DEFAULT 0;\n")
FAIL = ("@bat_msg = MESSAGE_TEXT;\n    CALL", "@bat_msg = MESSAGE_TEXT;\n    ROLLBACK;\n    DROP TEMPORARY TABLE IF EXISTS TMP_MBR_PURGE;\n    CALL")
RESULT = ("'consents', v_consent)", "'consents', v_consent, 'sanctions', v_sanction, 'guardianConsents', v_guardian, 'mergeHists', v_merge)")
