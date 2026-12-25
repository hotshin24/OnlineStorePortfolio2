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

    /** 고객 화면은 영어라 세트의 구성품 번호도 영어로. 실측은 화면의 표와 같은 상품 실측만 쓴다: 컬러별 예외(colors[].sizeMeasurementJson)는 화면과 표시 기록이 담기 전까지 쓰지 않는다 */
    private List<Map<String, Object>> measurements(ProductDetail d) {
        List<Map<String, Object>> all = Measurements.read(d.sizeMeasurementJson, p -> english("MEASUREMENT_PART", p));
        all.forEach(m -> m.computeIfPresent("piece", (k, v) -> "Piece " + v.toString().replace("번 구성품", "")));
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
                String measured = cm.get(i).stream().filter(m -> m.get("size").equals(size)).map(m -> (m.containsKey("piece") ? m.get("piece") + " " : "") + m.get("partNm") + " " + m.get("cm") + " cm").collect(java.util.stream.Collectors.joining(", "));
                rows.add(row("styleNo", d.styleNo, "styleNm", d.styleNm, "price", stock.stream().map(k -> k.salePriceAmt).min(Comparator.naturalOrder()).map(ToolKit::won).orElse(null), "materials", material(d),
                        "fit", english("FIT", d.fitCd), "size", measured.isEmpty() ? null : size, "measurements", measured.isEmpty() ? null : measured,
                        "sizesInStock", stock.isEmpty() ? "Sold out" : stock.stream().map(k -> k.sizeCd).distinct().collect(java.util.stream.Collectors.joining(", "))));
            }
            return new Found(rows, rows.size(), Map.of(), row("styleNos", c.code("styleNos")));
        });
    }

    /** 이 사이즈를 살 수 있는 컬러가 하나라도 있는가 */
    private static boolean inStock(ProductDetail d, Object size) { return d.colors.stream().flatMap(c -> c.skus.stream()).anyMatch(k -> k.sizeCd.equals(size) && k.purchasable); }

    AiTool info() {
        return ToolKit.tool("product_info", "One product: fit, materials, garment measurements in cm, the model's height and size, and stock per color and size", List.of(ToolKit.styleNo(true)),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "category", "fit", "materials", "measurements", "firstPart", "modelInfo", "colors", "deliveryFee"), 1, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            ProductDetail d = detail(c.code("styleNo"));
            if (d == null) return Found.none(cond);
            List<Map<String, Object>> cm = measurements(d);
            return new Found(List.of(row("styleNo", d.styleNo, "styleNm", d.styleNm, "category", d.categoryNm, "fit", english("FIT", d.fitCd), "materials", material(d), "measurements", cm,
                    "firstPart", FIRST.stream().filter(p -> cm.stream().anyMatch(m -> p.equals(m.get("part")))).findFirst().orElse(null),
                    "modelInfo", d.colors.stream().filter(x -> x.fittingModelHeightCmVal != null).map(x -> row("color", x.colorDisplayNm, "heightCm", x.fittingModelHeightCmVal, "size", x.fittingSizeCd)).toList(),
                    "colors", d.colors.stream().map(x -> row("color", x.colorDisplayNm, "sizes", x.skus.stream().map(k -> row("size", k.sizeCd, "inStock", k.purchasable)).toList())).toList(),
                    "deliveryFee", d.deliveryFee == null ? null : row("baseFee", d.deliveryFee.baseDeliveryFeeAmt(), "freeFrom", d.deliveryFee.freeShippingThresholdAmt()))), 1, Map.of(), cond);
        });
    }

    /** 몸은 둘레로 재고 옷은 펴서 재는 부위. 옷의 둘레는 단면의 두 배다 */
    private static final Set<String> AROUND = Set.of("CHEST_WIDTH", "WAIST_WIDTH", "HIP_WIDTH", "THIGH_WIDTH");
    /** 부위마다 가까운 사이즈가 다를 때 먼저 볼 것: 상의와 원피스는 가슴, 하의는 허리, 신발은 발길이 (AI-115) */
    private static final List<String> FIRST = List.of("CHEST_WIDTH", "WAIST_WIDTH", "FOOT_LENGTH");
    /** 단면이라면서 가장 큰 단면의 이보다 크면 둘레를 말한 것으로, 둘레라면서 가장 작은 단면의 이보다 작으면 단면을 말한 것으로 보고 묻는다 (AI-125, 시작값) */
    private static final BigDecimal FLAT = new BigDecimal("1.3"), INCH = new BigDecimal("2.54");

    /**
     * 가진 옷(GARMENT)이면 가까운 사이즈와 차이를, 몸(BODY)이면 사이즈마다 옷 둘레에서 몸 둘레를 뺀 여유를 준다. 맞는지는 말하지 않는다 (AI-114 B).
     * 옷이면 가까운 셋에, 가장 가까운 것이 품절일 때 살 수 있는 가장 가까운 사이즈(AI-116)와 한 사이즈 위(AI-118)를 더한다
     */
    AiTool closest() {
        return ToolKit.tool("closest_size", "Compare the shopper's measurement with this product, size by size. measuredOn GARMENT: clothes they own, laid flat; differenceCm = this product minus their clothes. "
                        + "measuredOn BODY: around their body; roomCm = this garment around minus their body. The server does all the arithmetic, including inches", List.of(ToolKit.styleNo(true),
                        Param.text("part", "Measured part code from product_info, e.g. CHEST_WIDTH", true, 2, 30), Param.code("measuredOn", "What they measured. If they did not say, ask them first", true, Set.of("GARMENT", "BODY")),
                        Param.decimal("cm", "Their measurement. Copy the REF- name from their message as it is", true, 1, 300), Param.code("unit", "Unit they used. Default CM", false, Set.of("CM", "INCH"))),
                null, Scope.NONE, true, Set.of("size", "part", "partNm", "piece", "cm", "differenceCm", "comparedToYours", "roomCm", "comparedToBody", "inStock"), 12, c -> {
            BigDecimal own = "INCH".equals(c.code("unit")) ? c.decimal("cm").multiply(INCH).setScale(1, RoundingMode.HALF_UP) : c.decimal("cm");
            boolean body = c.code("measuredOn").equals("BODY");
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            ProductDetail d = detail(c.code("styleNo"));
            if (d == null) return Found.none(cond);
            List<Map<String, Object>> all = measurements(d), hit = all.stream().filter(m -> c.text("part").equals(m.get("part"))).toList();
            if (hit.isEmpty()) {   // 없는 부위: 있는 것을 알려 준다
                cond.put("availableParts", all.stream().map(m -> m.get("part")).distinct().toList());
                return Found.none(cond);
            }
            cond.put("part", c.text("part"));   // 아는 부위일 때만 적는다: 부위 자리에 쓴 글이 조건에 남지 않게
            cond.put("measuredOn", c.code("measuredOn"));
            String ask = ask(c.text("part"), body, own, hit);
            if (ask != null) {
                cond.put("ask", ask);
                return Found.none(cond);
            }
            if (body) {
                List<Map<String, Object>> rows = hit.stream().map(m -> {
                    BigDecimal cm = ToolKit.dec(m.get("cm")), room = (AROUND.contains(c.text("part")) ? cm.add(cm) : cm).subtract(own).setScale(1, RoundingMode.HALF_UP);
                    Map<String, Object> r = new java.util.LinkedHashMap<>(m);
                    r.put("roomCm", room);
                    r.put("comparedToBody", side(room));
                    r.put("inStock", inStock(d, m.get("size")));
                    return r;
                }).toList();
                return new Found(rows, rows.size(), Map.of(), cond);
            }
            List<Map<String, Object>> rows = hit.stream().map(m -> {
                Map<String, Object> r = new java.util.LinkedHashMap<>(m);
                BigDecimal more = ToolKit.dec(m.get("cm")).subtract(own).setScale(1, RoundingMode.HALF_UP);
                r.put("differenceCm", more);
                r.put("comparedToYours", side(more));
                r.put("inStock", inStock(d, m.get("size")));
                return r;
            }).sorted(Comparator.comparing(r -> ((BigDecimal) r.get("differenceCm")).abs())).toList();
            Set<Map<String, Object>> shown = new java.util.LinkedHashSet<>(rows.stream().limit(3).toList());
            rows.stream().filter(r -> Boolean.TRUE.equals(r.get("inStock"))).findFirst().ifPresent(shown::add);
            BigDecimal nearest = ToolKit.dec(rows.getFirst().get("cm"));
            rows.stream().filter(r -> java.util.Objects.equals(r.get("piece"), rows.getFirst().get("piece")) && ToolKit.dec(r.get("cm")).compareTo(nearest) > 0).min(Comparator.comparing(r -> ToolKit.dec(r.get("cm")))).ifPresent(shown::add);
            return new Found(List.copyOf(shown), rows.size(), Map.of(), cond);
        });
    }

    /** 모델에도 가는 값이라 "같음"을 따로 알리지 않는다: 같다고 하면 옷 실측이 곧 고객의 치수다 */
    private static String side(BigDecimal d) { return d.signum() >= 0 ? "Larger or same" : "Smaller"; }

    /** 옷과 몸을 바꿔 말한 것 같으면 계산하지 않고 물을 말. 괜찮으면 null. 숫자는 적지 않는다 */
    private static String ask(String part, boolean body, BigDecimal own, List<Map<String, Object>> hit) {
        if (body && !AROUND.contains(part) && !part.equals("FOOT_LENGTH")) return "This part can only be compared with clothes the shopper owns. Ask for that measurement";
        if (!AROUND.contains(part)) return null;
        List<BigDecimal> cm = hit.stream().map(m -> ToolKit.dec(m.get("cm"))).sorted().toList();
        if (!body && own.compareTo(cm.getLast().multiply(FLAT)) > 0) return "Too large for clothes laid flat. Ask if this is around their body";
        if (body && own.compareTo(cm.getFirst().multiply(FLAT)) < 0) return "Too small for around a body. Ask if this is clothes laid flat";
        return null;
    }
}
