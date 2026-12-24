package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/** 고객 사이즈 도우미(#2)의 도구 (구현 명세 3-2). 고객 상품 상세와 같은 서비스를 읽는다. 모델의 몸무게는 보내지 않는다 */
public class SizeTools {

    private final ProductQueryService products;
    private final CodeCache codes;

    public SizeTools(ProductQueryService products, CodeCache codes) {
        this.products = products;
        this.codes = codes;
    }

    public List<AiTool> all() { return List.of(info(), closest()); }

    private String english(String group, String code) {
        CodeRows.Value v = code == null ? null : codes.find(group, code);
        return v == null || v.codeEnglishNm == null ? code : v.codeEnglishNm;
    }

    private ProductDetail detail(String styleNo) {
        try {
            return products.detail(SalesChannel.PC, styleNo);
        } catch (BusinessException e) {   // 없거나 고객에게 보이지 않는 상품
            return null;
        }
    }

    private List<Map<String, Object>> measurements(ProductDetail d) { return Measurements.read(d.sizeMeasurementJson, p -> english("MEASUREMENT_PART", p)); }

    /** 이 사이즈를 살 수 있는 컬러가 하나라도 있는가 */
    private static boolean inStock(ProductDetail d, Object size) { return d.colors.stream().flatMap(c -> c.skus.stream()).anyMatch(k -> k.sizeCd.equals(size) && k.purchasable); }

    AiTool info() {
        return ToolKit.tool("product_info", "One product: fit, materials, garment measurements in cm, the model's height and size, and stock per color and size", List.of(ToolKit.styleNo(true)),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "category", "fit", "materials", "measurements", "modelInfo", "colors", "deliveryFee"), 1, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            ProductDetail d = detail(c.code("styleNo"));
            if (d == null) return Found.none(cond);
            Object notice = StyleTools.json(d.itemNotice != null ? d.itemNotice : d.itemNoticeJson);
            Object material = notice instanceof Map<?, ?> n ? n.entrySet().stream().filter(e -> e.getKey().toString().contains("소재")).map(Map.Entry::getValue).findFirst().orElse(null) : null;
            return new Found(List.of(row("styleNo", d.styleNo, "styleNm", d.styleNm, "category", d.categoryNm, "fit", english("FIT", d.fitCd), "materials", material, "measurements", measurements(d),
                    "modelInfo", d.colors.stream().filter(x -> x.fittingModelHeightCmVal != null).map(x -> row("color", x.colorDisplayNm, "heightCm", x.fittingModelHeightCmVal, "size", x.fittingSizeCd)).toList(),
                    "colors", d.colors.stream().map(x -> row("color", x.colorDisplayNm, "sizes", x.skus.stream().map(k -> row("size", k.sizeCd, "inStock", k.purchasable)).toList())).toList(),
                    "deliveryFee", d.deliveryFee == null ? null : row("baseFee", d.deliveryFee.baseDeliveryFeeAmt(), "freeFrom", d.deliveryFee.freeShippingThresholdAmt()))), 1, Map.of(), cond);
        });
    }

    private AiTool closest() {
        return ToolKit.tool("closest_size", "The sizes of this product closest to a measurement of clothes the shopper owns. differenceCm = this product minus the shopper's clothes. "
                        + "part must be one of the parts in product_info measurements", List.of(ToolKit.styleNo(true),
                        Param.text("part", "Measured part code, e.g. CHEST_WIDTH", true, 2, 30), Param.decimal("cm", "The shopper's garment measurement in cm, e.g. 56.5", true, 1, 300)),
                null, Scope.NONE, true, Set.of("size", "part", "partNm", "piece", "cm", "differenceCm", "inStock"), 3, c -> {
            BigDecimal own = c.decimal("cm");
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            ProductDetail d = detail(c.code("styleNo"));
            if (d == null) return Found.none(cond);
            List<Map<String, Object>> all = measurements(d), hit = all.stream().filter(m -> c.text("part").equals(m.get("part"))).toList();
            if (hit.isEmpty()) cond.put("availableParts", all.stream().map(m -> m.get("part")).distinct().toList());   // 없는 부위: 있는 것을 알려 준다
            else cond.put("part", c.text("part"));   // 아는 부위일 때만 적는다: 부위 자리에 쓴 글이 조건에 남지 않게
            List<Map<String, Object>> rows = hit.stream().map(m -> {
                Map<String, Object> r = new java.util.LinkedHashMap<>(m);
                r.put("differenceCm", ToolKit.dec(m.get("cm")).subtract(own).setScale(1, RoundingMode.HALF_UP));
                r.put("inStock", inStock(d, m.get("size")));
                return r;
            }).sorted(Comparator.comparing(r -> ((BigDecimal) r.get("differenceCm")).abs())).toList();
            return new Found(rows.stream().limit(3).toList(), rows.size(), Map.of(), cond);
        });
    }
}
