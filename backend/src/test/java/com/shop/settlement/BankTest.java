package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.excel.ExcelForm;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import com.shop.settlement.BankService.Uploaded;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 통장 거래와 대사. 보낸 이체는 시험용 업무 하나로 흉내 낸다. 실제로 커밋하고 끝나면 이번에 넣은 행을 지운다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, BankTest.Fake.class})
class BankTest {

    static final long ADMIN = 1, PG = 71;
    static final String MID = "s20-bank-mid";

    /** 시험용 이체. 표 이름은 실제 표를 쓰지만 행은 만들지 않는다(값 참조라 FK가 없다) */
    @TestConfiguration
    static class Fake {
        @Bean FakeOwner fakeOwner() { return new FakeOwner(); }
    }

    static class FakeOwner implements BankTransferOwner {
        final Map<String, Transfer> sent = new ConcurrentHashMap<>();
        final List<Long> done = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<Long> back = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Transfer> unseen = List.of();
        boolean fail;
        @Override public String targetCd() { return "REFUND_TRANSFER"; }
        @Override public String tableNm() { return "PAY_PAYMENT_REFUND_DETAIL"; }
        @Override public Transfer lock(String no) { return sent.get(no); }
        @Override public void reconciled(long rowId, long bankId, LocalDateTime at) { if (fail) throw new IllegalStateException("test"); done.add(rowId); }
        @Override public void returned(long rowId, long bankId, LocalDateTime at) { back.add(rowId); }
        @Override public List<Transfer> findUnseen(LocalDateTime before) { return unseen; }
    }

    @Autowired BankService service;
    @Autowired FakeOwner owner;
    @Autowired MediaStorage storage;
    @Autowired JdbcTemplate jdbc;

    final LocalDate day = LocalDate.now().minusDays(10);

    // 기존 시연 자료와 이 시험이 새로 만든 대사 실행을 구분한다.
    long priorRun;

    @BeforeEach
    void reset() {
        priorRun = jdbc.queryForObject("SELECT COALESCE(MAX(SETTLEMENT_RUN_ID), 0) FROM SCM_SETTLEMENT_RECONCILIATION_RUN", Long.class);
        owner.sent.clear();
        owner.done.clear();
        owner.back.clear();
        owner.unseen = List.of();
        owner.fail = false;
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE SETTLEMENT_RUN_ID > ? ORDER BY RECONCILIATION_DIFFERENCE_ID DESC", priorRun);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE SETTLEMENT_RUN_ID > ?", priorRun);
        jdbc.update("UPDATE SCM_SETTLEMENT_BANK_TRANSACTION SET MATCH_STATUS_CD = 'UNMATCHED', PAIRED_BANK_TRANSACTION_ID = NULL WHERE MATCH_STATUS_CD = 'RETURNED' AND BANK_TRANSACTION_NO LIKE 's20-%'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO LIKE 's20-%'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_PG_PAYOUT WHERE PG_MID_VAL LIKE 's20-bank%'");
        for (String u : jdbc.queryForList("SELECT FILE_URL FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE FILE_NM LIKE 's20-%'", String.class)) storage.delete(u);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE FILE_NM LIKE 's20-%'");
    }

    static <T> T act(java.util.function.Supplier<T> w) { return ActorContext.callAs(Actor.admin(ADMIN), w); }

    static void run(Runnable r) { act(() -> { r.run(); return null; }); }

    static void code(Runnable r, ErrorCode c) { assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(c)); }

    List<String> row(String no, String inOut, long amt, String ref) { return Arrays.asList("OPERATING", no, day + " 10:00:00", inOut, String.valueOf(amt), null, "적요", "신한 110-123-456789", ref); }

    @SafeVarargs
    final Uploaded upload(List<String>... rows) { return act(() -> service.upload(ADMIN, day, day, "s20-bank.xlsx", ExcelForm.write("은행 거래", BankService.HEADERS, List.of(rows)))); }

    String tx(String no) {
        return jdbc.queryForObject("SELECT CONCAT_WS('/', MATCH_STATUS_CD, COALESCE(BANK_MATCH_TARGET_CD, '-'), COALESCE(MATCHED_ROW_ID, '-')) FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO = ?", String.class, no);
    }

    long id(String no) { return jdbc.queryForObject("SELECT BANK_TRANSACTION_ID FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO = ?", Long.class, no); }

    List<String> differences() {
        return jdbc.queryForList("SELECT CONCAT_WS('/', DIFFERENCE_TYPE_CD, COALESCE(OUR_AMT, '-'), COALESCE(COUNTERPART_AMT, '-')) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE"
                + " WHERE SETTLEMENT_RUN_ID > ?"
                + " AND (TARGET_TABLE_NM <> 'SCM_SETTLEMENT_BANK_TRANSACTION' OR TARGET_ROW_ID IN (SELECT BANK_TRANSACTION_ID FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO LIKE 's20-%'))"
                + " AND (TARGET_TABLE_NM <> 'SCM_SETTLEMENT_PG_PAYOUT' OR TARGET_ROW_ID IN (SELECT PG_PAYOUT_ID FROM SCM_SETTLEMENT_PG_PAYOUT WHERE PG_MID_VAL LIKE 's20-bank%')) ORDER BY 1", String.class, priorRun);
    }

    long payout(String mid, LocalDate d, long amt) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_PG_PAYOUT (EXTERNAL_VENDOR_ID, PG_MID_VAL, PAYOUT_DT, APPROVED_AMT, EXPECTED_PAYOUT_AMT, TRANSACTION_CNT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, ?, 1, 'SYSTEM', 's20')",
                PG, mid, d, amt, amt);
        return jdbc.queryForObject("SELECT PG_PAYOUT_ID FROM SCM_SETTLEMENT_PG_PAYOUT WHERE PG_MID_VAL = ? AND PAYOUT_DT = ?", Long.class, mid, d);
    }

    String payout(long id) { return jdbc.queryForObject("SELECT CONCAT_WS('/', PG_PAYOUT_STATUS_CD, COALESCE(DEPOSITED_AMT, '-')) FROM SCM_SETTLEMENT_PG_PAYOUT WHERE PG_PAYOUT_ID = ?", String.class, id); }

    @Test
    @DisplayName("나간 돈은 번호, 금액, 출금 방향이 모두 같을 때만 완료. 1원이 다르거나, 번호가 다르거나, 번호가 비었거나, 입금으로 적혔으면 완료가 아님")
    void withdrawalNeedsAllThree() {
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, 5000L, null, null));
        owner.sent.put("T-2", new BankTransferOwner.Transfer(902, 5000L, null, null));
        owner.sent.put("T-3", new BankTransferOwner.Transfer(903, 5000L, null, null));
        owner.sent.put("T-4", new BankTransferOwner.Transfer(904, 5000L, "승인 전", null));
        upload(row("s20-ok", "출금", 5000, "T-1"), row("s20-won", "출금", 5001, "T-2"), row("s20-in", "입금", 5000, "T-3"), row("s20-no", "출금", 5000, "T-9"), row("s20-nil", "출금", 5000, null), row("s20-early", "출금", 5000, "T-4"));
        assertThat(owner.done).containsExactly(901L);
        assertThat(tx("s20-ok")).isEqualTo("MATCHED/REFUND_TRANSFER/901");
        assertThat(tx("s20-won")).startsWith("DIFFERENT/-");
        assertThat(tx("s20-early")).startsWith("DIFFERENT/-");
        for (String n : List.of("s20-in", "s20-no", "s20-nil")) assertThat(tx(n)).as(n).startsWith("UNMATCHED/-");
        assertThat(jdbc.queryForList("SELECT OUR_VAL FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE TARGET_ROW_ID = 904 AND TARGET_TABLE_NM = 'PAY_PAYMENT_REFUND_DETAIL'", String.class)).containsExactly("승인 전");
        assertThat(differences()).containsExactly("AMOUNT_MISMATCH/5000/5000", "AMOUNT_MISMATCH/5000/5001", "ONLY_COUNTERPART/-/5000", "UNIDENTIFIED_WITHDRAWAL/-/5000", "UNIDENTIFIED_WITHDRAWAL/-/5000");
    }

    @Test
    @DisplayName("같은 이체 번호의 출금이 둘이면 하나만 맞고 둘째는 주인 없는 출금. 업무 처리가 실패하면 맞춘 것도 되돌아가고 다시 돌리면 맞음")
    void onceAndRollback() {
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, 5000L, null, null));
        owner.fail = true;
        upload(row("s20-a", "출금", 5000, "T-1"), row("s20-b", "출금", 5000, "T-1"));
        assertThat(tx("s20-a")).startsWith("UNMATCHED/-");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE SETTLEMENT_RUN_ID > ? AND SETTLEMENT_RUN_STATUS_CD = 'FAILED'", Integer.class, priorRun)).isEqualTo(1);
        owner.fail = false;
        run(() -> service.reconcile(day, day, ADMIN, null));
        run(() -> service.reconcile(day, day, ADMIN, null));
        assertThat(owner.done).containsExactly(901L);
        assertThat(List.of(tx("s20-a"), tx("s20-b"))).containsExactly("MATCHED/REFUND_TRANSFER/901", "UNMATCHED/-/-");
        assertThat(differences()).containsExactly("UNIDENTIFIED_WITHDRAWAL/-/5000");
    }

    @Test
    @DisplayName("금액을 아직 모르는 외화 지급은 까닭과 함께 차이로 남고, 담당자가 금액을 적은 뒤 다시 돌리면 맞음")
    void unknownAmount() {
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, null, "담당자가 완료로 적어 주세요", null));
        upload(row("s20-a", "출금", 5000, "T-1"));
        assertThat(tx("s20-a")).startsWith("DIFFERENT/-");
        assertThat(differences()).containsExactly("AMOUNT_MISMATCH/-/5000");
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, 5000L, null, null));
        run(() -> service.reconcile(day, day, ADMIN, null));
        assertThat(tx("s20-a")).isEqualTo("MATCHED/REFUND_TRANSFER/901");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('/', DIFFERENCE_STATUS_CD, DIFFERENCE_RESOLUTION_CD, RESPONSIBLE_ADMIN_USER_ID) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE TARGET_ROW_ID = 901 AND TARGET_TABLE_NM = 'PAY_PAYMENT_REFUND_DETAIL'", String.class))
                .containsExactly("RESOLVED/OUR_RECORD_FIXED/" + ADMIN);
    }

    @Test
    @DisplayName("대사 둘이 동시에 돌아도 이체 하나는 한 번만 완료")
    void concurrent() throws Exception {
        upload(row("s20-a", "출금", 5000, "T-1"));
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, 5000L, null, null));
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> f = new ArrayList<>();
            for (int i = 0; i < 2; i++) f.add(pool.submit(() -> { go.await(); run(() -> service.reconcile(day, day, ADMIN, null)); return null; }));
            go.countDown();
            for (Future<?> x : f) x.get(30, TimeUnit.SECONDS);
        }
        assertThat(owner.done).containsExactly(901L);
        assertThat(tx("s20-a")).isEqualTo("MATCHED/REFUND_TRANSFER/901");
    }

    @Test
    @DisplayName("PG 입금: 짝이 하나뿐이면 저절로 맞음. 같은 금액의 지급이 둘이면 사람이 고름. 골랐는데 금액이 다르면 지급은 금액 다름과 차이 건")
    void deposits() {
        long one = payout(MID, day, 70_000), a = payout(MID + "-a", day, 30_000), b = payout(MID + "-b", day, 30_000), c = payout(MID + "-c", day.minusDays(1), 9_000);
        upload(row("s20-1", "입금", 70_000, null), row("s20-2", "입금", 30_000, null), row("s20-3", "입금", 8_999, null));
        assertThat(payout(one)).isEqualTo("MATCHED/70000");
        assertThat(tx("s20-1")).isEqualTo("MATCHED/PG_PAYOUT/" + one);
        assertThat(List.of(payout(a), payout(b), payout(c))).containsOnly("EXPECTED/-");
        run(() -> service.matchPgDeposit(id("s20-2"), b, ADMIN));
        assertThat(List.of(payout(a), payout(b))).containsExactly("EXPECTED/-", "MATCHED/30000");
        run(() -> service.matchPgDeposit(id("s20-3"), c, ADMIN));
        assertThat(payout(c)).isEqualTo("MISMATCHED/8999");
        assertThat(differences()).contains("AMOUNT_MISMATCH/9000/8999");
        code(() -> run(() -> service.matchPgDeposit(id("s20-2"), a, ADMIN)), ErrorCode.SETTLEMENT_STATE);
    }

    @Test
    @DisplayName("같은 파일은 거절, 겹친 기간의 같은 거래는 건너뜀, 같은 번호인데 금액이 다르면 파일 전체 거절, 틀린 줄이 있으면 아무것도 저장하지 않음")
    void upload() {
        assertThat(upload(row("s20-a", "입금", 100, null)).addedCnt()).isEqualTo(1);
        code(() -> upload(row("s20-a", "입금", 100, null)), ErrorCode.SETTLEMENT_STATE);
        Uploaded u = upload(row("s20-a", "입금", 100, null), row("s20-b", "입금", 200, null));
        assertThat(List.of(u.addedCnt(), u.skippedCnt())).containsExactly(1, 1);
        code(() -> upload(row("s20-c", "입금", 300, null), row("s20-a", "입금", 101, null)), ErrorCode.SETTLEMENT_STATE);
        code(() -> upload(row("s20-d", "출금", -5, null)), ErrorCode.EXCEL_ROWS_INVALID);
        assertThat(jdbc.queryForList("SELECT BANK_TRANSACTION_NO FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO LIKE 's20-%' ORDER BY 1", String.class)).containsExactly("s20-a", "s20-b");
    }

    @Test
    @DisplayName("상대 계좌는 표에도 남긴 파일에도 끝 세 자리만")
    void masked() {
        Uploaded u = upload(row("s20-a", "입금", 100, null));
        assertThat(jdbc.queryForObject("SELECT COUNTERPART_ACCOUNT_MASKED_VAL FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO = 's20-a'", String.class)).isEqualTo("신한 ***-***-***789");
        byte[] kept = storage.read(jdbc.queryForObject("SELECT FILE_URL FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE EXTERNAL_FILE_ID = ?", String.class, u.externalFileId()));
        assertThat(ExcelForm.read(kept, BankService.HEADERS, 10).getFirst().get(7)).isEqualTo("신한 ***-***-***789");
    }

    @Test
    @DisplayName("되돌아온 송금: 금액이 다르면 못 묶음. 묶으면 업무에 한 번 알리고, 새 번호로 다시 보낸 출금이 같은 지급과 맞음")
    void returned() {
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, 5000L, null, null));
        upload(row("s20-out", "출금", 5000, "T-1"), row("s20-back", "입금", 5000, null), row("s20-other", "입금", 4999, null));
        assertThat(service.isOut("T-1")).isTrue();
        assertThat(service.isOut("T-9")).isFalse();
        code(() -> run(() -> service.pairReturned(id("s20-out"), id("s20-other"))), ErrorCode.SETTLEMENT_STATE);
        run(() -> service.pairReturned(id("s20-out"), id("s20-back")));
        assertThat(owner.back).containsExactly(901L);
        assertThat(service.isOut("T-1")).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_BANK_TRANSACTION a JOIN SCM_SETTLEMENT_BANK_TRANSACTION b ON b.BANK_TRANSACTION_ID = a.PAIRED_BANK_TRANSACTION_ID AND b.PAIRED_BANK_TRANSACTION_ID = a.BANK_TRANSACTION_ID"
                + " WHERE a.MATCH_STATUS_CD = 'RETURNED'", Integer.class)).isEqualTo(2);
        code(() -> run(() -> service.pairReturned(id("s20-out"), id("s20-back"))), ErrorCode.SETTLEMENT_STATE);
        owner.sent.clear();
        owner.sent.put("T-1-2", new BankTransferOwner.Transfer(901, 5000L, null, null));
        upload(row("s20-again", "출금", 5000, "T-1-2"));
        assertThat(tx("s20-again")).isEqualTo("MATCHED/REFUND_TRANSFER/901");
        assertThat(owner.done).containsExactly(901L, 901L);
    }

    @Test
    @DisplayName("사람이 구분: 우리가 보낸 이체의 번호가 있으면 기타로 덮지 못함, 입금을 업체 대금으로 못 함. 완료로 적혔는데 통장에 없는 이체는 우리에게만 있는 차이")
    void byHand() {
        owner.sent.put("T-1", new BankTransferOwner.Transfer(901, 5000L, null, null));
        owner.unseen = List.of(new BankTransferOwner.Transfer(902, 7000L, null, null));
        upload(row("s20-a", "출금", 4000, "T-1"), row("s20-b", "입금", 100, null), row("s20-c", "출금", 100, null));
        assertThat(differences()).contains("ONLY_OURS/7000/-", "AMOUNT_MISMATCH/5000/4000");
        code(() -> run(() -> service.classify(id("s20-a"), "OTHER")), ErrorCode.SETTLEMENT_STATE);
        code(() -> run(() -> service.classify(id("s20-b"), "VENDOR_BILL")), ErrorCode.SETTLEMENT_STATE);
        code(() -> run(() -> service.classify(id("s20-c"), "SUPPLIER_PAYMENT")), ErrorCode.SETTLEMENT_INVALID);
        run(() -> service.classify(id("s20-c"), "VENDOR_BILL"));
        assertThat(tx("s20-c")).isEqualTo("MATCHED/VENDOR_BILL/-");
    }
}
