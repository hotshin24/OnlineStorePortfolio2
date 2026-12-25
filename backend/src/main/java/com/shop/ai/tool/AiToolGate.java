package com.shop.ai.tool;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiRejectedException;
import com.shop.common.actor.ActorContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 도구 관문 (AI-76 A). 도구는 모두 여기로만 부르고 부를 때마다 다시 확인한다.
 * 순서: ① 넘겨받은 행위자 = 실행 주체 → ② 주체가 지금도 유효 → ③ 이 에이전트의 도구 → ④ 인자 → ⑤ 메뉴 권한 → ⑥ 담당 범위 → 조회 → ⑦ 허용한 칸만 복사.
 * ①·②에서 막히면 실행 전체를 끝내야 하고(fatal), 나머지는 그 도구만 거절한다. 모델에는 대상이 있는지·몇 건인지 알리지 않는다.
 */
public class AiToolGate {

    private static final Logger log = LoggerFactory.getLogger(AiToolGate.class);
    private static final long ALL_TARGETS = -1L;
    /** 목록에 없는 이름 대신 남기는 값. 모델이 이름 자리에 쓴 글이 기록에 남지 않게 한다 (AI-80 A) */
    public static final String UNKNOWN_TOOL = "UNKNOWN";

    public enum Denial { SUBJECT(true), TOOL(false), ARGUMENT(false), PERMISSION(false), SCOPE(false), BUSY(false), FAILED(false),
        /** 실행에 남은 시간이 다 됐거나 앱이 꺼져 끊김 */
        INTERRUPTED(false);
        public final boolean fatal;
        Denial(boolean fatal) { this.fatal = fatal; }
    }

    /**
     * denial이 null이면 성공. args는 기록할 것이다: 검사를 통과한 값에서 남기지 않는 인자(AiTool.Param.kept)를 뺐다(freeTextChars = 그 글자 수, 없으면 null). warehouses·brands는 적용한 담당 범위, asOf는 조회를 시작한 시각.
     * conditions는 실제로 적용한 조건. rows, summary, conditions는 모델에만 가고 기록하지 않는다.
     * state는 조회 뒤의 대화 상태로, 모델에도 기록에도 가지 않는다.
     * menus는 서비스가 권한을 직접 보는 도구에서 그때 조회 권한이 있던 메뉴(AiTool.ownMenus), 그 밖에는 null
     */
    public record Outcome(String tool, Denial denial, Map<String, Object> args, Integer freeTextChars, AiTool.Warehouses warehouses, AiTool.Brands brands, LocalDateTime asOf,
                          List<Map<String, Object>> rows, Map<String, Object> summary, Map<String, Object> conditions, long totalCnt, boolean truncated, Object state, List<String> menus) {
        public Outcome(String tool, Denial denial, Map<String, Object> args, Integer freeTextChars, AiTool.Warehouses warehouses, AiTool.Brands brands, LocalDateTime asOf,
                       List<Map<String, Object>> rows, Map<String, Object> summary, Map<String, Object> conditions, long totalCnt, boolean truncated) {
            this(tool, denial, args, freeTextChars, warehouses, brands, asOf, rows, summary, conditions, totalCnt, truncated, null, null);
        }

        public boolean ok() { return denial == null; }

        public static Outcome denied(String tool, Denial d) { return new Outcome(tool, d, null, null, null, null, null, List.of(), Map.of(), Map.of(), 0, false); }
    }

    private final AiCallPermits permits;
    private final AdminAuthorization authz;
    private final AiSubjectCheck subjects;
    private final Clock clock;

    public AiToolGate(AiCallPermits permits, AdminAuthorization authz, AiSubjectCheck subjects, Clock clock) {
        this.permits = permits;
        this.authz = authz;
        this.subjects = subjects;
        this.clock = clock;
    }

    public Outcome call(AiSubject subject, Map<String, AiTool> agentTools, String asked, Map<String, Object> rawArgs) throws InterruptedException { return call(subject, agentTools, asked, rawArgs, AiTool.Talk.NONE); }

    public Outcome call(AiSubject subject, Map<String, AiTool> agentTools, String asked, Map<String, Object> rawArgs, AiTool.Talk talk) throws InterruptedException {
        AiTool tool = agentTools.get(asked);
        String name = nameForRecord(agentTools, asked);
        if (!subject.actor().equals(ActorContext.current())) return Outcome.denied(name, Denial.SUBJECT);
        Map<String, Object> args = tool == null ? null : checkArgs(tool, rawArgs);
        try {
            // 주체·권한 확인과 조회를 트랜잭션 하나(연결 하나)에서 한다
            return permits.toolQuery(tool == null || tool.readOnly(), () -> {
                if (!subjects.alive(subject)) return Outcome.denied(name, Denial.SUBJECT);
                if (tool == null) return Outcome.denied(name, Denial.TOOL);
                if (args == null) return Outcome.denied(name, Denial.ARGUMENT);
                AiTool.Warehouses w = null;
                AiTool.Brands b = null;
                if (tool.menu() != null || tool.scope() != AiTool.Scope.NONE) {
                    if (!(subject instanceof AiSubject.Admin a)) return Outcome.denied(name, Denial.PERMISSION);
                    if (tool.menu() != null && !authz.permissions(a.adminUserId()).contains(tool.menu() + ":READ")) return Outcome.denied(name, Denial.PERMISSION);
                    if (tool.scope() == AiTool.Scope.WAREHOUSE) {
                        List<Long> ids = authz.warehouseScopes(a.adminUserId());
                        if (ids == null || ids.isEmpty()) return Outcome.denied(name, Denial.SCOPE);
                        boolean all = ids.contains(ALL_TARGETS);
                        w = new AiTool.Warehouses(all, all ? List.of() : List.copyOf(ids));
                    }
                    if (tool.scope() == AiTool.Scope.BRAND) {
                        List<Long> ids = authz.brandScopes(a.adminUserId());
                        if (ids == null || ids.isEmpty()) return Outcome.denied(name, Denial.SCOPE);
                        boolean all = ids.contains(ALL_TARGETS);
                        b = new AiTool.Brands(all, all ? List.of() : List.copyOf(ids));
                    }
                }
                List<String> menus = null;
                if (!tool.ownMenus().isEmpty()) {
                    if (!(subject instanceof AiSubject.Admin a)) return Outcome.denied(name, Denial.PERMISSION);
                    List<String> mine = authz.permissions(a.adminUserId());
                    menus = tool.ownMenus().stream().filter(m -> mine.contains(m + ":READ")).sorted().toList();
                    List<Long> ws = authz.warehouseScopes(a.adminUserId()), bs = authz.brandScopes(a.adminUserId());
                    w = new AiTool.Warehouses(ws.contains(ALL_TARGETS), ws.contains(ALL_TARGETS) ? List.of() : List.copyOf(ws));
                    b = new AiTool.Brands(bs.contains(ALL_TARGETS), bs.contains(ALL_TARGETS) ? List.of() : List.copyOf(bs));
                }
                LocalDateTime asOf = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
                AiTool.Rows r = tool.query().run(new AiTool.Call(subject, args, w, b, talk));
                boolean cut = r.rows().size() > tool.maxRows();
                List<Map<String, Object>> rows = (cut ? r.rows().subList(0, tool.maxRows()) : r.rows()).stream().map(x -> pick(x, tool.fields())).toList();
                Map<String, Object> kept = new LinkedHashMap<>(args), told = new LinkedHashMap<>(args);
                Integer chars = null;
                for (AiTool.Param p : tool.params()) {
                    if (!p.kept()) kept.remove(p.name());   // 회원이 말한 치수, 글, 성별, 사이즈, 예산은 기록하지 않는다 (AI-80 조건 6, AI-126)
                    if (p.type() == AiTool.Type.DECIMAL || p.type() == AiTool.Type.TEXT) told.remove(p.name());
                    if (p.type() == AiTool.Type.TEXT && args.get(p.name()) instanceof String s) chars = (chars == null ? 0 : chars) + s.length();
                }
                Map<String, Object> conditions = new LinkedHashMap<>(r.conditions().isEmpty() ? told : r.conditions());
                if (tool.scope() != AiTool.Scope.NONE) conditions.put("scope", w != null && w.all() || b != null && b.all() ? "전체" : w != null ? "담당 창고" : "담당 브랜드");
                return new Outcome(name, null, kept, chars, w, b, asOf, rows, pick(r.summary(), tool.fields()), conditions, r.totalCnt(), cut || r.totalCnt() > rows.size(), r.state(), menus);
            });
        } catch (AiRejectedException e) {
            return Outcome.denied(name, Denial.BUSY);
        } catch (InterruptedException e) {
            throw e;
        } catch (AiTool.NotPermitted e) {
            return Outcome.denied(name, Denial.PERMISSION);
        } catch (AiTool.BadArgument e) {
            return Outcome.denied(name, Denial.ARGUMENT);
        } catch (Exception e) {
            // 오류 글에는 조회한 값이 들어 있을 수 있어 종류만 남긴다
            log.warn("AI 도구 실패 {} {}", name, e.getClass().getSimpleName());
            return Outcome.denied(name, Denial.FAILED);
        }
    }

    /** 답을 저장하기 바로 전에 한 번 더. 도구 없이 끝난 답도 권한이 회수된 사람에게 가지 않게 한다 (교차검토 E6) */
    public boolean stillAlive(AiSubject subject) throws Exception {
        return subject.actor().equals(ActorContext.current()) && permits.save(() -> subjects.alive(subject));
    }

    public static String nameForRecord(Map<String, AiTool> agentTools, String asked) {
        return agentTools.containsKey(asked) ? asked : UNKNOWN_TOOL;
    }

    /** 약속한 인자만, 약속한 범위 안에서. 하나라도 어긋나면 null */
    static Map<String, Object> checkArgs(AiTool tool, Map<String, Object> raw) {
        Map<String, Object> left = new LinkedHashMap<>(raw == null ? Map.of() : raw), out = new LinkedHashMap<>();
        for (AiTool.Param p : tool.params()) {
            Object v = left.remove(p.name());
            if (v == null) {
                if (p.required()) return null;
                continue;
            }
            Object ok = switch (p.type()) {
                case CODE -> v instanceof String s && p.values().contains(s) ? s : null;
                case NO -> v instanceof String s && s.matches(p.values().iterator().next()) ? s : null;
                case INT -> v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.doubleValue() >= p.min() && n.doubleValue() <= p.max() ? n.intValue() : null;
                case DATE -> v instanceof String s ? date(s) : null;
                case DECIMAL -> v instanceof Number n && n.doubleValue() >= p.min() && n.doubleValue() <= p.max() ? oneDecimal(n) : null;
                case TEXT -> v instanceof String s && s.strip().length() >= p.min() && s.strip().length() <= p.max() && s.chars().noneMatch(Character::isISOControl) ? s.strip() : null;
            };
            if (ok == null) return null;
            out.put(p.name(), ok);
        }
        return left.isEmpty() ? out : null;
    }

    private static LocalDate date(String s) {
        try {
            return s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") ? LocalDate.parse(s) : null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static BigDecimal oneDecimal(Number n) {
        BigDecimal d = new BigDecimal(n.toString()).stripTrailingZeros();
        return d.scale() > 1 ? null : d.setScale(1, RoundingMode.UNNECESSARY);
    }

    private static Map<String, Object> pick(Map<String, Object> row, Set<String> fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.forEach((k, v) -> { if (fields.contains(k)) out.put(k, v); });
        return out;
    }

    /** 같은 이름의 도구가 둘이면 만들 때 멈춘다 */
    public static Map<String, AiTool> index(List<AiTool> tools) {
        Map<String, AiTool> m = new LinkedHashMap<>();
        for (AiTool t : new ArrayList<>(tools)) if (m.put(t.name(), t) != null) throw new IllegalStateException("도구 이름이 겹침: " + t.name());
        return m;
    }
}
