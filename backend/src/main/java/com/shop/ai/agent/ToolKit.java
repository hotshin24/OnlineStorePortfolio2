package com.shop.ai.agent;

import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 7번이 만드는 업무 도구가 함께 쓰는 것 (구현 명세 3-0 결과 계약). 단위는 labels.tsv에서, 담당 범위는 관문이 붙인다 */
final class ToolKit {

    static final int MAX_ROWS = 20;
    /** 글자로 시작해야 한다: 숫자 11자리(휴대폰 번호)가 품번으로 통과해 호출 기록에 남지 않게 */
    static final String STYLE_NO = com.shop.ai.search.SearchState.STYLE_NO.pattern();

    private ToolKit() {}

    /** 모양은 맞지만 쓸 수 없는 인자(끝이 앞선 기간, 내일, 너무 긴 기간). 관문이 인자 거절로 답한다 */
    static class BadArgument extends AiTool.BadArgument {
        BadArgument(String why) { super(why); }
    }

    record Found(List<Map<String, Object>> rows, long totalCnt, Map<String, Object> summary, Map<String, Object> conditions) {
        /** 없거나 볼 수 없는 것. 둘을 구별해 주지 않는다 */
        static Found none(Map<String, Object> conditions) { return new Found(List.of(), 0, Map.of(), conditions); }
    }

    interface Find { Found run(Call call); }

    static AiTool tool(String name, String description, List<Param> params, String menu, Scope scope, boolean readOnly, Set<String> fields, int maxRows, Find find) {
        return new AiTool(name, description, params, menu, scope, readOnly, fields, maxRows, c -> {
            Found f = find.run(c);
            return new Rows(f.rows(), f.totalCnt(), f.summary(), f.conditions());
        });
    }

    /**
     * 고객에게 보이는 상품의 상세. 없거나 이 채널에 보이지 않으면 null.
     * detail의 예외를 잡으면 안 된다: 함께 쓰는 트랜잭션이 이미 되돌림으로 표시되어 도구 전체가 실패한다 (D21). 그래서 보이는지부터 본다
     */
    static ProductDetail visible(ProductQueryService products, SalesChannel channel, String styleNo) {
        return products.cards(channel, List.of(styleNo)).isEmpty() ? null : products.detail(channel, styleNo);
    }

    static long admin(Call c) { return ((AiSubject.Admin) c.subject()).adminUserId(); }

    static Param limit() { return Param.number("limit", "줄 수", false, 1, MAX_ROWS); }

    static Param yes(String name, String description) { return Param.code(name, description, false, Set.of("Y")); }

    static Param styleNo(boolean required) { return Param.no("styleNo", "품번", required, STYLE_NO); }

    /** 조회 기간. 둘 다 없으면 어제까지 7일 */
    record Period(LocalDate from, LocalDate to) {
        long days() { return java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1; }

        /** 바로 앞 같은 길이의 기간 */
        Period previous() { return new Period(from.minusDays(days()), from.minusDays(1)); }
    }

    static Period period(Call c, LocalDate today, int maxDays) {
        LocalDate to = c.date("to"), from = c.date("from");
        if (to == null) to = from == null ? today.minusDays(1) : today;
        if (from == null) from = to.minusDays(6);
        Period p = new Period(from, to);
        if (from.isAfter(to) || to.isAfter(today) || p.days() > maxDays) throw new BadArgument("기간");
        return p;
    }

    /** 코드 값의 한글 이름. 등록되지 않은 값은 그대로 */
    static String name(CodeCache codes, String group, Object code) {
        CodeRows.Value v = code == null ? null : codes.find(group, code.toString());
        return v == null ? (code == null ? null : code.toString()) : v.codeNm;
    }

    /** 변화율·할인율 같은 비율: 퍼센트, 소수 첫째 자리 반올림. 기준이 0 이하면 null */
    static BigDecimal rate(BigDecimal part, BigDecimal base) {
        return part == null || base == null || base.signum() <= 0 ? null : part.multiply(BigDecimal.valueOf(100)).divide(base, 1, RoundingMode.HALF_UP);
    }

    static BigDecimal rate(long part, long base) { return rate(BigDecimal.valueOf(part), BigDecimal.valueOf(base)); }

    static long num(Object v) { return v == null ? 0 : ((Number) v).longValue(); }

    static BigDecimal dec(Object v) { return v == null ? null : v instanceof BigDecimal d ? d : new BigDecimal(v.toString()); }

    /** 원 단위 정수 */
    static Long won(Object v) { return v == null ? null : dec(v).longValueExact(); }

    /** 날짜·시각을 초까지의 글로 */
    static String at(Object v) {
        if (v == null) return null;
        String s = (v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : v).toString();
        int dot = s.indexOf('.');
        return dot < 0 ? s : s.substring(0, dot);
    }
}
