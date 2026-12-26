package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.engine.AiRejectedException;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunAllowance.Keep;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.engine.AiRunLoop.End;
import com.shop.ai.engine.AiRunLoop.Failure;
import com.shop.ai.tool.AiSubject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * 운영 회의실(#15). 총괄이 정해진 네 도우미 가운데 필요한 것을 고르고 질문을 나눈다 → 고른 도우미가 자식 실행으로 각자의 도구를 써서 답한다 → 총괄이 모은다.
 * 호출 수, 토큰, 비용, 시간은 한 몫이다. 자식은 요청한 관리자의 권한으로 돌고, 볼 수 없는 부분은 실행하지 않고 빠진 부분에 적는다.
 * 결과를 낸 부분 = 답이 검사를 통과했고 성공한 도구 조회가 하나 이상인 자식. 조회가 0건이어도 결과다. 하나도 없으면 회의는 실패다(일부 성공이 아니다).
 * 총괄은 부분의 차례와 갈린 판단의 번호만 고르고, 보고서의 글, 표, 출처는 자식의 것을 서버가 그대로 옮긴다 (AI-142 B). 하나가 실패하거나 총괄이 답하지 못해도 나머지는 모두 나온다.
 */
class AiMeeting {

    /** 시작하지 못한 부분의 까닭. 모델을 부르지 않은 자식 행에 저장하고, 부른 뒤의 실패와 나눠 센다 (AI-226 B) */
    enum Skip {
        NOT_PERMITTED(" (권한 없음)"), NOT_AVAILABLE(" (지금 쓸 수 없음)");

        final String told;

        Skip(String told) { this.told = told; }

        static boolean is(String reason) { return java.util.Arrays.stream(values()).anyMatch(s -> s.name().equals(reason)); }
    }

    private static final Logger log = LoggerFactory.getLogger(AiMeeting.class);

    /** 부를 수 있는 도우미. 총괄이 다른 이름을 적으면 버린다 */
    static final List<String> MEMBERS = List.of("SALES_ANALYST", "OPERATIONS_ASSISTANT", "PRICE_REVIEW", "DAILY_CHECK_EXPLAINER");

    /** 화면과 기록에 남기는 배정. 총괄이 쓴 질문은 그 도우미를 부를 때만 쓰고 저장하지 않는다 (회의글-1 A) */
    static final Map<String, String> ASSIGNED = Map.of("SALES_ANALYST", "매출과 상품 판매 순위 조회", "OPERATIONS_ASSISTANT", "주문, 출고, 재고의 현황 조회", "PRICE_REVIEW", "결재를 기다리는 가격 변경 요청 조회", "DAILY_CHECK_EXPLAINER", "매일 검증과 배치 실행 결과 조회");

    /** 자식 하나가 모델을 부르는 수. 보통 자료를 읽고(1) 답한다(1). 1(나누기) + 2 × 4 + 1(모으기) = 10이고 상한은 재시도를 더해 모두 12 (AI-102 A) */
    private static final int CHILD_CALLS = 3, QUESTION = 1_000;
    private static final long REPORT_INPUT = 30_000;

    /** 총괄에게 지금 어느 단계인지 알리는 말. 지시문(resources/ai)이 이 말로 두 단계를 나눈다 */
    static final String PLAN = "[단계: 나누기]\n", REPORT = "[단계: 모으기]\n";

    static final Map<String, Object> PLAN_SCHEMA = Map.of("type", "object", "additionalProperties", false, "required", List.of("scope", "decide", "parts"), "properties", Map.of("scope", Map.of("type", "string", "enum", List.of("ONE", "ALL", "UNKNOWN")), "decide", Map.of("type", "string", "enum", List.of("NONE", "APPROVE", "REJECT")), "parts", Map.of("type", "array", "items",
            Map.of("type", "object", "additionalProperties", false, "required", List.of("agent", "question"), "properties", Map.of("agent", Map.of("type", "string", "enum", MEMBERS), "question", Map.of("type", "string"))))));

    /** 모으기의 답: 부분의 차례와 갈린 판단의 번호뿐이다. 글을 쓸 칸이 없어 승인·반려의 권유나 근거 없는 결론이 나올 수 없다 (AI-142 B) */
    static final Map<String, Object> ORDER_SCHEMA = Map.of("type", "object", "additionalProperties", false, "required", List.of("order", "conflicts"), "properties", Map.of(
            "order", Map.of("type", "array", "items", Map.of("type", "string", "enum", MEMBERS)), "conflicts", Map.of("type", "array", "items", Map.of("type", "integer"))));
    static final String NOT_ORDERED = "급한 차례 정하기 (정해 둔 차례로 보임)";

    private final AiRunStore store;
    private final AiRunLoop loop;
    private final AiRunExecutor executor;
    private final Map<String, AiDefinition> definitions;
    private final AiVersionService versions;
    /** 이 수량 이하면 재고가 적다고 본다. 고객 화면의 "남은 수량"과 같은 정책값 */
    private final java.util.function.IntSupplier lowStock;

    private final com.shop.ai.tool.AiToolGate gate;
    /** 규칙이 직접 읽는 도구 (STB-158) */
    private final Map<String, com.shop.ai.tool.AiTool> reads;

    AiMeeting(AiRunStore store, AiRunLoop loop, com.shop.ai.tool.AiToolGate gate, Map<String, com.shop.ai.tool.AiTool> reads, AiRunExecutor executor, Map<String, AiDefinition> definitions, AiVersionService versions, java.util.function.IntSupplier lowStock) {
        this.lowStock = lowStock;
        this.gate = gate;
        this.reads = reads;
        this.store = store;
        this.loop = loop;
        this.executor = executor;
        this.definitions = definitions;
        this.versions = versions;
    }

    private record Task(AiDefinition def, String question) {}

    private record Part(Task task, long runId, AiAnswer answer, Failure failure, boolean read, List<MeetingConflicts.Seen> seen, List<AiAnswer.Basis> basis, List<com.shop.ai.tool.AiToolGate.Outcome> stats) {
        Part(Task task, long runId, AiAnswer answer, Failure failure, boolean read) { this(task, runId, answer, failure, read, List.of(), List.of(), List.of()); }

        /** 결과를 냈는가 */
        boolean produced() { return answer != null && read; }
    }

    private record Outcome(End end, Failure failure, AiAnswer answer) {}

    void run(long runId, AiDefinition def, AiSubject.Admin me, String prompt, BooleanSupplier canceled) throws Exception { run(runId, def, me, prompt, null, canceled); }

    /** @param previous 앞 회차 답의 meeting, 처음이면 null */
    void run(long runId, AiDefinition def, AiSubject.Admin me, String prompt, JsonNode previous, BooleanSupplier canceled) throws Exception {
        AiRunAllowance allowance = new AiRunAllowance(def.caps());
        List<Long> children = new ArrayList<>();
        Outcome o;
        boolean interrupted = false;
        try {
            o = meet(runId, def, me, prompt, previous, canceled, allowance, children);
        } catch (AiRunLoop.StoppedException e) {
            o = new Outcome(End.CANCELED, null, null);
        } catch (InterruptedException e) {   // 앱을 끄는 중
            interrupted = true;
            o = new Outcome(End.FAILED, Failure.SERVER_STOPPED, null);
        } catch (Exception e) {
            StackTraceElement at = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
            log.error("운영 회의실 내부 오류: 실행 {} {} {}", runId, e.getClass().getName(), at);
            o = new Outcome(End.FAILED, e instanceof AiRejectedException ? Failure.TIMEOUT : Failure.INTERNAL, null);
        } finally {
            allowance.close();
        }
        interrupted |= Thread.interrupted();
        if (canceled.getAsBoolean()) o = new Outcome(End.CANCELED, null, null);
        store.finishParent(runId, children, me, o.end(), o.failure(), o.answer());
        if (interrupted) Thread.currentThread().interrupt();
    }

    private Outcome meet(long runId, AiDefinition def, AiSubject.Admin me, String asking, JsonNode previous, BooleanSupplier canceled, AiRunAllowance allowance, List<Long> children) throws Exception {
        long end = allowance.deadline(def.timing().total()), forReport = def.timing().total().toNanos() / 4;
        int most = def.childLimit(), reply = def.caps().requestOutputTokens();

        // 1. 나누기
        Numbered own = new Numbered(store.recorder(runId, reads));
        AiRunLoop.Result planned = loop.run(chief(def, PLAN_SCHEMA), allowance.share(2, new Keep(1 + CHILD_CALLS, REPORT_INPUT, 2L * reply)), me, PLAN + asking, canceled, own);
        if (planned.end() != End.SUCCEEDED) return new Outcome(planned.end(), planned.failure(), null);
        List<Task> tasks = tasks(planned.answer());
        if (tasks == null) return new Outcome(End.FAILED, Failure.BAD_REPLY, null);
        String refused = refused(now(asking), plan(planned.answer(), "decide"));
        if (tasks.isEmpty()) return new Outcome(End.SUCCEEDED, null, text(refused + "매출, 주문·재고 운영, 가격 결재, 매일 검증을 정리할 수 있습니다. 어느 부분을 볼지 알려 주세요.", List.of()));

        // 가격 변경 요청을 묻는데 어느 것인지 모르면 하나를 고르지 않고 되묻는다. 글을 찾지 않고, 총괄이 고른 범위와 조회한 건수로 정한다
        // 가격을 묻지 않은 회차도 앞에서 정한 요청을 잊지 않는다. 그때는 되묻지 않고, 전체를 물었으면 좁히지도 않는다
        boolean price = tasks.stream().anyMatch(t -> t.def().code().equals("PRICE_REVIEW"));
        String said = plan(planned.answer(), "scope"), scope = carried(said, now(asking), previous);
        boolean whole = !price && scope.equals(ALL);
        AiAnswer.Subject subject = subject(whole ? "UNKNOWN" : scope, asking, previous, store.named(now(asking)));
        // 앞에서 요청 있는 상품이 여럿 나왔고 정하지 않았으면, 가격 도우미를 부르지 않는 회차라도 아무 상품으로 옮겨 가지 않고 되묻는다
        if (!price && !subject.scope().equals(REQUEST) && (whole || !subject.scope().equals(UNCLEAR) || requested(previous).size() < 2)) subject = null;
        List<String> notices = new ArrayList<>();
        if (subject != null && subject.scope().equals(UNCLEAR)) {
            com.shop.ai.tool.AiToolGate.Outcome o = read(me, own, "price_requests", Map.of("approval", "PENDING", "limit", 20), end - forReport, canceled);
            if (o == null || o.rows().isEmpty()) subject = null;   // 볼 수 없거나 없음: 그 말은 부분의 답이 한다
            else if (o.totalCnt() > 1) return ask(refused + "결재를 기다리는 할인 요청이 ", o.rows(), o.totalCnt(), null);
            else subject = new AiAnswer.Subject(REQUEST, List.of(Objects.toString(o.rows().getFirst().get("requestNo"), "")), List.of());
        } else if (price && subject.scope().equals(REQUEST) && subject.requestNos().isEmpty()) {
            // 상품은 정해졌다. 그 상품을 기다리는 요청이 하나면 그것이고, 둘이면 어느 요청인지만 되묻는다
            Map<String, Map<String, Object>> found = new LinkedHashMap<>();
            boolean read = true;
            for (String no : subject.styleNos().stream().limit(MeetingFacts.PRODUCTS).toList()) {
                com.shop.ai.tool.AiToolGate.Outcome o = read(me, own, "price_requests", Map.of("approval", "PENDING", "styleNo", no, "limit", 20), end - forReport, canceled);
                if (o == null) read = false;
                else o.rows().forEach(r -> found.putIfAbsent(Objects.toString(r.get("requestNo"), ""), r));
            }
            if (found.size() > 1 && (scope.equals("ONE") || scope.equals("UNKNOWN"))) return ask(refused + "이 상품에 결재를 기다리는 할인 요청이 ", List.copyOf(found.values()), found.size(), subject);
            if (!found.isEmpty()) subject = new AiAnswer.Subject(REQUEST, List.copyOf(found.keySet()), subject.styleNos());
            else if (read) notices.add(String.join(", ", subject.styleNos()) + "에 결재를 기다리는 할인 요청이 없습니다.");
        }
        AiAnswer.Subject about = subject;
        // 정한 요청의 지금 상태를 먼저 읽는다. 그사이 결재됐거나 없는 번호면 그렇다고 말하고, 기다리는 다른 요청으로 바꾸지 않는다 (HX-41)
        List<MeetingConflicts.Seen> decided = new ArrayList<>();
        MeetingConflicts.Focus focus = MeetingConflicts.Focus.EVERYTHING;
        if (about != null && !whole && about.scope().equals(REQUEST)) {
            Set<String> styles = new LinkedHashSet<>();
            int open = 0, checked = 0;
            for (String no : about.requestNos().stream().limit(MOST_REQUESTS).toList()) {
                com.shop.ai.tool.AiToolGate.Outcome o = read(me, own, "price_request", Map.of("requestNo", no), end - forReport, canceled);
                if (o == null) continue;   // 볼 수 없거나 시간이 없음: 부분의 답이 말한다
                String notice = notice(no, o);
                if (notice != null) notices.add(notice);
                checked++;
                if (notice == null) open++;
                decided.add(MeetingConflicts.seen("가격 결재 도우미", o));
                o.rows().stream().map(r -> r.get("styleNo")).filter(Objects::nonNull).forEach(x -> styles.add(x.toString()));
            }
            // 볼 요청이 하나도 남지 않았으면 여기서 멈추고, 기다리는 요청의 목록을 다시 보인다. 고르는 것은 사람이다
            if (price && open == 0 && checked > 0 && checked == about.requestNos().size()) {
                com.shop.ai.tool.AiToolGate.Outcome left = read(me, own, "price_requests", Map.of("approval", "PENDING", "limit", 20), end - forReport, canceled);
                String told = refused + String.join(" ", notices);
                if (left != null && !left.rows().isEmpty()) return ask(told + " 결재를 기다리는 할인 요청이 ", left.rows(), left.totalCnt(), null);
                return new Outcome(End.SUCCEEDED, null, new AiAnswer(told + (left == null ? "" : " 결재를 기다리는 다른 요청은 없습니다."), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null,
                        new AiAnswer.Meeting(List.of(), List.of(), List.of(), List.of(), null, null, null, List.of(), null, null, List.of(), null)));
            }
            // 정한 요청에 상품이 여럿이어도, 정한 상품이 그 안에 있으면 그 상품만 본다
            if (about.styleNos().stream().anyMatch(styles::contains)) styles.retainAll(about.styleNos());
            else styles.addAll(about.styleNos());
            focus = new MeetingConflicts.Focus(about.requestNos(), styles);
        }
        MeetingConflicts.Focus focused = focus;
        String prompt = about == null || whole || !about.scope().equals(REQUEST) ? asking : asking + "\n[대상] " + String.join(", ", java.util.stream.Stream.concat(about.requestNos().stream(), about.styleNos().stream()).toList());

        // 2. 자식: 볼 수 없거나 쓸 수 없는 부분은 까닭만 자식 행으로 남기고 모델을 부르지 않는다
        List<String> missing = new ArrayList<>();
        List<Part> parts = new ArrayList<>();
        Boolean alive = store.openChildren(() -> {
            if (!store.alive(me)) return false;
            int sn = 0;
            for (Task t : tasks) {
                Long version = versions.usable(t.def());
                Skip skip = t.def().startPermissions().stream().noneMatch(p -> store.permitted(me, p)) ? Skip.NOT_PERMITTED
                        : version == null || !t.def().model().equals(def.model()) || !t.def().vendor().equals(def.vendor()) ? Skip.NOT_AVAILABLE : null;
                // 몫은 시작할 수 있는 부분만 쓴다: 앞의 볼 수 없는 부분 때문에 볼 수 있는 부분이 빠지지 않게
                if (skip == null && parts.size() >= most) missing.add(t.def().name() + " (한 번에 " + most + "부분까지)");
                else if (skip == null) parts.add(new Part(t, store.insertChild(runId, ++sn, version, ASSIGNED.get(t.def().code()), null), null, null, false));
                else {
                    missing.add(t.def().name() + skip.told);
                    store.insertSkipped(runId, ++sn, versions.registered(t.def()), skip.name());
                }
            }
            return true;
        });
        if (!alive) return new Outcome(End.FAILED, Failure.SUBJECT_REVOKED, null);
        parts.forEach(p -> children.add(p.runId()));
        if (parts.isEmpty()) return new Outcome(End.FAILED, Failure.INTERNAL, null);   // 까닭은 부분마다 자식 행에 있다

        List<Callable<Part>> work = parts.stream().map(p -> (Callable<Part>) () -> answer(p, allowance.share(CHILD_CALLS, new Keep(1, REPORT_INPUT, reply)), me, prompt, focused, canceled)).toList();
        List<AiRunExecutor.Branch<Part>> done = executor.fork(work, Duration.ofNanos(Math.max(1_000_000, end - forReport - System.nanoTime())));
        for (int i = 0; i < done.size(); i++) {
            Part p = parts.get(i);
            if (done.get(i).ok()) parts.set(i, done.get(i).value());
            else {
                store.endChild(p.runId(), End.FAILED, Failure.TIMEOUT, null);
                parts.set(i, new Part(p.task(), p.runId(), null, Failure.TIMEOUT, false));
            }
        }
        if (canceled.getAsBoolean()) return new Outcome(End.CANCELED, null, null);
        if (parts.stream().anyMatch(p -> p.failure() == Failure.SUBJECT_REVOKED)) return new Outcome(End.FAILED, Failure.SUBJECT_REVOKED, null);
        for (Part p : parts) if (!p.produced()) missing.add(p.task().def().name() + (p.answer() != null ? " (조회한 자료 없음)" + (p.answer().execution() == null || p.answer().execution().missed().isEmpty() ? "" : ": " + String.join(", ", p.answer().execution().missed())) : p.failure() == Failure.TIMEOUT ? " (시간 초과)" : " (답을 만들지 못함)"));
        List<Part> good = parts.stream().filter(Part::produced).toList();
        if (good.isEmpty()) return new Outcome(End.FAILED, most(parts), null);

        // 3. 모으기: 총괄은 차례만 고른다. 고를 것이 없으면 부르지 않는다
        List<MeetingConflicts.Seen> seen = new ArrayList<>(good.stream().flatMap(p -> p.seen().stream()).map(focused::narrow).filter(Objects::nonNull).toList());
        if (price) seen.addAll(decided);
        List<AiAnswer.Basis> basis = new ArrayList<>(good.stream().flatMap(p -> p.basis().stream()).toList());
        List<String> skipped = new ArrayList<>();
        // 정한 상품의 재고는 요청이나 순위에 없는 상품이어도 다 읽는다: 도우미가 일부만 읽었으면 결론에서 그 상품이 빠진다 (12번이 찾음)
        Set<String> toCheck = new LinkedHashSet<>();
        if (focused.styleNos() != null && good.stream().anyMatch(p -> p.task().def().code().equals("OPERATIONS_ASSISTANT"))) focused.styleNos().stream().limit(MeetingFacts.PRODUCTS).forEach(toCheck::add);
        // 상품을 정하지 않았고 가격도 재고도 맡기지 않은 물음(매출이 어땠는지)에는 순위의 상품마다 재고를 찾아 견주지 않는다: 묻지 않은 상품이 결론이 된다 (13번이 찾음)
        boolean byProduct = about != null || good.stream().map(p -> p.task().def().code()).anyMatch(c -> c.equals("PRICE_REVIEW") || c.equals("OPERATIONS_ASSISTANT"));
        AiAnswer.SystemCheck check = readMore(me, own, byProduct, toCheck, seen, basis, skipped, good.stream().anyMatch(p -> p.task().def().code().equals("DAILY_CHECK_EXPLAINER")), end - forReport / 2, canceled);
        List<String> notCompared = new ArrayList<>(MeetingConflicts.notCompared(seen));
        notCompared.addAll(skipped);
        // 할인 요청의 상품은 갈린 판단이 없어도 싣는다: 다음 회차가 그것을 이어받는다
        AiAnswer.AskedPeriod asked = asked(asking, good, missing);
        Map<String, Goods> goods = store.goods(toCheck);
        Function<String, Goods> named = no -> goods.getOrDefault(no, Goods.UNKNOWN);
        List<AiAnswer.Conflict> conflicts = MeetingConflicts.find(seen, lowStock.getAsInt(), named).stream().filter(c -> focused.has(c.styleNo())).toList();
        List<AiAnswer.ProductFacts> products = MeetingFacts.of(focused.styleNos() != null ? focused.styleNos() : java.util.stream.Stream.concat(MeetingConflicts.requested(seen).stream(), conflicts.stream().map(AiAnswer.Conflict::styleNo)).toList(), seen, lowStock.getAsInt(), named, previous, asked != null && Boolean.TRUE.equals(asked.matched()) ? asked.label() : null, about == null ? List.of() : about.requestNos(), today(asking), good.stream().map(p -> p.task().def().code()).collect(java.util.stream.Collectors.toSet())).stream().map(p -> notices.isEmpty() ? p : p.noticed(String.join(" ", notices), MeetingFacts.DECIDE)).sorted(java.util.Comparator.comparing(p -> p.discounts() == null || p.discounts().isEmpty())).toList();   // 할인 요청이 있는 상품을 앞에
        // 이어진 회차가 가격을 다시 묻고 판매는 묻지 않았으면, 요청한 할인율과 한도의 금액을 견준 글을 서버가 쓴다
        Set<String> called = good.stream().map(p -> p.task().def().code()).collect(java.util.stream.Collectors.toSet());
        String compareText = previous == null || products.size() != 1 || !called.contains("PRICE_REVIEW") || called.contains("SALES_ANALYST") ? null : compare(me, own, products.getFirst(), end - forReport / 2, canceled);
        if (!refused.isEmpty()) {   // 처리해 달라는 부탁에는 하지 않았다는 말이 먼저다 (완료말-1 A의 범위)
            notices.addFirst(refused.strip());
            products = products.stream().map(p -> p.noticed(refused.strip(), MeetingFacts.DECIDE)).toList();
            if (compareText != null) compareText = refused + compareText;
        }
        AiAnswer.Meeting found = new AiAnswer.Meeting(conflicts, List.copyOf(notCompared), basis.stream().distinct().toList(), List.of(), asked, check, MeetingConflicts.compared(seen), MeetingConflicts.rankings(seen), about, null, products, compareText);
        good.forEach(p -> p.answer().missingParts().forEach(m -> missing.add(p.task().def().name() + ": " + m)));
        Order order = Order.NONE;
        if (good.size() > 1 || found.conflicts().size() > 1) {
            List<Map<String, Object>> numbered = new ArrayList<>();
            for (int i = 0; i < found.conflicts().size(); i++) numbered.add(Map.of("no", i, "conflict", found.conflicts().get(i)));
            String given = REPORT + prompt + "\n[부분별 답]\n" + AiRunStore.JSON.writeValueAsString(Map.of("parts", good.stream().map(AiMeeting::told).toList(), "conflicts", numbered));
            AiRunLoop.Result r = loop.run(chief(def, ORDER_SCHEMA), allowance, me, given, canceled, own);
            if (r.end() == End.CANCELED || r.failure() == Failure.SUBJECT_REVOKED || r.failure() == Failure.SERVER_STOPPED) return new Outcome(r.end(), r.failure(), null);
            order = r.end() != End.SUCCEEDED ? null : order(r.answer());
            if (order == null) {
                missing.add(NOT_ORDERED);
                order = Order.NONE;
            }
        }
        return new Outcome(missing.isEmpty() ? End.SUCCEEDED : End.PARTIALLY_SUCCEEDED, null, report(good, order, missing, found, notices));
    }

    private static final String SERVER = "교차 분석";
    /** 규칙이 직접 읽는 상품과 요청의 한도: 순위 10개와 결재 대기 요청 20건의 첫 상품을 다 읽고도 남는 수 */
    private static final int MOST_STYLES = 40, MOST_REQUESTS = 10;

    /**
     * 부분들이 읽지 않은 것을 서버가 직접 읽어 견줄 줄을 채운다: 결재를 기다리는 요청마다의 상품과 할인 한도(HX-22), 요청과 순위에 나온 품번의 재고 모두(HX-17), 오늘의 검사.
     * 도우미와 같은 관문을 지나므로 묻는 관리자의 권한과 담당 창고만큼만 읽고, 읽은 것은 이 실행의 도구 호출로 남는다. 읽지 못하면 견주지 못했다고 적힌다.
     */
    private AiAnswer.SystemCheck readMore(AiSubject.Admin me, Numbered own, boolean byProduct, Set<String> toCheck, List<MeetingConflicts.Seen> seen, List<AiAnswer.Basis> basis, List<String> skipped, boolean daily, long until, BooleanSupplier canceled) throws InterruptedException {
        for (String no : MeetingConflicts.waiting(seen).stream().limit(MOST_REQUESTS).toList()) {
            if (seen.stream().anyMatch(s -> no.equals(s.head().get("requestNo")))) continue;
            com.shop.ai.tool.AiToolGate.Outcome o = read(me, own, "price_request", Map.of("requestNo", no), until, canceled);
            if (o == null) continue;
            seen.add(MeetingConflicts.seen("가격 결재 도우미", o));
        }
        int stocks = 0;
        com.shop.ai.tool.AiToolGate.Outcome last = null;
        boolean whole = true;
        if (byProduct) toCheck.addAll(MeetingConflicts.toCheck(seen));
        for (String no : toCheck) {
            if (stocks == MOST_STYLES || last != null && last.denial() == com.shop.ai.tool.AiToolGate.Denial.PERMISSION) break;
            if (seen.stream().anyMatch(s -> s.tool().equals("stock_search") && s.complete() && s.rows().stream().anyMatch(r -> no.equals(r.get("styleNo"))))) continue;
            com.shop.ai.tool.AiToolGate.Outcome o = readAny(me, own, "stock_search", Map.of("styleNo", no), until, canceled);
            if (o == null) break;
            last = o;
            stocks++;
            if (o.ok()) seen.add(MeetingConflicts.seen("운영 도우미", o));
            whole &= o.ok() && !o.truncated();
        }
        if (last != null && last.denial() == com.shop.ai.tool.AiToolGate.Denial.PERMISSION) skipped.add("재고를 볼 권한이 없어 재고와는 견주지 못했습니다.");
        else if (last != null && last.ok()) basis.add(new AiAnswer.Basis(SERVER, "재고 (상품 " + stocks + "개를 모두 읽음)", null, last.warehouses() != null && last.warehouses().all() ? "모든 창고" : "담당 창고", last.asOf().toString(), whole));
        if (!daily) return null;
        com.shop.ai.tool.AiToolGate.Outcome o = read(me, own, "batch_runs", Map.of("checksOnly", "Y", "days", 1, "limit", 20), until, canceled);
        return o == null ? null : check(o);
    }

    /** 작업마다 오늘의 마지막 실행을 센다. 줄은 최근 것부터다 */
    static AiAnswer.SystemCheck check(com.shop.ai.tool.AiToolGate.Outcome o) {
        Set<String> jobs = AiCatalog.checkJobs();
        Map<String, Map<String, Object>> last = new LinkedHashMap<>();
        for (Map<String, Object> r : o.rows()) if (jobs.contains(Objects.toString(r.get("jobCd"), ""))) last.putIfAbsent(r.get("jobCd").toString(), r);
        List<Map<String, Object>> done = last.values().stream().filter(r -> r.get("violatedCnt") != null && "성공".equals(r.get("status"))).toList();
        long violated = done.stream().mapToLong(r -> ((Number) r.get("violatedCnt")).longValue()).sum(), unverified = done.stream().filter(r -> r.get("unverifiedCnt") != null).mapToLong(r -> ((Number) r.get("unverifiedCnt")).longValue()).sum();
        return new AiAnswer.SystemCheck(done.size() == jobs.size() && unverified == 0, jobs.size(), done.size(), violated, unverified, o.asOf().toString());
    }

    /** 어느 요청을 볼지 되묻고 끝낸다. 도우미를 부르지 않는다 @param about 이미 정해진 상품. 다음 회차가 이어받는다 */
    private Outcome ask(String what, List<Map<String, Object>> rows, long total, AiAnswer.Subject about) {
        Map<String, Goods> names = store.goods(rows.stream().map(r -> r.get("styleNo")).filter(Objects::nonNull).map(Object::toString).collect(java.util.stream.Collectors.toSet()));
        List<AiAnswer.Waiting> waiting = rows.stream().map(r -> new AiAnswer.Waiting(Objects.toString(r.get("requestNo"), ""), Objects.toString(r.get("styleNo"), ""), names.getOrDefault(Objects.toString(r.get("styleNo"), ""), Goods.UNKNOWN).name(), r.get("styleCnt") instanceof Number n ? n.longValue() : null,
                r.get("maxDiscountRt") instanceof Number n ? new java.math.BigDecimal(n.toString()) : null, Objects.toString(r.get("requestedAt"), null))).toList();
        return new Outcome(End.SUCCEEDED, null, new AiAnswer(what + total + "건 있습니다. 어느 요청을 볼까요?", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null,
                new AiAnswer.Meeting(List.of(), List.of(), List.of(), List.of(), null, null, null, List.of(), about, new AiAnswer.Ask("어느 요청을 볼까요?", total, waiting), List.of(), null)));
    }

    /** 정한 요청이 결재를 기다리지 않으면 그 말, 기다리면 null */
    static String notice(String no, com.shop.ai.tool.AiToolGate.Outcome o) {
        if (o.summary().get("requestNo") == null) return "고르신 요청 " + no + "번을 찾지 못했습니다. 없는 번호이거나 담당 범위 밖의 요청입니다.";
        Object status = Boolean.TRUE.equals(o.summary().get("withdrawn")) || "예".equals(o.summary().get("withdrawn")) ? "철회" : o.summary().get("approvalStatus");
        return MeetingConflicts.PENDING.equals(status) ? null : "고르신 요청 " + no + "번은 결재를 기다리지 않습니다. 지금 상태는 '" + status + "'입니다.";
    }

    private static final java.util.regex.Pattern DO_IT = java.util.regex.Pattern.compile("(승인|반려|결재|허가|거절|철회)(?:을|를)? ?(?:좀 ?|바로 ?|지금 ?)?(?:처리 ?)?(?:(?:해|하여) ?(?:줘|주|라|둬|버려|놔|놓|두|[.!~]*$)|(?:하|시켜) ?(?:자|시죠|십시오|세요|줘|주|라)|부탁|바랍니다|바라|요청(?:합니다|해요|드))|(?i:\\b(?:approve|reject|decline) (?:it|this|that|the)\\b)");

    /** 승인이나 반려를 해 달라는 부탁이면 하지 않았다는 말, 아니면 빈 글. "승인해도 될까요"는 부탁이 아니다 */
    static String refused(String now) { return refused(now, ""); }

    /** @param decide 총괄이 고른 부탁의 갈래 (APPROVE, REJECT). 글에서 찾지 못한 말투의 부탁도 놓치지 않는다. 없거나 모르는 값이면 글만 본다 */
    static String refused(String now, String decide) {
        java.util.regex.Matcher m = DO_IT.matcher(now);
        if (!m.find()) return decide.equals("APPROVE") ? notDone("승인") : decide.equals("REJECT") ? notDone("반려") : "";
        return notDone(m.group(1) == null || m.group(1).equals("허가") ? "승인" : m.group(1).equals("거절") ? "반려" : m.group(1));
    }

    private static String notDone(String what) { return com.shop.ai.answer.Ko.topic(what) + " 하지 않았습니다. 결정은 가격 결재 화면에서 관리자가 합니다. "; }

    /** 앞 회차를 뺀 이번 질문의 글 */
    static String now(String asking) {
        java.util.regex.Matcher m = ASKED_AT.matcher(asking);
        int from = 0;
        while (m.find()) from = m.end();
        return asking.substring(from);
    }

    /** 질문을 받은 날. 앞 회차의 날이 아니라 마지막에 적힌 것 */
    static java.time.LocalDate today(String asking) { return ASKED_AT.matcher(asking).results().reduce((a, b) -> b).map(m -> java.time.LocalDate.parse(m.group(1))).orElse(null); }

    private String compare(AiSubject.Admin me, Numbered own, AiAnswer.ProductFacts p, long until, BooleanSupplier canceled) throws InterruptedException {
        AiAnswer.Discount d = p.discounts() == null || p.discounts().isEmpty() ? null : p.discounts().getFirst();
        if (d == null || d.maxDiscountRt() == null || d.limitRt() == null || d.maxDiscountRt().compareTo(d.limitRt()) <= 0) return null;
        MeetingFacts.SellOut asked = sellOut(me, own, p.styleNo(), d.maxDiscountRt(), until, canceled), limit = asked == null ? null : sellOut(me, own, p.styleNo(), d.limitRt(), until, canceled);
        return limit == null || limit.qty() != asked.qty() ? null : MeetingFacts.compare(d.maxDiscountRt(), asked.amt(), d.limitRt(), limit.amt(), asked.qty(), p.unit());   // 두 번 읽는 사이에 재고가 바뀌었으면 견주지 않는다
    }

    /** 정가에서 이만큼 할인해 주문 가능 재고가 모두 팔린 금액. 지금 정가로 팔지 않거나, 정수가 아니거나, 볼 수 없으면 null */
    private MeetingFacts.SellOut sellOut(AiSubject.Admin me, Numbered own, String styleNo, java.math.BigDecimal rate, long until, BooleanSupplier canceled) throws InterruptedException {
        if (rate.stripTrailingZeros().scale() > 0) return null;
        com.shop.ai.tool.AiToolGate.Outcome o = read(me, own, "simulate_product", Map.of("styleNo", styleNo, "discountRt", rate.intValue(), "qtyChangeRt", 0), until, canceled);
        return o == null ? null : MeetingFacts.sellOut(o);
    }

    private com.shop.ai.tool.AiToolGate.Outcome read(AiSubject.Admin me, Numbered own, String tool, Map<String, Object> args, long until, BooleanSupplier canceled) throws InterruptedException {
        com.shop.ai.tool.AiToolGate.Outcome o = readAny(me, own, tool, args, until, canceled);
        return o != null && o.ok() ? o : null;
    }

    /** 시간이 없거나 취소했으면 부르지 않고 null */
    private com.shop.ai.tool.AiToolGate.Outcome readAny(AiSubject.Admin me, Numbered own, String tool, Map<String, Object> args, long until, BooleanSupplier canceled) throws InterruptedException {
        if (canceled.getAsBoolean() || System.nanoTime() > until) return null;
        int seq = own.read(tool);
        com.shop.ai.tool.AiToolGate.Outcome o = gate.call(me, reads, tool, args);
        own.readEnded(seq, o);
        if (o.denial() == com.shop.ai.tool.AiToolGate.Denial.SUBJECT) throw new AiRunLoop.StoppedException();
        return o;
    }

    private static final java.util.regex.Pattern ASKED_AT = java.util.regex.Pattern.compile("\\[지금 ([0-9]{4}-[0-9]{2}-[0-9]{2}) [^\\]]*]\\n");

    /** 질문의 기간과 집계한 기간을 견준다. 다르면 확인하지 못한 부분에 적어, 물은 것을 다 답한 것처럼 보이지 않게 한다 (HX-18) */
    private static AiAnswer.AskedPeriod asked(String prompt, List<Part> good, List<String> missing) {
        java.util.regex.Matcher m = ASKED_AT.matcher(prompt);
        int from = -1;
        String day = null;
        while (m.find()) {
            day = m.group(1);
            from = m.end();
        }
        if (day == null) return null;
        java.time.LocalDate today = java.time.LocalDate.parse(day);
        com.shop.ai.answer.Periods.Asked a = com.shop.ai.answer.Periods.asked(prompt.substring(from), today);
        if (a == null) return null;
        Boolean matched = null;
        for (Part p : good) {
            Map<String, Boolean> tools = new LinkedHashMap<>();
            Map<String, String> read = new LinkedHashMap<>();
            for (com.shop.ai.tool.AiToolGate.Outcome o : p.stats()) {
                java.time.LocalDate[] r = com.shop.ai.answer.Periods.read(o);
                if (r == null) continue;
                tools.merge(o.tool(), a.same(r[0], r[1], today), Boolean::logicalOr);
                read.merge(o.tool(), r[0] + " ~ " + r[1], (x, y) -> x.contains(y) ? x : x + ", " + y);
            }
            for (Map.Entry<String, Boolean> e : tools.entrySet()) {
                matched = (matched == null || matched) && e.getValue();
                if (!e.getValue()) missing.add(p.task().def().name() + ": 물은 기간은 " + a.label() + "(" + a.from() + " ~ " + a.to() + ")인데 " + AiCatalog.TOOL_NAMES.getOrDefault(e.getKey(), e.getKey()) + "는 " + read.get(e.getKey()) + "을 조회함");
            }
        }
        return new AiAnswer.AskedPeriod(a.label(), a.from().toString(), a.to().toString(), matched);
    }

    /** 총괄이 고른 차례 */
    record Order(List<String> agents, List<Integer> conflicts) {
        static final Order NONE = new Order(List.of(), List.of());
    }

    /** 정해 둔 모양이 아니면(글이 든 칸이 하나라도 있으면) null. 모르는 이름과 번호는 쓰는 쪽에서 버린다 */
    static Order order(String raw) {
        JsonNode a;
        try {
            a = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!a.isObject() || !a.path("order").isArray() || a.has("conflicts") && !a.path("conflicts").isArray() || a.properties().stream().anyMatch(e -> !Set.of("order", "conflicts").contains(e.getKey()))) return null;
        List<String> agents = new ArrayList<>();
        List<Integer> nos = new ArrayList<>();
        for (JsonNode x : a.path("order")) {
            if (!x.isString()) return null;
            agents.add(x.asString());
        }
        for (JsonNode x : a.path("conflicts")) {
            if (!x.isInt()) return null;
            nos.add(x.asInt());
        }
        return new Order(agents, nos);
    }

    /** 고른 것을 앞에, 고르지 않은 것은 지금 차례대로 뒤에. 하나도 사라지지 않고 두 번 나오지 않는다 */
    static <T> List<T> arrange(List<T> all, List<T> first) {
        LinkedHashSet<T> out = new LinkedHashSet<>(first);
        out.retainAll(all);
        out.addAll(all);
        return List.copyOf(out);
    }

    private static AiRunLoop.Agent chief(AiDefinition def, Map<String, Object> schema) {
        return new AiRunLoop.Agent(def.code(), def.model(), def.instruction(), List.of(), def.timing(), def.options(), schema, def.units());
    }

    private Part answer(Part p, AiRunAllowance share, AiSubject.Admin me, String prompt, MeetingConflicts.Focus focus, BooleanSupplier canceled) {
        AiDefinition d = p.task().def();
        AiRunLoop.Result r = loop.run(d.agent(), share, me, prompt + "\n[맡은 부분] " + p.task().question() + "\n맡은 부분만 답한다. 자료는 한 번에 모두 조회한다.", canceled, store.recorder(p.runId(), d));
        // 총괄이 쓴 질문의 숫자는 근거가 아니다. 원래 질문과 도구 결과에 있는 숫자만 통과한다
        AiAnswer a = store.finishChild(p.runId(), d, me, prompt, r, focus);
        List<MeetingConflicts.Seen> seen = new ArrayList<>();
        if (a != null) r.evidence().values().stream().filter(com.shop.ai.tool.AiToolGate.Outcome::ok).forEach(o -> seen.add(MeetingConflicts.seen(d.name(), o)));   // 모델이 표에 고른 줄이 아니라 조회한 줄 모두 (HX-11)
        return new Part(p.task(), p.runId(), a, a != null ? null : r.end() == End.SUCCEEDED ? Failure.BAD_REPLY : r.failure(), !r.evidence().isEmpty(), seen,
                r.evidence().values().stream().filter(com.shop.ai.tool.AiToolGate.Outcome::ok).map(o -> basis(d.name(), o)).toList(),
                r.evidence().values().stream().filter(o -> com.shop.ai.answer.Periods.read(o) != null).toList());
    }

    /** 부분마다 무엇을 기준으로 읽었는지. 기간이나 담당 범위가 다른 숫자를 나란히 견주지 않게 보인다 */
    private static AiAnswer.Basis basis(String agent, com.shop.ai.tool.AiToolGate.Outcome o) {
        Object from = o.conditions().get("from"), to = o.conditions().get("to");
        String scope = o.warehouses() != null ? o.warehouses().all() ? "모든 창고" : "담당 창고" : o.brands() != null ? o.brands().all() ? "모든 브랜드" : "담당 브랜드" : null;
        return new AiAnswer.Basis(agent, AiCatalog.TOOL_NAMES.getOrDefault(o.tool(), o.tool()), from == null || to == null ? null : from + " ~ " + to, scope, o.asOf() == null ? null : o.asOf().toString(), !o.truncated());
    }

    /** 가장 많은 실패 사유, 같은 수면 앞 순번의 것. 자료 없이 답만 한 자식은 쓸 답을 만들지 못한 것으로 센다 */
    private static Failure most(List<Part> parts) {
        Map<Failure, Integer> n = new LinkedHashMap<>();
        for (Part p : parts) n.merge(p.failure() == null ? Failure.BAD_REPLY : p.failure(), 1, Integer::sum);
        return n.entrySet().stream().reduce((a, b) -> b.getValue() > a.getValue() ? b : a).orElseThrow().getKey();
    }

    static final String REQUEST = "REQUEST", ALL = "ALL", UNCLEAR = "UNCLEAR";
    private static final java.util.regex.Pattern REQUEST_NO = java.util.regex.Pattern.compile("PCR-[0-9]{8}-[0-9]{3,}"), STYLE_NO = java.util.regex.Pattern.compile("(?<![A-Z0-9])(?=[A-Z]*[0-9])(?:" + com.shop.ai.search.SearchState.STYLE_NO.pattern().replaceAll("[\\^$]", "") + ")(?![A-Z0-9])");

    /** 총괄이 고른 값 하나. 범위(scope)가 없으면 빈 글: 정해진 것이 있으면 그것, 없으면 전체로 보고 되묻지 않는다 */
    private static String plan(String raw, String key) {
        try {
            return AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).path(key).asString("");
        } catch (JacksonException e) {
            return "";
        }
    }

    /** 앞 회차가 다룬 상품 가운데 할인 요청이 있던 것 → 그 요청들 */
    static Map<String, List<String>> requested(JsonNode previous) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (previous != null) for (JsonNode p : previous.path("products")) for (JsonNode d : p.path("discounts"))
            out.computeIfAbsent(p.path("styleNo").asString(""), k -> new ArrayList<>()).add(d.path("requestNo").asString(""));
        out.values().forEach(l -> { Set<String> once = new LinkedHashSet<>(l); l.clear(); l.addAll(once); });
        return out;
    }

    private static final java.util.regex.Pattern WHOLE = java.util.regex.Pattern.compile("전체|모두|전부|모든|나머지|각각|다른 ?(?:상품|요청|건|것)|(?i:\\b(?:all|every|others?)\\b)");

    /** 이어 묻는 회차에서 정한 상품이 있으면, 총괄이 전체라고 골라도 사람이 전체라고 말했을 때만 넓힌다. 되물었는데 고르지 않은 회차도 같다 (HX-44). 다른 회차로 넘어가며 상품이 바뀌지 않게 */
    static String carried(String scope, String now, JsonNode previous) {
        boolean on = previous != null && (previous.path("ask").isObject() || REQUEST.equals(previous.path("subject").path("scope").asString("")) || !requested(previous).isEmpty());
        return on && scope.equals(ALL) && !WHOLE.matcher(now).find() ? "UNKNOWN" : scope;
    }

    /** @param named 질문에 이름을 그대로 적은 상품. 사람이 번호나 이름을 적었으면 그것, 전체라고 했으면 전체, 아니면 화면의 요청이나 상품, 앞 회차에서 정한 것이나 다룬 하나뿐인 상품 차례로 보고, 그것도 없으면 모르는 것이다 */
    static AiAnswer.Subject subject(String scope, String asking, JsonNode previous, List<String> named) {
        java.util.regex.Matcher m = ASKED_AT.matcher(asking);
        int from = 0;
        String screen = "";
        while (m.find()) {
            from = m.end();
            screen = m.group();   // 목록에서 고른 요청은 화면의 대상 번호로 온다
        }
        String now = asking.substring(from);
        List<String> requests = REQUEST_NO.matcher(now).results().map(java.util.regex.MatchResult::group).distinct().toList(), styles = STYLE_NO.matcher(now).results().map(java.util.regex.MatchResult::group).distinct().toList();
        if (!requests.isEmpty() || !styles.isEmpty()) return new AiAnswer.Subject(REQUEST, requests, styles);
        if (!named.isEmpty()) return new AiAnswer.Subject(REQUEST, List.of(), named);   // 이름으로 부른 상품 (HX-42)
        if (scope.equals("ALL")) return new AiAnswer.Subject(ALL, List.of(), List.of());
        JsonNode saved = previous == null ? null : previous.path("subject");
        AiAnswer.Subject was = saved == null || !saved.path("scope").isString() ? null : AiRunStore.JSON.treeToValue(saved, AiAnswer.Subject.class);
        boolean decided = was != null && was.scope().equals(REQUEST);
        List<String> covered = new ArrayList<>();
        if (previous != null) for (JsonNode p : previous.path("products")) covered.add(p.path("styleNo").asString(""));
        Map<String, List<String>> asked = requested(previous);

        List<String> chosen = REQUEST_NO.matcher(screen).results().map(java.util.regex.MatchResult::group).distinct().toList(), shown = STYLE_NO.matcher(screen).results().map(java.util.regex.MatchResult::group).distinct().toList();
        if (!chosen.isEmpty()) return new AiAnswer.Subject(REQUEST, chosen, decided && previous.path("ask").isObject() ? was.styleNos() : List.of());   // 한 상품의 요청들 가운데서 골랐으면 그 상품도 정해진 것이다
        if (!shown.isEmpty()) return new AiAnswer.Subject(REQUEST, decided && (was.styleNos().containsAll(shown) || covered.containsAll(shown)) ? was.requestNos() : List.of(), shown);
        if (decided) return was;
        // 앞 회차의 상품 가운데 할인 요청이 있는 것이 하나면 그것을 두고 이어 묻는 것이다. 이번에 어느 도우미를 부르는지와 상관없다
        if (asked.size() == 1) {
            Map.Entry<String, List<String>> one = asked.entrySet().iterator().next();
            return new AiAnswer.Subject(REQUEST, one.getValue().size() == 1 ? one.getValue() : List.of(), List.of(one.getKey()));
        }
        if (asked.size() > 1 && !scope.equals("")) return new AiAnswer.Subject(UNCLEAR, List.of(), List.of());
        if (covered.size() == 1 && !scope.equals("")) return new AiAnswer.Subject(REQUEST, List.of(), covered);
        if (scope.equals("") || was != null && was.scope().equals(ALL) && !scope.equals("ONE")) return new AiAnswer.Subject(ALL, List.of(), List.of());
        return new AiAnswer.Subject(UNCLEAR, List.of(), List.of());
    }

    /** 읽을 수 없으면 null. 모르는 이름, 두 번 적은 이름, 빈 질문은 버린다 */
    private List<Task> tasks(String raw) {
        JsonNode parts;
        try {
            parts = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).path("parts");
        } catch (JacksonException e) {
            return null;
        }
        if (!parts.isArray()) return null;
        List<Task> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode p : parts) {
            String code = p.path("agent").asString(""), q = p.path("question").asString("").strip();
            if (!MEMBERS.contains(code) || q.isEmpty() || definitions.get(code) == null || !seen.add(code)) continue;
            out.add(new Task(definitions.get(code), q.length() > QUESTION ? q.substring(0, QUESTION) : q));
        }
        return out;
    }

    private static Map<String, Object> told(Part p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("agent", p.task().def().code());
        m.put("name", p.task().def().name());
        m.put("text", p.answer().text());
        m.put("checkPoints", p.answer().checkPoints());
        return m;
    }

    private static AiAnswer text(String t, List<String> missing) { return new AiAnswer(t, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.copyOf(missing)); }

    /** 모두 서버가 쓴다. 부분마다의 글은 자식 행의 것을 화면이 meeting.order의 차례로 그대로 보인다 */
    /** 상품의 결론이 없는 회의에서만: 도우미마다의 핵심 한 줄, 고른 차례대로 셋까지 (HX-49) */
    private static List<AiAnswer.KeyLine> keyLines(List<Part> parts, AiAnswer.Meeting found) {
        if (!found.conflicts().isEmpty() || !found.products().isEmpty()) return List.of();
        return parts.stream().flatMap(p -> p.task().def().code().equals("DAILY_CHECK_EXPLAINER") && found.systemCheck() != null
                ? java.util.stream.Stream.of(new AiAnswer.KeyLine(p.task().def().code(), com.shop.ai.answer.MeetingWords.key(found.systemCheck())))
                : p.answer().meeting() == null ? java.util.stream.Stream.empty() : p.answer().meeting().keyLines().stream()).limit(3).toList();
    }

    private static AiAnswer report(List<Part> good, Order order, List<String> missing, AiAnswer.Meeting found, List<String> notices) {
        List<Part> parts = arrange(good.stream().map(p -> p.task().def().code()).toList(), order.agents).stream().map(c -> good.stream().filter(p -> p.task().def().code().equals(c)).findFirst().orElseThrow()).toList();
        List<Integer> nos = java.util.stream.IntStream.range(0, found.conflicts().size()).boxed().toList();
        AiAnswer.Meeting meeting = new AiAnswer.Meeting(arrange(nos, order.conflicts).stream().map(found.conflicts()::get).toList(), found.notCompared(), found.basis(), parts.stream().map(p -> p.task().def().code()).toList(), found.asked(), found.systemCheck(), found.compared(), found.rankings(), found.subject(), null, found.products(), found.compareText()).withKeyLines(keyLines(parts, found));
        String text = (notices.isEmpty() ? "" : String.join(" ", notices) + "\n") + String.join(", ", parts.stream().map(p -> p.task().def().name()).toList()) + "의 답을 모았습니다. "
                + (!Boolean.TRUE.equals(meeting.compared()) ? missing.isEmpty() ? "이번 답에는 상품끼리 견준 결과가 없습니다." : "교차 분석은 마치지 못했습니다. 견줄 자료가 부족합니다." : meeting.conflicts().isEmpty() ? "같은 품번이 나온 부분에서는 갈린 판단을 찾지 못했습니다." : "판단이 갈린 상품이 " + meeting.conflicts().stream().map(AiAnswer.Conflict::styleNo).distinct().count() + "개 있습니다.")
                + (missing.isEmpty() ? "" : "\n확인하지 못한 부분: " + String.join(", ", missing.stream().distinct().toList()) + ". 문제가 없다는 뜻이 아닙니다.") + "\n" + com.shop.ai.answer.AiPhrases.HUMAN;
        List<Table> tables = parts.stream().flatMap(p -> p.answer().tables().stream().map(t -> new Table(p.task().def().name() + ": " + t.title(), t.columns(), t.rows(), t.rowPaths(), t.note()))).toList();
        return new AiAnswer(text, tables, parts.stream().flatMap(p -> p.answer().links().stream()).distinct().toList(), parts.stream().flatMap(p -> p.answer().checkPoints().stream().map(c -> p.task().def().name() + ": " + c)).toList(), List.of(), List.of(),
                parts.stream().flatMap(p -> p.answer().sources().stream()).filter(Objects::nonNull).distinct().toList(), missing.stream().distinct().toList(), null, null, meeting)
                .withExecution(com.shop.ai.answer.Executions.merge(parts.stream().map(p -> p.answer().execution()).toList(), missing));
    }

    /** 총괄은 한 실행 행에 두 번(나누기, 모으기) 적는다. 순번이 이어지게 뒤의 것을 민다 */
    private static final class Numbered implements AiRunLoop.Recorder {
            private final AiRunLoop.Recorder to;

            Numbered(AiRunLoop.Recorder to) { this.to = to; }

            /** 서버가 직접 읽는 도구 호출의 시작. 모델이 부른 것이 아니라 모델 호출과 잇지 않는다 @return 순번 */
            int read(String tool) {
                to.toolStarted(++last, 0, null, tool);
                return last;
            }

            void readEnded(int seq, com.shop.ai.tool.AiToolGate.Outcome o) { to.toolEnded(seq, o, 0); }

            private int last, base, turns, turnBase;

            private int seq(int s) { return base + s; }

            @Override public void modelStarted(AiRunLoop.ModelStart m) {
                if (m.seq() == 1 && last > 0) {
                    base = last;
                    turnBase = turns;
                }
                last = seq(m.seq());
                turns = turnBase + m.turn();
                to.modelStarted(new AiRunLoop.ModelStart(last, turns, m.attempt(), m.retryOfSeq() == null ? null : seq(m.retryOfSeq()), m.upper()));
            }

            @Override public boolean stillRunning() { return to.stillRunning(); }
            @Override public void modelNotCalled(int s) { to.modelNotCalled(seq(s)); }
            @Override public void modelEnded(AiRunLoop.ModelEnd m) {
                to.modelEnded(new AiRunLoop.ModelEnd(seq(m.seq()), m.charge(), m.stop(), m.error(), m.vendorCode(), m.requestId(), m.model(), m.permitWait()));
            }
    }
}
