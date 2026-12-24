package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleAdminService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static com.shop.ai.agent.ToolKit.won;
import static com.shop.ai.tool.AiTool.row;

/**
 * 표시·광고 점검(#16)의 검사 세 가지 (구현 명세 3-4). 코드가 찾고, 모델은 찾은 것을 설명만 한다.
 * <b>{@link #run}이 찾은 것 전부를 돌려주므로 화면과 저장은 이것을 쓴다.</b> 도구({@link #all})는 모델에 앞의 8개와 전체 개수만 보낸다.
 * 법을 어겼는지 판정하지 않는다.
 */
public class AdReviewChecks {

    static final int FOR_MODEL = 8, BASE_DAYS = 20;

    /** 검사 하나의 결과. findings는 줄이지 않은 전체, note는 검사하지 못한 까닭이나 범위 */
    public record Check(String code, String name, List<Map<String, Object>> findings, String note) {}

    private final StyleTools styles;
    private final ProductQueryService products;
    private final PriceChangeService prices;
    private final Clock clock;

    public AdReviewChecks(StyleAdminService styles, ProductQueryService products, PriceChangeService prices, CodeCache codes, Clock clock) {
        this.styles = new StyleTools(styles, codes);
        this.products = products;
        this.prices = prices;
        this.clock = clock;
    }

    /** 세 검사를 모두. 없거나 담당 브랜드가 아니면 null. 부르는 쪽이 메뉴 권한과 트랜잭션을 맡는다 */
    public List<Check> run(long adminUserId, String styleNo) {
        Map<String, Object> d = styles.detail(adminUserId, styleNo);
        return d == null ? null : List.of(copy(d), notice(d), price(d));
    }

    /**
     * 화면과 저장에 쓸 표: 찾은 것 전부 (줄을 줄이지 않는다). 모델을 부르기 전에 답 칸에 넣어 두면, 모델이 실패하거나 일부만 설명해도 목록이 남는다.
     * 표 제목에 개수를 적어 저장된 줄 수와 맞춰 볼 수 있다
     */
    public static List<Table> tables(List<Check> checks) {
        Map<String, AgentTexts.Label> labels = AgentTexts.labels();
        List<Table> out = new ArrayList<>();
        for (Check c : checks) {
            if (c.findings().isEmpty()) continue;
            List<String> keys = List.copyOf(c.findings().getFirst().keySet());
            out.add(new Table(c.name() + " " + c.findings().size() + "건", keys.stream().map(k -> labels.get(k).name()).toList(),
                    c.findings().stream().map(f -> keys.stream().map(k -> f.get(k) == null ? "-" : f.get(k).toString()).toList()).toList()));
        }
        return out;
    }

    public List<AiTool> all() {
        return List.of(tool("scan_copy", "상품 문구에서 사람이 근거를 확인할 낱말", StyleTools.MENU, Set.of("field", "sentence", "word", "group"), this::copy),
                tool("check_notice", "상품 고시에서 빠진 항목", StyleTools.MENU, Set.of("item"), this::notice),
                tool("check_price_display", "할인으로 보이는 컬러의 비교 기준가가 앞 20일의 최저 판매가와 맞는지", "PRD_PRICE_CHANGE", Set.of("color", "shownPrice", "basePrice", "lowestIn20Days", "ok"), this::price));
    }

    /** 가격 점검만 가격 조회 권한이 필요하다 (구현 명세 4장 #16) */
    private AiTool tool(String name, String description, String menu, Set<String> fields, java.util.function.Function<Map<String, Object>, Check> check) {
        return ToolKit.tool(name, description, List.of(ToolKit.styleNo(true)), menu, Scope.BRAND, true, fields, FOR_MODEL, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            Map<String, Object> d = styles.detail(ToolKit.admin(c), c.code("styleNo"));
            if (d == null) return Found.none(cond);
            Check k = check.apply(d);
            cond.put("note", k.note());
            return new Found(k.findings().stream().limit(FOR_MODEL).toList(), k.findings().size(), Map.of(), cond);
        });
    }

    /** 점검할 상품. 담당 브랜드 밖이거나 없으면 null */
    public Long styleId(long adminUserId, String styleNo) { return styles.id(adminUserId, styleNo); }

    private Check copy(Map<String, Object> d) {
        Map<String, Object> t = StyleTools.map(d.get("content")), copy = new LinkedHashMap<>();
        copy.put("상품명", StyleTools.map(d.get("style")).get("STYLE_NM"));
        copy.put("요약 설명", t.get("SUMMARY_DESC"));
        copy.put("디자이너 노트", t.get("DESIGNER_NOTE_CN"));
        copy.put("스타일링 팁", t.get("STYLING_TIP_CN"));
        copy.put("검색 노출 제목", t.get("META_TITLE_NM"));
        copy.put("검색 노출 설명", t.get("META_DESC"));
        copy.put("상세 이야기", StyleTools.json(t.get("STORY_JSON")));
        return new Check("scan_copy", "문구", CopyCheck.scan(copy), "저장된 문구에서 정해 둔 낱말만 찾았다. 사진 속 글자는 보지 않았다.");
    }

    private Check notice(Map<String, Object> d) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String m : StyleTools.missing(d)) if (m.startsWith("제조자") || m.startsWith("제조국") || m.startsWith("수입자") || m.startsWith("고시 항목")) out.add(row("item", m));
        return new Check("check_notice", "상품 고시", out, "제조자, 제조국, 수입자와 고시 항목이 비었는지만 보았다. 적힌 내용이 맞는지는 보지 않았다.");
    }

    /** 고객 화면이 쓰는 비교 기준가를, 가격 이력에서 따로 구한 앞 20일 최저가와 맞춰 본다 (PC-320 A). 어긋난 것만이 아니라 할인으로 보이는 컬러 전부 */
    private Check price(Map<String, Object> d) {
        String name = "할인 표시", styleNo = (String) StyleTools.map(d.get("style")).get("STYLE_NO");
        ProductDetail p = null;
        for (SalesChannel ch : SalesChannel.values()) if ((p = ToolKit.visible(products, ch, styleNo)) != null) break;
        if (p == null) return new Check("check_price_display", name, List.of(), "고객에게 보이지 않는 상품이라 할인 표시를 보지 않았다.");
        LocalDateTime now = LocalDateTime.now(clock);
        List<Map<String, Object>> rows = prices.stylePrices(p.styleId), out = new ArrayList<>();
        for (ProductDetail.Color c : p.colors) {
            if (c.comparisonBasePriceAmt == null || c.salePriceAmt == null || c.comparisonBasePriceAmt.compareTo(c.salePriceAmt) <= 0) continue;
            BigDecimal low = lowestBefore(rows, c.styleColorId, now);
            out.add(row("color", c.colorDisplayNm, "shownPrice", won(c.salePriceAmt), "basePrice", won(c.comparisonBasePriceAmt), "lowestIn20Days", won(low),
                    "ok", low != null && low.compareTo(c.comparisonBasePriceAmt) == 0 ? "맞음" : "다름"));
        }
        out.sort(java.util.Comparator.comparing(m -> "맞음".equals(m.get("ok"))));   // 다른 것 먼저
        return new Check("check_price_display", name, out, out.isEmpty() ? "지금 할인으로 보이는 컬러가 없다." : "지금 가격이 시작되기 전 20일의 최저 판매가와 비교했다.");
    }

    /** 지금 보이는 가격이 시작된 때를 찾고, 그 앞 20일에 보였던 가장 낮은 판매가. 그 전에 보인 가격이 없으면 null */
    static BigDecimal lowestBefore(List<Map<String, Object>> rows, long colorId, LocalDateTime now) {
        TreeSet<LocalDateTime> points = new TreeSet<>();
        for (Map<String, Object> r : rows) for (String k : List.of("appliedAt", "endedAt")) if (time(r.get(k)) != null && !time(r.get(k)).isAfter(now)) points.add(time(r.get(k)));
        Map<String, Object> cur = shownAt(rows, colorId, now);
        if (cur == null) return null;
        LocalDateTime start = now;
        for (LocalDateTime t : points.descendingSet()) {
            if (shownAt(rows, colorId, t) != cur) break;
            start = t;
        }
        LocalDateTime from = start.minusDays(BASE_DAYS);
        BigDecimal low = null;
        points.add(from);   // 20일 구간이 시작하는 때 보이던 가격도 넣는다
        for (LocalDateTime t : points.subSet(from, true, start, false)) {
            Map<String, Object> r = shownAt(rows, colorId, t);
            if (r != null && (low == null || ToolKit.dec(r.get("amount")).compareTo(low) < 0)) low = ToolKit.dec(r.get("amount"));
        }
        return low;
    }

    /** 그 시각에 보이던 판매가 줄: 컬러에 정한 것이 먼저, 없으면 상품 전체 */
    private static Map<String, Object> shownAt(List<Map<String, Object>> rows, long colorId, LocalDateTime t) {
        Map<String, Object> best = null;
        for (Map<String, Object> r : rows) {
            LocalDateTime a = time(r.get("appliedAt")), e = time(r.get("endedAt"));
            Object color = r.get("styleColorId");
            if (!"SALE_PRICE".equals(r.get("priceRowTypeCd")) || a == null || a.isAfter(t) || e != null && !e.isAfter(t) || color != null && ((Number) color).longValue() != colorId) continue;
            if (best == null || best.get("styleColorId") == null && color != null || (best.get("styleColorId") == null) == (color == null) && a.isAfter(time(best.get("appliedAt")))) best = r;
        }
        return best;
    }

    private static LocalDateTime time(Object v) { return v == null ? null : v instanceof java.sql.Timestamp s ? s.toLocalDateTime() : (LocalDateTime) v; }
}
