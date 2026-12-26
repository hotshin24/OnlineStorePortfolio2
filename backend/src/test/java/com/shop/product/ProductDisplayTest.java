package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.PriceBatchService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.product.service.ProductDisplayService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 상품 공개 시작 배치·노출 전환·상품 매일 검증 (IM-169 A~IM-176 A). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 배치는 직접 부른다.
 * 테스트 데이터의 파자마 세트 MW26FWPJ001(스타일 3, 컬러 4, SKU 6)을 공개 전 상태로 되돌려 쓴다: 최초 공개 일시를 비우고 그 스타일의 표시 내용 이력(17)을 지운다.
 * 모두 커밋되므로 끝나면 넣은 행을 지우고 지운 이력 행·바꾼 칸을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ProductDisplayTest.Clocks.class})
class ProductDisplayTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long STYLE = 3, COLOR = 4, SKU = 6, MD = 7;
    static final String STYLE_NO = "MW26FWPJ001";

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
    @Autowired ProductDisplayBatchService batch;
    @Autowired ProductDisplayService display;
    @Autowired com.shop.product.mapper.ProductDisplayMapper checks;
    @Autowired PriceChangeService prices;
    @Autowired PriceBatchService priceBatch;
    @Autowired MockMvc mvc;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    static final Map<String, String> RESTORE = new LinkedHashMap<>();

    static {
        RESTORE.put("PRD_STYLE:STYLE_ID", "FIRST_SALE_STARTED_AT, SALE_START_AT, SALE_END_AT, FIRST_DISPLAYED_AT, SALE_STATUS_CD, PC_EXPOSURE_YN, MOBILE_WEB_EXPOSURE_YN, APP_EXPOSURE_YN, ORIGINAL_STYLE_ID, ROW_VER,"
                + " LIST_PRICE_AMT, CURRENT_SALE_PRICE_AMT, CURRENT_DISCOUNT_RT, CURRENT_PRICE_HIST_ID, CURRENT_PRICE_APPLY_END_AT,"
                + " LOWEST_SALE_PRICE_AMT, MAX_DISPLAY_DISCOUNT_RT, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_STYLE_COLOR:STYLE_COLOR_ID", "SALE_STATUS_CD, FIRST_SALE_STARTED_AT, SALE_START_AT, SALE_END_AT, SALE_STATUS_CHANGED_AT, FIRST_DISPLAYED_AT, DISPLAY_YN, SHIPMENT_EXPECTED_START_DT, SHIPMENT_EXPECTED_END_DT,"
                + " SHIPMENT_SCHEDULE_DISPLAY_START_AT, ROW_VER, CURRENT_SALE_PRICE_AMT, CURRENT_PRICE_HIST_ID, NEXT_SALE_PRICE_AMT,"
                + " NEXT_PRICE_APPLY_START_AT, COMPARISON_BASE_PRICE_AMT, COMPARISON_PERIOD_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_SKU:SKU_ID", "SALE_STATUS_CD, FIRST_SALE_STARTED_AT, SALE_START_AT, SALE_END_AT, SALE_STATUS_CHANGED_AT, DISPLAY_YN, SHIPMENT_EXPECTED_START_DT, SHIPMENT_EXPECTED_END_DT, SHIPMENT_SCHEDULE_DISPLAY_START_AT, SIZE_MEASUREMENT_OVERRIDE_JSON, ROW_VER,"
                + " EXTRA_PRICE_AMT, CURRENT_EXTRA_PRICE_HIST_ID, NEXT_EXTRA_PRICE_AMT, NEXT_EXTRA_PRICE_APPLY_START_AT, EXTRA_PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_STYLE_CONTENT:STYLE_ID", "MANUFACTURING_COUNTRY_JSON, SIZE_MEASUREMENT_JSON");
        RESTORE.put("PRD_PRICE_HIST:PRICE_HIST_ID", "APPLIED_AT, ENDED_AT, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD, SUPERSEDED_BY_PRICE_HIST_ID");
        RESTORE.put("SYS_BATCH_JOB:BATCH_JOB_ID", "LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT");
    }

    final Map<String, List<Map<String, Object>>> saved = new HashMap<>();
    final String updCols = ", UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
    long maxDch, maxRun, maxHist, maxReq, maxSend;
    List<Map<String, Object>> savedDch;

    @BeforeEach
    void setUp() {
        clock.set(NOW);
        maxDch = max("STYLE_DISPLAY_CONTENT_HIST_ID", "PRD_STYLE_DISPLAY_CONTENT_HIST");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxHist = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        RESTORE.forEach((k, cols) -> {
            String[] t = k.split(":");
            String upd = t[0].equals("PRD_STYLE_CONTENT") ? updCols : updCols;
            saved.put(k, jdbc.queryForList("SELECT " + t[1] + ", " + cols + upd + " FROM " + t[0]));
        });
        // 스타일 3을 공개 전으로: 최초 공개 일시 비움, 그 스타일의 표시 내용 이력 지움 (주문 상품은 이 행을 가리키지 않음)
        savedDch = jdbc.queryForList("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?", STYLE);
        jdbc.update("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?", STYLE);
        jdbc.update("UPDATE PRD_STYLE SET FIRST_DISPLAYED_AT = NULL WHERE STYLE_ID = ?", STYLE);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET FIRST_DISPLAYED_AT = NULL, SHIPMENT_EXPECTED_START_DT = '2026-12-20', SHIPMENT_EXPECTED_END_DT = '2026-12-22',"
                + " SHIPMENT_SCHEDULE_DISPLAY_START_AT = NULL WHERE STYLE_COLOR_ID = ?", COLOR);
        jdbc.update("UPDATE PRD_SKU SET SHIPMENT_EXPECTED_START_DT = '2026-12-24', SHIPMENT_SCHEDULE_DISPLAY_START_AT = NULL WHERE SKU_ID = ?", SKU);
    }

    @AfterEach
    void restore() {
        // 교체된 행이 새 행을 가리키므로 옛 행부터 지운다 (다음 버전 칸만 비우면 CHECK에 걸린다)
        jdbc.update("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID > ? ORDER BY STYLE_DISPLAY_CONTENT_HIST_ID", maxDch);
        jdbc.update("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ?", STYLE);
        reinsert(savedDch);
        saved.forEach((k, rows) -> {
            String[] t = k.split(":");
            List<String> names = Arrays.stream((RESTORE.get(k) + updCols).split(",")).map(String::trim).toList();
            String set = String.join(", ", names.stream().map(n -> n + " = ?").toList());
            for (Map<String, Object> r : rows) {
                List<Object> args = new ArrayList<>(names.stream().map(r::get).toList());
                args.add(r.get(t[1]));
                jdbc.update("UPDATE " + t[0] + " SET " + set + " WHERE " + t[1] + " = ?", args.toArray());
            }
        });
        jdbc.update("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > ? ORDER BY PRICE_HIST_ID DESC", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);   // 매일 검증 위반 알림 (구현 IM-252 A)
    }

    @Test
    @DisplayName("격리 수준 (구현 IM-787 A): 콘텐츠 수정이 SKU 잠금을 쥔 채 커밋을 기다리는 동안 시작한 공개 시작 배치가 수정된 고시 값으로 첫 버전을 만듦")
    void publishSeesContentCommittedWhileWaiting() throws Exception {
        String before = jdbc.queryForObject("SELECT MANUFACTURER_NM FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", String.class, STYLE);
        clock.set(NOW.plusMinutes(3));
        org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(tm);
        CountDownLatch locked = new CountDownLatch(1), commit = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<?> editor = ex.submit(() -> tx.executeWithoutResult(st -> {
                jdbc.queryForList("SELECT SKU_ID FROM PRD_SKU WHERE SKU_ID = ? FOR UPDATE", SKU);   // 수정 승인이 DisplayPublisher.lock으로 거는 첫 잠금
                jdbc.update("UPDATE PRD_STYLE_CONTENT SET MANUFACTURER_NM = '(주)바뀐제조' WHERE STYLE_ID = ?", STYLE);
                locked.countDown();
                try { commit.await(30, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            }));
            assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();
            Future<BatchRunRow> run = ex.submit(() -> batch.startDisplay());
            Thread.sleep(1500);                 // 배치가 SKU 잠금을 기다리게 한다
            commit.countDown();
            editor.get(30, TimeUnit.SECONDS);
            assertThat(run.get(30, TimeUnit.SECONDS).successCnt).isEqualTo(1);
            Map<String, Object> notice = newHist().stream().filter(r -> "ITEM_NOTICE".equals(r.get("STYLE_DISPLAY_CONTENT_TYPE_CD"))).findFirst().orElseThrow();
            assertThat(JSON.readValue((String) notice.get("CONTENT_JSON"), Map.class).get("제조자")).isEqualTo("(주)바뀐제조");
        } finally {
            ex.shutdownNow();
            jdbc.update("UPDATE PRD_STYLE_CONTENT SET MANUFACTURER_NM = ? WHERE STYLE_ID = ?", before, STYLE);
        }
    }

    // ---------------------------------------------------------------- 공개 시작 배치

    @Test
    @DisplayName("공개 시작: 판매 중지면 건너뛰고, 판매 상태가 되면 스타일·컬러·SKU 고지와 유형별 첫 버전을 한 게시 시각으로 쓰고 상품 API가 열림")
    void publishStyle() throws Exception {
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'SUSPENDED' WHERE STYLE_ID = ?", STYLE);
        batch.startDisplay();
        assertThat(style().get("FIRST_DISPLAYED_AT")).isNull();
        assertThat(mvc.perform(get("/api/products/" + STYLE_NO).header("X-Sales-Channel", "PC")).andReturn().getResponse().getStatus()).isEqualTo(404);

        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE' WHERE STYLE_ID = ?", STYLE);
        LocalDateTime at = NOW.plusMinutes(3);
        clock.set(at);
        BatchRunRow run = batch.startDisplay();
        assertThat(run.successCnt).isEqualTo(1);
        assertThat(style().get("FIRST_DISPLAYED_AT")).isEqualTo(at);
        assertThat(color().get("FIRST_DISPLAYED_AT")).isEqualTo(at);
        assertThat(color().get("SHIPMENT_SCHEDULE_DISPLAY_START_AT")).isEqualTo(at);
        assertThat(jdbc.queryForMap("SELECT * FROM PRD_SKU WHERE SKU_ID = ?", SKU).get("SHIPMENT_SCHEDULE_DISPLAY_START_AT")).isEqualTo(at);

        List<Map<String, Object>> h = newHist();
        assertThat(h).allSatisfy(r -> {
            assertThat(r.get("DISPLAY_START_AT")).isEqualTo(at);
            assertThat(r.get("DISPLAY_END_AT")).isNull();
            assertThat(r.get("CONTENT_VER")).isEqualTo(1);
            assertThat(r.get("DISPLAY_CHANGE_REASON_CD")).isEqualTo("INITIAL_PUBLICATION");
        });
        List<String> keys = h.stream().map(r -> r.get("STYLE_DISPLAY_CONTENT_TYPE_CD") + "/" + r.get("DISPLAY_SCOPE_CD")).toList();
        assertThat(keys).contains("PRODUCT_NAME/STYLE", "ITEM_NOTICE/STYLE", "PRODUCT_NAME/COLOR", "MEDIA_GALLERY/COLOR", "SHIPMENT_SCHEDULE/COLOR", "SHIPMENT_SCHEDULE/SKU");
        assertThat(keys).doesNotContain("CONSUMER_WITHDRAWAL_NOTICE/STYLE", "FUNCTIONAL_CLAIM/STYLE");   // 제한 없음·2차 (IM-170 A)

        Map<String, Object> notice = h.stream().filter(r -> "ITEM_NOTICE".equals(r.get("STYLE_DISPLAY_CONTENT_TYPE_CD"))).findFirst().orElseThrow();
        Map<String, Object> content = jdbc.queryForMap("SELECT * FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", STYLE);
        Map<?, ?> body = JSON.readValue((String) notice.get("CONTENT_JSON"), Map.class);
        assertThat(body.get("품목군")).isEqualTo("의류");
        assertThat(body.get("제조자")).isEqualTo(content.get("MANUFACTURER_NM"));
        assertThat(notice.get("ITEM_NOTICE_GROUP_CD")).isEqualTo("CLOTHING");
        assertThat(notice.get("NOTICE_REGULATION_REVISION_DT").toString()).isEqualTo("2023-12-29");
        assertThat(((Number) notice.get("CONTENT_AUTHOR_ADMIN_USER_ID")).longValue()).isEqualTo(MD);
        assertThat(notice.get("APPROVED_BY_ADMIN_USER_ID")).isNull();
        assertThat((String) notice.get("SOURCE_VERSION_REF_JSON")).contains("PRD_BRAND.NOTICE_DEFAULT_VER");
        // 해시: 저장된 JSON을 다시 정규화해도 같은 값 (키 정렬, IM-172 A)
        for (Map<String, Object> r : h) assertThat((byte[]) r.get("CONTENT_HASH")).isEqualTo(rehash(r));
        Map<String, Object> gallery = h.stream().filter(r -> "MEDIA_GALLERY".equals(r.get("STYLE_DISPLAY_CONTENT_TYPE_CD"))).findFirst().orElseThrow();
        assertThat((String) gallery.get("MEDIA_EVIDENCE_JSON")).contains("미디어 ID");
        Map<String, Object> skuRow = h.stream().filter(r -> r.get("SKU_ID") != null).findFirst().orElseThrow();
        assertThat(JSON.readValue((String) skuRow.get("CONTENT_JSON"), Map.class).get("출고 예정 시작")).isEqualTo("2026-12-24");
        assertThat(((Number) skuRow.get("CONTENT_AUTHOR_ADMIN_USER_ID"))).isNull();

        assertThat(mvc.perform(get("/api/products/" + STYLE_NO).header("X-Sales-Channel", "PC")).andReturn().getResponse().getStatus()).isEqualTo(200);
        // 다시 돌려도 아무것도 하지 않음
        clock.set(at.plusMinutes(1));
        batch.startDisplay();
        assertThat(newHist()).hasSize(h.size());
    }

    @Test
    @DisplayName("판매 시작 (IM-715 A): 시각이 되면 스타일·컬러·SKU가 판매 중·출시일·이력 1행, 늦게 여는 SKU는 그 시각에, 승인 전 컬러·종료된 일정·판매 중지는 그대로, 행 버전 그대로, 다시 돌려도 그대로")
    void saleStart() {
        long maxStatus = max("STATUS_HIST_ID", "SYS_STATUS_HIST");
        LocalDateTime start = NOW.plusHours(1), skuStart = NOW.plusHours(2);
        String skus = "SELECT k.SKU_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = " + STYLE;
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'READY', FIRST_SALE_STARTED_AT = NULL, SALE_START_AT = ?, SALE_END_AT = NULL WHERE STYLE_ID = ?", start, STYLE);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = 'READY', FIRST_SALE_STARTED_AT = NULL, SALE_START_AT = NULL, SALE_END_AT = NULL WHERE STYLE_ID = ?", STYLE);
        jdbc.update("UPDATE PRD_SKU SET SALE_STATUS_CD = 'READY', FIRST_SALE_STARTED_AT = NULL, SALE_START_AT = NULL, SALE_END_AT = NULL WHERE SKU_ID IN (SELECT * FROM (" + skus + ") x)");
        jdbc.update("UPDATE PRD_SKU SET SALE_START_AT = ? WHERE SKU_ID = ?", skuStart, SKU);
        try {
            long sv = l(style().get("ROW_VER")), cv = l(color().get("ROW_VER")), kv = l(sku().get("ROW_VER"));
            batch.startDisplay();
            assertThat(style().get("SALE_STATUS_CD")).isEqualTo("READY");

            clock.set(start);
            batch.startDisplay();
            assertThat(style()).containsEntry("SALE_STATUS_CD", "ON_SALE").containsEntry("FIRST_SALE_STARTED_AT", start).containsEntry("ROW_VER", sv);
            assertThat(color()).containsEntry("SALE_STATUS_CD", "ON_SALE").containsEntry("FIRST_SALE_STARTED_AT", start).containsEntry("SALE_STATUS_CHANGED_AT", start)
                    .containsEntry("ROW_VER", cv);
            assertThat(sku()).containsEntry("SALE_STATUS_CD", "READY");   // 이 사이즈만 1시간 뒤 (PC-139 A)
            assertThat(hist(maxStatus, "PRD_STYLE", STYLE)).isEqualTo(1);
            assertThat(hist(maxStatus, "PRD_STYLE_COLOR", COLOR)).isEqualTo(1);

            // 스타일이 판매 중지여도 자기 시각이 된 SKU는 열린다 (상위 중지는 조회·주문이 막음), 그 뒤 다시 돌려도 그대로
            jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'SUSPENDED' WHERE STYLE_ID = ?", STYLE);
            clock.set(skuStart);
            batch.startDisplay();
            assertThat(sku()).containsEntry("SALE_STATUS_CD", "ON_SALE").containsEntry("FIRST_SALE_STARTED_AT", skuStart).containsEntry("ROW_VER", kv);
            assertThat(style()).containsEntry("SALE_STATUS_CD", "SUSPENDED");
            clock.set(skuStart.plusMinutes(1));
            batch.startDisplay();
            assertThat(sku()).containsEntry("FIRST_SALE_STARTED_AT", skuStart);
            assertThat(hist(maxStatus, "PRD_SKU", SKU)).isEqualTo(1);

            // 상위 기간 밖이면 자기 기간이 됐어도 시작하지 않는다 (STB-81): 상품 종료를 앞당김, 상품 시작을 늦춤
            jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = 'READY', SALE_START_AT = ?, SALE_END_AT = ? WHERE STYLE_COLOR_ID = ?", start, skuStart.plusDays(9), COLOR);
            jdbc.update("UPDATE PRD_SKU SET SALE_STATUS_CD = 'READY', SALE_START_AT = ?, SALE_END_AT = ? WHERE SKU_ID = ?", start, skuStart.plusDays(9), SKU);
            for (LocalDateTime[] outer : new LocalDateTime[][]{{start, skuStart}, {skuStart.plusDays(1), null}}) {
                jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE', SALE_START_AT = ?, SALE_END_AT = ? WHERE STYLE_ID = ?", outer[0], outer[1], STYLE);
                batch.startDisplay();
                assertThat(color()).containsEntry("SALE_STATUS_CD", "READY");
                jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = 'ON_SALE' WHERE STYLE_COLOR_ID = ?", COLOR);   // 컬러가 열려 있어도 사이즈는 열리지 않는다
                batch.startDisplay();
                assertThat(sku()).containsEntry("SALE_STATUS_CD", "READY");
                jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = 'READY' WHERE STYLE_COLOR_ID = ?", COLOR);
            }
            jdbc.update("UPDATE PRD_STYLE SET SALE_START_AT = ?, SALE_END_AT = NULL WHERE STYLE_ID = ?", start, STYLE);
            batch.startDisplay();
            assertThat(color()).containsEntry("SALE_STATUS_CD", "ON_SALE");
            assertThat(sku()).containsEntry("SALE_STATUS_CD", "ON_SALE");

            // 판매 종료가 이미 지난 일정과 승인 전 컬러는 시작하지 않는다
            jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'READY', SALE_END_AT = ? WHERE STYLE_ID = ?", skuStart, STYLE);
            batch.startDisplay();
            assertThat(style()).containsEntry("SALE_STATUS_CD", "READY");
            jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE', SALE_END_AT = NULL WHERE STYLE_ID = ?", STYLE);
            Object approved = color().get("FIRST_APPROVED_AT");
            jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = 'READY', FIRST_APPROVED_AT = NULL WHERE STYLE_COLOR_ID = ?", COLOR);
            batch.startDisplay();
            assertThat(color()).containsEntry("SALE_STATUS_CD", "READY");
            jdbc.update("UPDATE PRD_STYLE_COLOR SET FIRST_APPROVED_AT = ? WHERE STYLE_COLOR_ID = ?", approved, COLOR);
        } finally {
            jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ?", maxStatus);
        }
    }

    private Map<String, Object> sku() {
        return jdbc.queryForMap("SELECT * FROM PRD_SKU WHERE SKU_ID = ?", SKU);
    }

    private long hist(long after, String table, long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ? AND TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? AND STATUS_COLUMN_NM = 'SALE_STATUS_CD'"
                + " AND BEFORE_STATUS_CD = 'READY' AND AFTER_STATUS_CD = 'ON_SALE'", Long.class, after, table, id);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    @Test
    @DisplayName("노출 전환: 스타일 공개 전 컬러 Y는 저장만 하고 배치가 같은 게시 시각으로, 공개 뒤 숨겨 둔 컬러·SKU의 N → Y는 전환이 첫 버전·고지를 씀 (PC-305 A, PC-308 A)")
    void transitions() {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", COLOR);
        long v = ((Number) color().get("ROW_VER")).longValue();
        var s1 = as(MD, () -> display.setColorDisplay(COLOR, true, v));
        assertThat(s1.published()).isFalse();
        assertThat(color().get("FIRST_DISPLAYED_AT")).isNull();
        assertThat(color().get("DISPLAY_YN")).isEqualTo("Y");
        clock.set(NOW.plusMinutes(1));
        batch.startDisplay();
        assertThat(color().get("FIRST_DISPLAYED_AT")).isEqualTo(style().get("FIRST_DISPLAYED_AT"));

        // 행 버전이 다르면 충돌
        try {
            as(MD, () -> display.setColorDisplay(COLOR, false, v));
            throw new AssertionError("충돌이 나지 않음");
        } catch (com.shop.common.persistence.RowVersionConflictException expected) {
            // 정상
        }
        // 회원은 전환할 수 없음
        try {
            ActorContext.callAs(Actor.member(1), () -> display.setColorDisplay(COLOR, true, v + 1));
            throw new AssertionError("거부되지 않음");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_ACTOR_REQUIRED);
        }
    }

    @Test
    @DisplayName("노출 전환: 스타일 공개 뒤 숨겨 둔 컬러를 보이면 그 시각에 컬러 첫 버전, 숨겨 둔 SKU를 보이면 SKU 출고 예정 고지 시작")
    void lateColorAndSku() {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", COLOR);
        jdbc.update("UPDATE PRD_SKU SET DISPLAY_YN = 'N' WHERE SKU_ID = ?", SKU);
        batch.startDisplay();
        assertThat(style().get("FIRST_DISPLAYED_AT")).isEqualTo(NOW);
        assertThat(color().get("FIRST_DISPLAYED_AT")).isNull();

        LocalDateTime t1 = NOW.plusHours(2);
        clock.set(t1);
        var c = as(MD, () -> display.setColorDisplay(COLOR, true, ((Number) color().get("ROW_VER")).longValue()));
        assertThat(c.published()).isTrue();
        assertThat(color().get("FIRST_DISPLAYED_AT")).isEqualTo(t1);
        assertThat(jdbc.queryForMap("SELECT * FROM PRD_SKU WHERE SKU_ID = ?", SKU).get("SHIPMENT_SCHEDULE_DISPLAY_START_AT")).isNull();

        LocalDateTime t2 = NOW.plusHours(3);
        clock.set(t2);
        long sv = ((Number) jdbc.queryForMap("SELECT ROW_VER FROM PRD_SKU WHERE SKU_ID = ?", SKU).get("ROW_VER")).longValue();
        var k = as(MD, () -> display.setSkuDisplay(SKU, true, sv));
        assertThat(k.published()).isTrue();
        assertThat(jdbc.queryForMap("SELECT * FROM PRD_SKU WHERE SKU_ID = ?", SKU).get("SHIPMENT_SCHEDULE_DISPLAY_START_AT")).isEqualTo(t2);
        assertThat(jdbc.queryForObject("SELECT DISPLAY_START_AT FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE SKU_ID = ? AND STYLE_DISPLAY_CONTENT_HIST_ID > ?",
                LocalDateTime.class, SKU, maxDch)).isEqualTo(t2);
        // 이미 보인 뒤 숨김·복구는 버전을 더 만들지 않음
        int n = newHist().size();
        long sv2 = sv + 1;
        as(MD, () -> display.setSkuDisplay(SKU, false, sv2));
        as(MD, () -> display.setSkuDisplay(SKU, true, sv2 + 1));
        assertThat(newHist()).hasSize(n);
    }

    @Test
    @DisplayName("컬러별 실측 (STB-106): 나중에 공개한 컬러의 실측이 다르면 실측표 기록만 새 버전, 지난 기록과 고시 버전은 그대로. 사이즈를 숨겼다 다시 보여도 더 생기지 않음. 화면의 제조국 코드는 이름으로 보이고 기록은 그대로 (STB-107)")
    void colorSizeGuide() throws Exception {
        String size = jdbc.queryForObject("SELECT SIZE_CD FROM PRD_SKU WHERE SKU_ID = ?", String.class, SKU);
        jdbc.update("UPDATE PRD_STYLE_CONTENT SET SIZE_MEASUREMENT_JSON = ? WHERE STYLE_ID = ?", "{\"" + size + "\":{\"TOTAL_LENGTH\":68,\"CHEST_WIDTH\":58}}", STYLE);
        jdbc.update("UPDATE PRD_SKU SET SIZE_MEASUREMENT_OVERRIDE_JSON = '{\"TOTAL_LENGTH\":66}' WHERE SKU_ID = ?", SKU);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", COLOR);
        batch.startDisplay();
        Map<String, Object> first = sizeGuide();
        assertThat(((Number) first.get("CONTENT_SCHEMA_VER")).intValue()).isEqualTo(1);
        assertThat(first.get("CONTENT_JSON").toString()).contains("68").doesNotContain("66");
        long notice = openId("ITEM_NOTICE");

        LocalDateTime t1 = NOW.plusHours(2);
        clock.set(t1);
        as(MD, () -> display.setColorDisplay(COLOR, true, ((Number) color().get("ROW_VER")).longValue()));
        Map<String, Object> second = sizeGuide();
        assertThat(((Number) second.get("CONTENT_SCHEMA_VER")).intValue()).isEqualTo(2);
        assertThat(((Number) second.get("CONTENT_VER")).intValue()).isEqualTo(2);
        var json = JsonMapper.builder().build().readTree(second.get("CONTENT_JSON").toString());
        assertThat(json.at("/공통/" + size + "/TOTAL_LENGTH").asInt()).isEqualTo(68);
        assertThat(json.at("/컬러별/" + COLOR + "/" + size + "/TOTAL_LENGTH").asInt()).isEqualTo(66);
        assertThat(second.get("CHANGED_ITEM_KEY_JSON").toString()).contains("컬러 " + COLOR);
        Map<String, Object> old = jdbc.queryForMap("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", first.get("STYLE_DISPLAY_CONTENT_HIST_ID"));
        assertThat((byte[]) old.get("CONTENT_HASH")).isEqualTo((byte[]) first.get("CONTENT_HASH"));
        assertThat(old.get("DISPLAY_END_AT")).isEqualTo(t1);
        assertThat(old.get("DISPLAY_END_REASON_CD")).isEqualTo("REPLACED");
        assertThat(openId("ITEM_NOTICE")).isEqualTo(notice);

        int n = newHist().size();
        for (boolean on : new boolean[]{false, true}) {
            clock.set(clock.at.get().atZone(KST).toLocalDateTime().plusHours(1));
            long v = ((Number) jdbc.queryForMap("SELECT ROW_VER FROM PRD_SKU WHERE SKU_ID = ?", SKU).get("ROW_VER")).longValue();
            as(MD, () -> display.setSkuDisplay(SKU, on, v));
        }
        assertThat(sizeGuide().get("STYLE_DISPLAY_CONTENT_HIST_ID")).isEqualTo(second.get("STYLE_DISPLAY_CONTENT_HIST_ID"));
        assertThat(newHist()).hasSize(n);

        // 옛 기록처럼 코드로 남은 제조국: 화면은 이름, 기록은 그대로
        jdbc.update("UPDATE PRD_STYLE_DISPLAY_CONTENT_HIST SET CONTENT_JSON = JSON_SET(CONTENT_JSON, '$.\"제조국\"', 'PT') WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", notice);
        String no = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = ?", String.class, STYLE);
        var body = JsonMapper.builder().build().readTree(mvc.perform(get("/api/products/" + no).header("X-Sales-Channel", "PC")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.at("/itemNotice/제조국").asString()).isEqualTo("포르투갈");
        assertThat(body.at("/sizeMeasurementJson/" + size + "/TOTAL_LENGTH").asInt()).isEqualTo(68);
        assertThat(body.at("/colors/0/sizeMeasurementJson/" + size + "/TOTAL_LENGTH").asInt()).isEqualTo(66);
        assertThat(jdbc.queryForObject("SELECT CONTENT_JSON ->> '$.\"제조국\"' FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", String.class, notice)).isEqualTo("PT");
    }

    private Map<String, Object> sizeGuide() {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", openId("SIZE_GUIDE"));
    }

    private long openId(String type) {
        return jdbc.queryForObject("SELECT STYLE_DISPLAY_CONTENT_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ? AND STYLE_DISPLAY_CONTENT_TYPE_CD = ? AND STYLE_COLOR_ID IS NULL AND DISPLAY_END_AT IS NULL", Long.class, STYLE, type);
    }

    @Test
    @DisplayName("공개 시작: 한 스타일 실패(원천 JSON 오류)는 그 스타일만 되돌리고 다른 스타일은 공개")
    void failureIsolated() {
        // 스타일 4도 공개 전으로 만들고 제조국 JSON을 목록이 아닌 값으로
        List<Map<String, Object>> s4 = jdbc.queryForList("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 4");
        jdbc.update("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 4");
        jdbc.update("UPDATE PRD_STYLE SET FIRST_DISPLAYED_AT = NULL WHERE STYLE_ID = 4");
        jdbc.update("UPDATE PRD_STYLE_CONTENT SET MANUFACTURING_COUNTRY_JSON = '{\"x\": 1}' WHERE STYLE_ID = 4");
        try {
            BatchRunRow run = batch.startDisplay();
            assertThat(run.successCnt).isEqualTo(1);
            assertThat(run.failureCnt).isEqualTo(1);
            assertThat(style().get("FIRST_DISPLAYED_AT")).isEqualTo(NOW);
            assertThat(jdbc.queryForObject("SELECT FIRST_DISPLAYED_AT FROM PRD_STYLE WHERE STYLE_ID = 4", LocalDateTime.class)).isNull();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 4", Integer.class)).isZero();
        } finally {
            jdbc.update("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 4");
            reinsert(s4);
        }
    }

    // ---------------------------------------------------------------- 매일 검증

    @Test
    @DisplayName("매일 검증: 규칙 8개를 모두 보고, 넣은 위반(자기 참조, 공개됐는데 고시 없음)이 규칙별 건수에 잡힘. 고치지는 않음 (IM-175 A)")
    @SuppressWarnings("unchecked")
    void dailyCheck() {
        BatchRunRow first = batch.dailyCheck();
        Map<String, Long> base = checks(first);
        assertThat(base.keySet()).containsExactlyElementsOf(ProductDisplayBatchService.RULES);
        // 권고 목록 (사이즈안내-1): 한글 사이즈 안내가 든 SKU만 남고 위반 규칙에는 들지 않는다
        var korean = JsonMapper.builder().build().readTree(first.resultSummaryJson).get("korean_size_notices");
        assertThat(korean).hasSize(1);
        assertThat(korean.get(0).get("styleNo").asString() + korean.get(0).get("size").asString()).isEqualTo("MW26FWKN002XL");
        assertThat(korean.get(0).get("notice").asString()).contains("총장");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", first.batchRunId);   // 하루 한 번 작업이라 같은 날 두 번째 정기 실행은 건너뜀 (BT-14 A, 구현 IM-432 A)
        jdbc.update("UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = STYLE_ID WHERE STYLE_ID = 1");
        jdbc.update("UPDATE PRD_STYLE SET FIRST_DISPLAYED_AT = '2026-11-01 10:00:00' WHERE STYLE_ID = ?", STYLE);   // 고시 이력은 지운 상태
        jdbc.update("UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = 1 WHERE STYLE_ID = 2");   // 맨 처음 상품이 또 다른 상품을 가리킴 (IM-837 A)
        BatchRunRow run = batch.dailyCheck();
        jdbc.update("UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = NULL WHERE STYLE_ID = 2");
        Map<String, Long> now = checks(run);
        assertThat(now.get("SELF_REFERENCE")).isEqualTo(base.get("SELF_REFERENCE") + 2);
        assertThat(now.get("DISPLAY_MISSING")).isEqualTo(base.get("DISPLAY_MISSING") + 1);
        assertThat(run.resultSummaryJson).contains("PRD_STYLE:1").contains("PRD_STYLE:3");
        assertThat(jdbc.queryForObject("SELECT ORIGINAL_STYLE_ID FROM PRD_STYLE WHERE STYLE_ID = 1", Long.class)).isEqualTo(1L);
    }

    @Test
    @DisplayName("매일 검증 나머지 규칙 6개: 어긋난 자료를 넣으면 그 규칙의 건수가 늘고, 처음 종료 정하기의 복귀 행은 위반이 아니다 (PC-345 A)")
    void everyRuleFindsItsViolation() {
        breaks("STYLE_ONE_TO_ONE", 1, "DELETE FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = 5");
        breaks("STYLE_ONE_TO_ONE", 1, "DELETE FROM PRD_STYLE_CONTENT WHERE STYLE_ID = 5");
        breaks("PRICE_CACHE", 1, "UPDATE PRD_STYLE SET CURRENT_SALE_PRICE_AMT = CURRENT_SALE_PRICE_AMT - 10 WHERE CURRENT_PRICE_HIST_ID IS NOT NULL ORDER BY STYLE_ID LIMIT 1");
        breaks("PRICE_CACHE", 1, "UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = CURRENT_SALE_PRICE_AMT - 10 WHERE CURRENT_PRICE_HIST_ID IS NOT NULL ORDER BY STYLE_COLOR_ID LIMIT 1");
        breaks("SKU_OWNERSHIP", 1, "UPDATE PRD_PRICE_HIST SET SKU_ID = 9 WHERE PRICE_HIST_ID = 10");       // 스타일 1의 추가 금액 행이 스타일 2의 SKU를 가리킴
        breaks("SKU_OWNERSHIP", 1, "UPDATE PRD_SKU SET CURRENT_EXTRA_PRICE_HIST_ID = 1 WHERE SKU_ID = 1");   // 추가 금액의 근거가 판매가 행
        breaks("PARENT_STOPPED", 1, "UPDATE PRD_BRAND SET USE_YN = 'N', BRAND_STOP_REASON_CD = 'TEMPORARY_HOLD' WHERE BRAND_ID = 1");
        breaks("PARENT_STOPPED", 1, "UPDATE PRD_CATEGORY SET USE_YN = 'N', CATEGORY_STOP_REASON_CD = 'TEMPORARY_REVIEW' WHERE CATEGORY_LEVEL_VAL = 1 AND LARGE_CATEGORY_CD = 'OUTER'");
        breaks("SUCCESSOR_LOOP", 2, "DELETE FROM PRD_STYLE_RELATION", "INSERT INTO PRD_STYLE_RELATION (STYLE_ID, RELATED_STYLE_ID, RELATION_TYPE_CD, REGISTERED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, 2, 'SUCCESSOR', 7, 'SYSTEM', 'T'), (2, 1, 'SUCCESSOR', 7, 'SYSTEM', 'T')");
        breaks("SET_INCOMPLETE", 1, "DELETE FROM PRD_SET_COMPONENT WHERE SET_SKU_ID = 6 AND COMPONENT_SKU_ID = 8");
        // 스타일 2의 복귀 행 4: 특가 3을 가리키고 대체할 복귀 행이 없으면 처음 종료 정하기 (정상)
        String setEnd = "UPDATE PRD_PRICE_HIST SET EXTENDED_SALE_PRICE_HIST_ID = 3 WHERE PRICE_HIST_ID = 4";
        breaks("EXTENSION_SHAPE", 0, setEnd);
        breaks("EXTENSION_SHAPE", 1, setEnd, "UPDATE PRD_PRICE_HIST SET REPLACED_RESTORE_PRICE_HIST_ID = 2 WHERE PRICE_HIST_ID = 4");   // 대체 대상이 복귀 행이 아님
        breaks("EXTENSION_SHAPE", 1, "UPDATE PRD_PRICE_HIST SET EXTENDED_SALE_PRICE_HIST_ID = 6 WHERE PRICE_HIST_ID = 4");                // 연장 대상이 정가 행
    }

    /** 어긋난 자료를 넣고 건수가 얼마나 느는지 본 뒤 되돌린다 */
    private void breaks(String rule, int expected, String... sqls) {
        new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            long before = checks.countCheck(rule);
            for (String sql : sqls) assertThat(jdbc.update(sql)).as("바꾼 행: " + sql).isPositive();
            assertThat(checks.countCheck(rule) - before).as(rule + ": " + sqls[sqls.length - 1]).isEqualTo(expected);
        });
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성 ① 공개 배치와 컬러 N → Y 전환이 같은 컬러를 동시에: 컬러 첫 버전은 한 번만")
    void concurrentBatchAndSwitch() throws Exception {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", COLOR);
        batch.startDisplay();                       // 스타일만 공개
        clock.set(NOW.plusMinutes(5));
        long v = ((Number) color().get("ROW_VER")).longValue();
        parallel(() -> as(MD, () -> display.setColorDisplay(COLOR, true, v)), () -> batch.startDisplay());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_COLOR_ID = ? AND SKU_ID IS NULL"
                + " AND STYLE_DISPLAY_CONTENT_TYPE_CD = 'PRODUCT_NAME' AND STYLE_DISPLAY_CONTENT_HIST_ID > ?", Integer.class, COLOR, maxDch)).isEqualTo(1);
        assertThat(color().get("FIRST_DISPLAYED_AT")).isNotNull();
    }

    @Test
    @DisplayName("동시성 ② 공개 배치와 가격 반영 배치가 같은 스타일을 동시에: 교착 없이 둘 다 끝남 (SKU → 스타일 잠금 순서, IM-173 A)")
    void concurrentWithPriceBatch() throws Exception {
        PriceChangeService.Created c = as(MD, () -> prices.create(MD, new CreateInput("파자마 세트 특가", null,
                List.of(new Line("SALE_PRICE", STYLE, null, null, BigDecimal.valueOf(62_100), NOW.plusMinutes(1), null, "MARKDOWN")), null)));
        long hist = c.priceHistIds().getFirst();
        clock.set(NOW.plusMinutes(2));
        for (int i = 0; i < 3; i++) {
            parallel(() -> priceBatch.applyPrices(), () -> batch.startDisplay());
        }
        assertThat(style().get("FIRST_DISPLAYED_AT")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT APPLIED_AT FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", LocalDateTime.class, hist)).isNotNull();
    }

    // ---------------------------------------------------------------- 도우미

    /** 지운 표시 내용 이력 행을 그대로 다시 넣는다 (생성 컬럼 DISPLAY_SCOPE_CD는 뺌) */
    private void reinsert(List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            m.remove("DISPLAY_SCOPE_CD");
            new SimpleJdbcInsert(jdbc).withTableName("PRD_STYLE_DISPLAY_CONTENT_HIST").usingColumns(m.keySet().toArray(String[]::new)).execute(m);
        }
    }

    static final JsonMapper JSON = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    private Map<String, Long> checks(BatchRunRow run) {
        Map<String, Object> m = JSON.readValue(run.resultSummaryJson, Map.class);
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map<String, Object> c : (List<Map<String, Object>>) m.get("checks"))
            out.put((String) c.get("rule"), ((Number) c.get("violations")).longValue());
        return out;
    }

    private static byte[] rehash(Map<String, Object> r) {
        try {
            tools.jackson.databind.json.JsonMapper sorted = tools.jackson.databind.json.JsonMapper.builder()
                    .enable(tools.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            d.update(sorted.writeValueAsString(JSON.readValue((String) r.get("CONTENT_JSON"), Object.class)).getBytes(StandardCharsets.UTF_8));
            if (r.get("MEDIA_EVIDENCE_JSON") != null) {
                @SuppressWarnings("unchecked") List<Map<String, Object>> ev = JSON.readValue((String) r.get("MEDIA_EVIDENCE_JSON"), List.class);
                ev.forEach(e -> e.remove("경로"));
                d.update(sorted.writeValueAsString(ev).getBytes(StandardCharsets.UTF_8));
            }
            return d.digest();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Map<String, Object>> newHist() {
        return jdbc.queryForList("SELECT * FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = ? AND STYLE_DISPLAY_CONTENT_HIST_ID > ? ORDER BY STYLE_DISPLAY_CONTENT_HIST_ID",
                STYLE, maxDch);
    }

    private Map<String, Object> style() {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE WHERE STYLE_ID = ?", STYLE);
    }

    private Map<String, Object> color() {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", COLOR);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
    }

    private void parallel(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<?> fa = ex.submit(() -> { go.await(); return a.call(); });
            Future<?> fb = ex.submit(() -> { go.await(); return b.call(); });
            go.countDown();
            fa.get(60, TimeUnit.SECONDS);
            fb.get(60, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
    }
}
