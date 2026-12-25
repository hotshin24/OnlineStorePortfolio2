package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 물은 기간과 조회한 기간 (STB-158 HX-18, HX-5). 판단은 도구가 실제로 쓴 조회 조건의 날짜로 하고 모델의 글로 하지 않는다. 날짜는 모두 한국 시각이다.
 * "최근 7일"은 조회한 기간이 7일이고 끝이 오늘이나 어제일 때만 맞는 말이다.
 */
public final class Periods {

    /**
     * 질문에 적힌 기간.
     * @param label  질문의 말 그대로
     * @param recent 끝이 오늘이어도 어제여도 되는 말인가 ("최근 7일")
     */
    public record Asked(String label, LocalDate from, LocalDate to, boolean recent) {
        /** 조회한 기간이 물은 기간인가. 아직 끝나지 않은 기간("이번 달")은 오늘이나 어제까지만 읽어도 맞다 */
        public boolean same(LocalDate f, LocalDate t, LocalDate today) {
            if (recent) return ChronoUnit.DAYS.between(f, t) == ChronoUnit.DAYS.between(from, to) && (t.equals(today) || t.equals(today.minusDays(1)));
            return f.equals(from) && (t.equals(to) || !to.isBefore(today) && (t.equals(today) || t.equals(today.minusDays(1))));
        }
    }

    /** 기간을 정해 집계하는 도구. 다른 도구의 날짜는 이력을 며칠치 보았는지일 뿐이다 */
    public static final Set<String> STATS = Set.of("sales_stat", "product_stat", "member_stat", "attribution_stat");

    private static final Pattern DAYS = Pattern.compile("(?:최근|지난) ?([0-9]{1,3}) ?일(?!째)"), WEEKS = Pattern.compile("(?:최근|지난) ?(?:(일주일|한 ?주(?:일)?(?!문)|이 ?주일)|([0-9]{1,2}) ?주(?:일)?(?!문)(?: ?간)?)"),
            NAMED = Pattern.compile("(?<![가-힣])(지난 ?주(?!문)|이번 ?주(?!문)|지난 ?달|저번 ?달|전달|이번 ?달|이달|어제|오늘)(?!부터|까지)"),
            ISO = Pattern.compile("([0-9]{4}-[0-9]{2}-[0-9]{2}) ?(?:부터|에서|~|-) ?([0-9]{4}-[0-9]{2}-[0-9]{2})"),
            KOREAN = Pattern.compile("(?:([0-9]{4})년 ?)?([0-9]{1,2})월 ?([0-9]{1,2})일? ?(?:부터|에서|~|-) ?(?:([0-9]{1,2})월 ?)?([0-9]{1,2})일");
    /** 오늘과 어제는 할 일을 물을 때도 쓰는 말이라, 집계를 물은 것으로 읽히는 때만 기간으로 본다 */
    private static final Pattern STAT_WORD = Pattern.compile("^(?!이 |.{0,8}기한)(?:의|은|는)? ?[가-힣 ]{0,8}(?:매출|주문|판매|팔린|가입|탈퇴|취소|환불|결제)");

    private Periods() {}

    /** 질문의 첫 기간. 없거나 읽을 수 없으면 null: 모르는 말을 짐작하지 않는다 */
    public static Asked asked(String question, LocalDate today) {
        Asked best = null;
        int at = Integer.MAX_VALUE;
        for (Pattern p : List.of(ISO, KOREAN, DAYS, WEEKS, NAMED)) {
            Matcher m = p.matcher(question);
            while (m.find()) {
                if (m.start() >= at) break;
                Asked a = read(p, m, question, today);
                if (a == null) continue;
                best = a;
                at = m.start();
                break;
            }
        }
        return best;
    }

    private static Asked read(Pattern p, Matcher m, String text, LocalDate today) {
        String label = m.group().strip();
        try {
            if (p == ISO) return new Asked(label, LocalDate.parse(m.group(1)), LocalDate.parse(m.group(2)), false);
            if (p == KOREAN) {
                int year = m.group(1) == null ? today.getYear() : Integer.parseInt(m.group(1)), month = Integer.parseInt(m.group(2));
                LocalDate f = LocalDate.of(year, month, Integer.parseInt(m.group(3))), t = LocalDate.of(year, m.group(4) == null ? month : Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)));
                if (m.group(1) == null && f.isAfter(today)) {   // 해를 적지 않은 지난 날
                    f = f.minusYears(1);
                    t = t.minusYears(1);
                }
                return t.isBefore(f) ? null : new Asked(label, f, t, false);
            }
            if (p == DAYS) return last(label, Integer.parseInt(m.group(1)), today);
            if (p == WEEKS) return last(label, 7 * (m.group(2) != null ? Integer.parseInt(m.group(2)) : m.group(1).startsWith("이") ? 2 : 1), today);
        } catch (DateTimeException e) {
            return null;
        }
        LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), first = today.withDayOfMonth(1);
        return switch (m.group(1).replace(" ", "")) {
            case "지난주" -> new Asked(label, monday.minusDays(7), monday.minusDays(1), false);
            case "이번주" -> new Asked(label, monday, monday.plusDays(6), false);
            case "지난달", "저번달", "전달" -> new Asked(label, first.minusMonths(1), first.minusDays(1), false);
            case "이번달", "이달" -> new Asked(label, first, first.plusMonths(1).minusDays(1), false);
            default -> {
                LocalDate d = m.group(1).equals("오늘") ? today : today.minusDays(1);
                yield STAT_WORD.matcher(text.substring(m.end())).find() ? new Asked(label, d, d, false) : null;
            }
        };
    }

    private static Asked last(String label, int days, LocalDate today) { return days < 1 ? null : new Asked(label, today.minusDays(days), today.minusDays(1), true); }

    /** 이 집계가 실제로 쓴 기간. 집계가 아니거나 날짜로 읽을 수 없으면 null */
    public static LocalDate[] read(Outcome o) {
        if (!o.ok() || !STATS.contains(o.tool()) || o.conditions().get("from") == null || o.conditions().get("to") == null) return null;
        try {
            return new LocalDate[]{LocalDate.parse(o.conditions().get("from").toString()), LocalDate.parse(o.conditions().get("to").toString())};
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** 조회한 기간과 맞지 않는 "최근 7일", "오늘 매출"을 실제로 조회한 날짜로 바꾼다. 집계를 읽지 않은 답은 그대로 둔다 */
    static String honest(String text, Collection<Outcome> evidence) {
        List<Outcome> stats = evidence.stream().filter(o -> read(o) != null && o.asOf() != null).toList();
        if (stats.isEmpty()) return text;
        LocalDate today = stats.getLast().asOf().toLocalDate();
        List<String> all = stats.stream().map(o -> name(read(o))).distinct().toList();
        String shown = all.size() == 1 ? all.getFirst() : "조회한 기간";
        for (Pattern p : List.of(DAYS, WEEKS, NAMED)) {
            String now = text;
            text = p.matcher(now).replaceAll(r -> {
                Matcher m = p.matcher(now);
                Asked a = m.find(r.start()) ? read(p, m, now, today) : null;
                // 하루의 말은 그날이 조회한 기간에 들어 있으면 맞을 수 있다: 줄마다 날짜가 있다
                boolean day = a != null && a.from().equals(a.to());
                boolean fits = a == null || stats.stream().map(Periods::read).anyMatch(x -> day ? !x[0].isAfter(a.from()) && !x[1].isBefore(a.to()) : a.same(x[0], x[1], today));
                return Matcher.quoteReplacement(fits ? r.group() : shown);
            });
        }
        return text;
    }

    static String name(LocalDate[] p) { return p[0].equals(p[1]) ? p[0].toString() : p[0] + " ~ " + p[1]; }
}
