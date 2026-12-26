package com.shop.system.service;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeMapper;
import com.shop.common.code.CodeRows;
import com.shop.common.code.PolicyKey;
import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 관리자 공통코드·정책값 (공통코드 CM-19 A~CM-25 A, CM-56 A, 시스템 SY-78 A, 구현 IM-572 A).
 * <ul>
 *   <li>그룹 수정: 이름·영문 이름·설명·사용 여부. 업무 컬럼 CHECK가 걸린 그룹은 사용 여부를 바꿀 수 없다 (값 목록이 CHECK에도 있어 Flyway로만, CM-19 A).</li>
 *   <li>값 추가: CHECK 그룹·정책 그룹이 아닐 때만. 코드는 영문 대문자·숫자·밑줄 50자 이내, 추가 속성은 그룹의 칸별 형식대로 (CM-8 A).</li>
 *   <li>값 수정: 이름·영문 이름·설명·정렬은 언제나, 사용 여부·추가 속성은 CHECK 그룹이 아니고 화면 수정 허용(ADMIN_VALUE_EDIT_YN = Y)일 때만. 정책값은 정책값 수정으로.</li>
 *   <li>정책값 수정: 값(ATTR1)만. 단위·형식·범위는 바꾸지 않는다 (IM-572 A). 수정 금지 값은 409, 형식·범위를 벗어나면 400 (CM-56 A, IM-571 B).</li>
 *   <li>정책값은 바꾸는 까닭이 필수이고 데이터 변경 로그에 바꾸기 전후 값, 담당자, 까닭, 시각이 남는다. 승인 기준은 DB의 수정 허용과 상관없이 막는다 (CM-61 A, STB-127).</li>
 *   <li>모든 수정은 행 버전이 화면에서 본 값과 같을 때만(CM-25 A), 바뀐 칸은 데이터 변경 로그(CM-20 A, SY-78 A), 커밋 뒤 이 서버의 캐시를 바로 다시 읽는다 (IM-570 A).</li>
 * </ul>
 */
@Service
public class CodeAdminService {

    static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_]{0,49}");

    /** 사람의 승인이 필요한지를 가르는 기준값. 한 사람이 올렸다 내리면 승인을 피할 수 있어 Flyway로만 바꾼다 (CM-61 A) */
    static final Set<String> APPROVAL_CRITERIA = Set.of("STOCK_POLICY.STOCKTAKE_APPROVAL_QTY", "PRODUCT_POLICY.MAX_DISCOUNT_RATE_DEFAULT", "PAYMENT_POLICY.ADMIN_GRANT_APPROVAL_LIMIT_AMT");
    static final int REASON_MAX = 500;
    /** 바꾸면 언제부터 적용되나: NEW_TRANSACTION 새 거래부터, NEXT_DECISION 다음 판단부터, EXISTING_RECORD 이미 쌓인 기록까지 (CM-59 A). 원본은 tools/pdfgen/util/policy_range.py */
    static final Map<String, String> APPLY_SCOPE = applyScopes();

    private final CodeMapper mapper;
    private final CodeCache cache;
    private final DataChangeLog changeLog;
    private final Clock clock;

    public CodeAdminService(CodeMapper mapper, CodeCache cache, DataChangeLog changeLog, Clock clock) {
        this.mapper = mapper;
        this.cache = cache;
        this.changeLog = changeLog;
        this.clock = clock;
    }

    private static Map<String, String> applyScopes() {
        try (java.io.InputStream in = CodeAdminService.class.getResourceAsStream("/ops/policy_apply_scope.tsv")) {
            Map<String, String> m = new LinkedHashMap<>();
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                String[] c = line.split("\t");
                m.put(c[0] + "." + c[1], c[2]);
            }
            return Map.copyOf(m);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 정책 그룹인가 (도메인 정책 그룹 {도메인}_POLICY, CM-15 A) */
    public static boolean policyGroup(String groupCd) {
        return groupCd != null && groupCd.endsWith("_POLICY");
    }

    public List<Map<String, Object>> groups(String ownerDomainCd, String keyword) {
        List<Map<String, Object>> out = new ArrayList<>();
        String q = keyword == null ? null : keyword.trim().toUpperCase();
        for (CodeRows.Group g : mapper.findGroups()) {
            if (ownerDomainCd != null && !ownerDomainCd.isBlank() && !ownerDomainCd.equals(g.ownerDomainCd)) continue;
            if (q != null && !q.isEmpty() && !g.codeGroupCd.contains(q) && !g.codeGroupNm.toUpperCase().contains(q)) continue;
            out.add(groupView(g));
        }
        return out;
    }

    public Map<String, Object> group(String groupCd) {
        CodeRows.Group g = mapper.findGroup(groupCd);
        if (g == null) throw new BusinessException(ErrorCode.CODE_GROUP_NOT_FOUND, "없는 공통코드 그룹입니다: " + groupCd);
        Map<String, Object> m = groupView(g);
        List<Map<String, Object>> attrs = new ArrayList<>();
        String[][] a = g.attrs();
        for (int i = 0; i < 5; i++)
            if (a[i][0] != null) attrs.add(Map.of("no", i + 1, "name", a[i][0], "typeCd", a[i][1] == null ? "" : a[i][1], "refGroupCd", a[i][2] == null ? "" : a[i][2]));
        m.put("attrs", attrs);
        List<Map<String, Object>> vals = new ArrayList<>();
        for (CodeRows.Value v : mapper.findGroupValues(groupCd)) vals.add(valueView(v));
        m.put("values", vals);
        List<Map<String, Object>> cols = new ArrayList<>();
        for (CodeRows.Column c : mapper.findGroupColumns(groupCd))
            cols.add(Map.of("tableNm", c.tableNm, "columnNm", c.columnNm, "checkConstraintYn", c.checkConstraintYn));
        m.put("columns", cols);
        return m;
    }

    private static Map<String, Object> groupView(CodeRows.Group g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codeGroupId", g.codeGroupId);
        m.put("codeGroupCd", g.codeGroupCd);
        m.put("codeGroupNm", g.codeGroupNm);
        m.put("codeGroupEnglishNm", g.codeGroupEnglishNm);
        m.put("ownerDomainCd", g.ownerDomainCd);
        m.put("useYn", g.useYn);
        m.put("codeGroupDesc", g.codeGroupDesc);
        m.put("valueCnt", g.valueCnt);
        m.put("checkColumnCnt", g.checkColumnCnt);
        m.put("policyGroupYn", policyGroup(g.codeGroupCd) ? "Y" : "N");
        m.put("rowVer", g.rowVer);
        return m;
    }

    private static boolean approvalCriterion(CodeRows.Value v) { return APPROVAL_CRITERIA.contains(v.codeGroupCd + "." + v.codeCd); }

    private static Map<String, Object> valueView(CodeRows.Value v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codeId", v.codeId);
        m.put("codeCd", v.codeCd);
        m.put("codeNm", v.codeNm);
        m.put("codeEnglishNm", v.codeEnglishNm);
        m.put("codeDesc", v.codeDesc);
        m.put("sortSn", v.sortSn);
        m.put("useYn", v.useYn);
        boolean criterion = approvalCriterion(v);
        m.put("adminValueEditYn", criterion ? "N" : v.adminValueEditYn);
        if (policyGroup(v.codeGroupCd)) {
            m.put("editLockReasonCd", criterion ? "APPROVAL_CRITERION" : "N".equals(v.adminValueEditYn) ? "MIGRATION_ONLY" : null);
            m.put("applyScopeCd", APPLY_SCOPE.get(v.codeGroupCd + "." + v.codeCd));   // 모르는 정책값이면 NULL (화면은 "확인되지 않음")
        }
        String[] a = v.attrs();
        for (int i = 0; i < 5; i++) m.put("attr" + (i + 1) + "Val", a[i]);
        m.put("rowVer", v.rowVer);
        return m;
    }

    // ---------------------------------------------------------------- 그룹

    /** 그룹 수정. 바뀐 칸 이름 목록을 돌려준다 */
    @Transactional
    public List<String> updateGroup(String groupCd, Map<String, Object> body) {
        CodeRows.Group g = mapper.lockGroup(groupCd);
        if (g == null) throw new BusinessException(ErrorCode.CODE_GROUP_NOT_FOUND, "없는 공통코드 그룹입니다: " + groupCd);
        checkVer(body, g.rowVer);
        Map<String, Object[]> ch = new LinkedHashMap<>();
        String nm = text(body, "codeGroupNm", g.codeGroupNm, 50, true), en = text(body, "codeGroupEnglishNm", g.codeGroupEnglishNm, 100, true);
        String desc = text(body, "codeGroupDesc", g.codeGroupDesc, 1000, false), use = yn(body, "useYn", g.useYn);
        diff(ch, "CODE_GROUP_NM", g.codeGroupNm, nm);
        diff(ch, "CODE_GROUP_ENGLISH_NM", g.codeGroupEnglishNm, en);
        diff(ch, "CODE_GROUP_DESC", g.codeGroupDesc, desc);
        diff(ch, "USE_YN", g.useYn, use);
        if (ch.containsKey("USE_YN") && (g.checkColumnCnt > 0 || policyGroup(groupCd)))
            throw new BusinessException(ErrorCode.CODE_LOCKED, "값 목록이 업무 CHECK에 있거나 정책 그룹이라 사용 여부는 Flyway로만 바꿉니다 (CM-19 A).");
        if (ch.isEmpty()) return List.of();
        g.codeGroupNm = nm;
        g.codeGroupEnglishNm = en;
        g.codeGroupDesc = desc;
        g.useYn = use;
        RowVersions.requireUpdated(mapper.updateGroup(g), "SYS_CODE_GROUP", g.codeGroupId);
        changeLog.record("SYS_CODE_GROUP", g.codeGroupId, ch, "SCREEN", null, null, now());
        reloadAfterCommit();
        return List.copyOf(ch.keySet());
    }

    // ---------------------------------------------------------------- 값

    /** 값 추가 (CM-19 A: CHECK 그룹·정책 그룹은 Flyway로만). 새 코드 ID를 돌려준다 */
    @Transactional
    public long addValue(String groupCd, Map<String, Object> body) {
        CodeRows.Group g = mapper.lockGroup(groupCd);
        if (g == null) throw new BusinessException(ErrorCode.CODE_GROUP_NOT_FOUND, "없는 공통코드 그룹입니다: " + groupCd);
        if (g.checkColumnCnt > 0 || policyGroup(groupCd))
            throw new BusinessException(ErrorCode.CODE_LOCKED, "값 목록이 업무 CHECK에 있거나 정책 그룹이라 값은 Flyway로만 더합니다 (CM-19 A).");
        String cd = body.get("codeCd") == null ? "" : String.valueOf(body.get("codeCd")).trim();
        if (!CODE.matcher(cd).matches()) throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "코드는 영문 대문자·숫자·밑줄 50자 이내입니다.");
        CodeRows.Value v = new CodeRows.Value();
        v.codeGroupId = g.codeGroupId;
        v.codeGroupCd = g.codeGroupCd;
        v.codeCd = cd;
        v.codeNm = text(body, "codeNm", null, 50, true);
        requireEmailDomain(groupCd, v.codeNm);
        v.codeEnglishNm = text(body, "codeEnglishNm", null, 100, true);
        v.codeDesc = text(body, "codeDesc", null, 500, false);
        v.sortSn = sort(body, nextSort(groupCd));
        v.useYn = yn(body, "useYn", "Y");
        v.adminValueEditYn = "Y";
        v.attrs(attrs(g, body, new String[5]));
        try {
            mapper.insertValue(v);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "같은 그룹에 이미 있는 코드입니다: " + cd);
        }
        reloadAfterCommit();
        return v.codeId;
    }

    /** 회사 이메일 주소 목록은 이름 칸이 곧 인정하는 주소다. 틀린 주소나 누구나 만드는 이메일을 넣으면 모두가 임직원 할인을 받는다 (C-332 A) */
    private static void requireEmailDomain(String groupCd, String name) {
        if (com.shop.member.eligibility.EmployeeEmailDomains.GROUP.equals(groupCd) && !com.shop.member.eligibility.EmployeeEmailDomains.registrable(name))
            throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "이름 칸에 회사 이메일의 @ 뒤 주소를 소문자로 적어 주세요. 누구나 만들 수 있는 이메일 주소는 넣을 수 없습니다.");
    }

    /** 값 수정. 바뀐 칸 이름 목록을 돌려준다 */
    @Transactional
    public List<String> updateValue(long codeId, Map<String, Object> body) {
        CodeRows.Value v = mapper.findValue(codeId);
        if (v == null) throw new BusinessException(ErrorCode.CODE_NOT_FOUND, "없는 공통코드 값입니다: " + codeId);
        CodeRows.Group g = mapper.lockGroup(v.codeGroupCd);
        v = mapper.findValue(codeId);
        if (policyGroup(g.codeGroupCd) && (body.containsKey("attr1Val") || body.containsKey("useYn")))
            throw new BusinessException(ErrorCode.CODE_LOCKED, "정책값은 정책값 수정으로 바꿉니다 (구현 IM-572 A).");
        checkVer(body, v.rowVer);
        boolean locked = g.checkColumnCnt > 0 || policyGroup(g.codeGroupCd) || "N".equals(v.adminValueEditYn);
        Map<String, Object[]> ch = new LinkedHashMap<>();
        String nm = text(body, "codeNm", v.codeNm, 50, true), en = text(body, "codeEnglishNm", v.codeEnglishNm, 100, true);
        String desc = text(body, "codeDesc", v.codeDesc, 500, false), use = yn(body, "useYn", v.useYn);
        if (!nm.equals(v.codeNm)) requireEmailDomain(g.codeGroupCd, nm);
        int sortSn = sort(body, v.sortSn);
        String[] before = v.attrs(), after = attrs(g, body, before);
        diff(ch, "CODE_NM", v.codeNm, nm);
        diff(ch, "CODE_ENGLISH_NM", v.codeEnglishNm, en);
        diff(ch, "CODE_DESC", v.codeDesc, desc);
        diff(ch, "SORT_SN", v.sortSn, sortSn);
        diff(ch, "USE_YN", v.useYn, use);
        for (int i = 0; i < 5; i++) diff(ch, "ATTR" + (i + 1) + "_VAL", before[i], after[i]);
        if (locked && ch.keySet().stream().anyMatch(k -> k.equals("USE_YN") || k.startsWith("ATTR")))
            throw new BusinessException(ErrorCode.CODE_LOCKED, "업무 CHECK 그룹이거나 화면 수정 불가 값이라 사용 여부·추가 속성은 Flyway로만 바꿉니다 (CM-19 A).");
        if (ch.isEmpty()) return List.of();
        v.codeNm = nm;
        v.codeEnglishNm = en;
        v.codeDesc = desc;
        v.sortSn = sortSn;
        v.useYn = use;
        v.attrs(after);
        RowVersions.requireUpdated(mapper.updateValue(v), "SYS_CODE", codeId);
        changeLog.record("SYS_CODE", codeId, ch, "SCREEN", null, null, now());
        reloadAfterCommit();
        return List.copyOf(ch.keySet());
    }

    /** 정책값 수정: 값만 (구현 IM-572 A). 이전·이후 값을 돌려준다 */
    @Transactional
    public Object[] updatePolicy(long codeId, Map<String, Object> body) {
        CodeRows.Value v = mapper.findValue(codeId);
        if (v == null || !policyGroup(v.codeGroupCd)) throw new BusinessException(ErrorCode.CODE_NOT_FOUND, "없는 정책값입니다: " + codeId);
        mapper.lockGroup(v.codeGroupCd);
        v = mapper.findValue(codeId);
        checkVer(body, v.rowVer);
        if (approvalCriterion(v))
            throw new BusinessException(ErrorCode.CODE_LOCKED, "승인이 필요한지를 가르는 기준이라 화면과 API로 바꿀 수 없습니다. 개발 담당에게 변경 파일(Flyway)을 요청해 주세요 (CM-61 A).");
        if ("N".equals(v.adminValueEditYn))
            throw new BusinessException(ErrorCode.CODE_LOCKED, "삭제에 쓰는 보관 기간 등 화면에서 고칠 수 없는 정책값이라 Flyway로만 바꿉니다 (구현 IM-571 B).");
        Object raw = body.get("value");
        String value = raw == null ? "" : String.valueOf(raw).trim();
        String why = PolicyKey.check(v.attr3Val, value, v.attr4Val, v.attr5Val);
        if (why != null) throw new BusinessException(ErrorCode.POLICY_VALUE_INVALID, why,
                Map.of("min", v.attr4Val == null ? "" : v.attr4Val, "max", v.attr5Val == null ? "" : v.attr5Val));
        String reason = body.get("reason") == null ? "" : String.valueOf(body.get("reason")).strip();
        if (reason.isEmpty() || reason.length() > REASON_MAX)
            throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "바꾸는 까닭을 1~" + REASON_MAX + "자로 적어 주세요.", Map.of("field", "reason", "maxLength", REASON_MAX));
        if (value.equals(v.attr1Val)) return new Object[]{v.attr1Val, value};
        String old = v.attr1Val;
        v.attr1Val = value;
        RowVersions.requireUpdated(mapper.updateValue(v), "SYS_CODE", codeId);
        changeLog.record("SYS_CODE", codeId, Map.of("ATTR1_VAL", new Object[]{old, value}), "SCREEN", null, reason, now());
        if (v.codeGroupCd.equals("MEMBER_POLICY") && TASTE_RULES.contains(v.codeCd)) raiseTasteRuleVer();
        reloadAfterCommit();
        return new Object[]{old, value};
    }

    private static final java.util.Set<String> TASTE_RULES = java.util.Set.of("PREFERENCE_PERIOD", "PREFERENCE_HALF_LIFE", "PREFERENCE_HALF_SCORE_ORDER_COUNT");

    /** 취향 점수의 계산 기준이 바뀌면 규칙 버전을 1 올린다. 어느 규칙으로 계산한 점수인지 행에 남는다 (C-404 B). 정책 그룹을 잠근 채 부른다 */
    private void raiseTasteRuleVer() {
        CodeRows.Value r = mapper.findValue(cache.find("MEMBER_POLICY", "PREFERENCE_RULE_VER").codeId);
        String old = r.attr1Val;
        r.attr1Val = String.valueOf(Integer.parseInt(old) + 1);
        RowVersions.requireUpdated(mapper.updateValue(r), "SYS_CODE", r.codeId);
        changeLog.record("SYS_CODE", r.codeId, Map.of("ATTR1_VAL", new Object[]{old, r.attr1Val}), "SCREEN", null, null, now());
    }

    /** 그룹·코드 (작업 로그 참고용) */
    public CodeRows.Value value(long codeId) {
        return mapper.findValue(codeId);
    }

    // ---------------------------------------------------------------- 도우미

    private String[] attrs(CodeRows.Group g, Map<String, Object> body, String[] base) {
        String[] out = base.clone();
        String[][] def = g.attrs();
        for (int i = 0; i < 5; i++) {
            String k = "attr" + (i + 1) + "Val";
            if (!body.containsKey(k)) continue;
            Object o = body.get(k);
            String x = o == null || String.valueOf(o).isBlank() ? null : String.valueOf(o).trim();
            if (x != null) {
                if (def[i][0] == null) throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "이 그룹은 추가 속성 " + (i + 1) + "을 쓰지 않습니다.");
                if (x.length() > 200) throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "추가 속성은 200자 이내입니다.");
                if ("CODE".equals(def[i][1])) {
                    if (cache.find(def[i][2], x) == null && mapper.findGroupValues(def[i][2]).stream().noneMatch(c -> c.codeCd.equals(x)))
                        throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "추가 속성 " + (i + 1) + "은 " + def[i][2] + " 그룹의 코드여야 합니다.");
                } else if (def[i][1] != null && !PolicyKey.format(def[i][1], x))
                    throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "추가 속성 " + (i + 1) + "의 형식은 " + def[i][1] + "입니다.");
            }
            out[i] = x;
        }
        return out;
    }

    private int nextSort(String groupCd) {
        return mapper.findGroupValues(groupCd).stream().mapToInt(c -> c.sortSn).max().orElse(0) + 10;
    }

    private static void checkVer(Map<String, Object> body, int rowVer) {
        Object o = body.get("rowVer");
        if (!(o instanceof Number n) || n.intValue() != rowVer)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 관리자가 먼저 바꿨습니다. 다시 읽어 주세요.");
    }

    private static String text(Map<String, Object> body, String key, String current, int max, boolean required) {
        if (!body.containsKey(key)) return current;
        Object o = body.get(key);
        String s = o == null ? null : String.valueOf(o).trim();
        if (s != null && s.isEmpty()) s = null;
        if (required && s == null) throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, key + "는 필수입니다.");
        if (s != null && s.length() > max) throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, key + "는 " + max + "자 이내입니다.");
        return s;
    }

    private static String yn(Map<String, Object> body, String key, String current) {
        if (!body.containsKey(key)) return current;
        Object o = body.get(key);
        if (!"Y".equals(o) && !"N".equals(o)) throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, key + "는 Y 또는 N입니다.");
        return (String) o;
    }

    private static int sort(Map<String, Object> body, int current) {
        if (!body.containsKey("sortSn")) return current;
        if (!(body.get("sortSn") instanceof Number n) || n.intValue() < 0 || n.intValue() > 99999)
            throw new BusinessException(ErrorCode.CODE_INPUT_INVALID, "정렬 순서는 0~99999입니다.");
        return n.intValue();
    }

    private static void diff(Map<String, Object[]> ch, String col, Object before, Object after) {
        if (!Objects.equals(before, after)) ch.put(col, new Object[]{before, after});
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private void reloadAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cache.reload();
            }
        });
    }
}
