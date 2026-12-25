package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleRelationService;
import com.shop.product.service.StyleRelationService.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 연관 상품 (PC-403 A, PC-406 A). 실제 MySQL. 코트 1(블랙 1, 크림 2) → 니트 2(네이비 3, 크림 7은 단종) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StyleRelationTest.Clocks.class})
class StyleRelationTest {

    static final long A = 1, B = 7, COAT = 1, KNIT = 2, BLACK = 1, CREAM = 2, NAVY = 3, KNIT_CREAM = 7;
    static final String COAT_NO = "MW26FWCT001", KNIT_NO = "MW26FWKN002";
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final SalesChannel PC = SalesChannel.PC;

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary Clock relationClock() {
            return Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul"));
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired StyleRelationService service;
    @Autowired ProductQueryService products;
    @Autowired MockMvc mvc;
    List<Map<String, Object>> kept;

    @BeforeEach
    void start() {
        kept = jdbc.queryForList("SELECT * FROM PRD_STYLE_RELATION");
        jdbc.update("DELETE FROM PRD_STYLE_RELATION");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM PRD_STYLE_RELATION");
        for (Map<String, Object> r : kept)
            jdbc.update("INSERT INTO PRD_STYLE_RELATION (" + String.join(", ", r.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(r.size(), "?")) + ")", r.values().toArray());
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND REFERENCE_JSON LIKE '%연관 상품%'");
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE' WHERE STYLE_ID = ?", KNIT);
        jdbc.update("UPDATE PRD_SKU SET DISPLAY_YN = 'Y' WHERE STYLE_COLOR_ID = ?", CREAM);
    }

    private static <T> T as(long who, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(who), s::get);
    }

    private static void run(long who, Runnable r) {
        as(who, () -> { r.run(); return null; });
    }

    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private static Input in(Integer ver, Long base, String type, long style, Long color, String title) {
        return new Input(ver, base, type, style, color, title, null, null);
    }

    private long pick(long from, Long base, String type, long style, Long color) {
        return as(A, () -> service.create(from, in(null, base, type, style, color, null), A));
    }

    private List<String> shown(String styleNo, String color) {
        return service.related(PC, styleNo).get(color).stream().map(r -> r.product().styleNo + (r.colorCd() == null ? "" : "/" + r.colorCd())).toList();
    }

    private String color(long id) {
        return jdbc.queryForObject("SELECT m.COLOR_CD FROM PRD_STYLE_COLOR c JOIN PRD_COLOR m ON m.COLOR_ID = c.COLOR_ID WHERE c.STYLE_COLOR_ID = ?", String.class, id);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> item(long style, long id) {
        return ((List<Map<String, Object>>) service.list(style).get("items")).stream().filter(x -> x.get("relationId").equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("고른 컬러에서만 보이고, 숨기거나 판매를 멈추면 빠졌다가 다시 팔면 돌아온다. 보일 것이 없는 컬러는 비어 있다")
    void show() {
        assertThat(service.related(PC, COAT_NO).get(color(BLACK))).isEmpty();
        long id = pick(COAT, BLACK, "COORDINATION", KNIT, NAVY);
        assertThat(shown(COAT_NO, color(BLACK))).containsExactly(KNIT_NO + "/" + color(NAVY));
        assertThat(shown(COAT_NO, color(CREAM))).isEmpty();
        assertThat(item(COAT, id)).containsEntry("status", "VISIBLE").containsEntry("fromOther", false).containsEntry("baseColorId", BLACK);

        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'SUSPENDED' WHERE STYLE_ID = ?", KNIT);
        assertThat(shown(COAT_NO, color(BLACK))).isEmpty();
        assertThat(item(COAT, id)).containsEntry("status", "SUSPENDED");
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE' WHERE STYLE_ID = ?", KNIT);
        assertThat(shown(COAT_NO, color(BLACK))).hasSize(1);

        run(A, () -> service.turn(COAT, id, 0, false, A));
        assertThat(shown(COAT_NO, color(BLACK))).isEmpty();
        assertThat(item(COAT, id)).containsEntry("status", "HIDDEN");
        run(A, () -> service.turn(COAT, id, 1, true, A));
        run(A, () -> service.update(COAT, id, new Input(2, null, "COORDINATION", KNIT, null, " 함께 입으면 좋은 니트 ", NOW, NOW.plusDays(1)), A));
        assertThat(service.related(PC, COAT_NO).get(color(CREAM)).getFirst().title()).isEqualTo("함께 입으면 좋은 니트");
        run(A, () -> service.update(COAT, id, new Input(3, null, "COORDINATION", KNIT, null, null, null, NOW), A));
        assertThat(shown(COAT_NO, color(CREAM))).as("끝 시각부터 보이지 않는다").isEmpty();
        assertThat(item(COAT, id)).containsEntry("status", "ENDED");
        run(A, () -> service.update(COAT, id, new Input(4, null, "COORDINATION", KNIT, null, null, NOW.plusSeconds(1), null), A));
        assertThat(item(COAT, id)).containsEntry("status", "BEFORE_PERIOD");

        long old = pick(COAT, null, "COORDINATION", KNIT, KNIT_CREAM);
        assertThat(item(COAT, old)).as("단종한 컬러는 목록에 남고 고객에게는 안 보인다").containsEntry("status", "DISCONTINUED");
        assertThat(shown(COAT_NO, color(BLACK))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND REFERENCE_JSON LIKE '%연관 상품%'", Integer.class)).isEqualTo(7);
    }

    @Test
    @DisplayName("셋업 짝은 한쪽에서 고르면 양쪽에 보이고, 품절 때 대신은 기준 컬러를 살 수 없을 때만 보인다")
    void types() {
        long pair = pick(COAT, BLACK, "SETUP_PAIR", KNIT, NAVY);
        assertThat(shown(KNIT_NO, color(NAVY))).containsExactly(COAT_NO + "/" + color(BLACK));
        assertThat(item(KNIT, pair)).containsEntry("fromOther", true).containsEntry("actions", List.of()).containsEntry("styleNo", COAT_NO);
        fails(ErrorCode.STYLE_NOT_FOUND, () -> run(A, () -> service.delete(KNIT, pair, 0, A)));
        run(A, () -> service.delete(COAT, pair, 0, A));
        assertThat(shown(KNIT_NO, color(NAVY))).isEmpty();

        long sub = pick(COAT, CREAM, "SUBSTITUTE", KNIT, null);
        assertThat(shown(COAT_NO, color(CREAM))).isEmpty();
        assertThat(item(COAT, sub)).containsEntry("status", "WAITING");
        jdbc.update("UPDATE PRD_SKU SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", CREAM);
        assertThat(shown(COAT_NO, color(CREAM))).containsExactly(KNIT_NO);
        assertThat(shown(COAT_NO, color(BLACK))).isEmpty();
        assertThat(item(COAT, sub)).containsEntry("status", "VISIBLE");
    }

    @Test
    @DisplayName("거절: 자기 자신, 남의 컬러, 같은 짝, 돌고 도는 후속, 옛 행 버전")
    void refused() {
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> pick(COAT, null, "COORDINATION", COAT, null));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> pick(COAT, NAVY, "COORDINATION", KNIT, null));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> pick(COAT, null, "COORDINATION", KNIT, BLACK));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> pick(COAT, null, "COORDINATION", 987654, null));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> pick(COAT, null, "WHATEVER", KNIT, null));
        fails(ErrorCode.STYLE_NOT_FOUND, () -> pick(987654, null, "COORDINATION", KNIT, null));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(A, () -> service.create(COAT, new Input(null, null, "COORDINATION", KNIT, null, null, NOW, NOW), A)));
        long id = pick(COAT, null, "COORDINATION", KNIT, null);
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> pick(COAT, null, "COORDINATION", KNIT, null));
        pick(COAT, BLACK, "COORDINATION", KNIT, null);
        assertThat(shown(COAT_NO, color(BLACK))).as("모든 컬러와 이 컬러에서 함께 골라도 한 번").containsExactly(KNIT_NO);

        pick(COAT, null, "SUCCESSOR", KNIT, null);
        pick(KNIT, null, "SUCCESSOR", 3, null);
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> pick(3, null, "SUCCESSOR", COAT, null));
        pick(3, null, "COORDINATION", COAT, null);
        run(A, () -> service.turn(COAT, id, 0, false, A));
        assertThatThrownBy(() -> run(B, () -> service.turn(COAT, id, 0, true, B))).isInstanceOf(RowVersionConflictException.class);
        assertThatThrownBy(() -> run(B, () -> service.order(COAT, List.of(new OrderLine(id, 1)), B))).as("그사이 늘어난 줄").isInstanceOf(RowVersionConflictException.class);
    }

    @Test
    @DisplayName("순서를 바꾸면 고객에게도 그 순서로 보인다")
    void order() {
        List<Long> others = products.list(PC, null, null, ProductQueryService.Sort.NEW, null, 100).items().stream()
                .filter(c -> c.styleId != COAT && c.colors.stream().anyMatch(x -> x.sizes.stream().anyMatch(z -> z.purchasable))).map(c -> c.styleId).limit(2).toList();
        assertThat(others).hasSize(2);
        long a = pick(COAT, null, "COORDINATION", others.get(0), null), b = pick(COAT, null, "COORDINATION", others.get(1), null);
        List<String> before = shown(COAT_NO, color(BLACK));
        run(A, () -> service.order(COAT, List.of(new OrderLine(b, 0), new OrderLine(a, 0)), A));
        assertThat(shown(COAT_NO, color(BLACK))).hasSize(2).containsExactlyElementsOf(before.reversed());
    }

    @Test
    @DisplayName("함께: 두 담당자가 같은 짝을 넣으면 하나만, 서로를 후속으로 고르면 하나만, 서로를 짝으로 고르면 교착 없이 둘 다")
    void together() throws Exception {
        assertThat(both(() -> pick(COAT, null, "COORDINATION", KNIT, null), () -> pick(COAT, null, "COORDINATION", KNIT, null))).isEqualTo(1);
        assertThat(both(() -> pick(COAT, null, "SUCCESSOR", KNIT, null), () -> pick(KNIT, null, "SUCCESSOR", COAT, null))).isEqualTo(1);
        assertThat(both(() -> pick(COAT, null, "SETUP_PAIR", KNIT, null), () -> pick(KNIT, null, "SETUP_PAIR", COAT, null))).isEqualTo(2);
        assertThat(service.related(PC, COAT_NO).get(color(BLACK))).hasSize(1);
    }

    /** @return 성공한 수. 업무 거절만 실패로 세고 교착 같은 다른 오류는 시험을 깨뜨린다 */
    private static int both(Runnable a, Runnable b) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CyclicBarrier gate = new CyclicBarrier(2);
            List<Future<Boolean>> done = java.util.stream.Stream.of(a, b).map(r -> pool.submit(() -> {
                gate.await();
                try {
                    r.run();
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            })).toList();
            int n = 0;
            for (Future<Boolean> f : done) if (f.get(60, TimeUnit.SECONDS)) n++;
            return n;
        }
    }

    @Test
    @DisplayName("HTTP: 로그인 없이 읽고, 관리자 주소는 로그인이 필요하다")
    void http() throws Exception {
        pick(COAT, BLACK, "COORDINATION", KNIT, NAVY);
        mvc.perform(get("/api/products/" + COAT_NO + "/related").header(SalesChannel.HEADER, "PC")).andExpect(status().isOk())
                .andExpect(jsonPath("$." + color(BLACK) + "[0].product.styleNo").value(KNIT_NO)).andExpect(jsonPath("$." + color(BLACK) + "[0].type").value("COORDINATION"));
        mvc.perform(get("/api/products/NOTHING/related").header(SalesChannel.HEADER, "PC")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/styles/1/relations")).andExpect(status().isUnauthorized());
    }
}
