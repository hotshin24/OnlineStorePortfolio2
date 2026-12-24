package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.product.service.StyleAdminService;
import com.shop.product.service.StyleAdminService.Basic;
import com.shop.product.service.StyleAdminService.ColorInput;
import com.shop.product.service.StyleAdminService.ContentInput;
import com.shop.product.service.StyleAdminService.Created;
import com.shop.product.service.StyleAdminService.Decided;
import com.shop.product.service.StyleAdminService.Saved;
import com.shop.product.service.StyleAdminService.SkuInput;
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
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.sql.Statement;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 스타일 등록·검수 (구현 IM-177 A~IM-188 A). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 배치는 직접 부른다.
 * 테스트 데이터: 브랜드 1 MW(사용 중)·3 MWA(중지), 시즌 4 27SS(발급 마감 2027-04-30)·1 26FW(마감 2026-10-31), 소분류 27 카디건(필수 속성 CLOSURE_TYPE,
 * 중분류 니트 KN), 표준 컬러 3 NV·1 BK(사용 중)·6 DN(중지). MD 7 md.kim(브랜드 1·2, 작성), 9 qa.park(전체, 승인), 3 plan.lee(전체, 작성·승인),
 * 12 md.choi(브랜드 3만), 21 wh.ich(스타일 권한 없음). 모두 커밋되므로 끝나면 넣은 행을 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StyleAdminTest.Clocks.class})
class StyleAdminTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime SALE = LocalDateTime.of(2026, 12, 8, 10, 0);
    static final long MD = 7, APPROVER = 9, PLANNER = 3, BRAND = 1, SEASON = 4, CARDIGAN = 27;
    static final String PW = "Shop!Pass2026";
    static final long[] ADMINS = {7, 9, 12, 21};

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired StyleAdminService styles;
    @Autowired PriceChangeService prices;
    @Autowired PriceBatchService priceBatch;
    @Autowired ProductDisplayBatchService displayBatch;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxStyle, maxColor, maxSku, maxHist, maxStatus, maxPrice, maxReq, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedAdmins, savedColors;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxStyle = max("STYLE_ID", "PRD_STYLE");
        maxColor = max("STYLE_COLOR_ID", "PRD_STYLE_COLOR");
        maxSku = max("SKU_ID", "PRD_SKU");
        maxHist = max("STYLE_DISPLAY_CONTENT_HIST_ID", "PRD_STYLE_DISPLAY_CONTENT_HIST");
        maxStatus = max("STATUS_HIST_ID", "SYS_STATUS_HIST");
        maxPrice = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        savedColors = jdbc.queryForList("SELECT COLOR_ID, FIRST_USED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM PRD_COLOR");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 9, 12, 21)");
    }

    @AfterEach
    void restore() {
        // 스타일 ↔ 가격 이력은 서로 FK라 한 연결에서 FK 검사를 끄고 지운다
        jdbc.execute((ConnectionCallback<Object>) con -> {
            try (Statement s = con.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                s.execute("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID > " + maxHist);
                s.execute("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > " + maxPrice);
                s.execute("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > " + maxReq);
                s.execute("DELETE FROM INV_STOCK WHERE SKU_ID > " + maxSku);
                s.execute("DELETE FROM PRD_SKU WHERE SKU_ID > " + maxSku);
                s.execute("DELETE FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID > " + maxColor);
                s.execute("DELETE FROM PRD_STYLE_CONTENT WHERE STYLE_ID > " + maxStyle);
                s.execute("DELETE FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID > " + maxStyle);
                s.execute("DELETE FROM PRD_STYLE WHERE STYLE_ID > " + maxStyle);
                s.execute("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > " + maxStatus);
                s.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            return null;
        });
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL, CURRENT_BATCH_RUN_ID = NULL WHERE CURRENT_BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        for (Map<String, Object> r : savedColors)
            jdbc.update("UPDATE PRD_COLOR SET FIRST_USED_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE COLOR_ID = ?",
                    r.get("FIRST_USED_AT"), r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("COLOR_ID"));
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, LAST_AUTHENTICATION_FAILED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"), r.get("LAST_AUTHENTICATION_FAILED_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
    }

    // ---------------------------------------------------------------- 서비스 사례

    @Test
    @DisplayName("등록 → 검수 요청 400(빠진 항목) → 반려 → 재요청 → 가격 없음 409 → 최초 가격 → 승인 → 공개 배치가 승인 근거를 씀")
    void fullFlow() {
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(null)));
        assertThat(c.styleNo()).isEqualTo("MW27SSKN001");
        long id = c.styleId();
        assertThat(jdbc.queryForObject("SELECT BOX_SIZE_CD FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = ?", String.class, id))
                .isEqualTo(jdbc.queryForObject("SELECT DEFAULT_BOX_SIZE_CD FROM PRD_CATEGORY WHERE CATEGORY_ID = ?", String.class, CARDIGAN));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", Integer.class, id)).isEqualTo(1);

        Saved nv = as(MD, () -> styles.addColor(MD, id, color(3L, null, "네이비")));
        as(MD, () -> styles.addSku(MD, nv.id(), sku("M", null, null)));
        Saved l = as(MD, () -> styles.addSku(MD, nv.id(), sku("L", null, "8801234567893")));
        // SKU를 등록하면 창고마다 수량 0 현재고 행 (재고 2-2 A, 구현 IM-620 A)
        assertThat(jdbc.queryForList("SELECT CONCAT(WAREHOUSE_ID, ':', STYLE_COMPOSITION_TYPE_CD, ':', PHYSICAL_TOTAL_QTY, ':', SAFETY_STOCK_QTY) FROM INV_STOCK WHERE SKU_ID = ? ORDER BY WAREHOUSE_ID",
                String.class, l.id())).containsExactly("1:SINGLE:0:2", "2:SINGLE:0:2");
        assertThat(jdbc.queryForObject("SELECT SKU_NO FROM PRD_SKU WHERE SKU_ID = ?", String.class, l.id())).isEqualTo("MW27SSKN001-NV-L");
        assertError(() -> as(MD, () -> styles.addSku(MD, nv.id(), sku("W30", null, null))), ErrorCode.STYLE_INPUT_INVALID);
        assertError(() -> as(MD, () -> styles.addSku(MD, nv.id(), sku("S", null, "8801234567890"))), ErrorCode.STYLE_INPUT_INVALID);

        assertError(() -> as(MD, () -> styles.requestInspection(MD, id, 0)), ErrorCode.STYLE_STATE_CONFLICT);   // 기획 단계
        assertError(() -> as(MD, () -> styles.changeStage(MD, id, 0, "PRE_LAUNCH_CANCELED")), ErrorCode.STYLE_INPUT_INVALID);
        Saved st = as(MD, () -> styles.changeStage(MD, id, 0, "SALES_REGISTRATION"));
        assertError(() -> as(MD, () -> styles.changeStage(MD, id, st.rowVer(), "PRODUCTION")), ErrorCode.STYLE_STATE_CONFLICT);

        BusinessException e = assertError(() -> as(MD, () -> styles.requestInspection(MD, id, st.rowVer())), ErrorCode.STYLE_INSPECTION_INCOMPLETE);
        assertThat(e.properties().get("missing").toString()).contains("판매 시작 일시", "제조자", "고시 항목", "필수 상세 속성 CLOSURE_TYPE", "실측 M", "실측 L");

        Saved b = as(MD, () -> styles.updateBasic(MD, id, st.rowVer(), basic(SALE)));
        as(MD, () -> styles.updateContent(MD, id, content(0, "{\"CLOSURE_TYPE\": \"BUTTON\"}")));
        Saved req = as(MD, () -> styles.requestInspection(MD, id, b.rowVer()));
        assertThat(style(id).get("REGISTRATION_STATUS_CD")).isEqualTo("REVIEW_REQUESTED");
        assertError(() -> as(MD, () -> styles.updateBasic(MD, id, req.rowVer(), basic(SALE))), ErrorCode.STYLE_NOT_EDITABLE);

        as(APPROVER, () -> styles.reject(APPROVER, id, "고시 세탁방법 누락"));
        Map<String, Object> rej = jdbc.queryForMap("SELECT * FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = ? AND AFTER_STATUS_CD = 'REJECTED'", id);
        assertThat(rej.get("STATUS_CHANGE_REASON_CN")).isEqualTo("고시 세탁방법 누락");
        assertThat(rej.get("CREATED_BY")).isEqualTo("9");
        long rv = l(style(id).get("ROW_VER"));
        as(MD, () -> styles.requestInspection(MD, id, rv));

        assertError(() -> as(MD, () -> styles.approve(MD, id, null)), ErrorCode.STYLE_SELF_APPROVAL);
        assertError(() -> as(APPROVER, () -> styles.approve(APPROVER, id, null)), ErrorCode.STYLE_PRICE_NOT_READY);

        initialPrice(id, 89_000);
        Decided d = as(APPROVER, () -> styles.approve(APPROVER, id, "승인"));
        assertThat(d.published()).isFalse();   // 판매 시작(공개) 12-08 10:00 전
        assertThat(style(id).get("FIRST_REGISTRATION_APPROVED_AT")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT FIRST_APPROVED_AT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", LocalDateTime.class, nv.id()))
                .isEqualTo(style(id).get("FIRST_REGISTRATION_APPROVED_AT"));
        long approval = jdbc.queryForObject("SELECT MAX(STATUS_HIST_ID) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = ?"
                + " AND AFTER_STATUS_CD = 'APPROVED'", Long.class, id);

        clock.set(SALE.plusMinutes(1));
        displayBatch.startDisplay();
        assertThat(style(id).get("FIRST_DISPLAYED_AT")).isNotNull();
        List<Map<String, Object>> hs = jdbc.queryForList("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?", id);
        assertThat(hs).isNotEmpty().allSatisfy(h -> {
            assertThat(l(h.get("APPROVAL_STATUS_HIST_ID"))).isEqualTo(approval);
            assertThat(l(h.get("APPROVED_BY_ADMIN_USER_ID"))).isEqualTo(APPROVER);
        });

        // 승인 뒤 나중 컬러 (PC-135 A, IM-184 A)
        Saved bk = as(MD, () -> styles.addColor(MD, id, color(1L, null, "블랙")));
        as(MD, () -> styles.addSku(MD, bk.id(), sku("M", null, null)));
        assertError(() -> as(MD, () -> styles.approveColor(MD, bk.id(), null)), ErrorCode.STYLE_SELF_APPROVAL);
        Decided cd = as(APPROVER, () -> styles.approveColor(APPROVER, bk.id(), null));
        assertThat(cd.published()).isTrue();
        assertThat(jdbc.queryForObject("SELECT FIRST_DISPLAYED_AT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", LocalDateTime.class, bk.id())).isNotNull();
        long colorApproval = jdbc.queryForObject("SELECT MAX(STATUS_HIST_ID) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE_COLOR' AND TARGET_ROW_ID = ?",
                Long.class, bk.id());
        assertThat(jdbc.queryForList("SELECT APPROVAL_STATUS_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_COLOR_ID = ?", Long.class, bk.id()))
                .isNotEmpty().containsOnly(colorApproval);

        // 승인된 컬러는 노출·정렬만: 이름을 바꾸면 409, 숨김은 됨
        long nvRv = l(jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", Long.class, nv.id()));
        assertError(() -> as(MD, () -> styles.updateColor(MD, nv.id(), color(null, nvRv, "딥 네이비"))), ErrorCode.STYLE_NOT_EDITABLE);
        ColorInput hide = new ColorInput(null, nvRv, "네이비", "N", 2, null, null, null, null, null, null, null, null, null, null, null, null, null);
        Saved hidden = as(MD, () -> styles.updateColor(MD, nv.id(), hide));
        assertThat(hidden.rowVer()).isEqualTo(nvRv + 2);
        assertThat(jdbc.queryForObject("SELECT DISPLAY_YN FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", String.class, nv.id())).isEqualTo("N");

        Map<String, Object> detail = styles.detail(id);
        assertThat((List<?>) detail.get("colors")).hasSize(2);
        assertThat((List<?>) detail.get("history")).hasSizeGreaterThanOrEqualTo(6);
    }

    private static ColorInput colorPeriod(Long colorId, Long rowVersion, String nm, LocalDateTime start, LocalDateTime end) {
        return new ColorInput(colorId, rowVersion, nm, null, null, start, end, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static SkuInput skuPeriod(String size, Long rowVersion, LocalDateTime start, LocalDateTime end) {
        return new SkuInput(size, rowVersion, null, null, null, start, end, null, null, null, null, null, null, null);
    }

    private static Basic basicPeriod(LocalDateTime start, LocalDateTime end) {
        return new Basic("울 카디건", CARDIGAN, "UNISEX", null, null, null, null, MD, start, end, null, null, null, null);
    }

    @Test
    @DisplayName("판매 기간 저장 (STB-81): 컬러와 사이즈는 상위 기간 안이어야 하고, 상품 기간은 앞당길 수 있으며 그 뒤 기간을 그대로 두면 다른 칸은 고칠 수 있다")
    void salePeriodWithinOuter() {
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basicPeriod(SALE, SALE.plusDays(30))));
        assertError(() -> as(MD, () -> styles.addColor(MD, c.styleId(), colorPeriod(3L, null, "네이비", SALE.minusDays(1), null))), ErrorCode.STYLE_INPUT_INVALID);
        assertError(() -> as(MD, () -> styles.addColor(MD, c.styleId(), colorPeriod(3L, null, "네이비", null, SALE.plusDays(31)))), ErrorCode.STYLE_INPUT_INVALID);
        Saved nv = as(MD, () -> styles.addColor(MD, c.styleId(), colorPeriod(3L, null, "네이비", SALE, SALE.plusDays(20))));
        // 상품 기간 안이어도 컬러 기간 밖이면 안 된다
        assertError(() -> as(MD, () -> styles.addSku(MD, nv.id(), skuPeriod("M", null, null, SALE.plusDays(25)))), ErrorCode.STYLE_INPUT_INVALID);
        Saved m = as(MD, () -> styles.addSku(MD, nv.id(), skuPeriod("M", null, SALE.plusDays(2), SALE.plusDays(15))));

        as(MD, () -> styles.updateBasic(MD, c.styleId(), l(style(c.styleId()).get("ROW_VER")), basicPeriod(SALE, SALE.plusDays(10))));
        assertThat(style(c.styleId()).get("SALE_END_AT")).isEqualTo(SALE.plusDays(10));
        Saved named = as(MD, () -> styles.updateColor(MD, nv.id(), colorPeriod(null, nv.rowVer(), "딥 네이비", SALE, SALE.plusDays(20))));
        Saved sameSku = as(MD, () -> styles.updateSku(MD, m.id(), skuPeriod(null, m.rowVer(), SALE.plusDays(2), SALE.plusDays(15))));
        // 기간을 바꾸면 그때의 상품 기간으로 다시 본다
        assertError(() -> as(MD, () -> styles.updateColor(MD, nv.id(), colorPeriod(null, named.rowVer(), "딥 네이비", SALE, SALE.plusDays(19)))), ErrorCode.STYLE_INPUT_INVALID);
        assertError(() -> as(MD, () -> styles.updateSku(MD, m.id(), skuPeriod(null, sameSku.rowVer(), SALE.plusDays(2), SALE.plusDays(14)))), ErrorCode.STYLE_INPUT_INVALID);
        as(MD, () -> styles.updateColor(MD, nv.id(), colorPeriod(null, named.rowVer(), "딥 네이비", SALE, SALE.plusDays(9))));
    }

    @Test
    @DisplayName("생성 검증: 발급 마감 시즌 409, 중지 브랜드·중분류·중지 컬러 400, 같은 컬러 두 번 409")
    void validation() {
        assertError(() -> as(MD, () -> styles.create(MD, BRAND, 1, basic(null))), ErrorCode.STYLE_NO_ISSUE_CLOSED);
        assertError(() -> as(MD, () -> styles.create(MD, 3, SEASON, basic(null))), ErrorCode.STYLE_INPUT_INVALID);
        Basic middle = new Basic("니트", 25L, "UNISEX", null, null, null, null, null, null, null, null, null, null, null);
        assertError(() -> as(MD, () -> styles.create(MD, BRAND, SEASON, middle)), ErrorCode.STYLE_INPUT_INVALID);
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(null)));
        assertError(() -> as(MD, () -> styles.addColor(MD, c.styleId(), color(6L, null, "데님"))), ErrorCode.STYLE_INPUT_INVALID);
        as(MD, () -> styles.addColor(MD, c.styleId(), color(3L, null, "네이비")));
        assertThatDuplicate(() -> as(MD, () -> styles.addColor(MD, c.styleId(), color(3L, null, "네이비 2"))));
        assertThat(max("STYLE_ID", "PRD_STYLE")).isEqualTo(c.styleId());
    }

    @Test
    @DisplayName("다시 낸 상품 연결(IM-837 A): 승인된 같은 브랜드 상품만, 다시 낸 상품을 고르면 맨 처음 품번을 알려 주며 400, 끊기, 승인 뒤에는 409, 상세에 이은 상품 목록")
    void originalStyle() {
        String first = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class);
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(null), first));
        long id = c.styleId();
        assertThat(l(style(id).get("ORIGINAL_STYLE_ID"))).isEqualTo(1L);
        assertThat(((List<?>) styles.detail(id).get("generations")).stream().map(g -> ((Map<?, ?>) g).get("STYLE_NO").toString()).toList())
                .containsExactly(first, c.styleNo());
        // 승인된 적 없는 상품, 없는 품번, 자기 자신, 다른 브랜드
        assertError(() -> as(MD, () -> styles.create(MD, BRAND, SEASON, basic(null), c.styleNo())), ErrorCode.STYLE_INPUT_INVALID);
        assertError(() -> as(MD, () -> styles.updateOriginal(MD, id, 0, "MW00XXXX999")), ErrorCode.STYLE_INPUT_INVALID);
        assertError(() -> as(MD, () -> styles.updateOriginal(MD, id, 0, c.styleNo())), ErrorCode.STYLE_INPUT_INVALID);
        jdbc.update("UPDATE PRD_STYLE SET BRAND_ID = 2 WHERE STYLE_ID = 1");
        try {
            assertError(() -> as(MD, () -> styles.updateOriginal(MD, id, 0, first)), ErrorCode.STYLE_INPUT_INVALID);
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET BRAND_ID = 1 WHERE STYLE_ID = 1");
        }
        // 2번이 1번을 다시 낸 상품이면 2번 대신 1번을 고르라고 알린다
        jdbc.update("UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = 1 WHERE STYLE_ID = 2");
        try {
            String second = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 2", String.class);
            assertThat(assertError(() -> as(MD, () -> styles.updateOriginal(MD, id, 0, second)), ErrorCode.STYLE_INPUT_INVALID).getMessage()).contains(first);
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = NULL WHERE STYLE_ID = 2");
        }
        Saved off = as(MD, () -> styles.updateOriginal(MD, id, 0, null));
        assertThat(style(id).get("ORIGINAL_STYLE_ID")).isNull();
        assertThat((List<?>) styles.detail(id).get("generations")).isEmpty();
        as(MD, () -> styles.updateOriginal(MD, id, off.rowVer(), first));
        assertError(() -> as(MD, () -> styles.updateOriginal(MD, 1, l(style(1).get("ROW_VER")), null)), ErrorCode.STYLE_NOT_EDITABLE);
    }

    @Test
    @DisplayName("동시성 ① 같은 시즌·중분류 품번 동시 발급: 시즌 행 잠금으로 001·002")
    void concurrentCreate() throws Exception {
        List<String> nos = run2(() -> as(MD, () -> styles.create(MD, BRAND, SEASON, basic(null))).styleNo(),
                () -> as(PLANNER, () -> styles.create(PLANNER, BRAND, SEASON, basic(null))).styleNo());
        assertThat(nos).containsExactlyInAnyOrder("MW27SSKN001", "MW27SSKN002");
    }

    @Test
    @DisplayName("동시성 ② 같은 행 버전으로 검수 요청과 기본 정보 저장: 하나만 성공, 다른 하나는 행 버전 충돌")
    void concurrentRequestAndSave() throws Exception {
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(SALE)));
        long id = c.styleId();
        Saved nv = as(MD, () -> styles.addColor(MD, id, color(3L, null, "네이비")));
        as(MD, () -> styles.addSku(MD, nv.id(), sku("M", null, null)));
        as(MD, () -> styles.updateContent(MD, id, content(0, "{\"CLOSURE_TYPE\": \"BUTTON\"}")));
        Saved st = as(MD, () -> styles.changeStage(MD, id, 0, "SALES_REGISTRATION"));
        List<String> out = run2(() -> outcome(() -> as(MD, () -> styles.requestInspection(MD, id, st.rowVer()))),
                () -> outcome(() -> as(PLANNER, () -> styles.updateBasic(PLANNER, id, st.rowVer(), basic(SALE.plusDays(1))))));
        assertThat(out).contains("OK");
        assertThat(out.stream().filter(o -> !o.equals("OK")).toList()).singleElement().isIn("ROW_VERSION", "STYLE_NOT_EDITABLE");
        assertThat(l(style(id).get("ROW_VER"))).isEqualTo(st.rowVer() + 1);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 권한 없음 403, 담당 브랜드 밖 403, 범위 밖 담당 MD 400, 생성 201 → 컬러 201 → 상세 200, MD 승인 403")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        String body = """
                {"brandId": 1, "seasonId": 4, "basic": {"styleNm": "울 카디건", "categoryId": 27, "targetGenderCd": "UNISEX", "responsibleMdAdminUserId": %s}}""";
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(post("/api/admin/styles")).contentType(MediaType.APPLICATION_JSON).content(body.formatted("7")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login choi = login("md.choi", 12);
        mvc.perform(choi.with(post("/api/admin/styles")).contentType(MediaType.APPLICATION_JSON).content(body.formatted("7")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(post("/api/admin/styles")).contentType(MediaType.APPLICATION_JSON).content(body.formatted("12")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STYLE_INPUT_INVALID"));
        MvcResult r = mvc.perform(kim.with(post("/api/admin/styles")).contentType(MediaType.APPLICATION_JSON).content(body.formatted("7")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.styleNo").value("MW27SSKN001")).andReturn();
        int id = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.styleId");
        mvc.perform(kim.with(post("/api/admin/styles/" + id + "/colors")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"colorId\": 3, \"colorDisplayNm\": \"네이비\"}"))
                .andExpect(status().isCreated());
        mvc.perform(kim.with(get("/api/admin/styles/" + id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.style.STYLE_NO").value("MW27SSKN001")).andExpect(jsonPath("$.colors.length()").value(1));
        mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/styles/" + id + "/original-style"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rowVer\": 0, \"originalStyleNo\": \""
                                + jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class) + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVer").value(1));
        mvc.perform(kim.with(post("/api/admin/styles/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(kim.with(get("/api/admin/styles")).param("keyword", "MW27SS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(1)).andExpect(jsonPath("$.items[0].STYLE_ID").value(id))
                .andExpect(jsonPath("$.items[0].BRAND_NM").exists()).andExpect(jsonPath("$.items[0].CATEGORY_PATH_NM").exists());
        // 관리자 07 (IM-595 A): 담당 브랜드 밖 스타일은 목록에 나오지 않음
        mvc.perform(choi.with(get("/api/admin/styles")).param("keyword", "MW27SS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));
        // 관리자 07 (IM-596 A, IM-598 A): 고를 값과 상세의 빠진 항목
        mvc.perform(kim.with(get("/api/admin/styles/options")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.codes.TARGET_GENDER").isArray())
                .andExpect(jsonPath("$.columns['PRD_STYLE.STYLE_STAGE_CD']").value("STYLE_STAGE"));
        mvc.perform(wh.with(get("/api/admin/styles/options")))   // 물류는 상품 조회만 있고 마스터 권한이 없어도 이름을 고른다
                .andExpect(status().isOk()).andExpect(jsonPath("$.seasons").isArray());
        mvc.perform(kim.with(get("/api/admin/styles/" + id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.priceReady").value(false)).andExpect(jsonPath("$.missing").isArray())
                .andExpect(jsonPath("$.names.CATEGORY_PATH_NM").exists());
        // 된 작업만 1행씩, 거절된 요청은 남지 않음 (STB-85)
        assertThat(actionLogs()).containsExactly("CREATE PRD_STYLE 스타일 등록", "CREATE PRD_STYLE_COLOR 컬러 추가", "UPDATE PRD_STYLE 재출시 상품 연결");
    }

    /** 이 시험이 남긴 관리자 작업 로그: 유형, 대상 테이블, 작업 (STB-85) */
    private List<String> actionLogs() {
        return jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
    }

    @Test
    @DisplayName("관리자 07: 목록은 담당 브랜드 범위·쪽 번호, 고를 값은 범위 안 브랜드·사용 중 컬러·MD, 상세는 빠진 항목·가격 준비·검수 요청자")
    void listOptionsDetail() {
        long before = styles.list(MD, new StyleAdminService.Search(null, null, null, null, null, null, null), 1, 1).totalCnt();
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(SALE)));
        StyleAdminService.Page all = styles.list(MD, new StyleAdminService.Search(null, null, null, null, null, null, null), 1, 1);
        assertThat(all.totalCnt()).isEqualTo(before + 1);
        assertThat(all.items()).hasSize(1);
        assertThat(all.items().get(0).get("STYLE_ID")).isEqualTo(c.styleId());   // 최신 먼저
        assertThat(styles.list(MD, new StyleAdminService.Search(BRAND, SEASON, "PLANNING", "DRAFT", null, MD, "MW27SS"), 1, 10).totalCnt()).isEqualTo(1);
        assertThat(styles.list(12, new StyleAdminService.Search(null, null, null, null, null, null, "MW27SS"), 1, 10).totalCnt()).isZero();

        StyleAdminService.Options o = styles.options(12);
        assertThat(o.brands()).extracting(b -> b.get("BRAND_ID")).doesNotContain(BRAND);
        StyleAdminService.Options k = styles.options(MD);
        assertThat(k.brands()).extracting(b -> b.get("BRAND_ID")).contains(BRAND);
        assertThat(k.colors()).extracting(x -> x.get("COLOR_ID")).contains(3L).doesNotContain(6L);
        assertThat(k.mds()).extracting(x -> x.get("ADMIN_USER_ID")).contains(MD).doesNotContain(21L);
        assertThat(k.codes().get("TOP_SIZE")).extracting(v -> v.get(0)).contains("M", "L");
        assertThat(k.columns()).containsEntry("PRD_STYLE_SALE_DETAIL.DELIVERY_TYPE_CD", "DELIVERY_TYPE");
        // 관리자 08: 미디어·세트 구성 컬럼 코드와 판매 중지 사유
        assertThat(k.columns()).containsEntry("PRD_STYLE_MEDIA.MEDIA_TYPE_CD", "MEDIA_TYPE").containsEntry("PRD_SET_COMPONENT.COMPONENT_ROLE_CD", "SET_COMPONENT_ROLE");
        assertThat(k.codes().get("SALE_SUSPENSION_REASON")).extracting(v -> v.get(0)).contains("QUALITY_ISSUE", "LEGAL_ISSUE");

        Map<String, Object> d = styles.detail(c.styleId());
        assertThat(d.get("missing").toString()).contains("컬러 1개 이상", "제조자", "고시 항목");
        assertThat(d.get("priceReady")).isEqualTo(false);
        assertThat(d.get("inspectionRequestedBy")).isNull();
        jdbc.update("UPDATE PRD_STYLE SET DISCOUNT_LIMIT_RT = 35 WHERE STYLE_ID = ?", c.styleId());
        assertThat(((Number) ((Map<?, ?>) styles.detail(c.styleId()).get("style")).get("DISCOUNT_LIMIT_RT")).intValue()).isEqualTo(35);   // 가격 요청 화면의 할인 한도 (STB-39)
        assertThat(((Map<?, ?>) d.get("names")).get("BRAND_NM")).isNotNull();
    }

    @Test
    @DisplayName("측정 부위가 없는 소분류(비니, FREE)는 실측을 검수 필수 조건에 넣지 않음, 측정 부위가 있으면 넣음 (IM-618 A)")
    void noMeasurementPartsNoMeasurement() {
        long beanie = jdbc.queryForObject("SELECT CATEGORY_ID FROM PRD_CATEGORY WHERE CATEGORY_PATH_KEY_VAL = 'ACC/HAT/BEANIE'", Long.class);
        assertThat(jdbc.queryForObject("SELECT SIZE_MEASUREMENT_PART_JSON FROM PRD_CATEGORY WHERE CATEGORY_ID = ?", String.class, beanie)).isNull();
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON,
                new Basic("울 비니", beanie, "UNISEX", null, null, null, null, MD, SALE, null, null, null, null, null)));
        Saved bk = as(MD, () -> styles.addColor(MD, c.styleId(), color(3L, null, "네이비")));
        as(MD, () -> styles.addSku(MD, bk.id(), sku("FREE", null, null)));
        assertThat(styles.detail(c.styleId()).get("missing").toString()).doesNotContain("실측");

        Created k = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(SALE)));   // 카디건: 측정 부위 있음
        Saved nv = as(MD, () -> styles.addColor(MD, k.styleId(), color(3L, null, "네이비")));
        as(MD, () -> styles.addSku(MD, nv.id(), sku("M", null, null)));
        assertThat(styles.detail(k.styleId()).get("missing").toString()).contains("실측 M");
    }

    // ---------------------------------------------------------------- 도우미

    private void initialPrice(long styleId, long amt) {
        LocalDateTime start = NOW.plusMinutes(1);
        as(MD, () -> prices.create(MD, new CreateInput("최초 가격", null, List.of(
                new Line("LIST_PRICE", styleId, null, null, BigDecimal.valueOf(amt), start, null, "INITIAL"),
                new Line("SALE_PRICE", styleId, null, null, BigDecimal.valueOf(amt), start, null, "INITIAL")), null)));
        clock.set(start.plusMinutes(1));
        priceBatch.applyPrices();
        clock.set(NOW.plusMinutes(5));
        assertThat(style(styleId).get("LIST_PRICE_AMT")).as("최초 가격 반영").isNotNull();
    }

    private static Basic basic(LocalDateTime saleStart) {
        return new Basic("울 카디건", CARDIGAN, "UNISEX", null, null, null, null, MD, saleStart, null, null, null, null, null);
    }

    private static ColorInput color(Long colorId, Long rowVersion, String nm) {
        return new ColorInput(colorId, rowVersion, nm, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static SkuInput sku(String size, Long rowVersion, String barcode) {
        return new SkuInput(size, rowVersion, barcode, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static ContentInput content(long rowVersion, String attrs) {
        return new ContentInput(rowVersion, "(주)모노웨이브", null, "[\"KR\"]", null, "{\"소재\": \"울 100%\"}", null,
                "{\"M\": {\"총장\": 64}, \"L\": {\"총장\": 66}}", null, null, null, null, null, null, null, null, null, null,
                null, null, null, attrs, null, null, null, null, null, null);
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
    }

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        } catch (RowVersionConflictException e) {
            return "ROW_VERSION";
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

    private static BusinessException assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    private static void assertThatDuplicate(Runnable r) {
        try {
            r.run();
        } catch (org.springframework.dao.DuplicateKeyException e) {
            return;
        }
        throw new AssertionError("UK 중복이 나지 않음");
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

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private Map<String, Object> style(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE WHERE STYLE_ID = ?", id);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }
}
