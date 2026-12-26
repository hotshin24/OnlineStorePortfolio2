package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.PgSettlementService.ContractInput;
import com.shop.settlement.ReconciliationRuns.Found;
import com.shop.settlement.ReconciliationRuns.Target;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PG 정산 자료와 대사. 테스트 데이터의 실제 결제와 맞춘다. 실제로 커밋하고 끝나면 이번에 넣은 행을 지운다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class PgSettlementTest {

    static final long ADMIN = 1, PG = 71;
    static final String MID = "s20-test-mid";

    @Autowired PgSettlementService service;
    @Autowired ReconciliationRuns runs;
    @Autowired SettlementQueryService settlement;
    @Autowired JdbcTemplate jdbc;

    LocalDate day;
    String payNo;
    long payId, payAmt;

    // 기존 시연 자료와 이 시험이 새로 만든 대사 실행을 구분한다.
    long priorRun;

    @BeforeEach
    void payment() {
        priorRun = jdbc.queryForObject("SELECT COALESCE(MAX(SETTLEMENT_RUN_ID), 0) FROM SCM_SETTLEMENT_RECONCILIATION_RUN", Long.class);
        // 11월 28일 승인 건과 현대카드는 시연 파일 기간과 신한카드 계약 밖이다.
        Map<String, Object> p = jdbc.queryForMap("SELECT PAYMENT_ID, PG_TRANSACTION_NO, APPROVED_AMT, DATE(APPROVED_AT) D FROM PAY_PAYMENT WHERE PG_CD = 'TOSS_PAYMENTS' AND PAYMENT_STATUS_CD = 'APPROVED' AND APPROVED_AMT > 0"
                + " AND PAYMENT_ID = 7");
        payId = ((Number) p.get("PAYMENT_ID")).longValue();
        payNo = (String) p.get("PG_TRANSACTION_NO");
        payAmt = ((Number) p.get("APPROVED_AMT")).longValue();
        day = LocalDate.parse(p.get("D").toString());
        act(() -> service.addContract(new ContractInput(PG, "CARD", null, null, LocalDate.of(2026, 1, 1), null, new BigDecimal("2.000"), 0, Map.of(3, new BigDecimal("1.0")), "S20TEST")));
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE SETTLEMENT_RUN_ID > ? ORDER BY RECONCILIATION_DIFFERENCE_ID DESC", priorRun);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE SETTLEMENT_RUN_ID > ?", priorRun);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_PG_TRANSACTION WHERE PG_MID_VAL = ?", MID);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_PG_PAYOUT WHERE PG_MID_VAL = ?", MID);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE FILE_NM LIKE 's20-%'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_PG_FEE_CONTRACT WHERE CONTRACT_MEMO_CN = 'S20TEST'");
    }

    static <T> T act(java.util.function.Supplier<T> w) { return ActorContext.callAs(Actor.admin(ADMIN), w); }

    String[] approval(String no, long amt, long fee, LocalDate due) {
        return new String[]{"승인", no, null, MID, day + " 10:00:00", String.valueOf(amt), String.valueOf(fee), String.valueOf(fee / 10), String.valueOf(due), "CARD", "HYUNDAI", null, "0", null};
    }

    String[] cancel(String no, String cancelNo, long amt, long fee, LocalDate due) {
        String[] r = approval(no, -amt, -fee, due);
        r[0] = "취소";
        r[2] = cancelNo;
        return r;
    }

    static byte[] xlsx(String[]... rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sh = wb.createSheet();
            List<String[]> all = new ArrayList<>();
            all.add(PgSettlementService.HEADERS.toArray(new String[0]));
            all.addAll(Arrays.asList(rows));
            for (int i = 0; i < all.size(); i++) {
                var row = sh.createRow(i);
                for (int c = 0; c < all.get(i).length; c++) if (all.get(i)[c] != null) row.createCell(c).setCellValue(all.get(i)[c]);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    long upload(String[]... rows) { return act(() -> service.upload(ADMIN, PG, day, day, "s20-pg.xlsx", xlsx(rows))); }

    List<String> differences(String type) {
        return jdbc.queryForList("SELECT CONCAT_WS('/', DIFFERENCE_STATUS_CD, COALESCE(OUR_AMT, '-'), COALESCE(COUNTERPART_AMT, '-'), DIFFERENCE_AMT, DETECTED_CNT, RECURRENCE_SN) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE"
                + " WHERE SETTLEMENT_RUN_ID > ? AND DIFFERENCE_TYPE_CD = ? AND TARGET_TABLE_NM <> 'PAY_PAYMENT_REFUND' AND (TARGET_TABLE_NM <> 'PAY_PAYMENT' OR TARGET_ROW_ID = ?) ORDER BY RECURRENCE_SN", String.class, priorRun, type, payId);
    }

    String payout(LocalDate d) {
        return jdbc.queryForObject("SELECT CONCAT_WS('/', PG_PAYOUT_STATUS_CD, EXPECTED_PAYOUT_AMT, APPROVED_AMT, CANCELED_AMT, FEE_TOTAL_AMT, TRANSACTION_CNT, SHORTFALL_AMT, COALESCE(NEGATIVE_SETTLEMENT_METHOD_CD, '-'))"
                + " FROM SCM_SETTLEMENT_PG_PAYOUT WHERE PG_MID_VAL = ? AND PAYOUT_DT = ?", String.class, MID, d);
    }

    static void code(Runnable r, ErrorCode c) { assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(c)); }

    @Test
    @DisplayName("맞는 거래는 차이가 없고 지급 합계가 줄의 합과 같음. 같은 파일을 다시 올리면 거절")
    void matched() {
        LocalDate due = day.plusDays(3);
        long fee = payAmt * 2 / 100;
        long id = upload(approval(payNo, payAmt, fee, due));
        assertThat(service.file(id).lastRunStatusCd).isEqualTo("COMPLETED");
        for (String t : List.of("AMOUNT_MISMATCH", "FEE_MISMATCH", "FEE_CONTRACT_MISSING", "ONLY_COUNTERPART", "ONLY_OURS")) assertThat(differences(t)).as(t).isEmpty();
        assertThat(payout(due)).isEqualTo("EXPECTED/" + (payAmt - fee - fee / 10) + "/" + payAmt + "/0/" + (fee + fee / 10) + "/1/0/-");
        assertThat(jdbc.queryForObject("SELECT PAYMENT_ID FROM SCM_SETTLEMENT_PG_TRANSACTION WHERE PG_MID_VAL = ?", Long.class, MID)).isEqualTo(payId);
        assertThat(service.original(id)).isNotEmpty();
    }

    @Test
    @DisplayName("같은 내용의 파일은 한 번만. 틀린 줄이 하나라도 있으면 아무것도 저장하지 않음. 기간이 일부만 겹쳐도 거절")
    void rejected() {
        byte[] body = xlsx(approval(payNo, payAmt, 0, day.plusDays(3)));
        act(() -> service.upload(ADMIN, PG, day, day, "s20-pg.xlsx", body));
        code(() -> act(() -> service.upload(ADMIN, PG, day, day, "s20-pg2.xlsx", body)), ErrorCode.SETTLEMENT_STATE);
        code(() -> act(() -> service.upload(ADMIN, PG, day.minusDays(1), day, "s20-pg3.xlsx", xlsx(approval("other", 100, 0, day)))), ErrorCode.SETTLEMENT_STATE);
        String[] wrong = approval("other", 100, 0, day);
        wrong[5] = "-100";
        code(() -> upload(approval("fine", 100, 0, day), wrong), ErrorCode.EXCEL_ROWS_INVALID);
        code(() -> upload(approval("twice", 100, 0, day), approval("twice", 100, 0, day)), ErrorCode.EXCEL_ROWS_INVALID);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE FILE_NM LIKE 's20-%'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("금액이 다름, 수수료가 다름, PG에만 있음, 우리에게만 있음. 결제 행은 그대로")
    void differencesFound() {
        String before = jdbc.queryForObject("SELECT CONCAT(PAYMENT_STATUS_CD, APPROVED_AMT, COALESCE(UPDATED_AT, '')) FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", String.class, payId);
        upload(approval(payNo, payAmt - 1000, 5, day.plusDays(3)), approval("s20-unknown", 500, 10, day.plusDays(3)));
        assertThat(differences("AMOUNT_MISMATCH")).containsExactly("OPEN/" + payAmt + "/" + (payAmt - 1000) + "/-1000/1/1");
        assertThat(differences("FEE_MISMATCH")).containsExactly("OPEN/" + (payAmt - 1000) * 2 / 100 + "/5/" + (5 - (payAmt - 1000) * 2 / 100) + "/1/1");
        assertThat(differences("ONLY_COUNTERPART")).containsExactly("OPEN/-/500/500/1/1");
        upload(approval("s20-unknown", 500, 10, day.plusDays(3)));   // 고친 파일에서 우리 결제가 빠짐
        assertThat(differences("ONLY_OURS")).containsExactly("OPEN/" + payAmt + "/-/" + -payAmt + "/1/1");
        assertThat(differences("ONLY_COUNTERPART")).containsExactly("OPEN/-/500/500/2/1");
        assertThat(jdbc.queryForObject("SELECT CONCAT(PAYMENT_STATUS_CD, APPROVED_AMT, COALESCE(UPDATED_AT, '')) FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", String.class, payId)).isEqualTo(before);
    }

    @Test
    @DisplayName("고친 파일은 앞 파일을 대신함: 지급 합계는 새 파일의 줄만, 앞 파일의 줄은 남음. 통장과 맞춘 지급일은 바꾸지 못하고 아무것도 저장되지 않음")
    void corrected() {
        LocalDate due = day.plusDays(3);
        long first = upload(approval(payNo, payAmt, 0, due), approval("s20-a", 5000, 0, due));
        long second = upload(approval(payNo, payAmt, 0, due));
        assertThat(service.file(first).externalFileStatusCd).isEqualTo("SUPERSEDED");
        assertThat(service.file(second).fileSn).isEqualTo(2);
        assertThat(payout(due)).isEqualTo("EXPECTED/" + payAmt + "/" + payAmt + "/0/0/1/0/-");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_PG_TRANSACTION WHERE PG_MID_VAL = ?", Integer.class, MID)).isEqualTo(2);
        jdbc.update("UPDATE SCM_SETTLEMENT_PG_PAYOUT SET PG_PAYOUT_STATUS_CD = 'MATCHED', DEPOSITED_AMT = EXPECTED_PAYOUT_AMT WHERE PG_MID_VAL = ?", MID);
        code(() -> upload(approval(payNo, payAmt, 100, due)), ErrorCode.SETTLEMENT_STATE);
        assertThat(service.file(second).externalFileStatusCd).isEqualTo("LOADED");
        code(() -> act(() -> service.reconcile(first, ADMIN)), ErrorCode.SETTLEMENT_STATE);
    }

    @Test
    @DisplayName("취소가 더 많은 날은 받을 돈 0원과 모자란 금액, 처리 방식은 정하지 않음. 정하기 전에는 다음 지급에서 빼지 않고, 넘기기로 정하면 뺌")
    void shortfall() {
        LocalDate d1 = day.plusDays(3), d2 = day.plusDays(4);
        upload(cancel("s20-old", "c1", 3000, 0, d1), approval("s20-new", 10000, 0, d2));
        assertThat(payout(d1)).isEqualTo("EXPECTED/0/0/3000/0/1/-3000/UNDECIDED");
        assertThat(payout(d2)).startsWith("EXPECTED/10000/");
        jdbc.update("UPDATE SCM_SETTLEMENT_PG_PAYOUT SET NEGATIVE_SETTLEMENT_METHOD_CD = 'CARRY_OVER', NEGATIVE_SETTLEMENT_BASIS_JSON ="
                + " JSON_OBJECT('contractNo', 'T-1', 'contractVersion', '1', 'clauseNo', '3', 'effectiveFrom', '2026-01-01', 'documentUrl', 'x/y.pdf', 'documentSha256', REPEAT('a', 64)) WHERE PG_MID_VAL = ? AND PAYOUT_DT = ?", MID, d1);
        upload(cancel("s20-old", "c1", 3000, 0, d1), approval("s20-new", 10001, 0, d2));
        assertThat(payout(d2)).startsWith("EXPECTED/7001/");
    }

    @Test
    @DisplayName("계약: 카드사 계약이 먼저, 무이자 분담률을 더함, 기간이 겹치면 거절")
    void contracts() {
        act(() -> service.addContract(new ContractInput(PG, "CARD", "HYUNDAI", null, LocalDate.of(2026, 1, 1), null, new BigDecimal("1.5"), 0, Map.of(3, new BigDecimal("1.0")), "S20TEST")));
        String[] free = approval("s20-free", 100_000, 2500, day.plusDays(3));
        free[12] = "3";
        free[13] = "1000";
        upload(free, approval("s20-plain", 100_000, 1500, day.plusDays(3)));
        assertThat(jdbc.queryForList("SELECT EXPECTED_FEE_AMT FROM SCM_SETTLEMENT_PG_TRANSACTION WHERE PG_MID_VAL = ? ORDER BY PG_TRANSACTION_NO", Long.class, MID)).containsExactly(2500L, 1500L);
        assertThat(differences("FEE_MISMATCH")).isEmpty();
        code(() -> act(() -> service.addContract(new ContractInput(PG, "CARD", "HYUNDAI", null, LocalDate.of(2027, 1, 1), null, BigDecimal.ONE, 0, null, "S20TEST"))), ErrorCode.SETTLEMENT_STATE);
    }

    @Test
    @DisplayName("같은 대사 둘이 동시에 돌아도 같은 차이는 한 행에 횟수 2. 금액이 바뀌면 담당자의 옛 화면은 거절. 받아들인 같은 차이는 다시 생기지 않고, 금액이 달라지면 새 건")
    void sameDifference() throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Long>> f = List.of(1, 2).stream().map(i -> pool.submit(() -> { go.await(); return find(1000); })).toList();
            go.countDown();
            for (Future<Long> x : f) x.get(30, TimeUnit.SECONDS);
        }
        assertThat(differences("AMOUNT_MISMATCH")).containsExactly("OPEN/500/1000/500/2/1");
        long id = jdbc.queryForObject("SELECT RECONCILIATION_DIFFERENCE_ID FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE SETTLEMENT_RUN_ID > ?", Long.class, priorRun);
        act(() -> { settlement.assign(id, ADMIN, 0); return null; });
        find(1200);
        assertThatThrownBy(() -> act(() -> { settlement.resolve(id, ADMIN, "ACCEPTED", "적은 금액", 1); return null; })).isInstanceOf(com.shop.common.persistence.RowVersionConflictException.class);
        act(() -> { settlement.resolve(id, ADMIN, "ACCEPTED", "적은 금액", 2); return null; });
        find(1200);
        assertThat(differences("AMOUNT_MISMATCH")).as("끝난 건의 횟수만 오름").containsExactly("RESOLVED/500/1200/700/4/1");
        find(1300);
        assertThat(differences("AMOUNT_MISMATCH")).containsExactly("RESOLVED/500/1200/700/4/1", "OPEN/500/1300/800/1/2");
        assertThat(jdbc.queryForObject("SELECT CONCAT(FIRST_OUR_AMT, '/', FIRST_COUNTERPART_AMT) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE RECONCILIATION_DIFFERENCE_ID = ?", String.class, id)).isEqualTo("500/1000");
    }

    @Test
    @DisplayName("닫은 차이: 금액이 같아도 근거가 바뀌면 새 건. 담당자가 사유를 적어 새 건으로 올리면 앞 건의 처리는 그대로 남고, 두 번 올릴 수 없음")
    void closedDifference() {
        find(1000, "수수료 계약 1");
        long first = last();
        close(first, 0);
        find(1000, "수수료 계약 2");
        assertThat(differences("AMOUNT_MISMATCH")).containsExactly("RESOLVED/500/1000/500/1/1", "OPEN/500/1000/500/1/2");
        long second = last();
        code(() -> act(() -> settlement.reraise(second, "아직 열린 건", 0)), ErrorCode.SETTLEMENT_STATE);
        close(second, 0);
        code(() -> act(() -> settlement.reraise(first, "더 새 건이 있음", 2)), ErrorCode.SETTLEMENT_STATE);
        code(() -> act(() -> settlement.reraise(second, " ", 2)), ErrorCode.SETTLEMENT_INVALID);
        long third = act(() -> settlement.reraise(second, "계약서를 다시 확인", 2));
        code(() -> act(() -> settlement.reraise(second, "한 번 더", 2)), ErrorCode.SETTLEMENT_STATE);
        assertThat(differences("AMOUNT_MISMATCH")).containsExactly("RESOLVED/500/1000/500/1/1", "RESOLVED/500/1000/500/1/2", "OPEN/500/1000/500/1/3");
        assertThat(jdbc.queryForObject("SELECT CONCAT(PREVIOUS_RECONCILIATION_DIFFERENCE_ID = " + second + ", HANDLING_MEMO_CN) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE RECONCILIATION_DIFFERENCE_ID = ?", String.class, third))
                .isEqualTo("1다시 올림: 계약서를 다시 확인");
        find(1000, "수수료 계약 2");
        assertThat(differences("AMOUNT_MISMATCH")).as("다시 올린 건에 이어 셈").last().isEqualTo("OPEN/500/1000/500/2/3");
    }

    long last() { return jdbc.queryForObject("SELECT MAX(RECONCILIATION_DIFFERENCE_ID) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE", Long.class); }

    void close(long id, long rowVer) {
        act(() -> { settlement.assign(id, ADMIN, rowVer); return null; });
        act(() -> { settlement.resolve(id, ADMIN, "ACCEPTED", "확인함", rowVer + 1); return null; });
    }

    long find(long theirs) { return find(theirs, null); }

    long find(long theirs, String basis) {
        return act(() -> runs.run(new Target("PG_FEE", PG, day, day, null, ADMIN, null), r -> r.accept(new Found("AMOUNT_MISMATCH", null, "PAY_PAYMENT", payId, 500L, theirs, basis, null))));
    }

    @Test
    @DisplayName("비교하다 실패하면 찾은 차이는 되돌리고 실행만 실패로 남음")
    void failedRun() {
        assertThatThrownBy(() -> act(() -> runs.run(new Target("PG_FEE", PG, day, day, null, ADMIN, null), r -> {
            r.accept(new Found("AMOUNT_MISMATCH", null, "PAY_PAYMENT", payId, 1L, 2L, null, null));
            throw new IllegalStateException("test");
        }))).hasMessage("test");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE SETTLEMENT_RUN_ID > ?", Integer.class, priorRun)).isZero();
        assertThat(jdbc.queryForList("SELECT CONCAT(SETTLEMENT_RUN_STATUS_CD, DIFFERENCE_CNT) FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE SETTLEMENT_RUN_ID > ?", String.class, priorRun)).containsExactly("FAILED0");
    }
}
