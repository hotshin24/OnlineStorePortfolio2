package com.shop.ai.tool;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 도구 하나의 약속 (AI-76 A). 여기에 적힌 것만 모델이 부를 수 있고, fields에 적힌 칸만 모델에 간다.
 * 업무 자료를 바꾸는 서비스, 개인정보 열람 사유가 필요한 조회, 따로 커밋하는 기록을 남기는 서비스는 도구로 만들지 않는다.
 *
 * @param menu     관리자 메뉴 권한 (READ). 공개 자료면 null
 * @param readOnly 임시 테이블을 만드는 통계 조회만 false
 * @param fields   모델에 보낼 칸(줄과 요약 모두). 서비스가 칸을 더해도 여기 없으면 가지 않는다
 * @param ownMenus 권한과 담당 범위를 관문이 아니라 부른 서비스가 메뉴마다 직접 보는 도구만: 그 서비스가 보는 메뉴들. 그때 가진 것을 기록에 남긴다
 */
public record AiTool(String name, String description, List<Param> params, String menu, Scope scope, boolean readOnly,
                     Set<String> fields, int maxRows, Query query, Set<String> ownMenus) {

    public AiTool(String name, String description, List<Param> params, String menu, Scope scope, boolean readOnly, Set<String> fields, int maxRows, Query query) {
        this(name, description, params, menu, scope, readOnly, fields, maxRows, query, Set.of());
    }

    public AiTool withOwnMenus(Set<String> menus) { return new AiTool(name, description, params, menu, scope, readOnly, fields, maxRows, query, menus); }

    public enum Scope { NONE, WAREHOUSE, BRAND }

    public enum Type { CODE, INT, NO, DATE, DECIMAL, TEXT }

    /**
     * CODE는 values 가운데 하나, INT는 min~max, NO는 정한 형식의 번호(values에 정규식 하나), DATE는 YYYY-MM-DD, DECIMAL은 min~max이고 소수 첫째 자리까지,
     * TEXT는 min~max글자의 글. TEXT의 값은 어디에도 기록하지 않고 길이만 남긴다 (AI-80 A).
     * kept가 false면 값을 도구 기록에 남기지 않는다. DECIMAL(회원이 말한 옷 치수)과 TEXT는 늘 false다
     */
    public record Param(String name, String description, Type type, boolean required, Set<String> values, int min, int max, boolean kept) {
        public Param(String name, String description, Type type, boolean required, Set<String> values, int min, int max) { this(name, description, type, required, values, min, max, type != Type.DECIMAL && type != Type.TEXT); }

        /** 값을 도구 기록에 남기지 않는 인자. 고객이 말한 성별, 사이즈, 예산 (AI-126) */
        public Param notKept() { return new Param(name, description, type, required, values, min, max, false); }

        public static Param code(String name, String description, boolean required, Set<String> values) {
            return new Param(name, description, Type.CODE, required, values, 0, 0);
        }

        public static Param no(String name, String description, boolean required, String pattern) {
            return new Param(name, description, Type.NO, required, Set.of(pattern), 0, 0);
        }

        public static Param number(String name, String description, boolean required, int min, int max) {
            return new Param(name, description, Type.INT, required, Set.of(), min, max);
        }

        public static Param date(String name, String description, boolean required) { return new Param(name, description, Type.DATE, required, Set.of(), 0, 0); }

        public static Param decimal(String name, String description, boolean required, int min, int max) {
            return new Param(name, description, Type.DECIMAL, required, Set.of(), min, max);
        }

        public static Param text(String name, String description, boolean required, int minLength, int maxLength) {
            return new Param(name, description, Type.TEXT, required, Set.of(), minLength, maxLength);
        }
    }

    /**
     * 이번 질문에서 도구가 볼 수 있는 것. 기록하지 않는다
     *
     * @param said  고객이 직접 쓴 글. 단추를 눌렀으면 빈 글이다. 모델이 고객이 말하지 않은 조건을 만들었는지 도구가 확인할 때만 쓴다
     * @param state 접수 때 연 대화 상태(AiConversationState), 없으면 null
     * @param run   이 실행 안에서 도구가 다음 호출에 넘길 것. 저장하지 않는다. 없으면 null
     * @param earlier 이 대화의 앞선 글 전부. 송장번호를 알아보는 데만 쓰고 모델과 도구에 보내지 않는다
     * @param screen 고객이 보고 있는 것과 화면에서 고른 것
     */
    public record Talk(String said, Object state, java.util.concurrent.atomic.AtomicReference<Object> run, String earlier, Screen screen) {
        public static final Talk NONE = new Talk("", null, null, "", Screen.NONE);

        public Talk(String said, Object state) { this(said, state, "", Screen.NONE); }

        public Talk(String said, Object state, String earlier) { this(said, state, earlier, Screen.NONE); }

        public Talk(String said, Object state, Screen screen) { this(said, state, "", screen); }

        public Talk(String said, Object state, String earlier, Screen screen) { this(said, state, new java.util.concurrent.atomic.AtomicReference<>(), earlier, screen); }
    }

    /**
     * @param styleNo 열려 있는 상품의 품번, 없으면 null
     * @param sku     화면에서 고른 SKU. 접수에서 이 대화에 보인 상품인지 확인한 것만, 없으면 null
     * @param pending 앞에서 담아 달라고 했지만 다 정해지지 않은 것, 없으면 null
     * @param channel 요청 헤더로 받은 판매 채널. 상품 찾기의 목록과 건수에 같은 노출 판정을 쓴다
     */
    public record Screen(String styleNo, Sku sku, com.shop.ai.search.BagPick.Pending pending, com.shop.common.web.SalesChannel channel) {
        public Screen(String styleNo, Sku sku, com.shop.ai.search.BagPick.Pending pending) {
            this(styleNo, sku, pending, com.shop.common.web.SalesChannel.PC);
        }
        public static final Screen NONE = new Screen(null, null, null);

        public record Sku(String styleNo, String colorCd, String sizeCd) {}
    }

    /** 조회가 받는 것. warehouses와 brands는 그 범위를 정한 도구에서만 채워진다. */
    public record Call(AiSubject subject, Map<String, Object> args, Warehouses warehouses, Brands brands, Talk talk) {
        public Call(AiSubject subject, Map<String, Object> args, Warehouses warehouses, Brands brands) { this(subject, args, warehouses, brands, Talk.NONE); }

        public Call(AiSubject subject, Map<String, Object> args, Warehouses warehouses) { this(subject, args, warehouses, null); }

        public int number(String name, int otherwise) { return args.get(name) instanceof Integer i ? i : otherwise; }

        /** CODE와 NO */
        public String code(String name) { return (String) args.get(name); }

        public LocalDate date(String name) { return (LocalDate) args.get(name); }

        public BigDecimal decimal(String name) { return (BigDecimal) args.get(name); }

        public String text(String name) { return (String) args.get(name); }
    }

    /** 담당 창고. "전체"를 null로 나타내지 않아 범위를 빠뜨린 것과 헷갈리지 않는다 */
    public record Warehouses(boolean all, List<Long> ids) {
        /** 기존 조회 서비스가 받는 모양: 전체면 null */
        public List<Long> forService() { return all ? null : ids; }

        /** 전체를 -1로 받는 서비스에 넘길 모양 */
        public List<Long> withAllMark() { return all ? List.of(-1L) : ids; }
    }

    /** 담당 브랜드. 상위 브랜드를 담당하면 그 라인도 ids에 들어 있다. 모양은 담당 창고와 같다 */
    public record Brands(boolean all, List<Long> ids) {
        /** 전체면 null */
        public List<Long> forService() { return all ? null : ids; }

        public boolean contains(long brandId) { return all || ids.contains(brandId); }
    }

    /**
     * rows = 모델에 보낼 줄, totalCnt = 조건에 맞는 전체 건수(모르면 줄 수), summary = 잘리기 전 전체에 대한 합계 같은 값.
     * conditions = 실제로 적용한 조건(기본값도 풀어서). 주지 않으면 관문이 받은 인자로 채운다. 담당 범위(scope)는 관문이 붙인다. 글 인자, 사람 이름, 관리자 번호는 넣지 않는다.
     * state = 이 조회 뒤의 대화 상태. 모델에도 기록에도 가지 않고 답을 만드는 곳만 읽는다
     */
    public record Rows(List<Map<String, Object>> rows, long totalCnt, Map<String, Object> summary, Map<String, Object> conditions, Object state) {
        public Rows(List<Map<String, Object>> rows, long totalCnt, Map<String, Object> summary, Map<String, Object> conditions) { this(rows, totalCnt, summary, conditions, null); }

        public Rows(List<Map<String, Object>> rows, long totalCnt, Map<String, Object> summary) { this(rows, totalCnt, summary, Map.of()); }

        public Rows(List<Map<String, Object>> rows, long totalCnt) { this(rows, totalCnt, Map.of()); }

        public static Rows of(List<Map<String, Object>> rows) { return new Rows(rows, rows.size()); }
    }

    /** 이름, 값을 번갈아 받아 한 줄을 만든다. 날짜와 시각은 글로 바꾼다 */
    public static Map<String, Object> row(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1] instanceof java.time.temporal.Temporal t ? t.toString() : pairs[i + 1]);
        return m;
    }

    /** 물은 값을 하나도 볼 권한이 없음. 0건으로 돌려주면 "없다"와 섞이므로 관문이 권한 거절로 답하고 그렇게 기록한다 (HX-32) */
    public static final class NotPermitted extends RuntimeException {}

    /** 모양은 맞지만 쓸 수 없는 인자(끝이 앞선 기간, 내일 등). 관문이 "인자가 맞지 않음"으로 답해 모델이 고쳐 다시 부를 수 있다 */
    public static class BadArgument extends IllegalArgumentException {
        public BadArgument(String why) { super(why); }
    }

    public interface Query {
        Rows run(Call call);
    }

    /** 모델에 알려 줄 인자 모양 (JSON 스키마 조각) */
    public Map<String, Object> schema() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Param p : params)
            out.put(p.name(), switch (p.type()) {
                case CODE -> Map.of("type", "string", "description", p.description(), "enum", p.values().stream().sorted().toList());
                case NO -> Map.of("type", "string", "description", p.description(), "pattern", p.values().iterator().next());
                case DATE -> Map.of("type", "string", "description", p.description() + " (YYYY-MM-DD)", "format", "date");
                case DECIMAL -> Map.of("type", "number", "description", p.description(), "minimum", p.min(), "maximum", p.max());
                case TEXT -> Map.of("type", "string", "description", p.description() + " (" + p.min() + "~" + p.max() + "자)");
                case INT -> Map.of("type", "integer", "description", p.description(), "minimum", p.min(), "maximum", p.max());
            });
        return out;
    }

    public List<String> requiredParams() { return params.stream().filter(Param::required).map(Param::name).toList(); }
}
