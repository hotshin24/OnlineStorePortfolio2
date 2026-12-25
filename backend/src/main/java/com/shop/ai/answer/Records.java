package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 관리자 도우미의 글에서 업무 기록의 상태를 말하는 자리 (STB-156 셋째 판정). 승인됐다, 기다린다, 누가 했다, 무엇 때문이다라고 한 문장이 가리키는 기록의 줄과
 * 상태, 사람, 까닭이 모두 같을 때만 남긴다. 하나라도 다르거나 알아볼 수 없으면 빼고, 그 기록의 상태를 서버의 문장으로 대신 적는다.
 * 그 밖의 설명은 모델의 글 그대로 다른 검사를 지난다
 */
final class Records {

    /** @param text 남은 글 @param lines 대신 적을 서버의 문장 */
    record Told(String text, List<String> lines) {}

    private static final int LINES = 5;
    private static final List<String> IDS = List.of("requestNo", "paymentNo", "orderNo", "exceptionId", "runId"), STATUS = List.of("approvalStatus", "status");
    private static final Map<String, String> NAMES = Map.of("requestNo", "요청", "paymentNo", "결제", "orderNo", "주문", "exceptionId", "재고 예외", "runId", "실행");
    private static final Map<String, String> MORE = new LinkedHashMap<>();
    static {
        MORE.put("verdict", "검사 결과");
        MORE.put("reason", "사유");
        MORE.put("decidedAt", "결정한 때");
        MORE.put("endedAt", "끝난 때");
    }
    /** 상태, 한 사람, 까닭을 말하는 낱말 */
    private static final Pattern STATE = Pattern.compile("승인|결재|반려|거절|철회|취소|환불|완료|종결|처리|해결|성공|실패|중단|보류|해제|대기|기다|미처리|진행 중|남아 있|조정|확정|출고(?:됐|되었|했)|마쳤|끝났|끝난|정상|통과|위반|때문|까닭|이유|사유|담당자|(?:님|관리자)(?:이|가|께서)");
    private static final Pattern WAITS = Pattern.compile("(?:결재|승인|검수|처리)(?:를|을)? ?(?:기다리|대기)|(?:결재|승인|검수) ?대기|기다리(?:고 있|는 (?:요청|건|중))"), WAITING = Pattern.compile("대기|요청됨|검수 요청|확인 중"),
            COUNTED = Pattern.compile("([0-9][0-9,]*) ?건"), NOT = Pattern.compile("없|않|아니|아닙"),
            CANNOT = Pattern.compile("(?:조회|확인|읽|불러오)(?:하|를|을|오)?지? ?(?:못|수 없)|(?:조회|읽기)에? ?실패"),
            STILL = Pattern.compile("(?:했|됐|되었|하였|마쳤|끝냈|두었|뒀)[^.!?]{0,40}(?:그대로|바뀌지 않|변경(?:은|이)? 없|변함)|(?:그대로|바뀌지 않)[^.!?]{0,40}(?:했|됐|되었|하였|마쳤|끝냈|두었|뒀)습니다");
    /** 읽은 자료가 하나도 없는데 사실을 단정하는 문장 (HX-2). 되묻기, 못 한다는 말, 화면과 뜻의 안내는 자료가 없어도 할 수 있다 */
    private static final Pattern CLAIMS = Pattern.compile("(?:다|요|음|임|죠)[.!)\"'”]*$"),
            GUIDE = Pattern.compile("못|수 없|모르|않았|어렵|권한|주세요|주시|드릴게요|드릴까요|할까요|도와|안녕|감사|고맙|죄송|미안|화면|메뉴|뜻|말합니다|의미|도우미|제가 (?:할|볼)|볼 수 있|알 수 있|할 수 있");
    /** 집계한 기간의 이름이 아닌 때 (HX-5). Periods가 오늘, 어제, 지난주, 지난달과 최근 며칠은 조회한 날짜와 맞댄다 */
    private static final Pattern OTHER_TIME = Pattern.compile("(?<![가-힣])(?:그제|그저께|엊그제|엊그저께|올해|금년|작년|지난 ?해|전년|(?:이번|지난|전) ?분기|(?:이번|지난) ?주말|주말|상반기|하반기|연말|연초|새벽|오전|오후|저녁)(?:의|에|은|는|이|가)? ?[가-힣 ]{0,8}(?:매출|주문|판매|팔린|가입|탈퇴)");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?。])\\s+|\\n");

    private Records() {}

    static Told tell(String text, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        Map<String, String> known = known(evidence.values());   // 번호 → 서버의 문장
        Map<String, Map<String, Object>> rows = rows(evidence.values());
        List<Outcome> read = evidence.values().stream().filter(Outcome::ok).toList();
        List<Map<String, Object>> stated = read.stream().flatMap(o -> o.rows().stream()).filter(r -> status(r) != null).toList();
        List<String> kept = new ArrayList<>();
        LinkedHashSet<String> lines = new LinkedHashSet<>();
        for (String s : SENTENCE.split(text)) {
            if (s.isBlank()) continue;
            List<String> named = known.keySet().stream().filter(n -> mentions(s, n)).toList();
            if (named.isEmpty() && rows.size() == 1 && POINTS.matcher(s).find()) named = List.copyOf(rows.keySet());   // "이 요청은": 읽은 기록이 하나뿐일 때
            if (!named.isEmpty() && STATE.matcher(s).find() && !(named.size() == 1 && agrees(s, rows.get(named.getFirst())))) {
                named.forEach(n -> lines.add(known.get(n)));
                continue;
            }
            if (read.isEmpty() && CLAIMS.matcher(s.strip()).find() && !GUIDE.matcher(s).find()) continue;
            if (OTHER_TIME.matcher(s).find() && read.stream().anyMatch(o -> Periods.read(o) != null)) continue;
            if (WAITS.matcher(s).find() && !NOT.matcher(s).find() && !waits(s, read, stated)) continue;
            if (STILL.matcher(s).find()) continue;
            if (CANNOT.matcher(s).find() && didRead(s, evidence, rules)) continue;
            kept.add(s);
        }
        return new Told(String.join(" ", kept), lines.stream().limit(LINES).toList());
    }

    private static final Pattern POINTS = Pattern.compile("(?:이|그|해당) ?(?:요청|결제|주문|실행|건)(?:은|는|이|을|를|의|도)"), CAUSE = Pattern.compile("때문|까닭|이유|사유"), WHO = Pattern.compile("([가-힣]{2,4})(?: ?(?:님|관리자|담당자))?(?:이|가|께서) [^,.]{0,25}?(승인|반려|요청|취소|철회|결정|처리)");
    private static final java.util.Set<String> THINGS = java.util.Set.of("요청", "주문", "결제", "상태", "금액", "재고", "할인", "가격", "담당자", "관리자", "고객", "상품", "실행", "작업", "결재", "승인", "환불", "출고", "기한", "처리", "위반", "검사", "할인율", "담당");
    /** 상태를 말하는 낱말 → 그 말이 맞는 상태의 값 */
    private static final Map<Pattern, Pattern> SAYS = new LinkedHashMap<>();
    static {
        String done = "(?:했|됐|되었|하였|된|한|됨|함|완료|처리(?:했|됐)|상태|으로|로 )";
        for (String w : List.of("승인", "반려|거절", "취소", "철회", "환불")) SAYS.put(Pattern.compile("(?:" + w + ") ?" + done), Pattern.compile(w));
        SAYS.put(Pattern.compile("완료|종결|끝났|끝난|마쳤|마친"), Pattern.compile("완료|종결|성공|승인|반려|취소|철회|종료"));
        SAYS.put(Pattern.compile("성공"), Pattern.compile("성공"));
        SAYS.put(Pattern.compile("실패|중단"), Pattern.compile("실패|중단"));
        SAYS.put(Pattern.compile("기다|대기|미처리|진행 중|남아 있|아직"), Pattern.compile("대기|요청|확인 중|진행|실행 중|전$"));
        SAYS.put(Pattern.compile("보류"), Pattern.compile("보류"));
        SAYS.put(Pattern.compile("정상|통과"), Pattern.compile("정상"));
        SAYS.put(Pattern.compile("위반"), Pattern.compile("위반"));
    }

    /** 이 문장의 상태, 사람, 까닭이 이 줄과 모두 같은가. 알아본 상태가 하나도 없으면 같다고 하지 않는다 */
    private static boolean agrees(String s, Map<String, Object> r) {
        if (r == null) return false;
        String st = status(r) + (r.get("verdict") == null ? "" : " " + r.get("verdict"));
        boolean not = Pattern.compile("(?:하|되|지)지? ?않|아니|아닙|못").matcher(s).find();
        int known = 0;
        for (Map.Entry<Pattern, Pattern> e : SAYS.entrySet()) if (e.getKey().matcher(s).find()) {
            known++;
            if (e.getValue().matcher(st).find() == not) return false;
        }
        if (known == 0) return false;
        for (Matcher m = WHO.matcher(s); m.find(); ) {
            if (THINGS.contains(m.group(1))) continue;
            String as = m.group(2).equals("요청") ? "requested.*" : "(?:approved|rejected|decided|canceled|revoked|withdrawn|handled|processed).*", who = m.group(1);
            if (r.entrySet().stream().noneMatch(e -> e.getKey().matches(as) && e.getValue() instanceof String v && v.contains(who))) return false;
        }
        return !CAUSE.matcher(s).find() || r.get("reason") instanceof String v && !v.isBlank() && s.contains(v);
    }

    private static Map<String, Map<String, Object>> rows(Collection<Outcome> evidence) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Outcome o : evidence) if (o.ok()) {
            List<Map<String, Object>> l = new ArrayList<>(o.rows());
            l.add(o.summary());
            for (Map<String, Object> r : l) IDS.stream().filter(k -> r.get(k) != null).findFirst().ifPresent(id -> { if (status(r) != null) out.put(r.get(id).toString(), r); });
        }
        return out;
    }

    private static boolean mentions(String s, String no) { return Pattern.compile("(?<![A-Za-z0-9-])" + Pattern.quote(no) + "(?![A-Za-z0-9]|-[A-Za-z0-9])").matcher(s).find(); }

    /** 기다린다는 말: 읽은 줄에 정말 기다리는 것이 있고, 건수를 말했으면 그 수여야 한다. 기다리는 것만 조회했으면 그 전체 수도 된다 */
    private static boolean waits(String s, List<Outcome> read, List<Map<String, Object>> stated) {
        long n = stated.stream().filter(r -> WAITING.matcher(status(r)).find()).count();
        if (n == 0) return false;
        Matcher m = COUNTED.matcher(s);
        if (!m.find()) return true;
        long said = Long.parseLong(m.group(1).replace(",", ""));
        return said == n && read.stream().noneMatch(o -> o.truncated() && o.rows().stream().anyMatch(r -> status(r) != null))
                || read.stream().anyMatch(o -> o.totalCnt() == said && !o.rows().isEmpty() && o.rows().stream().allMatch(r -> status(r) != null && WAITING.matcher(status(r)).find()) && (o.args() != null && "PENDING".equals(o.args().get("approval")) || !o.truncated()));
    }

    /** 못 읽었다고 한 자료의 마지막 조회가 성공했는가. 앞에서 실패하고 다시 조회해 성공한 것도 읽은 것이다 */
    private static boolean didRead(String s, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        Map<String, Outcome> last = new LinkedHashMap<>();
        evidence.values().forEach(o -> last.merge(o.tool(), o, (a, b) -> a.ok() ? a : b));
        if (last.isEmpty() || last.values().stream().anyMatch(o -> !o.ok() || o.truncated())) return false;
        return last.keySet().stream().map(t -> rules.toolNames().getOrDefault(t, "")).anyMatch(n -> !n.isEmpty() && s.contains(n)) || evidence.values().stream().anyMatch(o -> !o.ok()) && !s.matches(".*[0-9].*");
    }

    private static String status(Map<String, Object> r) { return STATUS.stream().map(r::get).filter(String.class::isInstance).map(String.class::cast).findFirst().orElse(null); }

    private static Map<String, String> known(Collection<Outcome> evidence) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Outcome o : evidence) if (o.ok()) {
            List<Map<String, Object>> rows = new ArrayList<>(o.rows());
            rows.add(o.summary());
            for (Map<String, Object> r : rows) {
                String id = IDS.stream().filter(k -> r.get(k) != null).findFirst().orElse(null), st = status(r);
                if (id == null || st == null) continue;
                StringBuilder b = new StringBuilder(NAMES.get(id) + " " + r.get(id) + "의 상태는 '" + st + "'입니다.");
                List<String> more = new ArrayList<>();
                MORE.forEach((k, n) -> { if (r.get(k) != null && !r.get(k).toString().isBlank()) more.add(n + " " + at(r.get(k).toString())); });
                if (!more.isEmpty()) b.append(" (").append(String.join(", ", more)).append(")");
                out.put(r.get(id).toString(), b.toString());   // 다시 조회했으면 나중 것
            }
        }
        return out;
    }

    private static String at(String v) { return v.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*") ? v.replace('T', ' ').replaceAll("(:[0-9]{2}):[0-9]{2}.*$", "$1") : v; }

    private static final Pattern ASKED_AT = Pattern.compile("(?s).*\\[지금 [^\\]]*]\\n");

    /** 물은 기간과 집계한 기간이 다르면 서버가 적는 한 줄. 회의실 밖의 매출 답에도 (HX-18). 같거나 기간을 묻지 않았으면 null */
    static String period(String given, Collection<Outcome> evidence) {
        List<Outcome> stats = evidence.stream().filter(o -> Periods.read(o) != null && o.asOf() != null).toList();
        if (stats.isEmpty()) return null;
        LocalDate today = stats.getLast().asOf().toLocalDate();
        Periods.Asked a = Periods.asked(ASKED_AT.matcher(given).replaceFirst(""), today);
        if (a == null || stats.stream().map(Periods::read).anyMatch(p -> a.same(p[0], p[1], today))) return null;
        LocalDate[] p = Periods.read(stats.getLast());
        return "물으신 기간(" + a.label() + ", " + Periods.name(new LocalDate[]{a.from(), a.to()}) + ")이 아니라 " + Periods.name(p) + "의 자료입니다.";
    }
}
