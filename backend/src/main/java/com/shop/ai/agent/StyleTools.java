package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.answer.AiAnswerReader.DraftField;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.product.service.StyleAdminService;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.agent.ToolKit.name;
import static com.shop.ai.tool.AiTool.row;

/** 상품 등록 초안(#5)의 도구 (구현 명세 3-1). 상품 등록 화면과 같은 서비스를 읽는다. 담당 MD 이름과 상태 이력은 보내지 않는다 */
public class StyleTools {

    static final String MENU = "PRD_STYLE";
    /** 초안을 쓸 수 있는 칸: 도구 결과의 칸 → 상품 콘텐츠 컬럼 */
    static final Map<String, String> COPY = new LinkedHashMap<>();
    static {
        COPY.put("summaryDesc", "SUMMARY_DESC");
        COPY.put("designerNote", "DESIGNER_NOTE_CN");
        COPY.put("stylingTip", "STYLING_TIP_CN");
        COPY.put("metaTitle", "META_TITLE_NM");
        COPY.put("metaDescription", "META_DESC");
    }
    /** 답 검사가 쓸 이름표와 글자 수 (편집 창과 컬럼 길이 가운데 작은 쪽). 에이전트 정의에 넣는다 */
    public static final Map<String, DraftField> DRAFTS = Map.of("summaryDesc", new DraftField("요약 설명", 333), "designerNote", new DraftField("디자이너 노트", 667),
            "stylingTip", new DraftField("스타일링 팁", 667), "metaTitle", new DraftField("검색 노출 제목", 66), "metaDescription", new DraftField("검색 노출 설명", 166));
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StyleAdminService styles;
    private final StyleLookup lookup;
    private final CodeCache codes;

    public StyleTools(StyleAdminService styles, CodeCache codes) {
        this.styles = styles;
        this.lookup = new StyleLookup(styles);
        this.codes = codes;
    }

    public List<AiTool> all() { return List.of(list(), info()); }

    private AiTool list() {
        return ToolKit.tool("styles", "담당 브랜드의 상품 목록. 최근 등록한 것부터", List.of(
                        Param.code("stage", "단계", false, Set.of("PLANNING", "PRODUCTION", "SALES_REGISTRATION", "PRE_LAUNCH_CANCELED")),
                        Param.code("status", "등록 검수 상태", false, Set.of("DRAFT", "REVIEW_REQUESTED", "REJECTED", "APPROVED", "MODIFICATION_REQUESTED")),
                        Param.text("keyword", "상품명 일부 또는 품번 앞부분", false, 1, 20), ToolKit.limit()),
                MENU, Scope.BRAND, true, Set.of("styleNo", "styleNm", "stage", "status", "saleStatus"), ToolKit.MAX_ROWS, c -> {
            var p = styles.list(ToolKit.admin(c), new StyleAdminService.Search(null, null, c.code("stage"), c.code("status"), null, null, c.text("keyword")), 1, c.number("limit", ToolKit.MAX_ROWS));
            return new Found(p.items().stream().map(m -> row("styleNo", m.get("STYLE_NO"), "styleNm", m.get("STYLE_NM"), "stage", name(codes, "STYLE_STAGE", m.get("STYLE_STAGE_CD")),
                    "status", name(codes, "STYLE_REGISTRATION_REVIEW_STATUS", m.get("REGISTRATION_STATUS_CD")), "saleStatus", name(codes, "PRODUCT_SALE_STATUS", m.get("SALE_STATUS_CD")))).toList(),
                    p.totalCnt(), Map.of(), row("stage", c.code("stage") == null ? "전체" : name(codes, "STYLE_STAGE", c.code("stage")),
                    "status", c.code("status") == null ? "전체" : name(codes, "STYLE_REGISTRATION_REVIEW_STATUS", c.code("status"))));
        });
    }

    private AiTool info() {
        Set<String> fields = new java.util.HashSet<>(Set.of("styleNo", "styleNm", "category", "gender", "fit", "care", "notice", "measurements", "colors", "sizes", "missing", "missingCnt", "status", "rowVer"));
        fields.addAll(COPY.keySet());
        return ToolKit.tool("style_info", "상품 하나의 등록 내용과 아직 빠진 항목. 문구 칸이 null이면 아직 쓰지 않은 것", List.of(ToolKit.styleNo(true)), MENU, Scope.BRAND, true, fields, 1, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"));
            Map<String, Object> d = detail(ToolKit.admin(c), c.code("styleNo"));
            if (d == null) return Found.none(cond);
            Map<String, Object> s = map(d.get("style")), n = map(d.get("names")), t = map(d.get("content"));
            List<String> colors = new ArrayList<>(), missing = missing(d);
            Set<String> sizes = new java.util.LinkedHashSet<>();
            for (Map<String, Object> x : maps(d.get("colors"))) {
                colors.add((String) x.get("COLOR_DISPLAY_NM"));
                for (Map<String, Object> k : maps(x.get("SKUS"))) sizes.add((String) k.get("SIZE_CD"));
            }
            Map<String, Object> m = row("styleNo", s.get("STYLE_NO"), "styleNm", s.get("STYLE_NM"), "category", n.get("CATEGORY_PATH_NM"), "gender", name(codes, "TARGET_GENDER", s.get("TARGET_GENDER_CD")),
                    "fit", name(codes, "FIT", t.get("FIT_CD")), "care", care(t.get("CARE_SYMBOL_JSON")), "notice", json(t.get("ITEM_NOTICE_JSON")),
                    "measurements", Measurements.read(t.get("SIZE_MEASUREMENT_JSON"), p -> name(codes, "MEASUREMENT_PART", p)), "colors", colors, "sizes", List.copyOf(sizes),
                    "missing", missing, "missingCnt", missing.size(), "status", name(codes, "STYLE_REGISTRATION_REVIEW_STATUS", s.get("REGISTRATION_STATUS_CD")), "rowVer", t.get("ROW_VER"));
            COPY.forEach((k, col) -> m.put(k, t.get(col)));
            return new Found(List.of(m), 1, Map.of(), cond);
        });
    }

    /** 담당 브랜드 안의 상품 번호. 없거나 볼 수 없으면 null */
    Long id(long adminUserId, String styleNo) { return lookup.id(adminUserId, styleNo); }

    /** 담당 브랜드 안의 상품 상세. 없거나 볼 수 없으면 null */
    Map<String, Object> detail(long adminUserId, String styleNo) {
        Long id = lookup.id(adminUserId, styleNo);
        return id == null ? null : styles.detail(id);
    }

    /** 검수 요청과 같은 검사의 결과. 측정 부위와 사이즈 말고는 이미 한글이다. 컬러 번호는 이름으로 바꾼다 */
    static List<String> missing(Map<String, Object> detail) {
        List<String> out = new ArrayList<>();
        for (Object x : (List<?>) detail.get("missing")) {
            String v = x.toString();
            for (Map<String, Object> c : maps(detail.get("colors"))) v = v.replace("컬러 " + c.get("STYLE_COLOR_ID") + " ", "컬러 " + c.get("COLOR_DISPLAY_NM") + " ");
            out.add(v);
        }
        return out;
    }

    private List<String> care(Object json) {
        List<String> out = new ArrayList<>();
        if (json(json) instanceof List<?> l) l.forEach(x -> out.add(name(codes, "CARE_SYMBOL", x)));
        return out;
    }

    static Object json(Object text) { return text == null ? null : JSON.readValue(text.toString(), Object.class); }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object v) { return v == null ? Map.of() : (Map<String, Object>) v; }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> maps(Object v) { return v == null ? List.of() : (List<Map<String, Object>>) v; }
}
