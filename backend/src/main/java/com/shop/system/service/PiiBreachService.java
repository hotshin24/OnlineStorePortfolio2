package com.shop.system.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.excel.ExcelForm;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.system.mapper.PiiBreachMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 개인정보 유출 대응과 통지 (개인정보 보호법 34조, 시행령 39조·39조의2·39조의3, 알림 NT-31 A, 시스템 SY-44 A, 구현 IM-898 A·IM-899 A, 1차 안정화 STB-99).
 * <ul>
 *   <li>사고 테이블은 두지 않는다 (SY-44 A). 단계마다 관리자 작업 로그 PII_BREACH_RESPONSE 1행, 참고 JSON에 사고 번호·단계·내용.
 *       단계 행이 곧 사고의 상태라서 언제나 업무와 함께 커밋한다(writeWithReasonTogether).
 *       사고 번호 PIB + 인지 일자 8자리 + "-" + 2자리 순번 (같은 날 번호는 이름 잠금으로 한 줄로 매긴다).</li>
 *   <li>상태 셋: 유출 의심 SUSPECTED → 유출 확정 CONFIRMED 또는 유출 아님 NOT_LEAKED. 처음부터 확정으로 등록할 수도 있다.
 *       상태 칸이 없는 예전 사고는 확정으로 본다.</li>
 *   <li>통지 넷: 의심(법 34조 2항, 영 39조의2 2항), 확정(법 34조 1항), 추가(영 39조 2항, 확정 통지를 받은 사람에게 더 확인된 내용),
 *       유출 아님(영 39조의3 3항, 의심 통지를 받고 확정 통지를 받지 않은 사람). 뒤의 둘은 대상을 서버가 정한다.
 *       통지마다 법이 정한 항목이 하나라도 비었거나 문구에 그 항목이 빠졌으면 보내지 않는다.</li>
 *   <li>시각 넷을 따로 남긴다: 처음 안 때 detectedAt, 의심한 때 suspectedAt, 확정한 때 confirmedAt, 추가로 확인한 때 foundAt.
 *       기록한 때(작업 로그의 시각)와 다를 수 있어 담당자가 적는다. 적지 않은 예전 기록은 비워 두고 다른 시각으로 채우지 않는다.</li>
 *   <li>기한: 의심 통지, 확정 통지, 기관 신고 모두 처음 안 때부터 72시간. 확정했다고 다시 세지 않는다
 *       (사용자 지시 2026-12-25 11:54: 확정 시점부터 다시 세는 정책은 정하지 않음, 법 재대조 중). 유출 아님은 즉시.
 *       기한이 지나도 통지는 막지 않는다. 늦은 까닭은 법에 정한 것과 아닌 것을 나눠 받고, 남길 때까지 빠졌다고 알린다 (유출기한-1 A, 12-25 12:08).
 *       추가로 확인한 것(ADDITIONAL_FOUND)은 추가 통지를 보낼 때까지 지금 보내야 하는 일로 남는다 (유출기한-2 A).</li>
 *   <li>통지 대상 (IM-898 A): 회원번호 엑셀과 다운로드 접속 기록(그 대상 회원 전부)을 합친다. 같은 사람에게 같은 통지는 한 번이고,
 *       이미 받은 사람은 대상에서 빠진다. 대상을 올린 뒤 내용이나 상태가 바뀌면 그 대상은 쓸 수 없어 다시 올린다.</li>
 *   <li>발송 (IM-899 A): 담당이 대상을 올리면 최고 관리자가 확인하고 보낸다. 대상을 올린 사람은 보낼 수 없다.
 *       법정 통지라 실패하면 최종 실패 관리자 알림.</li>
 *   <li>그 밖의 단계(홈페이지 게시 시작·종료, 신고, 기한을 넘긴 사유, 종결)는 기록만 남긴다.</li>
 * </ul>
 */
@Service
public class PiiBreachService {

    public static final String MENU = "SYS_PII_BREACH";
    public static final int TARGET_MAX = 100_000;
    public static final int NOTICE_HOURS = 72;
    public static final List<String> EXCEL_HEADERS = List.of("회원번호");
    public static final Set<String> FREE_STEPS = Set.of("POSTING_STARTED", "POSTING_ENDED", "REPORTED", "DELAY_REASON", "ADDITIONAL_FOUND", "CLOSED");
    /** 기관 신고의 늦은 까닭을 적을 때의 대상 이름. 통지는 통지 종류를 쓴다 */
    public static final String REPORT = "REPORT";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    public enum LeakStatus { SUSPECTED, CONFIRMED, NOT_LEAKED }

    /** 늦은 까닭. 긴급한 조치는 확정 통지에만 법이 허락한다 (영 39조 1항 단서). 의심 통지와 신고는 부득이한 사유뿐이다 (영 39조의3 1항, 40조 1항) */
    public enum DelayReason {
        URGENT_ACTION("추가 유출을 막는 긴급한 조치", true), UNAVOIDABLE("천재지변이나 그 밖의 부득이한 사유", true), NOT_LEGAL("법에 정한 까닭이 아님", false);

        public final String label;
        public final boolean legal;

        DelayReason(String label, boolean legal) {
            this.label = label;
            this.legal = legal;
        }

        static List<DelayReason> of(String delayFor) {
            return NoticeKind.CONFIRMED.name().equals(delayFor) ? List.of(values()) : List.of(UNAVOIDABLE, NOT_LEGAL);
        }
    }

    /** 단계 기록 입력. delayFor와 delayReasonCd는 DELAY_REASON, foundAt은 ADDITIONAL_FOUND에서만 */
    public record StepInput(String step, String memo, String delayFor, String delayReasonCd, LocalDateTime foundAt) {}

    /** 통지 내용 한 항목: JSON 키, 알림 변수, 화면 이름, 길이, 연락처를 적는 칸인지 */
    enum Item {
        LEAKED_ITEMS("leakedItems", "유출항목", "유출 항목", 500, false),
        LEAKED_AT("leakedAtDesc", "유출시점", "유출 시점", 200, false),
        CAUSE("causeDesc", "유출경위", "유출 경위", 1000, false),
        SELF_PROTECTION("selfProtectionDesc", "피해최소화방법", "고객이 피해를 줄이는 방법", 1000, true),
        MEASURES("measuresDesc", "대응조치", "대응 조치", 1000, false),
        REMEDY("remedyDesc", "피해구제절차", "피해 구제 절차", 1000, true),
        RIGHTS("rightsDesc", "권리행사방법", "손해배상·분쟁조정 등 권리와 행사 방법", 1000, true),
        CONTACT("contactDesc", "문의처", "신고·상담 부서와 연락처", 200, true),
        ADDITIONAL("additionalDesc", "추가확인내용", "추가로 확인된 내용", 1000, false),
        RESULT("resultDesc", "확인결과", "유출이 아니라고 확인한 결과", 1000, false);

        final String key;
        final String variable;
        final String label;
        final int max;
        final boolean contactAllowed;

        Item(String key, String variable, String label, int max, boolean contactAllowed) {
            this.key = key;
            this.variable = variable;
            this.label = label;
            this.max = max;
            this.contactAllowed = contactAllowed;
        }
    }

    /** 등록할 때와 통지 내용을 고칠 때 적는 항목 (추가 확인 내용과 확인 결과는 그 통지를 올릴 때 적는다) */
    private static final List<Item> CONTENT = List.of(Item.LEAKED_ITEMS, Item.LEAKED_AT, Item.CAUSE, Item.SELF_PROTECTION, Item.MEASURES, Item.REMEDY, Item.RIGHTS, Item.CONTACT);

    /** 통지 종류: 알림 종류, 법이 정한 필수 항목 */
    public enum NoticeKind {
        /** 법 34조 2항, 영 39조의2 2항 (손해배상·분쟁조정 6호는 의심 통지의 항목이 아니다. 확정되면 추가로 알린다는 말은 문구에 고정) */
        SUSPECTED(NotificationType.SYS_PII_BREACH_SUSPECTED, "유출 의심 통지",
                Item.LEAKED_ITEMS, Item.LEAKED_AT, Item.CAUSE, Item.SELF_PROTECTION, Item.MEASURES, Item.REMEDY, Item.CONTACT),
        /** 법 34조 1항 1~6호 */
        CONFIRMED(NotificationType.SYS_PII_BREACH_NOTICE, "유출 확정 통지",
                Item.LEAKED_ITEMS, Item.LEAKED_AT, Item.CAUSE, Item.SELF_PROTECTION, Item.MEASURES, Item.REMEDY, Item.RIGHTS, Item.CONTACT),
        /** 영 39조 2항 */
        ADDITIONAL(NotificationType.SYS_PII_BREACH_ADDITIONAL, "추가 통지", Item.ADDITIONAL, Item.SELF_PROTECTION, Item.CONTACT),
        /** 영 39조의3 3항 */
        NOT_LEAKED(NotificationType.SYS_PII_BREACH_NOT_LEAKED, "유출 아님 통지", Item.RESULT, Item.CONTACT);

        final NotificationType type;
        public final String label;
        final List<Item> required;

        NoticeKind(NotificationType type, String label, Item... required) {
            this.type = type;
            this.label = label;
            this.required = List.of(required);
        }

        /** 대상을 올리지 않고 앞서 통지받은 사람으로 서버가 정하는 종류 */
        boolean automaticTargets() {
            return this == ADDITIONAL || this == NOT_LEAKED;
        }
    }

    /** 통지 내용 (법 34조 1항 1~6호). 빈 칸은 null */
    public record Content(String leakedItems, String leakedAtDesc, String causeDesc, String selfProtectionDesc, String measuresDesc,
                          String remedyDesc, String rightsDesc, String contactDesc) {
        String of(Item i) {
            return switch (i) {
                case LEAKED_ITEMS -> leakedItems;
                case LEAKED_AT -> leakedAtDesc;
                case CAUSE -> causeDesc;
                case SELF_PROTECTION -> selfProtectionDesc;
                case MEASURES -> measuresDesc;
                case REMEDY -> remedyDesc;
                case RIGHTS -> rightsDesc;
                case CONTACT -> contactDesc;
                default -> null;
            };
        }
    }

    /** 사고 등록 입력. leakStatus는 SUSPECTED나 CONFIRMED, judgedAt은 그렇게 판단한 때, 담당자를 비우면 등록한 관리자 */
    public record Incident(LocalDateTime detectedAt, String leakStatus, LocalDateTime judgedAt, String title, Long responsibleAdminUserId, Content content) {}

    public record Registered(String incidentNo, long adminActionLogId, LocalDateTime registeredAt) {}

    /** 통지 대상 올리기 입력. includeSuspected는 확정 통지에 의심 통지를 받은 사람을 모두 넣을 때, noticeDesc는 추가 확인 내용이나 확인 결과,
     *  foundAt은 추가 통지에서 그 내용을 확인한 때, allConfirmedSent는 확정된 사고에서 유출 아님을 올릴 때 "유출된 사람에게 확정 통지를 모두 보냈음"을 담당자가 밝히는 것 */
    public record NoticeRequest(String kind, byte[] excel, List<Long> downloadAccessLogIds, boolean includeSuspected, String noticeDesc, LocalDateTime foundAt, boolean allConfirmedSent) {}

    public record Requested(String incidentNo, long adminActionLogId, String kind, int targetCnt, int alreadyNotifiedCnt, int unreachableCnt, List<String> unknownMemberNos) {}

    public record Sent(String incidentNo, long adminActionLogId, String kind, int requestedCnt) {}

    /** 올려 둔 대상. usable이 거짓이면 그 뒤 내용이나 상태가 바뀌어 다시 올려야 한다 */
    public record Pending(long noticeRequestLogId, String kind, int targetCnt, int unreachableCnt, long requestedBy, boolean usable) {}

    /** 통지 기한. sentAt이 있으면 처음 보낸 시각 */
    public record Due(String kind, LocalDateTime dueAt, LocalDateTime sentAt, boolean overdue) {}

    /** 보낸 통지 하나와 받은 결과(회원마다 마지막 시도 기준, 건수만) */
    public record Notice(int noticeSn, String kind, LocalDateTime sentAt, long sentBy, int requestedCnt, long deliveredCnt, long waitingCnt, long failedCnt) {}

    public record Detail(String incidentNo, String leakStatus, LocalDateTime detectedAt, LocalDateTime suspectedAt, LocalDateTime confirmedAt, LocalDateTime lastFoundAt, Long responsibleAdminUserId, String responsibleAdminNm,
                         Map<String, String> content, Map<String, List<String>> missingItems, List<String> allowedKinds, Pending pending, List<Due> dues,
                         LocalDateTime reportDueAt, LocalDateTime reportedAt, List<Notice> notices, int awaitingResultCnt, Map<String, String> delayReasons, List<String> delayReasonMissing, boolean closed,
                         List<Map<String, Object>> steps) {}

    private final PiiBreachMapper mapper;
    private final ActionLogWriter actionLog;
    private final NotificationService notifications;
    private final NamedLock locks;
    private final Clock clock;

    public PiiBreachService(PiiBreachMapper mapper, ActionLogWriter actionLog, NotificationService notifications, NamedLock locks, Clock clock) {
        this.mapper = mapper;
        this.actionLog = actionLog;
        this.notifications = notifications;
        this.locks = locks;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 조회

    /** 목록. 끝나지 않은 사고에는 상태, 담당자, 아직 지키지 않은 가장 이른 기한을 붙인다 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> rows = mapper.incidents(200);
        for (Map<String, Object> r : rows) {
            State s = state((String) r.get("incidentNo"));
            r.put("leakStatus", s.status.name());
            r.put("responsibleAdminUserId", s.responsibleId);
            r.put("responsibleAdminNm", s.responsibleId == null ? null : mapper.adminName(s.responsibleId));
            r.put("closed", s.closed);
            Due d = s.closed ? null : dues(s).stream().filter(x -> x.sentAt() == null).findFirst().orElse(null);
            r.put("nextDueKind", d == null ? null : d.kind());
            r.put("nextDueAt", d == null ? null : d.dueAt());
            r.put("overdue", d != null && d.overdue());
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public Detail detail(String incidentNo) {
        State s = state(incidentNo);
        Map<String, List<String>> missing = new LinkedHashMap<>();
        for (NoticeKind k : List.of(NoticeKind.SUSPECTED, NoticeKind.CONFIRMED))
            if (allowed(s, k)) missing.put(k.name(), missing(k, s.content, null));
        List<Notice> notices = new ArrayList<>();
        for (Round r : s.rounds) {
            Map<String, Object> c = mapper.noticeResults(sendKeyPrefix(r.kind, incidentNo, r.sn));
            // 같은 종류를 나눠 보냈으면 그 종류 전체의 결과다 (발송 키에 차수가 없어 사람마다 한 번)
            notices.add(new Notice(r.sn, r.kind.name(), r.sentAt, r.sentBy, r.requestedCnt, num(c, "delivered"), num(c, "waiting"), num(c, "failed")));
        }
        List<Map<String, Object>> steps = new ArrayList<>();
        for (Map<String, Object> x : s.steps) {
            Map<String, Object> y = new LinkedHashMap<>(x);
            ObjectNode ref = (ObjectNode) JSON.readTree((String) x.get("referenceJson"));
            JsonNode ids = ref.remove("targetMemberIds");   // 화면에는 건수만
            if (ids != null) ref.put("targetCnt", ids.size());
            y.put("referenceJson", JSON.writeValueAsString(ref));
            steps.add(y);
        }
        List<String> kinds = new ArrayList<>();
        for (NoticeKind k : NoticeKind.values()) if (allowed(s, k)) kinds.add(k.name());
        Pending p = s.pending == null ? null : new Pending(s.pending.logId, s.pending.kind.name(), s.pending.targets.size(), s.pending.unreachable, s.pending.requestedBy, s.pending.usable);
        return new Detail(incidentNo, s.status.name(), s.detectedAt, s.suspectedAt, s.confirmedAt, s.lastFoundAt, s.responsibleId, s.responsibleId == null ? null : mapper.adminName(s.responsibleId),
                s.content, missing, kinds, p, dues(s), s.status == LeakStatus.CONFIRMED ? s.detectedAt.plusHours(NOTICE_HOURS) : null, s.reportedAt,
                notices, awaiting(s).size(), s.delayReasons, delayReasonMissing(s), s.closed, steps);
    }

    /** 담당자로 고를 수 있는 관리자: 이 메뉴의 쓰기나 승인 권한이 지금 있는 사용 중 관리자 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> responsibleOptions() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Long id : responsibleIds()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("adminUserId", id);
            m.put("adminNm", mapper.adminName(id));
            out.add(m);
        }
        return out;
    }

    // ---------------------------------------------------------------- 단계 기록

    /** 사고 등록 (인지 단계). 상태에 맞는 법정 항목이 모두 있어야 한다 */
    @Transactional
    public Registered register(long adminUserId, Incident in, String ip) {
        LocalDateTime now = now();
        if (in == null || in.detectedAt() == null || in.detectedAt().isAfter(now)) throw invalid("안 시각은 지금이나 그 전이어야 합니다.");
        LeakStatus status = "SUSPECTED".equals(in.leakStatus()) ? LeakStatus.SUSPECTED : "CONFIRMED".equals(in.leakStatus()) ? LeakStatus.CONFIRMED : null;
        if (status == null) throw invalid("상태는 유출 의심이나 유출 확정 중 하나입니다.");
        String title = noPersonalInfo(need(in.title(), "사고 제목", 100), "사고 제목", false);
        Map<String, String> content = content(in.content(), kindOf(status));
        long responsible = in.responsibleAdminUserId() == null ? adminUserId : in.responsibleAdminUserId();
        if (responsible != adminUserId) requireResponsible(responsible);
        LocalDateTime detectedAt = in.detectedAt().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime judgedAt = judged(in.judgedAt(), detectedAt, status == LeakStatus.SUSPECTED ? "의심한 때" : "확정한 때");
        String prefix = "PIB" + detectedAt.format(DAY) + "-";
        locks.lock(List.of("PII_BREACH_NO:" + prefix));
        int seq = mapper.maxSeqOfDay(prefix) + 1;
        if (seq > 99) throw invalid("같은 날 사고 번호는 99개까지입니다.");
        String no = prefix + String.format("%02d", seq);
        Map<String, Object> ref = ref(no, "DETECTED");
        ref.put("detectedDt", detectedAt.toLocalDate().toString());
        ref.put("detectedAt", detectedAt.toString());
        ref.put("leakStatus", status.name());
        ref.put(status == LeakStatus.SUSPECTED ? "suspectedAt" : "confirmedAt", judgedAt.toString());
        ref.put("responsibleAdminUserId", responsible);
        ref.put("title", title);
        ref.putAll(content);
        LocalDateTime at = now();
        long id = write(adminUserId, ref, "유출 사고 등록 " + no + ": " + cut(title, 100), ip, at);
        return new Registered(no, id, at);
    }

    /** 통지 내용 채우기·고치기. 적은 칸만 바뀌고, 올려 둔 대상은 다시 올려야 한다 */
    @Transactional
    public long updateContent(long adminUserId, String incidentNo, Content in, String ip) {
        State s = lockOpen(incidentNo);
        Map<String, Object> ref = ref(incidentNo, "CONTENT_UPDATED");
        for (Item i : CONTENT) {
            String v = in == null ? null : in.of(i);
            if (v == null) continue;
            v = noPersonalInfo(need(v, i.label, i.max), i.label, i.contactAllowed);
            if (!v.equals(s.content.get(i.key))) ref.put(i.key, v);
        }
        if (ref.size() == 2) throw invalid("바뀐 항목이 없습니다.");
        return write(adminUserId, ref, "유출 통지 내용 수정 " + incidentNo + ": " + (ref.size() - 2) + "개 항목", ip, now());
    }

    /** 의심 → 확정 또는 유출 아님. judgedAt은 그렇게 판단한 때. 확정해도 기한은 처음 안 때부터 그대로다 */
    @Transactional
    public long changeStatus(long adminUserId, String incidentNo, String to, LocalDateTime judgedAt, String memo, String ip) {
        State s = lockOpen(incidentNo);
        if (s.status != LeakStatus.SUSPECTED) throw conflict("유출 의심인 사고만 확정하거나 유출 아님으로 바꿀 수 있습니다.");
        if (!"CONFIRMED".equals(to) && !"NOT_LEAKED".equals(to)) throw invalid("바꿀 상태는 유출 확정이나 유출 아님입니다.");
        Map<String, Object> ref = ref(incidentNo, "STATUS_CHANGED");
        boolean confirmed = "CONFIRMED".equals(to);
        LocalDateTime at = judged(judgedAt, s.suspectedAt == null ? s.detectedAt : s.suspectedAt, confirmed ? "확정한 때" : "유출 아님을 확인한 때");
        ref.put("leakStatus", to);
        ref.put(confirmed ? "confirmedAt" : "notLeakedAt", at.toString());
        ref.put("memo", noPersonalInfo(need(memo, "판단 근거", 1000), "판단 근거", false));
        return write(adminUserId, ref, "유출 상태 변경 " + incidentNo + ": " + (confirmed ? "유출 확정" : "유출 아님"), ip, now());
    }

    @Transactional
    public long assign(long adminUserId, String incidentNo, long responsibleAdminUserId, String ip) {
        State s = lockOpen(incidentNo);
        requireResponsible(responsibleAdminUserId);
        if (s.responsibleId != null && s.responsibleId == responsibleAdminUserId) throw invalid("이미 담당자입니다.");
        Map<String, Object> ref = ref(incidentNo, "ASSIGNED");
        ref.put("responsibleAdminUserId", responsibleAdminUserId);
        return write(adminUserId, ref, "유출 대응 담당자 변경 " + incidentNo, ip, now());
    }

    /** 통지 대상 올리기 (통지 요청 단계). 다시 올리면 마지막 요청이 대상이다 */
    @Transactional
    public Requested request(long adminUserId, String incidentNo, NoticeRequest in, String ip) {
        State s = lockOpen(incidentNo);
        NoticeKind kind = kind(in.kind());
        requireAllowed(s, kind);
        // 확정 통지를 나눠 보내는 중이면 실제로 유출된 사람이 "유출되지 않았습니다"를 받을 수 있다. 되돌릴 수 없어 담당자가 밝히게 한다
        boolean affirm = kind == NoticeKind.NOT_LEAKED && s.status == LeakStatus.CONFIRMED;
        if (affirm && !in.allConfirmedSent())
            throw conflict("유출이 확정된 회원에게 확정 통지를 모두 보냈는지 확인해 주세요. 확정 통지를 받지 않은 " + awaiting(s).size() + "명에게 유출되지 않았다고 알리게 됩니다.");
        Item extraItem = kind == NoticeKind.ADDITIONAL ? Item.ADDITIONAL : kind == NoticeKind.NOT_LEAKED ? Item.RESULT : null;
        String extra = extraItem == null ? null : noPersonalInfo(need(in.noticeDesc(), extraItem.label, extraItem.max), extraItem.label, false);
        LocalDateTime foundAt = kind == NoticeKind.ADDITIONAL ? judged(in.foundAt(), s.detectedAt, "추가로 확인한 때") : null;
        requireComplete(kind, s.content, extra);
        requireSendable(kind, variables(incidentNo, kind, s.content, extra));   // 보낼 때 막힐 글이면 대상을 올릴 때 미리 알린다
        TreeSet<Long> ids = new TreeSet<>();
        List<String> unknown = new ArrayList<>();
        if (kind == NoticeKind.ADDITIONAL) ids.addAll(s.notified(NoticeKind.CONFIRMED));
        else if (kind == NoticeKind.NOT_LEAKED) {
            ids.addAll(awaiting(s));
            ids.removeAll(s.confirmedListed);   // 확정 대상으로 올렸으나 아직 보내지 않은 사람에게 "유출되지 않았습니다"가 가지 않게
        }
        else {
            uploaded(in.excel(), ids, unknown);
            if (in.downloadAccessLogIds() != null)
                for (Long a : new TreeSet<>(in.downloadAccessLogIds())) {
                    List<Long> subjects = mapper.downloadSubjects(a);
                    if (subjects.isEmpty()) throw invalid("대상 회원이 있는 다운로드 접속 기록이 아닙니다: " + a);
                    ids.addAll(subjects);
                }
            if (kind == NoticeKind.CONFIRMED && in.includeSuspected()) ids.addAll(s.notified(NoticeKind.SUSPECTED));
        }
        int before = ids.size();
        if (kind != NoticeKind.ADDITIONAL) ids.removeAll(s.notified(kind));
        if (ids.isEmpty() && kind == NoticeKind.NOT_LEAKED) throw conflict("남은 회원이 모두 확정 통지 대상으로 올라가 있습니다. 확정 통지를 먼저 보내 주세요.");
        if (ids.isEmpty()) throw invalid(before > 0 ? "올린 사람 모두에게 이 통지를 이미 보냈습니다. 실패한 사람은 홈페이지 게시로 알려야 합니다." : "통지 대상이 없습니다. 회원번호 엑셀이나 다운로드 기록을 골라 주세요.");
        if (ids.size() > TARGET_MAX) throw invalid("통지 대상은 " + TARGET_MAX + "명까지입니다.");
        Map<String, Object> ref = ref(incidentNo, "NOTICE_REQUESTED");
        ref.put("noticeKind", kind.name());
        if (extra != null) ref.put(extraItem.key, extra);
        if (foundAt != null) ref.put("foundAt", foundAt.toString());
        if (affirm) ref.put("allConfirmedSent", true);
        ref.put("downloadAccessLogIds", in.downloadAccessLogIds() == null || kind.automaticTargets() ? List.of() : in.downloadAccessLogIds());
        ref.put("unknownMemberNos", unknown);
        int unreachable = 0;
        for (List<Long> part : chunks(new ArrayList<>(ids))) unreachable += mapper.unreachableMembers(part);
        ref.put("unreachableCnt", unreachable);
        ref.put("alreadyNotifiedCnt", before - ids.size());
        ref.put("targetMemberIds", ids);
        long id = write(adminUserId, ref, kind.label + " 요청 " + incidentNo + ": 대상 " + ids.size() + "명 (" + cut(s.title, 60) + ")", ip, now());
        return new Requested(incidentNo, id, kind.name(), ids.size(), before - ids.size(), unreachable, unknown);
    }

    /** 발송 (최고 관리자, 대상을 올린 사람이 아님). 화면에서 본 대상과 지금 대상이 같을 때만 */
    @Transactional
    public Sent send(long adminUserId, String incidentNo, long seenNoticeRequestLogId, int seenTargetCnt, String ip) {
        State s = lockOpen(incidentNo);
        Request p = s.pending;
        if (p == null) throw conflict("통지 대상을 먼저 올려야 합니다.");
        if (!p.usable) throw conflict("대상을 올린 뒤 통지 내용이나 상태가 바뀌었습니다. 대상을 다시 올려 주세요.");
        if (p.requestedBy == adminUserId) throw new BusinessException(ErrorCode.ADMIN_SELF_CHANGE, "대상을 올린 관리자는 보낼 수 없습니다. 다른 최고 관리자가 확인하고 보냅니다.");
        if (p.logId != seenNoticeRequestLogId || p.targets.size() != seenTargetCnt) throw conflict("화면을 연 뒤 대상을 다시 올렸습니다. 지금 " + p.targets.size() + "명");
        requireAllowed(s, p.kind);
        requireComplete(p.kind, s.content, p.extra);
        Map<String, String> vars = variables(incidentNo, p.kind, s.content, p.extra);
        requireSendable(p.kind, vars);
        int sn = s.rounds.size() + 1;
        for (long memberId : p.targets)
            notifications.request(p.kind.type, Recipient.member(memberId), sendKeyPrefix(p.kind, incidentNo, sn) + memberId, "MBR_MEMBER", memberId, vars);
        Map<String, Object> ref = ref(incidentNo, "NOTICE_SENT");
        ref.put("noticeKind", p.kind.name());
        ref.put("noticeSn", sn);
        ref.put("noticeRequestLogId", p.logId);
        ref.put("requestedCnt", p.targets.size());
        if (dues(s).stream().anyMatch(d -> d.kind().equals(p.kind.name()) && d.sentAt() == null && d.overdue()) && LATE_KINDS.contains(p.kind)) ref.put("late", true);
        long id = write(adminUserId, ref, p.kind.label + " 발송 " + incidentNo + ": " + p.targets.size() + "명", ip, now());
        return new Sent(incidentNo, id, p.kind.name(), p.targets.size());
    }

    /** 게시 시작·종료, 신고, 기한을 넘긴 사유, 종결 기록 */
    @Transactional
    public long step(long adminUserId, String incidentNo, StepInput in, String ip) {
        if (in == null || in.step() == null || !FREE_STEPS.contains(in.step())) throw invalid("단계는 " + FREE_STEPS + " 중 하나입니다.");
        State s = lockOpen(incidentNo);
        Map<String, Object> ref = ref(incidentNo, in.step());
        if ("DELAY_REASON".equals(in.step())) {
            if (in.delayFor() == null || !List.of(NoticeKind.SUSPECTED.name(), NoticeKind.CONFIRMED.name(), REPORT).contains(in.delayFor())) throw invalid("무엇이 늦었는지 골라 주세요: 의심 통지, 확정 통지, 기관 신고.");
            DelayReason r = DelayReason.of(in.delayFor()).stream().filter(x -> x.name().equals(in.delayReasonCd())).findFirst().orElse(null);
            if (r == null) throw invalid("이 일에 쓸 수 있는 늦은 까닭이 아닙니다: " + String.join(", ", DelayReason.of(in.delayFor()).stream().map(x -> x.label).toList()));
            ref.put("delayFor", in.delayFor());
            ref.put("delayReasonCd", r.name());
        }
        if ("ADDITIONAL_FOUND".equals(in.step())) {
            if (s.firstSent(NoticeKind.CONFIRMED) == null) throw conflict("확정 통지를 아직 보내지 않았습니다. 새로 확인한 것은 통지 내용을 고쳐 확정 통지에 함께 담아 주세요.");
            ref.put("foundAt", judged(in.foundAt(), s.detectedAt, "추가로 확인한 때").toString());
        }
        ref.put("memo", noPersonalInfo(need(in.memo(), "내용", 1000), "내용", !"ADDITIONAL_FOUND".equals(in.step())));
        return write(adminUserId, ref, "유출 대응 " + incidentNo + " " + in.step(), ip, now());
    }

    // ---------------------------------------------------------------- 단계 기록에서 지금 상태 만들기

    private static final class Request {
        long logId;
        NoticeKind kind;
        TreeSet<Long> targets;
        long requestedBy;
        String extra;
        int unreachable;
        boolean usable;
    }

    private record Round(int sn, NoticeKind kind, Set<Long> members, LocalDateTime sentAt, long sentBy, int requestedCnt) {}

    private static final class State {
        List<Map<String, Object>> steps;
        String title;
        LeakStatus status;
        LocalDateTime detectedAt;
        LocalDateTime suspectedAt;
        LocalDateTime confirmedAt;
        LocalDateTime notLeakedAt;
        LocalDateTime lastFoundAt;
        LocalDateTime reportedAt;
        Long responsibleId;
        boolean closed;
        /** 늦은 일(의심 통지, 확정 통지, 신고)마다 마지막에 적은 까닭 */
        final Map<String, String> delayReasons = new LinkedHashMap<>();
        /** 추가 통지로 아직 알리지 않은 것 가운데 가장 먼저 확인한 때 */
        LocalDateTime openFoundAt;
        final Map<String, String> content = new LinkedHashMap<>();
        final List<Round> rounds = new ArrayList<>();
        Request pending;
        /** 확정 통지 대상으로 한 번이라도 올라간 회원 (보내지 않았어도) */
        final Set<Long> confirmedListed = new HashSet<>();

        Set<Long> notified(NoticeKind k) {
            Set<Long> out = new HashSet<>();
            for (Round r : rounds) if (r.kind == k) out.addAll(r.members);
            return out;
        }

        LocalDateTime firstSent(NoticeKind k) {
            return rounds.stream().filter(r -> r.kind == k).map(Round::sentAt).findFirst().orElse(null);
        }
    }

    /** 단계 행을 오래된 순으로 읽어 지금 상태를 만든다. STB-99 전에 남은 행(상태·통지 종류·안 시각이 없음)은 확정 통지로 읽는다 */
    private State state(String incidentNo) {
        if (incidentNo == null || !incidentNo.matches("PIB[0-9]{8}-[0-9]{2}")) throw invalid("사고 번호 형식은 PIB + 8자리 + - + 2자리입니다.");
        State s = new State();
        s.steps = mapper.stepsOf(incidentNo);
        for (Map<String, Object> x : s.steps) {
            JsonNode ref = JSON.readTree((String) x.get("referenceJson"));
            LocalDateTime at = at(x.get("loggedAt"));
            long by = ((Number) x.get("adminUserId")).longValue();
            switch ((String) x.get("step")) {
                case "DETECTED" -> {
                    s.title = text(ref, "title");
                    s.status = "SUSPECTED".equals(text(ref, "leakStatus")) ? LeakStatus.SUSPECTED : LeakStatus.CONFIRMED;
                    String t = text(ref, "detectedAt");
                    s.detectedAt = t == null ? LocalDate.parse(text(ref, "detectedDt")).atStartOfDay() : LocalDateTime.parse(t);
                    s.suspectedAt = time(ref, "suspectedAt");
                    s.confirmedAt = time(ref, "confirmedAt");
                    s.responsibleId = ref.hasNonNull("responsibleAdminUserId") ? ref.get("responsibleAdminUserId").asLong() : by;
                    putContent(s, ref);
                }
                case "CONTENT_UPDATED" -> {
                    putContent(s, ref);
                    if (s.pending != null) s.pending.usable = false;
                }
                case "STATUS_CHANGED" -> {
                    s.status = LeakStatus.valueOf(text(ref, "leakStatus"));
                    if (s.status == LeakStatus.CONFIRMED) s.confirmedAt = time(ref, "confirmedAt");
                    else s.notLeakedAt = time(ref, "notLeakedAt");
                    if (s.pending != null) s.pending.usable = false;
                }
                case "ASSIGNED" -> s.responsibleId = ref.get("responsibleAdminUserId").asLong();
                case "NOTICE_REQUESTED" -> {
                    Request r = new Request();
                    r.logId = ((Number) x.get("adminActionLogId")).longValue();
                    r.kind = kindIn(ref);
                    r.targets = new TreeSet<>();
                    for (JsonNode m : ref.get("targetMemberIds")) r.targets.add(m.asLong());
                    if (r.kind == NoticeKind.CONFIRMED) s.confirmedListed.addAll(r.targets);
                    r.requestedBy = by;
                    found(s, time(ref, "foundAt"));
                    r.extra = r.kind == NoticeKind.ADDITIONAL ? text(ref, Item.ADDITIONAL.key) : text(ref, Item.RESULT.key);
                    r.unreachable = ref.hasNonNull("unreachableCnt") ? ref.get("unreachableCnt").asInt() : 0;
                    r.usable = true;
                    s.pending = r;
                }
                case "NOTICE_SENT" -> {
                    Set<Long> members = s.pending == null ? Set.of() : s.pending.targets;
                    s.rounds.add(new Round(s.rounds.size() + 1, kindIn(ref), members, at, by, ref.get("requestedCnt").asInt()));
                    if (kindIn(ref) == NoticeKind.ADDITIONAL) s.openFoundAt = null;
                    s.pending = null;
                }
                case "ADDITIONAL_FOUND" -> {
                    found(s, time(ref, "foundAt"));
                    if (s.pending != null && s.pending.kind == NoticeKind.ADDITIONAL) s.pending.usable = false;   // 올려 둔 글에 새로 확인한 것이 없다
                }
                case "REPORTED" -> { if (s.reportedAt == null) s.reportedAt = at; }
                case "DELAY_REASON" -> s.delayReasons.put(text(ref, "delayFor"), text(ref, "delayReasonCd"));
                case "CLOSED" -> s.closed = true;
                default -> { }
            }
        }
        if (s.status == null) throw new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 사고 번호입니다: " + incidentNo);
        return s;
    }

    private static void found(State s, LocalDateTime at) {
        if (at == null) return;
        s.lastFoundAt = at;
        if (s.openFoundAt == null || at.isBefore(s.openFoundAt)) s.openFoundAt = at;
    }

    private static void putContent(State s, JsonNode ref) {
        for (Item i : CONTENT) {
            String v = text(ref, i.key);
            if (v != null) s.content.put(i.key, v);
        }
    }

    /** 의심 통지를 받고 확정 통지도 유출 아님 통지도 아직 받지 못한 사람 */
    private static Set<Long> awaiting(State s) {
        Set<Long> out = s.notified(NoticeKind.SUSPECTED);
        out.removeAll(s.notified(NoticeKind.CONFIRMED));
        out.removeAll(s.notified(NoticeKind.NOT_LEAKED));
        return out;
    }

    private static boolean allowed(State s, NoticeKind k) {
        if (s.closed) return false;
        return switch (k) {
            case SUSPECTED -> s.status == LeakStatus.SUSPECTED;
            case CONFIRMED -> s.status == LeakStatus.CONFIRMED;
            case ADDITIONAL -> s.status == LeakStatus.CONFIRMED && s.firstSent(NoticeKind.CONFIRMED) != null;
            // 확정된 사고에서는 확정 통지를 먼저 보낸 뒤, 의심 통지만 받고 남은 사람에게
            case NOT_LEAKED -> !awaiting(s).isEmpty() && (s.status == LeakStatus.NOT_LEAKED || (s.status == LeakStatus.CONFIRMED && s.firstSent(NoticeKind.CONFIRMED) != null));
        };
    }

    private static void requireAllowed(State s, NoticeKind k) {
        if (!allowed(s, k)) throw conflict("지금 이 사고에서는 " + k.label + "를 보낼 수 없습니다.");
    }

    /** 기한은 모두 처음 안 때부터 72시간. 확정하거나 의심 통지를 보냈다고 다시 세지 않는다. 유출 아님이 되면 의심 통지의 기한은 없어진다 */
    private List<Due> dues(State s) {
        List<Due> out = new ArrayList<>();
        LocalDateTime now = now();
        LocalDateTime dueAt = s.detectedAt.plusHours(NOTICE_HOURS), sus = s.firstSent(NoticeKind.SUSPECTED);
        if (s.status == LeakStatus.SUSPECTED || sus != null) out.add(due(NoticeKind.SUSPECTED, dueAt, sus, now));
        if (s.status == LeakStatus.CONFIRMED) out.add(due(NoticeKind.CONFIRMED, dueAt, s.firstSent(NoticeKind.CONFIRMED), now));
        if (s.notLeakedAt != null && sus != null) out.add(due(NoticeKind.NOT_LEAKED, s.notLeakedAt, s.firstSent(NoticeKind.NOT_LEAKED), now));
        if (s.openFoundAt != null) out.add(due(NoticeKind.ADDITIONAL, s.openFoundAt, null, now));   // 72시간이 아니라 확인한 즉시 (영 39조 2항)
        return out;
    }

    private static Due due(NoticeKind k, LocalDateTime dueAt, LocalDateTime sentAt, LocalDateTime now) {
        return new Due(k.name(), dueAt, sentAt, (sentAt == null ? now : sentAt).isAfter(dueAt));
    }

    // ---------------------------------------------------------------- 도우미

    /** 한 사고의 단계는 한 줄로: 보내는 사이에 올린 대상이나 바꾼 내용이 통지 없이 지나가지 않게 */
    private State lockOpen(String incidentNo) {
        locks.lock(List.of("PII_BREACH_SEND:" + incidentNo));
        State s = state(incidentNo);
        if (s.closed) throw conflict("종결한 사고입니다.");
        return s;
    }

    private long write(long adminUserId, Map<String, Object> ref, String reason, String ip, LocalDateTime at) {
        return actionLog.writeWithReasonTogether(adminUserId, "PII_BREACH_RESPONSE", MENU, ip, JSON.writeValueAsString(ref), reason, at);
    }

    private static Map<String, Object> ref(String incidentNo, String step) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("incidentNo", incidentNo);
        ref.put("step", step);
        return ref;
    }

    /** 확정 통지는 예전 키 그대로라 STB-99 전에 받은 사람도 다시 받지 않는다. 추가 통지만 차수를 넣는다 */
    private static String sendKeyPrefix(NoticeKind k, String incidentNo, int sn) {
        return k.type.name() + ":" + incidentNo + ":" + (k == NoticeKind.ADDITIONAL ? sn + ":" : "");
    }

    private void uploaded(byte[] excel, TreeSet<Long> ids, List<String> unknown) {
        if (excel == null || excel.length == 0) return;
        Set<String> nos = new LinkedHashSet<>();
        List<ExcelForm.RowError> errors = new ArrayList<>();
        for (ExcelForm.Line l : ExcelForm.read(excel, EXCEL_HEADERS, TARGET_MAX)) {
            String no = l.get(0) == null ? "" : l.get(0).strip().toUpperCase();
            if (no.isEmpty()) errors.add(new ExcelForm.RowError(l.rowNo(), "회원번호가 비었습니다."));
            else if (!no.matches("M[0-9]{10}")) errors.add(new ExcelForm.RowError(l.rowNo(), "회원번호 모양(M과 숫자 10자리)이 아닙니다."));   // 값은 적지 않는다: 잘못 붙인 이메일이나 전화번호가 기록에 남지 않게
            else nos.add(no);
        }
        ExcelForm.rejectIfAny(errors);
        Map<String, Long> found = new LinkedHashMap<>();
        for (List<String> part : chunks(new ArrayList<>(nos)))
            for (Map<String, Object> m : mapper.memberIds(part)) found.put((String) m.get("memberNo"), ((Number) m.get("memberId")).longValue());
        for (String n : nos) {
            Long id = found.get(n);
            if (id == null) unknown.add(n); else ids.add(id);
        }
    }

    private static NoticeKind kindOf(LeakStatus s) {
        return s == LeakStatus.SUSPECTED ? NoticeKind.SUSPECTED : NoticeKind.CONFIRMED;
    }

    private static NoticeKind kind(String v) {
        for (NoticeKind k : NoticeKind.values()) if (k.name().equals(v)) return k;
        throw invalid("통지 종류는 의심, 확정, 추가, 유출 아님 중 하나입니다.");
    }

    private static NoticeKind kindIn(JsonNode ref) {
        String k = text(ref, "noticeKind");
        return k == null ? NoticeKind.CONFIRMED : NoticeKind.valueOf(k);
    }

    /** 적은 칸은 모두 검사하고, 그 통지에 필요한 칸이 비면 거절 */
    private static Map<String, String> content(Content in, NoticeKind k) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Item i : CONTENT) {
            String v = in == null ? null : in.of(i);
            if (!k.required.contains(i) && (v == null || v.isBlank())) continue;
            out.put(i.key, noPersonalInfo(need(v, i.label, i.max), i.label, i.contactAllowed));
        }
        return out;
    }

    private static List<String> missing(NoticeKind k, Map<String, String> content, String extra) {
        List<String> out = new ArrayList<>();
        for (Item i : k.required) {
            String v = i == Item.ADDITIONAL || i == Item.RESULT ? extra : content.get(i.key);
            if (v == null || v.isBlank()) out.add(i.label);
        }
        return out;
    }

    private static Map<String, String> variables(String incidentNo, NoticeKind k, Map<String, String> content, String extra) {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("사고번호", incidentNo);
        for (Item i : k.required) vars.put(i.variable, i == Item.ADDITIONAL || i == Item.RESULT ? extra : content.get(i.key));
        return vars;
    }

    /** 지금 쓰는 문구에 법정 항목이 빠졌거나 완성된 글이 채널 한도를 넘으면 한 건도 보내지 않는다 */
    private void requireSendable(NoticeKind k, Map<String, String> vars) {
        List<String> problems = notifications.legalNoticeProblems(k.type, vars);
        if (!problems.isEmpty()) throw conflict("이대로는 " + k.label + "를 보낼 수 없습니다: " + String.join(", ", problems) + ". 통지 내용을 줄이거나 알림 문구를 고쳐 주세요.");
    }

    private static final Set<NoticeKind> LATE_KINDS = Set.of(NoticeKind.SUSPECTED, NoticeKind.CONFIRMED);

    /** 72시간을 넘겼는데 까닭을 아직 남기지 않은 일. 통지를 막지는 않는다. 신고는 대상인지 서버가 모르므로 늦게 신고했을 때만 */
    private List<String> delayReasonMissing(State s) {
        List<String> out = new ArrayList<>();
        for (Due d : dues(s))
            if (d.overdue() && LATE_KINDS.contains(NoticeKind.valueOf(d.kind())) && !s.delayReasons.containsKey(d.kind())) out.add(d.kind());
        if (s.reportedAt != null && s.reportedAt.isAfter(s.detectedAt.plusHours(NOTICE_HOURS)) && !s.delayReasons.containsKey(REPORT)) out.add(REPORT);
        return out;
    }

    private static void requireComplete(NoticeKind k, Map<String, String> content, String extra) {
        List<String> m = missing(k, content, extra);
        if (!m.isEmpty()) throw conflict(k.label + "에 꼭 들어갈 항목이 비어 있습니다: " + String.join(", ", m) + ". 통지 내용을 먼저 채워 주세요.");
    }

    private void requireResponsible(long id) {
        if (!responsibleIds().contains(id)) throw invalid("유출 대응 권한이 있는 사용 중 관리자만 담당자가 될 수 있습니다.");
    }

    private Set<Long> responsibleIds() {
        TreeSet<Long> ids = new TreeSet<>(notifications.activeAdminsWithPermission(MENU, "WRITE"));
        ids.addAll(notifications.activeAdminsWithPermission(MENU, "APPROVE"));
        return ids;
    }

    private static final Pattern RESIDENT_NO = Pattern.compile("(?<![0-9])[0-9]{6}[- ]?[1-8][0-9]{6}(?![0-9])");
    private static final Pattern CARD_NO = Pattern.compile("(?<![0-9])[0-9]{4}[- ][0-9]{4}[- ][0-9]{4}[- ][0-9]{3,4}(?![0-9])");
    private static final Pattern MOBILE_NO = Pattern.compile("(?<![0-9])01[016-9][-. ]?[0-9]{3,4}[-. ]?[0-9]{4}(?![0-9])");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+\\.[A-Za-z]");

    /** 유출된 개인정보 자체를 적지 못하게 (통지는 모든 대상에게 같은 글로 나가고 작업 로그에 남는다). 회사 연락처를 적는 칸은 전화와 이메일을 허용 */
    private static String noPersonalInfo(String v, String name, boolean contactAllowed) {
        if (RESIDENT_NO.matcher(v).find() || CARD_NO.matcher(v).find()
                || (!contactAllowed && (MOBILE_NO.matcher(v).find() || EMAIL.matcher(v).find())))
            throw invalid(name + "에 개인정보로 보이는 값이 있습니다. 항목 이름만 적어 주세요.");
        return v;
    }

    /** 판단한 때: 꼭 적고, 앞선 시각보다 이르거나 앞날일 수 없다 */
    private LocalDateTime judged(LocalDateTime v, LocalDateTime notBefore, String name) {
        if (v == null || v.isAfter(now()) || v.isBefore(notBefore)) throw invalid(name + "는 " + notBefore + "부터 지금 사이여야 합니다.");
        return v.truncatedTo(ChronoUnit.SECONDS);
    }

    private static LocalDateTime time(JsonNode n, String key) {
        String t = text(n, key);
        return t == null ? null : LocalDateTime.parse(t);
    }

    private static LocalDateTime at(Object v) {
        return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v;
    }

    private static String text(JsonNode n, String key) {
        return n.hasNonNull(key) ? n.get(key).asString() : null;
    }

    private static long num(Map<String, Object> m, String key) {
        return m == null || m.get(key) == null ? 0 : ((Number) m.get(key)).longValue();
    }

    private static <V> List<List<V>> chunks(List<V> all) {
        List<List<V>> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += 1000) out.add(all.subList(i, Math.min(all.size(), i + 1000)));
        return out;
    }

    private static String need(String v, String name, int max) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(name + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    private static String cut(String s, int n) {
        return s == null || s.length() <= n ? s : s.substring(0, n);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.AUDIT_INPUT_INVALID, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(ErrorCode.PII_BREACH_STATE_CONFLICT, m);
    }
}
