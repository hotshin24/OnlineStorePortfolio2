package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.relation.RelationMapper;
import com.shop.product.relation.RelationService;
import com.shop.product.relation.RelationService.Group;
import com.shop.product.relation.RelationService.Input;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 담당자가 고른 연관 상품 (PC-403 A, PC-406 A). 1 울 코트 MW26FWCT001, 2 캐시미어 니트 MW26FWKN002. 시각은 2026-12-06 12:00 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StyleRelationTest.FixedClock.class})
class StyleRelationTest {

    @TestConfiguration
    static class FixedClock {
        @Bean @Primary Clock relationClock() { return Clock.fixed(Instant.parse("2026-12-06T03:00:00Z"), ZoneId.of("Asia/Seoul")); }
    }

    static final long COAT = 1, KNIT = 2, MD = 7;
    static final String COAT_NO = "MW26FWCT001", KNIT_NO = "MW26FWKN002";
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);

    @Autowired JdbcTemplate jdbc;
    @Autowired RelationService relations;

    @BeforeEach
    @AfterEach
    void clean() { jdbc.update("DELETE FROM PRD_STYLE_RELATION"); }

    private static Input in(String no, String type) { return new Input(null, no, null, type, null, null, null, null, null, null); }
    private List<Group> shown(String no) { return relations.pairings(SalesChannel.PC, no); }
    private static List<String> nos(List<Group> g) { return g.stream().flatMap(x -> x.items().stream()).map(i -> i.card().card().styleNo).toList(); }
    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable r) {
        assertThatThrownBy(r).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    @DisplayName("보이기: 컬러마다 고른 것이 나뉘고, 코디는 고른 쪽만, 셋업은 양쪽에서 보인다. 고른 것이 없으면 빈 목록")
    void shows() {
        assertThat(shown(COAT_NO)).isEmpty();
        Long color = jdbc.queryForObject("SELECT MIN(STYLE_COLOR_ID) FROM PRD_STYLE_COLOR WHERE STYLE_ID = 1", Long.class);
        relations.add(MD, COAT, new Input(color, KNIT_NO, null, "COORDINATION", " 함께 입으면 좋은 니트 ", 2, null, null, null, null));
        List<Group> g = shown(COAT_NO);
        assertThat(g).singleElement().satisfies(x -> {
            assertThat(x.styleColorId()).isEqualTo(color);
            assertThat(x.items().getFirst().title()).isEqualTo("함께 입으면 좋은 니트");
        });
        assertThat(nos(g)).containsExactly(KNIT_NO);
        assertThat(shown(KNIT_NO)).isEmpty();
        relations.add(MD, COAT, in(KNIT_NO, "SETUP_PAIR"));
        assertThat(nos(shown(KNIT_NO))).containsExactly(COAT_NO);
        assertThat(relations.list(COAT)).hasSize(2);
    }

    @Test
    @DisplayName("살 수 없으면 빠진다: 판매 중지, 모두 품절, 기간 밖, 사용 안 함. 저장한 것은 그대로다")
    void hides() {
        long id = relations.add(MD, COAT, in(KNIT_NO, "COORDINATION"));
        assertThat(nos(shown(COAT_NO))).containsExactly(KNIT_NO);
        List<Map<String, Object>> stock = jdbc.queryForList("SELECT t.STOCK_ID, t.SAFETY_STOCK_QTY FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = 2");
        List<Map<String, Object>> sold = jdbc.queryForList("SELECT * FROM INV_STOCK WHERE STOCK_ID IN (SELECT t.STOCK_ID FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = 2)");
        try {
            for (var s : stock) jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY, SAFETY_STOCK_MANUAL_YN = 'Y', SOLD_OUT_AT = COALESCE(SOLD_OUT_AT, NOW(6)) WHERE STOCK_ID = ?", s.get("STOCK_ID"));
            assertThat(shown(COAT_NO)).as("품절").isEmpty();
        } finally {
            for (var s : sold) jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = ?, SAFETY_STOCK_MANUAL_YN = ?, SOLD_OUT_AT = ? WHERE STOCK_ID = ?", s.get("SAFETY_STOCK_QTY"), s.get("SAFETY_STOCK_MANUAL_YN"), s.get("SOLD_OUT_AT"), s.get("STOCK_ID"));
        }
        assertThat(nos(shown(COAT_NO))).containsExactly(KNIT_NO);
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'SUSPENDED' WHERE STYLE_ID = 2");
        try {
            assertThat(shown(COAT_NO)).as("판매 중지").isEmpty();
            assertThat(relations.list(COAT)).singleElement().satisfies(r -> assertThat(r.relatedSaleStatusCd).isEqualTo("SUSPENDED"));
            fails(ErrorCode.STYLE_INPUT_INVALID, () -> relations.add(MD, COAT, in(KNIT_NO, "SUBSTITUTE")));
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE' WHERE STYLE_ID = 2");
        }
        relations.change(MD, id, new Input(null, KNIT_NO, null, "COORDINATION", null, 1, null, NOW, null, 0));
        assertThat(shown(COAT_NO)).as("끝난 기간").isEmpty();
        relations.change(MD, id, new Input(null, KNIT_NO, null, "COORDINATION", null, 1, NOW, null, "N", 1));
        assertThat(shown(COAT_NO)).as("사용 안 함").isEmpty();
        assertThatThrownBy(() -> relations.remove(id, 1)).isInstanceOf(RowVersionConflictException.class);
        relations.remove(id, 2);
    }

    @Test
    @DisplayName("못 잇는 것: 자기 자신, 없는 품번, 남의 컬러, 같은 짝 두 번, 뒤집힌 셋업, 돌고 도는 후속")
    void refuses() {
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> relations.add(MD, COAT, in(COAT_NO, "COORDINATION")));
        fails(ErrorCode.STYLE_NOT_FOUND, () -> relations.add(MD, COAT, in("NONE", "COORDINATION")));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> relations.add(MD, COAT, in(KNIT_NO, "RECOMMENDED")));
        Long other = jdbc.queryForObject("SELECT MIN(STYLE_COLOR_ID) FROM PRD_STYLE_COLOR WHERE STYLE_ID = 2", Long.class);
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> relations.add(MD, COAT, new Input(other, KNIT_NO, null, "COORDINATION", null, null, null, null, null, null)));
        relations.add(MD, COAT, in(KNIT_NO, "SETUP_PAIR"));
        fails(ErrorCode.STYLE_RELATION_DUPLICATE, () -> relations.add(MD, COAT, in(KNIT_NO, "SETUP_PAIR")));
        fails(ErrorCode.STYLE_RELATION_DUPLICATE, () -> relations.add(MD, KNIT, in(COAT_NO, "SETUP_PAIR")));
        relations.add(MD, COAT, in(KNIT_NO, "SUCCESSOR"));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> relations.add(MD, KNIT, in(COAT_NO, "SUCCESSOR")));
    }

    @Test
    @DisplayName("동시에: 두 담당자가 서로를 후속으로 이어도 하나만 된다")
    void loopAtOnce() throws Exception {
        for (int round = 0; round < 5; round++) {
            clean();
            CountDownLatch go = new CountDownLatch(1);
            List<CompletableFuture<Boolean>> tries = List.of(tryAdd(go, COAT, KNIT_NO), tryAdd(go, KNIT, COAT_NO));
            go.countDown();
            assertThat(tries.stream().filter(CompletableFuture::join).count()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_RELATION", Integer.class)).isEqualTo(1);
        }
    }

    private CompletableFuture<Boolean> tryAdd(CountDownLatch go, long style, String no) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                go.await();
                relations.add(MD, style, in(no, "SUCCESSOR"));
                return true;
            } catch (BusinessException e) {
                return false;
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
