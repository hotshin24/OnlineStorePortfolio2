package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.BadArgument;
import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.BusinessException;
import com.shop.stat.service.SalesSimulation;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.NewPrice;
import com.shop.stat.service.SimulationService.Scenario;
import com.shop.stat.service.SimulationService.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/**
 * 경영 시뮬레이터(#14)의 도구. 화면의 [계산]과 같은 {@link SimulationService}를 부르므로 같은 조건이면 같은 값이다.
 * 할인율과 주문량 변화는 사람이 말한 값이라 필수 칸이다. 이번 질문에 없던 숫자면 그 사실을 결과에 적는다: 앞 대화에서 말한 값일 수도 있고 모델이 지어낸 값일 수도 있다.
 */
public class SimulationTools {

    private static final Set<String> FIELDS = Set.of("discountRt", "qtyChangeRt", "projectedQty", "projectedSalesAmt", "salesDiffAmt", "salesDiffRt", "discountGivenAmt", "stockLimitedAmt", "sellOutAmt", "sellOutQty", "breakEvenRt", "afterCostAmt",
            "newPrices", "firstSoldOut", "firstSoldOutDt",
            "soldQty", "salesAmt", "netSales", "baseAmt", "priceChangeAmt", "listPrice", "limitRt", "orderableQty", "baseAfterCostAmt");
    private static final String NOTE = "할인율과 주문량 변화는 사람이 넣은 가정이고 예측이 아니다. 실제 자료는 soldQty, salesAmt, netSales, listPrice, orderableQty이고 나머지 금액은 가정으로 계산한 값이다."
            + " 비교는 지금 판매가로 다시 곱한 baseAmt와 한다. 상품 판매가의 합계라 할인과 환불을 빼기 전 금액이다.";

    private final SimulationService simulation;

    public SimulationTools(SimulationService simulation) { this.simulation = simulation; }

    public List<AiTool> all() {
        return List.of(ToolKit.tool("simulate_sales", "전체 매출에 할인율과 주문량 변화 가정을 넣어 계산한다. 안 하나에 한 번씩 부른다", params(), "SYS_STAT_SALES", Scope.NONE, false, FIELDS, 1,
                c -> found(c, asked(() -> simulation.sales(c.date("from"), c.date("to"), assumption(c), cost(c))))),
                ToolKit.tool("simulate_product", "상품 하나에 할인율과 주문량 변화 가정을 넣어 계산하고 재고로 팔 수 있는 금액과 먼저 떨어지는 사이즈를 구한다. 안 하나에 한 번씩 부른다", params(ToolKit.styleNo(true)), "SYS_STAT_PRODUCT", Scope.NONE, true, FIELDS, 1,
                        c -> {
                            View v = asked(() -> simulation.product(ToolKit.admin(c), c.code("styleNo"), c.date("from"), c.date("to"), assumption(c), cost(c)));
                            return v == null ? Found.none(row("styleNo", c.code("styleNo"), "note", "이 품번의 상품이 없다.")) : found(c, v);
                        }).withOwnMenus(Set.of("INV_STOCK", "PRD_STYLE")));
    }

    private static List<Param> params(Param... first) {
        List<Param> l = new ArrayList<>(List.of(first));
        l.addAll(List.of(Param.number("discountRt", "가정하는 할인율(%). 지금 판매가에서. 사용자가 말한 값만", true, 0, SalesSimulation.DISCOUNT_MAX),
                Param.number("qtyChangeRt", "가정하는 주문량 변화(%). 30% 늘면 30, 10% 줄면 -10. 사용자가 말한 값만", true, SalesSimulation.CHANGE_MIN, SalesSimulation.CHANGE_MAX),
                Param.number("costRt", "가정하는 원가율(%). 지금 판매가 대비. 사용자가 말했을 때만", false, 1, 99).notKept(),
                Param.date("from", "실적 시작일. 없으면 끝나는 날까지 28일", false), Param.date("to", "실적 끝나는 날. 어제까지. 없으면 어제", false)));
        return l;
    }

    private static List<Assumption> assumption(Call c) { return List.of(new Assumption(c.number("discountRt", 0), c.number("qtyChangeRt", 0))); }

    private static Integer cost(Call c) { return c.number("costRt", 0) == 0 ? null : (Integer) c.number("costRt", 0); }

    private static Found found(Call c, View v) {
        List<String> notes = new ArrayList<>(List.of(NOTE));
        notes.addAll(v.notes());
        String unsaid = unsaid(c);
        if (unsaid != null) notes.add(unsaid);
        Map<String, Object> cond = row("styleNo", v.styleNo() == null ? "전체" : v.styleNo(), "from", v.from(), "to", v.to(), "note", String.join(" ", notes));
        Map<String, Object> actual = row("soldQty", v.actual().soldQty(), "salesAmt", v.actual().productSalesAmt(), "netSales", v.actual().netSalesAmt(), "listPrice", v.actual().listPriceAmt(),
                "limitRt", v.actual().discountLimitRt(), "orderableQty", v.actual().orderableQty());
        if (v.base() == null) return new Found(List.of(), 0, actual, cond);
        actual.putAll(row("baseAmt", v.base().amt(), "priceChangeAmt", v.base().priceChangeAmt(), "baseAfterCostAmt", v.base().afterCostAmt()));
        Scenario s = v.scenarios().getFirst();
        return new Found(List.of(row("discountRt", s.discountRt(), "qtyChangeRt", s.qtyChangeRt(), "projectedQty", s.projectedQty(), "projectedSalesAmt", s.projectedAmt(), "salesDiffAmt", s.diffAmt(), "salesDiffRt", s.diffRt(),
                "discountGivenAmt", s.discountGivenAmt(), "stockLimitedAmt", s.stockLimitedAmt(), "sellOutAmt", s.sellOutAmt(), "sellOutQty", s.sellOutQty(), "breakEvenRt", s.breakEvenRt(), "afterCostAmt", s.afterCostAmt(), "newPrices", s.prices().stream().map(SimulationTools::price).toList(),
                "firstSoldOut", s.firstSoldOut() == null ? null : s.firstSoldOut().color() + " / " + s.firstSoldOut().size(), "firstSoldOutDt", s.firstSoldOut() == null ? null : s.firstSoldOut().soldOutDt())), 1, actual, cond);
    }

    private static Map<String, Object> price(NewPrice p) {
        return row("color", p.color(), "currentPrice", p.currentAmt(), "newPrice", p.newAmt(), "discountRt", p.fromListPriceRt(), "overLimit", p.overLimit());
    }

    /** 가정으로 넣은 숫자가 이번 질문에 없으면 그 말. 단추나 화면에서 온 질문이라 글이 비었으면 보지 않는다 */
    static String unsaid(Call c) {
        String said = c.talk().said();
        if (said == null || said.isBlank()) return null;
        List<String> none = new ArrayList<>();
        for (String[] p : new String[][]{{"discountRt", "할인율"}, {"qtyChangeRt", "주문량 변화"}, {"costRt", "원가율"}}) {
            int v = Math.abs(c.number(p[0], 0));
            if (v != 0 && !said.matches("(?s).*(?<![0-9.])" + v + "(?![0-9]|\\.[0-9]).*")) none.add(p[1] + " " + c.number(p[0], 0) + "%");
        }
        return none.isEmpty() ? null : "이번 질문에 없던 가정이다: " + String.join(", ", none) + ". 사용자가 앞에서 말한 값이 아니면 이 결과를 쓰지 말고 값을 묻는다.";
    }

    /** 서비스가 받지 않는 기간은 인자 거절로 바꾼다. 가정의 범위는 관문이 먼저 본다 */
    private static View asked(java.util.function.Supplier<View> q) {
        try {
            return q.get();
        } catch (BusinessException e) {
            throw new BadArgument("기간");
        }
    }
}
