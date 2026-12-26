package com.shop.courier;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.service.AccidentDeadlineMonitorService;
import com.shop.courier.service.AccidentService;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.notification.service.NotificationService;
import com.shop.pickup.mapper.PickupCheckMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** 배송 2차 배치: 사고 기한 감시(DC-221 A)와 배송 매일 검증의 2차 규칙. 이 시험만의 DB를 쓴다. 기한 감시는 규칙에 어긋난 날짜의 사고를 남기므로 마지막에 돌린다 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AccidentMonitorAndChecksTest.Clocks.class})
class AccidentMonitorAndChecksTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 9, 0);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary
        MovableClock accidentMonitorClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired PlatformTransactionManager tm;
    @Autowired AccidentDeadlineMonitorService monitor;
    @Autowired AccidentService accidents;
    @Autowired NotificationService notifications;
    @Autowired PickupCheckMapper checks;
    @Autowired DeliveryDailyCheckService daily;

    @BeforeEach
    void open() { clock.set(NOW); }

    // ---------------------------------------------------------------- 기한 감시

    private long accident(AccidentKind k, long box, String type, String status, Long admin, String more, Object... args) {
        jdbc.update("INSERT INTO " + k.getTable() + " (" + k.getWaybillColumn() + ", ACCIDENT_TYPE_CD, ACCIDENT_STATUS_CD, DETECTION_METHOD_CD, DETECTED_AT, RESPONSIBLE_ADMIN_USER_ID,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'RECEIVED', 'INTERNAL_CHECK', '2026-11-28 10:00:00', ?, 'SYSTEM', 'TEST')", box, "MISDELIVERY", admin);
        long id = jdbc.queryForObject("SELECT MAX(" + k.getIdColumn() + ") FROM " + k.getTable(), Long.class);
        Object[] all = new Object[args.length + 3];
        all[0] = type;
        all[1] = status;
        System.arraycopy(args, 0, all, 2, args.length);
        all[all.length - 1] = id;
        jdbc.update("UPDATE " + k.getTable() + " SET ACCIDENT_TYPE_CD = ?, ACCIDENT_STATUS_CD = ?" + (more.isEmpty() ? "" : ", " + more) + " WHERE " + k.getIdColumn() + " = ?", all);
        return id;
    }

    private List<Map<String, Object>> sends(String day) {
        return jdbc.queryForList("SELECT ADMIN_USER_ID, NOTIFICATION_CHANNEL_CD, TEMPLATE_VARIABLE_JSON ->> '$.\"사고건수\"' AS CNT, TEMPLATE_VARIABLE_JSON ->> '$.\"사유요약\"' AS WHY"
                + " FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ? ORDER BY ADMIN_USER_ID", "DLV_ACCIDENT_DEADLINE_ALERT:" + day + ":%");
    }

    @Test
    @Order(3)
    @DisplayName("기한 감시: 챙길 사고를 관리자마다 하루 한 통. 담당이 없거나 퇴사했으면 출고 쓰기 권한자에게. 이미 통지했거나 끝난 사고는 세지 않고, 도착한 연착의 빈 기한을 채운다. 다시 돌려도 한 통")
    void deadlines() {
        for (AccidentKind k : AccidentKind.values())   // 테스트 데이터의 사고는 끝내 두고 여기서 넣은 것만 센다
            jdbc.update("UPDATE " + k.getTable() + " SET ACCIDENT_STATUS_CD = 'CLOSED', ACCIDENT_CLOSE_REASON_CD = 'CLAIM_WITHDRAWN', NEXT_FOLLOWUP_AT = NULL WHERE ACCIDENT_STATUS_CD <> 'CLOSED'");
        AccidentKind out = AccidentKind.SHIPMENT, back = AccidentKind.PICKUP;
        String base = "DEADLINE_BASE_DT = '2026-11-25', LIABILITY_EXPIRY_DT = '2027-11-25', COURIER_NOTICE_DEADLINE_DT = ?";
        accident(out, 1, "PARTIAL_LOSS", "RECEIVED", 7L, base, "2026-12-09");                                      // 통지까지 3일: 알림
        accident(out, 2, "PARTIAL_LOSS", "RECEIVED", 7L, base, "2026-12-10");                                      // 4일: 아직
        accident(out, 3, "PARTIAL_LOSS", "COURIER_NOTIFIED", 7L, base + ", COURIER_NOTIFIED_AT = '2026-11-29 10:00:00'", "2026-12-07");   // 이미 통지
        accident(back, 1, "DAMAGE", "COURIER_NOTIFIED", null, base + ", COURIER_NOTIFIED_AT = '2026-11-29 10:00:00', PROOF_SUBMITTED_AT = '2026-11-30 10:00:00', COMPENSATION_DUE_DT = '2026-12-30',"
                + " SUPPLEMENT_REQUESTED_AT = '2026-12-01 10:00:00', SUPPLEMENT_DUE_DT = '2026-12-08'", "2026-12-09");   // 담당 없음, 보완 2일 전
        long delay = accident(back, 2, "DELAY", "RECEIVED", 7L, "NEXT_FOLLOWUP_AT = '2026-12-06 23:00:00'");      // 다음 확인이 오늘 + 도착했는데 기한이 빔
        accident(out, 1, "DELAY", "RECEIVED", 14L, "DEADLINE_BASE_DT = '2025-12-20', LIABILITY_EXPIRY_DT = '2026-12-20'");   // 퇴사한 담당, 책임 소멸 14일 전
        accident(out, 4, "TOTAL_LOSS", "CLOSED", 7L, "DEADLINE_BASE_DT = '2025-12-08', LIABILITY_EXPIRY_DT = '2026-12-08', ACCIDENT_CLOSE_REASON_CD = 'CLAIM_WITHDRAWN'");   // 끝남
        accident(out, 2, "DAMAGE", "COMPENSATION_CLAIMED", 7L, base + ", COURIER_NOTIFIED_AT = '2026-11-29 10:00:00', COURIER_CASE_NO = 'T-1', COURIER_CASE_ACCEPTED_AT = '2026-11-29 11:00:00',"
                + " COMPENSATION_CLAIM_AMT = 1000, COMPENSATION_CLAIMED_AT = '2026-11-30 10:00:00', COMPENSATION_DECIDED_AT = '2026-12-01 10:00:00', COMPENSATION_DECISION_CD = 'REJECTED',"
                + " COMPENSATION_APPROVED_AMT = 0, COMPENSATION_REJECTION_REASON_CN = '시험', OBJECTION_AT = '2026-12-02 10:00:00'", "2026-12-09");   // 이의 뒤 결정 없음

        BatchRunRow r = monitor.monitor();
        assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForMap("SELECT CAST(DEADLINE_BASE_DT AS CHAR) B, CAST(LIABILITY_EXPIRY_DT AS CHAR) L, ROW_VER V FROM DLV_PICKUP_WAYBILL_ACCIDENT WHERE PICKUP_WAYBILL_ACCIDENT_ID = ?", delay))
                .containsEntry("B", "2026-11-27").containsEntry("L", "2027-11-27").containsEntry("V", 1L);

        List<Long> shippers = notifications.activeAdminsWithPermission("DLV_SHIPMENT", "WRITE");
        assertThat(shippers).isNotEmpty();
        List<Map<String, Object>> s = sends("20261206");
        assertThat(s).extracting(m -> m.get("ADMIN_USER_ID")).doesNotHaveDuplicates().contains(7L).containsAll(shippers).doesNotContain(14L);
        assertThat(s).allSatisfy(m -> assertThat(m.get("NOTIFICATION_CHANNEL_CD")).isEqualTo("EMAIL"));
        boolean both = shippers.contains(7L);
        assertThat(s).filteredOn(m -> m.get("ADMIN_USER_ID").equals(7L)).singleElement().satisfies(m -> {
            assertThat(m.get("CNT")).isEqualTo(both ? "5" : "3");
            assertThat(m.get("WHY")).isEqualTo("택배사 통지 기한 1건, " + (both ? "보완 제출 기한 1건, " : "") + "이의 뒤 결정 없음 1건, " + (both ? "책임 소멸 임박 1건, " : "") + "다음 확인 1건");
        });
        assertThat(s).filteredOn(m -> !m.get("ADMIN_USER_ID").equals(7L)).isNotEmpty().allSatisfy(m -> assertThat(m).containsEntry("CNT", "2").containsEntry("WHY", "보완 제출 기한 1건, 책임 소멸 임박 1건"));

        // 같은 날 다시: 건너뛰고 알림도 그대로. 다음 날: 그대로 남은 사고를 다시 알린다
        assertThat(monitor.monitor().batchRunStatusCd).isEqualTo("SKIPPED");
        assertThat(sends("20261206")).isEqualTo(s);
        clock.set(NOW.plusDays(1));
        assertThat(monitor.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(sends("20261207")).hasSameSizeAs(s);
        // 이미 채운 기한은 다시 쓰지 않는다
        assertThat(ActorContext.callAs(Actor.batch("TEST"), () -> accidents.fillDelayDeadline(back, delay))).isFalse();
        assertThat(jdbc.queryForObject("SELECT ROW_VER FROM DLV_PICKUP_WAYBILL_ACCIDENT WHERE PICKUP_WAYBILL_ACCIDENT_ID = ?", Long.class, delay)).isEqualTo(1L);
    }

    // ---------------------------------------------------------------- 매일 검증: 규칙마다 어긴 행을 하나 만들어 그 규칙만 늘어나는지 본다 (되돌리는 트랜잭션)

    static final Map<String, List<String>> CASES = new LinkedHashMap<>();

    private static String accidentSql(String cols, String values) {
        return "INSERT INTO DLV_PICKUP_WAYBILL_ACCIDENT (PICKUP_WAYBILL_ID, ACCIDENT_TYPE_CD, DETECTION_METHOD_CD, DETECTED_AT, CREATED_BY_TYPE_CD, CREATED_BY, " + cols
                + ") VALUES (1, 'TOTAL_LOSS', 'INTERNAL_CHECK', '2026-11-20 10:00:00', 'SYSTEM', 'TEST', " + values + ")";
    }

    static {
        CASES.put("PICKUP_ITEM_TOTAL", List.of("UPDATE DLV_PICKUP_REQUEST_ITEM SET COURIER_LOST_QTY = 0 WHERE PICKUP_REQUEST_ITEM_ID = 2"));
        CASES.put("PICKUP_STATUS_HIST", List.of("DELETE FROM DLV_PICKUP_STATUS_HIST WHERE PICKUP_STATUS_HIST_ID = 17"));
        CASES.put("PICKUP_LINK_HIST", List.of("DELETE FROM DLV_PICKUP_STATUS_HIST WHERE PICKUP_REQUEST_ID = 2 AND SOURCE_PICKUP_ID = 3 AND PICKUP_STATUS_HIST_ID <> 17",
                "UPDATE DLV_PICKUP_STATUS_HIST SET SOURCE_PICKUP_ID = NULL WHERE PICKUP_STATUS_HIST_ID = 17"));
        CASES.put("PICKUP_PII", List.of("UPDATE DLV_PICKUP_REQUEST SET SENDER_NM = NULL, SENDER_MOBILE_PHONE_NUMBER_ENC = NULL, DETAIL_ADDRESS_ENC = NULL, PICKUP_REQUEST_ENC = NULL, PII_PURGED_AT = NOW(6) WHERE PICKUP_REQUEST_ID = 1"));
        CASES.put("COURIER_CALL_STUCK", List.of("INSERT INTO DLV_COURIER_INTERFACE_LOG (REQUESTED_AT, EXTERNAL_VENDOR_ID, COURIER_API_TYPE_CD, API_CALL_RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (NOW(6) - INTERVAL 11 MINUTE, 41, 'TRACKING_INQUIRY', 'IN_PROGRESS', 'SYSTEM', 'TEST')"));
        CASES.put("ACCIDENT_BASE_DATE", List.of(accidentSql("DEADLINE_BASE_DT, LIABILITY_EXPIRY_DT", "'2026-11-18', '2027-11-18'")));   // 도착 예정일은 11-19
        CASES.put("ACCIDENT_RECEIVED_LIMIT", List.of(accidentSql("ACCIDENT_STATUS_CD, DEADLINE_BASE_DT, LIABILITY_EXPIRY_DT, COURIER_NOTIFIED_AT, COURIER_CASE_NO, COURIER_CASE_ACCEPTED_AT, COMPENSATION_CLAIM_AMT,"
                        + " COMPENSATION_CLAIMED_AT, COMPENSATION_DECIDED_AT, COMPENSATION_DECISION_CD, COMPENSATION_APPROVED_AMT, COMPENSATION_RECEIVED_AMT, COMPENSATION_RECEIVED_AT, ACCIDENT_CLOSE_REASON_CD",
                "'CLOSED', '2026-11-19', '2027-11-19', '2026-11-21 10:00:00', 'T-9', '2026-11-21 11:00:00', 90000000, '2026-11-22 10:00:00', '2026-11-23 10:00:00', 'APPROVED_FULL', 90000000, 90000000,"
                        + " '2026-11-24 10:00:00', 'SETTLEMENT_CONFIRMED'")));
        CASES.put("ACCIDENT_DECISION_HIST", List.of("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, STATUS_CHANGE_REASON_CN, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('DLV_WAYBILL_ACCIDENT', 2, 'ACCIDENT_STATUS_CD', 'COMPENSATION_CLAIMED', 'COMPENSATION_DECIDED', 'COURIER_DECIDED', '{\"f\":\"ACCIDENT_DECISION/1\",\"code\":\"REJECTED\",\"approved\":0}', '2026-12-02 15:00:00', 'ADMIN', '7')"));
        CASES.put("ACCIDENT_REDUCTION_UNAPPROVED", List.of(accidentSql("ACCIDENT_STATUS_CD, DEADLINE_BASE_DT, LIABILITY_EXPIRY_DT, COURIER_NOTIFIED_AT, COURIER_CASE_NO, COURIER_CASE_ACCEPTED_AT, COMPENSATION_CLAIM_AMT,"
                        + " COMPENSATION_CLAIMED_AT, COMPENSATION_DECIDED_AT, COMPENSATION_DECISION_CD, COMPENSATION_APPROVED_AMT, COMPENSATION_RECEIVED_AMT, COMPENSATION_RECEIVED_AT, ACCIDENT_CLOSE_REASON_CD",
                "'CLOSED', '2026-11-19', '2027-11-19', '2026-11-21 10:00:00', 'T-9', '2026-11-21 11:00:00', 30000, '2026-11-22 10:00:00', '2026-11-23 10:00:00', 'APPROVED_PARTIAL', 20000, 20000,"
                        + " '2026-11-24 10:00:00', 'SETTLEMENT_CONFIRMED'")));
        CASES.put("ACCIDENT_REPAYMENT", List.of("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, STATUS_CHANGE_REASON_CN, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('DLV_WAYBILL_ACCIDENT', 2, 'ACCIDENT_STATUS_CD', 'CLOSED', 'CLOSED', 'COMPENSATION_REPAYMENT_APPROVED', '{\"f\":\"ACCIDENT_REPAYMENT/1\",\"repay\":90000000,\"requestedBy\":7,\"approvedBy\":1}', '2026-12-02 15:00:00', 'ADMIN', '1')"));
        CASES.put("ACCIDENT_SELF_APPROVAL", List.of("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, STATUS_CHANGE_REASON_CN, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('DLV_WAYBILL_ACCIDENT', 2, 'ACCIDENT_STATUS_CD', 'COMPENSATION_CLAIMED', 'COMPENSATION_CLAIMED', 'COMPENSATION_CLAIMED', '{\"f\":\"ACCIDENT_CLAIM/1\",\"amount\":0,\"by\":7}', '2026-12-02 15:00:00', 'ADMIN', '7')",
                "INSERT INTO DLV_ACCIDENT_APPROVAL_REQUEST (APPROVAL_REQUEST_KEY_VAL, WAYBILL_ACCIDENT_ID, APPROVAL_TYPE_CD, APPROVAL_STATUS_CD, STATUS_CHANGED_AT, ACCIDENT_ROW_VER, MAX_CLAIM_AMT, CURRENT_CLAIM_AMT, AGREED_AMT,"
                        + " REQUEST_REASON_CN, EVIDENCE_JSON, REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT, DECIDED_BY_ADMIN_USER_ID, DECIDED_AT, DECISION_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " VALUES ('TEST-SELF', 2, 'CLAIM_AMOUNT_REDUCTION', 'REJECTED', '2026-12-03 10:00:00', 0, 100, 100, 50, '시험', '[{\"n\":1}]', 1, '2026-12-03 09:00:00', 7, '2026-12-03 10:00:00', '시험', 'SYSTEM', 'TEST')"));
        CASES.put("ACCIDENT_APPROVAL_APPLIED", List.of("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, STATUS_CHANGE_REASON_CN, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('DLV_WAYBILL_ACCIDENT', 2, 'ACCIDENT_STATUS_CD', 'CLOSED', 'CLOSED', 'REDUCTION_APPROVED', '{\"f\":\"ACCIDENT_APPROVAL/2\",\"req\":999999,\"accepted\":0,\"requestedBy\":7,\"approvedBy\":1}', '2026-12-02 15:00:00', 'ADMIN', '1')"));
        CASES.put("COURIER_BASIS_OVERLAP", List.of("INSERT INTO DLV_COURIER_RATE (EXTERNAL_VENDOR_ID, COURIER_CONTRACT_NO, SHIP_PICKUP_TYPE_CD, DELIVERY_SERVICE_TYPE_CD, BOX_SIZE_CD, REMOTE_AREA_CD, MIN_WEIGHT_GRAM_VAL,"
                + " MAX_WEIGHT_GRAM_VAL, BASE_FREIGHT_AMT, SURCHARGE_FREIGHT_AMT, COURIER_RETURN_FREIGHT_AMT, VAT_INCLUDED_YN, APPLY_START_DT, APPLY_END_DT, RATE_CHANGE_REASON_CD, REGISTERED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT EXTERNAL_VENDOR_ID, 'TEST-OVERLAP', SHIP_PICKUP_TYPE_CD, DELIVERY_SERVICE_TYPE_CD, BOX_SIZE_CD, REMOTE_AREA_CD, MIN_WEIGHT_GRAM_VAL, MAX_WEIGHT_GRAM_VAL, BASE_FREIGHT_AMT, SURCHARGE_FREIGHT_AMT,"
                + " COURIER_RETURN_FREIGHT_AMT, VAT_INCLUDED_YN, APPLY_START_DT, APPLY_END_DT, 'INITIAL', REGISTERED_BY_ADMIN_USER_ID, 'SYSTEM', 'TEST' FROM DLV_COURIER_RATE WHERE COURIER_RATE_ID = 4"));
        CASES.put("TRACKING_EVENT_ORPHAN", List.of("UPDATE DLV_PICKUP_TRACKING_EVENT SET PICKUP_WAYBILL_ID = 999999 WHERE PICKUP_TRACKING_EVENT_ID = 1"));
        CASES.put("TRACKING_NO_BOTH_SIDES", List.of("UPDATE DLV_PICKUP_WAYBILL SET TRACKING_NO = (SELECT TRACKING_NO FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = 1) WHERE PICKUP_WAYBILL_ID = 1"));
        CASES.put("SHIPMENT_TRACKING_STATE", List.of("UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_STATUS_CD = 'OUT_FOR_DELIVERY' WHERE SHIPMENT_WAYBILL_ID = 2"));
        CASES.put("RETURN_APPROVED_OVER_ARRIVED", List.of("UPDATE CLM_CLAIM_ITEM SET REQUESTED_QTY = 3, APPROVED_QTY = 2 WHERE CLAIM_ITEM_ID = 3"));
        CASES.put("RETURN_REASON_REFUND", List.of("INSERT INTO CLM_CLAIM_STATUS_HIST (CLAIM_ID, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, STATUS_CHANGE_DETAIL_DESC, OCCURRED_AT, CLAIM_ROW_VER, CLAIM_ITEM_ID, ITEM_APPROVED_QTY,"
                + " ITEM_REJECTED_QTY, CREATED_BY_TYPE_CD, CREATED_BY) SELECT ci.CLAIM_ID, c.CLAIM_STATUS_CD, c.CLAIM_STATUS_CD, 'ITEM_RESULT_CHANGED', '{\"from\":\"DEFECTIVE\",\"to\":\"OTHER\",\"after\":777,\"seq\":99}', '2026-12-02 15:00:00', 900,"
                + " ci.CLAIM_ITEM_ID, 0, 0, 'ADMIN', '7' FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE ci.CLAIM_ITEM_ID = 3"));
        CASES.put("RETURN_FEE_PER_PICKUP", List.of("UPDATE CLM_CLAIM SET SHIPPING_FEE_WAIVER_REASON_CD = 'SAME_PICKUP_CHARGED', CUSTOMER_SHIPPING_FEE_AMT = 0 WHERE CLAIM_ID = (SELECT CLAIM_ID FROM (SELECT r.CLAIM_ID FROM DLV_PICKUP_REQUEST r"
                + " JOIN DLV_PICKUP_REQUEST_ITEM i ON i.PICKUP_REQUEST_ID = r.PICKUP_REQUEST_ID JOIN DLV_PICKUP_WAYBILL_ITEM wi ON wi.PICKUP_REQUEST_ITEM_ID = i.PICKUP_REQUEST_ITEM_ID JOIN CLM_CLAIM c ON c.CLAIM_ID = r.CLAIM_ID"
                + " WHERE c.CLAIM_STATUS_CD = 'COMPLETED' LIMIT 1) x)"));
        CASES.put("PICKUP_TIME_UNKNOWN", List.of("UPDATE DLV_PICKUP_WAYBILL SET PICKED_UP_AT = NULL, UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'TEST', UPDATED_AT = NOW(6) WHERE PICKUP_WAYBILL_ID = 1"));
        CASES.put("ACCIDENT_NOT_CLAIMED", List.of("UPDATE DLV_PICKUP_WAYBILL_ACCIDENT SET ACCIDENT_STATUS_CD = 'CLOSED', ACCIDENT_CLOSE_REASON_CD = 'LIABILITY_EXPIRED', NEXT_FOLLOWUP_AT = NULL, STATUS_CHANGED_AT = NOW(6) WHERE PICKUP_WAYBILL_ACCIDENT_ID = 1"));
        CASES.put("LOST_CLAIM_REVIEW", List.of("INSERT INTO CLM_CLAIM_STATUS_HIST (CLAIM_ID, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, OCCURRED_AT, CLAIM_ROW_VER, CLAIM_ITEM_ID, ITEM_APPROVED_QTY, ITEM_REJECTED_QTY,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) SELECT c.CLAIM_ID, c.CLAIM_STATUS_CD, c.CLAIM_STATUS_CD, 'LOST_CLAIM_REJECTED', NOW(6), 9000, ci.CLAIM_ITEM_ID, 0, 1, 'ADMIN', '7' FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE ci.CLAIM_ITEM_ID = 3"));
    }

    private Map<String, Long> counts() {
        Map<String, Long> m = new LinkedHashMap<>();
        for (String r : PickupCheckMapper.RULES) m.put(r, checks.countCheck(r));
        return m;
    }

    @Test
    @Order(1)
    @DisplayName("배송 매일 검증 2차 규칙: 테스트 데이터는 위반 0건, 규칙마다 어긴 행을 만들면 그 규칙에만 걸리고 표본에 나온다")
    void rules() {
        assertThat(CASES.keySet()).containsExactlyElementsOf(PickupCheckMapper.RULES);
        Map<String, Long> before = counts();
        assertThat(before).allSatisfy((rule, n) -> assertThat(n).as(rule + " " + checks.check(rule, 5)).isZero());
        CASES.forEach((rule, sqls) -> new TransactionTemplate(tm).executeWithoutResult(t -> {
            t.setRollbackOnly();
            for (String q : sqls) assertThat(jdbc.update(q)).as(rule + ": " + q).isPositive();
            Map<String, Long> after = counts();
            assertThat(after.get(rule)).as(rule).isPositive();
            assertThat(checks.check(rule, 5)).as(rule).hasSize(after.get(rule).intValue());
            after.remove(rule);
            assertThat(after).as("다른 규칙: " + rule).allSatisfy((k, n) -> assertThat(n).as(k).isZero());
        }));
        assertThat(counts()).isEqualTo(before);
    }

    @Test
    @Order(2)
    @DisplayName("매일 검증 실행: 1차와 2차 규칙을 모두 끝까지 보고, 같은 날 두 번째는 건너뛴다")
    void dailyRun() {
        clock.set(NOW.plusDays(3));
        BatchRunRow r = daily.dailyCheck();
        assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT JSON_LENGTH(RESULT_SUMMARY_JSON, '$.checks') FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", Integer.class, r.batchRunId))
                .isEqualTo(DeliveryDailyCheckService.RULES.size() + PickupCheckMapper.RULES.size());
        assertThat(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId)).doesNotContain("UNVERIFIED");
        assertThat(daily.dailyCheck().batchRunStatusCd).isEqualTo("SKIPPED");
    }
}
