package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.settlement.RevenueRows.Event;
import com.shop.settlement.RevenueRows.Item;
import com.shop.settlement.RevenueRows.ReturnDetail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 장부를 여는 날 앞뒤의 매출 인식 결함(STB-140)의 재현. 기대값은 확정 문서에서 정했고 지금 코드의 결과가 아니다.
 * 문서 줄 번호는 origin/main의 docs/db/4차재설계 기준: [다시열기] 확정_다시열기와결제구분.md, [반품금액] 확정_반품금액상세.md, [정산20표] 확정_정산20표.md.
 * 준비 도구는 RevenueReturnsTest(가짜 매퍼), RevenueTest와 ItemCostServiceTest(시험 DB)의 것을 그대로 부른다. 넣은 행은 시험마다 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class RevenueBoundaryTest {

    /** 가짜 매퍼 시험의 장부는 2027-01-01에 연다 (RevenueReturnsTest.START) */
    static final LocalDateTime SOLD = LocalDateTime.of(2026, 12, 30, 15, 0), REVERTED = LocalDateTime.of(2027, 1, 2, 10, 0), REFUNDED = LocalDateTime.of(2027, 1, 2, 16, 0);
    static final YearMonth DEC = YearMonth.of(2026, 12), JAN = YearMonth.of(2027, 1);

    @Autowired RevenueService service;
    @Autowired ItemCostService costs;
    @Autowired JdbcTemplate jdbc;

    // ---- 서버가 적는 모양 (가짜 매퍼)

    /** 배송 완료 이력. 필요 수량 = 그때의 주문 − 취소 (OrderShipmentSupport.markDelivered). 일어난 때는 운송장의 배송 완료 일시라 적은 때보다 앞설 수 있다 */
    static void delivered(RevenueReturnsTest w, long hist, Item i, LocalDateTime at, LocalDateTime written) {
        w.event("DELIVERED", hist, i, at);
        Event e = w.events.getLast();
        e.qty = i.orderQty - i.canceledQty;
        e.recordedAt = written;
    }

    /** 할인이 없는 상품의 판매 후 환불 상세. 미수령은 신청 상품이 비고 취소 수량이 오른다. 반품은 반품 수량이 오른다 */
    static ReturnDetail refund(RevenueReturnsTest w, Item i, int qty, LocalDateTime at, boolean missing) {
        ReturnDetail d = new ReturnDetail();
        d.returnDetailId = 1 + w.details.size();
        d.orderItemId = i.orderItemId;
        d.refundRequestId = 90 + d.returnDetailId;
        d.qty = qty;
        d.grossSalesAmt = i.unitPriceAmt * qty;
        d.confirmedAt = d.recordedAt = d.refundedAt = at;
        if (missing) {
            i.canceledQty += qty;
            d.processKeyVal = "MISSING_REFUND:1:1:" + i.canceledQty;
        } else {
            i.returnedQty += qty;
            d.claimItemId = 50 + d.returnDetailId;
            d.processKeyVal = "WITHDRAW:" + i.orderItemId + ":" + d.returnDetailId;
        }
        w.details.add(d);
        return d;
    }

    // ---- 결함 1. 열기 전 판매를 되돌린 뒤 구매 확정 전에 미수령 환불. 이 환불은 상세에 없다 ([반품금액] 20줄)

    /** @param between 되돌림과 환불 사이에도 배치가 돌았나 */
    static RevenueReturnsTest missingAll(boolean between) {
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 29000, 0, 0, 1);
        delivered(w, 10, i, SOLD, SOLD);
        w.event("REVERTED", 20, i, REVERTED);
        if (between) w.run();
        i.canceledQty = 1;   // 모두 환불하면 주문 상품은 취소로 끝나고 배송 완료 이력이 더 생기지 않는다
        w.run();
        return w;
    }

    /** 3개 가운데 1개를 못 받음. 환불과 같은 트랜잭션에서 남은 2개로 다시 배송 완료가 된다 (WaybillShortageService.refundMissing) */
    static RevenueReturnsTest missingOne(long point, boolean between) {
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 10000, 0, point, 3);
        delivered(w, 10, i, SOLD, SOLD);
        w.event("REVERTED", 20, i, REVERTED);
        if (between) w.run();
        i.canceledQty = 1;
        delivered(w, 30, i, SOLD, REFUNDED);
        w.run();
        return w;
    }

    @Test
    @DisplayName("결함 1: 되돌림과 전부 환불을 배치 한 번이 함께 읽어도 이행 조정 −29,000원 한 줄")
    void missingAllInOneRun() {
        // 근거: WC-461 A, [다시열기] 72줄 "열기 전의 배송 완료를 연 뒤에 되돌린 것도 이 종류"
        RevenueReturnsTest w = missingAll(false);
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -1 -29000");
        assertThat(w.ledger.getFirst().originalRecognitionYm).isEqualTo("202612");
    }

    @Test
    @DisplayName("결함 1의 짝: 되돌림 직후에도 배치가 돌면 −29,000원 한 줄. 위와 같은 결과여야 함")
    void missingAllInTwoRuns() {
        // 근거: 위와 같음. 배치 시각은 금액의 근거가 아니다
        assertThat(missingAll(true).rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -1 -29000");
    }

    @Test
    @DisplayName("결함 1: 3개 가운데 1개만 환불하면 −30,000과 +20,000원, 합 −10,000원. 배치 한 번이 함께 읽어도 같음")
    void missingOneInOneRun() {
        // 근거: WC-461 A [다시열기] 72줄, [반품금액] 20줄 "받은 만큼만 매출이 된다"
        RevenueReturnsTest w = missingOne(0, false);
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -3 -30000", "RECOGNIZE:30 2 20000");
        assertThat(w.net()).isEqualTo(-10000);
    }

    @Test
    @DisplayName("결함 1의 짝: 되돌림 직후에도 배치가 돌면 합 −10,000원. 위와 같은 결과여야 함")
    void missingOneInTwoRuns() {
        // 근거: 위와 같음
        assertThat(missingOne(0, true).rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -3 -30000", "RECOGNIZE:30 2 20000");
    }

    @Test
    @DisplayName("결함 1: 적립금 1,000원을 쓴 3개 가운데 1개를 환불하면 매출은 고객에게 돌려준 9,666원만큼 줄어듦")
    void missingOneWithPoint() {
        // 근거: [반품금액] 196줄, 10,000원 3벌에 적립금 1,000원이면 첫 1벌의 환불은 9,666원
        assertThat(missingOne(1000, false).net()).isEqualTo(-9666);
    }

    @Test
    @DisplayName("결함 1의 짝: 적립금을 쓴 주문도 되돌림 직후에 배치가 돌면 −9,666원")
    void missingOneWithPointInTwoRuns() {
        // 근거: 위와 같음
        assertThat(missingOne(1000, true).net()).isEqualTo(-9666);
    }

    // ---- 결함 3. 열기 전 판매를 구매 확정한 뒤의 미수령. 취소 수량과 상세에 함께 든다 ([반품금액] 17줄, 124줄)

    @Test
    @DisplayName("결함 3: 1개를 모두 미수령 환불하면 −1개 −10,000원 한 줄이고 다시 돌리면 0줄")
    void missingAfterConfirm() {
        // 근거: WC-469 A, [반품금액] 165줄 "정산을 열기 전에 판 것이면 PRE_OPENING_RETURN:MISSING:{상세 ID}"
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 10000, 0, 0, 1);
        delivered(w, 10, i, SOLD, SOLD);
        refund(w, i, 1, REFUNDED, true);
        assertThat(w.run()).isOne();
        assertThat(w.run()).isZero();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_RETURN:MISSING:1 -1 -10000");
    }

    static void missingThenReturn(boolean between) {
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 10000, 0, 0, 3);
        delivered(w, 10, i, SOLD, SOLD);
        refund(w, i, 1, REFUNDED, true);
        if (between) w.run();
        refund(w, i, 2, REFUNDED.plusDays(3), false);
        w.run();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_RETURN:MISSING:1 -1 -10000", "PRE_OPENING_RETURN:2 -2 -20000");
        assertThat(w.run()).isZero();
    }

    @Test
    @DisplayName("결함 3: 3개 가운데 1개 미수령, 나머지 2개 반품을 배치 한 번이 함께 읽으면 −10,000과 −20,000원")
    void missingThenReturnInOneRun() {
        // 근거: WC-461 A, [반품금액] 124줄 "미수령의 합 ≤ 취소 수량", 165줄, 167줄. 미수령 1개는 한 번만 뺀다
        missingThenReturn(false);
    }

    @Test
    @DisplayName("결함 3: 미수령 환불과 반품 사이에 배치가 돌아도 위와 같음")
    void missingThenReturnInTwoRuns() {
        // 근거: 위와 같음
        missingThenReturn(true);
    }

    @Test
    @DisplayName("결함 3: 미수령 1개를 장부를 열기 전에 환불했으면 연 뒤에 나머지 2개의 반품만 −20,000원")
    void missingBeforeOpeningThenReturn() {
        // 근거: WC-461 A, [다시열기] 76줄 "수량 합 ≤ 주문 − 결품·취소 − 열기 전 반품" = 3 − 1 − 0 = 2
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 10000, 0, 0, 3);
        delivered(w, 10, i, SOLD.minusDays(20), SOLD.minusDays(20));
        refund(w, i, 1, SOLD, true);
        refund(w, i, 2, REFUNDED, false);
        assertThat(w.run()).isOne();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_RETURN:2 -2 -20000");
    }

    @Test
    @DisplayName("결함 3의 울타리: 배송 전 결품 1개는 판 수량이 아님. 받은 2개까지만 반품되고 3개째는 넣지 않고 알림")
    void shortageBeforeShipping() {
        // 근거: WC-461 A, [다시열기] 76줄 "주문 − 결품·취소 − 열기 전 반품"
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 10000, 0, 0, 3);
        i.canceledQty = 1;
        delivered(w, 10, i, SOLD, SOLD);
        refund(w, i, 2, REFUNDED, false);
        assertThat(w.run()).isOne();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_RETURN:1 -2 -20000");
        refund(w, i, 1, REFUNDED.plusDays(1), false);
        assertThatThrownBy(w::run).isInstanceOf(RevenueService.UnclearException.class);
        assertThat(w.ledger).hasSize(1);
    }

    // ---- 결함 4. 되돌린 뒤 재발송이 배송 완료됨

    @Test
    @DisplayName("결함 4: 날마다 배치가 돌면 되돌림 −29,000, 재배송 +29,000, 새 일이 없는 날 0줄, 반품 −29,000원")
    void redeliveredDayByDay() {
        // 근거: WC-461 A [다시열기] 72줄, 76줄 "그 뒤에 알게 된 상품에는 하나만 있다"
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 29000, 0, 0, 1);
        delivered(w, 10, i, SOLD, SOLD);
        w.event("REVERTED", 20, i, REVERTED);
        assertThat(w.run()).isOne();
        delivered(w, 30, i, REVERTED.plusDays(3), REVERTED.plusDays(3));
        assertThat(w.run()).isOne();
        assertThat(w.run()).as("새 일이 없으면 0줄이고 멈추지 않음").isZero();
        refund(w, i, 1, REVERTED.plusDays(10), false);
        assertThat(w.run()).isOne();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -1 -29000", "RECOGNIZE:30 1 29000", "RETURN:1 -1 -29000");
    }

    @Test
    @DisplayName("결함 4의 짝: 같은 일을 배치 한 번이 모두 읽어도 위와 같은 세 줄")
    void redeliveredInOneRun() {
        // 근거: 위와 같음
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 29000, 0, 0, 1);
        delivered(w, 10, i, SOLD, SOLD);
        w.event("REVERTED", 20, i, REVERTED);
        delivered(w, 30, i, REVERTED.plusDays(3), REVERTED.plusDays(3));
        refund(w, i, 1, REVERTED.plusDays(10), false);
        w.run();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -1 -29000", "RECOGNIZE:30 1 29000", "RETURN:1 -1 -29000");
    }

    @Test
    @DisplayName("결함 4의 울타리: 재배송을 또 되돌리면 연 뒤의 매출이므로 일반 되돌림 −29,000원")
    void secondReversal() {
        // 근거: WC-461 A [다시열기] 72줄은 열기 전의 배송 완료만 이행 조정이라고 한다
        RevenueReturnsTest w = new RevenueReturnsTest();
        Item i = w.item(8, 29000, 0, 0, 1);
        delivered(w, 10, i, SOLD, SOLD);
        w.event("REVERTED", 20, i, REVERTED);
        delivered(w, 30, i, REVERTED.plusDays(3), REVERTED.plusDays(3));
        w.event("REVERTED", 40, i, REVERTED.plusDays(4));
        w.run();
        assertThat(w.rows(0)).containsExactly("PRE_OPENING_REVERSAL:20 -1 -29000", "RECOGNIZE:30 1 29000", "REVERSE:40 -1 -29000");
    }

    // ---- 시험 DB. 주문 7의 상품 9(29,000원, 이력 38이 11-22 14:00 배송 완료)를 쓴다

    RevenueTest tool() {
        RevenueTest t = new RevenueTest();
        t.jdbc = jdbc;
        return t;
    }

    /** 원장을 비우고 장부를 이 달에 연다 */
    RevenueTest books(String ym) {
        RevenueTest t = tool();
        t.month();
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_YM = ? WHERE CLOSING_YM = '202611'", ym);
        return t;
    }

    /** 구매 확정한 상품은 배송 완료를 되돌리거나 늦게 적을 수 없으므로 상품 9를 배송 완료에 둔다 */
    // 근거: ord_content.py OC-396 A·OC-398 A, V47 — 배송 완료 준비 자료에도 예정일과 근거를 함께 둔다(고정 자료 정책 7일).
    void notConfirmed() {
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = 9 AND AFTER_STATUS_CD = 'PURCHASE_CONFIRMED'");
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = DATE(DELIVERED_AT) + INTERVAL 8 DAY, AUTO_PURCHASE_CONFIRM_BASIS_CD = 'POLICY_AT_DELIVERY', ORDER_ITEM_STATUS_CD = 'DELIVERED', FINAL_STATUS_REACHED_AT = NULL, PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL,"
                + " UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'TEST', UPDATED_AT = NOW(6) WHERE ORDER_ITEM_ID = 9");
    }

    /** RevenueTest.hist는 기본값이 있는 CREATED_AT을 옮기지 않으므로 두 때를 여기서 적는다 */
    long at(long hist, String when) {
        jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET STATUS_CHANGED_AT = ?, CREATED_AT = ? WHERE ORDER_ITEM_STATUS_HIST_ID = ?", when, when, hist);
        return hist;
    }

    List<Long> pending(YearMonth first) { return service.pendingOrders(LocalDateTime.of(2026, 9, 1, 0, 0), first, 0, 100); }

    /** 주문 7을 넣어 보고 사람에게 알린 말을 모은다. 멈추는 것과 알리기만 하는 것을 모두 센다 */
    List<String> heard() {
        List<String> heard = new ArrayList<>();
        try {
            service.recognize(7, DEC, heard::add);
        } catch (RevenueService.UnclearException e) {
            heard.add(e.getMessage());
        }
        return heard;
    }

    @Test
    @DisplayName("결함 4: 이미 넣은 되돌림과 재배송 때문에 그 주문을 날마다 다시 고르지 않음")
    void reversalNotPickedAgain() {
        // 근거: WC-461 A, [다시열기] 72줄의 키 PRE_OPENING_REVERSAL:, 76줄 "하나만 있다"
        RevenueTest t = books("202612");
        notConfirmed();
        long back = at(t.revert(38, 5), "2026-12-02 10:00:00");
        assertThat(pending(DEC)).contains(7L);
        assertThat(service.recognize(7, DEC, why -> { })).isOne();
        assertThat(RevenueTest.n(t.line("PRE_OPENING_REVERSAL:" + back), "NET_REVENUE_AMT")).isEqualTo(-29000);
        assertThat(pending(DEC)).as("되돌림을 이미 넣음").doesNotContain(7L);
        at(t.hist(38, Map.of("AFTER_ORDER_ITEM_ROW_VER", 6)), "2026-12-05 10:00:00");
        assertThat(service.recognize(7, DEC, why -> { })).isOne();
        assertThat(pending(DEC)).as("재배송도 이미 넣음").doesNotContain(7L);
        assertThat(service.recognize(7, DEC, why -> { })).isZero();
        assertThat(t.one("SELECT SUM(NET_REVENUE_AMT) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = 7")).isZero();
    }

    // ---- 결함 5. 상세가 없는, 열기 전 판매의 반품

    @Test
    @DisplayName("결함 5: 연 뒤에 끝난 반품에 금액 상세가 없으면 알림. 열기 전에 끝난 반품은 조용함. 상세가 들어오면 −29,000원 한 줄")
    void returnWithoutDetail() {
        // 근거: WC-461 A, WC-466 A, [반품금액] 147줄 "환불 요청은 있는데 이 표의 줄이 없으면 알린다", 167줄. 알리는 방법(멈춤인지 알림인지)은 정해져 있지 않아 둘 다 받는다
        RevenueTest t = books("202612");
        assertThat(heard()).as("상품 8은 열기 전에 반품이 끝남").isEmpty();
        assertThat(t.rows()).isZero();

        String when = "2026-12-02 09:00:00";
        long first = t.claim(7, 9, 1, when);
        Map<String, Object> d = jdbc.queryForMap("SELECT CLAIM_ITEM_ID, REFUND_REQUEST_ID FROM CLM_POST_SALE_REFUND_DETAIL WHERE POST_SALE_REFUND_DETAIL_ID = ?", first);
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE POST_SALE_REFUND_DETAIL_ID = ?", first);
        at(t.hist(33, Map.of("ORDER_ITEM_ID", 9L, "BEFORE_STATUS_CD", "PURCHASE_CONFIRMED", "AFTER_ORDER_ITEM_ROW_VER", 6)), when);
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'RETURNED', RETURNED_QTY = 1, FINAL_STATUS_REACHED_AT = ?, UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'TEST', UPDATED_AT = NOW(6),"
                + " ROW_VER = ROW_VER + 1 WHERE ORDER_ITEM_ID = 9", when);
        assertThat(pending(DEC)).contains(7L);
        assertThat(heard()).as("골라 온 반품을 넣지 못하면 알림").isNotEmpty();
        assertThat(t.rows()).as("모르는 금액을 지어내지 않음").isZero();

        long late = t.detail(9, RevenueTest.n(d, "CLAIM_ITEM_ID"), RevenueTest.n(d, "REFUND_REQUEST_ID"), 29000, 0, "2026-12-03 09:00:00");
        assertThat(service.recognize(7, DEC, why -> { })).isOne();
        assertThat(RevenueTest.n(t.line("PRE_OPENING_RETURN:" + late), "NET_REVENUE_AMT")).isEqualTo(-29000);
    }

    // ---- 결함 7. 늦게 적은 배송 완료. 배치는 100일 전부터 찾는다 (RevenueBatch.LOOKBACK_DAYS)

    /** @param late 일어난 날부터 적은 날까지. @param wait 적은 날부터 배치가 돈 날까지 */
    void lateDelivery(int late, int wait) {
        RevenueTest t = books("202701");
        notConfirmed();
        LocalDateTime written = LocalDateTime.of(2026, 11, 22, 14, 0).plusDays(late);
        jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET CREATED_AT = ? WHERE ORDER_ITEM_STATUS_HIST_ID = 38", written);
        YearMonth open = YearMonth.from(written);
        for (YearMonth m = JAN; m.isBefore(open); m = m.plusMonths(1)) {
            t.preClose(ItemCostService.ym(m));
            t.open(ItemCostService.ym(m.plusMonths(1)));
        }
        LocalDateTime from = written.plusDays(wait).minusDays(100);
        assertThat(service.pendingOrders(from, JAN, 0, 100)).as("배치가 이 주문을 고름").contains(7L);
        assertThat(service.recognize(7, JAN, why -> { })).isOne();
        Map<String, Object> l = t.line("RECOGNIZE:38");
        assertThat(l).containsEntry("RECOGNITION_YM", ItemCostService.ym(open)).containsEntry("ORIGINAL_RECOGNITION_YM", "202611");
        assertThat(RevenueTest.n(l, "NET_REVENUE_AMT")).isEqualTo(29000);
        assertThat(service.pendingOrders(from, JAN, 0, 100)).doesNotContain(7L);
        assertThat(service.recognize(7, JAN, why -> { })).isZero();
    }

    @Test
    @DisplayName("결함 7: 111일 전의 배송을 어제 적었어도 열린 달에 한 줄, 원래 달은 11월")
    void deliveryWritten111DaysLater() {
        // 근거: WC-463 A, [다시열기] 117~125줄(일어난 날·적은 날·넣은 날). 늦게 적은 날수에 한도가 없다
        lateDelivery(111, 1);
    }

    @Test
    @DisplayName("결함 7: 60일 늦게 적고 배치가 60일 뒤에 돌아도 결과가 같음")
    void deliveryWaitedForBatch() {
        // 근거: 위와 같음. 배치 시각은 매출의 근거가 아니다
        lateDelivery(60, 60);
    }

    @Test
    @DisplayName("결함 7의 짝: 60일 늦게 적고 이튿날 배치가 돌면 열린 달에 한 줄")
    void deliveryWritten60DaysLater() {
        // 근거: 위와 같음
        lateDelivery(60, 1);
    }

    // ---- 결함 2. 가마감한 달의 날짜로 뒤늦게 등록한 기초 재고

    /** 12월의 원가를 만들어 가마감하고 1월을 연 상태 */
    ItemCostServiceTest decemberClosed() {
        ItemCostServiceTest c = new ItemCostServiceTest();
        c.jdbc = jdbc;
        c.service = costs;
        c.open();
        c.opening(0, 0);
        costs.prepare(DEC);
        tool().preClose("202612");
        c.month("202701");
        return c;
    }

    /** 1월 5일에 적은 기초 재고. 업무 일자는 지난 날일 수 있다 (OpeningStockService) */
    static void openingStock(ItemCostServiceTest c, long stock, int qty, String day) {
        c.copy("INV_STOCK_LEDGER", "STOCK_LEDGER_ID = 4", Map.of("STOCK_ID", String.valueOf(stock), "LEDGER_KEY_VAL", "'OPENING:" + stock + "'", "BUSINESS_DT", "'" + day + "'", "CREATED_AT", "'2027-01-05'",
                "NORMAL_DELTA_QTY", String.valueOf(qty)));
    }

    /**
     * 근거: WC-443 A, [정산20표] 49줄 "모르는 원가: 미확인이면 비운다". 원가를 모르는 재고를 빼고 "확정"으로 적으면 어긋난다.
     * 막을지 열린 달에 넣을지는 아직 정해지지 않았다(매출.md 4장 질문 3). 그래서 그 품목을 알리며 멈추거나, 수량이 창고와 맞고 미확인으로 적히는 것을 모두 받는다.
     */
    static void notSilentlyShort(ItemCostServiceTest c, long sku) {
        try {
            c.service.prepare(JAN);
        } catch (BusinessException e) {
            assertThat(e).hasMessageContaining("SKU " + sku);
            return;
        }
        c.physicalMatches("202701", "2027-02-01");
        assertThat(c.cost("202701", sku)).containsEntry("COST_BASIS_STATUS_CD", "UNKNOWN");
    }

    @Test
    @DisplayName("결함 2: 12월 원가 행이 없는 새 SKU에 12-20 날짜로 5개를 늦게 등록하고 1월에 2개를 더하면 2개로 조용히 적지 않음")
    void newSkuMissingInPreviousMonth() {
        ItemCostServiceTest c = decemberClosed();
        assertThat(c.one("SELECT COUNT(*) FROM SCM_SETTLEMENT_ITEM_MONTHLY_COST WHERE COST_YM = '202612' AND SKU_ID = 9")).isZero();
        openingStock(c, 17, 5, "2026-12-20");   // SKU 9, 창고 1
        openingStock(c, 18, 2, "2027-01-05");   // SKU 9, 창고 2
        notSilentlyShort(c, 9);
    }

    /** SKU 4는 창고 1의 12월 행이 있다. 창고 2에 5개를 12-20 날짜로 늦게 등록한다. @param before 등록하기 전에도 1월 원가를 만들었나 */
    void secondWarehouse(boolean before) {
        ItemCostServiceTest c = decemberClosed();
        assertThat(c.sku).isEqualTo(4);
        c.ledger(8, "S140:INBOUND", "2027-01-05");
        if (before) {
            costs.prepare(JAN);
            c.physicalMatches("202701", "2027-02-01");
        }
        openingStock(c, 9, 5, "2026-12-20");
        notSilentlyShort(c, 4);
    }

    @Test
    @DisplayName("결함 2: 앞 달 행이 있어도 다른 창고의 5개가 빠졌으면 확정으로 적지 않음")
    void secondWarehouseMissing() { secondWarehouse(false); }

    @Test
    @DisplayName("결함 2: 1월 원가를 한 번 만든 뒤에 늦게 등록해도 위와 같음")
    void secondWarehouseMissingAfterFirstRun() { secondWarehouse(true); }

    @Test
    @DisplayName("결함 2의 짝: 늦게 등록한 재고가 없으면 1월은 앞 달을 이어받고 창고 수량과 맞음")
    void previousMonthComplete() {
        ItemCostServiceTest c = decemberClosed();
        long closing = ItemCostServiceTest.n(c.cost("202612", 4), "CLOSING_QTY");
        c.ledger(8, "S140:INBOUND", "2027-01-05");
        costs.prepare(JAN);
        c.physicalMatches("202701", "2027-02-01");
        assertThat(ItemCostServiceTest.n(c.cost("202701", 4), "OPENING_QTY")).isEqualTo(closing);
    }
}
