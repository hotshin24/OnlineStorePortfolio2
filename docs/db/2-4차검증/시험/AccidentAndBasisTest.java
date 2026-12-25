package com.shop.pickup;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.service.AccidentQueryService;
import com.shop.courier.service.AccidentService;
import com.shop.courier.service.AccidentService.Register;
import com.shop.courier.service.AccidentService.Result;
import com.shop.courier.service.CompensationService;
import com.shop.courier.service.CourierRateService;
import com.shop.courier.service.RemoteAreaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.shop.courier.domain.AccidentKind.PICKUP;
import static com.shop.courier.domain.AccidentKind.SHIPMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 배송 사고(등록부터 청구, 청구 없이 끝내기)와 운임표·도서산간 기준 (배송 DC-237 A~DC-243 A, DC-252 A~DC-256 A).
 * 테스트 데이터의 박스를 쓴다. 이 시험만의 DB라 행을 지우지 않고, 시험마다 다른 박스나 조건을 쓴다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PickupFlowTest.Clocks.class})
class AccidentAndBasisTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long ADMIN = 7, OTHER = 9;

    @Autowired JdbcTemplate jdbc;
    @Autowired PickupFlowTest.MovableClock clock;
    @Autowired CodeCache codes;
    @Autowired AccidentService accidents;
    @Autowired CompensationService money;
    @Autowired AccidentQueryService queries;
    @Autowired CourierRateService rates;
    @Autowired RemoteAreaService areas;
    @Autowired PlatformTransactionManager tm;

    @BeforeEach
    void open() {
        clock.set(NOW);
    }

    private static <T> T admin(long id, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(id), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static <T> T admin(Callable<T> c) { return admin(ADMIN, c); }

    private static void fails(ErrorCode code, Callable<?> c) {
        assertThatThrownBy(() -> admin(c)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    private Result register(AccidentKind k, long box, String type) {
        return admin(() -> accidents.register(k, box, new Register(type, "CUSTOMER_REPORT", NOW.minusDays(1), "시험 사고", ADMIN, NOW.plusDays(1), null, true)));
    }

    private Map<String, Object> row(AccidentKind k, long id) { return jdbc.queryForMap("SELECT * FROM " + k.getTable() + " WHERE " + k.getIdColumn() + " = ?", id); }

    /** 둘을 함께 시작해 성공한 수를 센다. 진 쪽은 우리 오류여야 한다 */
    private int race(Callable<?> a, Callable<?> b) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> f = new ArrayList<>();
            for (Callable<?> c : List.of(a, b)) f.add(pool.submit(() -> {
                go.await();
                try {
                    admin(c);
                    return true;
                } catch (BusinessException | RowVersionConflictException e) {
                    return false;
                }
            }));
            go.countDown();
            return (f.get(0).get() ? 1 : 0) + (f.get(1).get() ? 1 : 0);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 사고

    @Test
    @DisplayName("출고 박스의 일부 분실: 등록 → 상품 잇기 → 통지 → 접수 확인 → 청구 → 서류 → 보완. 기한은 등록할 때 계산하고 단계마다 이력이 남는다")
    void shipmentPartialLoss() {
        Result r = register(SHIPMENT, 4, "PARTIAL_LOSS");
        long id = r.accidentId();
        assertThat(row(SHIPMENT, id)).containsEntry("ACCIDENT_STATUS_CD", "RECEIVED").containsEntry("DEADLINE_BASE_DT", java.sql.Date.valueOf("2026-11-22"))
                .containsEntry("COURIER_NOTICE_DEADLINE_DT", java.sql.Date.valueOf("2026-12-06")).containsEntry("LIABILITY_EXPIRY_DT", java.sql.Date.valueOf("2027-11-22"));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(SHIPMENT, 4, new Register("PARTIAL_LOSS", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, true)));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(SHIPMENT, 4, new Register("TOTAL_LOSS", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, true)));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.accepted(SHIPMENT, id, "CJ-1", NOW, 0));   // 통지 전
        // 미수령을 확정하지 않은 상품은 이을 수 없다
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.link(SHIPMENT, id, List.of(8L), 0));
        Result n = admin(() -> accidents.notifyCourier(SHIPMENT, id, NOW.minusHours(3), 0));
        Result c = admin(() -> accidents.accepted(SHIPMENT, id, " CJ-ACC-1 ", NOW.minusHours(2), n.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> money.claim(SHIPMENT, id, 10_000, NOW, null, c.rowVersion()));   // 상품을 잇지 않음
        jdbc.update("""
                UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET CONFIRMED_SHORTAGE_QTY = 1, SHORTAGE_CAUSE_CD = 'COURIER_PARTIAL_LOSS', SHORTAGE_DAMAGE_CONFIRMED_AT = ?, SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID = 7,
                       SHORTAGE_DAMAGE_CONFIRMATION_BASIS_CN = '시험' WHERE SHIPMENT_WAYBILL_ID = 4 AND SHIPMENT_REQUEST_ITEM_ID = 8""", NOW);
        Result l = admin(() -> accidents.link(SHIPMENT, id, List.of(8L), c.rowVersion()));
        assertThat(jdbc.queryForObject("SELECT WAYBILL_ACCIDENT_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = 4 AND SHIPMENT_REQUEST_ITEM_ID = 8", Long.class)).isEqualTo(id);
        long limit = queries.detail(SHIPMENT, id).remainingLimitAmt();
        assertThat(limit).isEqualTo(500_000);
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> money.claim(SHIPMENT, id, limit + 1, NOW, null, l.rowVersion()));
        Result m = admin(() -> money.claim(SHIPMENT, id, 68_000, NOW.minusHours(1), "FREIGHT_OFFSET", l.rowVersion()));
        assertThatThrownBy(() -> admin(() -> accidents.proofSubmitted(SHIPMENT, id, NOW, l.rowVersion()))).isInstanceOf(RowVersionConflictException.class);
        Result p = admin(() -> accidents.proofSubmitted(SHIPMENT, id, NOW, m.rowVersion()));
        assertThat(row(SHIPMENT, id)).containsEntry("COMPENSATION_DUE_DT", java.sql.Date.valueOf("2027-01-05"));
        clock.set(NOW.plusDays(2));
        Result q = admin(() -> accidents.supplementRequested(SHIPMENT, id, NOW.plusDays(1), LocalDate.of(2026, 12, 12), p.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.supplementRequested(SHIPMENT, id, NOW.plusDays(2), null, q.rowVersion()));
        admin(() -> accidents.supplementSubmitted(SHIPMENT, id, NOW.plusDays(2), q.rowVersion()));
        assertThat(jdbc.queryForList("SELECT AFTER_STATUS_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, id))
                .containsExactly("RECEIVED", "COURIER_NOTIFIED", "COURIER_ACCEPTED", "COMPENSATION_CLAIMED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ?", Integer.class, id)).isEqualTo(1);
        AccidentQueryService.Detail d = queries.detail(SHIPMENT, id);
        assertThat(d.closeReasons()).containsExactlyInAnyOrder("CLAIM_WITHDRAWN", "NO_LOSS", "DUPLICATE_CASE");
        assertThat(d.actions().get("EDIT")).isNull();
        assertThat(d.actions().get("CLAIM")).isNotNull();
    }

    @Test
    @DisplayName("배상을 받은 박스에 새 사고: 지난 사고를 확인해야 등록되고, 같은 유형의 배상 청구는 막힌다. 한도에서 앞 사고의 승인액을 뺀다")
    void pastAccident() {
        fails(ErrorCode.ACCIDENT_CONFIRM_REQUIRED, () -> accidents.register(SHIPMENT, 1, new Register("PARTIAL_LOSS", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, false)));
        Result r = register(SHIPMENT, 1, "PARTIAL_LOSS");
        AccidentQueryService.Detail d = queries.detail(SHIPMENT, r.accidentId());
        assertThat(d.pastAccidents()).extracting(a -> a.accidentId).contains(2L);
        assertThat(d.remainingLimitAmt()).as("50만 원에서 승인 8만 원을 뺀다").isEqualTo(420_000);
        // 유형을 훼손으로 바꾸려 하면 열린 훼손 사고와 겹친다
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.changeType(SHIPMENT, r.accidentId(), "DAMAGE", null, 0));
        Result c = admin(() -> money.close(SHIPMENT, r.accidentId(), "NO_LOSS", "다시 세어 보니 모두 있음", 0));
        assertThat(row(SHIPMENT, r.accidentId())).containsEntry("ACCIDENT_STATUS_CD", "CLOSED").containsEntry("NEXT_FOLLOWUP_AT", null);
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.notifyCourier(SHIPMENT, r.accidentId(), NOW, c.rowVersion()));
        assertThat(queries.detail(SHIPMENT, r.accidentId()).closeReasons()).isEmpty();
    }

    /** 다른 시험의 사고와 겹치지 않게 도착한 박스 4를 본떠 새 박스를 만든다 */
    private long copyBox() {
        Map<String, Object> r = new java.util.LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = 4"));
        jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'DLV_SHIPMENT_WAYBILL' AND EXTRA LIKE '%GENERATED'", String.class).forEach(r::remove);
        long id = jdbc.queryForObject("SELECT MAX(SHIPMENT_WAYBILL_ID) + 100 FROM DLV_SHIPMENT_WAYBILL", Long.class);
        r.put("SHIPMENT_WAYBILL_ID", id);
        r.put("TRACKING_NO", "9" + String.format("%011d", id));
        jdbc.update("INSERT INTO DLV_SHIPMENT_WAYBILL (" + String.join(", ", r.keySet()) + ") VALUES (" + String.join(", ", java.util.Collections.nCopies(r.size(), "?")) + ")", r.values().toArray());
        return id;
    }

    /** 연착 사고를 청구까지. 연착은 상품을 잇지 않아도 된다 */
    private Result claimed(long box, long amt) {
        Result r = register(SHIPMENT, box, "DELAY");
        Result n = admin(() -> accidents.notifyCourier(SHIPMENT, r.accidentId(), NOW.minusHours(5), r.rowVersion()));
        Result c = admin(() -> accidents.accepted(SHIPMENT, r.accidentId(), "CJ-" + r.accidentId(), NOW.minusHours(4), n.rowVersion()));
        return admin(() -> money.claim(SHIPMENT, r.accidentId(), amt, NOW.minusHours(3), null, c.rowVersion()));
    }

    private List<String> reasons(long id) {
        return jdbc.queryForList("SELECT STATUS_CHANGE_REASON_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ? AND STATUS_CHANGE_REASON_CD IS NOT NULL ORDER BY STATUS_HIST_ID", String.class, id);
    }

    @Test
    @DisplayName("배상: 청구 80,000 → 일부 승인 → 이의 → 전액 승인 → 두 번에 나눠 받음 → 대사 완료. 다 받았으면 승인이 필요 없다")
    void compensationInFull() {
        Result c = claimed(copyBox(), 80_000);
        long id = c.accidentId();
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> money.decide(SHIPMENT, id, "APPROVED_PARTIAL", 80_000, null, NOW.minusHours(2), c.rowVersion()));
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> money.decide(SHIPMENT, id, "REJECTED", 0, " ", NOW.minusHours(2), c.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> money.received(SHIPMENT, id, 1, NOW, c.rowVersion()));
        Result d = admin(() -> money.decide(SHIPMENT, id, "APPROVED_PARTIAL", 50_000, null, NOW.minusHours(2), c.rowVersion()));
        Result o = admin(() -> money.object(SHIPMENT, id, "연착 기록이 분명함", NOW.minusHours(1), d.rowVersion()));
        assertThat(row(SHIPMENT, id)).containsEntry("ACCIDENT_STATUS_CD", "COMPENSATION_CLAIMED");
        Result e = admin(() -> money.decide(SHIPMENT, id, "APPROVED_FULL", 80_000, null, NOW, o.rowVersion()));
        Result f = admin(() -> money.received(SHIPMENT, id, 30_000, NOW, e.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> money.close(SHIPMENT, id, "SETTLEMENT_CONFIRMED", "다 받음", f.rowVersion()));
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> money.received(SHIPMENT, id, 80_001, NOW, f.rowVersion()));
        Result g = admin(() -> money.received(SHIPMENT, id, 80_000, NOW, f.rowVersion()));
        assertThat(queries.detail(SHIPMENT, id).approvals()).satisfies(a -> { assertThat(a.close()).isFalse(); assertThat(a.claimMaxAmt()).isEqualTo(80_000); });
        admin(() -> money.close(SHIPMENT, id, "SETTLEMENT_CONFIRMED", "운임에서 깎고 나머지는 입금", g.rowVersion()));
        assertThat(reasons(id)).containsExactly("COMPENSATION_CLAIMED", "COURIER_DECIDED", "OBJECTION_FILED", "COURIER_DECIDED", "SETTLEMENT_CONFIRMED");
        assertThat(jdbc.queryForList("SELECT CAST(JSON_EXTRACT(STATUS_CHANGE_REASON_CN, '$.seq') AS SIGNED) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'DLV_WAYBILL_ACCIDENT' AND TARGET_ROW_ID = ? AND STATUS_CHANGE_REASON_CD = 'COURIER_DECIDED' ORDER BY STATUS_HIST_ID",
                Integer.class, id)).containsExactly(1, 2);
    }

    // ---------------------------------------------------------------- 승인 요청 (DC-281 A)

    @Autowired com.shop.courier.service.AccidentApprovalService approvals;
    @Autowired com.shop.courier.service.AccidentApprovalQueryService approvalQueries;
    @Autowired com.shop.pickup.mapper.PickupCheckMapper checks;
    private static final byte[] PDF = "%PDF-1.4 합의서".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    private static com.shop.courier.service.AccidentApprovalService.Ask ask(String type, long amt, String close) { return ask(type, amt, close, java.util.UUID.randomUUID().toString()); }
    private static com.shop.courier.service.AccidentApprovalService.Ask ask(String type, long amt, String close, String key) {
        return new com.shop.courier.service.AccidentApprovalService.Ask(type, amt, close, null, null, "택배사와 합의함", key, List.of(PDF));
    }
    private static com.shop.courier.service.AccidentApprovalService.Ask repay(long amt, String condition) { return repay(amt, condition, NOW.toLocalDate()); }
    private static com.shop.courier.service.AccidentApprovalService.Ask repay(long amt, String condition, LocalDate found) {
        return new com.shop.courier.service.AccidentApprovalService.Ask("COMPENSATION_REPAYMENT", amt, null, found, condition, "되찾은 상품값", java.util.UUID.randomUUID().toString(), List.of(PDF));
    }
    private long request(long by, long accident, com.shop.courier.service.AccidentApprovalService.Ask in) {
        var r = admin(by, () -> approvals.request(SHIPMENT, accident, in, version(accident)));
        assertThat(r.statusCd()).isEqualTo("PENDING");
        return r.approvalRequestId();
    }
    private long version(long accident) { return ((Number) row(SHIPMENT, accident).get("ROW_VER")).longValue(); }
    private Map<String, Object> approval(long id) { return jdbc.queryForMap("SELECT * FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE ACCIDENT_APPROVAL_REQUEST_ID = ?", id); }
    private String approve(long by, long id) { return admin(by, () -> approvals.approve(id, "확인함", ((Number) approval(id).get("ROW_VER")).longValue())).statusCd(); }
    private void approvalChecksClean() {
        for (String rule : List.of("ACCIDENT_REDUCTION_UNAPPROVED", "ACCIDENT_REPAYMENT", "ACCIDENT_SELF_APPROVAL", "ACCIDENT_APPROVAL_APPLIED")) assertThat(checks.check(rule, 10)).as(rule).isEmpty();
    }

    @Test
    @DisplayName("배상을 받은 뒤 되찾은 상품: 돌려줄 배상금을 요청하고 다른 관리자가 승인한다. 합계는 받은 배상금을 넘지 못하고, 사고의 상태와 받은 금액은 그대로다 (DC-280 A, DC-281 A)")
    void repaymentAfterFound() {
        Result c = claimed(copyBox(), 38_000);
        long id = c.accidentId();
        Result d = admin(() -> money.decide(SHIPMENT, id, "APPROVED_FULL", 38_000, null, NOW.minusHours(2), c.rowVersion()));
        Result g = admin(() -> money.received(SHIPMENT, id, 38_000, NOW, d.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> approvals.request(SHIPMENT, id, repay(30_000, "멀쩡함"), g.rowVersion()));   // 끝나지 않은 사고
        admin(() -> money.close(SHIPMENT, id, "SETTLEMENT_CONFIRMED", "입금 확인", g.rowVersion()));
        Map<String, Object> before = row(SHIPMENT, id);
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, repay(38_001, "멀쩡함"), version(id)));
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, repay(30_000, " "), version(id)));
        long q = request(OTHER, id, repay(30_000, "겉포장만 찢어짐"));
        assertThatThrownBy(() -> approve(ADMIN, q)).as("청구한 사람").isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> approve(OTHER, q)).as("요청한 사람").isInstanceOf(BusinessException.class);
        assertThat(approve(1, q)).isEqualTo("APPROVED");
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, repay(8_001, "멀쩡함"), version(id)));
        assertThat(approve(1, request(OTHER, id, repay(8_000, "멀쩡함")))).isEqualTo("APPROVED");
        assertThat(reasons(id)).filteredOn("COMPENSATION_REPAYMENT_APPROVED"::equals).hasSize(2);
        assertThat(row(SHIPMENT, id)).isEqualTo(before);
        approvalChecksClean();
    }

    @Test
    @DisplayName("상품을 먼저 찾고 배상이 나중에 두 번 들어와도 돌려줄 수 있다. 되찾은 날은 사고를 확인한 날부터다. 일부 배상이면 받은 만큼까지만 돌려주고, 두 사람이 함께 요청해도 합계를 넘지 못한다 (DC-283 A)")
    void foundBeforeCompensation() throws Exception {
        Result c = claimed(copyBox(), 38_000);
        long id = c.accidentId();
        jdbc.update("UPDATE DLV_WAYBILL_ACCIDENT SET DETECTED_AT = DETECTED_AT - INTERVAL 5 DAY WHERE WAYBILL_ACCIDENT_ID = ?", id);
        Result d = admin(() -> money.decide(SHIPMENT, id, "APPROVED_PARTIAL", 30_000, null, NOW.minusHours(2), c.rowVersion()));
        Result one = admin(() -> money.received(SHIPMENT, id, 10_000, NOW.minusHours(1), d.rowVersion()));
        admin(() -> money.received(SHIPMENT, id, 30_000, NOW, one.rowVersion()));
        assertThat(approve(1, request(OTHER, id, ask("REDUCED_SETTLEMENT", 30_000, "SETTLEMENT_CONFIRMED")))).isEqualTo("APPROVED");
        LocalDate found = NOW.toLocalDate().minusDays(2), detected = jdbc.queryForObject("SELECT DATE(DETECTED_AT) FROM DLV_WAYBILL_ACCIDENT WHERE WAYBILL_ACCIDENT_ID = ?", LocalDate.class, id);
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, repay(1_000, "멀쩡함", detected.minusDays(1)), version(id)));
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, repay(30_001, "멀쩡함", found), version(id)));   // 청구한 38,000이 아니라 받은 30,000까지
        assertThat(approve(1, request(OTHER, id, repay(20_000, "멀쩡함", found)))).isEqualTo("APPROVED");
        assertThat(queries.detail(SHIPMENT, id).approvals().repaidAmt()).isEqualTo(20_000);
        long v = version(id);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> ten = () -> {
                try { admin(OTHER, () -> approvals.request(SHIPMENT, id, repay(10_000, "멀쩡함", found), v)); return true; } catch (BusinessException e) { return false; }
            };
            Future<Boolean> a = ex.submit(ten), b = ex.submit(ten);
            assertThat(List.of(a.get(30, java.util.concurrent.TimeUnit.SECONDS), b.get(30, java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);   // 기다리는 요청은 하나뿐
        } finally {
            ex.shutdownNow();
        }
        long q = jdbc.queryForObject("SELECT ACCIDENT_APPROVAL_REQUEST_ID FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE WAYBILL_ACCIDENT_ID = ? AND APPROVAL_STATUS_CD = 'PENDING'", Long.class, id);
        assertThat(approve(1, q)).isEqualTo("APPROVED");
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, repay(1, "멀쩡함", found), version(id)));
        approvalChecksClean();
    }

    @Test
    @DisplayName("승인: 80,000원을 50,000원으로 낮춰 50,000원을 받아도 승인 없이는 끝낼 수 없다. 거절을 받아들이는 것과 같은 사고를 다시 청구하는 것도 같다 (AD-57 B, DC-281 A)")
    void reductionNeedsApproval() {
        long box = copyBox();
        Result c = claimed(box, 80_000);
        long id = c.accidentId();
        fails(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, () -> money.changeClaim(SHIPMENT, id, 50_000, c.rowVersion()));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> approvals.request(SHIPMENT, id, ask("CLAIM_AMOUNT_REDUCTION", 90_000, null), c.rowVersion()));   // 올리는 것은 승인이 필요 없다
        long low = request(ADMIN, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null));
        assertThat(approval(low)).containsEntry("MAX_CLAIM_AMT", new java.math.BigDecimal(80_000)).containsEntry("CURRENT_CLAIM_AMT", new java.math.BigDecimal(80_000));
        assertThat(row(SHIPMENT, id)).as("승인 전에는 그대로").containsEntry("COMPENSATION_CLAIM_AMT", new java.math.BigDecimal(80_000));
        assertThat(queries.detail(SHIPMENT, id).approvals().pending()).satisfies(p -> { assertThat(p.agreedAmt()).isEqualTo(50_000); assertThat(p.stale()).isFalse(); });
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> approvals.request(SHIPMENT, id, ask("CLAIM_AMOUNT_REDUCTION", 60_000, null), c.rowVersion()));   // 대기는 하나
        assertThatThrownBy(() -> approve(ADMIN, low)).as("청구했고 요청한 사람").isInstanceOf(BusinessException.class);
        assertThat(approvalQueries.detail(low, ADMIN, true).actions()).satisfies(a -> { assertThat(a.get("APPROVE")).isNotNull(); assertThat(a.get("WITHDRAW")).isNull(); });
        assertThat(approvalQueries.detail(low, OTHER, true).actions()).satisfies(a -> { assertThat(a.get("APPROVE")).isNull(); assertThat(a.get("WITHDRAW")).isNotNull(); });
        assertThat(approve(OTHER, low)).isEqualTo("APPROVED");
        assertThat(row(SHIPMENT, id)).containsEntry("COMPENSATION_CLAIM_AMT", new java.math.BigDecimal(50_000));
        // 승인받아 낮춘 뒤 80,000원보다 작은 금액으로 다시 올리기: 승인 없이 되고, 승인을 요청하면 필요 없다고 알린다. 다시 낮추는 것은 승인이 필요하다 (D23-57)
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> approvals.request(SHIPMENT, id, ask("CLAIM_AMOUNT_REDUCTION", 60_000, null), version(id)));
        admin(() -> money.changeClaim(SHIPMENT, id, 60_000, version(id)));
        fails(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, () -> money.changeClaim(SHIPMENT, id, 50_000, version(id)));
        assertThat(approve(OTHER, request(ADMIN, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null)))).isEqualTo("APPROVED");

        admin(() -> money.decide(SHIPMENT, id, "APPROVED_FULL", 50_000, null, NOW, version(id)));
        admin(() -> money.received(SHIPMENT, id, 50_000, NOW, version(id)));
        assertThat(queries.detail(SHIPMENT, id).approvals()).satisfies(a -> { assertThat(a.close()).isTrue(); assertThat(a.claimMaxAmt()).isEqualTo(80_000); });
        fails(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, () -> money.close(SHIPMENT, id, "SETTLEMENT_CONFIRMED", "다 받음", version(id)));
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, ask("REDUCED_SETTLEMENT", 40_000, "SETTLEMENT_CONFIRMED"), version(id)));   // 받은 금액과 다름
        fails(ErrorCode.ACCIDENT_INPUT_INVALID, () -> approvals.request(SHIPMENT, id, ask("CLAIM_WITHDRAWAL", 0, "CLAIM_WITHDRAWN"), version(id)));   // 받은 금액이 있으면 철회가 아니다
        assertThat(approve(OTHER, request(ADMIN, id, ask("REDUCED_SETTLEMENT", 50_000, "SETTLEMENT_CONFIRMED")))).isEqualTo("APPROVED");
        assertThat(row(SHIPMENT, id)).containsEntry("ACCIDENT_STATUS_CD", "CLOSED").containsEntry("ACCIDENT_CLOSE_REASON_CD", "SETTLEMENT_CONFIRMED");
        assertThat(reasons(id)).containsExactly("COMPENSATION_CLAIMED", "REDUCTION_APPROVED", "COMPENSATION_CLAIMED", "COMPENSATION_CLAIMED", "REDUCTION_APPROVED", "COMPENSATION_CLAIMED", "COURIER_DECIDED", "REDUCTION_APPROVED", "SETTLEMENT_CONFIRMED");

        // 같은 박스, 같은 유형을 다시 청구
        long again = accepted(box);
        fails(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, () -> money.claim(SHIPMENT, again, 10_000, NOW, null, version(again)));
        long dup = request(ADMIN, again, ask("DUPLICATE_CLAIM", 10_000, null));
        assertThat(approval(dup)).containsEntry("PREVIOUS_WAYBILL_ACCIDENT_ID", id).containsEntry("CURRENT_CLAIM_AMT", java.math.BigDecimal.ZERO);
        assertThat(approve(OTHER, dup)).isEqualTo("APPROVED");
        assertThat(row(SHIPMENT, again)).containsEntry("ACCIDENT_STATUS_CD", "COMPENSATION_CLAIMED").containsEntry("COMPENSATION_CLAIM_AMT", new java.math.BigDecimal(10_000));
        admin(() -> money.decide(SHIPMENT, again, "REJECTED", 0, "천재지변", NOW, version(again)));
        fails(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, () -> money.close(SHIPMENT, again, "REJECTION_ACCEPTED", "받아들임", version(again)));
        assertThat(approve(OTHER, request(ADMIN, again, ask("REDUCED_SETTLEMENT", 0, "REJECTION_ACCEPTED")))).isEqualTo("APPROVED");
        approvalChecksClean();
    }

    private long accepted(long box) {
        Result r = admin(() -> accidents.register(SHIPMENT, box, new Register("DELAY", "CUSTOMER_REPORT", NOW.minusDays(1), null, null, null, null, true)));
        Result n = admin(() -> accidents.notifyCourier(SHIPMENT, r.accidentId(), NOW.minusHours(5), r.rowVersion()));
        return admin(() -> accidents.accepted(SHIPMENT, r.accidentId(), "CJ-2", NOW.minusHours(4), n.rowVersion())).accidentId();
    }

    @Test
    @DisplayName("승인 요청의 끝: 반려는 까닭이 필요하고 요청한 사람은 못 한다. 철회는 요청한 사람만. 요청한 뒤 사고가 바뀌면 승인해도 무효가 되고 금액은 그대로다. 결정한 요청은 다시 결정하지 못한다")
    void approvalEndings() {
        long id = claimed(copyBox(), 80_000).accidentId();
        long a = request(ADMIN, id, ask("CLAIM_WITHDRAWAL", 0, "CLAIM_WITHDRAWN"));
        assertThatThrownBy(() -> admin(OTHER, () -> approvals.reject(a, " ", 0))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> admin(OTHER, () -> approvals.withdraw(a, null, 0))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> admin(ADMIN, () -> approvals.reject(a, "내 것", 0))).isInstanceOf(BusinessException.class);
        assertThat(admin(OTHER, () -> approvals.reject(a, "근거가 모자람", 0)).statusCd()).isEqualTo("REJECTED");
        assertThatThrownBy(() -> approve(OTHER, a)).as("이미 결정함").isInstanceOf(BusinessException.class);
        long b = request(ADMIN, id, ask("CLAIM_WITHDRAWAL", 0, "CLAIM_WITHDRAWN"));
        assertThat(admin(ADMIN, () -> approvals.withdraw(b, null, 0)).statusCd()).isEqualTo("WITHDRAWN");

        // 요청한 뒤 청구액이 바뀜
        long c = request(ADMIN, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null));
        admin(() -> money.changeClaim(SHIPMENT, id, 81_000, version(id)));
        assertThat(approvalQueries.detail(c, OTHER, true).request()).containsEntry("STALE_YN", "Y");
        assertThat(approve(OTHER, c)).isEqualTo("INVALIDATED");
        assertThat(row(SHIPMENT, id)).containsEntry("COMPENSATION_CLAIM_AMT", new java.math.BigDecimal(81_000));
        // 바뀐 사고에 남은 대기 요청은 새 요청이 들어올 때 무효가 된다
        long d = request(ADMIN, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null));
        admin(() -> money.changeClaim(SHIPMENT, id, 82_000, version(id)));
        long e = request(ADMIN, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null));
        assertThat(approval(d)).containsEntry("APPROVAL_STATUS_CD", "INVALIDATED");
        assertThat(approve(OTHER, e)).isEqualTo("APPROVED");
        // 승인한 뒤 금액을 바꾸면 그 금액도 다시 승인이 필요하다
        fails(ErrorCode.ACCIDENT_APPROVAL_REQUIRED, () -> money.changeClaim(SHIPMENT, id, 40_000, version(id)));
        approvalChecksClean();
    }

    @Test
    @DisplayName("동시에: 두 사람이 함께 승인하면 한 번만 저장된다. 요청 단추를 두 번 눌러도 한 건이다. 승인과 사고 끝내기가 겹치면 먼저 한 쪽만 남는다")
    void approvalRaces() throws Exception {
        for (int i = 0; i < 5; i++) {
            long id = claimed(copyBox(), 80_000).accidentId();
            var in = ask("CLAIM_AMOUNT_REDUCTION", 50_000, null);
            long v = version(id);
            Callable<?> req = () -> approvals.request(SHIPMENT, id, in, v);
            assertThat(race(req, req)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE WAYBILL_ACCIDENT_ID = ?", Integer.class, id)).isEqualTo(1);
            long q = jdbc.queryForObject("SELECT ACCIDENT_APPROVAL_REQUEST_ID FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE WAYBILL_ACCIDENT_ID = ?", Long.class, id);
            assertThat(race(() -> admin(OTHER, () -> approvals.approve(q, null, 0)), () -> admin(1, () -> approvals.approve(q, null, 0)))).isEqualTo(1);
            assertThat(reasons(id)).containsExactly("COMPENSATION_CLAIMED", "REDUCTION_APPROVED", "COMPENSATION_CLAIMED");

            // 다시 청구를 승인하는 순간 담당이 사고를 "손해 없음"으로 끝낸다
            long box = ((Number) row(SHIPMENT, id).get("SHIPMENT_WAYBILL_ID")).longValue();
            admin(() -> money.decide(SHIPMENT, id, "APPROVED_FULL", 50_000, null, NOW, version(id)));
            admin(() -> money.received(SHIPMENT, id, 50_000, NOW, version(id)));
            assertThat(approve(OTHER, request(ADMIN, id, ask("REDUCED_SETTLEMENT", 50_000, "SETTLEMENT_CONFIRMED")))).isEqualTo("APPROVED");
            long again = accepted(box), dup = request(ADMIN, again, ask("DUPLICATE_CLAIM", 10_000, null)), w = version(again);
            race(() -> admin(OTHER, () -> approvals.approve(dup, null, 0)), () -> money.close(SHIPMENT, again, "NO_LOSS", "손해 없음", w));
            Object status = approval(dup).get("APPROVAL_STATUS_CD");
            assertThat(row(SHIPMENT, again)).containsEntry("ACCIDENT_STATUS_CD", "APPROVED".equals(status) ? "COMPENSATION_CLAIMED" : "CLOSED");
            assertThat(status).isIn("APPROVED", "INVALIDATED");
        }
        approvalChecksClean();
    }

    // ---------------------------------------------------------------- 23번 독립 시험 (합치지 않는 가지)

    @Test
    @DisplayName("[23] 80,000원을 50,000원으로 낮춘 뒤 60,000원으로 올린다: 승인이 필요하면 승인을 요청할 수 있어야 하고, 필요 없으면 바로 바뀌어야 한다")
    void raiseAfterLowering() {
        long id = claimed(copyBox(), 80_000).accidentId();
        assertThat(approve(OTHER, request(ADMIN, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null)))).isEqualTo("APPROVED");
        String direct, asked = "-";
        try { admin(() -> money.changeClaim(SHIPMENT, id, 60_000, version(id))); direct = "OK"; } catch (BusinessException e) { direct = e.code().name(); }
        if (direct.equals("ACCIDENT_APPROVAL_REQUIRED")) {
            try { asked = admin(() -> approvals.request(SHIPMENT, id, ask("CLAIM_AMOUNT_REDUCTION", 60_000, null), version(id))).statusCd(); }
            catch (BusinessException e) { asked = e.code().name(); } catch (RuntimeException e) { asked = e.getClass().getSimpleName() + " " + e.getMessage().replaceAll("(?s).*(Check constraint '[^']+').*", "$1"); }
        }
        System.out.println("[23] 낮춘 뒤 올리기: 바로 " + direct + ", 요청 " + asked);
        assertThat(direct.equals("OK") || asked.equals("PENDING")).as(direct + " / " + asked).isTrue();
    }

    private String attempt(long who, Callable<?> c) {
        try { admin(who, c); return "OK"; }
        catch (BusinessException e) { return e.code().name(); }
        catch (RowVersionConflictException e) { return "ROW_VERSION"; }
        catch (RuntimeException e) { return "!! " + e.getClass().getSimpleName() + " " + String.valueOf(e.getMessage()).replaceAll("(?s).*(Check constraint '[^']+').*", "$1"); }
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] 사고 승인 무작위 {0}")
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16})
    void approvalWalk(int seed) {
        java.util.Random r = new java.util.Random(seed * 7_919L);
        long[] who = {ADMIN, OTHER, 1, 12};
        long id = claimed(copyBox(), 80_000).accidentId();
        String money0 = jdbc.queryForObject("SELECT CONCAT((SELECT COUNT(*) FROM PAY_REFUND_REQUEST), ':', (SELECT COALESCE(SUM(NORMAL_QTY), 0) FROM INV_STOCK), ':', (SELECT COUNT(*) FROM INV_STOCK_LEDGER))", String.class);
        long max = 80_000;
        java.util.Set<Long> claimants = new java.util.HashSet<>(List.of(ADMIN));
        Map<String, Integer> did = new java.util.TreeMap<>();
        List<String> odd = new ArrayList<>();
        for (int step = 0; step < 70; step++) {
            long me = who[r.nextInt(4)];
            long amt = 10_000L * (1 + r.nextInt(9));
            Map<String, Object> b = row(SHIPMENT, id);
            long v = version(id), claim0 = n(b.get("COMPENSATION_CLAIM_AMT")), got0 = n(b.get("COMPENSATION_RECEIVED_AMT"));
            List<Map<String, Object>> ps = jdbc.queryForList("SELECT * FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE WAYBILL_ACCIDENT_ID = ? AND APPROVAL_STATUS_CD = 'PENDING'", id);
            Map<String, Object> p = ps.isEmpty() ? null : ps.getFirst();
            int d = r.nextInt(100);
            String what, got;
            String[] st = new String[1];
            if (d < 10) { what = "청구액"; got = attempt(me, () -> money.changeClaim(SHIPMENT, id, amt, v)); if (got.equals("OK")) { claimants.add(me); assertThat(amt).as("승인 없이 낮춤").isGreaterThan(claim0); max = Math.max(max, amt); } }
            else if (d < 22) { what = "결정"; String code = List.of("APPROVED_FULL", "APPROVED_PARTIAL", "REJECTED").get(r.nextInt(3)); long ok = code.equals("APPROVED_FULL") ? claim0 : code.equals("REJECTED") ? 0 : Math.max(1, claim0 - 10_000);
                got = attempt(me, () -> money.decide(SHIPMENT, id, code, ok, "까닭", NOW.minusHours(1), v)); }
            else if (d < 26) { what = "이의"; got = attempt(me, () -> money.object(SHIPMENT, id, "다툼", NOW.minusMinutes(30), v)); }
            else if (d < 36) { what = "받음"; long total = r.nextBoolean() ? n(b.get("COMPENSATION_APPROVED_AMT")) : amt; got = attempt(me, () -> money.received(SHIPMENT, id, total, NOW, v)); }
            else if (d < 42) { what = "바로 끝냄"; String why = List.of("SETTLEMENT_CONFIRMED", "REJECTION_ACCEPTED", "CLAIM_WITHDRAWN").get(r.nextInt(3)); got = attempt(me, () -> money.close(SHIPMENT, id, why, "끝", v)); if (got.equals("OK")) assertThat(got0).as("승인 없이 덜 받고 끝냄").isGreaterThanOrEqualTo(max); }
            else if (d < 72 || p == null) {
                int t = r.nextInt(4);
                what = "요청 " + List.of("낮추기", "덜 받기", "철회", "돌려주기").get(t);
                var in = t == 0 ? ask("CLAIM_AMOUNT_REDUCTION", amt, null) : t == 1 ? ask("REDUCED_SETTLEMENT", got0, r.nextBoolean() ? "SETTLEMENT_CONFIRMED" : "REJECTION_ACCEPTED") : t == 2 ? ask("CLAIM_WITHDRAWAL", 0, "CLAIM_WITHDRAWN") : repay(amt / 2, "멀쩡함");
                got = attempt(me, () -> approvals.request(SHIPMENT, id, in, v));
            } else {
                long q = n(p.get("ACCIDENT_APPROVAL_REQUEST_ID")), qv = n(p.get("ROW_VER")), by = n(p.get("REQUESTED_BY_ADMIN_USER_ID"));
                String type = (String) p.get("APPROVAL_TYPE_CD");
                if (d < 90) {
                    got = attempt(me, () -> { st[0] = approvals.approve(q, "확인", qv).statusCd(); return null; });
                    what = "승인 " + st[0];
                    if ("APPROVED".equals(st[0])) {
                        assertThat(me).as("자기 승인").isNotEqualTo(by);
                        assertThat(claimants).as("청구한 사람의 승인").doesNotContain(me);
                        if (type.equals("CLAIM_AMOUNT_REDUCTION")) { claimants.add(by); assertThat(n(row(SHIPMENT, id).get("COMPENSATION_CLAIM_AMT"))).isEqualTo(n(p.get("AGREED_AMT"))); }
                        if (type.equals("COMPENSATION_REPAYMENT")) assertThat(row(SHIPMENT, id)).as("돌려주기는 사고를 바꾸지 않음").isEqualTo(b);
                    } else if ("INVALIDATED".equals(st[0])) {
                        assertThat(row(SHIPMENT, id)).as("무효면 그대로").isEqualTo(b);
                        assertThat(n(p.get("ACCIDENT_ROW_VER"))).as("바뀌지 않았는데 무효").isNotEqualTo(v);
                    }
                } else if (d < 95) { what = "반려"; got = attempt(me, () -> approvals.reject(q, "안 됨", qv)); if (got.equals("OK")) assertThat(me).isNotEqualTo(by); }
                else { what = "거둠"; got = attempt(me, () -> approvals.withdraw(q, null, qv)); if (got.equals("OK")) assertThat(me).isEqualTo(by); }
            }
            did.merge(what + (got.equals("OK") ? "" : " 거절"), 1, Integer::sum);
            if (got.startsWith("!!")) odd.add("걸음 " + step + " " + what + " " + amt + " (청구 " + claim0 + ", 최대 " + max + "): " + got);
            Map<String, Object> a = row(SHIPMENT, id);
            if (!got.equals("OK")) assertThat(a).as("거절됐는데 바뀜: " + what).isEqualTo(b);
            if (n(a.get("COMPENSATION_CLAIM_AMT")) < claim0) assertThat(what).as("청구액이 줄었다").isEqualTo("승인 APPROVED");
            if ("CLOSED".equals(a.get("ACCIDENT_STATUS_CD")) && !"CLOSED".equals(b.get("ACCIDENT_STATUS_CD")) && n(a.get("COMPENSATION_RECEIVED_AMT")) < max) assertThat(what).as("덜 받고 끝났다").isEqualTo("승인 APPROVED");
            long repaid = jdbc.queryForObject("SELECT COALESCE(SUM(AGREED_AMT), 0) FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE WAYBILL_ACCIDENT_ID = ? AND APPROVAL_TYPE_CD = 'COMPENSATION_REPAYMENT' AND APPROVAL_STATUS_CD = 'APPROVED'", Long.class, id);
            assertThat(repaid).as("돌려준 합").isLessThanOrEqualTo(n(a.get("COMPENSATION_RECEIVED_AMT")));
        }
        System.out.println("[23] 사고 승인 seed " + seed + " " + row(SHIPMENT, id).get("ACCIDENT_STATUS_CD") + " " + did + (odd.isEmpty() ? "" : " 이상 " + odd));
        approvalChecksClean();
        assertThat(jdbc.queryForObject("SELECT CONCAT((SELECT COUNT(*) FROM PAY_REFUND_REQUEST), ':', (SELECT COALESCE(SUM(NORMAL_QTY), 0) FROM INV_STOCK), ':', (SELECT COUNT(*) FROM INV_STOCK_LEDGER))", String.class)).as("환불과 재고").isEqualTo(money0);
        assertThat(odd).as("우리 오류가 아닌 오류").isEmpty();
    }

    private static long n(Object o) { return o == null ? 0 : ((Number) o).longValue(); }

    @Test
    @DisplayName("[23] 돌려주기 승인을 두 사람이 함께, 받은 금액 고치기와 덜 받기 승인이 함께: 합은 넘지 않고, 이미 바뀐 사고에는 승인이 무효다")
    void approvalMeetsMoney() throws Exception {
        Map<String, Integer> seen = new java.util.TreeMap<>();
        for (int i = 0; i < 8; i++) {
            long id = claimed(copyBox(), 80_000).accidentId();
            admin(() -> money.decide(SHIPMENT, id, "APPROVED_PARTIAL", 40_000, null, NOW.minusHours(2), version(id)));
            admin(() -> money.received(SHIPMENT, id, 40_000, NOW.minusHours(1), version(id)));
            long q = request(OTHER, id, ask("REDUCED_SETTLEMENT", 40_000, "SETTLEMENT_CONFIRMED")), v = version(id), qv = n(approval(q).get("ROW_VER"));
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService ex = Executors.newFixedThreadPool(2);
            try {
                Future<String> a = ex.submit(() -> { go.await(); return attempt(1, () -> approvals.approve(q, "확인", qv)); });
                Future<String> b = ex.submit(() -> { go.await(); return attempt(ADMIN, () -> money.received(SHIPMENT, id, 30_000, NOW, v)); });
                go.countDown();
                String x = a.get(), y = b.get(), st = (String) approval(q).get("APPROVAL_STATUS_CD");
                seen.merge(x + "/" + y + " " + st + " " + row(SHIPMENT, id).get("ACCIDENT_STATUS_CD"), 1, Integer::sum);
                assertThat(x + y).doesNotContain("!!");
                if (st.equals("APPROVED")) assertThat(row(SHIPMENT, id)).containsEntry("ACCIDENT_STATUS_CD", "CLOSED").containsEntry("COMPENSATION_RECEIVED_AMT", new java.math.BigDecimal(40_000));
                else assertThat(row(SHIPMENT, id)).containsEntry("ACCIDENT_STATUS_CD", "COMPENSATION_DECIDED").containsEntry("COMPENSATION_RECEIVED_AMT", new java.math.BigDecimal(30_000));
            } finally { ex.shutdownNow(); }
        }
        System.out.println("[23] 승인과 받은 금액의 겹침 " + seen);
        approvalChecksClean();
    }

    @Test
    @DisplayName("승인 대기 목록: 내가 결정할 수 있는 것에는 내가 요청했거나 청구한 사고가 없다. 증빙은 내용이 PDF나 사진인 파일만 받고 저장한 그대로 열린다")
    void approvalList() {
        long id = claimed(copyBox(), 80_000).accidentId();
        fails(ErrorCode.INVALID_REQUEST, () -> approvals.request(SHIPMENT, id, new com.shop.courier.service.AccidentApprovalService.Ask("CLAIM_AMOUNT_REDUCTION", 50_000, null, null, null, "x",
                java.util.UUID.randomUUID().toString(), List.of("<html>".getBytes())), version(id)));
        long q = request(OTHER, id, ask("CLAIM_AMOUNT_REDUCTION", 50_000, null));
        var mine = new com.shop.courier.service.AccidentApprovalQueryService.Search(null, null, null, null, true, 1, 100);
        java.util.function.BiFunction<Long, Boolean, List<Object>> ids = (who, ok) -> approvalQueries.list(mine, null, who, ok).items().stream().map(m -> m.get("ACCIDENT_APPROVAL_REQUEST_ID")).toList();
        assertThat(ids.apply(1L, true)).contains(q);
        assertThat(ids.apply(OTHER, true)).as("요청한 사람").doesNotContain(q);
        assertThat(ids.apply(ADMIN, true)).as("청구한 사람").doesNotContain(q);
        assertThat(ids.apply(1L, false)).as("승인 권한 없음").isEmpty();
        assertThat(approvalQueries.list(new com.shop.courier.service.AccidentApprovalQueryService.Search("PENDING", "CLAIM_AMOUNT_REDUCTION", "pickup", OTHER, false, 1, 10), List.of(1L), 1, true).items()).isEmpty();
        assertThat(approvalQueries.pendingCount(null)).isPositive();
        assertThat(approvalQueries.pendingCount(List.of())).isZero();
        assertThat(approvalQueries.detail(q, 1, true)).satisfies(d -> {
            assertThat(d.request()).containsEntry("REDUCED_AMT", new java.math.BigDecimal(30_000)).containsEntry("KIND", "shipment").containsEntry("STALE_YN", "N");
            assertThat(d.evidence()).singleElement().satisfies(e -> assertThat(e.type()).isEqualTo("PDF"));
        });
        assertThat(approvalQueries.evidence(q, 1).body()).isEqualTo(PDF);
        admin(OTHER, () -> approvals.withdraw(q, null, 0));
    }

    @Test
    @DisplayName("같은 결정을 두 사람이 함께 적으면 하나만 저장되고 결정 이력도 하나다")
    void decisionRace() throws Exception {
        Result c = claimed(copyBox(), 10_000);
        assertThat(race(() -> money.decide(SHIPMENT, c.accidentId(), "APPROVED_FULL", 10_000, null, NOW, c.rowVersion()),
                () -> money.decide(SHIPMENT, c.accidentId(), "REJECTED", 0, "거절", NOW, c.rowVersion()))).isEqualTo(1);
        assertThat(reasons(c.accidentId())).containsExactly("COMPENSATION_CLAIMED", "COURIER_DECIDED");
    }

    @Test
    @DisplayName("회수 박스 분실: 도착 예정일이 기준이고, 분실로 확정하지 않은 상품은 잇지 못한다. 도착한 박스는 전부 분실로 등록할 수 없다")
    void pickupTotalLoss() {
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(PICKUP, 1, new Register("TOTAL_LOSS", "COURIER_NOTICE", NOW.minusDays(1), null, null, null, null, true)));
        Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM DLV_PICKUP_WAYBILL_ACCIDENT WHERE PICKUP_WAYBILL_ID = 3 AND ACCIDENT_STATUS_CD <> 'CLOSED'", Integer.class);
        if (open == 0) {
            Result r = register(PICKUP, 3, "TOTAL_LOSS");
            assertThat(row(PICKUP, r.accidentId())).containsEntry("DEADLINE_BASE_DT", java.sql.Date.valueOf("2026-11-27")).containsEntry("COURIER_NOTICE_DEADLINE_DT", null);
        } else {
            fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.register(PICKUP, 3, new Register("TOTAL_LOSS", "COURIER_NOTICE", NOW.minusDays(1), null, null, null, null, true)));
        }
    }

    @Test
    @DisplayName("같은 박스에 같은 사고를 동시에 등록하면 하나만 남고, 같은 사고를 동시에 통지하면 하나만 성공한다")
    void accidentRaces() throws Exception {
        Callable<Result> reg = () -> accidents.register(SHIPMENT, 3, new Register("MISDELIVERY", "INTERNAL_CHECK", NOW.minusDays(1), null, null, null, null, true));
        assertThat(race(reg, reg)).isEqualTo(1);
        long id = jdbc.queryForObject("SELECT WAYBILL_ACCIDENT_ID FROM DLV_WAYBILL_ACCIDENT WHERE SHIPMENT_WAYBILL_ID = 3", Long.class);
        assertThat(race(() -> accidents.notifyCourier(SHIPMENT, id, NOW, 0), () -> accidents.notifyCourier(SHIPMENT, id, NOW, 0))).isEqualTo(1);
        assertThat(row(SHIPMENT, id)).containsEntry("ROW_VER", 1L).containsEntry("DEADLINE_BASE_DT", null);
    }

    @Test
    @DisplayName("사고 목록: 담당 창고만, 조건마다 SQL이 돈다")
    void accidentList() {
        for (AccidentKind k : AccidentKind.values()) {
            assertThat(queries.list(k, new AccidentQueryService.Search(null, null, null, null, null, false, false, null, null, null, "DUE"), null).items()).isNotNull();
            assertThat(queries.list(k, new AccidentQueryService.Search("561234567801", "CJ", "RECEIVED", "DELAY", 7L, true, true, 3, 1, 20, null), List.of(1L)).items()).isEmpty();
            assertThat(queries.list(k, new AccidentQueryService.Search(null, null, null, null, null, false, false, null, null, null, "DUE"), List.of()).totalCnt()).isZero();
        }
        assertThat(queries.admins()).isNotEmpty().allSatisfy(m -> assertThat(m).containsKeys("ADMIN_USER_ID", "ADMIN_NM"));
        assertThat(queries.box(SHIPMENT, 1).lines()).isNotEmpty().allSatisfy(l -> {
            assertThat(l.orderNo).isNotNull();
            if (!l.targetTypeCd.equals("ORDER_FREEBIE")) assertThat(l.itemNm).isNotNull();
        });
    }

    // ---------------------------------------------------------------- 운임표

    private static CourierRateService.Input rate(String box, int min, Integer max, long base, String start, String end, Long prev, String reason) {
        return new CourierRateService.Input("CJ-T-1", "PICKUP", "STANDARD", box, "NONE", min, max, base, 0, null, false, LocalDate.parse(start), end == null ? null : LocalDate.parse(end),
                prev, reason, reason.equals("INITIAL") ? null : "시험 정정", "DOC-1");
    }

    private CourierRateService.Applied applied(String box, Integer gram, String day) {
        return new TransactionTemplate(tm).execute(t -> rates.apply("PICKUP", "STANDARD", box, "NONE", gram, LocalDate.parse(day)).orElse(null));
    }

    private long ver(String table, String key, long id) { return jdbc.queryForObject("SELECT ROW_VER FROM " + table + " WHERE " + key + " = ?", Long.class, id); }
    private long rateVer(long id) { return ver("DLV_COURIER_RATE", "COURIER_RATE_ID", id); }

    @Test
    @DisplayName("운임표: 다른 관리자가 확인해야 쓰이고, 쓴 단가는 고치지 못해 입력 정정으로 바꾼다. 무게 5,000g은 0~5,000 구간이다")
    void rateLifecycle() {
        long a = admin(() -> rates.create(rate("LARGE", 0, 5000, 2050, "2026-12-01", null, null, "INITIAL"), ADMIN));
        long b = admin(() -> rates.create(rate("LARGE", 5000, null, 4000, "2026-12-01", null, null, "INITIAL"), ADMIN));
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> rates.create(rate("LARGE", 4999, 6000, 1, "2027-01-01", null, null, "INITIAL"), ADMIN));
        assertThat(applied("LARGE", 5000, "2026-12-06")).as("확인 전에는 쓰지 않는다").isNull();
        fails(ErrorCode.COURIER_BASIS_SELF_VERIFY, () -> { rates.verify(a, 0, ADMIN); return null; });
        admin(OTHER, () -> { rates.verify(a, 0, OTHER); return null; });
        admin(OTHER, () -> { rates.verify(b, 0, OTHER); return null; });
        assertThat(applied("LARGE", 5000, "2026-12-06").baseFreightAmt()).isEqualTo(2050);
        assertThat(applied("LARGE", 5001, "2026-12-06").baseFreightAmt()).isEqualTo(4000);
        assertThat(applied("LARGE", null, "2026-12-06")).as("무게를 모르면 하나로 정해지지 않아 비운다").isNull();
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { rates.update(a, rate("LARGE", 0, 5000, 2500, "2026-12-01", null, null, "INITIAL"), rateVer(a), ADMIN); return null; });

        long fix = admin(() -> rates.create(rate("LARGE", 0, 5000, 2500, "2026-12-01", null, a, "INPUT_CORRECTION"), ADMIN));
        assertThat(applied("LARGE", 1000, "2026-12-06").baseFreightAmt()).as("정정이 확인되기 전에는 원래 단가").isEqualTo(2050);
        admin(OTHER, () -> { rates.verify(fix, 0, OTHER); return null; });
        assertThat(applied("LARGE", 1000, "2026-12-06").courierRateId()).isEqualTo(fix);
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> rates.create(rate("LARGE", 0, 5000, 2600, "2026-12-01", null, a, "INPUT_CORRECTION"), ADMIN));
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { rates.delete(a, rateVer(a)); return null; });

        admin(OTHER, () -> { rates.shorten(b, LocalDate.of(2026, 12, 31), rateVer(b), OTHER); return null; });
        assertThat(applied("LARGE", 6000, "2027-01-01")).isNull();
        assertThat(rates.gaps(LocalDate.of(2027, 1, 1))).anySatisfy(g -> assertThat(g).isEqualTo(new CourierRateService.Gap("PICKUP", "STANDARD", "LARGE", "NONE", 5000, null)));
        assertThat(rates.list("PICKUP", "LARGE", "NONE", LocalDate.of(2026, 12, 6), false, 1, 10).totalCnt()).isEqualTo(3);
    }

    @Test
    @DisplayName("겹치는 단가나 지역을 두 사람이 동시에 넣으면 하나만 들어간다")
    void basisRaces() throws Exception {
        assertThat(race(() -> rates.create(rate("EXTRA_LARGE", 0, null, 1000, "2026-12-01", null, null, "INITIAL"), ADMIN),
                () -> rates.create(rate("EXTRA_LARGE", 3000, null, 2000, "2026-12-15", null, null, "INITIAL"), ADMIN))).isEqualTo(1);
        assertThat(race(() -> areas.create(area("40200", null, "ISLAND_MOUNTAIN", "2026-12-01"), ADMIN), () -> areas.create(area("40200", null, "ISLAND_MOUNTAIN", "2026-12-20"), ADMIN))).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 도서산간

    private static RemoteAreaService.Input area(String postal, String dong, String kind, String start) {
        return new RemoteAreaService.Input(postal, dong, kind, "시험 지역", LocalDate.parse(start), null, true, true, null, 3, 3, false, "COURIER_NOTICE", "CJ-2026-12", "시험 값", LocalDate.of(2026, 11, 30));
    }

    @Test
    @DisplayName("도서산간 기준: 확인 필요는 조건을 비우고 확인하지 못한다. 쓰는 기준은 종료일만 앞당긴다")
    void areaLifecycle() {
        long id = admin(() -> areas.create(new RemoteAreaService.Input("59100", null, null, "시험 섬", LocalDate.of(2026, 12, 1), null, null, null, null, null, null, null,
                "UNVERIFIED", null, "택배사 답을 기다림", LocalDate.of(2026, 11, 30)), ADMIN));
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { areas.verify(id, 0, OTHER); return null; });
        admin(() -> { areas.update(id, area("59100", null, "ISLAND_MOUNTAIN", "2026-12-01"), 0, ADMIN); return null; });
        fails(ErrorCode.COURIER_BASIS_SELF_VERIFY, () -> { areas.verify(id, 1, ADMIN); return null; });
        admin(OTHER, () -> { areas.verify(id, 1, OTHER); return null; });
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> { areas.update(id, area("59100", null, "JEJU", "2026-12-01"), 2, ADMIN); return null; });
        fails(ErrorCode.COURIER_BASIS_CONFLICT, () -> areas.create(area("59100", null, "JEJU", "2026-12-10"), ADMIN));
        admin(() -> areas.create(area("59100", "4613010100", "NONE", "2026-12-01"), ADMIN));   // 법정동 예외는 따로
        fails(ErrorCode.COURIER_BASIS_INVALID, () -> areas.create(area("59101", null, "NONE", "2026-12-01"), ADMIN));
        admin(OTHER, () -> { areas.shorten(id, LocalDate.of(2026, 12, 31), 2, OTHER); return null; });
        admin(() -> areas.create(area("59100", null, "JEJU", "2027-01-01"), ADMIN));
        assertThat(areas.list("59100", null, null, LocalDate.of(2026, 12, 6), false, 1, 10).totalCnt()).isEqualTo(2);
    }
}
