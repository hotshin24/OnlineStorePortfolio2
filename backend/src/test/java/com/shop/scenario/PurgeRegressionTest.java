package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.util.*;

import static com.shop.scenario.NameMap.sql;

/**
 * 4번 세션 보완: 개인정보 보존·파기 전후 DB 비교 (저장소 밖 하니스).
 * 시험 데이터(afterMigrate, 가상)에 조건별 보유 만료일을 넣고, 1차 파기 작업 6개를 실제 실행 시각 순서로 부른 뒤 DB 전체를 덤프한다.
 * 기대 결과 판정은 supplement/scripts/purge_check.py가 한다 (이 시험은 데이터 구성과 실행·덤프만, 판단을 넣지 않음).
 * 날짜는 DB의 CURDATE()(실제 오늘) 기준이다. 파기 프로시저가 CURDATE()를 쓰기 때문이다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class PurgeRegressionTest {

    @Autowired JdbcTemplate jdbc;
    static final JsonMapper JSON = JsonMapper.builder().build();
    final ObjectNode facts = JSON.createObjectNode();

    /** 실행 순서 = 운영 이벤트 시각 순서 (03:30 회원, 03:35 퇴사 관리자, 03:45 결제 만료 주문, 03:50 주문 개인정보, 04:25 비주문 출고, 04:55 시스템 보관) */
    static final String[][] JOBS = {
            {"MBR_PII_PURGE", "MBR_PII_PURGE_RUN"},
            {"SYS_ADMIN_RETIRED_PII_PURGE", "SYS_ADMIN_RETIRED_PII_PURGE_RUN"},
            {"ORD_EXPIRED_ORDER_PURGE", "ORD_EXPIRED_ORDER_PURGE_RUN"},
            {"ORD_PII_PURGE", "ORD_PII_PURGE_RUN"},
            {"DLV_NON_ORDER_PURGE", "DLV_NON_ORDER_PURGE_RUN"},
            {"SYS_RETENTION_PURGE", "SYS_RETENTION_PURGE_RUN"}};

    void u(String template, Object... args) {
        int n = jdbc.update(sql(template), args);
        if (n < 1) throw new IllegalStateException("0행: " + template);
    }

    /** 결제 만료 배치가 하는 것과 같이 결제 5를 만료로 끝내고, 남아 있던 웹훅도 처리한 상태로 */
    static void finishPayment(JdbcTemplate jdbc) {
        for (String q : new String[]{
                "UPDATE ${PAY_PAYMENT} SET ${PAY_PAYMENT.PAYMENT_STATUS_CD} = 'EXPIRED', ${PAY_PAYMENT.PAYMENT_FAILURE_REASON_CD} = 'ORDER_EXPIRED', ${PAY_PAYMENT.EXPIRED_AT} = NOW(6), ${PAY_PAYMENT.RESULT_CONFIRM_ROUTE_CD} = 'INTERNAL_DECISION', ${PAY_PAYMENT.RESULT_CONFIRMED_AT} = NOW(6), ${PAY_PAYMENT.NEXT_INQUIRY_AT} = NULL WHERE ${PAY_PAYMENT.PAYMENT_ID} = 5",
                "UPDATE ${PAY_PG_WEBHOOK_INBOX} SET ${PAY_PG_WEBHOOK_INBOX.WEBHOOK_PROCESSING_STATUS_CD} = 'IGNORED', ${PAY_PG_WEBHOOK_INBOX.WEBHOOK_PROCESSING_REASON_CD} = 'ALREADY_APPLIED' WHERE ${PAY_PG_WEBHOOK_INBOX.PG_WEBHOOK_INBOX_ID} = 4"})
            if (jdbc.update(sql(q)) != 1) throw new IllegalStateException("0행: " + q);
    }

    void caseOf(String name, String table, Object id, String condition, String expected) {
        ArrayNode a = facts.withArray("cases");
        a.addObject().put("case", name).put("table", table).put("id", String.valueOf(id)).put("condition", condition).put("expected", expected);
    }

    @Test
    @DisplayName("P1 개인정보 파기 전후 비교: 만료 전·당일·지남·NULL·이미 파기·참조 보존, 재실행")
    void purgeBeforeAfter() throws Exception {
        String today = jdbc.queryForObject("SELECT CURDATE()", String.class);
        facts.put("today", today);
        repeatable = eventIsolation();
        facts.put("isolation", repeatable ? "RR" : "RC");

        // ---------------- 주문 상세 개인정보 (ORD_PII_PURGE: 만료일 < 오늘이고 미파기면 정해진 칸 NULL + 같은 주문의 처리 기록·결제·취소)
        u("UPDATE ${ORD_ORDER_DETAIL} SET ${ORD_ORDER_DETAIL.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY WHERE ${ORD_ORDER_DETAIL.ORDER_ID} = 1");
        caseOf("O1 주문 1 만료일 어제", "ORD_ORDER_DETAIL", 1, "END = 오늘-1, 미파기, 처리 기록 1(변경 전 배송지 암호문)·결제 1·2·취소 있음", "파기");
        u("UPDATE ${ORD_ORDER_DETAIL} SET ${ORD_ORDER_DETAIL.PII_RETENTION_END_DT} = CURDATE() WHERE ${ORD_ORDER_DETAIL.ORDER_ID} = 7");
        caseOf("O2 주문 7 만료일 오늘", "ORD_ORDER_DETAIL", 7, "END = 오늘", "보존");
        u("UPDATE ${ORD_ORDER_DETAIL} SET ${ORD_ORDER_DETAIL.PII_RETENTION_END_DT} = CURDATE() + INTERVAL 1 DAY WHERE ${ORD_ORDER_DETAIL.ORDER_ID} = 2");
        caseOf("O3 주문 2 만료일 내일", "ORD_ORDER_DETAIL", 2, "END = 오늘+1", "보존");
        caseOf("O4 주문 3 만료일 NULL", "ORD_ORDER_DETAIL", 3, "END = NULL (끝나지 않은 보유 판정 전)", "보존");
        u("UPDATE ${ORD_ORDER_DETAIL} SET ${ORD_ORDER_DETAIL.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY, ${ORD_ORDER_DETAIL.PII_PURGED_AT} = '2026-12-01 03:50:00'"
                + " WHERE ${ORD_ORDER_DETAIL.ORDER_ID} = 6");
        caseOf("O5 주문 6 이미 파기 표시", "ORD_ORDER_DETAIL", 6, "END = 오늘-1, PII_PURGED_AT 있음", "다시 건드리지 않음");
        // 결제 휴대폰 번호 칸: 1차 카드 결제에는 비어 있어 가상 암호문을 넣는다 (주문 1의 결제 2, 주문 7의 결제 8)
        for (long p : new long[]{2, 8})
            u("UPDATE ${PAY_PAYMENT_METHOD_DETAIL} SET ${PAY_PAYMENT_METHOD_DETAIL.MOBILE_PHONE_NUMBER_ENC} = UNHEX('01AABBCCDDEEFF00112233445566778899') WHERE ${PAY_PAYMENT_METHOD_DETAIL.PAYMENT_ID} = ?", p);

        // ---------------- 주문 출고 개인정보 (ORD_PII_PURGE 출고 단계: 출고 행 자기 만료일)
        u("UPDATE ${DLV_SHIPMENT} SET ${DLV_SHIPMENT.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY WHERE ${DLV_SHIPMENT.SHIPMENT_ID} = 1");
        caseOf("S1 출고 1 만료일 어제", "DLV_SHIPMENT", 1, "END = 오늘-1", "파기");
        u("UPDATE ${DLV_SHIPMENT} SET ${DLV_SHIPMENT.PII_RETENTION_END_DT} = CURDATE() WHERE ${DLV_SHIPMENT.SHIPMENT_ID} = 4");
        caseOf("S2 출고 4 만료일 오늘", "DLV_SHIPMENT", 4, "END = 오늘", "보존");
        u("UPDATE ${DLV_SHIPMENT} SET ${DLV_SHIPMENT.PII_RETENTION_END_DT} = CURDATE() + INTERVAL 1 DAY WHERE ${DLV_SHIPMENT.SHIPMENT_ID} = 2");
        caseOf("S3 출고 2 만료일 내일", "DLV_SHIPMENT", 2, "END = 오늘+1", "보존");

        // ---------------- 결제 만료 주문 삭제 (ORD_EXPIRED_ORDER_PURGE: 결제 만료 + 만료일 < 오늘, 알림·환불·취소가 가리키면 건너뜀)
        // 주문 4(결제 대기, 결제 5 인증)를 결제 만료 상태로 구성
        u("UPDATE ${ORD_ORDER} SET ${ORD_ORDER.ORDER_STATUS_CD} = 'PAYMENT_EXPIRED', ${ORD_ORDER.PAYMENT_EXPIRED_AT} = NOW(6) - INTERVAL 40 DAY WHERE ${ORD_ORDER.ORDER_ID} = 4");
        u("UPDATE ${ORD_ORDER_ITEM_DETAIL} SET ${ORD_ORDER_ITEM_DETAIL.ORDER_ITEM_STATUS_CD} = 'PAYMENT_EXPIRED' WHERE ${ORD_ORDER_ITEM_DETAIL.ORDER_ITEM_ID} = 5");
        u("UPDATE ${ORD_ORDER_DETAIL} SET ${ORD_ORDER_DETAIL.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY WHERE ${ORD_ORDER_DETAIL.ORDER_ID} = 4");
        // 실제 만료 흐름은 재고 확보를 풀고 종결한다. SQL로 상태만 바꾸면 "진행 중 확보가 지워진 주문을 가리키는" 가짜 결함이 생기므로 함께 푼다 (2026-12-24)
        release(jdbc, 5, "RESERVED_QTY", "PAYMENT_EXPIRED");
        // 끝나지 않은 결제가 남은 만료 주문은 지우지 않는다 (V38, 사용자 조건 2026-12-25): 결제 5(인증까지만 됨)를 복사한 주문 9005로 보고, 주문 4의 결제와 웹훅은 끝낸다
        copyRow("ORD_ORDER", "ORDER_ID", 4, Map.of("ORDER_ID", 9005, "ORDER_NO", "20261101-E3SKPW", "ORDER_REQUEST_KEY_VAL", "E3KEEP-9005"));
        copyRow("ORD_ORDER_DETAIL", "ORDER_ID", 4, Map.of("ORDER_ID", 9005));
        copyRow("PAY_PAYMENT", "PAYMENT_ID", 5, Map.of("PAYMENT_ID", 9005, "ORDER_ID", 9005, "PAYMENT_NO", "20261101-E3SKPW001", "PAYMENT_REQUEST_KEY_VAL", "E3KEEP-9005", "PG_TRANSACTION_NO", "E3KEEP-9005"));
        caseOf("E3 결제 만료 주문 9005 끝나지 않은 결제", "ORD_ORDER", 9005, "결제 만료(주문 4 복사), 만료일 어제, 인증까지만 된 결제가 남음", "행 보존(끝나지 않은 일), 개인정보는 ORD_PII로 파기");
        finishPayment(jdbc);
        caseOf("E1 결제 만료 주문 4 만료일 어제", "ORD_ORDER", 4, "결제 만료, 참조 없음, 결제와 웹훅이 끝남", "행 삭제 + 주문번호·결제번호 재사용 금지 값");
        // 주문 4를 복사한 가상 결제 만료 주문 9004 + 그 주문을 가리키는 알림 발송 행 1건 → 건너뜀(보존) 대상
        copyRow("ORD_ORDER", "ORDER_ID", 4, Map.of("ORDER_ID", 9004, "ORDER_NO", "20261101-E2SKPW", "ORDER_REQUEST_KEY_VAL", "E2SKIP-9004"));
        copyRow("ORD_ORDER_DETAIL", "ORDER_ID", 4, Map.of("ORDER_ID", 9004));
        long send = jdbc.queryForObject(sql("SELECT MIN(${SYS_NOTIFICATION_SEND.NOTIFICATION_SEND_ID}) FROM ${SYS_NOTIFICATION_SEND} WHERE ${SYS_NOTIFICATION_SEND.ORDER_ID} IS NOT NULL"), Long.class);
        copyRow("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID", send, Map.of("NOTIFICATION_SEND_ID", 99004, "ORDER_ID", 9004, "SEND_KEY_VAL", "E2SKIP:9004",
                "VENDOR_REQUEST_NO", "E2SKIP-9004"));
        caseOf("E2 결제 만료 주문 9004 알림이 가리킴", "ORD_ORDER", 9004, "결제 만료(주문 4 복사), 만료일 어제, 알림 발송 행이 가리킴", "행 보존(건너뜀), 개인정보는 ORD_PII로 파기");

        // ---------------- 비주문 출고 (DLV_NON_ORDER_PURGE: 종결 + 1년 개인정보, 출고 사업연도 신고기한 + 5년 행 삭제)
        u("UPDATE ${DLV_SHIPMENT} SET ${DLV_SHIPMENT.SHIPMENT_STATUS_CD} = 'DELIVERED', ${DLV_SHIPMENT.CLOSED_AT} = NOW(6) - INTERVAL 1 YEAR - INTERVAL 1 DAY, ${DLV_SHIPMENT.SHIPPED_AT} = '2019-06-03 10:00:00', ${DLV_SHIPMENT.DELIVERED_AT} = '2019-06-05 14:00:00', ${DLV_SHIPMENT.DELIVERED_WAYBILL_CNT} = ${DLV_SHIPMENT.VALID_WAYBILL_CNT}"
                + " WHERE ${DLV_SHIPMENT.SHIPMENT_ID} = 3");
        // 끝난 요청만 지운다 (V36). 일부 출고로 남은 요청 3을 나머지 취소로 끝낸다
        u("UPDATE ${DLV_SHIPMENT_REQUEST} SET ${DLV_SHIPMENT_REQUEST.SHIPMENT_REQUEST_STATUS_CD} = 'SHIPPED', ${DLV_SHIPMENT_REQUEST.REQUEST_COMPLETED_AT} = NOW(6) WHERE ${DLV_SHIPMENT_REQUEST.SHIPMENT_REQUEST_ID} = 3");
        u("UPDATE ${DLV_SHIPMENT_REQUEST_ITEM} SET ${DLV_SHIPMENT_REQUEST_ITEM.CANCELED_QTY} = ${DLV_SHIPMENT_REQUEST_ITEM.REQUEST_QTY} - ${DLV_SHIPMENT_REQUEST_ITEM.SHIPPED_QTY} WHERE ${DLV_SHIPMENT_REQUEST_ITEM.SHIPMENT_REQUEST_ID} = 3");
        release(jdbc, 7, "ALLOCATED_QTY", "SHIPMENT_REQUEST_CANCELED");   // 비주문 요청의 남은 할당도 끝난 상태로 (2026-12-24)
        caseOf("N1 비주문 출고 3 종결 1년+1일, 2019 출고", "DLV_SHIPMENT", 3, "비주문만 담긴 출고(배송 완료로 구성), 재고 원장 26~28이 값으로 가리킴", "개인정보 파기 후 행 삭제(참조가 없으면)");

        // ---------------- 관리자 (SYS_ADMIN_RETIRED_PII_PURGE: 퇴사 + 만료일 < 오늘 + 미파기)
        u("UPDATE ${SYS_ADMIN_USER} SET ${SYS_ADMIN_USER.ADMIN_USER_STATUS_CD} = 'RETIRED', ${SYS_ADMIN_USER.PII_RETENTION_REASON_CD} = 'ADMIN_RETIRED',"
                + " ${SYS_ADMIN_USER.PII_RETENTION_BASE_DT} = CURDATE() - INTERVAL 1 DAY, ${SYS_ADMIN_USER.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY, ${SYS_ADMIN_USER.LOCK_REASON_CD} = NULL WHERE ${SYS_ADMIN_USER.ADMIN_USER_ID} = 15");
        caseOf("A1 관리자 15 퇴사·만료일 어제", "SYS_ADMIN_USER", 15, "RETIRED, END = 오늘-1", "연락처 4칸 파기");
        u("UPDATE ${SYS_ADMIN_USER} SET ${SYS_ADMIN_USER.ADMIN_USER_STATUS_CD} = 'RETIRED', ${SYS_ADMIN_USER.PII_RETENTION_REASON_CD} = 'ADMIN_RETIRED',"
                + " ${SYS_ADMIN_USER.PII_RETENTION_BASE_DT} = CURDATE(), ${SYS_ADMIN_USER.PII_RETENTION_END_DT} = CURDATE() WHERE ${SYS_ADMIN_USER.ADMIN_USER_ID} = 16");
        caseOf("A2 관리자 16 퇴사·만료일 오늘", "SYS_ADMIN_USER", 16, "RETIRED, END = 오늘", "보존");
        u("UPDATE ${SYS_ADMIN_USER} SET ${SYS_ADMIN_USER.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY WHERE ${SYS_ADMIN_USER.ADMIN_USER_ID} = 12");
        caseOf("A3 관리자 12 재직·만료일 어제", "SYS_ADMIN_USER", 12, "ACTIVE, END = 오늘-1", "보존 (퇴사만 대상)");
        u("UPDATE ${SYS_ADMIN_USER} SET ${SYS_ADMIN_USER.ADMIN_USER_STATUS_CD} = 'RETIRED', ${SYS_ADMIN_USER.PII_RETENTION_REASON_CD} = 'ADMIN_RETIRED',"
                + " ${SYS_ADMIN_USER.PII_RETENTION_BASE_DT} = CURDATE() WHERE ${SYS_ADMIN_USER.ADMIN_USER_ID} = 22");
        caseOf("A4 관리자 22 퇴사·만료일 NULL", "SYS_ADMIN_USER", 22, "RETIRED, END = NULL", "보존");
        caseOf("A5 관리자 14 이미 파기", "SYS_ADMIN_USER", 14, "RETIRED, 12-01 파기됨", "다시 건드리지 않음");

        // ---------------- 분리 보관 (SYS_RETENTION_PURGE: 만료일 < 오늘이면 행 삭제)
        String[] ends = {"CURDATE() - INTERVAL 1 DAY", "CURDATE()", "CURDATE() + INTERVAL 1 DAY", "NULL"};
        String[] names = {"R1 만료일 어제", "R2 만료일 오늘", "R3 만료일 내일", "R4 만료일 NULL"};
        String[] expect = {"행 삭제", "보존", "보존", "보존"};
        for (int i = 0; i < 4; i++) {
            jdbc.update(sql("INSERT INTO ${SYS_PII_ARCHIVE} (${SYS_PII_ARCHIVE.MEMBER_ID}, ${SYS_PII_ARCHIVE.ARCHIVE_REASON_CD}, ${SYS_PII_ARCHIVE.SOURCE_TABLE_NM},"
                    + " ${SYS_PII_ARCHIVE.SOURCE_ROW_ID}, ${SYS_PII_ARCHIVE.ARCHIVED_PAYLOAD_ENC}, ${SYS_PII_ARCHIVE.ENCRYPTION_KEY_VER}, ${SYS_PII_ARCHIVE.PAYLOAD_SCHEMA_VER},"
                    + " ${SYS_PII_ARCHIVE.ARCHIVED_AT}, ${SYS_PII_ARCHIVE.PII_RETENTION_END_DT}, ${SYS_PII_ARCHIVE.CREATED_BY_TYPE_CD}, ${SYS_PII_ARCHIVE.CREATED_BY})"
                    + " VALUES (5, 'WITHDRAWN_ORDER', 'ORD_ORDER_DETAIL', ?, UNHEX('01000102030405060708090A0B'), '1', '1', NOW(6), " + ends[i] + ", 'BATCH', 'REGRESSION_S4')"), 900 + i);
            long id = jdbc.queryForObject(sql("SELECT MAX(${SYS_PII_ARCHIVE.PII_ARCHIVE_ID}) FROM ${SYS_PII_ARCHIVE}"), Long.class);
            caseOf(names[i], "SYS_PII_ARCHIVE", id, "분리 보관 행 (가상 원문)", expect[i]);
        }

        // ---------------- 회원 관련 기록 (MBR_PII_PURGE: 재가입 판별 해시는 제한 만료일 < 오늘, 동의는 탈퇴 확정 + 5년, 주문 체형 동의가 가리키면 남김)
        // 탈퇴 확정 6년 전으로 옮김 (탈퇴 시각 순서 제약에 맞게 가입·신청·예정·확정·재가입 제한 만료를 함께)
        u("UPDATE ${MBR_MEMBER} SET ${MBR_MEMBER.JOINED_AT} = NOW(6) - INTERVAL 8 YEAR, ${MBR_MEMBER.WITHDRAWAL_REQUESTED_AT} = NOW(6) - INTERVAL 6 YEAR - INTERVAL 7 DAY,"
                + " ${MBR_MEMBER.WITHDRAWAL_SCHEDULED_AT} = NOW(6) - INTERVAL 6 YEAR, ${MBR_MEMBER.WITHDRAWN_AT} = NOW(6) - INTERVAL 6 YEAR + INTERVAL 5 MINUTE,"
                + " ${MBR_MEMBER.REJOIN_BENEFIT_RESTRICTION_END_DT} = DATE(NOW(6) - INTERVAL 6 YEAR) + INTERVAL 180 DAY WHERE ${MBR_MEMBER.MEMBER_ID} = 5");
        caseOf("M1 탈퇴 회원 5 재가입 제한 만료 6년 전+180일", "MBR_MEMBER", 5, "WITHDRAWN, 해시 있음", "재가입 판별 해시 NULL");
        u("UPDATE ${ORD_MEMBER_ORDER_DETAIL} SET ${ORD_MEMBER_ORDER_DETAIL.ORDER_BODY_CONSENT_ID} = 49 WHERE ${ORD_MEMBER_ORDER_DETAIL.ORDER_ID} = 3");
        caseOf("M2 탈퇴 6년 회원 5의 동의 행", "MBR_CONSENT", "member5", "탈퇴 확정 + 5년 지남", "동의 49(주문 3 체형 동의가 가리킴) 빼고 삭제");

        File root = new File(Optional.ofNullable(NameMap.prop("regression.out", "REGRESSION_OUT")).orElse("build/test-results/test/purge_" + getClass().getSimpleName()));
        RegressionDump.dump(jdbc, new File(root, "before"));
        facts.put("beforeAt", jdbc.queryForObject("SELECT NOW(6)", String.class));

        ObjectNode runs = facts.putObject("runs1");
        for (String[] j : JOBS) {
            call(jdbc, j[1] + "('MANUAL', 1, CURDATE(), NULL)");
            runs.set(j[0], lastRun(j[0]));
        }
        facts.put("after1At", jdbc.queryForObject("SELECT NOW(6)", String.class));
        RegressionDump.dump(jdbc, new File(root, "after1"));

        ObjectNode runs2 = facts.putObject("runs2");
        for (String[] j : JOBS) {
            long first = runs.get(j[0]).get("id").asLong();
            call(jdbc, j[1] + "('RERUN', 1, CURDATE(), " + first + ")");
            runs2.set(j[0], lastRun(j[0]));
        }
        RegressionDump.dump(jdbc, new File(root, "after2"));
        JSON.writeValue(new File(root, "facts.json"), facts);
    }

    /** 행 하나를 컬럼 목록(information_schema)으로 복사하고 일부 칸만 바꾼다. 덮어쓸 칸은 변경 전 이름으로 적고 NameMap으로 바꾼다 */
    void copyRow(String table, String pk, Object id, Map<String, Object> over) {
        String t = NameMap.t(table);
        Map<String, Object> o = new HashMap<>();
        over.forEach((k, v) -> o.put(NameMap.c(table, k), v));
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?"
                + " AND EXTRA NOT IN ('VIRTUAL GENERATED', 'STORED GENERATED') ORDER BY ORDINAL_POSITION", String.class, t);
        List<Object> args = new ArrayList<>();
        StringBuilder sel = new StringBuilder();
        for (String c : cols) {
            if (sel.length() > 0) sel.append(", ");
            if (o.containsKey(c)) { sel.append("?"); args.add(o.get(c)); } else sel.append("`").append(c).append("`");
        }
        args.add(id);
        int n = jdbc.update("INSERT INTO `" + t + "` (" + String.join(", ", cols.stream().map(c -> "`" + c + "`").toList()) + ") SELECT " + sel
                + " FROM `" + t + "` WHERE `" + NameMap.c(table, pk) + "` = ?", args.toArray());
        if (n != 1) throw new IllegalStateException("복사 실패 " + table + " " + id);
    }

    /** 파기 프로시저 호출. 환경 변수 REGRESSION_ISOLATION=RR이면 MySQL 이벤트와 같은 REPEATABLE READ로 부른다 (앱 연결은 READ COMMITTED, 1번 교차 검증 2026-12-24) */
    static void call(JdbcTemplate jdbc, String proc) {
        String iso = repeatable ? "REPEATABLE READ" : "READ COMMITTED";
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
            try (var st = c.createStatement()) {
                st.execute("SET SESSION TRANSACTION ISOLATION LEVEL " + iso);
                try { st.execute("CALL " + proc); } finally { st.execute("SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED"); }
            }
            return null;
        });
    }

    /** 확보 한 행을 남은 수량만큼 풀고 종결 (현재고 칸도 함께) */
    static void release(JdbcTemplate jdbc, long commitmentId, String bucket, String reason) {
        int a = jdbc.update(sql("UPDATE ${INV_STOCK} s JOIN ${INV_STOCK_COMMITMENT} c ON c.${INV_STOCK_COMMITMENT.STOCK_ID} = s.${INV_STOCK.STOCK_ID}"
                + " SET s.${INV_STOCK." + bucket + "} = s.${INV_STOCK." + bucket + "} - c.${INV_STOCK_COMMITMENT.REMAINING_COMMITTED_QTY} WHERE c.${INV_STOCK_COMMITMENT.STOCK_COMMITMENT_ID} = ?"), commitmentId);
        int b = jdbc.update(sql("UPDATE ${INV_STOCK_COMMITMENT} SET ${INV_STOCK_COMMITMENT.RELEASED_QTY} = ${INV_STOCK_COMMITMENT.COMMITTED_QTY} - ${INV_STOCK_COMMITMENT.SHIPPED_QTY},"
                + " ${INV_STOCK_COMMITMENT.RELEASE_REASON_CD} = ?, ${INV_STOCK_COMMITMENT.STOCK_COMMITMENT_STATUS_CD} = 'CLOSED', ${INV_STOCK_COMMITMENT.LAST_RELEASED_AT} = NOW(6),"
                + " ${INV_STOCK_COMMITMENT.CLOSED_AT} = NOW(6) WHERE ${INV_STOCK_COMMITMENT.STOCK_COMMITMENT_ID} = ?"), reason, commitmentId);
        if (a != 1 || b != 1) throw new IllegalStateException("확보 해제 실패 " + commitmentId + " " + a + " " + b);
    }

    ObjectNode lastRun(String job) { return lastRun(jdbc, job); }

    static boolean repeatable;

    /** DB 이벤트와 같은 REPEATABLE READ로 부를지 */
    boolean eventIsolation() { return false; }

    static ObjectNode lastRun(JdbcTemplate jdbc, String job) {
        Map<String, Object> r = jdbc.queryForMap(sql("SELECT r.${SYS_BATCH_RUN.BATCH_RUN_ID} ID, r.${SYS_BATCH_RUN.BATCH_RUN_STATUS_CD} ST, r.${SYS_BATCH_RUN.RESULT_SUMMARY_JSON} SUM,"
                + " r.${SYS_BATCH_RUN.ERROR_SUMMARY_CN} ERR FROM ${SYS_BATCH_RUN} r JOIN ${SYS_BATCH_JOB} j ON j.${SYS_BATCH_JOB.BATCH_JOB_ID} = r.${SYS_BATCH_RUN.BATCH_JOB_ID}"
                + " WHERE j.${SYS_BATCH_JOB.JOB_CD} = ? ORDER BY r.${SYS_BATCH_RUN.BATCH_RUN_ID} DESC LIMIT 1"), job);
        ObjectNode n = JSON.createObjectNode();
        n.put("id", ((Number) r.get("ID")).longValue()).put("status", String.valueOf(r.get("ST"))).put("summary", String.valueOf(r.get("SUM"))).put("error", String.valueOf(r.get("ERR")));
        return n;
    }
}
