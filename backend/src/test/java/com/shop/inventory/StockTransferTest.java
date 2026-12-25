package com.shop.inventory;

import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.query.AdminStockMoveQueryService.TransferSearch;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.inventory.service.StockTransferService;
import com.shop.inventory.service.StockTransferService.ArrivalResult;
import com.shop.inventory.service.StockTransferService.DispatchResult;
import com.shop.inventory.service.StockTransferService.TransferView;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 창고 이동 (구현 IM-283 A~IM-292 A). 코트 블랙 M(SKU 1): 이천(창고 1) 현재고 1, 부산(창고 2) 현재고 6. 테스트마다 이천 일반 주문 가능 수량을 0으로,
 * 부산 정상 수량을 20으로 맞춰 주문이 부산 재고로 확보되게 한다(IC-356 A). 시각은 2026-12-06 12:00 고정.
 * 관리자 7 md.kim(물류 담당 아님, 재고 권한 없음), 21 wh.ich(이천), 22 wh.bsn(부산). 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, com.shop.NotificationInsertHook.class, StockTransferTest.FixedClock.class})
class StockTransferTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1, SKU = 1, ICH = 1, BSN = 2, ICH_STOCK = 1, BSN_STOCK = 6;
    static final Actor WORKER = Actor.admin(21);
    static final String PW = "Shop!Pass2026";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(ZonedDateTime.of(NOW, KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired StockTransferService transfers;
    @Autowired AdminStockMoveQueryService queries;
    @Autowired AdminStockQueryService stockQueries;
    @Autowired com.shop.admin.home.AdminHomeService home;
    @Autowired OrderCreateService orders;
    @Autowired com.shop.order.service.OrderCancelService cancels;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired NotificationSender ntfSender;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired FieldCipher cipher;
    @Autowired PasswordEncoder passwords;
    @Autowired MockMvc mvc;

    long maxOrder, maxPlan, maxLedger, maxException, maxShipment, maxSend, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedStocks, savedAdmins, savedJobs;

    @BeforeEach
    void save() {
        maxOrder = max("ORDER_ID", "ORD_ORDER");
        maxPlan = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxException = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxShipment = max("SHIPMENT_ID", "DLV_SHIPMENT");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedStocks = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, INSPECTION_PENDING_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_PRODUCTION_INBOUND_AT, LAST_OUTBOUND_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM INV_STOCK");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT, LAST_ALERT_REASON_CD,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
        // 이천 일반 주문 가능 0, 부산 정상 20 → 주문은 부산 재고로 확보
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY + SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?),"
                + " SOLD_OUT_AT = COALESCE(SOLD_OUT_AT, ?) WHERE STOCK_ID = ?", NOW.minusDays(30), NOW.minusHours(1), ICH_STOCK);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 20, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?), SOLD_OUT_AT = NULL WHERE STOCK_ID = ?",
                NOW.minusDays(30), BSN_STOCK);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrder;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrder;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrder;
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND FALLBACK_OF_NOTIFICATION_SEND_ID IS NOT NULL", maxSend);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxException);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_SHIPMENT_STATUS_HIST_ID IS NOT NULL", maxShipment);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipment);
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipment);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?", maxShipment);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipment);
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ") AND AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxPlan);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ? ORDER BY ORDER_RECORD_ID DESC", maxOrder);   // 재판매 의심 보류 기록
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 통합

    @Test
    @DisplayName("부산 재고 주문: 재고 입고 대기 → 출발(확보 전환·원장·출발 수량·도착 기한) → 도착 검수(실물 전환·출고 대기) → 같은 키 200 → 접수 종료 → 분실 정리 → 출발 확정")
    void fullFlow() {
        Paid a = paid(2);
        assertThat(requestStatus(a.requestId())).isEqualTo("WAITING_STOCK");
        assertThat(commitment(a.orderItemId())).containsEntry("STOCK_ID", BSN_STOCK).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED");

        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 5, LocalDate.of(2026, 12, 8)));
        assertThat(t.statusCd()).isEqualTo("PLANNED");
        assertThat(t.roundNo()).isGreaterThanOrEqualTo(1);
        int bsnNormal = normal(BSN_STOCK), bsnAlloc = allocated(BSN_STOCK);

        DispatchResult d = as(() -> transfers.dispatch(t.inboundPlanId(), 4));
        assertThat(d.moved()).hasSize(1).first().satisfies(m -> assertThat(m.qty()).isEqualTo(2));
        assertThat(normal(BSN_STOCK)).isEqualTo(bsnNormal - 4);
        assertThat(allocated(BSN_STOCK)).isEqualTo(bsnAlloc - 2);
        assertThat(d.transfer().shippedQty()).isEqualTo(4);
        assertThat(d.transfer().committedQty()).isEqualTo(2);
        assertThat(d.transfer().arrivalDueAt()).isEqualTo(NOW.plusHours(48));
        assertThat(commitment(a.orderItemId())).containsEntry("STOCK_ID", ICH_STOCK).containsEntry("STOCK_COMMITMENT_STATUS_CD", "WAITING_INBOUND")
                .containsEntry("INBOUND_PLAN_ID", t.inboundPlanId());
        assertThat(jdbc.queryForObject("SELECT CONCAT(RELEASE_REASON_CD, ':', AFTER_STATUS_CD) FROM INV_STOCK_COMMITMENT_EVENT WHERE STOCK_COMMITMENT_ID = ?",
                String.class, d.moved().get(0).fromCommitmentId())).isEqualTo("WAREHOUSE_TRANSFER:CLOSED");
        assertThat(requestStatus(a.requestId())).isEqualTo("WAITING_STOCK");

        String key = UUID.randomUUID().toString();
        int ichNormal = normal(ICH_STOCK), ichAlloc = allocated(ICH_STOCK);
        ArrivalResult r = as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, key));
        assertThat(r.converted()).hasSize(1);
        assertThat(r.shortages()).isEmpty();
        assertThat(normal(ICH_STOCK)).isEqualTo(ichNormal + 3);
        assertThat(allocated(ICH_STOCK)).isEqualTo(ichAlloc + 2);
        assertThat(commitment(a.orderItemId())).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED");
        assertThat(r.transfer()).satisfies(v -> {
            assertThat(v.receivedQty()).isEqualTo(3);
            assertThat(v.committedQty()).isZero();
            assertThat(v.statusCd()).isEqualTo("PARTIALLY_RECEIVED");
        });
        assertThat(requestStatus(a.requestId())).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_REASON_CD FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1",
                String.class, a.requestId())).isEqualTo("STOCK_SECURED");
        assertThat(as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, key)).replayed()).isTrue();
        assertError(() -> as(() -> transfers.arrive(t.inboundPlanId(), 2, 0, key)), ErrorCode.TRANSFER_REQUEST_KEY_REUSED);

        // 접수 종료: 3 < 4라 이동 도착 차이, 정리는 아직 → 분실 1 정리
        var c = as(() -> closeAll(t.inboundPlanId()));
        assertThat(c.transfer().statusCd()).isEqualTo("COMPLETED");
        assertThat(c.transfer().closeReasonCd()).isEqualTo("TRANSFER_SHORTAGE");
        assertThat(c.transfer().settledAt()).isNull();
        var loss = as(() -> transfers.settleLoss(t.inboundPlanId(), "운송사 확인 결과 1장 분실"));
        assertThat(loss.transfer().lostQty()).isEqualTo(1);
        assertThat(loss.transfer().canceledQty()).isEqualTo(1);
        assertThat(loss.ledgerIds()).hasSize(2);
        assertThat(normal(ICH_STOCK)).isEqualTo(ichNormal + 3);   // 이동 입고 +1, 실사 조정 −1
        assertThat(jdbc.queryForObject("SELECT STOCK_EXCEPTION_STATUS_CD FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = ?", String.class,
                loss.stockExceptionId())).isEqualTo("ADJUSTED");
        assertError(() -> as(() -> transfers.settleLoss(t.inboundPlanId(), "다시")), ErrorCode.TRANSFER_STATE_CONFLICT);

        // 출고 대기가 된 요청은 기존 흐름으로 출발 확정
        assertThat(as(() -> work.release(a.requestId())).done()).isTrue();
        ShipmentRow s = as(() -> work.createShipment(List.of(a.requestId())));
        IssuedWaybill w = as(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(a.requestItemId(), 2)), "MEDIUM"));
        as(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(as(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        assertThat(allocated(ICH_STOCK)).isEqualTo(ichAlloc);
    }

    @Test
    @DisplayName("불량으로 끝내 모자람 (이동불량 B): 2장 주문의 2장 이동에 양품 1·불량 1 → 취소 0, 양품 1장은 두고 새 주문이 못 가져간다. 닫기는 거절, 도착을 적은 사람의 확정도 거절 → 주문 담당이 확정하면 1장만 결품·환불, 1장은 출고 대기 → 접수 종료")
    void inspectionShortage() {
        List<String> gap = ledgerGap();
        Paid b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 2, LocalDate.of(2026, 12, 8)));
        long id = t.inboundPlanId();
        as(() -> transfers.dispatch(id, 2));
        int ichNormal = normal(ICH_STOCK), ichAlloc = allocated(ICH_STOCK), ichDefective = defective(ICH_STOCK);
        ArrivalResult r = as(() -> transfers.arrive(id, 1, 1, key()));
        String key = "INSPECT_SHORT:" + id + ":";
        assertThat(r.shortages()).isEmpty();
        assertThat(r.converted()).isEmpty();
        assertThat(r.transfer().inspectionPendingQty()).isEqualTo(1);
        assertThat(r.transfer().shortageQty()).isEqualTo(1);
        assertThat(r.transfer().committedQty()).isEqualTo(2);
        assertThat(refunds(b)).isZero();
        assertThat(requestStatus(b.requestId())).isEqualTo("WAITING_STOCK");
        assertThat(normal(ICH_STOCK)).as("팔 수 있는 정상은 늘지 않는다").isEqualTo(ichNormal);
        assertThat(defective(ICH_STOCK)).isEqualTo(ichDefective + 1);
        assertThat(ledgerGap()).isEqualTo(gap);
        Paid later = paid(1);
        assertThat(commitment(later.orderItemId())).as("두고 있는 양품은 새 주문이 가져가지 못한다").containsEntry("STOCK_ID", BSN_STOCK);
        assertThat(pending(ICH_STOCK)).isEqualTo(1);
        assertThat(queries.shortages(null, null).items()).extracting(x -> ((Number) x.get("INBOUND_PLAN_ID")).longValue()).contains(id);
        assertThat(((List<?>) queries.shortage(id, transfers.previewShortage(id, false), transfers::shipDueDates, null).get("cancels"))).hasSize(1);
        assertError(() -> as(() -> transfers.close(id)), ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED);
        assertError(() -> as(() -> transfers.confirmShortage(id, 1, false, "내가 적고 내가 취소")), ErrorCode.TRANSFER_SHORTAGE_SELF_CONFIRM);

        var f = confirm(id, 1, false, "1장이 불량");
        assertThat(f.shortages()).singleElement().satisfies(s -> {
            assertThat(s.qty()).isEqualTo(1);
            assertThat(s.eventKey()).isEqualTo(key);
        });
        assertThat(f.converted()).singleElement().satisfies(c -> assertThat(c.qty()).isEqualTo(1));
        assertThat(f.transfer().committedQty()).isZero();
        assertThat(f.transfer().shortageQty()).isZero();
        assertThat(normal(ICH_STOCK)).isEqualTo(ichNormal + 1);
        assertThat(allocated(ICH_STOCK)).isEqualTo(ichAlloc + 1);
        assertThat(commitment(b.orderItemId())).containsEntry("STOCK_ID", ICH_STOCK).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED");
        assertShort(b, 1, 1, key);
        assertThat(requestStatus(b.requestId())).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT BEFORE_REMAINING_INSPECTED_NORMAL_QTY FROM INV_STOCK_COMMITMENT_EVENT WHERE EVENT_KEY_VAL = ?", Integer.class, key)).isEqualTo(1);
        assertThat(ledgerGap()).isEqualTo(gap);
        assertSku1StockMatchesCommitments();

        var c = as(() -> transfers.close(id));
        assertThat(c.transfer().closeReasonCd()).isEqualTo("FULL_RECEIPT");
        assertThat(c.transfer().settledAt()).isNotNull();
        assertThat(c.transfer().lostQty()).isZero();
    }

    @Test
    @DisplayName("모두 불량 (이동불량 B): 도착만으로는 취소하지 않는다. 확정하면 확보를 모두 풀고 주문 상품·출고 요청 취소. 고객이 먼저 취소하면 정할 것이 없어진다")
    void inspectionAllDefective() {
        Paid b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 2, LocalDate.of(2026, 12, 8)));
        long id = t.inboundPlanId();
        as(() -> transfers.dispatch(id, 2));
        ArrivalResult r = as(() -> transfers.arrive(id, 0, 2, key()));
        assertThat(r.converted()).isEmpty();
        assertThat(r.transfer().shortageQty()).isEqualTo(2);
        assertThat(refunds(b)).isZero();
        confirm(id, 2, false, "모두 불량");
        assertThat(commitment(b.orderItemId())).isNull();   // 종결 (진행 중 확보 없음)
        assertShort(b, 2, 1, "INSPECT_SHORT:" + id + ":");
        assertThat(requestStatus(b.requestId())).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, b.orderItemId())).isEqualTo("CANCELED");
        assertSku1StockMatchesCommitments();

        Paid d = paid(2);
        long id2 = as(() -> transfers.register(SKU, BSN, ICH, 2, LocalDate.of(2026, 12, 8))).inboundPlanId();
        as(() -> transfers.dispatch(id2, 2));
        as(() -> transfers.arrive(id2, 1, 1, key()));
        int normal = normal(ICH_STOCK);
        cancels.cancelByCustomer(MEMBER, jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, d.orderId()));
        assertThat(normal(ICH_STOCK)).isEqualTo(normal + 1);
        assertThat(pending(ICH_STOCK)).isZero();
        assertThat(transfers.detail(id2).transfer().shortageQty()).isZero();
        assertError(() -> confirm(id2, 0, false, "없음"), ErrorCode.TRANSFER_STATE_CONFLICT);
        as(() -> transfers.close(id2));
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("정책 예시 (재고 정책명세 43조 9항): 주문 둘(2장, 2장)에 4장 출발·3장 도착 → 1장은 검수 대기, 취소 0 (STB-109). 담당자가 취소를 확정해야 뒤 주문의 1장만 결품·환불, 3장은 출고 대기")
    void inspectionShortageOnlyOver() {
        List<String> gap = ledgerGap();
        Paid a = paid(2), b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
        assertThat(as(() -> transfers.dispatch(t.inboundPlanId(), 4)).moved()).hasSize(2);
        int ichAlloc = allocated(ICH_STOCK);
        ArrivalResult r = as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, UUID.randomUUID().toString()));
        assertThat(r.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(a.orderItemId() + ":2");
        assertThat(r.shortages()).isEmpty();
        assertThat(r.transfer().receivedQty()).isEqualTo(3);
        assertThat(r.transfer().inspectionPendingQty()).isEqualTo(1);
        assertThat(pending(ICH_STOCK)).isEqualTo(1);
        assertThat(refunds(b)).isZero();
        assertThat(requestStatus(b.requestId())).isEqualTo("WAITING_STOCK");
        assertThat(ledgerGap()).as("검수 대기가 있어도 원장 합계와 현재고가 맞는다").isEqualTo(gap);
        var pre = transfers.previewShortage(t.inboundPlanId(), false);
        assertThat(pre.heldQty()).isEqualTo(1);
        assertThat(pre.cancelQty()).isEqualTo(1);
        assertThat(pre.cancels()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":1");
        assertError(() -> confirm(t.inboundPlanId(), 2, false, "본 수량이 다름"), ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED);
        var f = confirm(t.inboundPlanId(), 1, false, "나머지 1장은 언제 올지 모름");
        assertThat(f.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":1");
        assertThat(f.shortages()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":1");
        assertThat(f.transfer().inspectionPendingQty()).isZero();
        assertThat(pending(ICH_STOCK)).isZero();
        assertError(() -> confirm(t.inboundPlanId(), 1, false, "두 번"), ErrorCode.TRANSFER_STATE_CONFLICT);
        assertThat(allocated(ICH_STOCK)).isEqualTo(ichAlloc + 3);
        assertThat(requestStatus(a.requestId())).isEqualTo("READY");
        assertThat(requestStatus(b.requestId())).isEqualTo("READY");
        assertShort(b, 1, 1, "INSPECT_SHORT:" + t.inboundPlanId() + ":");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, a.orderId())).isZero();
        var c = as(() -> closeAll(t.inboundPlanId()));
        assertThat(c.transfer().closeReasonCd()).isEqualTo("TRANSFER_SHORTAGE");
        assertThat(c.shortages()).isEmpty();
        assertThat(c.converted()).isEmpty();
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("취소가 생기지 않는 차례 (대기-31 B, STB-104): 앞 1장·뒤 2장에 3장 출발, 2장 먼저 도착 → 뒤 주문 2장, 앞 주문은 기다림, 취소 0 → 1장이 마저 오면 앞 주문")
    void noCancelOrder() {
        Paid a = paid(1), b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 3, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 3));
        String k = UUID.randomUUID().toString();
        ArrivalResult r = as(() -> transfers.arrive(t.inboundPlanId(), 2, 0, k));
        assertThat(r.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":2");
        assertThat(r.shortages()).isEmpty();
        assertThat(requestStatus(a.requestId())).isEqualTo("WAITING_STOCK");
        assertThat(requestStatus(b.requestId())).isEqualTo("READY");
        assertThat(as(() -> transfers.arrive(t.inboundPlanId(), 2, 0, k)).replayed()).isTrue();
        ArrivalResult r2 = as(() -> transfers.arrive(t.inboundPlanId(), 1, 0, UUID.randomUUID().toString()));
        assertThat(r2.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(a.orderItemId() + ":1");
        assertThat(requestStatus(a.requestId())).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID IN (?, ?)", Integer.class, a.orderId(), b.orderId())).isZero();
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("나머지가 끝내 오지 않음 (STB-104): 뒤 주문 2장을 먼저 보낸 뒤 접수를 닫으면 앞 주문 1장만 결품·환불, 분실 1장을 정리해도 뒤 주문은 그대로")
    void restNeverArrives() {
        Paid a = paid(1), b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 3, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 3));
        as(() -> transfers.arrive(t.inboundPlanId(), 2, 0, UUID.randomUUID().toString()));
        var c = as(() -> closeAll(t.inboundPlanId()));
        assertThat(c.shortages()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(a.orderItemId() + ":1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, a.orderId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, b.orderId())).isZero();
        as(() -> transfers.settleLoss(t.inboundPlanId(), "운송 중 1장이 사라짐"));
        assertThat(requestStatus(b.requestId())).isEqualTo("READY");
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("앞 주문이 기한을 넘기게 되면 미루지 않는다 (대기-31 B 단서): 기한이 도착 확인 기한보다 이른 앞 주문 1장을 먼저 보내고 뒤 주문은 취소하지 않고 1장을 검수 대기로 (STB-109) → 1장이 마저 오면 뒤 주문도 2장")
    void urgentOrderIsNotDelayed() {
        List<String> gap = ledgerGap();
        Paid a = paid(1), b = paid(2);
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET LEGAL_SHIP_DUE_DT = '2026-12-07' WHERE SHIPMENT_REQUEST_ID = ?", a.requestId());
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 3, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 3));
        ArrivalResult r = as(() -> transfers.arrive(t.inboundPlanId(), 2, 0, UUID.randomUUID().toString()));
        assertThat(r.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(a.orderItemId() + ":1");
        assertThat(r.shortages()).isEmpty();
        assertThat(pending(ICH_STOCK)).isEqualTo(1);
        ArrivalResult r2 = as(() -> transfers.arrive(t.inboundPlanId(), 1, 0, UUID.randomUUID().toString()));
        assertThat(r2.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":2");
        assertThat(pending(ICH_STOCK)).isZero();
        assertThat(refunds(a) + refunds(b)).isZero();
        assertThat(ledgerGap()).isEqualTo(gap);
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("검수 대기로 둔 채 접수 종료 (STB-109): 정상으로 돌려 주문에 나누고 모자란 1장만 결품. 미리 보기와 같다. 분실 정리 뒤에도 원장과 현재고가 맞는다")
    void closeWithHold() {
        List<String> gap = ledgerGap();
        Paid a = paid(2), b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 4));
        as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, UUID.randomUUID().toString()));
        assertThat(transfers.previewShortage(t.inboundPlanId(), true).cancelQty()).isEqualTo(1);
        assertError(() -> as(() -> transfers.close(t.inboundPlanId())), ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED);
        assertThat(refunds(b)).isZero();
        var c = as(() -> closeAll(t.inboundPlanId()));
        assertThat(c.converted()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":1");
        assertThat(c.shortages()).extracting(x -> x.orderItemId() + ":" + x.qty()).containsExactly(b.orderItemId() + ":1");
        assertThat(pending(ICH_STOCK)).isZero();
        assertThat(refunds(a)).isZero();
        assertThat(refunds(b)).isEqualTo(1);
        as(() -> transfers.settleLoss(t.inboundPlanId(), "1장이 사라짐"));
        assertThat(ledgerGap()).isEqualTo(gap);
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("고르기 전에 뒤 주문을 고객이 취소 (STB-109): 고를 것이 없어지고 1장은 팔 수 있는 정상으로. 확정과 취소가 겹쳐도 환불은 한 번, 교착 없음")
    void customerCancelReleasesHold() throws Exception {
        List<String> gap = ledgerGap();
        for (int turn = 0; turn < 4; turn++) {
            emptyIch();
            gap = ledgerGap();
            Paid a = paid(2), b = paid(2);
            String bNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, b.orderId());
            TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
            long id = t.inboundPlanId();
            as(() -> transfers.dispatch(id, 4));
            as(() -> transfers.arrive(id, 3, 0, key()));
            assertThat(pending(ICH_STOCK)).isEqualTo(1);
            int normal = normal(ICH_STOCK);
            if (turn == 0) {
                cancels.cancelByCustomer(MEMBER, bNo);
                assertThat(normal(ICH_STOCK)).isEqualTo(normal + 1);
                assertError(() -> confirm(id, 0, false, "없음"), ErrorCode.TRANSFER_STATE_CONFLICT);
            } else {
                List<String> o = run2(() -> outcome(() -> confirm(id, 1, false, "취소")), () -> outcome(() -> cancels.cancelByCustomer(MEMBER, bNo)));
                assertThat(o).allMatch(x -> x.equals("OK") || x.endsWith("CONFLICT") || x.endsWith("UNCONFIRMED") || x.startsWith("ORDER_")).contains("OK");
            }
            assertThat(pending(ICH_STOCK)).isZero();
            assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(PAYMENT_REFUND_AMT), 0) <= (SELECT SUM(APPROVED_AMT) FROM PAY_PAYMENT WHERE ORDER_ID = ?) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Boolean.class, b.orderId(), b.orderId())).isTrue();
            as(() -> closeAll(id));
            assertThat(requestStatus(a.requestId())).isEqualTo("READY");
            assertThat(refunds(a)).isZero();
            assertThat(ledgerGap()).isEqualTo(gap);
            assertSku1StockMatchesCommitments();
        }
    }

    @Test
    @DisplayName("검수 대기가 있을 때 도착 정정 (STB-109): 3장을 2장으로 고치면 검수 대기가 0, 다시 3장이면 1. 불량으로 고치면 그 1장은 끝내 모자란 채 취소를 기다린다")
    void correctArrivalWithHold() {
        List<String> gap = ledgerGap();
        Paid a = paid(2), b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
        long id = t.inboundPlanId();
        as(() -> transfers.dispatch(id, 4));
        ArrivalResult r = as(() -> transfers.arrive(id, 3, 0, key()));
        var c1 = as(() -> transfers.correctArrival(id, r.ledgerId(), 2, 0, "다시 세니 2장"));
        assertThat(c1.normalDelta()).isEqualTo(-1);
        assertThat(c1.transfer().inspectionPendingQty()).isZero();
        assertThat(pending(ICH_STOCK)).isZero();
        assertError(() -> as(() -> transfers.correctArrival(id, c1.repostLedgerId(), 1, 0, "1장")), ErrorCode.STOCK_NOT_ENOUGH);   // 앞 주문에 이미 2장
        var c2 = as(() -> transfers.correctArrival(id, c1.repostLedgerId(), 3, 0, "역시 3장"));
        assertThat(c2.transfer().inspectionPendingQty()).isEqualTo(1);
        assertThat(pending(ICH_STOCK)).isEqualTo(1);
        var c3 = as(() -> transfers.correctArrival(id, c2.repostLedgerId(), 2, 1, "1장은 불량"));   // 끝내 1장이 모자란다. 취소는 하지 않는다
        assertThat(c3.transfer().inspectionPendingQty()).isZero();
        assertThat(c3.transfer().shortageQty()).isEqualTo(1);
        assertThat(refunds(a) + refunds(b)).isZero();
        assertThat(ledgerGap()).isEqualTo(gap);
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("동시성 (STB-109): 취소 확정과 나머지 1장의 도착이 겹치면 하나만 이긴다. 확정이 먼저면 취소 1장, 도착이 먼저면 취소 0. 어느 쪽이든 확보와 재고, 원장이 맞는다")
    void confirmMeetsArrival() throws Exception {
        List<String> gap = ledgerGap();
        for (int turn = 0; turn < 4; turn++) {
            emptyIch();
            gap = ledgerGap();
            Paid a = paid(2), b = paid(2);
            TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
            as(() -> transfers.dispatch(t.inboundPlanId(), 4));
            as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, key()));
            List<String> o = run2(() -> outcome(() -> confirm(t.inboundPlanId(), 1, false, "취소")),
                    () -> outcome(() -> as(() -> transfers.arrive(t.inboundPlanId(), 1, 0, key()))));
            assertThat(o.get(1)).isEqualTo("OK");
            assertThat(o.get(0)).isIn("OK", "TRANSFER_STATE_CONFLICT", "TRANSFER_SHORTAGE_UNCONFIRMED");
            assertThat(refunds(b)).isEqualTo(o.get(0).equals("OK") ? 1 : 0);
            assertThat(refunds(a)).isZero();
            assertThat(pending(ICH_STOCK)).isZero();
            as(() -> closeAll(t.inboundPlanId()));
            assertThat(requestStatus(b.requestId())).isEqualTo("READY");
            assertThat(ledgerGap()).isEqualTo(gap);
            assertSku1StockMatchesCommitments();
        }
    }

    @Test
    @DisplayName("양품이 남은 채 접수 종료: 2장 주문이 1장만 받고 기다리다 닫히면 1장은 출고 대기, 1장만 결품")
    void closeConvertsLeftGood() {
        Paid b = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 4));
        ArrivalResult r = as(() -> transfers.arrive(t.inboundPlanId(), 1, 0, UUID.randomUUID().toString()));   // 더 올 3장 ≥ 기다리는 2장
        assertThat(r.converted()).isEmpty();
        assertThat(r.shortages()).isEmpty();
        assertThat(requestStatus(b.requestId())).isEqualTo("WAITING_STOCK");
        var c = as(() -> closeAll(t.inboundPlanId()));
        assertThat(c.converted()).singleElement().satisfies(x -> assertThat(x.qty()).isEqualTo(1));
        assertThat(c.shortages()).singleElement().satisfies(x -> assertThat(x.qty()).isEqualTo(1));
        assertThat(c.transfer().committedQty()).isZero();
        assertThat(requestStatus(b.requestId())).isEqualTo("READY");
        assertShort(b, 1, 1, "INSPECT_SHORT:" + t.inboundPlanId() + ":");
        assertSku1StockMatchesCommitments();
    }

    /** 결품이 출고 요청 상품·주문 상품·환불 요청에 같은 수량과 키로 남았는지. 환불 금액 = 주문 상품 결제 금액 × 결품 ÷ 주문 수량 (전량이면 전부, 배송비는 빼고 봄) */
    private void assertShort(Paid b, int qty, int refunds, String key) {
        assertThat(jdbc.queryForMap("SELECT OUT_OF_STOCK_QTY, LAST_OUT_OF_STOCK_REASON_CD FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", b.requestItemId()))
                .containsEntry("OUT_OF_STOCK_QTY", qty).containsEntry("LAST_OUT_OF_STOCK_REASON_CD", "INSPECTION_SHORTAGE");
        assertThat(jdbc.queryForMap("SELECT CANCELED_QTY, SUPPLY_DIFFICULTY_REASON_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", b.orderItemId()))
                .containsEntry("CANCELED_QTY", qty).containsEntry("SUPPLY_DIFFICULTY_REASON_CD", "QUALITY_ISSUE");
        List<Map<String, Object>> rr = jdbc.queryForList("SELECT OUT_OF_STOCK_PROCESS_KEY_VAL, REFUND_TOTAL_AMT FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", b.orderId());
        assertThat(rr).hasSize(refunds);
        assertThat(rr.get(0)).containsEntry("OUT_OF_STOCK_PROCESS_KEY_VAL", key);
        Map<String, Object> i = jdbc.queryForMap("SELECT i.ITEM_PAYMENT_AMT, d.ORDER_QTY FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ITEM_ID = ?", b.orderItemId());
        long expected = ((Number) i.get("ITEM_PAYMENT_AMT")).longValue() * qty / ((Number) i.get("ORDER_QTY")).longValue();
        assertThat(((Number) rr.get(0).get("REFUND_TOTAL_AMT")).longValue()).isGreaterThanOrEqualTo(expected).isLessThanOrEqualTo(expected + 3000);
    }

    @Test
    @DisplayName("출고 센터에서 나가는 이동은 주문에 잡힌 재고를 가져가지 않는다 (재고 정책명세 43조 4항): 확보 그대로, 판매 가능 수량까지만 출발")
    void fulfillmentCenterKeepsOrders() {
        int before = jdbc.queryForObject("SELECT NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, ICH_STOCK);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + ?, SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", 30, ICH_STOCK);   // 이천에서 확보되게
        Paid a = paid(2);
        assertThat(commitment(a.orderItemId())).containsEntry("STOCK_ID", ICH_STOCK);
        assertThat(requestStatus(a.requestId())).isEqualTo("READY");
        int free = before + 30 - 2, alloc = allocated(ICH_STOCK);
        TransferView t = as(() -> transfers.register(SKU, ICH, BSN, free + 2, LocalDate.of(2026, 12, 9)));
        assertError(() -> as(() -> transfers.dispatch(t.inboundPlanId(), free + 1)), ErrorCode.STOCK_NOT_ENOUGH);
        DispatchResult d = as(() -> transfers.dispatch(t.inboundPlanId(), free));
        assertThat(d.moved()).isEmpty();
        assertThat(d.transfer().committedQty()).isZero();
        assertThat(allocated(ICH_STOCK)).isEqualTo(alloc);
        assertThat(commitment(a.orderItemId())).containsEntry("STOCK_ID", ICH_STOCK).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED");
        assertThat(requestStatus(a.requestId())).isEqualTo("READY");
        assertThat(as(() -> work.release(a.requestId())).done()).isTrue();
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("거부와 등록 취소: 중복 등록 409, 출발 수량 > 판매 가능 409, 출발 뒤 수정 409, 입고 > 출발 409, 키 없음 400, 출발 전 접수 종료 = 입고 계획 철회·정리")
    void rejections() {
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 30, LocalDate.of(2026, 12, 8)));
        assertError(() -> as(() -> transfers.register(SKU, BSN, ICH, 3, LocalDate.of(2026, 12, 8))), ErrorCode.TRANSFER_DUPLICATE);
        assertError(() -> as(() -> transfers.register(SKU, BSN, BSN, 3, LocalDate.of(2026, 12, 8))), ErrorCode.TRANSFER_INPUT_INVALID);
        assertError(() -> as(() -> transfers.edit(t.inboundPlanId(), 30, LocalDate.of(2026, 12, 10), null, t.rowVer())), ErrorCode.TRANSFER_INPUT_INVALID);
        TransferView e = as(() -> transfers.edit(t.inboundPlanId(), 25, LocalDate.of(2026, 12, 10), "CARGO_SHIPMENT_DELAY", t.rowVer()));
        assertThat(e.plannedQty()).isEqualTo(25);
        assertError(() -> as(() -> transfers.edit(t.inboundPlanId(), 20, LocalDate.of(2026, 12, 10), "CARGO_SHIPMENT_DELAY", t.rowVer())), ErrorCode.ROW_VERSION_CONFLICT);
        assertError(() -> as(() -> transfers.dispatch(t.inboundPlanId(), 21)), ErrorCode.STOCK_NOT_ENOUGH);   // 부산 판매 가능 20
        assertThat(normal(BSN_STOCK)).isEqualTo(20);
        as(() -> transfers.dispatch(t.inboundPlanId(), 5));
        assertError(() -> as(() -> transfers.dispatch(t.inboundPlanId(), 5)), ErrorCode.TRANSFER_STATE_CONFLICT);
        assertError(() -> as(() -> transfers.edit(t.inboundPlanId(), 25, LocalDate.of(2026, 12, 10), "CARGO_SHIPMENT_DELAY", e.rowVer() + 1)), ErrorCode.TRANSFER_STATE_CONFLICT);
        assertError(() -> as(() -> transfers.arrive(t.inboundPlanId(), 6, 0, UUID.randomUUID().toString())), ErrorCode.TRANSFER_QTY_EXCEEDED);
        assertError(() -> as(() -> transfers.arrive(t.inboundPlanId(), 1, 0, null)), ErrorCode.TRANSFER_REQUEST_KEY_REQUIRED);
        assertError(() -> ActorContext.callAs(Actor.member(MEMBER), () -> closeAll(t.inboundPlanId())), ErrorCode.ADMIN_ACTOR_REQUIRED);

        TransferView u = as(() -> transfers.register(SKU, ICH, BSN, 4, LocalDate.of(2026, 12, 9)));
        var c = as(() -> closeAll(u.inboundPlanId()));
        assertThat(c.transfer().statusCd()).isEqualTo("CANCELED");
        assertThat(c.transfer().closeReasonCd()).isEqualTo("PLAN_REVOKED");
        assertThat(c.transfer().canceledQty()).isEqualTo(4);
        assertThat(c.transfer().settledAt()).isNotNull();
    }

    @Test
    @DisplayName("도착 수량 정정 (IM-895 A): 원장 되돌림·재기록, 현재고·입고 누계 함께. 출발 넘김 409, 접수 종료 뒤 정정으로 입고 = 출발이면 정리까지(FULL_RECEIPT), 정리 뒤는 409")
    void correctArrival() {
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 5, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 4));
        long id = t.inboundPlanId();
        ArrivalResult r = as(() -> transfers.arrive(id, 3, 0, UUID.randomUUID().toString()));
        int ichBefore = normal(t.toStockId());
        assertError(() -> as(() -> transfers.correctArrival(id, r.ledgerId(), 5, 0, "다시 셈")), ErrorCode.TRANSFER_QTY_EXCEEDED);   // 5 > 출발 4
        assertError(() -> as(() -> transfers.correctArrival(id, r.ledgerId(), 3, 0, "다시 셈")), ErrorCode.TRANSFER_INPUT_INVALID);  // 바뀐 것 없음
        var c1 = as(() -> transfers.correctArrival(id, r.ledgerId(), 2, 1, "검수표 다시 봄: 1장은 불량"));
        assertThat(c1.normalDelta()).isEqualTo(-1);
        assertThat(c1.defectiveDelta()).isEqualTo(1);
        assertThat(c1.transfer().receivedQty()).isEqualTo(3);
        assertThat(c1.transfer().inspectedNormalQty()).isEqualTo(2);
        assertThat(c1.transfer().inspectedDefectiveQty()).isEqualTo(1);
        assertThat(normal(t.toStockId())).isEqualTo(ichBefore - 1);
        // 같은 원장은 한 번만: 다음 정정은 재기록 행을 고친다
        assertError(() -> as(() -> transfers.correctArrival(id, r.ledgerId(), 3, 0, "x")), ErrorCode.TRANSFER_INPUT_INVALID);
        var close = as(() -> closeAll(id));
        assertThat(close.transfer().closeReasonCd()).isEqualTo("TRANSFER_SHORTAGE");
        assertThat(close.transfer().settledAt()).isNull();
        var c2 = as(() -> transfers.correctArrival(id, c1.repostLedgerId(), 3, 1, "한 장 더 찾음"));
        assertThat(c2.transfer().receivedQty()).isEqualTo(4);
        assertThat(c2.transfer().closeReasonCd()).isEqualTo("FULL_RECEIPT");
        assertThat(c2.transfer().lostQty()).isEqualTo(0);
        assertThat(c2.transfer().settledAt()).isNotNull();
        assertError(() -> as(() -> transfers.correctArrival(id, c2.repostLedgerId(), 2, 1, "x")), ErrorCode.TRANSFER_STATE_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT SUM(NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE INBOUND_PLAN_ID = ? AND STOCK_ID = ?", Integer.class, id, t.toStockId()))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("동시성 (STB-50): 도착 정정은 기다리는 주문을 먼저 잠근다. 주문이 잠겨 있으면 이동 행을 잡지 않고 기다렸다가 끝낸다")
    void correctArrivalLocksWaitingOrderFirst() throws Exception {
        Paid a = paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 5, LocalDate.of(2026, 12, 8)));
        long id = t.inboundPlanId();
        as(() -> transfers.dispatch(id, 5));
        ArrivalResult r = as(() -> transfers.arrive(id, 1, 0, key()));
        assertThat(commitment(a.orderItemId())).containsEntry("STOCK_COMMITMENT_STATUS_CD", "WAITING_INBOUND").containsEntry("INBOUND_PLAN_ID", id);
        ExecutorService ex = Executors.newSingleThreadExecutor();
        try (var c = jdbc.getDataSource().getConnection(); var st = c.createStatement()) {
            c.setAutoCommit(false);
            try {
                st.executeQuery("SELECT o.ORDER_ID FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE i.ORDER_ITEM_ID = " + a.orderItemId() + " FOR UPDATE OF o").next();
                var f = ex.submit(() -> as(() -> transfers.correctArrival(id, r.ledgerId(), 2, 0, "한 장 더 찾음")));
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> f.get(3, java.util.concurrent.TimeUnit.SECONDS))
                        .as("주문을 잡은 처리가 끝나기를 기다린다").isInstanceOf(java.util.concurrent.TimeoutException.class);
                // 기다리는 동안 이동 행은 비어 있어야 취소가 이어서 잡을 수 있다
                assertThat(st.executeQuery("SELECT INBOUND_PLAN_ID FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = " + id + " FOR UPDATE NOWAIT").next()).isTrue();
                c.rollback();
                assertThat(f.get(20, java.util.concurrent.TimeUnit.SECONDS).transfer().receivedQty()).isEqualTo(2);
            } finally {
                c.rollback();
                c.setAutoCommit(true);
            }
        } finally {
            ex.shutdownNow();
        }
        assertSku1StockMatchesCommitments();
    }

    // ---------------------------------------------------------------- 조회 (관리자 06)

    @Test
    @DisplayName("조회(IM-589 A): 이동 중 수량은 출발 − 도착(분실 정리 전 NULL이어도), 기한 지남·분실 정리 대기 조건, 범위, 걸린 주문번호, 정리 뒤 원장 4행")
    void queries() {
        Paid a = paid(2);
        long base = inTransit(ICH_STOCK);   // 테스트 데이터의 정리 전 이동
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 5, LocalDate.of(2026, 12, 8)));
        long id = t.inboundPlanId();
        assertThat(inTransit(ICH_STOCK)).isEqualTo(base);
        as(() -> transfers.dispatch(id, 4));
        assertThat(inTransit(ICH_STOCK)).isEqualTo(base + 4);
        assertThat(openTransfer(id)).containsEntry("IN_TRANSIT_QTY", 4L);
        as(() -> transfers.arrive(id, 3, 0, key()));
        assertThat(inTransit(ICH_STOCK)).isEqualTo(base + 1);

        Map<String, Object> row = find(search(null, null, false, false), ALL, id);
        assertThat(row).containsEntry("FROM_WAREHOUSE_ID", BSN).containsEntry("TO_WAREHOUSE_ID", ICH).containsEntry("IN_TRANSIT_QTY", 1L).containsEntry("OVERDUE_YN", "N");
        assertThat(row.get("STYLE_NM")).isNotNull();
        assertThat(find(search("PARTIALLY_RECEIVED", (String) row.get("SKU_NO"), false, false), List.of(ICH), id)).isNotNull();
        assertThat(find(search("PLANNED", null, false, false), ALL, id)).isNull();
        assertThat(find(search(null, "NO-SUCH-SKU", false, false), ALL, id)).isNull();
        assertThat(find(search(null, null, true, false), ALL, id)).isNull();
        assertThat(queries.transfers(search(null, null, false, false), 1, 50, List.of()).totalCnt()).isZero();
        assertThat(queries.transfers(search(null, null, false, false), 1, 50, List.of(99L)).totalCnt()).isZero();
        jdbc.update("UPDATE INV_INBOUND_PLAN SET TRANSFER_ARRIVAL_DUE_AT = ? WHERE INBOUND_PLAN_ID = ?", NOW.minusHours(1), id);
        assertThat(find(search(null, null, true, false), ALL, id)).containsEntry("OVERDUE_YN", "Y");

        var d = queries.transfer(id);
        assertThat(d.commitments()).hasSize(1).first().satisfies(c -> {
            assertThat(c.get("ORDER_NO")).isEqualTo(jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, a.orderId()));
            assertThat(c.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("ALLOCATED");   // 실물 전환 뒤에도 이력으로 찾는다
        });
        assertThat(d.transfer().get("SHIPPED_AT")).isNotNull();

        as(() -> closeAll(id));
        assertThat(find(search(null, null, false, true), ALL, id)).containsEntry("LOSS_PENDING_YN", "Y");
        assertThat(inTransit(ICH_STOCK)).isEqualTo(base + 1);   // 접수를 닫아도 정리 전이면 이동 중 (IC-484 A)
        as(() -> transfers.settleLoss(id, "찾지 못함"));
        assertThat(find(search(null, null, false, true), ALL, id)).isNull();
        assertThat(inTransit(ICH_STOCK)).isEqualTo(base);
        assertThat(queries.transfer(id).ledgers().stream().map(l -> (String) l.get("STOCK_LEDGER_REASON_CD")).toList())
                .containsExactly("TRANSFER_OUT", "TRANSFER_IN", "TRANSFER_IN", "STOCKTAKE_ADJUSTMENT");
        assertError(() -> queries.transfers(search("DONE", null, false, false), 1, 50, ALL), ErrorCode.STOCK_QUERY_INVALID);
        assertError(() -> queries.transfers(search(null, null, false, false), 0, 50, ALL), ErrorCode.STOCK_QUERY_INVALID);
        assertError(() -> queries.transfer(999_999), ErrorCode.TRANSFER_NOT_FOUND);
    }

    static final List<Long> ALL = List.of(-1L);

    private static TransferSearch search(String status, String skuNo, boolean overdue, boolean lossPending) {
        return new TransferSearch(status, null, null, null, null, null, skuNo, overdue, lossPending);
    }

    private Map<String, Object> find(TransferSearch s, List<Long> scopes, long id) {
        return queries.transfers(s, 1, 200, scopes).items().stream().filter(r -> ((Number) r.get("INBOUND_PLAN_ID")).longValue() == id).findFirst().orElse(null);
    }

    private long inTransit(long stockId) {
        return ((Number) stockQueries.stock(stockId).get("TRANSFER_IN_TRANSIT_QTY")).longValue();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> openTransfer(long id) {
        var list = (List<Map<String, Object>>) stockQueries.detail(stockQueries.stock(ICH_STOCK), ALL).get("transfers");
        return list.stream().filter(r -> ((Number) r.get("INBOUND_PLAN_ID")).longValue() == id).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성 ① 같은 이동에 도착 검수 두 건(각 3장, 출발 4): 입고 예정 잠금으로 차례로, 하나만 받고 다른 하나는 409")
    void concurrentArrivals() throws Exception {
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 4, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 4));
        List<String> out = run2(() -> outcome(() -> as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, UUID.randomUUID().toString()))),
                () -> outcome(() -> as(() -> transfers.arrive(t.inboundPlanId(), 3, 0, UUID.randomUUID().toString()))));
        assertThat(out).containsExactlyInAnyOrder("OK", "TRANSFER_QTY_EXCEEDED");
        assertThat(transfers.detail(t.inboundPlanId()).transfer().receivedQty()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE INBOUND_PLAN_ID = ?", Integer.class, t.inboundPlanId())).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성 (STB-104): 나눠 도착한 2장을 나누는 동안 뒤 주문이 취소되거나 다른 고객이 같은 상품을 사도, 교착 없이 끝나고 확보 합계가 재고·입고 예정과 맞고 환불은 한 번")
    void partialArrivalVersusCancelAndNewOrder() throws Exception {
        for (int turn = 0; turn < 3; turn++) {
            emptyIch();
            Paid a = paid(1), b = paid(2);
            String bNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, b.orderId());
            TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 3, LocalDate.of(2026, 12, 8)));
            as(() -> transfers.dispatch(t.inboundPlanId(), 3));
            Runnable arrive = () -> as(() -> transfers.arrive(t.inboundPlanId(), 2, 0, UUID.randomUUID().toString()));
            Runnable other = turn < 2 ? () -> cancels.cancelByCustomer(MEMBER, bNo) : this::intruderOrder;
            assertThat(run2(() -> outcome(arrive), () -> outcome(other))).startsWith("OK").allMatch(r -> r.equals("OK") || r.equals("OUT_OF_STOCK"));
            assertSku1StockMatchesCommitments();
            assertThat(jdbc.queryForObject("SELECT p.COMMITTED_QTY - (SELECT COALESCE(SUM(c.REMAINING_COMMITTED_QTY), 0) FROM INV_STOCK_COMMITMENT c WHERE c.INBOUND_PLAN_ID = p.INBOUND_PLAN_ID"
                    + " AND c.STOCK_COMMITMENT_STATUS_CD = 'WAITING_INBOUND') FROM INV_INBOUND_PLAN p WHERE p.INBOUND_PLAN_ID = ?", Integer.class, t.inboundPlanId())).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, a.orderId())).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, b.orderId())).isEqualTo(turn < 2 ? 1 : 0);
            as(() -> transfers.arrive(t.inboundPlanId(), 1, 0, UUID.randomUUID().toString()));
            as(() -> closeAll(t.inboundPlanId()));
            assertThat(requestStatus(a.requestId())).isEqualTo("READY");
            assertSku1StockMatchesCommitments();
        }
    }

    @Test
    @DisplayName("동시성 ② 같은 이동의 출발 두 건: 한 번만 출발, 확보 전환·원장 1번 (결제 대기 확보는 넘기지 않아(IM-292 A) 결제 만료와 겹치는 경로 대신)")
    void concurrentDispatch() throws Exception {
        Paid a = paid(1);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 3, LocalDate.of(2026, 12, 8)));
        int bsnNormal = normal(BSN_STOCK);
        List<String> out = run2(() -> outcome(() -> as(() -> transfers.dispatch(t.inboundPlanId(), 3))),
                () -> outcome(() -> as(() -> transfers.dispatch(t.inboundPlanId(), 3))));
        assertThat(out).containsExactlyInAnyOrder("OK", "TRANSFER_STATE_CONFLICT");
        assertThat(normal(BSN_STOCK)).isEqualTo(bsnNormal - 3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ? AND STOCK_COMMITMENT_STATUS_CD = 'WAITING_INBOUND'",
                Integer.class, a.orderItemId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE TRANSFER_INBOUND_PLAN_ID = ?", Integer.class, t.inboundPlanId())).isEqualTo(1);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 재고 권한 없는 MD 403, 부산 담당의 도착 검수 403, 부산 담당 등록 201·출발 200, 이천 담당 도착 201 → 같은 키 200")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String body = "{\"skuId\": 1, \"fromWarehouseId\": 2, \"toWarehouseId\": 1, \"plannedQty\": 3, \"plannedDt\": \"2026-12-08\"}";
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(post("/api/admin/stock-transfers")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = login("wh.bsn", 22);
        MvcResult reg = mvc.perform(bsn.with(post("/api/admin/stock-transfers")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        long id = Long.parseLong(reg.getResponse().getContentAsString().replaceAll(".*\"inboundPlanId\":(\\d+).*", "$1"));
        mvc.perform(bsn.with(post("/api/admin/stock-transfers/" + id + "/dispatch")).contentType(MediaType.APPLICATION_JSON).content("{\"shippedQty\": 3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.transfer.shippedQty").value(3));
        String key = UUID.randomUUID().toString();
        String arrival = "{\"goodQty\": 3, \"defectiveQty\": 0}";
        mvc.perform(bsn.with(post("/api/admin/stock-transfers/" + id + "/arrivals")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(arrival))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = login("wh.ich", 21);
        mvc.perform(ich.with(post("/api/admin/stock-transfers/" + id + "/arrivals")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(arrival))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.transfer.receivedQty").value(3));
        mvc.perform(ich.with(post("/api/admin/stock-transfers/" + id + "/arrivals")).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(arrival))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        // 주문 취소 확정은 주문 권한이라 물류는 못 한다. 고객 응대를 겸하는 md.kim은 권한이 있지만 정할 것이 없다 (이동불량 B)
        for (Login l : List.of(ich, bsn))
            mvc.perform(l.with(post("/api/admin/orders/transfer-shortages/" + id + "/confirm")).contentType(MediaType.APPLICATION_JSON).content("{\"cancelQty\": 0, \"reason\": \"x\"}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(kim.with(post("/api/admin/orders/transfer-shortages/" + id + "/confirm")).contentType(MediaType.APPLICATION_JSON).content("{\"cancelQty\": 0, \"reason\": \"x\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSFER_STATE_CONFLICT"));
        mvc.perform(kim.with(get("/api/admin/orders/transfer-shortages"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));
        // 주문 조회 권한(최고 관리자 겸)으로 목록과 홈 할 일이 열린다
        assertThat(home.todo(1).counts()).containsEntry("TRANSFER_SHORTAGE", 0L);
        assertThat(transfers.confirmBlockedReason(id, 21)).isNotNull();
        assertThat(transfers.confirmBlockedReason(id, 1)).isNull();
        // 끝난 작업만 1행씩: 403·400과 같은 키의 재전송은 남지 않는다
        assertThat(works()).containsExactly("창고 이동 등록:INV_INBOUND_PLAN", "창고 이동 출발:INV_INBOUND_PLAN", "창고 이동 도착 검수:INV_INBOUND_PLAN");
    }

    // ---------------------------------------------------------------- 도우미

    record Paid(long orderId, long orderItemId, long requestId, long requestItemId) {}

    /** 회원 1이 코트 블랙 M을 qty벌 사서 결제하고 계약 서면을 교부한다 (부산 재고로 확보 → 재고 입고 대기) */
    private Paid paid(int qty) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(SKU, qty));
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(ntfSender, jdbc, cipher, orderId);
        long item = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, orderId);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        return new Paid(orderId, item, req, reqItem);
    }

    private Map<String, Object> commitment(long orderItemId) {
        List<Map<String, Object>> r = jdbc.queryForList("SELECT STOCK_ID, STOCK_COMMITMENT_STATUS_CD, INBOUND_PLAN_ID FROM INV_STOCK_COMMITMENT"
                + " WHERE ORDER_ITEM_ID = ? AND STOCK_COMMITMENT_STATUS_CD <> 'CLOSED'", orderItemId);
        if (r.isEmpty()) return null;
        Map<String, Object> m = new HashMap<>(r.get(0));
        m.put("STOCK_ID", ((Number) m.get("STOCK_ID")).longValue());
        if (m.get("INBOUND_PLAN_ID") != null) m.put("INBOUND_PLAN_ID", ((Number) m.get("INBOUND_PLAN_ID")).longValue());
        return m;
    }

    private String requestStatus(long id) {
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, id);
    }

    private int normal(long id) { return qty("NORMAL_QTY", id); }
    private int allocated(long id) { return qty("ALLOCATED_QTY", id); }
    private int defective(long id) { return qty("DEFECTIVE_QTY", id); }

    private int qty(String col, long id) {
        return jdbc.queryForObject("SELECT " + col + " FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, id);
    }

    private <T> T as(Callable<T> c) {
        return ActorContext.callAs(WORKER, () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private static <T> List<T> run2(Callable<T> a, Callable<T> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<T> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<T> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            return List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    private static void assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** 이 시험이 남긴 작업 로그: 작업:대상 테이블 (SY-7 A, STB-85) */
    private List<String> works() {
        return jdbc.queryForList("SELECT CONCAT(REFERENCE_JSON ->> '$.\"작업\"', ':', TARGET_TABLE_NM) FROM SYS_ADMIN_ACTION_LOG"
                + " WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    // ---------------------------------------------------------------- 회원 → 재고 잠금 순서 (구현 IM-970 B~IM-971 A, 3번 세션)

    /** 같은 회원이 코트 블랙 M(SKU 1) 1벌을 새로 주문한다 (금액은 서버 미리 보기). 주문번호 */
    private String intruderOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1));
        long amt = orders.quote(MEMBER, SalesChannel.APP, new com.shop.order.service.OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        return orders.create(MEMBER, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amt, ad, "TERMS-2026-11")).orderNo();
    }

    /** SKU 1 현재고마다 예약·할당 = 진행 중 확보 합계 */
    /** 현재고 − 원장 합계 (정상:검수 대기:불량). 테스트 데이터의 차이는 그대로 두고, 처리 앞뒤가 같은지 본다 */
    private List<String> ledgerGap() {
        return jdbc.queryForList("SELECT CONCAT_WS(':', s.STOCK_ID, s.NORMAL_QTY - COALESCE(SUM(l.NORMAL_DELTA_QTY), 0), s.INSPECTION_PENDING_QTY - COALESCE(SUM(l.INSPECTION_PENDING_DELTA_QTY), 0),"
                + " s.DEFECTIVE_QTY - COALESCE(SUM(l.DEFECTIVE_DELTA_QTY), 0)) FROM INV_STOCK s LEFT JOIN INV_STOCK_LEDGER l ON l.STOCK_ID = s.STOCK_ID WHERE s.SKU_ID = 1"
                + " GROUP BY s.STOCK_ID, s.NORMAL_QTY, s.INSPECTION_PENDING_QTY, s.DEFECTIVE_QTY ORDER BY s.STOCK_ID", String.class);
    }

    /** 주문 담당이 취소를 확정한 뒤(있으면) 물류가 접수를 닫는다. 두 결과를 합쳐 돌려준다 */
    private StockTransferService.CloseResult closeAll(long id) {
        List<StockTransferService.Converted> converted = new java.util.ArrayList<>();
        List<StockTransferService.Short> shortages = new java.util.ArrayList<>();
        int cancel = transfers.detail(id).transfer().shippedQty() == 0 ? 0 : transfers.previewShortage(id, true).cancelQty();
        if (cancel > 0) {
            var f = confirm(id, cancel, true, "더 오지 않음");
            converted.addAll(f.converted());
            shortages.addAll(f.shortages());
        }
        var c = transfers.close(id);
        converted.addAll(c.converted());
        return new StockTransferService.CloseResult(c.transfer(), converted, shortages);
    }

    /** 주문 담당(도착을 적은 사람이 아님)의 취소 확정 */
    private StockTransferService.ShortageResult confirm(long id, int cancelQty, boolean closing, String reason) {
        return ActorContext.callAs(Actor.admin(1), () -> transfers.confirmShortage(id, cancelQty, closing, reason));
    }

    /** 이천에 남은 양품이 다음 주문에 먼저 잡히지 않게 (주문이 부산 재고로 가야 이동에 실린다) */
    private void emptyIch() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY + SAFETY_STOCK_QTY, SOLD_OUT_AT = COALESCE(SOLD_OUT_AT, ?) WHERE STOCK_ID = ?", NOW.minusHours(1), ICH_STOCK);
    }

    private int pending(long stockId) {
        return jdbc.queryForObject("SELECT INSPECTION_PENDING_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, stockId);
    }

    private int refunds(Paid p) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, p.orderId());
    }

    private void assertSku1StockMatchesCommitments() {
        assertThat(jdbc.queryForList("""
                SELECT s.STOCK_ID FROM INV_STOCK s LEFT JOIN INV_STOCK_COMMITMENT c ON c.STOCK_ID = s.STOCK_ID
                 WHERE s.SKU_ID = 1 GROUP BY s.STOCK_ID, s.RESERVED_QTY, s.ALLOCATED_QTY
                HAVING s.RESERVED_QTY <> COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'RESERVED' THEN c.REMAINING_COMMITTED_QTY END), 0)
                    OR s.ALLOCATED_QTY <> COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED' THEN c.REMAINING_COMMITTED_QTY END), 0)""")).isEmpty();
    }

    private static void assertBothOk(String what, NotificationInsertHook.Race r) {
        System.out.println("[잠금 순서] " + what + ": " + r);
        assertThat(r.holder().error()).as(what + " 처리 오류").isNull();
        assertThat(r.intruder().error()).as("같은 회원 새 주문 오류").isNull();
        assertThat(r.retries()).as("교착 재시도 없이 (잠금 순서로 해결)").isZero();
    }

    @Test
    @DisplayName("잠금 순서: 창고 이동 부족분의 취소 확정이 공급 곤란 통지 INSERT 직전에 있을 때 같은 회원이 같은 SKU를 새로 주문해도 교착 없이 둘 다 성공")
    void inspectionShortageVersusSameMemberOrder() throws Exception {
        paid(2);
        TransferView t = as(() -> transfers.register(SKU, BSN, ICH, 2, LocalDate.of(2026, 12, 8)));
        as(() -> transfers.dispatch(t.inboundPlanId(), 2));
        as(() -> transfers.arrive(t.inboundPlanId(), 1, 1, key()));
        NotificationInsertHook.Race r = NotificationInsertHook.race("ORD_SUPPLY_DIFFICULTY", NotificationInsertHook.Mode.PAUSE_BEFORE,
                () -> confirm(t.inboundPlanId(), 1, false, "1장이 불량").shortages().size(), this::intruderOrder);
        assertBothOk("창고 이동 검수 부족", r);
        assertThat(r.holder().value()).isEqualTo(1);
        assertSku1StockMatchesCommitments();
    }

    // ---------------------------------------------------------------- 23번 독립 시험 (STB-109)

    @Test
    @DisplayName("[23] 무작위 흐름: 주문 2~4건을 나눠 받는 동안 불량, 고객 취소, 취소 확정, 도착 정정, 같은 요청 다시 보내기를 섞어도, 도착과 정정은 주문을 취소하지 않고, 두고 있는 양품과 끝내 모자란 수량이 맞고, 도착을 적지 않은 주문 담당이 본 수량만큼만 취소된다")
    void s23Walk() {
        int arrivals = 0, held = 0, confirms = 0, customer = 0, corrected = 0, refused = 0, closeCancel = 0;
        for (int seed = 1; seed <= 30; seed++) {
            if (seed > 1) { restore(); save(); }
            Random r = new Random(23_109L * seed);
            List<String> gap = ledgerGap();
            List<Paid> os = new ArrayList<>();
            int total = 0;
            for (int i = 0, n = 2 + r.nextInt(3); i < n; i++) { int q = 1 + r.nextInt(n > 2 ? 2 : 3); os.add(paid(q)); total += q; }
            int ship = total + r.nextInt(2);
            long id = as(() -> transfers.register(SKU, BSN, ICH, ship, LocalDate.of(2026, 12, 8))).inboundPlanId();
            assertThat(as(() -> transfers.dispatch(id, ship)).moved()).hasSize(os.size());
            int good = 0, bad = 0, conv = 0, wait = total;
            List<Integer> log = new ArrayList<>();
            String lastKey = null; int lastGood = 0, lastBad = 0;
            for (int step = 0; step < 14 && good + bad < ship; step++) {
                String at = "seed " + seed + " 걸음 " + step + " " + log + " ";
                int dice = r.nextInt(100), hold = pending(ICH_STOCK);
                int short0 = Math.max(0, wait - (good - conv) - (ship - good - bad));
                assertThat(transfers.detail(id).transfer().shortageQty()).as(at + "끝내 모자란 수량").isEqualTo(short0);
                if (hold + short0 > 0 && dice < 20) {
                    var pre = transfers.previewShortage(id, false);
                    int wrong = pre.cancelQty() + 1;
                    assertError(() -> confirm(id, wrong, false, "틀린 수량"), ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED);
                    assertError(() -> as(() -> transfers.confirmShortage(id, pre.cancelQty(), false, "도착을 적은 사람")), ErrorCode.TRANSFER_SHORTAGE_SELF_CONFIRM);
                    var f = confirm(id, pre.cancelQty(), false, "기다리지 않음");
                    int c = f.shortages().stream().mapToInt(x -> x.qty()).sum(), v = f.converted().stream().mapToInt(x -> x.qty()).sum();
                    assertThat(c).as(at + "보인 만큼만 취소").isEqualTo(pre.cancelQty()).isPositive().isGreaterThanOrEqualTo(short0);
                    conv += v; wait -= v + c; confirms++; log.add(-c);
                } else if (dice < 32) {
                    List<Paid> w = os.stream().filter(o -> s23Waiting(o) > 0 && s23Canceled(o) == 0).toList();
                    if (w.isEmpty()) continue;
                    Paid o = w.get(r.nextInt(w.size()));
                    int q = s23Waiting(o);
                    cancels.cancelByCustomer(MEMBER, jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, o.orderId()));
                    wait -= q; customer++; log.add(100 + q);
                } else if (dice < 47 && good + bad > 0) {
                    List<Map<String, Object>> live = jdbc.queryForList("SELECT l.STOCK_LEDGER_ID id, l.NORMAL_DELTA_QTY + l.INSPECTION_PENDING_DELTA_QTY g, l.DEFECTIVE_DELTA_QTY d FROM INV_STOCK_LEDGER l"
                            + " WHERE l.INBOUND_PLAN_ID = ? AND l.STOCK_LEDGER_REASON_CD = 'TRANSFER_IN' AND l.REVERSED_STOCK_LEDGER_ID IS NULL"
                            + " AND NOT EXISTS (SELECT 1 FROM INV_STOCK_LEDGER x WHERE x.REVERSED_STOCK_LEDGER_ID = l.STOCK_LEDGER_ID) ORDER BY l.STOCK_LEDGER_ID", id);
                    Map<String, Object> l = live.get(r.nextInt(live.size()));
                    int g0 = ((Number) l.get("g")).intValue(), d0 = ((Number) l.get("d")).intValue(), g1 = Math.max(0, g0 - 1 + r.nextInt(3)), d1 = Math.max(0, d0 - 1 + r.nextInt(3));
                    try {
                        as(() -> transfers.correctArrival(id, ((Number) l.get("id")).longValue(), g1, d1, "다시 셈"));
                        good += g1 - g0; bad += d1 - d0; corrected++; log.add(200);
                    } catch (BusinessException e) {
                        assertThat(e.code().name()).as(at + e.getMessage()).isIn("STOCK_NOT_ENOUGH", "TRANSFER_STATE_CONFLICT", "TRANSFER_QTY_EXCEEDED", "TRANSFER_INPUT_INVALID");
                        refused++;
                    }
                } else if (dice < 55 && lastKey != null) {
                    String k = lastKey; int g = lastGood, d = lastBad;
                    assertThat(as(() -> transfers.arrive(id, g, d, k)).replayed()).as(at + "같은 요청").isTrue();
                } else {
                    int n = 1 + r.nextInt(ship - good - bad), d = r.nextInt(6) == 0 ? 1 : 0, g = n - d;
                    String k = key();
                    ArrivalResult a = as(() -> transfers.arrive(id, g, d, k));
                    lastKey = k; lastGood = g; lastBad = d;
                    good += g; bad += d; arrivals++; log.add(n);
                    assertThat(a.shortages()).as(at + "도착 " + g + "+" + d + "은 취소하지 않는다").isEmpty();
                    int v = a.converted().stream().mapToInt(x -> x.qty()).sum();
                    conv += v; wait -= v;
                }
                s23Check("seed " + seed + " " + log, id, os, gap, good, bad, wait, ship, good - conv);
                if (pending(ICH_STOCK) > 0) held++;
            }
            int left = Math.max(0, wait - (good - conv));
            int see = transfers.previewShortage(id, true).cancelQty();
            assertThat(see).as("seed " + seed + " " + log + " 접수 종료로 취소될 수량").isEqualTo(left);
            if (left > 0) {
                assertError(() -> as(() -> transfers.close(id)), ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED);
                assertThat(confirm(id, left, true, "더 오지 않음").shortages().stream().mapToInt(x -> x.qty()).sum()).isEqualTo(left);
            }
            assertThat(as(() -> transfers.close(id)).shortages()).as("닫기는 취소하지 않는다").isEmpty();
            closeCancel += left;
            s23Check("seed " + seed + " " + log + " 종료", id, os, gap, good, bad, 0, good + bad, good);
        }
        System.out.println("[23] 흐름 30: 도착 " + arrivals + ", 검수 대기가 남은 걸음 " + held + ", 취소 확정 " + confirms + ", 고객 취소 " + customer + ", 정정 " + corrected + " (거절 " + refused + "), 종료 때 취소 " + closeCancel + "장");
        assertThat(held).isPositive();
        assertThat(confirms).isPositive();
        assertThat(corrected).isPositive();
    }

    private void s23Check(String at, long id, List<Paid> os, List<String> gap, int good, int bad, int wait, int ship, int free) {
        Map<String, Object> p = jdbc.queryForMap("SELECT RECEIVED_QTY r, INSPECTED_NORMAL_QTY n, INSPECTED_DEFECTIVE_QTY d, COMMITTED_QTY c FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", id);
        int hold = pending(ICH_STOCK);
        assertThat(os.stream().mapToInt(this::s23Waiting).sum()).as(at + " 기다리는 수량").isEqualTo(wait).isEqualTo(((Number) p.get("c")).intValue());
        assertThat(((Number) p.get("r")).intValue()).as(at + " 받은 수").isEqualTo(good + bad);
        assertThat(((Number) p.get("d")).intValue()).as(at + " 불량").isEqualTo(bad);
        assertThat(hold).as(at + " 검수 대기").isEqualTo(Math.min(free, Math.max(0, wait - (ship - good - bad)))).isEqualTo(good - ((Number) p.get("n")).intValue());
        assertThat(ledgerGap()).as(at + " 원장").isEqualTo(gap);
        assertSku1StockMatchesCommitments();
        for (Paid o : os) {
            if (s23Canceled(o) == 0) assertThat(refunds(o)).as(at + " 취소되지 않은 주문의 환불").isZero();
            assertThat(jdbc.queryForObject("SELECT COALESCE((SELECT SUM(PAYMENT_REFUND_AMT) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?), 0) <= (SELECT SUM(APPROVED_AMT) FROM PAY_PAYMENT WHERE ORDER_ID = ?)", Boolean.class, o.orderId(), o.orderId())).as(at).isTrue();
        }
    }

    private int s23Waiting(Paid o) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY), 0) FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ? AND STOCK_COMMITMENT_STATUS_CD = 'WAITING_INBOUND'", Integer.class, o.orderItemId());
    }

    private int s23Canceled(Paid o) {
        return jdbc.queryForObject("SELECT CANCELED_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Integer.class, o.orderItemId());
    }
}
