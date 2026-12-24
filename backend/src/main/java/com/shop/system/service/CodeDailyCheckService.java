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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공통코드 매일 검증 SYS_CODE_DAILY_CHECK (매일 05:00, 공통코드 CM-8 A·CM-12 A·CM-14 A, 구현 IM-566 A). 데이터는 고치지 않고, 위반이 있으면 배치 감시 알림 (IM-252 A).
 * <ul>
 *   <li>USAGE_COLUMN_MISSING: 사용 컬럼 행(SYS_CODE_GROUP_COLUMN)이 가리키는 테이블·컬럼이 DB에 없음.</li>
 *   <li>CHECK_VALUE_NOT_IN_CODE: CHECK가 걸린 컬럼의 값 목록 CHECK에 있는 값이 그 그룹에 없음 (CM-14 A).</li>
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

    /** 값 목록 CHECK 식 하나만 든 것: (`COL` in (_utf8mb4'A',_utf8mb4'B')) */
    private static final Pattern IN_LIST = Pattern.compile("^\\(`([A-Z0-9_]+)` in \\((.*)\\)\\)$");
    private static final Pattern QUOTED = Pattern.compile("'((?:[^'\\\\]|\\\\.)*)'");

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
                Map<String, List<String>> lists = checkLists();
                for (CodeRows.Column c : cols) {
                    if (!"Y".equals(c.checkConstraintYn)) continue;
                    List<String> vals = lists.get(c.tableNm + "." + c.columnNm);
                    if (vals == null) continue;
                    for (String v : vals)
                        if (!codes.getOrDefault(c.codeGroupCd, Set.of()).contains(v) && out.size() < max) out.add(c.tableNm + "." + c.columnNm + "=" + v);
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

    /** (테이블.컬럼) → 값 목록 CHECK의 값들 */
    Map<String, List<String>> checkLists() {
        Map<String, List<String>> m = new HashMap<>();
        for (Map<String, Object> r : mapper.findCheckClauses()) {
            String clause = String.valueOf(r.get("clause")).trim();
            Matcher x = IN_LIST.matcher(clause);
            if (!x.matches()) continue;
            List<String> vals = new ArrayList<>();
            Matcher q = QUOTED.matcher(x.group(2));
            while (q.find()) vals.add(q.group(1).replace("\\'", "'"));
            m.merge(r.get("tableNm") + "." + x.group(1), vals, (a, b) -> { List<String> c = new ArrayList<>(a); c.addAll(b); return c; });
        }
        return m;
    }
}
