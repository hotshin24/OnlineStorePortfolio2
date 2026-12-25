package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.claim.service.NotArrivedReturnService;
import com.shop.claim.service.ReturnRequestService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderHoldService;
import com.shop.order.service.OrderRecords;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.system.service.PiiArchive;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 개인정보를 지울 날의 기산일 (주문 10-9 B: tools/pdfgen/policy/ord_content.py 447줄, 구현 IM-860 B·IM-862 A: tools/pdfgen/impl/decision.txt).
 * 기산일은 거래 종료일, 곧 주문 상품이 모두 끝 상태이고 진행 중 클레임이 없는 날이다. 확정 뒤 클레임이 들어오면 비웠다가 끝나면 다시 채운다.
 * 탈퇴 회원의 이름·연락처는 그 회원의 결제된 주문 가운데 가장 늦은 날을 따른다. 보유 기간(5년)은 정해진 값을 읽어 쓰고 여기서 시험하지 않는다.
 * 결제 만료 주문의 기산일은 정책 답을 기다리므로 여기서 보지 않는다.
 * 모든 주문은 12-06 출발, 12-07 배송 완료, 12-07 구매 확정이라 처음 기산일은 12-07이다. 회원은 시험마다 새로 만든다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, RetentionJudgeTest.Clocks.class})
class RetentionJudgeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDate CONFIRMED = LocalDate.of(2026, 12, 7);
    static final long ICH = 1, ICH_STOCK = 1;

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>(NOW.atZone(KST).toInstant());

        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }

        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock judgeRetentionClock() { return new MovableClock(); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired FieldCipher cipher;
    @Autowired NotificationSender sender;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;
    @Autowired ConsumerWithdrawalReturnService returns;
    @Autowired ReturnRequestService claims;
    @Autowired NotArrivedReturnService notArrived;
    @Autowired MemberWithdrawalBatchService withdrawal;
    @Autowired PiiArchive archive;

    long maxRunId;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxRunId = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY + SAFETY_STOCK_QTY + 30, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?),"
                + " SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", NOW.minusDays(30), ICH_STOCK);
    }

    /** 하루 한 번 배치라 다음 시험이 같은 날짜로 다시 돌 수 있게 이번 실행 행을 지운다 */
    @AfterEach
    void forgetRuns() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID DESC", maxRunId);
    }

    @Autowired OrderHoldService holds;

    /** 주문을 따라가야 하는 행마다의 파기 예정일: 주문, 출고, 결제, 처리 기록 */
    private Map<String, Object> ends(Paid p) {
        return jdbc.queryForMap("SELECT (SELECT PII_RETENTION_END_DT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = o.ORDER_ID) AS ORD,"
                + " (SELECT PII_RETENTION_END_DT FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?) AS DLV,"
                + " (SELECT MAX(PII_RETENTION_END_DT) FROM PAY_PAYMENT WHERE ORDER_ID = o.ORDER_ID) AS PAY,"
                + " (SELECT MIN(PII_RETENTION_END_DT) FROM ORD_ORDER_RECORD WHERE ORDER_ID = o.ORDER_ID) AS REC,"
                + " (SELECT COUNT(*) FROM ORD_ORDER_RECORD WHERE ORDER_ID = o.ORDER_ID) AS REC_CNT,"
                + " (SELECT COUNT(*) FROM ORD_ORDER_RECORD WHERE ORDER_ID = o.ORDER_ID AND PII_RETENTION_REASON_CD IS NULL) AS REC_NO_REASON"
                + " FROM ORD_ORDER o WHERE o.ORDER_ID = ?", p.shipmentId(), p.orderId());
    }

    private void assertEnds(Paid p, LocalDate base) {
        Object want = base == null ? null : java.sql.Date.valueOf(end(base));
        Map<String, Object> m = ends(p);
        for (String c : List.of("ORD", "DLV", "PAY", "REC")) assertThat(m.get(c)).as(c + " 파기 예정일 " + m).isEqualTo(want);
        assertThat(((Number) m.get("REC_CNT")).intValue()).isPositive();
        assertThat(((Number) m.get("REC_NO_REASON")).intValue()).as("보유 사유는 지워지지 않는다").isZero();
    }

    @Test
    @DisplayName("[판정] 반품 신청이 열리면 주문뿐 아니라 출고, 결제, 처리 기록의 파기 예정일도 함께 비우고, 끝나면 네 곳이 모두 같은 날이다. 다른 주문은 그대로다")
    void everyFollowerMovesTogether() {
        long m = member("네곳회원");
        Paid p = confirmed(m, 2, 1), other = confirmed(m, 1, 1);
        assertEnds(p, CONFIRMED);
        clock.set(LocalDateTime.of(2026, 12, 8, 10, 0));
        String claim = request(m, p, 1);
        assertEnds(p, null);
        assertEnds(other, CONFIRMED);
        clock.set(LocalDateTime.of(2026, 12, 11, 9, 0));
        withdrawClaim(m, p, claim);
        assertEnds(p, LocalDate.of(2026, 12, 11));
        assertEnds(other, CONFIRMED);
    }

    @Test
    @DisplayName("[판정] 함께 보낸 두 주문: 한 주문의 반품이 열리면 출고를 비우고, 그사이 다른 주문의 반품이 끝나도 출고는 비어 있으며, 모두 끝나면 가장 늦은 날이다")
    void combinedShipment() {
        long m = member("합포장회원");
        List<Paid> both = confirmedTogether(m, 2);
        Paid a = both.get(0), b = both.get(1);
        assertThat(a.shipmentId()).isEqualTo(b.shipmentId());
        assertThat(shipmentBase(a)).isEqualTo(CONFIRMED);
        clock.set(LocalDateTime.of(2026, 12, 8, 10, 0));
        String ca = request(m, a, 1), cb = request(m, b, 1);
        assertThat(shipmentBase(a)).isNull();
        clock.set(LocalDateTime.of(2026, 12, 13, 10, 0));
        withdrawClaim(m, b, cb);
        assertThat(date("PII_RETENTION_BASE_DT", "ORD_ORDER_DETAIL", b.orderId())).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(shipmentBase(a)).as("a의 반품이 아직 열려 있다").isNull();
        clock.set(LocalDateTime.of(2026, 12, 14, 10, 0));
        withdrawClaim(m, a, ca);
        assertThat(shipmentBase(a)).isEqualTo(LocalDate.of(2026, 12, 14));
        // 먼저 끝난 b에 다시 반품이 열려 끝나도 출고는 뒤로만 간다
        String again = request(m, b, 1);
        assertThat(shipmentBase(a)).isNull();
        clock.set(LocalDateTime.of(2026, 12, 14, 18, 0));
        withdrawClaim(m, b, again);
        assertThat(shipmentBase(a)).isEqualTo(LocalDate.of(2026, 12, 14));
    }

    @Test
    @DisplayName("[판정] 아직 구매 확정 전(배송 완료)인 주문의 반품 신청과 철회는 기산일을 만들지 않는다")
    void notClosedYet() {
        long m = member("확정전");
        Paid p = confirmed(m, 2, 0);
        assertThat(ends(p).get("ORD")).isNull();
        clock.set(LocalDateTime.of(2026, 12, 8, 10, 0));
        String claim = request(m, p, 1);
        clock.set(LocalDateTime.of(2026, 12, 9, 10, 0));
        withdrawClaim(m, p, claim);
        assertThat(ends(p).get("ORD")).as("거래가 끝나지 않았다").isNull();
        assertThat(shipmentBase(p)).isNull();
    }

    // ---------------------------------------------------------------- 확인

    private static LocalDate end(LocalDate base) {
        return base.plusYears(OrderRecords.TRANSACTION_RETENTION_YEARS);
    }

    private LocalDate date(String col, String table, long orderId) {
        return jdbc.queryForObject("SELECT " + col + " FROM " + table + " WHERE ORDER_ID = ?", LocalDate.class, orderId);
    }

    /** 주문과 그 주문을 따르는 출고의 기산일·예정일 (배송 DC-27 B: 출고는 주문의 날을 복사한다) */
    private void assertBase(Paid p, LocalDate base) {
        assertThat(date("PII_RETENTION_BASE_DT", "ORD_ORDER_DETAIL", p.orderId())).as("주문 기산일").isEqualTo(base);
        assertThat(date("PII_RETENTION_END_DT", "ORD_ORDER_DETAIL", p.orderId())).as("주문 파기 예정일").isEqualTo(end(base));
        assertThat(shipmentBase(p)).as("출고 기산일").isEqualTo(base);
    }

    /** 진행 중 클레임이 있는 동안은 거래 종료일이 없다 */
    private void assertOpen(Paid p) {
        assertThat(date("PII_RETENTION_BASE_DT", "ORD_ORDER_DETAIL", p.orderId())).as("진행 중 반품이 있는 주문의 기산일").isNull();
        assertThat(date("PII_RETENTION_END_DT", "ORD_ORDER_DETAIL", p.orderId())).as("진행 중 반품이 있는 주문의 파기 예정일").isNull();
    }

    private LocalDate shipmentBase(Paid p) {
        return jdbc.queryForObject("SELECT PII_RETENTION_BASE_DT FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", LocalDate.class, p.shipmentId());
    }

    private void assertArchive(String table, long rowId, LocalDate base) {
        PiiArchive.Row row = archive.find(table, rowId);
        assertThat(row).as(table + " 보관 행").isNotNull();
        // find는 기산일을 읽지 않아(원문과 예정일만) 행에서 바로 본다
        assertThat(jdbc.queryForObject("SELECT PII_RETENTION_BASE_DT FROM SYS_PII_ARCHIVE WHERE SOURCE_TABLE_NM = ? AND SOURCE_ROW_ID = ?", LocalDate.class, table, rowId)).as(table + " 보관 기산일").isEqualTo(base);
        assertThat(row.piiRetentionEndDt).as(table + " 보관 만료일").isEqualTo(end(base));
    }

    /** 이름(회원 행)과 휴대폰·이메일(회원 상세 행) (IM-862 A) */
    private void assertMemberArchive(long member, LocalDate base) {
        assertArchive("MBR_MEMBER", member, base);
        assertArchive("MBR_MEMBER_DETAIL", member, base);
    }

    // ---------------------------------------------------------------- 준비

    record Paid(long orderId, String orderNo, long orderItemId, String orderItemNo, long shipmentId) {}

    record Bought(long orderId, String orderNo, long itemId, String itemNo, long req, long reqItem) {}

    private Bought buy(long member, int qty, String unit) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, unit, "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, qty));
        long amount = orders.quote(member, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        String orderNo = orders.create(member, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(member, orderNo, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(member, paymentNo, new PaymentConfirmRequest("pk-" + UUID.randomUUID(), amount));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(sender, jdbc, cipher, orderId);
        // 처리 기록 행도 주문을 따라가는지 보려고 보류를 걸고 푼다
        asWorker(() -> holds.hold(orderNo, "OTHER", "판정", null, ver(orderId)));
        asWorker(() -> holds.release(orderNo, "REVIEW_CLEARED", null, null, ver(orderId), 21));
        long itemId = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, orderId);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
        return new Bought(orderId, orderNo, itemId, jdbc.queryForObject("SELECT ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", String.class, orderId), req,
                jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req));
    }

    private long ver(long orderId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private List<Paid> ship(long member, List<Bought> bs, int qty, boolean confirmItems) {
        for (Bought b : bs) assertThat(asWorker(() -> work.release(b.req())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(bs.stream().map(Bought::req).toList()));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, bs.stream().map(b -> new PackLine(b.reqItem(), qty)).toList(), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        if (confirmItems) for (Bought b : bs) ActorContext.runAs(Actor.member(member), () -> confirm.confirmByCustomer(member, b.orderNo(), b.itemNo()));
        return bs.stream().map(b -> new Paid(b.orderId(), b.orderNo(), b.itemId(), b.itemNo(), s.shipmentId)).toList();
    }

    /** confirmItems가 0이면 배송 완료까지만 */
    private Paid confirmed(long member, int qty, int confirmItems) {
        return ship(member, List.of(buy(member, qty, UUID.randomUUID().toString().substring(0, 8) + "호")), qty, confirmItems == 1).getFirst();
    }

    private List<Paid> confirmedTogether(long member, int qty) {
        String unit = UUID.randomUUID().toString().substring(0, 8) + "호";
        return ship(member, List.of(buy(member, qty, unit), buy(member, qty, unit)), qty, true);
    }

    private String request(long member, Paid p, int qty) {
        return ActorContext.callAs(Actor.member(member), () -> claims.requestByMember(member, p.orderNo(),
                List.of(new ReturnRequestService.Line(p.orderItemNo(), qty, "SIMPLE_CHANGE_OF_MIND")), "사이즈가 커요"));
    }

    private void withdrawClaim(long member, Paid p, String claimNo) {
        ActorContext.runAs(Actor.member(member), () -> claims.withdrawByMember(member, p.orderNo(), claimNo));
    }

    /** 창고가 정상 상태의 반품 qty벌을 확인한다. received = 접수 일시, arrived = 도착 일자 */
    private void arrive(Paid p, int qty, LocalDateTime received, LocalDate arrived) {
        long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Long.class, p.orderItemId());
        asWorker(() -> returns.confirm(p.orderItemId(), ICH, new ReturnRequest(qty, qty, 0, "PHONE", received, arrived, "단순 변심", ver)));
    }

    private String claimStatus(String claimNo) {
        return jdbc.queryForObject("SELECT CLAIM_STATUS_CD FROM CLM_CLAIM WHERE CLAIM_NO = ?", String.class, claimNo);
    }

    private String itemStatus(Paid p) {
        return jdbc.queryForObject("SELECT ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, p.orderItemId());
    }

    /** 유예 7일이 지난 탈퇴를 at에 배치로 확정한다. 시험 자료의 유예 회원 4는 비켜 둔다 */
    private void withdraw(long member, LocalDateTime at) {
        LocalDateTime scheduled = LocalDateTime.of(2026, 12, 13, 0, 0);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = ?",
                scheduled.minusDays(7), scheduled, member);
        LocalDateTime four = jdbc.queryForObject("SELECT WITHDRAWAL_SCHEDULED_AT FROM MBR_MEMBER WHERE MEMBER_ID = 4", LocalDateTime.class);
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = '2099-01-01' WHERE MEMBER_ID = 4");
        try {
            clock.set(at);
            BatchRunRow r = withdrawal.confirmWithdrawals();
            assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isEqualTo("SUCCEEDED");
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = 4", four);
        }
        assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, member)).isEqualTo("WITHDRAWN");
    }

    /** 시험 자료의 회원 3을 본뜬 새 회원 */
    private long member(String name) {
        long id = copyRow("MBR_MEMBER", Map.of("MEMBER_NO", "M9" + (100000000 + new Random().nextInt(899999999)), "MEMBER_NM", name,
                "ANALYTICS_IDENTIFIER_VAL", UUID.randomUUID().toString(), "CI_HASH", hash()), null);
        copyRow("MBR_MEMBER_DETAIL", Map.of("EMAIL_ENC", cipher.encrypt("gone@example.com"), "EMAIL_HASH", hash(),
                "MOBILE_PHONE_NUMBER_ENC", cipher.encrypt("01077770000"), "MOBILE_PHONE_NUMBER_HASH", hash()), id);
        return id;
    }

    /** memberId가 null이면 새 회원 행(번호는 DB가 매김), 아니면 그 회원의 딸린 행 */
    private long copyRow(String table, Map<String, Object> over, Long memberId) {
        Map<String, Object> row = new LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM " + table + " WHERE MEMBER_ID = 3"));
        jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION <> ''",
                String.class, table).forEach(row::remove);
        if (memberId == null) row.remove("MEMBER_ID"); else row.put("MEMBER_ID", memberId);
        if (row.containsKey("DEFAULT_DELIVERY_ADDRESS_ID")) row.put("DEFAULT_DELIVERY_ADDRESS_ID", null);
        row.putAll(over);
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", row.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(row.size(), "?")) + ")",
                row.values().toArray());
        return jdbc.queryForObject("SELECT MAX(MEMBER_ID) FROM " + table, Long.class);
    }

    private static byte[] hash() {
        byte[] b = new byte[32];
        new Random().nextBytes(b);
        return b;
    }

    private static <T> T asWorker(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(21), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
