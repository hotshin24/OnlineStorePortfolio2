package com.shop.member.productalert;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.code.CodeCache;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.SalesChannel;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.productalert.ProductAlertService.Input;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.member.wishlist.WishlistService;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.product.service.StyleLifecycleService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * 찜과 재입고·발매 알림 (회원 C-402 A, 구현 IM-1503~IM-1505). 회원은 테스트마다 새로 가입시킨다.
 * 재입고는 품절인 사이즈 7(컬러 5, 현재고 12), 발매는 사이즈 6의 컬러 4를 쓰고 끝나면 되돌린다.
 */
@SpringBootTest(properties = "shop.member.product-alert.send-enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class WishlistAndAlertTest {

    static final String CH = "X-Sales-Channel", PW = "Shop!2026pw", ALERTS = "/api/members/me/product-alerts", WISH = "/api/members/me/wishlist";
    static final long SKU = 7, STOCK = 12, COLOR = 5, LAUNCH_COLOR = 4;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired WishlistService wishes;
    @Autowired ProductAlertService alerts;
    @Autowired ProductAlertBatchService batch;
    @Autowired MemberWithdrawalBatchService withdrawals;
    @Autowired NotificationSender sender;
    @Autowired FieldCipher cipher;
    @Autowired com.shop.member.service.UnsubscribeService unsubscribeLinks;
    @Autowired CodeCache codes;
    @Autowired Clock clock;
    @Autowired com.shop.member.setting.MemberSettingService settings;

    record Member(long id, String access) {}

    long maxSend, maxLedger, maxAlert, maxWish;
    Map<String, Object> stock, color, price;
    @Autowired com.shop.member.wishlist.PriceDropService drops;
    @Autowired com.shop.member.service.ConsentService consents;

    /** 보내는 시간대를 보는 시계만 바꾼다 (한국 시간) */
    private void hour(String kst) {
        for (Object o : List.of(batch, drops)) ReflectionTestUtils.setField(o, "hours", Clock.fixed(java.time.Instant.parse("2026-12-25T" + kst + "+09:00"), java.time.ZoneOffset.UTC));
    }

    private Map<String, Object> send(long sendId) { return jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", sendId); }

    /** 발송기가 그 신청의 알림을 잡아 보내게 한다 */
    private void deliver(Member m, long sendId) throws Exception {
        String key = (String) send(sendId).get("SEND_KEY_VAL");
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET SCHEDULED_SEND_AT = ? WHERE NOTIFICATION_SEND_ID = ? AND NOTIFICATION_SEND_STATUS_CD = 'PENDING'", now().minusSeconds(1), sendId);
        NotificationTestSupport.withRealContact(jdbc, cipher, m.id(), () -> {
            for (NotificationSender.Claim c : sender.claim(10, key)) if (c.id() == sendId) sender.send(c);
        });
    }

    private long sendIdOf(long alertId) { return (Long) row(alertId).get("NOTIFICATION_SEND_ID"); }

    @BeforeEach
    void save() {
        hour("12:00:00");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxAlert = max("PRODUCT_NOTIFICATION_REQUEST_ID", "MBR_PRODUCT_NOTIFICATION_REQUEST");
        maxWish = max("WISHLIST_ITEM_ID", "MBR_WISHLIST_ITEM");
        stock = jdbc.queryForMap("SELECT NORMAL_QTY, SOLD_OUT_AT FROM INV_STOCK WHERE STOCK_ID = ?", STOCK);
        price = jdbc.queryForMap("SELECT c.CURRENT_SALE_PRICE_AMT, h.PRICE_HIST_ID, h.APPLIED_AT FROM PRD_STYLE_COLOR c JOIN PRD_PRICE_HIST h ON h.PRICE_HIST_ID = c.CURRENT_PRICE_HIST_ID WHERE c.STYLE_COLOR_ID = ?", COLOR);
        color = jdbc.queryForMap("SELECT SALE_START_AT, SALE_STATUS_CD FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", LAUNCH_COLOR);
    }

    @AfterEach
    void restore() {
        ReflectionTestUtils.setField(batch, "hours", clock);
        ReflectionTestUtils.setField(drops, "hours", clock);
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'MBR_WISH_PRICE_DROP_SEND'");
        jdbc.update("UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = ? WHERE STYLE_COLOR_ID = ?", price.get("CURRENT_SALE_PRICE_AMT"), COLOR);
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", price.get("APPLIED_AT"), price.get("PRICE_HIST_ID"));
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'N' WHERE CODE_GROUP_CD = 'MEMBER_POLICY' AND CODE_CD = 'WISH_PRICE_DROP_SEND_YN'");
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD IN ('MBR_PRODUCT_NOTIFICATION_SEND', 'MBR_PRODUCT_NOTIFICATION_PURGE')");
        jdbc.update("DELETE FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE PRODUCT_NOTIFICATION_REQUEST_ID > ?", maxAlert);
        jdbc.update("DELETE FROM MBR_WISHLIST_ITEM WHERE WISHLIST_ITEM_ID > ?", maxWish);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? AND LEDGER_KEY_VAL LIKE 'OPENING:T%'", maxLedger);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, SOLD_OUT_AT = ? WHERE STOCK_ID = ?", stock.get("NORMAL_QTY"), stock.get("SOLD_OUT_AT"), STOCK);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ?, SALE_STATUS_CD = ? WHERE STYLE_COLOR_ID = ?", color.get("SALE_START_AT"), color.get("SALE_STATUS_CD"), LAUNCH_COLOR);
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '50' WHERE CODE_GROUP_CD = 'MEMBER_POLICY' AND CODE_CD = 'RESTOCK_REQUEST_MAX_COUNT'");
        codes.reload();
    }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private LocalDateTime now() { return LocalDateTime.now(clock); }

    private Member join() throws Exception {
        String ci = "CI-" + UUID.randomUUID(), email = "w" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String txn = JsonPath.read(mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}"))
                .andReturn().getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "이찜", LocalDate.of(1990, 5, 1), "FEMALE", false,
                "010-" + (1000 + Math.floorMod(ci.hashCode(), 9000)) + "-" + (1000 + Math.floorMod(email.hashCode(), 9000)), "SKT", ci));
        Cookie join = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(join).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\",\"password\":\"" + PW
                + "\",\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class, (String) JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo"));
        MvcResult l = mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"dev-wish\"}")).andReturn();
        return new Member(id, JsonPath.read(l.getResponse().getContentAsString(), "$.accessToken"));
    }

    private MvcResult call(MockHttpServletRequestBuilder b, Member m, String json, int status) throws Exception {
        b.header(CH, "PC").header("Authorization", "Bearer " + m.access());
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        MvcResult r = mvc.perform(b).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r;
    }

    private static <T> T read(MvcResult r, String path) throws Exception { return JsonPath.read(r.getResponse().getContentAsString(), path); }

    private static String restock(long skuId, String source) { return "{\"type\":\"RESTOCK\",\"skuId\":" + skuId + ",\"source\":\"" + source + "\"}"; }

    private long request(Member m) { return alerts.request(m.id(), SalesChannel.PC, new Input("RESTOCK", SKU, null, "PRODUCT_DETAIL")).alert().alertId(); }

    /** 판매 가능 수량을 orderable로 만들고, 정상 수량이 qty만큼 늘어난 원장을 남긴다 */
    private long arrive(int qty, int orderable) {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = SAFETY_STOCK_QTY + RESERVED_QTY + ALLOCATED_QTY + ?, SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", orderable, STOCK);
        LocalDateTime at = now();
        jdbc.update("INSERT INTO INV_STOCK_LEDGER (STOCK_ID, STOCK_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, 'OPENING_STOCK', ?, ?, ?, 'SYSTEM', 'TEST', ?)", STOCK, "OPENING:T" + UUID.randomUUID(), at.toLocalDate(), qty, at);
        return max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
    }

    private void soldOut() { jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = SAFETY_STOCK_QTY + RESERVED_QTY + ALLOCATED_QTY, SOLD_OUT_AT = ? WHERE STOCK_ID = ?", now(), STOCK); }

    private Map<String, Object> row(long alertId) { return jdbc.queryForMap("SELECT * FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE PRODUCT_NOTIFICATION_REQUEST_ID = ?", alertId); }

    private String status(long alertId) { return (String) row(alertId).get("REQUEST_STATUS_CD"); }

    private int sends(long alertId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE BUSINESS_REF_TYPE_CD = 'MBR_PRODUCT_NOTIFICATION_REQUEST' AND BUSINESS_REF_ID = ? AND NOTIFICATION_SEND_ID > ?", Integer.class, alertId, maxSend);
    }

    private static <T> List<T> together(int n, java.util.function.IntFunction<Callable<T>> work) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(n);
        try (ExecutorService ex = Executors.newFixedThreadPool(n)) {
            List<Future<T>> fs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Callable<T> w = work.apply(i);
                fs.add(ex.submit(() -> { gate.await(); return w.call(); }));
            }
            List<T> out = new ArrayList<>();
            for (Future<T> f : fs) out.add(f.get());
            return out;
        }
    }

    // ---------------------------------------------------------------- 찜

    @Test
    @DisplayName("찜: 다시 찜하면 처음 찜한 때와 화면이 그대로, 목록은 새 것부터 이어 읽기, 남의 찜은 보이지 않음, 지우기는 두 번 불러도 204")
    void wishlist() throws Exception {
        Member m = join(), other = join();
        MvcResult first = call(put(WISH + "/5"), m, "{\"source\":\"PRODUCT_DETAIL\",\"preferredSkuId\":7}", 200);
        MvcResult again = call(put(WISH + "/5"), m, "{\"source\":\"PRODUCT_LIST\"}", 200);
        assertThat(again.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = ?", m.id());
        assertThat(r.get("WISHLIST_SOURCE_CD")).isEqualTo("PRODUCT_DETAIL");
        assertThat(r.get("WISHLIST_CHANNEL_CD")).isEqualTo("PC");
        assertThat(r.get("CREATED_BY")).isEqualTo(Long.toString(m.id()));
        assertThat(r.get("WISHLISTED_SALE_PRICE_AMT")).isEqualTo(jdbc.queryForObject("SELECT CURRENT_SALE_PRICE_AMT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 5", java.math.BigDecimal.class));
        // 끝났거나 없는 기획전 번호는 오류가 아니라 번호 없이 저장
        call(put(WISH + "/4"), m, "{\"source\":\"EXHIBITION\",\"exhibitionNo\":\"EXH9912-9999\"}", 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = ? AND WISHLIST_SOURCE_CD = 'EXHIBITION' AND SOURCE_EXHIBITION_ID IS NULL", Integer.class, m.id())).isEqualTo(1);

        MvcResult p1 = call(get(WISH + "?size=1"), m, null, 200);
        assertThat(WishlistAndAlertTest.<Integer>read(p1, "$.items[0].styleColorId")).isEqualTo(4);
        assertThat(WishlistAndAlertTest.<Integer>read(p1, "$.totalCount")).isEqualTo(2);
        MvcResult p2 = call(get(WISH + "?size=1&cursor=" + read(p1, "$.nextCursor")), m, null, 200);
        assertThat(WishlistAndAlertTest.<Integer>read(p2, "$.items[0].styleColorId")).isEqualTo(5);
        assertThat(WishlistAndAlertTest.<Boolean>read(p2, "$.items[0].available")).isTrue();
        assertThat(WishlistAndAlertTest.<Boolean>read(p2, "$.items[0].soldOut")).isTrue();
        assertThat(WishlistAndAlertTest.<Integer>read(p2, "$.items[0].preferredSkuId")).isEqualTo(7);
        assertThat(WishlistAndAlertTest.<Integer>read(p2, "$.items[0].sizes[0].skuId")).isEqualTo(7);
        assertThat(WishlistAndAlertTest.<String>read(p2, "$.items[0].sizes[0].saleState")).isEqualTo("ON_SALE");
        assertThat(WishlistAndAlertTest.<String>read(p2, "$.items[0].source")).isEqualTo("PRODUCT_DETAIL");
        assertThat(WishlistAndAlertTest.<List<Integer>>read(call(get(WISH + "/keys"), m, null, 200), "$.styleColorIds")).containsExactly(4, 5);
        assertThat(WishlistAndAlertTest.<List<Integer>>read(call(get(WISH + "/keys"), other, null, 200), "$.styleColorIds")).isEmpty();

        // 찜했을 때의 값과 내린 금액. 내린 것만 보기
        assertThat(WishlistAndAlertTest.<Object>read(p2, "$.items[0].droppedAmt")).isNull();
        assertThat(WishlistAndAlertTest.<Integer>read(call(get(WISH + "?dropped=true"), m, null, 200), "$.totalCount")).isZero();
        jdbc.update("UPDATE MBR_WISHLIST_ITEM SET WISHLISTED_SALE_PRICE_AMT = WISHLISTED_SALE_PRICE_AMT + 7000 WHERE MEMBER_ID = ? AND STYLE_COLOR_ID = 5", m.id());
        MvcResult cheaper = call(get(WISH + "?dropped=true&size=1"), m, null, 200);
        assertThat(WishlistAndAlertTest.<Integer>read(cheaper, "$.totalCount")).isEqualTo(1);
        assertThat(WishlistAndAlertTest.<Integer>read(cheaper, "$.items[0].styleColorId")).isEqualTo(5);
        assertThat(WishlistAndAlertTest.<Integer>read(cheaper, "$.items[0].droppedAmt")).isEqualTo(7000);
        assertThat(WishlistAndAlertTest.<Integer>read(cheaper, "$.items[0].savedPriceAmt") - WishlistAndAlertTest.<Integer>read(cheaper, "$.items[0].salePriceAmt")).isEqualTo(7000);
        assertThat(WishlistAndAlertTest.<Object>read(cheaper, "$.nextCursor")).isNull();

        call(delete(WISH + "/5"), other, null, 204);
        assertThat(wishes.keys(m.id())).containsExactly(4L, 5L);
        call(delete(WISH + "/5"), m, null, 204);
        call(delete(WISH + "/5"), m, null, 204);
        assertThat(wishes.keys(m.id())).containsExactly(4L);
    }

    @Test
    @DisplayName("찜 거절: 모르는 화면·다른 컬러의 사이즈·틀린 커서 400, 보이지 않는 컬러·없는 컬러 404, 로그인 없으면 401. 찜한 뒤 내려간 상품은 이름만")
    void wishlistRejected() throws Exception {
        Member m = join();
        call(put(WISH + "/5"), m, "{\"source\":\"UNKNOWN\"}", 400);
        call(put(WISH + "/5"), m, "{\"source\":\"PRODUCT_DETAIL\",\"preferredSkuId\":6}", 400);
        call(get(WISH + "?cursor=xx"), m, null, 400);
        call(put(WISH + "/7"), m, "{\"source\":\"PRODUCT_DETAIL\"}", 404);
        call(put(WISH + "/999999"), m, "{\"source\":\"PRODUCT_DETAIL\"}", 404);
        assertThat(mvc.perform(get(WISH).header(CH, "PC")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(wishes.keys(m.id())).isEmpty();
        jdbc.update("INSERT INTO MBR_WISHLIST_ITEM (MEMBER_ID, STYLE_COLOR_ID, WISHLIST_SOURCE_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 7, 'PRODUCT_DETAIL', 'MEMBER', ?)", m.id(), m.id());
        MvcResult r = call(get(WISH), m, null, 200);
        assertThat(WishlistAndAlertTest.<Boolean>read(r, "$.items[0].available")).isFalse();
        assertThat(WishlistAndAlertTest.<String>read(r, "$.items[0].styleNm")).isNotBlank();
        assertThat(r.getResponse().getContentAsString()).doesNotContain("MW26FWKN002");
    }

    @Test
    @DisplayName("동시성: 같은 찜 8건이 함께 와도 한 행이고 모두 같은 답")
    void sameWishTogether() throws Exception {
        Member m = join();
        for (int round = 0; round < 5; round++) {
            List<WishlistService.Saved> r = together(8, i -> () -> wishes.add(m.id(), SalesChannel.PC, 5, new WishlistService.Input("PRODUCT_LIST", null, null)));
            assertThat(r).extracting(WishlistService.Saved::wishlistItemId).containsOnly(r.getFirst().wishlistItemId());
            assertThat(wishes.keys(m.id())).containsExactly(5L);
            wishes.remove(m.id(), 5);
        }
    }

    // ---------------------------------------------------------------- 신청

    @Test
    @DisplayName("신청: 처음 201, 다시 200(마지막 화면으로), 품절이 아니면 409, 판매 중인 컬러의 발매 409, 없는 사이즈 404, 틀린 종류 400, 남의 취소는 204여도 남음")
    void requestAndCancel() throws Exception {
        Member m = join(), other = join();
        MvcResult r = call(post(ALERTS), m, restock(SKU, "PRODUCT_DETAIL"), 201);
        int id = read(r, "$.alertId");
        assertThat(WishlistAndAlertTest.<String>read(r, "$.status")).isEqualTo("WAITING");
        assertThat(row(id).get("DELETE_DUE_AT")).isEqualTo(((LocalDateTime) row(id).get("REQUESTED_AT")).plusDays(90));
        assertThat(WishlistAndAlertTest.<Integer>read(call(post(ALERTS), m, restock(SKU, "WISHLIST"), 200), "$.alertId")).isEqualTo(id);
        assertThat(row(id).get("REQUEST_SOURCE_CD")).isEqualTo("WISHLIST");

        assertThat(WishlistAndAlertTest.<String>read(call(post(ALERTS), m, restock(6, "PRODUCT_DETAIL"), 409), "$.code")).isEqualTo("PRODUCT_ALERT_NOT_SOLD_OUT");
        assertThat(WishlistAndAlertTest.<String>read(call(post(ALERTS), m, "{\"type\":\"LAUNCH\",\"styleColorId\":4,\"source\":\"PRODUCT_DETAIL\"}", 409), "$.code")).isEqualTo("PRODUCT_ALERT_ALREADY_ON_SALE");
        call(post(ALERTS), m, restock(999999, "PRODUCT_DETAIL"), 404);
        call(post(ALERTS), m, restock(11, "PRODUCT_DETAIL"), 404);   // 숨긴 사이즈
        call(post(ALERTS), m, "{\"type\":\"PRICE\",\"skuId\":7,\"source\":\"PRODUCT_DETAIL\"}", 400);
        call(post(ALERTS), m, "{\"type\":\"LAUNCH\",\"styleColorId\":4,\"source\":\"CART\"}", 400);

        assertThat(WishlistAndAlertTest.<Integer>read(call(get(ALERTS + "/keys"), m, null, 200), "$.restock[0].skuId")).isEqualTo((int) SKU);
        MvcResult list = call(get(ALERTS), m, null, 200);
        assertThat(WishlistAndAlertTest.<Boolean>read(list, "$.items[0].available")).isTrue();
        assertThat(WishlistAndAlertTest.<Boolean>read(list, "$.items[0].canRequestAgain")).isFalse();
        assertThat(WishlistAndAlertTest.<String>read(list, "$.items[0].sizeCd")).isEqualTo("M");
        assertThat(WishlistAndAlertTest.<Integer>read(call(get(ALERTS), other, null, 200), "$.totalCount")).isZero();

        call(delete(ALERTS + "/" + id), other, null, 204);
        assertThat(status(id)).isEqualTo("WAITING");
        call(delete(ALERTS + "/" + id), m, null, 204);
        call(delete(ALERTS + "/" + id), m, null, 204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE MEMBER_ID = ?", Integer.class, m.id())).isZero();
    }

    @Test
    @DisplayName("한도: 한도가 1이면 두 사이즈를 동시에 신청해도 하나만 되고, 다른 하나는 409와 한도")
    void limitTogether() throws Exception {
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '1' WHERE CODE_GROUP_CD = 'MEMBER_POLICY' AND CODE_CD = 'RESTOCK_REQUEST_MAX_COUNT'");
        codes.reload();
        long[] skus = {7, 8};
        for (int round = 0; round < 5; round++) {
            Member m = join();
            List<Integer> r = together(2, i -> () -> call2(m, restock(skus[i], "PRODUCT_DETAIL")));
            assertThat(r).containsExactlyInAnyOrder(201, 409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE MEMBER_ID = ?", Integer.class, m.id())).isEqualTo(1);
        }
    }

    private int call2(Member m, String json) throws Exception {
        MvcResult r = mvc.perform(post(ALERTS).header(CH, "PC").header("Authorization", "Bearer " + m.access()).contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
        if (r.getResponse().getStatus() == 409) assertThat(WishlistAndAlertTest.<Integer>read(r, "$.limit")).isEqualTo(1);
        return r.getResponse().getStatus();
    }

    // ---------------------------------------------------------------- 보내기

    @Test
    @DisplayName("재입고 발송: 3개 미만이면 보내지 않음, 1개 입고면 신청한 순서로 5명까지, 나머지는 다음 입고 때, 이미 보낸 신청은 다시 보내지 않음")
    void restockQuota() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 7; i++) ids.add(request(join()));
        arrive(1, 2);
        assertThat(batch.sendRestock(SKU)).as("판매 가능 2개").isZero();
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1 WHERE STOCK_ID = ?", STOCK);
        assertThat(batch.sendRestock(SKU)).isEqualTo(5);
        assertThat(ids).extracting(this::status).containsExactly("SEND_REQUESTED", "SEND_REQUESTED", "SEND_REQUESTED", "SEND_REQUESTED", "SEND_REQUESTED", "WAITING", "WAITING");
        assertThat(batch.sendRestock(SKU)).as("같은 입고로는 더 보내지 않음").isZero();
        long second = arrive(1, 4);
        assertThat(batch.sendRestock(SKU)).isEqualTo(2);
        assertThat(row(ids.get(6)).get("SOURCE_STOCK_LEDGER_ID")).isEqualTo(second);
        assertThat(ids).allSatisfy(id -> assertThat(sends(id)).isEqualTo(1));
    }

    @Test
    @DisplayName("앞 신청자가 정지 중이면 건너뛰고 다음 사람에게 보낸다. 정지가 풀리면 다음 입고 때 받는다 (23번이 찾음)")
    void suspendedDoesNotBlock() throws Exception {
        List<Member> ms = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            ms.add(join());
            ids.add(request(ms.get(i)));
        }
        for (int i = 0; i < 5; i++) jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", ms.get(i).id());
        arrive(1, 4);
        assertThat(batch.sendRestock(SKU)).isEqualTo(2);
        assertThat(ids).extracting(this::status).containsExactly("WAITING", "WAITING", "WAITING", "WAITING", "WAITING", "SEND_REQUESTED", "SEND_REQUESTED");
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE' WHERE MEMBER_ID = ?", ms.get(0).id());
        arrive(1, 4);
        batch.sendRestock(SKU);
        assertThat(status(ids.get(0))).isEqualTo("SEND_REQUESTED");
    }

    @Test
    @DisplayName("발송을 켜지 않으면 한 건도 보내지 않는다")
    void disabled() throws Exception {
        long id = request(join());
        arrive(10, 10);
        ReflectionTestUtils.setField(batch, "sendEnabled", false);
        try {
            batch.send();
            assertThat(status(id)).isEqualTo("WAITING");
        } finally {
            ReflectionTestUtils.setField(batch, "sendEnabled", true);
        }
        batch.send();
        assertThat(status(id)).isEqualTo("SEND_REQUESTED");
    }

    @Test
    @DisplayName("시간대: 21시부터는 만들지 않고 08시에 보낸다. 20시 59분에 만들어 21시에 보내려던 알림은 아침까지 미룬다 (알림시간 A)")
    void hours() throws Exception {
        Member m = join();
        long id = request(m);
        arrive(5, 5);
        hour("21:00:00");
        batch.send();
        assertThat(status(id)).isEqualTo("WAITING");
        hour("20:59:59");
        batch.send();
        assertThat(status(id)).isEqualTo("SEND_REQUESTED");
        hour("21:00:00");
        long send = sendIdOf(id);
        LocalDateTime before = now();
        deliver(m, send);
        assertThat(send(send)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "PENDING").containsEntry("RETRY_CNT", 0);
        assertThat((LocalDateTime) send(send).get("SCHEDULED_SEND_AT")).isBetween(before.plusHours(11).minusSeconds(1), now().plusHours(11));
        assertThat(status(id)).isEqualTo("SEND_REQUESTED");
        hour("08:00:00");
        deliver(m, send);
        assertThat(send(send)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "ACCEPTED");
    }

    @Test
    @DisplayName("보내기 직전: 밤사이 다시 품절이면 보내지 않고 대기로 돌아가, 다음 입고 때 새 알림을 받는다")
    void soldOutBeforeMorning() throws Exception {
        Member m = join();
        long id = request(m);
        arrive(5, 5);
        batch.sendRestock(SKU);
        long first = sendIdOf(id);
        LocalDateTime askedAt = (LocalDateTime) row(id).get("REQUESTED_AT");
        soldOut();
        deliver(m, first);
        assertThat(send(first)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED").containsEntry("SUPPRESS_REASON_CD", "BUSINESS_CONDITION_GONE").containsEntry("VENDOR_ACCEPTED_AT", null);
        assertThat(row(id)).containsEntry("REQUEST_STATUS_CD", "WAITING").containsEntry("NOTIFICATION_SEND_ID", null).containsEntry("SOURCE_STOCK_LEDGER_ID", null)
                .containsEntry("REQUESTED_AT", askedAt);
        arrive(5, 5);
        assertThat(batch.sendRestock(SKU)).isEqualTo(1);
        long second = sendIdOf(id);
        assertThat(second).isNotEqualTo(first);
        deliver(m, second);
        assertThat(send(second)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "ACCEPTED");
    }

    @Test
    @DisplayName("보내기 직전: 밤사이 취소했거나 정지됐거나 발송을 껐으면 업체를 부르지 않는다")
    void canceledBeforeMorning() throws Exception {
        Member a = join(), b = join(), c = join();
        long ia = request(a), ib = request(b), ic = request(c);
        arrive(5, 5);
        batch.sendRestock(SKU);
        long sa = sendIdOf(ia), sb = sendIdOf(ib), sc = sendIdOf(ic);
        alerts.cancel(a.id(), ia);
        deliver(a, sa);
        assertThat(send(sa)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "CANCELED");
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", b.id());
        deliver(b, sb);
        assertThat(send(sb)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED");
        assertThat(status(ib)).isEqualTo("WAITING");
        ReflectionTestUtils.setField(batch, "sendEnabled", false);
        try {
            deliver(c, sc);
        } finally {
            ReflectionTestUtils.setField(batch, "sendEnabled", true);
        }
        assertThat(send(sc)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED").containsEntry("VENDOR_ACCEPTED_AT", null);
    }

    @Test
    @DisplayName("수신 설정: 가입할 때 행이 생기고, 끄면 건너뛰어 다음 사람이 받는다. 이미 만든 알림도 보내기 직전에 멈추고, 신청은 남는다 (C-250 A)")
    void notificationSetting() throws Exception {
        Member a = join(), b = join();
        long ia = request(a), ib = request(b);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_SETTING WHERE MEMBER_ID IN (?, ?)", Integer.class, a.id(), b.id())).isEqualTo(2);
        call(put("/api/members/me/notification-settings"), a, "{\"restock\":false,\"launch\":true,\"rowVersion\":0}", 200);
        arrive(5, 5);
        batch.sendRestock(SKU);
        assertThat(status(ia)).isEqualTo("WAITING");
        assertThat(status(ib)).isEqualTo("SEND_REQUESTED");
        long send = sendIdOf(ib);
        call(put("/api/members/me/notification-settings"), b, "{\"restock\":false,\"launch\":true,\"rowVersion\":0}", 200);
        deliver(b, send);
        assertThat(send(send)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED").containsEntry("VENDOR_ACCEPTED_AT", null);
        assertThat(status(ib)).isEqualTo("WAITING");
        call(put("/api/members/me/notification-settings"), b, "{\"restock\":true,\"launch\":true,\"rowVersion\":1}", 200);
        call(put("/api/members/me/notification-settings"), a, "{\"restock\":true,\"launch\":true,\"rowVersion\":1}", 200);
        batch.sendRestock(SKU);
        assertThat(status(ia)).as("꺼 둔 동안의 입고는 다시 켜도 보내지 않는다 (IM-1578 A)").isEqualTo("WAITING");
        assertThat(status(ib)).isEqualTo("WAITING");
        arrive(5, 5);
        batch.sendRestock(SKU);
        assertThat(status(ia)).as("켠 뒤의 새 입고부터").isEqualTo("SEND_REQUESTED");
        assertThat(status(ib)).isEqualTo("SEND_REQUESTED");
        batch.sendRestock(SKU);
        assertThat(sends(ia)).as("두 번 보내지 않는다").isEqualTo(1);
    }

    @Test
    @DisplayName("재고는 그대로인데 화면에서 잠깐 내려가 돌아온 신청은 다시 보일 때 받는다. 그보다 앞선 입고로는 보내지 않는다 (23번이 찾음 D23-54)")
    void hiddenForAWhile() throws Exception {
        Member a = join();
        long id = request(a);
        long ledger = arrive(5, 5);
        batch.sendRestock(SKU);
        long color = ((Number) row(id).get("STYLE_COLOR_ID")).longValue();
        String shown = jdbc.queryForObject("SELECT DISPLAY_YN FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", String.class, color);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", color);
        try {
            deliver(a, sendIdOf(id));
            assertThat(status(id)).isEqualTo("WAITING");
        } finally {
            jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = ? WHERE STYLE_COLOR_ID = ?", shown, color);
        }
        batch.sendRestock(SKU);
        assertThat(status(id)).isEqualTo("SEND_REQUESTED");
        assertThat(((Number) row(id).get("SOURCE_STOCK_LEDGER_ID")).longValue()).isEqualTo(ledger);
    }

    @Test
    @DisplayName("발매 수신을 껐다 켬: 꺼 둔 동안 판매를 시작한 컬러는 보내지 않고, 켠 뒤에 시작하는 컬러는 보낸다. 재입고 설정과 섞이지 않는다 (IM-1578 A)")
    void launchPaused() throws Exception {
        Member paused = join(), resumed = join();
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ? WHERE STYLE_COLOR_ID = ?", now().plusDays(3), LAUNCH_COLOR);
        long p = alerts.request(paused.id(), SalesChannel.PC, new Input("LAUNCH", null, LAUNCH_COLOR, "PRODUCT_DETAIL")).alert().alertId();
        long r = alerts.request(resumed.id(), SalesChannel.PC, new Input("LAUNCH", null, LAUNCH_COLOR, "PRODUCT_DETAIL")).alert().alertId();
        for (Member m : List.of(paused, resumed)) call(put("/api/members/me/notification-settings"), m, "{\"restock\":true,\"launch\":false,\"rowVersion\":0}", 200);
        call(put("/api/members/me/notification-settings"), resumed, "{\"restock\":true,\"launch\":true,\"rowVersion\":1}", 200);   // 판매 시작 전에 다시 켬
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ? WHERE STYLE_COLOR_ID = ?", now().minusSeconds(1), LAUNCH_COLOR);
        assertThat(batch.sendLaunch(LAUNCH_COLOR)).isEqualTo(1);
        assertThat(status(r)).isEqualTo("SEND_REQUESTED");
        assertThat(status(p)).isEqualTo("WAITING");
        call(put("/api/members/me/notification-settings"), paused, "{\"restock\":true,\"launch\":true,\"rowVersion\":1}", 200);   // 시작한 뒤에 다시 켬
        assertThat(batch.sendLaunch(LAUNCH_COLOR)).isZero();
        assertThat(status(p)).as("신청은 남는다").isEqualTo("WAITING");
    }

    @Test
    @DisplayName("동시성: 수신을 끄는 것과 보내기가 겹쳐도 끈 뒤에는 업체를 부르지 않고, 알림은 많아야 하나")
    void offWhileSending() throws Exception {
        for (int i = 0; i < 5; i++) {
            Member a = join();
            soldOut();
            long id = request(a);
            arrive(5, 5);
            together(2, k -> () -> k == 0 ? (Object) batch.sendRestock(SKU)
                    : settings.change(a.id(), new com.shop.member.setting.MemberSettingService.Notifications(false, true, 0L)));
            assertThat(sends(id)).isLessThanOrEqualTo(1);
            if (status(id).equals("SEND_REQUESTED")) {
                long send = sendIdOf(id);
                deliver(a, send);
                assertThat(send(send)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED").containsEntry("VENDOR_ACCEPTED_AT", null);
            }
            assertThat(status(id)).as("신청은 남는다").isEqualTo("WAITING");
            alerts.cancel(a.id(), id);
        }
    }

    @Test
    @DisplayName("발송기가 잡은 뒤에 취소해도 업체를 부르지 않는다")
    void canceledAfterClaim() throws Exception {
        Member m = join();
        long id = request(m);
        arrive(5, 5);
        batch.sendRestock(SKU);
        long send = sendIdOf(id);
        List<NotificationSender.Claim> claims = sender.claim(10, (String) send(send).get("SEND_KEY_VAL"));
        assertThat(claims).hasSize(1);
        alerts.cancel(m.id(), id);
        sender.send(claims.getFirst());
        assertThat(send(send)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED").containsEntry("VENDOR_ACCEPTED_AT", null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE PRODUCT_NOTIFICATION_REQUEST_ID = ?", Integer.class, id)).isZero();
    }

    @Test
    @DisplayName("동시성: 보내기 4개가 함께 돌아도 신청마다 알림은 하나")
    void sendTogether() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) ids.add(request(join()));
        arrive(10, 10);
        assertThat(together(4, i -> () -> batch.sendRestock(SKU)).stream().mapToInt(x -> x).sum()).isEqualTo(6);
        assertThat(ids).allSatisfy(id -> assertThat(sends(id)).isEqualTo(1));
    }

    @Test
    @DisplayName("동시성: 취소 ∥ 보내기. 취소한 신청의 알림은 만들어지지 않았거나 취소됨")
    void cancelWhileSending() throws Exception {
        Member m = join();
        for (int round = 0; round < 15; round++) {
            soldOut();
            long id = request(m);
            arrive(5, 5);
            together(2, i -> () -> {
                if (i == 0) alerts.cancel(m.id(), id);
                else batch.sendRestock(SKU);
                return null;
            });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE PRODUCT_NOTIFICATION_REQUEST_ID = ?", Integer.class, id)).isZero();
            assertThat(jdbc.queryForList("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE BUSINESS_REF_ID = ? AND NOTIFICATION_TYPE_CD = 'MBR_RESTOCK' AND NOTIFICATION_SEND_ID > ?",
                    String.class, id, maxSend)).allMatch("CANCELED"::equals);
        }
    }

    @Test
    @DisplayName("결과: 보내지면 SENT와 30일 뒤 삭제, 다시 신청하면 같은 행이 대기로, 늦게 온 옛 결과는 바꾸지 못함, 모두 실패하면 FAILED")
    void results() throws Exception {
        Member m = join();
        long id = request(m);
        arrive(5, 5);
        batch.sendRestock(SKU);
        String key = jdbc.queryForObject("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", String.class, row(id).get("NOTIFICATION_SEND_ID"));
        NotificationTestSupport.withRealContact(jdbc, cipher, m.id(), () -> {
            for (NotificationSender.Claim c : sender.claim(10, key)) sender.send(c);
            sender.inquire((Long) row(id).get("NOTIFICATION_SEND_ID"));
        });
        assertThat(status(id)).isEqualTo("SENT");
        assertThat(row(id).get("DELETE_DUE_AT")).isEqualTo(((LocalDateTime) row(id).get("NOTIFICATION_SENT_AT")).plusDays(30));

        long oldSend = (Long) row(id).get("NOTIFICATION_SEND_ID");
        soldOut();
        ProductAlertService.Created again = alerts.request(m.id(), SalesChannel.PC, new Input("RESTOCK", SKU, null, "CART"));
        assertThat(again.created()).isFalse();
        assertThat(again.alert().alertId()).isEqualTo(id);
        assertThat(row(id)).containsEntry("REQUEST_STATUS_CD", "WAITING").containsEntry("NOTIFICATION_SEND_ID", null).containsEntry("SOURCE_STOCK_LEDGER_ID", null);
        assertThat(batch.sendRestock(SKU)).as("신청 전에 들어온 입고로는 보내지 않음").isZero();
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET BUSINESS_APPLIED_AT = NULL WHERE NOTIFICATION_SEND_ID = ?", oldSend);
        sender.applyRetry(oldSend);
        assertThat(status(id)).isEqualTo("WAITING");

        arrive(5, 5);
        assertThat(batch.sendRestock(SKU)).isEqualTo(1);
        long send = (Long) row(id).get("NOTIFICATION_SEND_ID");
        assertThat(send).isNotEqualTo(oldSend);
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET NOTIFICATION_SEND_STATUS_CD = 'FAILED', FAILURE_REASON_CD = 'OTHER', RESULT_CONFIRMED_AT = ?, RETAIN_UNTIL_AT = ? WHERE NOTIFICATION_SEND_ID = ?",
                now(), now().plusMonths(12), send);
        batch.send();
        assertThat(status(id)).isEqualTo("FAILED");
    }

    // ---------------------------------------------------------------- 발매, 정리, 탈퇴

    @Test
    @DisplayName("발매: 판매 전 컬러만 신청하고 시작 30일 뒤 삭제 예정, 시작 전에는 보내지 않고 시작하면 보냄. 시작일이 바뀌면 삭제 예정일도 따라감")
    void launch() throws Exception {
        Member m = join();
        LocalDateTime start = now().plusDays(3).withNano(0);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ? WHERE STYLE_COLOR_ID = ?", start, LAUNCH_COLOR);
        long id = alerts.request(m.id(), SalesChannel.PC, new Input("LAUNCH", null, LAUNCH_COLOR, "PRODUCT_DETAIL")).alert().alertId();
        assertThat(row(id).get("DELETE_DUE_AT")).isEqualTo(start.plusDays(30));
        assertThat(batch.sendLaunch(LAUNCH_COLOR)).isZero();
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ? WHERE STYLE_COLOR_ID = ?", start.plusDays(4), LAUNCH_COLOR);
        batch.purge();
        assertThat(row(id).get("DELETE_DUE_AT")).isEqualTo(start.plusDays(34));
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ? WHERE STYLE_COLOR_ID = ?", now().minusMinutes(1), LAUNCH_COLOR);
        assertThat(batch.sendLaunch(LAUNCH_COLOR)).isEqualTo(1);
        assertThat(batch.sendLaunch(LAUNCH_COLOR)).isZero();
        assertThat(sends(id)).isEqualTo(1);
    }

    @Test
    @DisplayName("단종: 그 컬러의 찜과 신청만 지움. 사이즈 단종이면 찜은 남음")
    void discontinued() throws Exception {
        Member m = join();
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_START_AT = ? WHERE STYLE_COLOR_ID = ?", now().plusDays(3), LAUNCH_COLOR);
        long launch = alerts.request(m.id(), SalesChannel.PC, new Input("LAUNCH", null, LAUNCH_COLOR, "PRODUCT_DETAIL")).alert().alertId(), kept = request(m);
        wishes.add(m.id(), SalesChannel.PC, LAUNCH_COLOR, new WishlistService.Input("PRODUCT_LIST", null, null));
        wishes.add(m.id(), SalesChannel.PC, COLOR, new WishlistService.Input("PRODUCT_LIST", null, null));
        batch.onDiscontinued(new StyleLifecycleService.Discontinued(null, LAUNCH_COLOR, null));
        assertThat(status(launch)).as("아직 단종이 아니면 지우지 않음").isEqualTo("WAITING");
        jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = 'DISCONTINUED', DISCONTINUED_AT = ?, DISCONTINUATION_REASON_CD = 'LOW_SALES' WHERE STYLE_COLOR_ID = ?", now(), LAUNCH_COLOR);
        try {
            batch.onDiscontinued(new StyleLifecycleService.Discontinued(null, LAUNCH_COLOR, null));
        } finally {
            jdbc.update("UPDATE PRD_STYLE_COLOR SET SALE_STATUS_CD = ?, DISCONTINUED_AT = NULL, DISCONTINUATION_REASON_CD = NULL WHERE STYLE_COLOR_ID = ?", color.get("SALE_STATUS_CD"), LAUNCH_COLOR);
        }
        assertThat(wishes.keys(m.id())).containsExactly(COLOR);
        assertThat(alerts.keys(m.id()).launch()).isEmpty();
        assertThat(status(kept)).isEqualTo("WAITING");
    }

    @Test
    @DisplayName("정리: 삭제 예정이 지난 신청만 지움")
    void purge() throws Exception {
        Member m = join();
        long old = request(m), fresh = request(join());
        jdbc.update("UPDATE MBR_PRODUCT_NOTIFICATION_REQUEST SET DELETE_DUE_AT = ? WHERE PRODUCT_NOTIFICATION_REQUEST_ID = ?", now().minusSeconds(1), old);
        batch.purge();
        assertThat(alerts.keys(m.id()).restock()).isEmpty();
        assertThat(status(fresh)).isEqualTo("WAITING");
    }

    @Test
    @DisplayName("탈퇴 확정: 찜과 신청을 지우고 아직 나가지 않은 알림을 취소. 유예 중에는 새로 찜하거나 신청하지 못하고, 확정 뒤에는 보내기가 새 알림을 만들지 않음")
    void withdrawal() throws Exception {
        Member m = join();
        long id = request(m);
        wishes.add(m.id(), SalesChannel.PC, COLOR, new WishlistService.Input("PRODUCT_LIST", null, null));
        arrive(5, 5);
        jdbc.update("INSERT INTO ORD_CART (MEMBER_ID, SKU_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'SYSTEM', 'TEST')", m.id(), SKU);
        batch.sendRestock(SKU);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ?, WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REASON_CD = 'LOW_USAGE' WHERE MEMBER_ID = ?",
                now().minusDays(8), now().minusMinutes(1), m.id());
        call(put(WISH + "/4"), m, "{\"source\":\"PRODUCT_LIST\"}", 403);
        call(post(ALERTS), m, restock(8, "PRODUCT_DETAIL"), 403);
        withdrawals.confirmWithdrawals();
        assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m.id())).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = ?) + (SELECT COUNT(*) FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE MEMBER_ID = ?)",
                Integer.class, m.id(), m.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM ORD_CART WHERE MEMBER_ID = ?) + (SELECT COUNT(*) FROM MBR_MEMBER_SETTING WHERE MEMBER_ID = ?)",
                Integer.class, m.id(), m.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE BUSINESS_REF_ID = ? AND NOTIFICATION_SEND_ID > ? AND NOTIFICATION_TYPE_CD = 'MBR_RESTOCK'",
                String.class, id, maxSend)).isEqualTo("CANCELED");
        assertThat(batch.sendOne(id, null, Map.of())).isFalse();
    }

    // ---------------------------------------------------------------- 가격 인하 알림 (C-406 조건부 A)

    /** 이메일 광고에 동의하고, 살 수 있는 상품을 찜하고 알림을 켠 회원 */
    private Member watcher() throws Exception {
        Member m = join();
        consents.change(m.id(), List.of(new com.shop.member.service.ConsentService.Change("ADVERTISING_EMAIL", true, null)), "PC", null);
        wishes.add(m.id(), SalesChannel.PC, COLOR, new WishlistService.Input("PRODUCT_DETAIL", null, null));
        call(put(WISH + "/5/price-alert"), m, null, 204);
        return m;
    }

    private void switchOn() {
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'Y' WHERE CODE_GROUP_CD = 'MEMBER_POLICY' AND CODE_CD = 'WISH_PRICE_DROP_SEND_YN'");
        codes.reload();
        arrive(5, 5);
        drops.send();   // 처음 실행은 기준 때만 남긴다
    }

    /** 처음 값에서 won만큼 낮은 값이 지금 적용됐다 */
    private void priceDownBy(int won) {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET CURRENT_SALE_PRICE_AMT = ? - ? WHERE STYLE_COLOR_ID = ?", price.get("CURRENT_SALE_PRICE_AMT"), won, COLOR);
        jdbc.update("UPDATE PRD_PRICE_HIST SET APPLIED_AT = ? WHERE PRICE_HIST_ID = ?", now(), price.get("PRICE_HIST_ID"));
    }

    private List<Map<String, Object>> priceSends(Member m) {
        return jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'MBR_WISH_PRICE_DROP' AND MEMBER_ID = ? ORDER BY NOTIFICATION_SEND_ID", m.id());
    }

    private static String state(Map<String, Object> send) { return (String) send.get("NOTIFICATION_SEND_STATUS_CD"); }

    @Test
    @DisplayName("가격 알림 켜기: 두 번 켜도 같다. 광고 동의가 없으면 409, 찜하지 않았으면 404, 찜할 때의 값을 모르면 409. 스위치가 N이면 값이 내려도 알림이 0건이고 화면이 그것을 안다")
    void priceAlertSwitch() throws Exception {
        Member m = join();
        call(put(WISH + "/5/price-alert"), m, null, 404);
        wishes.add(m.id(), SalesChannel.PC, COLOR, new WishlistService.Input("PRODUCT_DETAIL", null, null));
        assertThat(WishlistAndAlertTest.<String>read(call(put(WISH + "/5/price-alert"), m, null, 409), "$.code")).isEqualTo("MARKETING_CONSENT_REQUIRED");
        consents.change(m.id(), List.of(new com.shop.member.service.ConsentService.Change("ADVERTISING_EMAIL", true, null)), "PC", null);
        call(put(WISH + "/5/price-alert"), m, null, 204);
        call(put(WISH + "/5/price-alert"), m, null, 204);
        MvcResult list = call(get(WISH), m, null, 200);
        assertThat(WishlistAndAlertTest.<Boolean>read(list, "$.items[0].priceAlert")).isTrue();
        assertThat(WishlistAndAlertTest.<Boolean>read(list, "$.priceAlertSending")).isFalse();
        assertThat(settings.priceDrop(m.id())).isTrue();

        arrive(5, 5);
        drops.send();
        priceDownBy(1000);
        drops.send();
        assertThat(priceSends(m)).isEmpty();

        call(delete(WISH + "/5/price-alert"), m, null, 204);
        call(delete(WISH + "/5/price-alert"), m, null, 204);
        assertThat(WishlistAndAlertTest.<Boolean>read(call(get(WISH), m, null, 200), "$.items[0].priceAlert")).isFalse();
        jdbc.update("UPDATE MBR_WISHLIST_ITEM SET WISHLISTED_SALE_PRICE_AMT = NULL WHERE MEMBER_ID = ?", m.id());
        assertThat(WishlistAndAlertTest.<String>read(call(put(WISH + "/5/price-alert"), m, null, 409), "$.code")).isEqualTo("PRICE_ALERT_NOT_AVAILABLE");
        assertThat(WishlistAndAlertTest.<Object>read(call(get(WISH), m, null, 200), "$.items[0].priceAlert")).isNull();
    }

    @Test
    @DisplayName("가격 알림 보내기: 새로 내린 값만 한 번. 올랐다가 같은 값으로 돌아오면 보내지 않고 더 내리면 다시 보낸다. 켜기 전부터 내려 있던 것은 보내지 않는다")
    void priceDropped() throws Exception {
        priceDownBy(0);
        switchOn();
        Member m = watcher();
        drops.send();
        assertThat(priceSends(m)).isEmpty();
        priceDownBy(1000);
        drops.send();
        drops.send();
        assertThat(priceSends(m)).hasSize(1);
        Map<String, Object> first = priceSends(m).getFirst();
        assertThat(first).containsEntry("ADVERTISING_YN", "Y").containsEntry("NOTIFICATION_CHANNEL_CD", "EMAIL");
        assertThat((String) first.get("TEMPLATE_VARIABLE_JSON")).contains("찜가격", "현재가격", "#token=").doesNotContain("%");
        deliver(m, (Long) first.get("NOTIFICATION_SEND_ID"));
        assertThat(state(priceSends(m).getFirst())).isEqualTo("ACCEPTED");
        Map<String, Object> w = jdbc.queryForMap("SELECT * FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = ?", m.id());
        assertThat(w.get("PRICE_DROP_NOTIFIED_AT")).isNotNull();
        assertThat(((java.math.BigDecimal) price.get("CURRENT_SALE_PRICE_AMT")).subtract((java.math.BigDecimal) w.get("PRICE_DROP_NOTIFIED_PRICE_AMT"))).isEqualByComparingTo("1000");

        priceDownBy(500);
        drops.send();
        priceDownBy(1000);
        drops.send();
        assertThat(priceSends(m)).as("같은 값으로 돌아옴").hasSize(1);
        priceDownBy(2000);
        drops.send();
        assertThat(priceSends(m)).hasSize(2);
    }

    @Test
    @DisplayName("가격 알림 거두기: 만든 뒤 끄거나, 찜을 지우거나, 수신거부 링크를 쓰면 취소된다. 값이 오르거나 품절되면 보내기 직전에 멈추고, 더 내리면 옛 알림 대신 새 값으로 만든다. 밤에는 미룬다")
    void priceAlertWithdrawn() throws Exception {
        switchOn();
        Member off = watcher(), removed = watcher(), refused = watcher(), up = watcher(), lower = watcher();
        priceDownBy(1000);
        drops.send();
        for (Member m : List.of(off, removed, refused, up, lower)) assertThat(priceSends(m)).hasSize(1);
        call(delete(WISH + "/5/price-alert"), off, null, 204);
        call(delete(WISH + "/5"), removed, null, 204);
        String token = ((String) priceSends(refused).getFirst().get("TEMPLATE_VARIABLE_JSON")).replaceAll("(?s).*#token=([A-Za-z0-9_-]+).*", "$1");
        String api = "/api/members/unsubscribe";
        assertThat(mvc.perform(post(api).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token.substring(2) + "\"}")).andReturn().getResponse().getStatus()).isEqualTo(400);
        for (int i = 0; i < 2; i++) assertThat(mvc.perform(post(api).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}")).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForMap("SELECT AGREED_YN, CONSENT_PATH_CD FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL' AND CURRENT_YN = 'Y'", refused.id()))
                .containsEntry("AGREED_YN", "N").containsEntry("CONSENT_PATH_CD", "UNSUBSCRIBE_LINK");
        for (Member m : List.of(off, removed, refused)) assertThat(state(priceSends(m).getFirst())).isEqualTo("CANCELED");

        long upId = (Long) priceSends(up).getFirst().get("NOTIFICATION_SEND_ID");
        hour("22:30:00");
        deliver(up, upId);
        assertThat(state(send(upId))).as("밤이라 미룸").isEqualTo("PENDING");
        hour("12:00:00");
        priceDownBy(0);
        deliver(up, upId);
        assertThat(state(send(upId))).isEqualTo("SUPPRESSED");

        priceDownBy(3000);
        drops.send();
        assertThat(priceSends(lower)).hasSize(2);
        assertThat(state(priceSends(lower).getFirst())).isEqualTo("CANCELED");
        long second = (Long) priceSends(lower).getLast().get("NOTIFICATION_SEND_ID");
        soldOut();
        deliver(lower, second);
        assertThat(state(send(second))).as("품절").isEqualTo("SUPPRESSED");
        assertThat(priceSends(off)).as("끈 뒤").hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_WISHLIST_ITEM WHERE PRICE_DROP_NOTIFIED_AT IS NOT NULL AND WISHLIST_ITEM_ID > ?", Integer.class, maxWish)).isZero();
    }

    @Test
    @DisplayName("가격 알림 동시성: 끄기와 만들기가 겹쳐도 끈 뒤에 기다리는 알림이 없고, 같은 찜을 여러 번 동시에 만들어도 한 건이다")
    void priceAlertTogether() throws Exception {
        switchOn();
        for (int round = 0; round < 5; round++) {
            Member m = watcher();
            priceDownBy(1000);
            long wish = jdbc.queryForObject("SELECT WISHLIST_ITEM_ID FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = ?", Long.class, m.id());
            boolean turnOff = round % 2 == 0;
            together(4, i -> () -> {
                if (turnOff && i == 0) drops.turnOff(m.id(), COLOR);
                else ReflectionTestUtils.invokeMethod(drops, "sendOne", wish);
                return i;
            });
            long waiting = priceSends(m).stream().filter(s -> state(s).equals("PENDING")).count();
            assertThat(waiting).isEqualTo(turnOff ? 0 : 1);
            if (!turnOff) assertThat(priceSends(m)).hasSize(1);
            priceDownBy(0);
        }
    }

    private int unsubscribe(String token) throws Exception {
        return mvc.perform(post("/api/members/unsubscribe").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}")).andReturn().getResponse().getStatus();
    }

    private String token(long memberId, String item, long untilSecond) {
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt("UNSUB1|" + memberId + "|" + item + "|" + untilSecond));
    }

    @Test
    @DisplayName("이메일 수신거부 (IM-1579 A): 여는 것(GET)만으로는 그대로. 끝난 링크, 고친 링크, 다른 항목은 400. 동시에 여러 번 눌러도 이력은 한 줄. 문자 동의와 찜의 켬 표시는 그대로이고, 예약된 광고는 멈추고 필수 안내는 나간다")
    void unsubscribeByLink() throws Exception {
        switchOn();
        Member m = watcher();
        consents.change(m.id(), List.of(new com.shop.member.service.ConsentService.Change("ADVERTISING_SMS", true, null)), "PC", null);
        priceDownBy(1000);
        drops.send();
        long future = clock.instant().getEpochSecond() + 3600;
        // 근거: C34-012 F075·C-268 A·NT-37 A — 광고 발송 없이 정식 서비스가 만든 링크로 거부하고 다시 읽는다.
        String link = unsubscribeLinks.link(m.id());
        String good = java.net.URI.create(link).getFragment().substring("token=".length());
        String agreed = "SELECT AGREED_YN FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = ? AND CURRENT_YN = 'Y'";
        assertThat(mvc.perform(get("/api/members/unsubscribe?token=" + good)).andReturn().getResponse().getStatus()).isNotEqualTo(204);
        assertThat(unsubscribe(token(m.id(), "ADVERTISING_EMAIL", future - 7200))).as("끝난 링크").isEqualTo(400);
        assertThat(unsubscribe(token(m.id(), "ADVERTISING_SMS", future))).as("다른 항목").isEqualTo(400);
        assertThat(unsubscribe((good.startsWith("B") ? "C" : "B") + good.substring(1))).as("고친 링크").isEqualTo(400);
        assertThat(unsubscribe("")).isEqualTo(400);
        assertThat(jdbc.queryForObject(agreed, String.class, m.id(), "ADVERTISING_EMAIL")).isEqualTo("Y");

        assertThat(together(6, i -> () -> unsubscribe(good))).containsOnly(204);
        Map<String, Object> last = jdbc.queryForMap("SELECT * FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL' AND AGREED_YN = 'N' AND CONSENT_PATH_CD = 'UNSUBSCRIBE_LINK'", m.id());
        assertThat(last).containsEntry("CURRENT_YN", "Y").containsEntry("CREATED_BY", Long.toString(m.id()));
        assertThat(last.get("CONSENT_CHANGED_AT")).isNotNull();
        assertThat(jdbc.queryForObject(agreed, String.class, m.id(), "ADVERTISING_EMAIL")).isEqualTo("N");
        assertThat(unsubscribe(good)).as("같은 링크 두 번째 처리").isEqualTo(204);
        assertThat(jdbc.queryForObject(agreed, String.class, m.id(), "ADVERTISING_EMAIL")).isEqualTo("N");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL' AND CONSENT_PATH_CD = 'UNSUBSCRIBE_LINK'", Integer.class, m.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject(agreed, String.class, m.id(), "ADVERTISING_SMS")).isEqualTo("Y");
        assertThat(jdbc.queryForObject("SELECT PRICE_DROP_NOTIFICATION_YN FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = ?", String.class, m.id())).isEqualTo("Y");
        assertThat(state(priceSends(m).getFirst())).isEqualTo("CANCELED");
        priceDownBy(3000);
        drops.send();
        assertThat(priceSends(m)).as("거부한 뒤에는 만들지 않음").hasSize(1);

        // 처리 결과 통지는 광고가 아니라 그대로 나간다
        long notice = jdbc.queryForObject("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID = ? AND SEND_KEY_VAL = ?", Long.class, m.id(), "MBR_AD_CONSENT_RESULT:" + last.get("CONSENT_ID"));
        deliver(m, notice);
        assertThat(state(send(notice))).isEqualTo("ACCEPTED");
    }

    @Test
    @DisplayName("예약된 광고: 만든 뒤 광고 동의가 없어졌으면 종류와 상관없이 발송기가 업체를 부르기 전에 멈춘다")
    void reservedAdStops() throws Exception {
        switchOn();
        Member m = watcher();
        priceDownBy(1000);
        drops.send();
        long id = (Long) priceSends(m).getFirst().get("NOTIFICATION_SEND_ID");
        jdbc.update("UPDATE MBR_CONSENT SET AGREED_YN = 'N' WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL' AND CURRENT_YN = 'Y'", m.id());
        deliver(m, id);
        assertThat(send(id)).containsEntry("NOTIFICATION_SEND_STATUS_CD", "SUPPRESSED").containsEntry("SUPPRESS_REASON_CD", "AD_CONSENT_MISSING");
        assertThat(send(id).get("VENDOR_REQUEST_NO")).isNull();
    }
}
