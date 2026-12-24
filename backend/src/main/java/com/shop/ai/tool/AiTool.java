package com.shop.ai.tool;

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
 * @param fields   모델에 보낼 칸. 서비스가 칸을 더해도 여기 없으면 가지 않는다
 */
public record AiTool(String name, String description, List<Param> params, String menu, Scope scope, boolean readOnly,
                     Set<String> fields, int maxRows, Query query) {

    public enum Scope { NONE, WAREHOUSE }

    public enum Type { CODE, INT }

    /** CODE는 values 가운데 하나, INT는 min~max */
    public record Param(String name, String description, Type type, boolean required, Set<String> values, int min, int max) {
        public static Param code(String name, String description, boolean required, Set<String> values) {
            return new Param(name, description, Type.CODE, required, values, 0, 0);
        }

        public static Param number(String name, String description, boolean required, int min, int max) {
            return new Param(name, description, Type.INT, required, Set.of(), min, max);
        }
    }

    /** 조회가 받는 것. warehouses는 담당 범위가 있는 도구에서만 채워진다 */
    public record Call(AiSubject subject, Map<String, Object> args, Warehouses warehouses) {
        public int number(String name, int otherwise) { return args.get(name) instanceof Integer i ? i : otherwise; }

        public String code(String name) { return (String) args.get(name); }
    }

    /** 담당 창고. "전체"를 null로 나타내지 않아 범위를 빠뜨린 것과 헷갈리지 않는다 */
    public record Warehouses(boolean all, List<Long> ids) {
        /** 기존 조회 서비스가 받는 모양: 전체면 null */
        public List<Long> forService() { return all ? null : ids; }
    }

    /** rows = 모델에 보낼 줄, totalCnt = 조건에 맞는 전체 건수(모르면 줄 수) */
    public record Rows(List<Map<String, Object>> rows, long totalCnt) {
        public static Rows of(List<Map<String, Object>> rows) { return new Rows(rows, rows.size()); }
    }

    public interface Query {
        Rows run(Call call);
    }

    /** 모델에 알려 줄 인자 모양 (JSON 스키마 조각) */
    public Map<String, Object> schema() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Param p : params)
            out.put(p.name(), p.type() == Type.CODE
                    ? Map.of("type", "string", "description", p.description(), "enum", p.values().stream().sorted().toList())
                    : Map.of("type", "integer", "description", p.description(), "minimum", p.min(), "maximum", p.max()));
        return out;
    }

    public List<String> requiredParams() { return params.stream().filter(Param::required).map(Param::name).toList(); }
}
