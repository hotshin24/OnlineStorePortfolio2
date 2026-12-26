package com.shop.payable;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.SupplierBankAccountService.VerifyForm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** 협력사 지급 계좌 (WC-428 C, 확정판 8장의 A-2~A-8, A-10 일부, A-11) */
class SupplierBankAccountTest extends PayableTestSupport {

    @Autowired com.shop.payable.service.SupplierBankAccountPurgeBatchService purgeBatch;

    static final String A = "00000000101234", B = "00000000202345";

    @Test
    @DisplayName("세 사람이 다르다: 등록한 사람은 확인하지 못하고, 등록하거나 확인한 사람은 승인하지 못한다. 확인 없이 승인되지 않고, 확인 전에는 가린 번호도 보이지 않는다")
    void threePeople() {
        long sp = supplier("SME");
        long a = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, null, "KRW", B)));
        assertThat(as(BUYER, () -> accounts.detail(a)).get("maskedAccountNo")).isNull();
        code(CLERK, () -> accounts.verify(CLERK, a, aver(a), heard(B), null), ErrorCode.SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL);
        code(BOSS, () -> { accounts.approve(BOSS, a, aver(a)); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        as(BUYER, () -> accounts.verify(BUYER, a, aver(a), heard("0000-0000-2023-45"), null));   // 끊어 불러도 같은 번호
        code(BUYER, () -> { accounts.approve(BUYER, a, aver(a)); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL);
        code(CLERK, () -> { accounts.approve(CLERK, a, aver(a)); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL);
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET MASKED_ACCOUNT_NO = '**********1234' WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", a);
        code(BOSS, () -> { accounts.approve(BOSS, a, aver(a)); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);   // 승인 전에 보이는 끝자리만 바뀜
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET MASKED_ACCOUNT_NO = '**********2345' WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", a);
        as(BOSS, () -> { accounts.approve(BOSS, a, aver(a)); return null; });
        assertThat(as(BOSS, () -> accounts.detail(a))).containsEntry("maskedAccountNo", "**********2345").containsEntry("supplierBankAccountStatusCd", "APPROVED");
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS(' ', CHANGE_REASON_CN, VERIFICATION_RESULT_CN, MASKED_ACCOUNT_NO, MASKED_VERIFICATION_CONTACT_NO) FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", String.class, a)).doesNotContain(B);
    }

    @Test
    @DisplayName("A-11: 정해 둔 번호와 정확히 같지 않으면 000으로 시작해도 등록되지 않는다. 사유에 번호를 적어도 거절한다")
    void onlySynthetic() {
        long sp = supplier("SME");
        for (String no : List.of("00000000101235", "0000000010123", "11012345678901")) code(CLERK, () -> accounts.register(CLERK, accountForm(sp, null, "KRW", no)), ErrorCode.SUPPLIER_BANK_ACCOUNT_INPUT_INVALID);
        var f = accountForm(sp, null, "KRW", B);
        code(CLERK, () -> accounts.register(CLERK, new com.shop.payable.service.SupplierBankAccountService.AccountForm(sp, null, "KRW", "002", null, B, "시험 예금주", "까닭", f.changeRequestedAt(), "새 번호 1101234567")), ErrorCode.SUPPLIER_BANK_ACCOUNT_INPUT_INVALID);
        for (String why : List.of("0000-0000-2023-45", "010-1234-5678로 연락", "번호 1 1 0 1 2 3 4", "\uFF11\uFF11\uFF10\uFF11\uFF12\uFF13\uFF14", "11\u200B0123\u200B4567", "2026-12-01-123456"))
            code(CLERK, () -> accounts.register(CLERK, new com.shop.payable.service.SupplierBankAccountService.AccountForm(sp, null, "KRW", "002", null, B, "시험 예금주", "까닭", f.changeRequestedAt(), why)), ErrorCode.SUPPLIER_BANK_ACCOUNT_INPUT_INVALID);
        as(CLERK, () -> accounts.register(CLERK, new com.shop.payable.service.SupplierBankAccountService.AccountForm(sp, null, "KRW", "002", null, B, "시험 예금주", "까닭", f.changeRequestedAt(), "2026-12-01 메일로 12월부터 바꾼다고 함")));
    }

    @Test
    @DisplayName("저장된 담당자는 연락처가 계좌 변경 요청 30일 전부터 그대로일 때만 쓸 수 있다. 다른 정보를 고친 것은 세지 않는다")
    void contactHold() {
        long sp = supplier("SME");
        long a = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, null, "KRW", B)));
        VerifyForm f = new VerifyForm(B, "PHONE", "SUPPLIER_CONTACT", 0, null, null, "담당자와 통화함");
        code(BUYER, () -> accounts.verify(BUYER, a, aver(a), f, null), ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);   // 방금 등록한 협력사
        jdbc.update("UPDATE SCM_SUPPLIER SET CREATED_AT = ? WHERE EXTERNAL_VENDOR_ID = ?", NOW.minusDays(90), sp);
        as(BUYER, () -> { suppliers.edit(sp, sver(sp), terms("SME"), null, null, java.util.List.of(new com.shop.sourcing.service.SupplierService.Contact("새담당", "영업", "01012345678", "b@example.com"))); return null; });
        code(BUYER, () -> accounts.verify(BUYER, a, aver(a), f, null), ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        jdbc.update("UPDATE SYS_DATA_CHANGE_LOG SET LOGGED_AT = ? WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER' AND TARGET_ROW_ID = ?", NOW.minusDays(31), sp);
        as(BUYER, () -> { suppliers.edit(sp, sver(sp), terms("SME"), "A", NOW.toLocalDate(), null); return null; });   // 연락처가 아닌 것을 고쳐도 다시 기다리지 않는다
        assertThat(as(BUYER, () -> accounts.verify(BUYER, a, aver(a), f, null)).matched()).isTrue();
        assertThat(as(BUYER, () -> accounts.detail(a)).get("maskedVerificationContactNo")).isEqualTo("*******5678");
    }

    @Test
    @DisplayName("A-6: 틀린 번호를 동시에 10번 넣어도 5번에서 반려되고 실패 기록은 5행이다")
    void fiveMismatches() throws Exception {
        long sp = supplier("SME");
        long a = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, null, "KRW", B)));
        long v = aver(a);
        ExecutorService ex = Executors.newFixedThreadPool(10);
        List<Object> got = new ArrayList<>();
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> fs = new ArrayList<>();
            for (int i = 0; i < 10; i++) fs.add(ex.submit(() -> {
                go.await();
                try { return as(BUYER, () -> accounts.verify(BUYER, a, v, heard(A), null)); } catch (BusinessException e) { return e.code(); }
            }));
            go.countDown();
            for (Future<Object> f : fs) got.add(f.get());
        } finally {
            ex.shutdownNow();
        }
        assertThat(got.stream().filter(o -> o instanceof com.shop.payable.service.SupplierBankAccountService.Verified).count()).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER_BANK_ACCOUNT' AND TARGET_ROW_ID = ? AND RESULT_CD = 'FAILED'", Integer.class, a)).isEqualTo(5);
        assertThat(as(BUYER, () -> accounts.detail(a)).get("supplierBankAccountStatusCd")).isEqualTo("REJECTED");
        code(BUYER, () -> accounts.verify(BUYER, a, aver(a), heard(B), null), ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
    }

    @Test
    @DisplayName("A-2, A-3: 같은 계좌의 새 버전을 둘이 함께 등록하면 하나만, 같은 버전을 둘이 함께 승인하면 한 번만. 앞 버전의 끝과 새 버전의 시작은 같은 시각이다")
    void newVersion() throws Exception {
        long sp = supplier("SME"), first = accounts.list(sp, "APPROVED").stream().map(m -> num(m, "supplierBankAccountId")).findFirst().orElseThrow();
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET APPLY_START_AT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW.minusDays(3), first);
        List<Object> r = both(CLERK, () -> accounts.register(CLERK, accountForm(sp, 1, "KRW", B)), OTHER, () -> accounts.register(OTHER, accountForm(sp, 1, "KRW", B)));
        assertThat(r).containsOnlyOnce(ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        long v2 = (Long) r.stream().filter(o -> o instanceof Long).findFirst().orElseThrow();
        as(BUYER, () -> accounts.verify(BUYER, v2, aver(v2), heard(B), null));
        long ver = aver(v2);
        List<Object> ap = both(BOSS, () -> { accounts.approve(BOSS, v2, ver); return "ok"; }, BOSS, () -> { accounts.approve(BOSS, v2, ver); return "ok"; });
        assertThat(ap).containsExactlyInAnyOrder("ok", ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SUPPLIER_BANK_ACCOUNT a JOIN SCM_SUPPLIER_BANK_ACCOUNT b ON b.SUPPLIER_BANK_ACCOUNT_ID = ? WHERE a.SUPPLIER_BANK_ACCOUNT_ID = ? AND a.SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'ENDED' AND a.APPLY_END_AT = b.APPLY_START_AT", Integer.class, v2, first)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER_BANK_ACCOUNT' AND TARGET_ROW_ID = ?", Integer.class, first)).as("등록, 확인, 승인, 종료").isEqualTo(4);
    }

    @Test
    @DisplayName("A-5: 요청한 뒤 계좌를 멈추면 승인과 송금 시작이 409이고 지급의 계좌는 그대로다. 돌려보내 새 계좌로 다시 요청하고 승인을 다시 받아야 나간다")
    void accountChangedAfterRequest() {
        long sp = supplier("SME");
        long a = num(accounts.list(sp, "APPROVED").getFirst(), "supplierBankAccountId");
        String p = agreed(sp);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        as(CLERK, () -> { accounts.suspend(a, aver(a), "메일이 의심스러움"); return null; });
        code(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        assertThat(num(detail(p, BOSS), "supplierBankAccountId")).isEqualTo(a);
        as(BOSS, () -> { payments.sendBack(BOSS, p, ver(p), "계좌를 멈춤"); return null; });
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        long b = account(sp, null, "KRW", B);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), b); return null; });
        code(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);   // 승인부터 다시
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); payments.startTransfer(BOSS, p, ver(p)); return null; });
        long other = supplier("SME"), theirs = num(accounts.list(other, "APPROVED").getFirst(), "supplierBankAccountId");
        String q = agreed(supplier("SME"));
        code(CLERK, () -> { payments.request(CLERK, q, ver(q), theirs); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_INPUT_INVALID);
    }

    @Test
    @DisplayName("A-4: 계좌를 멈추기와 지급 요청이 함께 오면 먼저 온 쪽이 이긴다. 요청됐다면 그 순간 승인된 계좌이고, 멈춘 뒤에는 송금이 막힌다")
    void suspendWhileRequesting() throws Exception {
        for (int i = 0; i < 4; i++) {
            long sp = supplier("SME");
            long a = num(accounts.list(sp, "APPROVED").getFirst(), "supplierBankAccountId"), av = aver(a);
            String p = agreed(sp);
            long pv = ver(p);
            List<Object> r = both(CLERK, () -> { payments.request(CLERK, p, pv, a); return "ok"; }, OTHER, () -> { accounts.suspend(a, av, "의심"); return "ok"; });
            assertThat(r.get(1)).isEqualTo("ok");
            assertThat(r.get(0)).isIn("ok", ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
            if ("ok".equals(r.get(0))) code(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT);
        }
    }

    @Test
    @DisplayName("A-7: 다른 협력사의 암호문과 해시를 DB에서 옮겨 넣으면 지급에 쓰이지 않는다")
    void copiedCiphertext() {
        long s1 = supplier("SME"), s2 = supplier("SME");
        long a = num(accounts.list(s1, "APPROVED").getFirst(), "supplierBankAccountId"), b = num(accounts.list(s2, "APPROVED").getFirst(), "supplierBankAccountId");
        String p = agreed(s1);
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT x JOIN SCM_SUPPLIER_BANK_ACCOUNT y ON y.SUPPLIER_BANK_ACCOUNT_ID = ? SET x.ACCOUNT_NUMBER_ENC = y.ACCOUNT_NUMBER_ENC, x.ACCOUNT_NUMBER_HASH = y.ACCOUNT_NUMBER_HASH WHERE x.SUPPLIER_BANK_ACCOUNT_ID = ?", b, a);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; }, ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);
        assertThat(accounts.list(s1, null).getFirst().get("sharedYn")).as("같은 번호를 쓰는 다른 협력사가 있음을 알림").isEqualTo("Y");
        assertThat(daily.sample("ACCOUNT_PROOF", 10)).as("매일 확인도 찾는다").containsExactly("SCM_SUPPLIER_BANK_ACCOUNT:" + a);
        as(OTHER, () -> { accounts.suspend(a, aver(a), "암호문이 바뀜"); return null; });
    }

    @Test
    @DisplayName("A-8: 끝난 계좌라도 나갈 지급이 남아 있으면 파기하지 않는다. 지급을 취소하면 번호, 해시, 이름, 연락처를 비우고 다시 하면 아무 일도 없다")
    void purge() {
        long sp = supplier("SME");
        long a = num(accounts.list(sp, "APPROVED").getFirst(), "supplierBankAccountId");
        String p = agreed(sp);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; });
        LocalDateTime old = NOW.minusMonths(13);
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET APPLY_START_AT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", old, a);
        as(BOSS, () -> { accounts.end(a, aver(a), "거래 은행이 바뀜"); return null; });
        assertThat(accounts.purgeTargets(10)).doesNotContain(a);
        jdbc.update("UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET PII_RETENTION_END_DT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW.toLocalDate(), a);
        assertThat(as(BOSS, () -> accounts.purge(a))).as("요청된 지급이 있음").isFalse();
        as(CLERK, () -> { payments.cancel(p, ver(p), "계좌를 끝냄"); return null; });
        long run = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        try {
            purgeBatch.purge();   // 매일 04:15의 작업
            assertThat(jdbc.queryForList("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", String.class, run)).containsExactly("SUCCEEDED");
        } finally {
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", run);
        }
        assertThat(as(BOSS, () -> accounts.purge(a))).isFalse();
        var d = as(BOSS, () -> accounts.detail(a));
        assertThat(d.get("maskedAccountNo")).isNull();
        assertThat(d.get("accountHolderNm")).isNull();
        assertThat(num(detail(p, BOSS), "accountVer")).isEqualTo(1);
        // 사람이 적은 글에는 이름이 들어 있을 수 있어 함께 지운다 (D23-46)
        assertThat(jdbc.queryForMap("SELECT ACCOUNT_HOLDER_DIFFERENCE_REASON_CN AS a, CHANGE_REASON_CN AS b, VERIFICATION_RESULT_CN AS c, STATUS_CHANGE_REASON_CN AS d FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", a))
                .containsEntry("a", null).containsEntry("b", "(파기함)").containsEntry("c", "(파기함)").containsEntry("d", "(파기함)");
        assertThat(jdbc.queryForList("SELECT STATUS_CHANGE_REASON_CN FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER_BANK_ACCOUNT' AND TARGET_ROW_ID = ?", String.class, a)).contains("(파기함)").doesNotContain("거래 은행이 바뀜");
    }

    /** 협력사가 금액을 확인한 지급. 요청하기 바로 전 */
    private String agreed(long sp) {
        String p = ready(sp);
        confirm(p, 3_800_000);
        return p;
    }
}
