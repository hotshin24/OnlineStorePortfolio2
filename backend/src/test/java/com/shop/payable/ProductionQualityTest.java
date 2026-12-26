package com.shop.payable;

import com.shop.common.web.ErrorCode;
import com.shop.production.service.ProductionQualityService;
import com.shop.production.service.ProductionQualityService.ConfirmForm;
import com.shop.production.service.ProductionQualityService.InspectForm;
import com.shop.production.service.ProductionQualityService.StepForm;
import com.shop.production.service.ProductionQualityService.SwatchForm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 발주한 물건이 만들어지는 동안의 기록 (4차, WC-415 A): 납기 확인, 공정 일정, 공장 검품, 기준 견본. 발주의 납기는 2026-12-20 */
class ProductionQualityTest extends PayableTestSupport {

    static final LocalDate DUE = LocalDate.of(2026, 12, 20);

    @Autowired ProductionQualityService quality;

    @AfterEach
    void clean() {   // 부모 표보다 먼저 지운다 (아래 클래스의 AfterEach가 먼저 돈다)
        jdbc.update("DELETE FROM SCM_DELIVERY_CONFIRMATION WHERE INBOUND_PLAN_ID > ?", max[planKey()]);
        jdbc.update("DELETE FROM SCM_FACTORY_INSPECTION WHERE PURCHASE_ORDER_ID > ?", max[orderKey()]);
        jdbc.update("DELETE FROM SCM_PRODUCTION_SCHEDULE WHERE PURCHASE_ORDER_ID > ?", max[orderKey()]);
        jdbc.update("DELETE FROM SCM_COLOR_SWATCH WHERE SWATCH_NO LIKE 'T-28-%'");
    }

    @Test
    @DisplayName("납기 확인: 전부 늦어지면 까닭과 함께 입고 예정일이 바뀌고 앞 날짜가 남는다. 일부만 확답하면 기록만 남는다")
    void deliveryConfirmation() {
        String no = confirmed(supplier("LARGE"));
        long plan = plan(no);
        code(CLERK, () -> quality.confirm(CLERK, form(plan, DUE.plusDays(5), null, null), null), ErrorCode.PRODUCTION_RECORD_INPUT_INVALID);   // 늦는데 까닭이 없음
        as(CLERK, () -> quality.confirm(CLERK, form(plan, DUE.plusDays(5), null, "FABRIC_DELAY"), PDF));
        assertThat(dates(plan)).isEqualTo("2026-12-25 2026-12-20 PRODUCTION_DELAY");
        as(CLERK, () -> quality.confirm(CLERK, form(plan, DUE.plusDays(3), 60, "FABRIC_DELAY"), null));
        assertThat(dates(plan)).as("60장만 먼저 온다는 확답은 100장의 예정일을 바꾸지 않는다").isEqualTo("2026-12-25 2026-12-20 PRODUCTION_DELAY");
        as(CLERK, () -> quality.confirm(CLERK, form(plan, DUE, null, null), null));   // 제 날짜로 돌아옴
        assertThat(dates(plan)).isEqualTo("2026-12-20 2026-12-20 -");
        List<?> c = (List<?>) quality.ofOrder(no).get("confirmations");
        assertThat(c.stream().map(x -> ((Map<?, ?>) x).get("confirmationSn") + ":" + ((Map<?, ?>) x).get("previousDueDt") + ":" + (((Map<?, ?>) x).get("planAppliedAt") != null)))
                .containsExactly("3:2026-12-25:true", "2:2026-12-25:false", "1:2026-12-20:true");
        code(CLERK, () -> quality.confirm(CLERK, form(plan, DUE, 101, null), null), ErrorCode.PRODUCTION_RECORD_INPUT_INVALID);
        String rc = receive(no, 100);
        code(CLERK, () -> quality.confirm(CLERK, form(plan, DUE, null, null), null), ErrorCode.PRODUCTION_RECORD_STATE_CONFLICT);
        assertThat(rc).isNotNull();
    }

    @Test
    @DisplayName("공정 일정: 예정을 고쳐도 처음 예정일이 남고, 실적이 있는 단계는 뺄 수 없다. 두 사람이 동시에 저장하면 하나만 된다")
    void schedule() throws Exception {
        String no = confirmed(supplier("LARGE"));
        as(CLERK, () -> { quality.saveSchedule(CLERK, no, null, List.of(step("CUTTING", 10, null), step("SEWING", 15, null))); return null; });
        as(CLERK, () -> { quality.saveSchedule(CLERK, no, 0L, List.of(step("FABRIC_INBOUND", 7, null), step("CUTTING", 12, LocalDate.of(2026, 12, 6)), step("SEWING", 16, null))); return null; });
        Map<String, Object> d = quality.ofOrder(no);
        assertThat(((List<?>) d.get("schedule")).stream().map(x -> ((Map<?, ?>) x).get("productionStepCd") + " " + ((Map<?, ?>) x).get("plannedDt") + " " + ((Map<?, ?>) x).get("initialPlannedDt")))
                .containsExactly("FABRIC_INBOUND 2026-12-07 2026-12-07", "CUTTING 2026-12-12 2026-12-10", "SEWING 2026-12-16 2026-12-15");
        assertThat(d).containsEntry("scheduleVer", 1L);
        code(CLERK, () -> { quality.saveSchedule(CLERK, no, 1L, List.of(step("SEWING", 16, null))); return null; }, ErrorCode.PRODUCTION_RECORD_STATE_CONFLICT);
        List<StepForm> one = List.of(step("CUTTING", 12, LocalDate.of(2026, 12, 6)), step("SEWING", 17, null)), two = List.of(step("CUTTING", 12, LocalDate.of(2026, 12, 6)), step("FINISHING", 18, null));
        assertThat(both(CLERK, () -> { quality.saveSchedule(CLERK, no, 1L, one); return "OK"; }, OTHER, () -> { quality.saveSchedule(OTHER, no, 1L, two); return "OK"; }))
                .containsExactlyInAnyOrder("OK", ErrorCode.ROW_VERSION_CONFLICT);
        assertThat((List<?>) quality.ofOrder(no).get("schedule")).hasSize(2);
    }

    @Test
    @DisplayName("공장 검품: 두 사람이 동시에 적어도 순번이 겹치지 않는다. 불합격이면 까닭이 필요하고, 다른 발주의 사진은 열 수 없다")
    void inspection() throws Exception {
        String no = confirmed(supplier("LARGE")), other = confirmed(supplier("LARGE"));
        // 근거: C34-041 — 실제로 해독 가능한 사진으로 업무 경합을 시험한다.
        byte[] jpg = com.shop.fixtures.DomainEvidenceConfiguration.photo();
        code(CLERK, () -> quality.inspect(CLERK, no, check(80, 81, "PASSED", null), List.of()), ErrorCode.PRODUCTION_RECORD_INPUT_INVALID);
        code(CLERK, () -> quality.inspect(CLERK, no, check(80, 5, "FAILED", " "), List.of()), ErrorCode.PRODUCTION_RECORD_INPUT_INVALID);
        List<Object> r = both(CLERK, () -> quality.inspect(CLERK, no, check(80, 3, "PASSED", null), List.of(jpg)), OTHER, () -> quality.inspect(OTHER, no, check(80, 5, "FAILED", "봉제 불량이 많음"), List.of()));
        assertThat(r).allMatch(Long.class::isInstance);
        assertThat(jdbc.queryForList("SELECT INSPECTION_SN FROM SCM_FACTORY_INSPECTION i JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = i.PURCHASE_ORDER_ID WHERE o.PURCHASE_ORDER_NO = ? ORDER BY 1", Integer.class, no)).containsExactly(1, 2);
        long id = (Long) r.getFirst();
        assertThat(quality.photo(no, id, 0)).isEqualTo(jpg);
        code(CLERK, () -> quality.photo(other, id, 0), ErrorCode.PRODUCTION_RECORD_NOT_FOUND);
        code(CLERK, () -> quality.photo(no, id, 1), ErrorCode.PRODUCTION_RECORD_NOT_FOUND);
    }

    @Test
    @DisplayName("기준 견본: 빌려준 것은 또 빌려주지 못하고, 동시에 빌려줘도 한 곳뿐이다. 돌려받고 폐기한 이력이 남고 폐기한 것은 되살아나지 않는다")
    void swatch() throws Exception {
        long color = jdbc.queryForObject("SELECT MIN(COLOR_ID) FROM PRD_COLOR WHERE DELETED_AT IS NULL", Long.class), a = supplier("LARGE"), b = supplier("LARGE");
        long id = as(CLERK, () -> quality.addSwatch(new SwatchForm("T-28-01", color, null, null, null, "원단실 B-3")));
        code(CLERK, () -> quality.addSwatch(new SwatchForm("T-28-01", color, null, null, null, "원단실 B-4")), ErrorCode.PRODUCTION_RECORD_STATE_CONFLICT);
        LocalDate back = NOW.toLocalDate().plusDays(14);
        assertThat(both(CLERK, () -> { quality.lend(id, "STORED", a, back); return "OK"; }, OTHER, () -> { quality.lend(id, "STORED", b, back); return "OK"; }))
                .containsExactlyInAnyOrder("OK", ErrorCode.PRODUCTION_RECORD_STATE_CONFLICT);
        as(CLERK, () -> { quality.takeBack(id, "LENT", "원단실 B-3"); return null; });
        as(CLERK, () -> { quality.dispose(id, "STORED", "색이 바램"); return null; });
        code(CLERK, () -> { quality.lend(id, null, a, back); return null; }, ErrorCode.PRODUCTION_RECORD_STATE_CONFLICT);
        assertThat(quality.swatchHistory(id).stream().map(h -> h.get("afterStatusCd"))).containsExactly("DISPOSED", "STORED", "LENT", "STORED");
    }

    // ---------------------------------------------------------------- 도우미

    private static ConfirmForm form(long plan, LocalDate due, Integer qty, String delay) { return new ConfirmForm(plan, NOW.minusHours(1), due, qty, delay, null, NOW.toLocalDate().plusDays(3), "PHONE"); }

    private static StepForm step(String cd, int day, LocalDate actual) { return new StepForm(cd, null, LocalDate.of(2026, 12, day), actual, null, null, null); }

    private static InspectForm check(int sample, int bad, String judgment, String memo) { return new InspectForm("FINAL", NOW.minusHours(2), "한빛 공장", null, "2.5", sample, bad, judgment, Map.of("봉제", Math.max(bad, 1)), memo); }

    private String dates(long plan) { return jdbc.queryForObject("SELECT CONCAT(PLANNED_DT, ' ', INITIAL_PLANNED_DT, ' ', COALESCE(DELAY_REASON_CD, '-')) FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", String.class, plan); }

    private static int planKey() { return key("INBOUND_PLAN_ID"); }

    private static int orderKey() { return key("PURCHASE_ORDER_ID"); }

    private static int key(String col) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i][0].equals(col)) return i;
        throw new IllegalStateException(col);
    }
}
