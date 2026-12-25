package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.service.InventoryReconService;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.ReleaseLine;
import com.shop.inventory.service.StockCommitmentService.ReleaseReason;
import com.shop.inventory.service.StockCommitmentService.ReserveLine;
import com.shop.inventory.service.StockExceptionService;
import com.shop.inventory.service.StockExceptionService.Close;
import com.shop.inventory.service.StockTransferService;
import com.shop.inventory.service.StockTransferService.TransferView;
import com.shop.inventory.service.StocktakeService;
import com.shop.inventory.service.StocktakeService.AdjustRequest;
import com.shop.notification.vendor.FakeNotificationVendorClient;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 실사 조정·관리자 정정 해제·분실 정리 승인 (구현 IM-302 A~IM-312 A). 이천 현재고 1(코트 블랙 M), 부산 현재고 6(테스트마다 정상 20).
 * 관리자 7 md.kim(재고 권한 없음), 21 wh.ich(이천), 22 wh.bsn(부산). 승인 권한 (INV_STOCK, APPROVE)은 최고 관리자 역할만이라 서비스 테스트에서는 호출자가 승인자로 들어간다
 * (권한 검사는 컨트롤러, HTTP 테스트에서 확인). 시각 2026-12-06 12:00 고정. 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StocktakeTest.FixedClock.class})
class StocktakeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long ICH = 1, BSN = 2, ICH_STOCK = 1, BSN_STOCK = 6;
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
    @Autowired StocktakeService stocktake;
    @Autowired StockExceptionService exceptions;
    @Autowired StockCommitmentService commitments;
    @Autowired InventoryReconService reconService;
    @Autowired StockTransferService transfers;
    @Autowired PlatformTransactionManager tm;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxExc, maxLedger, maxRecon, maxPlan, maxSend, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedStocks, savedAdmins, savedJobs;

    @BeforeEach
    void save() {
        maxExc = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxRecon = max("RECONCILIATION_RUN_ID", "INV_RECONCILIATION_RUN");
        maxPlan = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedStocks = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_PRODUCTION_INBOUND_AT, LAST_OUTBOUND_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM INV_STOCK");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 21, 22)");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT, LAST_ALERT_REASON_CD,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 20, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?), SOLD_OUT_AT = NULL WHERE STOCK_ID = ?",
                NOW.minusDays(30), BSN_STOCK);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedger);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID >= 9600");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID >= 9600");
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExc);
        jdbc.update("DELETE FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ?", maxRecon);
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxPlan);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        restoreRows("INV_STOCK", "STOCK_ID", savedStocks);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 실사 조정

    @Test
    @DisplayName("실사 조정: 현장 발견 등록·덧붙임 → 파손 −1·조정 완료 → 같은 예외 재조정 409, 화면 수량 불일치 409, 부호 오류 400, 초과 발견 +1")
    void adjustBasics() {
        var r1 = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "B-01 선반 코트 1장 찢어짐"));
        assertThat(r1.created()).isTrue();
        var r2 = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "같은 선반 얼룩 1장 더"));
        assertThat(r2.created()).isFalse();
        assertThat(r2.exception().stockExceptionId).isEqualTo(r1.exception().stockExceptionId);
        assertThat(r2.exception().handlingCn).contains("찢어짐").contains("얼룩");
        assertError(() -> as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, ICH, "x")), ErrorCode.STOCK_ADJUST_INPUT_INVALID);
        long e = r1.exception().stockExceptionId;

        assertError(() -> as(22, () -> stocktake.adjust(e, req(-1, 0, "DAMAGE", 19, 0, null))), ErrorCode.STOCK_ADJUST_QTY_CHANGED);
        assertError(() -> as(22, () -> stocktake.adjust(e, req(1, 0, "DAMAGE", 20, 0, null))), ErrorCode.STOCK_ADJUST_INPUT_INVALID);
        assertError(() -> as(22, () -> stocktake.adjust(e, req(-1, 0, "BROKEN", 20, 0, null))), ErrorCode.STOCK_ADJUST_INPUT_INVALID);
        var a = as(22, () -> stocktake.adjust(e, req(-2, 0, "DAMAGE", 20, 0, null)));
        assertThat(a.approved()).isFalse();
        assertThat(a.exception().stockExceptionStatusCd).isEqualTo("ADJUSTED");
        assertThat(a.exception().processedByAdminUserId).isEqualTo(22L);
        assertThat(qty("NORMAL_QTY", BSN_STOCK)).isEqualTo(18);
        assertThat(jdbc.queryForMap("SELECT STOCK_LEDGER_REASON_CD R, ADJUSTMENT_DETAIL_REASON_CD D, LEDGER_KEY_VAL K, NORMAL_DELTA_QTY N, REQUESTED_BY_ADMIN_USER_ID Q,"
                + " APPROVED_BY_ADMIN_USER_ID A, APPROVAL_THRESHOLD_QTY T, STOCK_EXCEPTION_ID E FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = ?", a.stockLedgerId()))
                .containsEntry("R", "STOCKTAKE_ADJUSTMENT").containsEntry("D", "DAMAGE").containsEntry("K", "STOCKTAKE_ADJUSTMENT:EXC:" + e + ":" + BSN_STOCK)
                .containsEntry("N", -2).containsEntry("A", null).containsEntry("T", 10);
        assertError(() -> as(22, () -> stocktake.adjust(e, req(-1, 0, "DAMAGE", 18, 0, null))), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);

        // 다시 찾음: 새 현장 발견 → 초과 발견 +1, 정상 1장을 불량으로 옮기는 입력 오류 정정
        long e2 = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "찾음")).exception().stockExceptionId;
        as(22, () -> stocktake.adjust(e2, req(1, 0, "FOUND", 18, 0, null)));
        long e3 = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "불량 분류 누락")).exception().stockExceptionId;
        as(22, () -> stocktake.adjust(e3, req(-1, 1, "INPUT_ERROR", 19, 0, null)));
        assertThat(qty("NORMAL_QTY", BSN_STOCK)).isEqualTo(18);
        assertThat(qty("DEFECTIVE_QTY", BSN_STOCK)).isEqualTo(1);
    }

    @Test
    @DisplayName("실사 조정 승인과 확보 보호: 기준 10 초과는 승인 필요 409·자기 승인 400·지정하면 승인 관리자 기록, 정상 < 예약 + 할당이면 409")
    void adjustApprovalAndProtection() {
        long e = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "선반 비어 있음")).exception().stockExceptionId;
        assertError(() -> as(22, () -> stocktake.adjust(e, req(-12, 0, "LOSS", 20, 0, null))), ErrorCode.STOCK_APPROVAL_REQUIRED);
        assertError(() -> as(22, () -> stocktake.adjust(e, req(-12, 0, "LOSS", 20, 0, 22L))), ErrorCode.STOCK_SELF_APPROVAL);
        var a = as(21, () -> stocktake.adjust(e, req(-12, 0, "LOSS", 20, 0, 22L)));
        assertThat(a.approved()).isTrue();
        assertThat(jdbc.queryForMap("SELECT REQUESTED_BY_ADMIN_USER_ID Q, APPROVED_BY_ADMIN_USER_ID A FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = ?", a.stockLedgerId()))
                .containsEntry("Q", 22L).containsEntry("A", 21L);
        assertThat(a.exception().processedByAdminUserId).isEqualTo(22L);

        // 이천 현재고 1: 정상 23, 불량 1, 할당 2 → 정상을 예약 + 할당보다 1 아래로 내리면 409
        long e2 = as(21, () -> stocktake.registerFieldDiscovery(ICH_STOCK, ICH, "실사")).exception().stockExceptionId;
        int normal = qty("NORMAL_QTY", ICH_STOCK), held = qty("RESERVED_QTY", ICH_STOCK) + qty("ALLOCATED_QTY", ICH_STOCK);
        assertError(() -> as(21, () -> stocktake.adjust(e2, req(held - normal - 1, 0, "LOSS", normal, qty("DEFECTIVE_QTY", ICH_STOCK), 22L))), ErrorCode.STOCK_NOT_ENOUGH);
        assertThat(qty("NORMAL_QTY", ICH_STOCK)).isEqualTo(normal);
    }

    @Test
    @DisplayName("피킹 결품 조정 완료 (STB-121): 원장이 있을 때만 닫고 재고·원장은 그대로, 줄이는 실사 조정은 409, 다시 닫으면 409, 뒤에 찾으면 새 현장 발견으로 되돌림")
    void pickShortageClose() {
        long plain = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "선반이 비어 보임")).exception().stockExceptionId;
        assertError(() -> as(22, () -> exceptions.closePickShortage(plain, List.of("A-01-02", " A-01-03 ", "A-01-02"), "없음", 0)), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);   // 재고를 뺀 원장이 없음

        int before = qty("NORMAL_QTY", ICH_STOCK);
        long e = pickShortage(9611, "DLV_PICK:9611:S19A0001");
        assertThat(qty("NORMAL_QTY", ICH_STOCK)).isEqualTo(before - 1);
        assertError(() -> as(21, () -> stocktake.adjust(e, req(-1, 0, "LOSS", before - 1, qty("DEFECTIVE_QTY", ICH_STOCK), null))), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);
        assertThat(exceptions.detail(e).pickShortageQty).isEqualTo(1);
        assertThat(exceptions.detail(plain).pickShortageQty).isZero();
        assertError(() -> as(21, () -> exceptions.close(e, Close.NO_ADJUSTMENT, "조정 없음", exceptions.detail(e).rowVer)), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);   // 이미 뺀 것을 "조정 없음"으로 적지 않는다
        String stock = stock(), ledger = ledgerCount();
        long ver = exceptions.detail(e).rowVer;
        assertError(() -> as(21, () -> exceptions.closePickShortage(e, List.of("A-01-02", " A-01-03 ", "A-01-02"), " ", ver)), ErrorCode.STOCK_EXCEPTION_INPUT_INVALID);
        for (List<String> bad : java.util.Arrays.asList(null, List.<String>of(), List.of(" "), List.of("A".repeat(21)), List.of("A]")))
            assertError(() -> as(21, () -> exceptions.closePickShortage(e, bad, "없음", ver)), ErrorCode.STOCK_EXCEPTION_INPUT_INVALID);
        jdbc.update("UPDATE INV_STOCK_EXCEPTION SET HANDLING_CN = RPAD(HANDLING_CN, 667, '.') WHERE STOCK_EXCEPTION_ID = ?", e);   // 앞 내용이 꽉 차도 종결 사유와 위치는 남는다
        var v = as(21, () -> exceptions.closePickShortage(e, List.of("A-01-02", " A-01-03 ", "A-01-02"), "A-01 전체를 다시 셈", ver));
        assertThat(v.stockExceptionStatusCd).isEqualTo("ADJUSTED");
        assertThat(v.processedByAdminUserId).isEqualTo(21L);
        assertThat(v.handlingCn).contains("피킹 결품 1개").contains("[위치 A-01-02, A-01-03]").contains("A-01 전체를 다시 셈");
        assertThat(stock()).isEqualTo(stock);
        assertThat(ledgerCount()).isEqualTo(ledger);
        assertError(() -> as(21, () -> exceptions.closePickShortage(e, List.of("A-01-02", " A-01-03 ", "A-01-02"), "또", v.rowVer)), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);
        assertError(() -> as(21, () -> stocktake.adjust(e, req(1, 0, "FOUND", before - 1, qty("DEFECTIVE_QTY", ICH_STOCK), null))), ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT);

        long again = as(21, () -> stocktake.registerFieldDiscovery(ICH_STOCK, ICH, "뒤에 찾음")).exception().stockExceptionId;
        as(21, () -> stocktake.adjust(again, req(1, 0, "FOUND", before - 1, qty("DEFECTIVE_QTY", ICH_STOCK), null)));
        assertThat(qty("NORMAL_QTY", ICH_STOCK)).isEqualTo(before);
    }

    // ---------------------------------------------------------------- 관리자 정정

    @Test
    @DisplayName("관리자 정정: 판정 불일치 409, 확보 행만(N) → 조정 완료, 현재고 반영(Y)은 승인 필요·자기 승인 400·승인하면 예약 −1, 이력 칸(판정 숫자·생성·승인 관리자)")
    void commitmentCorrection() {
        inTx(() -> commitments.reserve(List.of(new ReserveLine(9601, 1, 1), new ReserveLine(9602, 1, 1))));
        long c1 = commitmentId(9601), c2 = commitmentId(9602);
        int base = qty("RESERVED_QTY", ICH_STOCK) - 2;
        jdbc.update("UPDATE INV_STOCK SET RESERVED_QTY = RESERVED_QTY + 5 WHERE STOCK_ID = ?", ICH_STOCK);
        reconService.recon();
        long e = jdbc.queryForObject("SELECT STOCK_EXCEPTION_ID FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ? AND STOCK_EXCEPTION_TYPE_CD = 'INTERNAL_RECONCILIATION_COMMITMENT'"
                + " AND RECONCILIATION_BUCKET_CD = 'RESERVED'", Long.class, maxExc);

        assertError(() -> as(21, () -> stocktake.correct(e, c1, "취소 주문의 남은 예약", null)), ErrorCode.STOCK_CORRECTION_MISMATCH);
        assertError(() -> as(21, () -> stocktake.correct(e, 999_999, "없는 확보", null)), ErrorCode.STOCK_ADJUST_INPUT_INVALID);

        // 장부 = 이 행을 뺀 합계 → 확보 행만 닫음 (반영 N, 승인 없음)
        jdbc.update("UPDATE INV_STOCK SET RESERVED_QTY = ? WHERE STOCK_ID = ?", base + 1, ICH_STOCK);
        var n = as(21, () -> stocktake.correct(e, c1, "장부에 없던 예약 행", null));
        assertThat(n.bucketQtyReducedYn()).isEqualTo("N");
        assertThat(n.exceptionClosed()).isTrue();
        assertThat(n.exception().stockExceptionStatusCd).isEqualTo("ADJUSTED");
        assertThat(qty("RESERVED_QTY", ICH_STOCK)).isEqualTo(base + 1);
        assertThat(jdbc.queryForObject("SELECT STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID = ?", String.class, c1)).isEqualTo("CLOSED");
        assertThat(jdbc.queryForMap("SELECT BUCKET_QTY_REDUCED_YN Y, CHECKED_BUCKET_QTY B, OTHER_ACTIVE_COMMITTED_QTY O, APPROVED_BY_ADMIN_USER_ID A, EVENT_KEY_VAL K"
                + " FROM INV_STOCK_COMMITMENT_EVENT WHERE STOCK_COMMITMENT_ID = ?", c1))
                .containsEntry("Y", "N").containsEntry("B", base + 1).containsEntry("O", base + 1).containsEntry("A", null)
                .containsEntry("K", "RECON:" + e + ":" + c1);

        // 같은 대상의 새 확인 중 예외 (앞 예외를 복사), 장부 = 이 행을 포함한 합계 → 현재고도 줄임 (반영 Y, 승인 필요)
        jdbc.update("INSERT INTO INV_STOCK_EXCEPTION (STOCK_EXCEPTION_TYPE_CD, STOCK_ID, STOCK_EXCEPTION_STATUS_CD, DETECTED_AT, FIRST_RECONCILIATION_RUN_ID,"
                + " LAST_RECONCILIATION_RUN_ID, RECONCILIATION_BUCKET_CD, RECONCILIATION_DT, FIRST_BOOK_QTY, FIRST_COMPARED_QTY, LAST_BOOK_QTY, LAST_COMPARED_QTY, ROW_VER,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) SELECT STOCK_EXCEPTION_TYPE_CD, STOCK_ID, 'CHECKING', DETECTED_AT, FIRST_RECONCILIATION_RUN_ID,"
                + " LAST_RECONCILIATION_RUN_ID, RECONCILIATION_BUCKET_CD, RECONCILIATION_DT, FIRST_BOOK_QTY, FIRST_COMPARED_QTY, LAST_BOOK_QTY, LAST_COMPARED_QTY, 0,"
                + " 'BATCH', 'INV_RECON', CREATED_AT FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = ?", e);
        long e2 = jdbc.queryForObject("SELECT MAX(STOCK_EXCEPTION_ID) FROM INV_STOCK_EXCEPTION", Long.class);
        assertError(() -> as(21, () -> stocktake.correct(e2, c2, "중복 예약 행", null)), ErrorCode.STOCK_APPROVAL_REQUIRED);
        assertError(() -> as(21, () -> stocktake.correct(e2, c2, "중복 예약 행", 21L)), ErrorCode.STOCK_SELF_APPROVAL);
        var y = as(22, () -> stocktake.correct(e2, c2, "중복 예약 행", 21L));
        assertThat(y.bucketQtyReducedYn()).isEqualTo("Y");
        assertThat(y.exceptionClosed()).isTrue();
        assertThat(y.exception().processedByAdminUserId).isEqualTo(21L);
        assertThat(qty("RESERVED_QTY", ICH_STOCK)).isEqualTo(base);
        assertThat(jdbc.queryForMap("SELECT BUCKET_QTY_REDUCED_YN Y, CHECKED_BUCKET_QTY B, OTHER_ACTIVE_COMMITTED_QTY O, APPROVED_BY_ADMIN_USER_ID A, CREATED_BY C"
                + " FROM INV_STOCK_COMMITMENT_EVENT WHERE STOCK_COMMITMENT_ID = ?", c2))
                .containsEntry("Y", "Y").containsEntry("B", base + 1).containsEntry("O", base).containsEntry("A", 22L).containsEntry("C", "21");
    }

    @Test
    @DisplayName("분실 정리 승인: 15장 출발·3장 도착 → 분실 12는 승인 필요 409, 승인 관리자가 요청 관리자를 지정하면 정리·원장에 승인 관리자")
    void transferLossApproval() {
        TransferView t = as(22, () -> transfers.register(1, BSN, ICH, 15, LocalDate.of(2026, 12, 8)));
        as(22, () -> transfers.dispatch(t.inboundPlanId(), 15));
        as(21, () -> transfers.arrive(t.inboundPlanId(), 3, 0, UUID.randomUUID().toString()));
        as(21, () -> transfers.close(t.inboundPlanId()));
        assertError(() -> as(21, () -> transfers.settleLoss(t.inboundPlanId(), "운송사 분실 확인", null)), ErrorCode.TRANSFER_LOSS_APPROVAL_REQUIRED);
        var loss = as(22, () -> transfers.settleLoss(t.inboundPlanId(), "운송사 분실 확인", 21L));
        assertThat(loss.transfer().lostQty()).isEqualTo(12);
        assertThat(jdbc.queryForMap("SELECT REQUESTED_BY_ADMIN_USER_ID Q, APPROVED_BY_ADMIN_USER_ID A FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = ?", loss.ledgerIds().get(1)))
                .containsEntry("Q", 21L).containsEntry("A", 22L);
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 같은 현장 발견 예외에 조정 두 건 동시 → 현재고·예외 잠금으로 차례로, 하나만 조정·다른 하나는 409")
    void concurrentAdjust() throws Exception {
        long e = as(22, () -> stocktake.registerFieldDiscovery(BSN_STOCK, BSN, "파손")).exception().stockExceptionId;
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Callable<String> job = () -> { go.await(); return outcome(() -> as(22, () -> stocktake.adjust(e, req(-1, 0, "DAMAGE", 20, 0, null)))); };
            Future<String> a = ex.submit(job), b = ex.submit(job);
            go.countDown();
            assertThat(List.of(a.get(60, TimeUnit.SECONDS), b.get(60, TimeUnit.SECONDS))).containsExactlyInAnyOrder("OK", "STOCK_EXCEPTION_STATE_CONFLICT");
        } finally {
            ex.shutdownNow();
        }
        assertThat(qty("NORMAL_QTY", BSN_STOCK)).isEqualTo(19);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE STOCK_EXCEPTION_ID = ?", Integer.class, e)).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 피킹 결품 닫기 두 건 → 하나만, 닫기와 찾음 조정 → 하나만, 닫기와 새 결품 → 새 결품이 닫힌 예외에 묻히지 않고 재고는 결품 수만큼만 준다")
    void concurrentPickShortageClose() throws Exception {
        int start = qty("NORMAL_QTY", ICH_STOCK), def = qty("DEFECTIVE_QTY", ICH_STOCK);
        long e1 = pickShortage(9621, "DLV_PICK:9621:S19B0001");
        long v1 = exceptions.detail(e1).rowVer;
        assertThat(both(() -> as(21, () -> exceptions.closePickShortage(e1, List.of("A-01-02", " A-01-03 ", "A-01-02"), "없음", v1)), () -> as(22, () -> exceptions.closePickShortage(e1, List.of("A-01-02", " A-01-03 ", "A-01-02"), "없음", v1))))
                .containsExactlyInAnyOrder("OK", "STOCK_EXCEPTION_STATE_CONFLICT");
        assertThat(qty("NORMAL_QTY", ICH_STOCK)).isEqualTo(start - 1);

        long e2 = pickShortage(9622, "DLV_PICK:9622:S19B0002");
        long v2 = exceptions.detail(e2).rowVer;
        List<String> r = both(() -> as(21, () -> exceptions.closePickShortage(e2, List.of("A-01-02", " A-01-03 ", "A-01-02"), "없음", v2)), () -> as(21, () -> stocktake.adjust(e2, req(1, 0, "FOUND", start - 2, def, null))));
        assertThat(r).filteredOn("OK"::equals).hasSize(1);
        assertThat(r).filteredOn("STOCK_EXCEPTION_STATE_CONFLICT"::equals).hasSize(1);
        assertThat(qty("NORMAL_QTY", ICH_STOCK)).isEqualTo("OK".equals(r.get(0)) ? start - 2 : start - 1);

        int base = qty("NORMAL_QTY", ICH_STOCK);
        long e3 = pickShortage(9623, "DLV_PICK:9623:S19B0003");
        long v3 = exceptions.detail(e3).rowVer;
        allocate(9624);
        List<String> n = both(() -> as(21, () -> exceptions.closePickShortage(e3, List.of("A-01-02", " A-01-03 ", "A-01-02"), "없음", v3)), () -> shortage(9624, "DLV_PICK:9624:S19B0004"));
        assertThat(n.get(1)).isEqualTo("OK");
        assertThat(n.get(0)).isIn("OK", "ROW_VERSION_CONFLICT");
        assertThat(qty("NORMAL_QTY", ICH_STOCK)).isEqualTo(base - 2);
        // 새 결품은 언제나 확인 중인 예외에 남는다: 먼저 닫혔으면 새 예외, 아니면 같은 예외
        assertThat(jdbc.queryForObject("SELECT x.STOCK_EXCEPTION_STATUS_CD FROM INV_STOCK_LEDGER l JOIN INV_STOCK_EXCEPTION x ON x.STOCK_EXCEPTION_ID = l.STOCK_EXCEPTION_ID"
                + " WHERE l.LEDGER_KEY_VAL = ?", String.class, "DLV_PICK:9624:S19B0004:" + ICH_STOCK)).isEqualTo("CHECKING");
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 재고 조정 권한 없는 MD 403, 이천 담당의 부산 등록 403, 부산 담당 등록 201·조정 200, 승인 권한 없이 요청 관리자 지정 403")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String reg = "{\"stockId\": 6, \"warehouseId\": 2, \"handlingCn\": \"파손 1장\"}";
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(post("/api/admin/stock-exceptions")).contentType(MediaType.APPLICATION_JSON).content(reg))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login ich = login("wh.ich", 21);
        mvc.perform(ich.with(post("/api/admin/stock-exceptions")).contentType(MediaType.APPLICATION_JSON).content(reg))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login bsn = login("wh.bsn", 22);
        MvcResult r = mvc.perform(bsn.with(post("/api/admin/stock-exceptions")).contentType(MediaType.APPLICATION_JSON).content(reg))
                .andExpect(status().isCreated()).andReturn();
        long e = Long.parseLong(r.getResponse().getContentAsString().replaceAll(".*\"stockExceptionId\":(\\d+).*", "$1"));
        String url = "/api/admin/stock-exceptions/" + e + "/stocktake-adjustment";
        mvc.perform(bsn.with(post(url)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"normalDelta\": -12, \"defectiveDelta\": 0, \"reasonCd\": \"LOSS\", \"expectedNormalQty\": 20, \"expectedDefectiveQty\": 0,"
                                + " \"noteCn\": \"분실\", \"requestedByAdminUserId\": 21}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(bsn.with(post(url)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"normalDelta\": -1, \"defectiveDelta\": 0, \"reasonCd\": \"DAMAGE\", \"expectedNormalQty\": 20, \"expectedDefectiveQty\": 0,"
                                + " \"noteCn\": \"파손 폐기\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.exception.stockExceptionStatusCd").value("ADJUSTED"));
        long pick = pickShortage(9631, "DLV_PICK:9631:S19C0001");
        String body = "{\"locations\": [\"A-01-02\"], \"handlingCn\": \"다시 찾아도 없음\", \"rowVer\": " + exceptions.detail(pick).rowVer + "}";
        mvc.perform(bsn.with(post("/api/admin/stock-exceptions/" + pick + "/pick-shortage-close")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(ich.with(post("/api/admin/stock-exceptions/" + pick + "/pick-shortage-close")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stockExceptionStatusCd").value("ADJUSTED"));
        // 끝난 작업만 1행씩: 403·400과 같은 키의 재전송은 남지 않는다
        assertThat(works()).containsExactly("현장 발견 등록:INV_STOCK_EXCEPTION", "실사 조정:INV_STOCK_EXCEPTION", "피킹 결품 조정 완료:INV_STOCK_EXCEPTION");
    }

    // ---------------------------------------------------------------- 도우미

    private static AdjustRequest req(int normal, int defective, String reason, int expNormal, int expDefective, Long requested) {
        return new AdjustRequest(normal, defective, reason, expNormal, expDefective, "실사 결과", requested);
    }

    private void allocate(long orderItemId) {
        inTx(() -> { commitments.reserve(List.of(new ReserveLine(orderItemId, 1, 1))); commitments.allocate(List.of(orderItemId)); return null; });
    }

    private void shortage(long orderItemId, String key) {
        as(21, () -> inTx(() -> { commitments.release(List.of(new ReleaseLine(orderItemId, 1, key)), ReleaseReason.OUT_OF_STOCK); return null; }));
    }

    /** 이천 현재고 1에서 1개 피킹 결품. 원장이 가리키는 현장 발견 예외 ID */
    private long pickShortage(long orderItemId, String key) {
        allocate(orderItemId);
        shortage(orderItemId, key);
        return jdbc.queryForObject("SELECT STOCK_EXCEPTION_ID FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL = ?", Long.class, key + ":" + ICH_STOCK);
    }

    private String stock() {
        return jdbc.queryForMap("SELECT NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = ?", ICH_STOCK).toString();
    }

    private String ledgerCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER", String.class);
    }

    private static List<String> both(Runnable x, Runnable y) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<String> a = ex.submit(() -> { go.await(); return outcome(x); }), b = ex.submit(() -> { go.await(); return outcome(y); });
            go.countDown();
            return List.of(a.get(60, TimeUnit.SECONDS), b.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    private long commitmentId(long orderItemId) {
        return jdbc.queryForObject("SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ?", Long.class, orderItemId);
    }

    private <T> T inTx(Supplier<T> work) {
        return new TransactionTemplate(tm).execute(s -> work.get());
    }

    private int qty(String col, long id) {
        return jdbc.queryForObject("SELECT " + col + " FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, id);
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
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
        } catch (com.shop.common.persistence.RowVersionConflictException e) {
            return "ROW_VERSION_CONFLICT";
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

    /** 이 시험이 남긴 작업 로그: 작업:대상 테이블 (SY-7 A, STB-85) */
    private List<String> works() {
        return jdbc.queryForList("SELECT CONCAT(REFERENCE_JSON ->> '$.\"작업\"', ':', TARGET_TABLE_NM) FROM SYS_ADMIN_ACTION_LOG"
                + " WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
