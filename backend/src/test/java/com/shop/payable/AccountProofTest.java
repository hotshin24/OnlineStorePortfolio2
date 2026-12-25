package com.shop.payable;

import com.shop.common.crypto.CryptoProperties;
import com.shop.common.crypto.ProofProperties;
import com.shop.common.crypto.ProofSigner;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 승인한 협력사 계좌가 바뀌면 송금 전에 멈춘다 (WC-457 A, 확정_계좌위변조확인.md 6장). DB를 직접 고쳐 본다 */
class AccountProofTest extends PayableTestSupport {

    static final String A = "00000000101234", B = "00000000202345", LOG = "SYS_ADMIN_ACTION_LOG";

    @Autowired com.shop.sourcing.service.SourcingDailyCheckService sourcing;
    @Autowired ProofProperties keys;
    @Autowired CryptoProperties others;

    @Override
    boolean tampers() { return true; }

    @Test
    @DisplayName("아무것도 바꾸지 않았으면 매일 확인은 0건이다. 시험 자료의 승인된 계좌도 마찬가지다")
    void nothingChanged() {
        approved(supplier("SME"));
        for (String r : daily.rules()) assertThat(daily.sample(r, 10)).as(r).isEmpty();
    }

    @Test
    @DisplayName("T-1~T-3, T-12, T-14: 승인된 지급에서 번호, 은행, 예금주, 버전, 금액, 계좌 가운데 하나만 DB에서 바꿔도 송금이 막히고 이체 번호가 생기지 않는다. 되돌리면 정상으로 나간다")
    void changedValues() {
        long sp = supplier("SME"), a = theirs(sp), second = account(sp, null, "KRW", B);
        String p = agreed(sp);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        assertThat(detail(p, BOSS)).containsEntry("accountProofFailed", false);
        long before = daily.count("PAYMENT_PROOF");
        byte[] enc = jdbc.queryForObject("SELECT ACCOUNT_NUMBER_ENC FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", byte[].class, a), hash = jdbc.queryForObject("SELECT ACCOUNT_NUMBER_HASH FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", byte[].class, a);
        byte[] otherEnc = cipher.encrypt(sp + ":1:1|" + B), otherHash = hasher.hmac(hasher.currentVersion(), B);
        String acc = "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET %s WHERE SUPPLIER_BANK_ACCOUNT_ID = " + a, pay = "UPDATE SCM_SUPPLIER_PAYMENT SET %s WHERE SUPPLIER_PAYMENT_NO = '" + p + "'";

        jdbc.update(acc.formatted("ACCOUNT_NUMBER_ENC = ?"), (Object) otherEnc);
        blocked(p, "암호문만");
        jdbc.update(acc.formatted("ACCOUNT_NUMBER_HASH = ?"), (Object) otherHash);
        blocked(p, "암호문과 해시를 함께: 키를 아는 서버로 만든 것이라 서로는 맞다");
        assertThat(detail(p, BOSS)).containsEntry("accountProofFailed", true);
        assertThat(((Map<?, ?>) detail(p, BOSS).get("actions")).get("startTransfer").toString()).contains("승인한 계좌와 다릅니다");
        assertThat(as(BOSS, () -> accounts.detail(a))).containsEntry("proofFailed", true);
        assertThat(daily.count("PAYMENT_PROOF")).as("매일 확인도 찾는다").isEqualTo(before + 1);
        assertThat(daily.sample("ACCOUNT_PROOF", 100)).contains("SCM_SUPPLIER_BANK_ACCOUNT:" + a);
        jdbc.update(acc.formatted("ACCOUNT_NUMBER_ENC = ?, ACCOUNT_NUMBER_HASH = ?"), enc, hash);

        swap(p, acc, "BANK_CD = '088'", "BANK_CD = '002'");
        swap(p, acc, "ACCOUNT_HOLDER_NM = '다른 사람'", "ACCOUNT_HOLDER_NM = '시험 예금주'");
        swap(p, acc, "MASKED_ACCOUNT_NO = '**********2345'", "MASKED_ACCOUNT_NO = '**********1234'");   // 사람이 화면에서 보는 끝자리만
        swap(p, acc, "ACCOUNT_VER = 9", "ACCOUNT_VER = 1");
        swap(p, acc, "APPROVED_BY_ADMIN_USER_ID = 22", "APPROVED_BY_ADMIN_USER_ID = 1");
        swap(p, pay, "PAYMENT_FOREIGN_AMT = 4180001, PAYMENT_KRW_AMT = 4180001, VAT_AMT = 380001, VAT_BASIS_CN = '시험'", "PAYMENT_FOREIGN_AMT = 4180000, PAYMENT_KRW_AMT = 4180000, VAT_AMT = 380000, VAT_BASIS_CN = NULL");
        swap(p, pay, "SUPPLIER_BANK_ACCOUNT_ID = " + second, "SUPPLIER_BANK_ACCOUNT_ID = " + a);
        swap(p, pay, "REQUESTED_BY_ADMIN_USER_ID = 7", "REQUESTED_BY_ADMIN_USER_ID = 21");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + LOG + " WHERE TARGET_ROW_ID IN (?, ?, ?) AND TARGET_TABLE_NM LIKE 'SCM_SUPPLIER_%' AND RESULT_CD = 'FAILED' AND JSON_EXTRACT(REFERENCE_JSON, '$.\"까닭\"') IS NOT NULL", Integer.class, a, second, pid(p)))
                .as("막힌 사실은 지급이 되돌려져도 남는다").isGreaterThanOrEqualTo(10);

        // 암호문을 새로 만들어도 번호가 같으면 통과한다 (암호화 키를 바꿀 때)
        jdbc.update(acc.formatted("ACCOUNT_NUMBER_ENC = ?"), (Object) cipher.encrypt(sp + ":1:1|" + A));
        as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
        assertThat(state(p)).isEqualTo("SENDING");
        assertThat(daily.count("PAYMENT_PROOF")).isEqualTo(before);

        // 송금 중에 번호나 이체 번호가 바뀌면 매일 확인이 찾는다
        jdbc.update(acc.formatted("ACCOUNT_NUMBER_ENC = ?, ACCOUNT_NUMBER_HASH = ?"), otherEnc, otherHash);
        assertThat(daily.count("PAYMENT_PROOF")).isEqualTo(before + 1);
        jdbc.update(acc.formatted("ACCOUNT_NUMBER_ENC = ?, ACCOUNT_NUMBER_HASH = ?"), enc, hash);
        jdbc.update(pay.formatted("TRANSFER_REFERENCE_NO = CONCAT(SUPPLIER_PAYMENT_NO, '-9'), TRANSFER_ATTEMPT_JSON = '[{\"transferReferenceNo\":\"X\",\"result\":\"FAILED\"}]'"));
        assertThat(daily.count("PAYMENT_PROOF")).isEqualTo(before + 1);
        jdbc.update(pay.formatted("TRANSFER_REFERENCE_NO = SUPPLIER_PAYMENT_NO, TRANSFER_ATTEMPT_JSON = NULL"));
        assertThat(daily.count("PAYMENT_PROOF")).isEqualTo(before);
    }

    @Test
    @DisplayName("T-4, T-5, T-14: 승인 기록을 지우거나, 가운데나 마지막 줄을 지우거나, 가짜 줄이나 다른 계좌의 맞는 줄을 넣거나, 종류만 바꾸면 막힌다")
    void changedRecords() {
        long sp = supplier("SME"), a = theirs(sp), other = theirs(supplier("SME"));
        String p = agreed(sp);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        long ap = log("SCM_SUPPLIER_BANK_ACCOUNT", a, "ACCOUNT_APPROVED"), rq = log("SCM_SUPPLIER_PAYMENT", pid(p), "PAYMENT_REQUESTED"), ok = log("SCM_SUPPLIER_PAYMENT", pid(p), "PAYMENT_APPROVED");
        // 지운 것과 같게: 그 줄이 이 계좌나 지급의 것이 아니게 한다
        for (long id : List.of(ap, rq, ok)) {
            jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE ADMIN_ACTION_LOG_ID = ?", id);
            blocked(p, "줄을 지움 " + id);
            jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE ADMIN_ACTION_LOG_ID = ?", id);
        }
        for (String[] x : new String[][] {{"$.proof.kind", "PAYMENT_STARTED", "PAYMENT_APPROVED"}, {"$.proof.keyVer", "9", "1"}, {"$.proof.at", "2026-12-06T11:00", "2026-12-06T12:00"}}) {
            jdbc.update("UPDATE " + LOG + " SET REFERENCE_JSON = JSON_SET(REFERENCE_JSON, ?, ?) WHERE ADMIN_ACTION_LOG_ID = ?", x[0], x[1], ok);
            blocked(p, x[0]);
            jdbc.update("UPDATE " + LOG + " SET REFERENCE_JSON = JSON_SET(REFERENCE_JSON, ?, ?) WHERE ADMIN_ACTION_LOG_ID = ?", x[0], x[2], ok);
        }
        String copy = "INSERT INTO " + LOG + " (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, ?, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY FROM " + LOG + " WHERE ADMIN_ACTION_LOG_ID = ?";
        // 다른 계좌의 맞는 줄을 이 계좌의 것으로
        jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE ADMIN_ACTION_LOG_ID = ?", ap);
        jdbc.update(copy, a, log("SCM_SUPPLIER_BANK_ACCOUNT", other, "ACCOUNT_APPROVED"));
        blocked(p, "다른 계좌의 줄");
        jdbc.update("DELETE FROM " + LOG + " WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER_BANK_ACCOUNT' AND TARGET_ROW_ID = ? AND JSON_CONTAINS_PATH(REFERENCE_JSON, 'one', '$.proof')", a);
        jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE ADMIN_ACTION_LOG_ID = ?", ap);
        assertThat(detail(p, BOSS)).as("여기까지 되돌리면 정상").containsEntry("accountProofFailed", false);

        // 가짜 줄을 하나 더 넣은 지급은 되살릴 수 없다. 취소하고 새로 만든다
        jdbc.update(copy, pid(p), ok);
        blocked(p, "가짜 줄");
        code(BOSS, () -> { payments.sendBack(BOSS, p, ver(p), "다시 보기"); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        as(CLERK, () -> { payments.cancel(p, ver(p), "기록이 맞지 않음"); return null; });
        String q = as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
        confirm(q, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, q, ver(q), a); return null; });
        as(BOSS, () -> { payments.approve(BOSS, q, ver(q)); payments.startTransfer(BOSS, q, ver(q)); return null; });
        assertThat(state(q)).isEqualTo("SENDING");
    }

    @Test
    @DisplayName("T-6, T-10, T-15: 끝낸 계좌를 되살려도, 기록까지 지우고 되살려도(새 버전이 있으면) 막힌다. 새 버전을 등록, 확인, 승인하면 다시 지급할 수 있다. 새 버전이 없을 때 마지막 기록까지 지우면 찾지 못한다(한계)")
    void revived() {
        long sp = supplier("SME"), a = theirs(sp);
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET APPLY_START_AT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW.minusDays(3), a);
        as(BOSS, () -> { accounts.end(a, aver(a), "거래 은행이 바뀜"); return null; });
        String revive = "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED', APPLY_END_AT = NULL, PII_RETENTION_END_DT = NULL WHERE SUPPLIER_BANK_ACCOUNT_ID = ?";
        String p = agreed(sp);
        jdbc.update(revive, a);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; }, ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);

        long ended = log("SCM_SUPPLIER_BANK_ACCOUNT", a, "ACCOUNT_ENDED");
        jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE ADMIN_ACTION_LOG_ID = ?", ended);
        assertThat(as(BOSS, () -> accounts.detail(a))).as("T-15의 한계: 마지막 기록까지 지우면 남은 기록이 모두 맞는다. 서버 로그에만 남아 있다").containsEntry("proofFailed", false);
        jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE ADMIN_ACTION_LOG_ID = ?", ended);

        as(BOSS, () -> { accounts.suspend(a, aver(a), "승인한 값과 다름"); return null; });   // 막힌 계좌는 멈추고 새 버전을 등록한다
        long v2 = account(sp, 1, "KRW", B);
        String end = "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'ENDED', APPLY_END_AT = '%s', PII_RETENTION_END_DT = '" + NOW.toLocalDate().plusYears(1) + "', STATUS_CHANGE_REASON_CN = '시험' WHERE SUPPLIER_BANK_ACCOUNT_ID = ?";
        jdbc.update(end.formatted(NOW.plusDays(1)), v2);   // 한 계좌에서 승인이나 중지인 버전은 하나뿐이다
        jdbc.update(revive, a);
        jdbc.update("UPDATE " + LOG + " SET TARGET_ROW_ID = -TARGET_ROW_ID WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER_BANK_ACCOUNT' AND TARGET_ROW_ID = ? AND JSON_UNQUOTE(JSON_EXTRACT(REFERENCE_JSON, '$.proof.kind')) <> 'ACCOUNT_APPROVED'", a);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; }, ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);   // 새 버전이 승인된 적이 있다
        jdbc.update(end.formatted(NOW), a);
        jdbc.update(revive, v2);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), v2); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); payments.startTransfer(BOSS, p, ver(p)); return null; });
        assertThat(state(p)).isEqualTo("SENDING");
    }

    @Test
    @DisplayName("T-9: 키를 바꿔도 옛 키로 적은 승인은 통과한다. 키가 없으면 승인과 지급은 503이고 매일 확인은 확인하지 못함이며, 의심스러운 계좌를 멈추는 일은 된다")
    void keys() {
        ProofSigner now = (ProofSigner) ReflectionTestUtils.getField(proof, "signer");
        try {
            ReflectionTestUtils.setField(proof, "signer", new ProofSigner(new ProofProperties(keys.keys(), "0"), others));
            long sp = supplier("SME"), a = theirs(sp);
            assertThat(jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(REFERENCE_JSON, '$.proof.keyVer')) FROM " + LOG + " WHERE ADMIN_ACTION_LOG_ID = ?", String.class, log("SCM_SUPPLIER_BANK_ACCOUNT", a, "ACCOUNT_APPROVED"))).isEqualTo("0");
            ReflectionTestUtils.setField(proof, "signer", now);
            String p = agreed(sp);
            as(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; });

            ReflectionTestUtils.setField(proof, "signer", new ProofSigner(new ProofProperties(Map.of("1", ""), "1"), others));
            code(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; }, ErrorCode.PROOF_KEY_MISSING);
            code(CLERK, () -> daily.count("ACCOUNT_PROOF"), ErrorCode.PROOF_KEY_MISSING);
            assertThat(as(BOSS, () -> accounts.detail(a)).get("proofFailed")).isNull();
            var run = sourcing.dailyCheck();   // T-16
            assertThat(jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, run.batchRunId)).as("확인하지 못한 날은 성공이 아니다").isEqualTo("PARTIALLY_FAILED");
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", run.batchRunId);
            as(BOSS, () -> { accounts.suspend(a, aver(a), "의심스러움"); return null; });
            ReflectionTestUtils.setField(proof, "signer", now);
            jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED' WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", a);
            code(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);   // 키 없이 멈춘 계좌도 되살리지 못한다
        } finally {
            ReflectionTestUtils.setField(proof, "signer", now);
        }
    }

    @Test
    @DisplayName("T-8: 송금 시작과 DB에서 번호 바꾸기가 겹쳐도, 시작했으면 승인한 번호였고 바뀐 뒤에는 시작하지 못한다")
    void together() throws Exception {
        for (int i = 0; i < 4; i++) {
            long sp = supplier("SME"), a = theirs(sp);
            String p = approved(sp);
            long v = ver(p);
            byte[] enc = cipher.encrypt(sp + ":1:1|" + B), hash = hasher.hmac(hasher.currentVersion(), B);
            List<Object> r = both(BOSS, () -> { payments.startTransfer(BOSS, p, v); return "ok"; },
                    OTHER, () -> jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET ACCOUNT_NUMBER_ENC = ?, ACCOUNT_NUMBER_HASH = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", enc, hash, a));
            assertThat(r.getFirst()).isIn("ok", ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);
            assertThat(state(p)).isEqualTo("ok".equals(r.getFirst()) ? "SENDING" : "APPROVED");
            assertThat(daily.sample("PAYMENT_PROOF", 1000)).as("어느 쪽이든 매일 확인이 찾는다").contains("SCM_SUPPLIER_PAYMENT:" + pid(p));
        }
    }

    // ---------------------------------------------------------------- 도우미

    private void swap(String p, String sql, String to, String back) {
        jdbc.update(sql.formatted(to));
        blocked(p, to);
        jdbc.update(sql.formatted(back));
    }

    private void blocked(String p, String what) {
        try {
            as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
            throw new AssertionError("막히지 않음: " + what);
        } catch (BusinessException e) {
            assertThat(e.code()).as(what).isEqualTo(ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);
            assertThat(e.getMessage()).doesNotContain("은행", "예금주", B);
        }
        assertThat(jdbc.queryForMap("SELECT SUPPLIER_PAYMENT_STATUS_CD AS s, TRANSFER_REFERENCE_NO AS r FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", p)).as(what).containsEntry("s", "APPROVED").containsEntry("r", null);
    }

    private String agreed(long sp) {
        String p = ready(sp);
        confirm(p, 3_800_000);
        return p;
    }

    private long theirs(long sp) { return jdbc.queryForObject("SELECT MIN(SUPPLIER_BANK_ACCOUNT_ID) FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_VENDOR_ID = ?", Long.class, sp); }

    private long pid(String p) { return jdbc.queryForObject("SELECT SUPPLIER_PAYMENT_ID FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p); }

    private long log(String table, long id, String kind) {
        return jdbc.queryForObject("SELECT MAX(ADMIN_ACTION_LOG_ID) FROM " + LOG + " WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? AND JSON_UNQUOTE(JSON_EXTRACT(REFERENCE_JSON, '$.proof.kind')) = ?", Long.class, table, id, kind);
    }
}
