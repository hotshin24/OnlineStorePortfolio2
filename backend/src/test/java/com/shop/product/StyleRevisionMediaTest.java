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
import com.shop.product.service.StyleMediaService;
import com.shop.product.service.StyleRevisionService;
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
 * 판매 중 수정 검수·표시 버전 교체·미디어 (구현 IM-190 A~IM-200 A). 스타일은 등록 API로 만들어 공개한 뒤 쓴다.
 * 바탕: 관리자 스타일 등록·검수 테스트 (IM-177 A~IM-188 A). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 배치는 직접 부른다.
 * 테스트 데이터: 브랜드 1 MW(사용 중)·3 MWA(중지), 시즌 4 27SS(발급 마감 2027-04-30)·1 26FW(마감 2026-10-31), 소분류 27 카디건(필수 속성 CLOSURE_TYPE,
 * 중분류 니트 KN), 표준 컬러 3 NV·1 BK(사용 중)·6 DN(중지). MD 7 md.kim(브랜드 1·2, 작성), 9 qa.park(전체, 승인), 3 plan.lee(전체, 작성·승인),
 * 12 md.choi(브랜드 3만), 21 wh.ich(스타일 권한 없음). 모두 커밋되므로 끝나면 넣은 행을 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StyleRevisionMediaTest.Clocks.class})
class StyleRevisionMediaTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime SALE = LocalDateTime.of(2026, 12, 8, 10, 0);
    static final LocalDateTime BASE = SALE.plusHours(1);   // 공개 뒤 변경 기준 시각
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
    @Autowired StyleRevisionService revisions;
    @Autowired StyleMediaService media;
    @Autowired PriceChangeService prices;
    @Autowired PriceBatchService priceBatch;
    @Autowired ProductDisplayBatchService displayBatch;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxMedia, maxStyle, maxColor, maxSku, maxHist, maxStatus, maxPrice, maxReq, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedAdmins, savedColors;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxStyle = max("STYLE_ID", "PRD_STYLE");
        maxMedia = max("STYLE_MEDIA_ID", "PRD_STYLE_MEDIA");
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
                s.execute("DELETE FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID > " + maxMedia);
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

    // ---------------------------------------------------------------- 사례

    @Test
    @DisplayName("수정 검수: 운영 칸 바로 수정·상품명 409 → 요청(중복 409) → 자기 승인 409 → 승인 → 상품명 교체·철회 제한 고지 새 버전·보존 일시, 반려·철회")
    void revisionFlow() {
        long id = publishedStyle();
        Map<String, Object> name1 = open(id, null, "PRODUCT_NAME");
        // 승인 뒤 기본 정보: 판매 종료는 바로, 상품명은 409 (IM-191 A)
        long rv = l(style(id).get("ROW_VER"));
        as(MD, () -> styles.updateBasic(MD, id, rv, basicOf(id, "울 카디건", SALE, NOW.plusMonths(3))));
        assertThat(style(id).get("SALE_END_AT")).isEqualTo(NOW.plusMonths(3));
        long rv2 = l(style(id).get("ROW_VER"));
        assertError(() -> as(MD, () -> styles.updateBasic(MD, id, rv2, basicOf(id, "울 카디건 2", SALE, NOW.plusMonths(3)))), ErrorCode.STYLE_NOT_EDITABLE);
        assertError(() -> as(MD, () -> styles.updateContent(MD, id, content(contentRv(id), "{\"CLOSURE_TYPE\": \"ZIPPER\"}"))), ErrorCode.STYLE_NOT_EDITABLE);

        assertError(() -> as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput("울 카디건", null, null, null, null))),
                ErrorCode.STYLE_REVISION_INVALID);   // 바뀐 칸 없음
        assertError(() -> as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput(null, Map.of("FOO", 1), null, contentRv(id), null))),
                ErrorCode.STYLE_REVISION_INVALID);
        BusinessException miss = assertError(() -> as(MD, () -> revisions.request(MD, id,
                new StyleRevisionService.RevisionInput(null, Map.of("ITEM_NOTICE_JSON", Map.of()), null, contentRv(id), null))), ErrorCode.STYLE_INSPECTION_INCOMPLETE);
        assertThat(miss.properties().get("missing").toString()).contains("고시 항목");

        clock.set(BASE.plusDays(1));
        Map<String, Object> sale = new LinkedHashMap<>();
        sale.put("CONSUMER_WITHDRAWAL_RESTRICTION_CD", "VALUE_DECREASE_BY_USE");
        sale.put("CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN", "착용 흔적이 있으면 반품할 수 없습니다.");
        sale.put("PER_ORDER_LIMIT_QTY", 2);
        as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput("울 캐시미어 카디건",
                Map.of("SUMMARY_DESC", "가벼운 울 캐시미어 카디건"), sale, contentRv(id), saleRv(id))));
        assertThat(style(id).get("REGISTRATION_STATUS_CD")).isEqualTo("MODIFICATION_REQUESTED");
        assertThat(style(id).get("STYLE_NM")).isEqualTo("울 카디건");   // 검수 중에도 기존 내용으로 판매 (PC-25 A)
        assertError(() -> as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput("x", null, null, null, null))), ErrorCode.STYLE_STATE_CONFLICT);
        assertError(() -> as(MD, () -> revisions.approve(MD, id, null)), ErrorCode.STYLE_SELF_APPROVAL);

        clock.set(BASE.plusDays(1).plusHours(1));
        StyleRevisionService.Result r = as(APPROVER, () -> revisions.approve(APPROVER, id, "확인"));
        assertThat(r.displayHistRows()).isEqualTo(3);   // 상품명 교체, 상세 문구·철회 제한 고지 새 유형
        assertThat(style(id).get("STYLE_NM")).isEqualTo("울 캐시미어 카디건");
        assertThat(style(id).get("PENDING_REVISION_JSON")).isNull();
        assertThat(jdbc.queryForObject("SELECT PER_ORDER_LIMIT_QTY FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = ?", Integer.class, id)).isEqualTo(2);
        Map<String, Object> oldName = hist(l(name1.get("STYLE_DISPLAY_CONTENT_HIST_ID")));
        Map<String, Object> name2 = open(id, null, "PRODUCT_NAME");
        assertThat(oldName.get("DISPLAY_END_REASON_CD")).isEqualTo("REPLACED");
        assertThat(l(oldName.get("REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID"))).isEqualTo(l(name2.get("STYLE_DISPLAY_CONTENT_HIST_ID")));
        assertThat(oldName.get("DISPLAY_END_AT")).isEqualTo(name2.get("DISPLAY_START_AT"));
        assertThat(oldName.get("RETAIN_UNTIL_AT")).isEqualTo(((LocalDateTime) oldName.get("DISPLAY_END_AT")).plusMonths(6));
        assertThat(l(name2.get("CONTENT_VER"))).isEqualTo(2);
        assertThat(name2.get("DISPLAY_CHANGE_REASON_CD")).isEqualTo("REVISION_APPROVED");
        assertThat(name2.get("CHANGED_ITEM_KEY_JSON").toString()).contains("상품명");
        assertThat(l(name2.get("CONTENT_AUTHOR_ADMIN_USER_ID"))).isEqualTo(MD);
        assertThat(l(name2.get("APPROVED_BY_ADMIN_USER_ID"))).isEqualTo(APPROVER);
        assertThat(name2.get("APPROVAL_STATUS_HIST_ID")).isNotNull();
        assertThat(open(id, null, "CONSUMER_WITHDRAWAL_NOTICE").get("CONTENT_VER")).isEqualTo(1);
        assertThat(open(id, null, "DETAIL_TEXT")).isNotNull();
        long noticeVersions = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ? AND STYLE_DISPLAY_CONTENT_TYPE_CD = 'ITEM_NOTICE'", Long.class, id);
        assertThat(noticeVersions).isEqualTo(1);   // 해시가 같으면 새 버전 없음

        // 반려와 철회: 상태는 승인으로, 이력에는 사유 코드
        clock.set(BASE.plusDays(2));
        as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput(null, Map.of("SUMMARY_DESC", "요약 v2"), null, contentRv(id), null)));
        assertError(() -> as(APPROVER, () -> revisions.reject(APPROVER, id, " ")), ErrorCode.STYLE_REVISION_INVALID);
        as(APPROVER, () -> revisions.reject(APPROVER, id, "문구 과장"));
        as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput(null, Map.of("SUMMARY_DESC", "요약 v3"), null, contentRv(id), null)));
        as(MD, () -> revisions.withdraw(MD, id, null));
        assertThat(style(id).get("REGISTRATION_STATUS_CD")).isEqualTo("APPROVED");
        assertThat(jdbc.queryForList("SELECT STATUS_CHANGE_REASON_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = ? AND STATUS_CHANGE_REASON_CD IS NOT NULL"
                + " ORDER BY STATUS_HIST_ID", String.class, id)).containsExactly("REVISION_REJECTED", "REVISION_WITHDRAWN");
        assertThat(open(id, null, "DETAIL_TEXT").get("CONTENT_JSON").toString()).contains("가벼운 울 캐시미어 카디건");
    }

    @Test
    @DisplayName("공개한 뒤 스타일 실측을 고치면 (STB-106): 실측표 새 버전에 공통 값과 컬러별 값이 함께 남고, 지난 기록은 글자와 해시가 그대로다")
    void measurementRevision() {
        long id = publishedStyle();
        Map<String, Object> first = open(id, null, "SIZE_GUIDE");
        long nv = jdbc.queryForObject("SELECT STYLE_COLOR_ID FROM PRD_STYLE_COLOR WHERE STYLE_ID = ? AND COLOR_DISPLAY_NM = '네이비'", Long.class, id);
        jdbc.update("UPDATE PRD_SKU SET SIZE_MEASUREMENT_OVERRIDE_JSON = '{\"TOTAL_LENGTH\": 66}' WHERE STYLE_COLOR_ID = ?", nv);
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        @SuppressWarnings("unchecked") Map<String, Map<String, Object>> size = json.readValue(
                jdbc.queryForObject("SELECT SIZE_MEASUREMENT_JSON FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", String.class, id), Map.class);
        size.get("M").put("TOTAL_LENGTH", 70);
        clock.set(BASE.plusDays(1));
        as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput(null, Map.of("SIZE_MEASUREMENT_JSON", size), null, contentRv(id), null)));
        clock.set(BASE.plusDays(1).plusHours(1));
        as(APPROVER, () -> revisions.approve(APPROVER, id, "확인"));

        Map<String, Object> second = open(id, null, "SIZE_GUIDE");
        assertThat(l(second.get("CONTENT_SCHEMA_VER"))).isEqualTo(2);
        var now = json.readTree(second.get("CONTENT_JSON").toString());
        assertThat(now.at("/공통/M/TOTAL_LENGTH").asInt()).isEqualTo(70);
        assertThat(now.at("/컬러별/" + nv + "/M/TOTAL_LENGTH").asInt()).isEqualTo(66);
        assertThat(now.at("/컬러별").size()).isEqualTo(1);   // 따로 없는 컬러는 스타일 값을 쓴다
        Map<String, Object> old = hist(l(first.get("STYLE_DISPLAY_CONTENT_HIST_ID")));
        assertThat(old.get("CONTENT_JSON").toString()).isEqualTo(first.get("CONTENT_JSON").toString());
        assertThat((byte[]) old.get("CONTENT_HASH")).isEqualTo((byte[]) first.get("CONTENT_HASH"));
        assertThat(l(old.get("REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID"))).isEqualTo(l(second.get("STYLE_DISPLAY_CONTENT_HIST_ID")));
    }

    @Test
    @DisplayName("미디어: 등록(해시·픽셀) → 자기 검수 409 → 통과 → 대표 이미지 새 버전 → 교체본 통과(옛 행 삭제·버전 교체·보존) → 중지·재개·삭제")
    void mediaFlow() {
        long id = publishedStyle();
        byte[] png = png(3, 2);
        StyleMediaService.Result up = as(MD, () -> media.upload(MD, id, mediaInput(null, "THUMBNAIL", null), "thumb.png", "image/png", png));
        Map<String, Object> m = jdbc.queryForMap("SELECT * FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID = ?", up.styleMediaId());
        assertThat(m.get("FILE_REVIEW_STATUS_CD")).isEqualTo("PENDING");
        assertThat(m.get("WIDTH_PIXEL_VAL")).isEqualTo(3);
        assertThat(l(m.get("FILE_SIZE_BYTE_VAL"))).isEqualTo(png.length);
        assertThat((byte[]) m.get("FILE_SHA256_HASH")).hasSize(32);
        assertThat(m.get("MEDIA_URL").toString()).startsWith("styles/" + id + "/").endsWith(".png");
        assertError(() -> as(MD, () -> media.upload(MD, id, mediaInput(null, "VIDEO_GALLERY", null), "a.png", "image/png", png)), ErrorCode.MEDIA_INPUT_INVALID);
        assertError(() -> as(MD, () -> media.upload(MD, id, mediaInput(null, "THUMBNAIL", null), "a.txt", "text/plain", png)), ErrorCode.MEDIA_INPUT_INVALID);
        assertThat(open(id, null, "MAIN_IMAGE")).isNull();   // 대기 파일은 보이지 않음

        assertError(() -> as(MD, () -> media.approve(MD, List.of(up.styleMediaId()))), ErrorCode.STYLE_SELF_APPROVAL);
        clock.set(BASE.plusDays(1));
        as(APPROVER, () -> media.approve(APPROVER, List.of(up.styleMediaId())));
        Map<String, Object> main1 = open(id, null, "MAIN_IMAGE");
        assertThat(main1.get("DISPLAY_CHANGE_REASON_CD")).isEqualTo("REVISION_APPROVED");
        assertThat(l(main1.get("APPROVED_BY_ADMIN_USER_ID"))).isEqualTo(APPROVER);
        assertThat(main1.get("MEDIA_EVIDENCE_JSON").toString()).contains("\"미디어 ID\": " + up.styleMediaId());

        // 교체본: 대기 중에는 옛 파일이 보이고, 통과하면 옛 행 삭제·버전 교체 (IM-199 A)
        clock.set(BASE.plusDays(2));
        StyleMediaService.Result rep = as(MD, () -> media.upload(MD, id, mediaInput(null, "THUMBNAIL", up.styleMediaId()), "thumb2.png", "image/png", png(4, 4)));
        assertThat(l(open(id, null, "MAIN_IMAGE").get("STYLE_DISPLAY_CONTENT_HIST_ID"))).isEqualTo(l(main1.get("STYLE_DISPLAY_CONTENT_HIST_ID")));
        clock.set(BASE.plusDays(3));
        as(APPROVER, () -> media.approve(APPROVER, List.of(rep.styleMediaId())));
        assertThat(jdbc.queryForObject("SELECT DELETED_AT FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID = ?", LocalDateTime.class, up.styleMediaId())).isNotNull();
        Map<String, Object> old = hist(l(main1.get("STYLE_DISPLAY_CONTENT_HIST_ID")));
        assertThat(old.get("DISPLAY_END_REASON_CD")).isEqualTo("REPLACED");
        Map<String, Object> main2 = open(id, null, "MAIN_IMAGE");
        assertThat(main2.get("CHANGED_ITEM_KEY_JSON").toString()).contains("미디어 증빙");
        LocalDateTime retain = jdbc.queryForObject("SELECT FILE_RETAIN_UNTIL_AT FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID = ?", LocalDateTime.class, up.styleMediaId());
        assertThat(retain).isAfterOrEqualTo((LocalDateTime) old.get("RETAIN_UNTIL_AT"));

        // 같은 내용 저장은 버전 없음, 중지는 내림, 재개는 새 버전(사유 기타), 삭제는 내림
        StyleMediaService.InfoInput same = new StyleMediaService.InfoInput("썸네일", null, null, 1, null, null, null, null, null);
        assertThat(as(MD, () -> media.updateInfo(MD, rep.styleMediaId(), same)).displayHistRows()).isZero();
        clock.set(BASE.plusDays(4));
        assertError(() -> as(MD, () -> media.stop(MD, rep.styleMediaId(), "BAD")), ErrorCode.MEDIA_INPUT_INVALID);
        as(MD, () -> media.stop(MD, rep.styleMediaId(), "RIGHTS_REVOKED"));
        assertThat(open(id, null, "MAIN_IMAGE")).isNull();
        assertThat(hist(l(main2.get("STYLE_DISPLAY_CONTENT_HIST_ID"))).get("DISPLAY_END_REASON_CD")).isEqualTo("UNPUBLISHED");
        clock.set(BASE.plusDays(5));
        as(MD, () -> media.resume(MD, rep.styleMediaId()));
        Map<String, Object> main3 = open(id, null, "MAIN_IMAGE");
        assertThat(main3.get("DISPLAY_CHANGE_REASON_CD")).isEqualTo("OTHER");
        assertThat(main3.get("DISPLAY_CHANGE_REASON_CN").toString()).contains("재개");
        clock.set(BASE.plusDays(6));
        as(MD, () -> media.delete(MD, rep.styleMediaId()));
        assertThat(open(id, null, "MAIN_IMAGE")).isNull();
        assertError(() -> as(MD, () -> media.delete(MD, rep.styleMediaId())), ErrorCode.MEDIA_STATE_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ? AND STYLE_DISPLAY_CONTENT_TYPE_CD = 'MAIN_IMAGE'", Integer.class, id))
                .isEqualTo(3);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) styles.detail(id).get("media");
        assertThat(list).isEmpty();   // 지운 파일은 목록에서 빠짐
    }

    @Test
    @DisplayName("동시성 ① 같은 스타일 수정 승인 vs 사진 통과: 버전 번호 연속, 유형마다 진행 중 1개")
    void concurrentRevisionAndMedia() throws Exception {
        long id = publishedStyle();
        StyleMediaService.Result up = as(MD, () -> media.upload(MD, id, mediaInput(null, "DETAIL", null), "d.png", "image/png", png(2, 2)));
        as(MD, () -> revisions.request(MD, id, new StyleRevisionService.RevisionInput("울 캐시미어 카디건", null, null, null, null)));
        clock.set(BASE.plusDays(1));
        List<String> out = run2(() -> outcome(() -> as(APPROVER, () -> revisions.approve(APPROVER, id, null))),
                () -> outcome(() -> as(PLANNER, () -> media.approve(PLANNER, List.of(up.styleMediaId())))));
        assertThat(out).containsOnly("OK");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT STYLE_COLOR_ID, STYLE_DISPLAY_CONTENT_TYPE_CD FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?"
                + " AND DISPLAY_END_AT IS NULL GROUP BY STYLE_COLOR_ID, SKU_ID, STYLE_DISPLAY_CONTENT_TYPE_CD HAVING COUNT(*) > 1) x", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT STYLE_COLOR_ID, STYLE_DISPLAY_CONTENT_TYPE_CD FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?"
                + " GROUP BY STYLE_COLOR_ID, SKU_ID, STYLE_DISPLAY_CONTENT_TYPE_CD HAVING MAX(CONTENT_VER) <> COUNT(*)) x", Integer.class, id)).isZero();
        assertThat(open(id, null, "PRODUCT_NAME").get("CONTENT_VER")).isEqualTo(2);
        assertThat(open(id, null, "MEDIA_GALLERY")).isNotNull();
    }

    @Autowired com.shop.product.service.StyleLifecycleService lifecycle;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.shop.product.mapper.ProductDisplayMapper displayMapper;

    @Test
    @DisplayName("동시성 ③ 단종이 표시 기록을 닫는 동안 기다리던 사진 통과가 이어서 끝나도 진행 중 기록은 0행이고 새 기록이 생기지 않음 (STB-122)")
    void mediaWaitingForDiscontinue() throws Exception {
        long id = publishedStyle();
        StyleMediaService.Result up = as(MD, () -> media.upload(MD, id, mediaInput(null, "DETAIL", null), "d.png", "image/png", png(2, 2)));
        clock.set(BASE.plusDays(1));
        String count = "SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?";
        int rows = jdbc.queryForObject(count, Integer.class, id);
        assertThat(rows).isPositive();
        java.util.concurrent.CountDownLatch closing = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean mediaDone = new java.util.concurrent.atomic.AtomicBoolean(), waited = new java.util.concurrent.atomic.AtomicBoolean();
        org.mockito.Mockito.doAnswer(c -> {
            if (closing.getCount() > 0) {   // 첫 기록을 닫기 전: 잠금을 쥔 채 사진 통과가 들어와 기다리게 한다
                closing.countDown();
                Thread.sleep(2000);
                waited.set(!mediaDone.get());
            }
            return c.callRealMethod();
        }).when(displayMapper).closeHist(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        List<String> out = run2(() -> outcome(() -> as(APPROVER, () -> lifecycle.changeStyle(id, com.shop.product.service.StyleLifecycleService.Action.DISCONTINUE, "SEASON_END", null))),
                () -> outcome(() -> {
                    try {
                        closing.await(20, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        throw new IllegalStateException(e);
                    }
                    as(PLANNER, () -> media.approve(PLANNER, List.of(up.styleMediaId())));
                    mediaDone.set(true);
                }));
        assertThat(out).containsOnly("OK");
        assertThat(waited).as("사진 통과가 단종의 잠금을 기다렸다").isTrue();
        assertThat(jdbc.queryForObject(count + " AND DISPLAY_END_AT IS NULL", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject(count, Integer.class, id)).isEqualTo(rows);
    }

    @Test
    @DisplayName("동시성 ② 같은 컬러 컬러칩 교체본 2개 동시 통과: 통과한 컬러칩은 1개")
    void concurrentSwatch() throws Exception {
        long id = publishedStyle();
        long color = jdbc.queryForObject("SELECT MIN(STYLE_COLOR_ID) FROM PRD_STYLE_COLOR WHERE STYLE_ID = ?", Long.class, id);
        StyleMediaService.Result a = as(MD, () -> media.upload(MD, id, mediaInput(color, "SWATCH", null), "s1.png", "image/png", png(1, 1)));
        StyleMediaService.Result b = as(MD, () -> media.upload(MD, id, mediaInput(color, "SWATCH", null), "s2.png", "image/png", png(1, 2)));
        List<String> out = run2(() -> outcome(() -> as(APPROVER, () -> media.approve(APPROVER, List.of(a.styleMediaId())))),
                () -> outcome(() -> as(PLANNER, () -> media.approve(PLANNER, List.of(b.styleMediaId())))));
        assertThat(out).containsOnly("OK");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_MEDIA WHERE STYLE_COLOR_ID = ? AND MEDIA_TYPE_CD = 'SWATCH'"
                + " AND FILE_REVIEW_STATUS_CD = 'PASSED' AND DELETED_AT IS NULL", Integer.class, color)).isEqualTo(1);
    }

    @Test
    @DisplayName("HTTP: multipart 업로드 201, 상세에 미디어·수정안, MD 통과 403, 권한 없음 403, 수정안 요청 200")
    void http() throws Exception {
        long id = publishedStyle();
        String hash = passwords.encode(PW);
        for (long a : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(a)), a);
        Login kim = login("md.kim", 7);
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile("file", "t.png", "image/png", png(2, 3));
        org.springframework.mock.web.MockMultipartFile meta = new org.springframework.mock.web.MockMultipartFile("meta", "", "application/json",
                "{\"mediaTitleNm\": \"썸네일\", \"mediaTypeCd\": \"THUMBNAIL\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/admin/styles/" + id + "/media")
                        .file(file).file(meta).cookie(kim.session(), kim.csrf()).header("X-CSRF-Token", kim.csrf().getValue())).andExpect(status().isCreated()).andExpect(jsonPath("$.reviewStatusCd").value("PENDING")).andReturn();
        int mediaId = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.styleMediaId");
        mvc.perform(kim.with(post("/api/admin/style-media/" + mediaId + "/approve")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(post("/api/admin/style-media/" + mediaId + "/stop")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"usageStopReasonCd\": \"FILE_DEFECT\"}")).andExpect(status().isForbidden());
        mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/styles/" + id + "/revision"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": {\"SUMMARY_DESC\": \"요약\", \"ITEM_NOTICE_JSON\": {\"소재\": \"울 100%\", \"세탁방법\": \"드라이클리닝\"}}, \"contentRowVersionNo\": "
                                + contentRv(id) + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.statusCd").value("MODIFICATION_REQUESTED"));
        mvc.perform(kim.with(get("/api/admin/styles/" + id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.media.length()").value(1))
                .andExpect(jsonPath("$.pendingRevision.content.ITEM_NOTICE_JSON.세탁방법").value("드라이클리닝"));
        // 된 작업만 1행씩, 거절된 요청은 남지 않음 (STB-85)
        assertThat(actionLogs()).containsExactly("CREATE PRD_STYLE_MEDIA 사진·영상 올리기", "STATUS_CHANGE PRD_STYLE 수정 검수 요청");
    }

    /** 이 시험이 남긴 관리자 작업 로그: 유형, 대상 테이블, 작업 (STB-85) */
    private List<String> actionLogs() {
        return jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
    }

    // ---------------------------------------------------------------- 공개된 스타일 만들기

    /** 생성 → 컬러 NV·SKU M → 콘텐츠 → 판매 등록 → 검수 요청 → 최초 가격 → 승인 → 공개 배치(12-08 10:01). 끝나면 시계는 BASE */
    private long publishedStyle() {
        Created c = as(MD, () -> styles.create(MD, BRAND, SEASON, basic(SALE)));
        long id = c.styleId();
        Saved nv = as(MD, () -> styles.addColor(MD, id, color(3L, null, "네이비")));
        as(MD, () -> styles.addSku(MD, nv.id(), sku("M", null, null)));
        as(MD, () -> styles.updateContent(MD, id, content(0, "{\"CLOSURE_TYPE\": \"BUTTON\"}")));
        Saved st = as(MD, () -> styles.changeStage(MD, id, 0, "SALES_REGISTRATION"));
        as(MD, () -> styles.requestInspection(MD, id, st.rowVer()));
        initialPrice(id, 89_000);
        as(APPROVER, () -> styles.approve(APPROVER, id, null));
        clock.set(SALE.plusMinutes(1));
        displayBatch.startDisplay();
        assertThat(style(id).get("FIRST_DISPLAYED_AT")).isNotNull();
        clock.set(BASE);
        return id;
    }

    private Basic basicOf(long id, String nm, LocalDateTime start, LocalDateTime end) {
        return new Basic(nm, CARDIGAN, "UNISEX", "SEASONAL", "SINGLE", 1, "TAXABLE", MD, start, end, null, "Y", "Y", "Y");
    }

    private static StyleMediaService.MediaInput mediaInput(Long colorId, String type, Long replaces) {
        return new StyleMediaService.MediaInput(colorId, "썸네일", type, null, null, 1, null, null, null, null, null, null, replaces,
                null, null, null, null, null);
    }

    private static byte[] png(int w, int h) {
        try {
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, (int) (Math.random() * 0xFFFFFF));
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> open(long styleId, Long colorId, String type) {
        List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ? AND COALESCE(STYLE_COLOR_ID, 0) = ?"
                + " AND SKU_ID IS NULL AND STYLE_DISPLAY_CONTENT_TYPE_CD = ? AND DISPLAY_END_AT IS NULL", styleId, colorId == null ? 0 : colorId, type);
        assertThat(r.size()).isLessThanOrEqualTo(1);
        return r.isEmpty() ? null : r.getFirst();
    }

    private Map<String, Object> hist(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", id);
    }

    private long contentRv(long styleId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", Long.class, styleId);
    }

    private long saleRv(long styleId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = ?", Long.class, styleId);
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
