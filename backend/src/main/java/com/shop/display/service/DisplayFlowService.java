package com.shop.display.service;

import com.shop.admin.web.ActionView;
import com.shop.admin.web.AdminWorkLog;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.domain.DisplayRows.*;
import com.shop.display.mapper.DisplayMapper;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 기획전, 공지, 콘텐츠의 상태가 바뀌는 길 (확정표 3장). 부르는 쪽의 트랜잭션 안에서만 돈다.
 * 고객에게 보이는 것은 행이 아니라 진행 중인 게시 버전이다. 승인한 내용의 사본을 한 번 만들면 고치지 않는다.
 */
@Component
class DisplayFlowService {

    static final Set<String> REASONS = Set.of("WORDING_CHANGE", "BENEFIT_CHANGE", "ERROR_CORRECTION");
    static final int REASON_MAX = 167;
    static final String DISCOUNT_BASIS = "discountBasis";
    static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int SCHEMA_VERSION = 2;   // 2: 노출 대상 targets (있을 때만)

    private final DisplayMapper mapper;
    private final StatusHistory history;
    private final CodeCache codes;
    private final AdminWorkLog workLog;
    private final Clock clock;

    DisplayFlowService(DisplayMapper mapper, StatusHistory history, CodeCache codes, AdminWorkLog workLog, Clock clock) {
        this.mapper = mapper;
        this.history = history;
        this.codes = codes;
        this.workLog = workLog;
        this.clock = clock;
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    Flow lock(Kind kind, long id, Integer rowVersion) {
        if (rowVersion == null) throw invalid("화면을 다시 불러온 뒤 처리해 주세요.");
        Flow f = mapper.lockFlow(kind, id);
        if (f == null) throw notFound(kind);
        if (f.rowVer != rowVersion) throw new RowVersionConflictException(kind.table, id);
        return f;
    }

    static String key(Kind kind, long id) {
        return kind.keyPrefix + id;
    }

    boolean visible(Kind kind, long id) {
        return mapper.findOpen(key(kind, id)) != null;
    }

    /** 저장할 수 있는 상태인지. 검수 대기는 반려한 뒤, 예약은 거둔 뒤에 고친다 */
    static void requireEditable(Flow f) {
        if (!Set.of("DRAFT", "PUBLISHED", "EMERGENCY_HIDDEN").contains(f.status)) throw state("지금 상태에서는 고칠 수 없습니다.");
    }

    static final String CREATED = "등록", UPDATED = "수정";

    /** 누가 썼는지는 승인을 막는 근거라 저장과 함께 커밋한다 */
    void logWrite(Kind kind, long id, long adminUserId, String what) {
        workLog.together(adminUserId, kind.table, kind.table, id, kind.label + " " + what);
    }

    /** 저장 뒤: 쓴 사람을 바꾸고, 공개 중이던 것은 검수를 기다린다. 고객은 앞 버전을 계속 본다 */
    void saved(Kind kind, Flow f, long adminUserId, LocalDateTime now) {
        f.writtenBy = adminUserId;
        logWrite(kind, f.id, adminUserId, UPDATED);
        if (kind == Kind.CONTENT) {   // 쓰는 데 오래 걸려 저장은 언제나 임시 저장이다. 고객은 앞 버전을 계속 본다
            f.approvedBy = null;
            f.approvedAt = null;
            f.reviewRequestedAt = null;
            f.revocationReason = null;
            if ("DRAFT".equals(f.status)) save(kind, f, now);
            else change(kind, f, "DRAFT", null, now);
        } else if ("PUBLISHED".equals(f.status)) {
            f.approvedBy = null;
            f.approvedAt = null;
            f.reviewRequestedAt = now;
            change(kind, f, "IN_REVIEW", null, now);
        } else save(kind, f, now);
    }

    void requestReview(Kind kind, Flow f, long adminUserId, LocalDateTime now) {
        if (!Set.of("DRAFT", "EMERGENCY_HIDDEN").contains(f.status)) throw state("검수를 요청할 수 없는 상태입니다.");
        requireAhead(f, now);   // 쓴 사람은 그대로 둔다: 다른 사람이 요청해 주어도 자기 글을 승인하지 못하게
        f.reviewRequestedAt = now;
        f.rejectionReason = null;
        f.revocationReason = null;
        change(kind, f, "IN_REVIEW", null, now);
    }

    void reject(Kind kind, Flow f, String reason, LocalDateTime now) {
        if (!"IN_REVIEW".equals(f.status)) throw state("검수를 기다리는 것만 반려할 수 있습니다.");
        f.rejectionReason = text(reason, REASON_MAX, "반려 까닭");
        change(kind, f, "DRAFT", f.rejectionReason, now);
    }

    /** 시작 시각이 지났으면 바로 공개한다 */
    void approve(Kind kind, Flow f, long adminUserId, Map<String, Object> content, String reason, String detail, LocalDateTime now) {
        requireApprovable(kind, f, adminUserId);
        requireAhead(f, now);
        f.approvedBy = adminUserId;
        f.approvedAt = now;
        if (f.startAt.isAfter(now)) {
            change(kind, f, "SCHEDULED", null, now);
            return;
        }
        publish(kind, f, content, reason, detail, now);
        change(kind, f, "PUBLISHED", null, now);
    }

    /** 마지막 승인 뒤에 이 내용을 쓰거나 고쳤거나 검수를 요청한 적이 있는 사람 (AD-62 A와 같은 규칙) */
    boolean wrote(Kind kind, Flow f, long adminUserId) {
        return f.writtenBy == adminUserId || mapper.tookPart(kind.table, f.id, adminUserId, String.valueOf(adminUserId));
    }

    void requireApprovable(Kind kind, Flow f, long adminUserId) {
        if (!"IN_REVIEW".equals(f.status)) throw state("검수를 기다리는 것만 승인할 수 있습니다.");
        if (wrote(kind, f, adminUserId)) throw new BusinessException(ErrorCode.DISPLAY_SAME_ADMIN, "직접 쓰거나 고쳤거나 검수를 요청한 내용은 승인할 수 없습니다.");
    }

    void unschedule(Kind kind, Flow f, LocalDateTime now) {
        if (!"SCHEDULED".equals(f.status)) throw state("예약한 것만 거둘 수 있습니다.");
        f.approvedBy = null;
        f.approvedAt = null;
        change(kind, f, "DRAFT", null, now);
    }

    /** 승인 없이 바로 내린다. 다시 보이려면 다른 관리자의 승인이 필요하다 */
    void emergencyHide(Kind kind, Flow f, String reason, LocalDateTime now) {
        String text = text(reason, REASON_MAX, "숨기는 까닭");
        Version open = mapper.findOpen(key(kind, f.id));
        if (open == null) throw state("고객에게 보이는 것이 아닙니다.");
        if (breach(kind, f)) throw state("개인정보 유출 공지는 숨길 수 없습니다. 틀렸으면 고쳐서 승인받으세요.");
        close(open, "EMERGENCY_HIDDEN", now);
        f.revocationReason = text;
        f.rejectionReason = null;
        f.approvedBy = null;
        f.approvedAt = null;
        change(kind, f, "EMERGENCY_HIDDEN", text, now);
    }

    void revoke(Kind kind, Flow f, String reason, LocalDateTime now) {
        String text = text(reason, REASON_MAX, "철회 까닭");
        if (Set.of("ENDED", "REVOKED").contains(f.status)) throw state("이미 끝난 것입니다.");
        if (breach(kind, f) && now.isBefore(f.startAt.plusDays(30))) throw state("개인정보 유출 공지는 시작 뒤 30일 동안 내릴 수 없습니다.");
        Version open = mapper.findOpen(key(kind, f.id));
        if (open != null) close(open, "REVOKED", now);
        f.revocationReason = text;
        f.rejectionReason = null;
        change(kind, f, "REVOKED", text, now);
    }

    // ---------------------------------------------------------------- 기간이 된 것 (배치)

    boolean open(Kind kind, long id, java.util.function.Supplier<Map<String, Object>> content, LocalDateTime now) {
        Flow f = mapper.lockFlow(kind, id);
        if (f == null || !"SCHEDULED".equals(f.status) || f.startAt.isAfter(now)) return false;
        f.versionStep = 0;
        if (f.endAt != null && !f.endAt.isAfter(now)) {   // 작업이 오래 멈춰 있었다: 보이지 않고 끝난다
            change(kind, f, "ENDED", null, now);
            return true;
        }
        publish(kind, f, content.get(), "WORDING_CHANGE", null, now);
        change(kind, f, "PUBLISHED", null, now);
        return true;
    }

    /** 예약한 때가 됐지만 공개할 수 없다: 승인을 거두고 작성으로 돌려 까닭을 적는다 */
    void refuseOpening(Kind kind, Flow f, String reason, LocalDateTime now) {
        f.versionStep = 0;
        f.approvedBy = null;
        f.approvedAt = null;
        f.rejectionReason = reason;
        change(kind, f, "DRAFT", reason, now);
    }

    /** 공개가 끝난 것과, 고치는 중이어서 앞 버전만 남아 있는데 그 기간이 끝난 것 */
    boolean end(Kind kind, long id, LocalDateTime now) {
        Flow f = mapper.lockFlow(kind, id);
        if (f == null) return false;
        Version open = mapper.findOpen(key(kind, id));
        LocalDateTime until = open == null ? f.endAt : endAt(open);
        if (until == null || until.isAfter(now)) return false;
        if (open != null) close(open, "PERIOD_ENDED", now);
        if ("PUBLISHED".equals(f.status)) {
            f.versionStep = 0;
            change(kind, f, "ENDED", null, now);
        }
        return open != null;
    }

    static LocalDateTime endAt(Version v) {
        JsonNode n = JSON.readTree(v.contentJson).get("endAt");
        return n == null || n.isNull() ? null : LocalDateTime.parse(n.asString());
    }

    // ---------------------------------------------------------------- 게시 버전

    /** 내용이 같으면 새 버전을 만들지 않는다 */
    private void publish(Kind kind, Flow f, Map<String, Object> content, String reason, String detail, LocalDateTime now) {
        String key = key(kind, f.id), json = JSON.writeValueAsString(content);
        Map<String, Object> shown = new LinkedHashMap<>(content);
        shown.remove(DISCOUNT_BASIS);   // 승인할 때마다 다시 계산하는 근거라 내용의 변경이 아니다
        byte[] hash = sha256(JSON.writeValueAsString(shown));
        Version open = mapper.findOpen(key), last = open != null ? open : mapper.findLast(key);
        if (open != null && Arrays.equals(open.contentHash, hash)) return;
        Version v = new Version();
        if (kind == Kind.EXHIBITION) v.exhibitionId = f.id;
        else if (kind == Kind.CONTENT) v.displayContentId = f.id;
        else v.noticeId = f.id;
        v.publishVer = last == null ? 1 : last.publishVer + 1;
        v.publishStartAt = now;
        v.publishChangeReasonCd = last == null ? "INITIAL" : open == null ? "REPUBLISHED" : reason;
        if (open != null) {
            if (reason == null || !REASONS.contains(reason)) throw invalid("바꾼 까닭을 골라 주세요.");
            v.publishChangeReasonCn = detail == null || detail.isBlank() ? null : text(detail, REASON_MAX, "바꾼 내용");
            if ("ERROR_CORRECTION".equals(reason) && v.publishChangeReasonCn == null) throw invalid("무엇을 바로잡았는지 적어 주세요.");
            close(open, "NEW_VERSION", now);
        }
        if (last != null) v.changedItemKeyJson = JSON.writeValueAsString(changed(JSON.readTree(last.contentJson), JSON.readTree(json)));
        v.contentJson = json;
        v.contentSchemaVer = SCHEMA_VERSION;
        v.contentHash = hash;
        v.writtenByAdminUserId = f.writtenBy;
        v.approvedByAdminUserId = f.approvedBy;
        v.approvedAt = f.approvedAt;
        mapper.insertVersion(v);
    }

    private void close(Version v, String reason, LocalDateTime now) {
        LocalDateTime at = now.isBefore(v.publishStartAt) ? v.publishStartAt : now;
        if (mapper.closeVersion(v.displayPublishHistId, at, reason, at.plusMonths(retentionMonths())) == 0) throw state("그사이 다른 처리로 바뀌었습니다. 다시 불러와 주세요.");
    }

    private static List<String> changed(JsonNode before, JsonNode after) {
        TreeSet<String> keys = new TreeSet<>(before.propertyNames());
        keys.addAll(after.propertyNames());
        keys.remove(DISCOUNT_BASIS);
        return keys.stream().filter(k -> !Objects.equals(before.get(k), after.get(k))).toList();
    }

    private int retentionMonths() {
        CodeRows.Value v = codes.find("DISPLAY_POLICY", "PUBLISH_RETENTION_PERIOD");
        return v == null || v.attr1Val == null ? 6 : Math.max(6, Integer.parseInt(v.attr1Val));
    }

    // ----------------------------------------------------------------

    private void change(Kind kind, Flow f, String status, String reason, LocalDateTime now) {
        String before = f.status;
        f.status = status;
        f.statusChangedAt = now;
        save(kind, f, now);
        history.record(kind.table, f.id, "DISPLAY_STATUS_CD", before, status, reason, now);
    }

    private void save(Kind kind, Flow f, LocalDateTime now) {
        Actor by = ActorContext.current();
        if (mapper.saveFlow(kind, f, by.type().name(), by.id(), now) == 0) throw new RowVersionConflictException(kind.table, f.id);
    }

    private static boolean breach(Kind kind, Flow f) {
        return kind == Kind.NOTICE && "PII_BREACH".equals(f.typeCd);
    }

    private static void requireAhead(Flow f, LocalDateTime now) {
        if (f.endAt != null && !f.endAt.isAfter(now)) throw invalid("끝나는 시각이 이미 지났습니다.");
    }

    static String text(String raw, int max, String name) {
        String t = raw == null ? "" : raw.strip();
        if (t.isEmpty()) throw invalid(name + "을(를) 적어 주세요.");
        if (t.codePointCount(0, t.length()) > max) throw invalid(name + "은(는) " + max + "자까지입니다.");
        return t;
    }

    static String optional(String raw, int max, String name) {
        return raw == null || raw.isBlank() ? null : text(raw, max, name);
    }

    static void period(LocalDateTime start, LocalDateTime end, String name) {
        if (end != null && start != null && !end.isAfter(start)) throw invalid(name + "의 끝은 시작보다 뒤여야 합니다.");
    }

    static BusinessException notFound(Kind kind) {
        return new BusinessException(kind.notFound, kind.notFoundMessage);
    }

    static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.DISPLAY_INPUT_INVALID, message);
    }

    static BusinessException state(String message) {
        return new BusinessException(ErrorCode.DISPLAY_STATE_CONFLICT, message);
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 화면의 단추를 켤지. 서버의 처리도 같은 조건을 다시 본다 */
    List<ActionView> actions(Kind kind, Flow f, boolean visible, long adminUserId, List<String> permissions) {
        boolean write = permissions.contains(kind.table + ":WRITE"), approve = permissions.contains(kind.table + ":APPROVE"), keep = breach(kind, f);
        boolean ended = Set.of("ENDED", "REVOKED").contains(f.status);
        List<ActionView> out = new ArrayList<>();
        add(out, "EDIT", write, Set.of("DRAFT", "PUBLISHED", "EMERGENCY_HIDDEN").contains(f.status), null);
        add(out, "REQUEST_REVIEW", write, Set.of("DRAFT", "EMERGENCY_HIDDEN").contains(f.status), null);
        add(out, "REJECT", approve, "IN_REVIEW".equals(f.status), null);
        add(out, "APPROVE", approve, "IN_REVIEW".equals(f.status), "IN_REVIEW".equals(f.status) && wrote(kind, f, adminUserId) ? "SAME_ADMIN" : null);
        add(out, "UNSCHEDULE", write, "SCHEDULED".equals(f.status), null);
        add(out, "EMERGENCY_HIDE", write, visible, keep ? "KEEP_30_DAYS" : null);
        add(out, "REVOKE", write, !ended, keep && now().isBefore(f.startAt.plusDays(30)) ? "KEEP_30_DAYS" : null);
        add(out, "DELETE", write, "DRAFT".equals(f.status) && mapper.findLast(key(kind, f.id)) == null, null);
        return out;
    }

    private static void add(List<ActionView> out, String action, boolean permitted, boolean state, String blocked) {
        out.add(ActionView.of(action, permitted ? null : "NO_PERMISSION", state ? null : "STATE", blocked));
    }

    /** 마지막으로 게시한 내용과 지금 저장된 내용의 다른 칸. 게시한 적이 없으면 null */
    List<String> changedItems(Kind kind, long id, Map<String, Object> content) {
        Version last = mapper.findLast(key(kind, id));
        return last == null ? null : changed(JSON.readTree(last.contentJson), JSON.readTree(JSON.writeValueAsString(content)));
    }

    /** 한 번도 공개하지 않은 작성 상태만 지운다 */
    void delete(Kind kind, Flow f, long adminUserId, LocalDateTime now) {
        if (!"DRAFT".equals(f.status) || mapper.findLast(key(kind, f.id)) != null) throw state("한 번도 공개하지 않은 작성 상태만 지울 수 있습니다.");
        if (mapper.softDelete(kind, f.id, f.rowVer, adminUserId, now) == 0) throw new RowVersionConflictException(kind.table, f.id);
    }

    Map<String, Object> head(Kind kind, Flow f, long adminUserId, List<String> permissions) {
        boolean visible = visible(kind, f.id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rowVersion", f.rowVer);
        out.put("status", f.status);
        out.put("visible", visible);
        out.put("startAt", f.startAt);
        out.put("endAt", f.endAt);
        out.put("rejectionReason", f.rejectionReason);
        out.put("revocationReason", f.revocationReason);
        out.put("writtenByName", mapper.findAdminNm(f.writtenBy));
        out.put("reviewRequestedAt", f.reviewRequestedAt);
        out.put("approvedByName", f.approvedBy == null ? null : mapper.findAdminNm(f.approvedBy));
        out.put("approvedAt", f.approvedAt);
        out.put("actions", actions(kind, f, visible, adminUserId, permissions));
        out.put("history", mapper.findHistory(kind.table, f.id));
        return out;
    }

    List<Map<String, Object>> versions(Kind kind, long id) {
        if (mapper.findFlow(kind, id) == null) throw notFound(kind);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Version v : mapper.findVersions(key(kind, id))) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("version", v.publishVer);
            x.put("startAt", v.publishStartAt);
            x.put("endAt", v.publishEndAt);
            x.put("changeReason", v.publishChangeReasonCd);
            x.put("changeDetail", v.publishChangeReasonCn);
            x.put("changedItems", v.changedItemKeyJson == null ? null : JSON.readValue(v.changedItemKeyJson, Object.class));
            x.put("endReason", v.publishEndReasonCd);
            x.put("writtenByName", v.writtenByNm);
            x.put("approvedByName", v.approvedByNm);
            x.put("approvedAt", v.approvedAt);
            x.put("retainUntilAt", v.retainUntilAt);
            x.put("content", JSON.readValue(v.contentJson, Object.class));
            out.add(x);
        }
        return out;
    }
}
