package com.shop.system.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.common.code.CodeMapper;
import com.shop.common.code.CodeRows;
import com.shop.common.code.PolicyKey;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공통코드 매일 검증 SYS_CODE_DAILY_CHECK (매일 05:00, 공통코드 CM-8 A·CM-12 A·CM-14 A, 구현 IM-566 A). 데이터는 고치지 않고, 위반이 있으면 배치 감시 알림 (IM-252 A).
 * <ul>
 *   <li>USAGE_COLUMN_MISSING: 사용 컬럼 행(SYS_CODE_GROUP_COLUMN)이 가리키는 테이블·컬럼이 DB에 없음.</li>
 *   <li>CHECK_VALUE_NOT_IN_CODE: CHECK의 값 목록과 공통코드 그룹이 다름 (CM-14 A). CHECK에 있는 값이 그룹에 없거나, 그룹의 값을 받는 CHECK가 하나도 없거나,
 *       CHECK가 걸렸다고 적힌 컬럼의 값 목록을 읽지 못함.</li>
 *   <li>UNKNOWN_CODE_VALUE: CHECK가 없는 코드 컬럼에 그룹에 없는 값이 저장됨 (CM-12 A).</li>
 *   <li>POLICY_VALUE_INVALID: 정책값이 비었거나 형식·허용 범위를 벗어남 (CM-17 A, CM-56 A). SQL로 바꾼 값도 찾는다.</li>
 * </ul>
 */
@Service
public class CodeDailyCheckService {

    public static final String JOB = "SYS_CODE_DAILY_CHECK";
    public static final String USAGE_COLUMN_MISSING = "USAGE_COLUMN_MISSING";
    public static final String CHECK_VALUE_NOT_IN_CODE = "CHECK_VALUE_NOT_IN_CODE";
    public static final String UNKNOWN_CODE_VALUE = "UNKNOWN_CODE_VALUE";
    public static final String POLICY_VALUE_INVALID = "POLICY_VALUE_INVALID";
    public static final List<String> RULES = List.of(USAGE_COLUMN_MISSING, CHECK_VALUE_NOT_IN_CODE, UNKNOWN_CODE_VALUE, POLICY_VALUE_INVALID);

    /** `COL` in (_utf8mb4'A',_utf8mb4'B') 과 `COL` = _utf8mb4'A' */
    private static final Pattern IN_LIST = Pattern.compile("`([A-Z0-9_]+)` in \\(([^()]*)\\)");
    private static final Pattern EQUALS = Pattern.compile("`([A-Z0-9_]+)` (?:=|<=>|<>) (?:_[a-z0-9]+)?'([^']*)'");
    private static final Pattern QUOTED = Pattern.compile("'([^']*)'");

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final CodeMapper mapper;

    public CodeDailyCheckService(BatchRunner runner, DailyChecks checks, CodeMapper mapper) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
    }

    @Scheduled(cron = "${shop.batch.schedule.sys-code-daily-check:0 0 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "공통코드 매일 검증", RULES, this::count, this::sample, null));
    }

    public long count(String rule) {
        return violations(rule, Integer.MAX_VALUE).size();
    }

    public List<String> sample(String rule, int max) {
        return violations(rule, max);
    }

    /** 규칙의 위반 목록 (표본 키 "테이블.컬럼=값" 등). UNKNOWN_CODE_VALUE는 행 수가 아니라 (컬럼, 값) 수 */
    List<String> violations(String rule, int max) {
        List<String> out = new ArrayList<>();
        Set<String> existing = new HashSet<>(mapper.findExistingColumns());
        Map<String, Set<String>> codes = new HashMap<>();
        for (CodeRows.Value v : mapper.findValues()) codes.computeIfAbsent(v.codeGroupCd, g -> new HashSet<>()).add(v.codeCd);
        List<CodeRows.Column> cols = mapper.findColumns();
        switch (rule) {
            case USAGE_COLUMN_MISSING -> {
                for (CodeRows.Column c : cols) if (!existing.contains(c.tableNm + "." + c.columnNm) && out.size() < max) out.add(c.tableNm + "." + c.columnNm);
            }
            case CHECK_VALUE_NOT_IN_CODE -> {
                Map<String, Set<String>> lists = checkLists();
                Map<String, Set<String>> allowed = new HashMap<>();   // 그룹 → 그 그룹을 쓰는 CHECK 칸들이 받는 값
                Set<String> open = new HashSet<>();                   // CHECK 없이 쓰는 칸이 있는 그룹
                for (CodeRows.Column c : cols) {
                    if (!"Y".equals(c.checkConstraintYn)) { open.add(c.codeGroupCd); continue; }
                    String col = c.tableNm + "." + c.columnNm;
                    if (!existing.contains(col)) continue;            // USAGE_COLUMN_MISSING이 알린다
                    Set<String> vals = lists.getOrDefault(col, Set.of());
                    if (vals.isEmpty() && out.size() < max) out.add(col + ": CHECK에서 값 목록을 읽지 못함");
                    for (String v : new TreeSet<>(vals))
                        if (!codes.getOrDefault(c.codeGroupCd, Set.of()).contains(v) && out.size() < max) out.add(col + "=" + v);
                    allowed.computeIfAbsent(c.codeGroupCd, g -> new HashSet<>()).addAll(vals);
                }
                // 반대쪽: 그룹에는 있는데 어느 CHECK 칸도 받지 않는 값. 칸 하나가 일부만 받는 것은 정상이라 칸마다 견주지 않는다
                for (String g : new TreeSet<>(allowed.keySet())) {
                    if (open.contains(g)) continue;
                    for (String v : new TreeSet<>(codes.getOrDefault(g, Set.of())))
                        if (!allowed.get(g).contains(v) && out.size() < max) out.add(g + "." + v + ": 받는 CHECK가 없음");
                }
            }
            case UNKNOWN_CODE_VALUE -> {
                for (CodeRows.Column c : cols) {
                    if ("Y".equals(c.checkConstraintYn) || !existing.contains(c.tableNm + "." + c.columnNm) || out.size() >= max) continue;
                    for (String v : mapper.findUnknown(c.tableNm, c.columnNm, c.codeGroupCd, max - out.size())) out.add(c.tableNm + "." + c.columnNm + "=" + v);
                }
            }
            case POLICY_VALUE_INVALID -> {
                for (CodeRows.Value v : mapper.findValues()) {
                    if (!CodeAdminService.policyGroup(v.codeGroupCd) || v.attr1Val == null) continue;   // 값 [미정]은 뒤 차수 값 (CM-26 A)
                    String why = PolicyKey.check(v.attr3Val, v.attr1Val, v.attr4Val, v.attr5Val);
                    if (why != null && out.size() < max) out.add(v.codeGroupCd + "." + v.codeCd + ": " + why);
                }
                for (PolicyKey k : PolicyKey.values()) {
                    CodeRows.Value v = mapper.findValues().stream().filter(x -> x.codeGroupCd.equals(k.group) && x.codeCd.equals(k.code)).findFirst().orElse(null);
                    if ((v == null || v.attr1Val == null) && out.size() < max) out.add(k.group + "." + k.code + ": 값이 없음");
                }
            }
            default -> throw new IllegalArgumentException(rule);
        }
        return out;
    }

    /**
     * (테이블.컬럼) → 그 컬럼의 CHECK에 적힌 코드 값들. `IN (…)`과 `= 값`을 읽고, 다른 조건과 AND로 묶인 식에서도 찾는다.
     * MySQL 8.4는 식의 따옴표를 \'A\' 모양으로 돌려주므로 먼저 푼다. 풀지 않으면 값을 하나도 읽지 못한 채 통과한다 (STB-87)
     */
    public Map<String, Set<String>> checkLists() {
        Map<String, Set<String>> m = new HashMap<>();
        for (Map<String, Object> r : mapper.findCheckClauses()) {
            String clause = String.valueOf(r.get("clause")).replace("\\'", "'");
            Matcher in = IN_LIST.matcher(clause);
            while (in.find()) {
                Matcher q = QUOTED.matcher(in.group(2));
                while (q.find()) m.computeIfAbsent(r.get("tableNm") + "." + in.group(1), k -> new HashSet<>()).add(q.group(1));
            }
            Matcher eq = EQUALS.matcher(clause);
            while (eq.find()) m.computeIfAbsent(r.get("tableNm") + "." + eq.group(1), k -> new HashSet<>()).add(eq.group(2));
        }
        return m;
    }
}
