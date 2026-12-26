package com.shop.stat.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.StatProperties;
import com.shop.stat.mapper.StatMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 관리자 통계 조회 (통계 ST-6 A·ST-31 B~ST-33 C, 구현 IM-212 A·IM-217 A·IM-221 A·IM-222 A).
 * <ul>
 *   <li>저장된 날짜는 통계 테이블을 읽고, 아직 집계되지 않은 날짜(오늘, 그리고 집계 작업이 전날을 아직 성공하지 않았으면 전날)는
 *       V15 계산 프로시저를 같은 시각 기준으로 CALL해 붙인다. 붙인 행은 live = true (ST-6 A).</li>
 *   <li>상품 판매 순위는 지금 관리 분류·브랜드로 묶는다 (ST-24 A). 정렬은 판매 금액(할인 전) 큰 순, 같으면 수량 (반영 해석).</li>
 *   <li>엑셀 내려받기는 같은 조회 결과와 필요한 자료 안내 시트를 만들고 관리자 작업 로그 STAT_DOWNLOAD 1행을 남긴다 (ST-33 C, IM-215 A).
 *       개인정보 접속 기록에는 남기지 않는다 (ST-37 A).</li>
 * </ul>
 */
@Service
public class StatService {

    public static final String JOB_STAT = "SYS_STAT_DAILY_AGGREGATE";
    public static final String JOB_PRD = "PRD_SALES_AGGREGATE";
    private static final Set<String> CHANNELS = Set.of("PC", "MOBILE_WEB", "APP");
    private static final Set<String> GROUP_BY = Set.of("SKU", "STYLE", "CATEGORY", "BRAND");
    private static final Set<String> ATTR_BASIS = Set.of("JOIN", "FIRST_VISIT");
    private static final Set<String> ATTR_GROUP_BY = Set.of("SOURCE", "SOURCE_MEDIUM", "CAMPAIGN");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Period(LocalDate from, LocalDate to) {}

    private final StatMapper mapper;
    private final StatProperties props;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final com.shop.common.code.PolicyValues policy;
    private final Clock clock;

    public StatService(StatMapper mapper, StatProperties props, AdminAuthorization authz, ActionLogWriter actionLog,
                       com.shop.common.code.PolicyValues policy, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.props = props;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 조회

    /** 첫 화면 요약 카드: 오늘·어제 매출(매출 조회 권한), 오늘·어제 가입(회원 조회 권한) (ST-31 B, ST-32 B 반영 해석) */
    @Transactional
    public Map<String, Object> summary(long adminUserId) {
        List<String> perms = authz.permissions(adminUserId);
        LocalDate today = LocalDate.now(clock);
        Period p = new Period(today.minusDays(1), today);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today);
        if (perms.contains("SYS_STAT_SALES:READ")) {
            List<Map<String, Object>> rows = salesRows(p, null);
            out.put("sales", Map.of("today", salesCard(rows, today), "yesterday", salesCard(rows, today.minusDays(1))));
        }
        if (perms.contains("SYS_STAT_MEMBER:READ")) {
            List<Map<String, Object>> rows = memberJoinRows(p);
            out.put("members", Map.of("today", joinCard(rows, today), "yesterday", joinCard(rows, today.minusDays(1))));
        }
        return out;
    }

    @Transactional
    public List<Map<String, Object>> sales(LocalDate from, LocalDate to, String channel) {
        return salesRows(period(from, to, props.maxSalesDays()), channel(channel));
    }

    @Transactional
    public List<Map<String, Object>> members(LocalDate from, LocalDate to, String channel) {
        return memberRows(period(from, to, props.maxMemberDays()), channel(channel));
    }

    public record SourceRange(LocalDate from, LocalDate to) {}
    public record Coverage(List<LocalDate> missingDates, LocalDate liveDate, List<SourceRange> statisticsOnlyRanges) {
        public Coverage(List<LocalDate> missingDates, LocalDate liveDate) {
            this(missingDates, liveDate, List.of());
        }
        public String note() {
            return missingDates.isEmpty() ? "" : "이 기간 가운데 " + missingDates.size() + "일은 집계가 없어 빠졌습니다";
        }
    }
    public record LateDate(LocalDate statDt, LocalDate createdDt) {}
    public record Report(List<Map<String, Object>> rows, Coverage coverage, List<LateDate> lateDates) {}

    @Transactional
    public Report salesReport(LocalDate from, LocalDate to, String channel) {
        List<Map<String, Object>> rows = sales(from, to, channel);
        LocalDate end = storedEnd(to);
        return new Report(rows, salesCoverage(from, to), lateDates(from.isAfter(end) ? List.of() : mapper.salesCreationDates(from, end)));
    }

    @Transactional
    public Report membersReport(LocalDate from, LocalDate to, String channel) {
        List<Map<String, Object>> rows = members(from, to, channel);
        LocalDate end = storedEnd(to);
        List<Map<String, Object>> dates = from.isAfter(end) ? List.of() : mapper.memberDates(from, end).stream().map(StatService::camel).toList();
        List<LateDate> late = dates.stream().map(r -> new LateDate((LocalDate) r.get("statDt"), (LocalDate) r.get("createdDt")))
                .filter(d -> d.createdDt() != null && d.createdDt().isAfter(d.statDt().plusDays(1))).sorted(Comparator.comparing(LateDate::statDt)).toList();
        return new Report(rows, coverage(from, to, dates.stream().map(r -> (LocalDate) r.get("statDt")).toList(), JOB_STAT), late);
    }

    @Transactional
    public Report productsReport(LocalDate from, LocalDate to, String groupBy, Integer limit) {
        List<Map<String, Object>> rows = products(from, to, groupBy, limit);
        LocalDate end = storedEnd(to);
        return new Report(rows, productCoverage(from, to), lateDates(from.isAfter(end) ? List.of() : mapper.productCreationDates(from, end)));
    }

    /** ST-21: 재집계는 CREATED_AT도 바꾼다. 최초 누락 여부를 단정하지 않고 마지막 저장 날짜를 알린다. */
    private static List<LateDate> lateDates(List<Map<String, Object>> dates) {
        return dates.stream().map(StatService::camel)
                .map(r -> new LateDate((LocalDate) r.get("statDt"), (LocalDate) r.get("createdDt")))
                .filter(d -> d.createdDt() != null && d.createdDt().isAfter(d.statDt().plusDays(1)))
                .sorted(Comparator.comparing(LateDate::statDt)).toList();
    }

    @Transactional(readOnly = true)
    public Coverage salesCoverage(LocalDate from, LocalDate to) {
        period(from, to, props.maxSalesDays());
        LocalDate end = storedEnd(to);
        return coverage(from, to, from.isAfter(end) ? List.of() : mapper.salesDates(from, end), JOB_STAT);
    }

    @Transactional(readOnly = true)
    public Coverage memberCoverage(LocalDate from, LocalDate to) {
        period(from, to, props.maxMemberDays());
        LocalDate end = storedEnd(to);
        List<LocalDate> dates = from.isAfter(end) ? List.of() : mapper.memberDates(from, end).stream().map(StatService::camel).map(r -> (LocalDate) r.get("statDt")).toList();
        return coverage(from, to, dates, JOB_STAT);
    }

    @Transactional(readOnly = true)
    public Coverage productCoverage(LocalDate from, LocalDate to) {
        period(from, to, props.maxProductDays());
        LocalDate end = storedEnd(to);
        return coverage(from, to, from.isAfter(end) ? List.of() : mapper.productDates(from, end), JOB_PRD);
    }

    private LocalDate storedEnd(LocalDate to) { return to.isBefore(LocalDate.now(clock)) ? to : LocalDate.now(clock).minusDays(1); }

    /** 저장 행과 같은 liveFrom 규칙으로 재계산해 응답에 붙이는 날짜를 합친다. liveDate는 계약대로 오늘만 알린다. */
    private Coverage coverage(LocalDate from, LocalDate to, Collection<LocalDate> present, String jobCd) {
        Set<LocalDate> included = new HashSet<>(present);
        LocalDate recalculatedFrom = liveFrom(jobCd, new Period(from, to));
        LocalDate end = storedEnd(to);
        if (recalculatedFrom != null && !recalculatedFrom.isAfter(end))
            recalculatedFrom.datesUntil(end.plusDays(1)).forEach(included::add);
        return new Coverage(missingDates(from, end, included), to.equals(LocalDate.now(clock)) ? to : null,
                statisticsOnlyRanges(from, end));
    }

    private List<SourceRange> statisticsOnlyRanges(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return List.of();
        List<SourceRange> ranges = new ArrayList<>();
        for (LocalDate date : mapper.statisticsOnlyDates(from, to).stream().distinct().sorted().toList()) {
            if (!ranges.isEmpty() && ranges.getLast().to().plusDays(1).equals(date)) {
                SourceRange last = ranges.removeLast();
                ranges.add(new SourceRange(last.from(), date));
            } else ranges.add(new SourceRange(date, date));
        }
        return List.copyOf(ranges);
    }

    private static List<LocalDate> missingDates(LocalDate from, LocalDate end, Collection<LocalDate> present) {
        Set<LocalDate> dates = new HashSet<>(present);
        return from.isAfter(end) ? List.of() : from.datesUntil(end.plusDays(1)).filter(d -> !dates.contains(d)).toList();
    }

    /**
     * 상품 판매 집계가 다 됐는지 확인하지 못한 날 수. 상품 집계는 팔린 상품만 줄이 있어 빠진 날과 안 팔린 날이 같아 보이므로,
     * 따로 도는 매출 집계의 상품 금액과 날마다 견준다. 둘 다 같은 주문(결제 완료, 테스트 계정 제외)의 할인 전 금액이다
     */
    @Transactional(readOnly = true)
    public int unconfirmedProductDays(LocalDate from, LocalDate to) {
        return coverage(from, to, mapper.confirmedProductDates(from, storedEnd(to)), JOB_PRD).missingDates().size();
    }

    /**
     * 가입 유입 경로 (ST-23 A, 구현 IM-761 A·IM-762 A). 통계 테이블 없이 가입 유입 경로 행을 바로 묶는다. 기간은 정책값
     * STAT_UTM_QUERY_MAX_PERIOD(개월) 이하, 줄마다 가입 수와 전체 대비 비율(소수 첫째 자리, 반올림)
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> attribution(LocalDate from, LocalDate to, String basis, String groupBy) {
        int months = policy.number(com.shop.common.code.PolicyKey.STAT_UTM_QUERY_MAX_PERIOD);
        Period p = period(from, to, Integer.MAX_VALUE);
        if (to.isAfter(from.plusMonths(months).minusDays(1)))
            throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "유입 경로는 한 번에 " + months + "개월까지 조회할 수 있습니다.");
        String b = basis == null || basis.isBlank() ? "JOIN" : basis;
        String g = groupBy == null || groupBy.isBlank() ? "SOURCE" : groupBy;
        if (!ATTR_BASIS.contains(b)) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "기준은 JOIN, FIRST_VISIT 중 하나입니다.");
        if (!ATTR_GROUP_BY.contains(g)) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "묶음 기준은 SOURCE, SOURCE_MEDIUM, CAMPAIGN 중 하나입니다.");
        List<Map<String, Object>> rows = mapper.attribution(p.from(), p.to(), b, g).stream().map(StatService::camel).toList();
        long total = rows.stream().mapToLong(r -> ((Number) r.get("joinCnt")).longValue()).sum();
        for (Map<String, Object> r : rows)
            r.put("joinRt", BigDecimal.valueOf(((Number) r.get("joinCnt")).longValue() * 100.0 / total).setScale(1, java.math.RoundingMode.HALF_UP));
        return rows;
    }

    @Transactional
    public List<Map<String, Object>> products(LocalDate from, LocalDate to, String groupBy, Integer limit) {
        Period p = period(from, to, props.maxProductDays());
        String g = groupBy == null ? "STYLE" : groupBy;
        if (!GROUP_BY.contains(g)) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "묶음 기준은 SKU, STYLE, CATEGORY, BRAND 중 하나입니다.");
        int n = limit == null ? 100 : limit;
        if (n < 1 || n > props.productLimitMax())
            throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "행 수는 1~" + props.productLimitMax() + "입니다.");
        LocalDate liveFrom = liveFrom(JOB_PRD, p);
        boolean live = liveFrom != null;
        if (live) mapper.prepareProductCalc(liveFrom, p.to(), now());
        LocalDate storedTo = live ? liveFrom.minusDays(1) : p.to();
        List<Map<String, Object>> rows = new ArrayList<>();
        int rank = 0;
        for (Map<String, Object> r : mapper.productRank(p.from(), storedTo, live, g, n)) {
            Map<String, Object> m = camel(r);
            m.put("rank", ++rank);
            rows.add(m);
        }
        return rows;
    }

    // ------------------------------------------------------------------ 내려받기 (ST-33 C)

    public record Export(String fileName, byte[] body) {}

    @Transactional
    public Export exportSales(long adminUserId, LocalDate from, LocalDate to, String channel, String ip) {
        List<Map<String, Object>> rows = sales(from, to, channel);
        return export(adminUserId, "SYS_STAT_SALES", "sales", from, to, rows, StatExcel.SALES, Map.of("channel", String.valueOf(channel)), ip);
    }

    @Transactional
    public Export exportMembers(long adminUserId, LocalDate from, LocalDate to, String channel, String ip) {
        List<Map<String, Object>> rows = members(from, to, channel);
        return export(adminUserId, "SYS_STAT_MEMBER", "members", from, to, rows, StatExcel.MEMBERS, Map.of("channel", String.valueOf(channel)), ip);
    }

    @Transactional
    public Export exportAttribution(long adminUserId, LocalDate from, LocalDate to, String basis, String groupBy, String ip) {
        List<Map<String, Object>> rows = attribution(from, to, basis, groupBy);
        return export(adminUserId, "SYS_STAT_MEMBER", "attribution", from, to, rows, StatExcel.ATTRIBUTION,
                Map.of("basis", basis == null ? "JOIN" : basis, "groupBy", groupBy == null ? "SOURCE" : groupBy), ip);
    }

    @Transactional
    public Export exportProducts(long adminUserId, LocalDate from, LocalDate to, String groupBy, Integer limit, String ip) {
        List<Map<String, Object>> rows = products(from, to, groupBy, limit);
        return export(adminUserId, "SYS_STAT_PRODUCT", "products", from, to, rows, StatExcel.PRODUCTS,
                Map.of("groupBy", groupBy == null ? "STYLE" : groupBy), ip);
    }

    private Export export(long adminUserId, String menu, String name, LocalDate from, LocalDate to, List<Map<String, Object>> rows,
                          List<StatExcel.Col> cols, Map<String, String> extra, String ip) {
        List<String> notes = "attribution".equals(name) ? List.of() : statisticsOnlyRanges(from, storedEnd(to)).stream()
                .map(r -> r.from() + " ~ " + r.to() + ": 이 기간은 통계만 있는 가상 자료입니다. 주문·결제 원장과 대조한 매출이 아닙니다.").toList();
        byte[] body = StatExcel.write(name, cols, rows, notes);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("screen", menu);
        ref.put("from", from.toString());
        ref.put("to", to.toString());
        ref.putAll(extra);
        ref.put("rows", rows.size());
        actionLog.write(adminUserId, "STAT_DOWNLOAD", menu, ip, JSON.writeValueAsString(ref), now());
        return new Export("stat_" + name + "_" + from.toString().replace("-", "") + "_" + to.toString().replace("-", "") + ".xlsx", body);
    }

    /** 하루 [그날 0시, until) 순매출 합계 (모든 채널). 관리자 33 통계 대시보드의 "어제 같은 시각 대비"가 같은 계산 프로시저로 센다 */
    public long netSalesUntil(LocalDate day, LocalDateTime until) {
        long sum = 0;
        for (Map<String, Object> r : mapper.calcSales(day, day, until)) {
            Object v = row(r, true).get("netSalesAmt");
            if (v instanceof Number num) sum += num.longValue();
        }
        return sum;
    }

    // ------------------------------------------------------------------ 저장 행 + 계산 행

    private List<Map<String, Object>> salesRows(Period p, String channel) {
        LocalDate liveFrom = liveFrom(JOB_STAT, p);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : mapper.findSales(p.from(), liveFrom == null ? p.to() : liveFrom.minusDays(1))) out.add(row(r, false));
        if (liveFrom != null) for (Map<String, Object> r : mapper.calcSales(liveFrom, p.to(), now())) out.add(row(r, true));
        return out.stream().filter(m -> channel == null || channel.equals(m.get("salesChannelCd"))).toList();
    }

    /** 요약에는 가입 수만 필요하다. 무거운 전체 회원 계산을 현황과 중복 호출하지 않는다. */
    private List<Map<String, Object>> memberJoinRows(Period p) {
        LocalDate liveFrom = liveFrom(JOB_STAT, p);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : mapper.findMemberJoins(p.from(), liveFrom == null ? p.to() : liveFrom.minusDays(1))) out.add(row(r, false));
        if (liveFrom != null) for (Map<String, Object> r : mapper.calcMemberJoins(liveFrom, p.to(), now())) out.add(row(r, true));
        return out;
    }

    private List<Map<String, Object>> memberRows(Period p, String channel) {
        LocalDate liveFrom = liveFrom(JOB_STAT, p);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : mapper.findMembers(p.from(), liveFrom == null ? p.to() : liveFrom.minusDays(1))) out.add(row(r, false));
        if (liveFrom != null) for (Map<String, Object> r : mapper.calcMembers(liveFrom, p.to(), now())) out.add(row(r, true));
        return out.stream().filter(m -> channel == null || channel.equals(m.get("joinChannelCd"))).toList();
    }

    /** 계산으로 붙일 첫 날짜: 오늘, 전날을 집계 작업이 아직 성공하지 않았으면 전날. 기간 밖이면 NULL */
    private LocalDate liveFrom(String jobCd, Period p) {
        LocalDate today = LocalDate.now(clock);
        LocalDate first = mapper.aggregated(jobCd, today.minusDays(1)) ? today : today.minusDays(1);
        LocalDate f = first.isBefore(p.from()) ? p.from() : first;
        return f.isAfter(p.to()) ? null : f;
    }

    private Period period(LocalDate from, LocalDate to, int maxDays) {
        LocalDate today = LocalDate.now(clock);
        if (from == null || to == null || to.isBefore(from) || to.isAfter(today))
            throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "기간(from, to)을 오늘까지 바르게 주세요.");
        if (ChronoUnit.DAYS.between(from, to) + 1 > maxDays)
            throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "한 번에 " + maxDays + "일까지 조회할 수 있습니다.");
        return new Period(from, to);
    }

    private static String channel(String c) {
        if (c == null || c.isBlank()) return null;
        if (!CHANNELS.contains(c)) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "판매 채널은 PC, MOBILE_WEB, APP 중 하나입니다.");
        return c;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static Map<String, Object> row(Map<String, Object> r, boolean live) {
        Map<String, Object> m = camel(r);
        Object js = m.get("gradeActiveMemberCntJson");
        if (js != null) {
            m.remove("gradeActiveMemberCntJson");
            m.put("gradeMemberCount", JSON.readValue(js.toString(), LinkedHashMap.class));
        }
        m.put("live", live);
        return m;
    }

    /** 컬럼 이름 SALES_DT → salesDt, 숫자는 long, 날짜는 LocalDate */
    static Map<String, Object> camel(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : r.entrySet()) {
            StringBuilder b = new StringBuilder();
            boolean up = false;
            for (char ch : e.getKey().toLowerCase(Locale.ROOT).toCharArray()) {
                if (ch == '_') { up = true; continue; }
                b.append(up ? Character.toUpperCase(ch) : ch);
                up = false;
            }
            Object v = e.getValue();
            if (v instanceof BigDecimal d) v = d.longValueExact();
            else if (v instanceof Integer i) v = i.longValue();
            else if (v instanceof java.sql.Date d) v = d.toLocalDate();
            m.put(b.toString(), v);
        }
        return m;
    }

    private static Map<String, Object> salesCard(List<Map<String, Object>> rows, LocalDate d) {
        long cnt = 0, paid = 0, net = 0;
        for (Map<String, Object> r : rows) {
            if (!d.equals(r.get("salesDt"))) continue;
            cnt += (Long) r.get("paidOrderCnt");
            paid += (Long) r.get("paidAmt");
            net += (Long) r.get("netSalesAmt");
        }
        return Map.of("paidOrderCnt", cnt, "paidAmt", paid, "netSalesAmt", net);
    }

    private static Map<String, Object> joinCard(List<Map<String, Object>> rows, LocalDate d) {
        long join = 0;
        for (Map<String, Object> r : rows) if (d.equals(r.get("statDt"))) join += (Long) r.get("joinCnt");
        return Map.of("joinCnt", join);
    }
}
