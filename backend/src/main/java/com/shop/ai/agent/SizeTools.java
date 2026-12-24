package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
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

    public List<AiTool> all() { return List.of(info(), closest(), compare()); }

    private String english(String group, String code) {
        CodeRows.Value v = code == null ? null : codes.find(group, code);
        return v == null || v.codeEnglishNm == null ? code : v.codeEnglishNm;
    }

    private ProductDetail detail(String styleNo) { return ToolKit.visible(products, SalesChannel.PC, styleNo); }

    /**
     * 고객 화면은 영어라 세트의 구성품 번호도 영어로. 컬러마다 실측이 다르면(PC-148 A) 표마다 어느 컬러의 값인지 color에 적는다.
     * inStock은 그 표를 쓰는 컬러 가운데 이 사이즈를 살 수 있는 것이 있는가
     */
    private List<Map<String, Object>> measurements(ProductDetail d) {
        Map<String, List<ProductDetail.Color>> tables = new java.util.LinkedHashMap<>();
        for (ProductDetail.Color c : d.colors) tables.computeIfAbsent(c.sizeMeasurementJson == null ? "" : c.sizeMeasurementJson, k -> new java.util.ArrayList<>()).add(c);
        if (tables.isEmpty()) tables.put("", List.of());
        List<Map<String, Object>> all = new java.util.ArrayList<>();
        tables.forEach((json, colors) -> {
            for (Map<String, Object> m : Measurements.read(json.isEmpty() ? d.sizeMeasurementJson : json, p -> english("MEASUREMENT_PART", p))) {
                m.computeIfPresent("piece", (k, v) -> "Piece " + v.toString().replace("번 구성품", ""));
                if (tables.size() > 1) m.put("color", colors.stream().map(c -> c.colorDisplayNm).collect(java.util.stream.Collectors.joining(", ")));
                m.put("inStock", colors.stream().flatMap(c -> c.skus.stream()).anyMatch(k -> k.sizeCd.equals(m.get("size")) && k.purchasable));
                all.add(m);
            }
        });
        return all;
    }

    /** 고시의 소재 글 */
    private static Object material(ProductDetail d) {
        Object notice = StyleTools.json(d.itemNotice != null ? d.itemNotice : d.itemNoticeJson);
        return notice instanceof Map<?, ?> n ? n.entrySet().stream().filter(e -> e.getKey().toString().contains("소재")).map(Map.Entry::getValue).findFirst().orElse(null) : null;
    }

    /** 상품 2~4개를 한 줄씩. 견줄 수 있게 실측은 같은 사이즈끼리 준다. 값은 서버가 읽은 그대로라 모델이 고쳐 쓸 수 없다 (AI-103 B) */
    AiTool compare() {
        return ToolKit.tool("compare_products", "Compare 2 to 4 products side by side: price in KRW, materials, fit, garment measurements in cm for one size, and the sizes in stock", List.of(
                        Param.no("styleNos", "2 to 4 styleNo, comma separated", true, "(?:" + ToolKit.STYLE_NO + ")(?:,(?:" + ToolKit.STYLE_NO + ")){1,3}"),
                        Param.no("size", "Compare measurements in this size. Default: the first size they all have", false, "[A-Z0-9]{1,10}").notKept()),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "price", "materials", "fit", "size", "measurements", "sizesInStock"), 4, c -> {
            List<ProductDetail> all = java.util.Arrays.stream(c.code("styleNos").split(",")).distinct().map(this::detail).filter(java.util.Objects::nonNull).toList();
            List<List<Map<String, Object>>> cm = all.stream().map(this::measurements).toList();
            String size = c.code("size") != null ? c.code("size") : cm.isEmpty() ? null : cm.getFirst().stream().map(m -> m.get("size").toString())
                    .filter(z -> cm.stream().allMatch(x -> x.stream().anyMatch(m -> m.get("size").equals(z)))).findFirst().orElse(null);
            List<Map<String, Object>> rows = new java.util.ArrayList<>();
            for (int i = 0; i < all.size(); i++) {
                ProductDetail d = all.get(i);
                List<ProductDetail.Sku> stock = d.colors.stream().flatMap(x -> x.skus.stream()).filter(k -> k.purchasable).toList();
                String measured = cm.get(i).stream().filter(m -> m.get("size").equals(size)).map(m -> (m.containsKey("color") ? m.get("color") + ": " : "") + (m.containsKey("piece") ? m.get("piece") + " " : "") + m.get("partNm") + " " + m.get("cm") + " cm").collect(java.util.stream.Collectors.joining(", "));
                rows.add(row("styleNo", d.styleNo, "styleNm", d.styleNm, "price", stock.stream().map(k -> k.salePriceAmt).min(Comparator.naturalOrder()).map(ToolKit::won).orElse(null), "materials", material(d),
                        "fit", english("FIT", d.fitCd), "size", measured.isEmpty() ? null : size, "measurements", measured.isEmpty() ? null : measured,
                        "sizesInStock", stock.isEmpty() ? "Sold out" : stock.stream().map(k -> k.sizeCd).distinct().collect(java.util.stream.Collectors.joining(", "))));
            }
            return new Found(rows, rows.size(), Map.of(), row("styleNos", c.code("styleNos")));
        });
    }

    AiTool info() {
        return ToolKit.tool("product_info", "One product: fit, materials, garment measurements in cm, the model's height and size, and stock per color and size", List.of(ToolKit.styleNo(true)),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "category", "fit", "materials", "measurements", "modelInfo", "colors", "deliveryFee"), 1, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            ProductDetail d = detail(c.code("styleNo"));
            if (d == null) return Found.none(cond);
            return new Found(List.of(row("styleNo", d.styleNo, "styleNm", d.styleNm, "category", d.categoryNm, "fit", english("FIT", d.fitCd), "materials", material(d), "measurements", measurements(d).stream().peek(m -> m.remove("inStock")).toList(),
                    "modelInfo", d.colors.stream().filter(x -> x.fittingModelHeightCmVal != null).map(x -> row("color", x.colorDisplayNm, "heightCm", x.fittingModelHeightCmVal, "size", x.fittingSizeCd)).toList(),
                    "colors", d.colors.stream().map(x -> row("color", x.colorDisplayNm, "sizes", x.skus.stream().map(k -> row("size", k.sizeCd, "inStock", k.purchasable)).toList())).toList(),
                    "deliveryFee", d.deliveryFee == null ? null : row("baseFee", d.deliveryFee.baseDeliveryFeeAmt(), "freeFrom", d.deliveryFee.freeShippingThresholdAmt()))), 1, Map.of(), cond);
        });
    }

    AiTool closest() {
        return ToolKit.tool("closest_size", "The sizes of this product closest to a measurement of clothes the shopper owns. differenceCm = this product minus the shopper's clothes. "
                        + "part must be one of the parts in product_info measurements. color is given only when colors of this product measure differently", List.of(ToolKit.styleNo(true),
                        Param.text("part", "Measured part code, e.g. CHEST_WIDTH", true, 2, 30), Param.decimal("cm", "The shopper's garment measurement in cm, e.g. 56.5", true, 1, 300)),
                null, Scope.NONE, true, Set.of("size", "part", "partNm", "piece", "color", "cm", "differenceCm", "inStock"), 3, c -> {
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
                return r;
            }).sorted(Comparator.comparing(r -> ((BigDecimal) r.get("differenceCm")).abs())).toList();
            return new Found(rows.stream().limit(3).toList(), rows.size(), Map.of(), cond);
        });
    }
}
