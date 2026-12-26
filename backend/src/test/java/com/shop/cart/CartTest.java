package com.shop.cart;

import com.shop.TestcontainersConfiguration;
import com.shop.cart.CartService.Add;
import com.shop.cart.CartService.Item;
import com.shop.cart.CartService.Line;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.productalert.ProductAlertService;
import com.shop.member.setting.MemberSettingService;
import com.shop.member.setting.MemberSettingService.Notifications;
import com.shop.common.persistence.RowVersionConflictException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 장바구니 (주문 2-1 A~2-9 A, OC-389 A)와 알림 수신 설정 (C-326 A) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class CartTest {

    static final long MEMBER = 1;
    static final SalesChannel PC = SalesChannel.PC;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CartService carts;
    @Autowired ProductAlertService alerts;
    @Autowired MemberSettingService settings;
    @Autowired TransactionTemplate tx;
    @Autowired com.shop.member.service.MemberLockSupport memberLocks;
    @Autowired Clock clock;

    /** 지금 살 수 있는 SKU 두 개 (같은 컬러의 두 사이즈) */
    long a, b;
    long maxAlert;
    Map<String, Object> order;
    static final long ORDER = 1;

    @BeforeEach
    void save() {
        jdbc.update("DELETE FROM ORD_CART WHERE MEMBER_ID = ?", MEMBER);
        maxAlert = jdbc.queryForObject("SELECT COALESCE(MAX(PRODUCT_NOTIFICATION_REQUEST_ID), 0) FROM MBR_PRODUCT_NOTIFICATION_REQUEST", Long.class);
        order = jdbc.queryForMap("SELECT ORDER_ENTRY_PATH_CD, MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ?", ORDER);
        List<Long> ok = jdbc.queryForList("SELECT SKU_ID FROM PRD_SKU ORDER BY SKU_ID", Long.class).stream().filter(this::buyable).toList();
        assertThat(ok).as("살 수 있는 테스트 SKU").hasSizeGreaterThanOrEqualTo(2);
        a = ok.get(0);
        b = ok.get(1);
    }

    private boolean buyable(long sku) {
        try {
            carts.add(MEMBER, PC, new Add(sku, 1, null, null));
            return true;
        } catch (BusinessException e) {
            return false;
        } finally {
            jdbc.update("DELETE FROM ORD_CART WHERE MEMBER_ID = ?", MEMBER);
        }
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM ORD_CART WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE PRODUCT_NOTIFICATION_REQUEST_ID > ?", maxAlert);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_ENTRY_PATH_CD = ? WHERE ORDER_ID = ?", order.get("ORDER_ENTRY_PATH_CD"), ORDER);
        jdbc.update("UPDATE MBR_MEMBER_SETTING SET RESTOCK_NOTIFICATION_YN = 'Y', LAUNCH_NOTIFICATION_YN = 'Y' WHERE MEMBER_ID = ?", MEMBER);
    }

    private List<Item> items() { return carts.view(MEMBER, PC).items(); }
    private Item item(long sku) { return items().stream().filter(i -> i.skuId() == sku).findFirst().orElseThrow(); }
    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable r) {
        assertThatThrownBy(r).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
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

    @Test
    @DisplayName("담기: 같은 상품은 한 줄에 수량을 더하고 99개를 넘으면 409. 값이 틀리면 400, 없는 상품 404. 내린 값은 담을 때 가격과 견줘 보인다")
    void add() {
        carts.add(MEMBER, PC, new Add(a, 2, null, null));
        carts.add(MEMBER, PC, new Add(a, null, "EXHIBITION", "EXH0000-0000"));   // 없는 기획전이면 직접 담은 것으로
        carts.add(MEMBER, PC, new Add(b, 1, null, null));
        assertThat(items()).hasSize(2).first().extracting(Item::skuId).as("나중에 담은 것이 위").isEqualTo(b);
        assertThat(item(a).qty()).isEqualTo(3);
        assertThat(item(a).sku().salePriceAmt).isEqualByComparingTo(item(a).addedPriceAmt());
        assertThat(item(a).priceDropAmt()).isNull();
        assertThat(jdbc.queryForObject("SELECT ADDED_SOURCE_TYPE_CD FROM ORD_CART WHERE CART_ID = ?", String.class, item(a).cartId())).isEqualTo("DIRECT");
        jdbc.update("UPDATE ORD_CART SET ADDED_SALE_PRICE_AMT = ADDED_SALE_PRICE_AMT + 40000, ADDED_DISPLAY_PRICE_AMT = ADDED_DISPLAY_PRICE_AMT + 40000 WHERE CART_ID = ?", item(a).cartId());
        assertThat(item(a).priceDropAmt()).isEqualByComparingTo(new BigDecimal(40000));
        fails(ErrorCode.CART_QTY_EXCEEDED, () -> carts.add(MEMBER, PC, new Add(a, 97, null, null)));
        fails(ErrorCode.INVALID_REQUEST, () -> carts.add(MEMBER, PC, new Add(a, 0, null, null)));
        fails(ErrorCode.INVALID_REQUEST, () -> carts.add(MEMBER, PC, new Add(null, 1, null, null)));
        fails(ErrorCode.PRODUCT_NOT_FOUND, () -> carts.add(MEMBER, PC, new Add(99999999L, 1, null, null)));
        assertThat(item(a).qty()).isEqualTo(3);
    }

    @Test
    @DisplayName("수량과 옵션 바꾸기: 이미 담긴 옵션으로 바꾸면 합쳐지고, 같은 값이면 마지막 활동 시각이 그대로다. 남의 줄은 404, 남의 줄 지우기는 아무 일도 없다")
    void change() {
        carts.add(MEMBER, PC, new Add(a, 2, null, null));
        carts.add(MEMBER, PC, new Add(b, 3, null, null));
        long ca = item(a).cartId(), cb = item(b).cartId();
        LocalDateTime before = item(a).changedAt();
        carts.changeQty(MEMBER, ca, 2);
        assertThat(item(a).changedAt()).isEqualTo(before);
        carts.changeQty(MEMBER, ca, 5);
        assertThat(item(a).qty()).isEqualTo(5);
        assertThat(item(a).changedAt()).isAfter(before);
        fails(ErrorCode.CART_ITEM_NOT_FOUND, () -> carts.changeQty(3, ca, 1));
        fails(ErrorCode.CART_ITEM_NOT_FOUND, () -> carts.changeSku(3, PC, ca, b));
        carts.remove(3, List.of(ca));
        assertThat(items()).hasSize(2);
        carts.changeSku(MEMBER, PC, ca, b);
        assertThat(items()).hasSize(1);
        assertThat(item(b).qty()).isEqualTo(8);
        assertThat(item(b).cartId()).isEqualTo(cb);
        carts.changeSku(MEMBER, PC, cb, a);
        assertThat(item(a).cartId()).isEqualTo(cb);
        carts.remove(MEMBER, List.of(cb, 999999L));
        assertThat(items()).isEmpty();
    }

    @Test
    @DisplayName("브라우저 장바구니 옮기기: 같은 상품은 더하고, 볼 수 없는 상품은 건너뛰고 알려 주며, 50줄을 넘으면 받지 않는다")
    void importLines() {
        carts.add(MEMBER, PC, new Add(a, 1, null, null));
        CartService.Imported r = carts.importLines(MEMBER, PC, key(), List.of(new Line(a, 1), new Line(b, 1), new Line(99999999L, 1)));
        assertThat(r.movedCnt()).isEqualTo(2);
        assertThat(r.skippedSkuIds()).containsExactly(99999999L);
        assertThat(item(b).qty()).isEqualTo(1);
        Integer limit = item(a).sku().perOrderLimitQty;
        carts.importLines(MEMBER, PC, key(), List.of(new Line(a, 99)));
        assertThat(item(a).qty()).isEqualTo(limit == null ? 99 : Math.max(limit, 1));
        fails(ErrorCode.INVALID_REQUEST, () -> carts.importLines(MEMBER, PC, key(), java.util.Collections.nCopies(51, new Line(a, 1))));
        fails(ErrorCode.INVALID_REQUEST, () -> carts.importLines(MEMBER, PC, key(), List.of()));
    }

    @Test
    @DisplayName("50줄이 차면 새 상품은 409, 이미 담긴 상품은 더할 수 있고, 로그인하며 합칠 때는 넘어도 받는다. 50줄이 넘어도 열리고 지울 수 있다 (OC-369 A)")
    void fullCart() {
        // 실제 SKU는 스무 개 남짓이라 시험 동안만 SKU를 가리키는 FK 검사를 끄고 줄 수를 채운다
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
            try (var st = c.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS = 0");
                for (int i = 0; i < 49; i++)
                    st.executeUpdate("INSERT INTO ORD_CART (MEMBER_ID, SKU_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (" + MEMBER + ", " + (90000000 + i) + ", 'SYSTEM', 'TEST')");
                st.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            return null;
        });
        carts.add(MEMBER, PC, new Add(a, 1, null, null));
        fails(ErrorCode.CART_FULL, () -> carts.add(MEMBER, PC, new Add(b, 1, null, null)));
        carts.add(MEMBER, PC, new Add(a, 1, null, null));
        assertThat(carts.importLines(MEMBER, PC, key(), List.of(new Line(b, 1))).movedCnt()).isEqualTo(1);
        assertThat(items()).hasSize(51).filteredOn(i -> i.sku() == null).hasSize(49);
        carts.remove(MEMBER, items().stream().map(Item::cartId).toList());
        assertThat(items()).isEmpty();
    }

    private static String key() { return java.util.UUID.randomUUID().toString(); }

    @Test
    @DisplayName("같은 요청 키로 다시 옮기거나 두 창이 함께 옮겨도 한 번만 더하고 처음 결과를 돌려준다. 키가 다르면 더하고, 실패한 키는 다시 쓸 수 있다")
    void importOnce() throws Exception {
        String k = key();
        List<Line> lines = List.of(new Line(b, 1), new Line(99999999L, 1));
        List<CartService.Imported> r = together(4, i -> () -> carts.importLines(MEMBER, PC, k, lines));
        assertThat(r).allSatisfy(x -> assertThat(x).isEqualTo(new CartService.Imported(1, List.of(99999999L))));
        assertThat(item(b).qty()).isEqualTo(1);
        carts.importLines(MEMBER, PC, k, lines);
        assertThat(item(b).qty()).isEqualTo(1);
        fails(ErrorCode.INVALID_REQUEST, () -> carts.importLines(MEMBER, PC, null, lines));
        fails(ErrorCode.INVALID_REQUEST, () -> carts.importLines(MEMBER, PC, "짧음", lines));
        String broken = key();
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", MEMBER);
        try {
            fails(ErrorCode.MEMBER_NOT_ACTIVE, () -> carts.importLines(MEMBER, PC, broken, List.of(new Line(a, 1))));
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE' WHERE MEMBER_ID = ?", MEMBER);
        }
        carts.importLines(MEMBER, PC, broken, List.of(new Line(a, 1)));
        assertThat(item(a).qty()).isEqualTo(1);
    }

    /** 결제 반영처럼 회원 행을 공유로 잠근 뒤에 부른다. 이 잠금이 없으면 담기가 읽은 줄이 그사이 지워져 담은 것이 사라진다 */
    private void ordered() {
        tx.executeWithoutResult(s -> {
            memberLocks.lockSharedBeforeStock(MEMBER);
            carts.ordered(ORDER, MEMBER);
        });
    }

    @Test
    @DisplayName("결제 완료: 주문한 상품의 줄만 지우고, 주문한 뒤 다시 담거나 수량을 바꾼 줄은 남긴다. 바로 구매는 지우지 않는다 (OC-389 A)")
    void paid() {
        assertThat(((Number) order.get("MEMBER_ID")).longValue()).isEqualTo(MEMBER);
        long bought = jdbc.queryForObject("SELECT MIN(SKU_ID) FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, ORDER);
        long other = jdbc.queryForObject("SELECT MIN(SKU_ID) FROM PRD_SKU WHERE SKU_ID NOT IN (SELECT SKU_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?)", Long.class, ORDER);
        LocalDateTime at = jdbc.queryForObject("SELECT ORDERED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", LocalDateTime.class, ORDER);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_ENTRY_PATH_CD = 'BUY_NOW' WHERE ORDER_ID = ?", ORDER);
        row(bought, 1, at.minusMinutes(5));
        row(other, 1, at.minusMinutes(5));
        ordered();
        assertThat(skus()).containsExactlyInAnyOrder(bought, other);

        jdbc.update("UPDATE ORD_ORDER SET ORDER_ENTRY_PATH_CD = 'CART' WHERE ORDER_ID = ?", ORDER);
        jdbc.update("UPDATE ORD_CART SET ITEM_QTY = 2, LAST_CART_ACTIVITY_AT = ? WHERE MEMBER_ID = ? AND SKU_ID = ?", at.plusSeconds(1), MEMBER, bought);
        ordered();
        assertThat(skus()).as("주문한 뒤 바꾼 줄").containsExactlyInAnyOrder(bought, other);
        assertThat(jdbc.queryForObject("SELECT ITEM_QTY FROM ORD_CART WHERE MEMBER_ID = ? AND SKU_ID = ?", Integer.class, MEMBER, bought)).isEqualTo(2);

        jdbc.update("UPDATE ORD_CART SET LAST_CART_ACTIVITY_AT = ? WHERE MEMBER_ID = ? AND SKU_ID = ?", at, MEMBER, bought);
        ordered();
        assertThat(skus()).containsExactly(other);
        ordered();   // 두 번 불러도 같다
        assertThat(skus()).containsExactly(other);
    }

    private void row(long sku, int qty, LocalDateTime at) {
        jdbc.update("INSERT INTO ORD_CART (MEMBER_ID, SKU_ID, ITEM_QTY, LAST_CART_ACTIVITY_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, 'SYSTEM', 'TEST')", MEMBER, sku, qty, at);
    }

    private List<Long> skus() { return jdbc.queryForList("SELECT SKU_ID FROM ORD_CART WHERE MEMBER_ID = ? ORDER BY SKU_ID", Long.class, MEMBER); }

    @Test
    @DisplayName("동시성: 여덟 기기가 함께 담아도 한 줄에 여덟 개. 옵션 바꾸기와 겹쳐도 줄과 수량이 사라지지 않는다")
    void together() throws Exception {
        together(8, i -> () -> { carts.add(MEMBER, PC, new Add(a, 1, null, null)); return null; });
        assertThat(items()).hasSize(1);
        assertThat(item(a).qty()).isEqualTo(8);
        for (int round = 0; round < 10; round++) {
            jdbc.update("DELETE FROM ORD_CART WHERE MEMBER_ID = ?", MEMBER);
            carts.add(MEMBER, PC, new Add(a, 2, null, null));
            long id = item(a).cartId();
            together(2, i -> () -> {
                if (i == 0) carts.changeSku(MEMBER, PC, id, b);
                else carts.add(MEMBER, PC, new Add(b, 1, null, null));
                return null;
            });
            assertThat(items()).hasSize(1);
            assertThat(item(b).qty()).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("동시성: 결제 완료의 지우기와 다시 담기가 겹쳐도 다시 담은 줄은 남는다")
    void paidWhileAdding() throws Exception {
        long bought = jdbc.queryForObject("SELECT MIN(SKU_ID) FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, ORDER);
        org.junit.jupiter.api.Assumptions.assumeTrue(buyable(bought), "주문한 SKU를 지금도 살 수 있어야 함");
        LocalDateTime at = jdbc.queryForObject("SELECT ORDERED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", LocalDateTime.class, ORDER);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_ENTRY_PATH_CD = 'CART' WHERE ORDER_ID = ?", ORDER);
        for (int round = 0; round < 15; round++) {
            jdbc.update("DELETE FROM ORD_CART WHERE MEMBER_ID = ?", MEMBER);
            row(bought, 1, at.minusMinutes(1));
            together(2, i -> () -> {
                if (i == 0) ordered();
                else carts.add(MEMBER, PC, new Add(bought, 1, null, null));
                return null;
            });
            assertThat(skus()).containsExactly(bought);
            assertThat(item(bought).qty()).isBetween(1, 2);
        }
    }

    @Test
    @DisplayName("재입고 신청 표시: 품절 줄에서 신청하면 켜지고 취소하면 꺼진다 (OC-49 B)")
    void restockFlag() {
        long sku = 7;
        Map<String, Object> stock = jdbc.queryForMap("SELECT NORMAL_QTY, SOLD_OUT_AT FROM INV_STOCK WHERE STOCK_ID = 12");
        try {
            row(sku, 1, LocalDateTime.now(clock));
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = SAFETY_STOCK_QTY + RESERVED_QTY + ALLOCATED_QTY, SOLD_OUT_AT = NOW(6) WHERE STOCK_ID = 12");
            assertThat(item(sku).restockRequested()).isFalse();
            assertThat(item(sku).sku().soldOut).isTrue();
            long id = alerts.request(MEMBER, PC, new ProductAlertService.Input("RESTOCK", sku, null, "CART")).alert().alertId();
            assertThat(item(sku).restockRequested()).isTrue();
            alerts.cancel(MEMBER, id);
            assertThat(item(sku).restockRequested()).isFalse();
            fails(ErrorCode.PRODUCT_NOT_ORDERABLE, () -> carts.add(MEMBER, PC, new Add(sku, 1, null, null)));
        } finally {
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, SOLD_OUT_AT = ? WHERE STOCK_ID = 12", stock.get("NORMAL_QTY"), stock.get("SOLD_OUT_AT"));
        }
    }

    @Test
    @DisplayName("알림 수신 설정: 처음에는 둘 다 받음, 바꾸면 저장되고 옛 버전으로 바꾸면 거절. 로그인하지 않으면 401")
    void notificationSettings() throws Exception {
        Notifications n = settings.notifications(MEMBER);
        assertThat(n.restock()).isTrue();
        Notifications off = settings.change(MEMBER, new Notifications(false, true, n.rowVersion()));
        assertThat(off.restock()).isFalse();
        assertThat(off.launch()).isTrue();
        assertThatThrownBy(() -> settings.change(MEMBER, new Notifications(true, true, n.rowVersion()))).isInstanceOf(RowVersionConflictException.class);
        fails(ErrorCode.INVALID_REQUEST, () -> settings.change(MEMBER, new Notifications(null, true, off.rowVersion())));
        mvc.perform(get("/api/members/me/notification-settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/members/me/cart").header("X-Sales-Channel", "PC")).andExpect(status().isUnauthorized());
    }
}
