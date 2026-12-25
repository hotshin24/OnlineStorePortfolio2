package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.product.service.StyleAdminService;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.Facts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/**
 * 가격 결재에 곁들이는 재고와 최근 30일 판매량 (켜기-가격 A, 가격-1). 사실만 주고 많다 적다를 판단하지 않는다.
 * 가격 메뉴의 권한만으로 열리지 않는다: 판매량은 상품 통계, 재고는 재고 조회 권한과 창고 전체 담당이 따로 있어야 보인다.
 */
class StyleFactTools {

    private final SimulationService simulation;
    private final StyleLookup lookup;

    StyleFactTools(SimulationService simulation, StyleAdminService styles) {
        this.simulation = simulation;
        this.lookup = new StyleLookup(styles);
    }

    AiTool facts() {
        return ToolKit.tool("style_facts", "상품 하나의 지금 재고와 어제까지 30일의 판매량. 볼 권한이 없는 값은 비어 있고 note에 적혀 있다", List.of(ToolKit.styleNo(true)),
                "PRD_PRICE_CHANGE", Scope.BRAND, true, Set.of("styleNo", "styleNm", "color", "size", "soldQty", "orderableQty", "unconfirmedDays"), 50, c -> {
            // 둘 다 볼 수 없으면 0건이 아니라 권한 거절. 품번을 찾기 전에 정한다: 있는 품번과 없는 품번의 답이 달라지지 않게 (HX-32)
            if (!simulation.factsVisible(ToolKit.admin(c))) throw new AiTool.NotPermitted();
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            Facts f = lookup.id(ToolKit.admin(c), c.code("styleNo")) == null ? null : simulation.facts(ToolKit.admin(c), c.code("styleNo"));
            if (f == null) return Found.none(cond);
            List<String> notes = new ArrayList<>();
            notes.add(f.soldQty() == null ? "판매량은 볼 권한이 없음." : "판매량은 " + f.from() + "~" + f.to() + "에 결제된 수량이고 취소와 반품을 빼지 않았다."
                    + (f.unconfirmedDays() > 0 ? " 집계를 확인하지 못한 날이 " + f.unconfirmedDays() + "일 있어 적게 잡혔을 수 있다." : ""));
            notes.add(!f.stockAllowed() ? "재고는 볼 권한이 없음." : f.orderableQty() == null ? "일부 창고만 담당해 전체 재고는 볼 권한이 없음." : "재고는 모든 창고의 일반 주문 가능 수량이다.");
            cond.put("note", String.join(" ", notes));
            if (f.soldQty() != null) cond.putAll(row("from", f.from(), "to", f.to()));
            Map<String, Object> sum = row("styleNo", c.code("styleNo"), "styleNm", f.styleNm(), "soldQty", f.soldQty(), "orderableQty", f.orderableQty(), "unconfirmedDays", f.unconfirmedDays());
            List<Map<String, Object>> rows = f.sizes().stream().map(s -> {
                Map<String, Object> m = new LinkedHashMap<>(row("color", s.color(), "size", s.size()));
                if (f.soldQty() != null) m.put("soldQty", s.soldQty());
                if (f.orderableQty() != null) m.put("orderableQty", s.orderableQty());
                return m;
            }).toList();
            return new Found(rows, rows.size(), sum, cond);
        }).withOwnMenus(Set.of("INV_STOCK", "SYS_STAT_PRODUCT"));
    }
}
