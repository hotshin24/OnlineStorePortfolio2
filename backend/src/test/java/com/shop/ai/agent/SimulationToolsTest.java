package com.shop.ai.agent;

import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Talk;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.Actual;
import com.shop.stat.service.SimulationService.Base;
import com.shop.stat.service.SimulationService.NewPrice;
import com.shop.stat.service.SimulationService.Scenario;
import com.shop.stat.service.SimulationService.SoldOut;
import com.shop.stat.service.SimulationService.View;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 도구는 서비스의 값을 옮기기만 한다. 식은 SalesSimulationTest, 자료와 권한은 SimulationDbTest가 본다 */
class SimulationToolsTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 26), TO = LocalDate.of(2026, 12, 23);
    private final SimulationService service = mock(SimulationService.class);

    private static Call call(String said, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new Call(new AiSubject.Admin(7, 1), m, null, null, new Talk(said, null));
    }

    private Rows run(String name, Call c) { return new SimulationTools(service).all().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().query().run(c); }

    private static View view(Base base, List<Scenario> scenarios, String... notes) {
        return new View("MW26FWJK102", "Blazer", FROM, TO, 28, LocalDateTime.of(2026, 12, 24, 9, 0), null, new Actual(2, 2_580_000, null, 1_290_000L, 40, 50L, null), base, scenarios, List.of(), List.of(notes));
    }

    @Test
    @DisplayName("상품: 가정과 계산은 줄에, 실제 자료와 기준값은 요약에 나눠 준다. 가정은 사람이 넣은 것이라는 말이 늘 붙는다")
    void product() {
        SoldOut l = new SoldOut("S-L", "Black", "L", 452L, LocalDate.of(2028, 3, 20));
        Scenario s = new Scenario(20, 30, new BigDecimal("2.6"), 2_683_200, 103_200, new BigDecimal("4.0"), 670_800, 2_683_200L, new BigDecimal("25.0"), true, null,
                List.of(new NewPrice("Black", 1_290_000, new BigDecimal("1032000"), new BigDecimal("20.0"), false, true)), l, List.of(l), List.of());
        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 30)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(s), "앞으로 들어올 재고는 자료가 없어 넣지 않았습니다."));
        Rows r = run("simulate_product", call("MW26FWJK102를 20% 할인하고 주문이 30% 늘면?", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 30));
        assertThat(r.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("projectedSalesAmt", 2_683_200L).containsEntry("salesDiffAmt", 103_200L).containsEntry("discountRt", 20)
                .containsEntry("firstSoldOut", "Black / L").containsEntry("firstSoldOutDt", "2028-03-20").containsEntry("afterCostAmt", null));
        assertThat(r.summary()).containsEntry("soldQty", 2L).containsEntry("salesAmt", 2_580_000L).containsEntry("baseAmt", 2_580_000L).containsEntry("limitRt", 40);
        assertThat(r.conditions()).containsEntry("from", "2026-11-26").containsEntry("to", "2026-12-23");
        assertThat(r.conditions().get("note").toString()).contains("예측이 아니다", "들어올 재고").doesNotContain("이번 질문에 없던");
    }

    @Test
    @DisplayName("이번 질문에 없던 숫자를 가정으로 넣으면 그 사실을 알린다. 다른 숫자의 일부는 말한 것이 아니다")
    void unsaid() {
        assertThat(SimulationTools.unsaid(call("20% 할인하면 어때?", "discountRt", 20, "qtyChangeRt", 30))).contains("주문량 변화 30%").doesNotContain("할인율");
        assertThat(SimulationTools.unsaid(call("주문이 10% 줄고 20% 할인이면", "discountRt", 20, "qtyChangeRt", -10))).isNull();
        assertThat(SimulationTools.unsaid(call("2026년에 120장 팔렸는데", "discountRt", 20, "qtyChangeRt", 0))).contains("할인율 20%");
        assertThat(SimulationTools.unsaid(call("12.5% 할인", "discountRt", 12, "qtyChangeRt", 0))).contains("할인율 12%");
        assertThat(SimulationTools.unsaid(call("원가율 35, 20%, 변화 없음", "discountRt", 20, "qtyChangeRt", 0, "costRt", 35))).isNull();
        assertThat(SimulationTools.unsaid(call("", "discountRt", 20, "qtyChangeRt", 30))).as("단추로 온 질문").isNull();
    }

    @Test
    @DisplayName("판매가 없으면 줄 없이 까닭만, 없는 품번도 줄 없이 그렇게 말한다. 받지 않는 기간은 인자 거절이다")
    void nothing() {
        when(service.product(anyLong(), eq("MW26FWJK102"), any(), any(), any(), any())).thenReturn(view(null, List.of(), "이 기간에 지금 파는 상품의 판매가 없어 계산할 수 없습니다."));
        Rows none = run("simulate_product", call("", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 0));
        assertThat(none.rows()).isEmpty();
        assertThat(none.summary()).doesNotContainKey("baseAmt");
        assertThat(none.conditions().get("note").toString()).contains("계산할 수 없습니다");
        Rows unknown = run("simulate_product", call("", "styleNo", "MW26FWJK999", "discountRt", 20, "qtyChangeRt", 0));
        assertThat(unknown.rows()).isEmpty();
        assertThat(unknown.conditions().get("note").toString()).contains("상품이 없다");
        when(service.sales(any(), any(), any(), any())).thenThrow(new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "기간"));
        assertThatThrownBy(() -> run("simulate_sales", call("", "discountRt", 20, "qtyChangeRt", 0))).isInstanceOf(AiTool.BadArgument.class);
    }

    @Test
    @DisplayName("할인율과 주문량 변화는 필수이고, 원가율은 도구 기록에 남기지 않는다")
    void params() {
        assertThat(new SimulationTools(service).all()).allSatisfy(t -> {
            assertThat(t.requiredParams()).contains("discountRt", "qtyChangeRt").doesNotContain("costRt");
            assertThat(t.params()).filteredOn(p -> p.name().equals("costRt")).singleElement().satisfies(p -> assertThat(p.kept()).isFalse());
        });
    }
}
