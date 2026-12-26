package com.shop.production;

import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.production.service.ProductionPlanService;
import com.shop.production.service.ProductionPlanService.PlanForm;
import com.shop.production.service.SeasonPlanService;
import com.shop.production.service.SeasonPlanService.CostForm;
import com.shop.production.service.SeasonPlanService.SeasonForm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 생산 계획, 시즌 계획, 목표 원가 (4차, WC-415 A, 확정_해외조달11표.md 5장 11번) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, NotificationInsertHook.class})
class ProductionPlanTest {

    static final long MAKER = 7, BOSS = 1, OTHER = 21;
    static final LocalDate DUE = LocalDate.now().plusDays(90);

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProductionPlanService plans;
    @Autowired SeasonPlanService seasons;

    static final String[][] KEYS = {{"PRODUCTION_PLAN_ID", "SCM_PRODUCTION_PLAN"}, {"SEASON_PLAN_ID", "SCM_SEASON_PLAN"}, {"STYLE_TARGET_COST_ID", "SCM_STYLE_TARGET_COST"},
            {"STATUS_HIST_ID", "SYS_STATUS_HIST"}, {"DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG"}};
    final long[] max = new long[KEYS.length];
    String styleNo;
    long styleId = 3;   // 시험 자료에 생산 계획과 목표 원가가 없는 상품

    @BeforeEach
    void save() {
        for (int i = 0; i < KEYS.length; i++) max[i] = jdbc.queryForObject("SELECT COALESCE(MAX(" + KEYS[i][0] + "), 0) FROM " + KEYS[i][1], Long.class);
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 3", String.class);
    }

    @AfterEach
    void restore() {
        for (int i = 0; i < KEYS.length; i++) jdbc.update("DELETE FROM " + KEYS[i][1] + " WHERE " + KEYS[i][0] + " > ?", max[i]);
    }

    @Test
    @DisplayName("11: 승인한 240장을 300장으로 고치면 처음 수량 240은 그대로이고, 다시 승인받기 전에는 발주에 쓸 수 없다. 앞뒤 값과 까닭이 남는다")
    void changeAfterApproval() {
        long id = as(MAKER, () -> plans.create(MAKER, styleNo, new PlanForm(240, DUE, null, "첫 생산")));
        code(MAKER, () -> { use(id); return null; }, ErrorCode.PRODUCTION_PLAN_STATE_CONFLICT);
        code(MAKER, () -> { plans.approve(MAKER, id, ver(id)); return null; }, ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL);
        as(BOSS, () -> { plans.approve(BOSS, id, ver(id)); return null; });
        as(MAKER, () -> { use(id); return null; });
        code(MAKER, () -> { tx.executeWithoutResult(t -> plans.requireApproved(id, 2)); return null; }, ErrorCode.PRODUCTION_PLAN_INPUT_INVALID);   // 다른 스타일

        PlanForm more = new PlanForm(300, DUE.plusDays(10), null, "첫 생산");
        code(MAKER, () -> { plans.edit(MAKER, id, ver(id), more, " "); return null; }, ErrorCode.PRODUCTION_PLAN_INPUT_INVALID);
        // 승인자가 고치면 승인자가 담당이 되어 스스로 승인하지 못한다
        as(BOSS, () -> { plans.edit(BOSS, id, ver(id), more, "선주문이 많음"); return null; });
        code(BOSS, () -> { plans.approve(BOSS, id, ver(id)); return null; }, ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL);
        code(MAKER, () -> { use(id); return null; }, ErrorCode.PRODUCTION_PLAN_STATE_CONFLICT);
        as(OTHER, () -> { plans.approve(OTHER, id, ver(id)); return null; });
        as(MAKER, () -> { use(id); return null; });
        Map<String, Object> d = plans.detail(id, MAKER, true, false);
        assertThat(List.of(d.get("plannedQty"), d.get("initialPlannedQty"))).containsExactly(300, 240);
        assertThat(d.get("initialTargetInboundDt").toString()).isEqualTo(DUE.toString());
        assertThat(d.get("changes").toString()).contains("240", "300", "선주문이 많음");
        assertThat(d).containsEntry("productionPlanStatusCd", "APPROVED");
    }

    @Test
    @DisplayName("같은 스타일의 계획 둘을 동시에 만들면 차수가 겹치지 않고, 2차부터 리오더다. 같은 계획을 동시에 고치면 하나만 된다")
    void concurrent() throws Exception {
        List<Object> r = both(MAKER, () -> plans.create(MAKER, styleNo, new PlanForm(100, DUE, null, null)), OTHER, () -> plans.create(OTHER, styleNo, new PlanForm(50, DUE, null, null)));
        assertThat(r).allMatch(Long.class::isInstance);
        assertThat(jdbc.queryForList("SELECT CONCAT(PRODUCTION_ROUND_SN, REORDER_YN) FROM SCM_PRODUCTION_PLAN WHERE PRODUCTION_PLAN_ID > ? ORDER BY PRODUCTION_ROUND_SN", String.class, max[0])).containsExactly("1N", "2Y");
        long id = (Long) r.getFirst(), v = ver(id);
        assertThat(both(MAKER, () -> { plans.edit(MAKER, id, v, new PlanForm(110, DUE, null, null), null); return "OK"; }, OTHER, () -> { plans.edit(OTHER, id, v, new PlanForm(120, DUE, null, null), null); return "OK"; }))
                .containsExactlyInAnyOrder("OK", ErrorCode.ROW_VERSION_CONFLICT);
        as(MAKER, () -> { plans.cancel(id, ver(id), "만들지 않기로 함"); return null; });
        code(BOSS, () -> { plans.approve(BOSS, id, ver(id)); return null; }, ErrorCode.PRODUCTION_PLAN_STATE_CONFLICT);
    }

    @Test
    @DisplayName("시즌 예산: 고치면 승인이 풀리고 까닭이 남는다. 같은 시즌과 브랜드에 하나뿐이고 라인에는 만들 수 없다. 마감이 지난 리오더는 표시된다")
    void seasonBudget() {
        long season = jdbc.queryForObject("SELECT MIN(SEASON_ID) FROM PRD_SEASON WHERE SEASON_ID NOT IN (SELECT SEASON_ID FROM SCM_SEASON_PLAN)", Long.class);   // 시험 자료에 예산이 없는 시즌
        long brand = jdbc.queryForObject("SELECT COALESCE(b.PARENT_BRAND_ID, b.BRAND_ID) FROM PRD_STYLE s JOIN PRD_BRAND b ON b.BRAND_ID = s.BRAND_ID WHERE s.STYLE_ID = 3", Long.class);
        SeasonForm f = budget(100_000_000);
        long id = as(MAKER, () -> seasons.create(MAKER, season, brand, f));
        code(MAKER, () -> seasons.create(MAKER, season, brand, f), ErrorCode.PRODUCTION_PLAN_STATE_CONFLICT);
        for (Long line : jdbc.queryForList("SELECT BRAND_ID FROM PRD_BRAND WHERE BRAND_TYPE_CD = 'LINE' LIMIT 1", Long.class))
            code(MAKER, () -> seasons.create(MAKER, season, line, f), ErrorCode.PRODUCTION_PLAN_INPUT_INVALID);
        code(MAKER, () -> { seasons.approve(MAKER, id, 0); return null; }, ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL);
        as(BOSS, () -> { seasons.approve(BOSS, id, 0); return null; });
        code(MAKER, () -> { seasons.edit(MAKER, id, 1, budget(120_000_000), null); return null; }, ErrorCode.PRODUCTION_PLAN_INPUT_INVALID);
        as(MAKER, () -> { seasons.edit(MAKER, id, 1, budget(120_000_000), "코트를 더 만듦"); return null; });
        assertThat(jdbc.queryForObject("SELECT APPROVED_AT IS NULL FROM SCM_SEASON_PLAN WHERE SEASON_PLAN_ID = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT CHANGE_REASON_CN FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'SCM_SEASON_PLAN' AND TARGET_ROW_ID = ?", String.class, id)).isEqualTo("코트를 더 만듦");
        assertThat(seasons.list(season, null)).anySatisfy(m -> assertThat(m).containsEntry("overBudget", false));

        as(MAKER, () -> plans.create(MAKER, styleNo, new PlanForm(100, DUE, null, null)));
        long again = as(MAKER, () -> plans.create(MAKER, styleNo, new PlanForm(50, DUE, null, null)));
        assertThat(plans.detail(again, MAKER, true, false)).containsEntry("reorderDeadlinePassedYn", "Y");
    }

    @Test
    @DisplayName("목표 원가: 합계는 서버가 더하고, 고치지 않고 새 버전을 만든다. 작성한 사람과 옛 버전은 승인할 수 없다")
    void targetCost() {
        long v1 = as(MAKER, () -> seasons.createCost(MAKER, styleNo, cost("첫 견적", 32_000)));
        code(MAKER, () -> { seasons.approveCost(MAKER, v1); return null; }, ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL);
        as(BOSS, () -> { seasons.approveCost(BOSS, v1); return null; });
        long v2 = as(MAKER, () -> seasons.createCost(MAKER, styleNo, cost("원단값이 오름", 35_000)));
        long v3 = as(MAKER, () -> seasons.createCost(MAKER, styleNo, cost("다시 협의", 34_000)));
        code(BOSS, () -> { seasons.approveCost(BOSS, v2); return null; }, ErrorCode.PRODUCTION_PLAN_STATE_CONFLICT);
        as(BOSS, () -> { seasons.approveCost(BOSS, v3); return null; });
        assertThat(seasons.costs(styleNo).stream().map(m -> m.get("costVer") + ":" + ((Number) m.get("targetCostAmt")).longValue())).containsExactly("3:95000", "2:96000", "1:93000");
        code(MAKER, () -> seasons.createCost(MAKER, styleNo, new CostForm("FOB", "x", dec(0), dec(-1), dec(0), dec(0), dec(0), dec(0), null)), ErrorCode.PRODUCTION_PLAN_INPUT_INVALID);
    }

    // ---------------------------------------------------------------- 도우미

    private void use(long id) { tx.executeWithoutResult(t -> plans.requireApproved(id, styleId)); }

    private static SeasonForm budget(long amt) { return new SeasonForm(dec(amt), 40, 12_000, null, null, LocalDate.now().minusDays(1)); }

    private static CostForm cost(String why, long fabric) { return new CostForm("FOB", why, dec(298_000), dec(fabric), dec(8_000), dec(38_000), dec(12_000), dec(3_000), null); }

    private long ver(long id) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_PRODUCTION_PLAN WHERE PRODUCTION_PLAN_ID = ?", Long.class, id); }

    private static BigDecimal dec(long v) { return BigDecimal.valueOf(v); }

    private static <T> T as(long admin, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(admin), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void code(long admin, Callable<?> c, ErrorCode code) {
        try {
            as(admin, c);
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("거절되지 않음: " + code);
    }

    private static List<Object> both(long who1, Callable<?> a, long who2, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> f = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                long who = i == 0 ? who1 : who2;
                Callable<?> c = i == 0 ? a : b;
                f.add(ex.submit(() -> {
                    go.await();
                    try {
                        return as(who, c);
                    } catch (BusinessException e) {
                        return e.code();
                    }
                }));
            }
            go.countDown();
            return List.of(f.get(0).get(60, TimeUnit.SECONDS), f.get(1).get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }
}
