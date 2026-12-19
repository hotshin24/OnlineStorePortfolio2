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

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 개인정보 유출 대응과 통지 (개인정보 보호법 34조, 시행령 39조 72시간, 알림 NT-31 A, 시스템 SY-44 A, 구현 IM-898 A·IM-899 A).
 * <ul>
 *   <li>사고 테이블은 두지 않는다 (SY-44 A). 단계마다 관리자 작업 로그 PII_BREACH_RESPONSE 1행, 참고 JSON에 사고 번호·단계·내용.
 *       사고 번호 PIB + 인지 일자 8자리 + "-" + 2자리 순번 (같은 날 번호는 이름 잠금으로 한 줄로 매긴다).</li>
 *   <li>통지 대상 (IM-898 A): 회원번호 엑셀과 다운로드 접속 기록(그 대상 회원 전부)을 합친다. 정한 대상은 "통지 요청" 단계 행의 참고 JSON에 둔다.</li>
 *   <li>발송 (IM-899 A): 개인정보 보호 담당이 사고를 등록하고 대상을 올리면, 최고 관리자가 확인하고 보낸다. 대상을 올린 사람은 보낼 수 없다.
 *       회원마다 알림 SYS_PII_BREACH_NOTICE 1건, 키 SYS_PII_BREACH_NOTICE:{사고 번호}:{회원 ID}, 법정 통지라 실패하면 최종 실패 관리자 알림.</li>
 *   <li>그 밖의 단계(홈페이지 게시 시작·종료, 신고)는 기록만 남긴다.</li>
 * </ul>
 */
@Service
public class PiiBreachService {

    public static final String MENU = "SYS_PII_BREACH";
    public static final int TARGET_MAX = 100_000;
    public static final List<String> EXCEL_HEADERS = List.of("회원번호");
    public static final Set<String> FREE_STEPS = Set.of("POSTING_STARTED", "POSTING_ENDED", "REPORTED", "CLOSED");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    /** 사고 등록 입력: 법 34조 1항 통지 항목 */
    public record Incident(LocalDate detectedDt, String title, String leakedItems, String leakedAtDesc, String causeDesc, String measuresDesc,
                           String remedyDesc, String contactDesc) {}

    public record Registered(String incidentNo, long adminActionLogId, LocalDateTime registeredAt) {}

    public record Requested(String incidentNo, long adminActionLogId, int targetCnt, List<String> unknownMemberNos) {}

    public record Sent(String incidentNo, long adminActionLogId, int requestedCnt) {}

    public record Detail(String incidentNo, List<Map<String, Object>> steps, Integer pendingTargetCnt, Long pendingRequestedBy, boolean sent) {}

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

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        return mapper.incidents(200);
    }

    @Transactional(readOnly = true)
    public Detail detail(String incidentNo) {
        List<Map<String, Object>> steps = steps(incidentNo);
        JsonNode pending = null;
        Long pendingBy = null;
        boolean sent = false;
        for (Map<String, Object> s : steps) {
            String st = (String) s.get("step");
            if ("NOTICE_REQUESTED".equals(st)) {
                pending = JSON.readTree((String) s.get("referenceJson"));
                pendingBy = ((Number) s.get("adminUserId")).longValue();
                sent = false;
            } else if ("NOTICE_SENT".equals(st)) {
                sent = true;
            }
        }
        return new Detail(incidentNo, steps, pending == null ? null : pending.get("targetMemberIds").size(), pendingBy, sent);
    }

    /** 사고 등록 (인지 단계) */
    @Transactional
    public Registered register(long adminUserId, Incident in, String ip) {
        LocalDate today = LocalDate.now(clock);
        if (in == null || in.detectedDt() == null || in.detectedDt().isAfter(today)) throw invalid("인지 일자는 오늘이나 그 전이어야 합니다.");
        String title = need(in.title(), "사고 제목", 100);
        Map<String, Object> ref = new LinkedHashMap<>();
        String prefix = "PIB" + in.detectedDt().format(DAY) + "-";
        locks.lock(List.of("PII_BREACH_NO:" + prefix));
        int seq = mapper.maxSeqOfDay(prefix) + 1;
        if (seq > 99) throw invalid("같은 날 사고 번호는 99개까지입니다.");
        String no = prefix + String.format("%02d", seq);
        ref.put("incidentNo", no);
        ref.put("step", "DETECTED");
        ref.put("detectedDt", in.detectedDt().toString());
        ref.put("title", title);
        ref.put("leakedItems", need(in.leakedItems(), "유출 항목", 500));
        ref.put("leakedAtDesc", need(in.leakedAtDesc(), "유출 시점", 200));
        ref.put("causeDesc", need(in.causeDesc(), "유출 경위", 1000));
        ref.put("measuresDesc", need(in.measuresDesc(), "대응 조치", 1000));
        ref.put("remedyDesc", need(in.remedyDesc(), "피해 구제 절차", 1000));
        ref.put("contactDesc", need(in.contactDesc(), "신고·상담 연락처", 200));
        LocalDateTime now = now();
        long id = actionLog.writeWithReason(adminUserId, "PII_BREACH_RESPONSE", MENU, ip, JSON.writeValueAsString(ref), "유출 사고 등록 " + no + ": " + cut(title, 100), now);
        return new Registered(no, id, now);
    }

    /** 통지 대상 올리기 (통지 요청 단계): 회원번호 엑셀(없어도 됨) + 다운로드 접속 기록 ID 목록. 다시 올리면 마지막 요청이 대상이다 */
    @Transactional
    public Requested request(long adminUserId, String incidentNo, byte[] excel, List<Long> downloadAccessLogIds, String ip) {
        locks.lock(List.of("PII_BREACH_SEND:" + incidentNo));   // 발송과 한 줄로: 보내는 사이에 올린 대상이 통지 없이 "보냄"으로 남지 않게
        Map<String, Object> incident = incident(incidentNo);
        if (detail(incidentNo).sent()) throw conflict("이미 통지를 보낸 사고입니다. 다른 대상은 새 사고로 등록합니다.");
        TreeSet<Long> ids = new TreeSet<>();
        List<String> unknown = new ArrayList<>();
        if (excel != null && excel.length > 0) {
            Set<String> nos = new LinkedHashSet<>();
            List<ExcelForm.RowError> errors = new ArrayList<>();
            for (ExcelForm.Line l : ExcelForm.read(excel, EXCEL_HEADERS, TARGET_MAX)) {
                String no = l.get(0) == null ? "" : l.get(0).strip().toUpperCase();
                if (no.isEmpty()) errors.add(new ExcelForm.RowError(l.rowNo(), "회원번호가 비었습니다."));
                else nos.add(no);
            }
            ExcelForm.rejectIfAny(errors);
            if (!nos.isEmpty()) {
                Map<String, Long> found = new LinkedHashMap<>();
                for (List<String> part : chunks(new ArrayList<>(nos)))
                    for (Map<String, Object> m : mapper.memberIds(part)) found.put((String) m.get("memberNo"), ((Number) m.get("memberId")).longValue());
                for (String n : nos) {
                    Long id = found.get(n);
                    if (id == null) unknown.add(n); else ids.add(id);
                }
            }
        }
        if (downloadAccessLogIds != null)
            for (Long a : new TreeSet<>(downloadAccessLogIds)) {
                List<Long> subjects = mapper.downloadSubjects(a);
                if (subjects.isEmpty()) throw invalid("대상 회원이 있는 다운로드 접속 기록이 아닙니다: " + a);
                ids.addAll(subjects);
            }
        if (ids.isEmpty()) throw invalid("통지 대상이 없습니다. 회원번호 엑셀이나 다운로드 기록을 골라 주세요.");
        if (ids.size() > TARGET_MAX) throw invalid("통지 대상은 " + TARGET_MAX + "명까지입니다.");
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("incidentNo", incidentNo);
        ref.put("step", "NOTICE_REQUESTED");
        ref.put("downloadAccessLogIds", downloadAccessLogIds == null ? List.of() : downloadAccessLogIds);
        ref.put("unknownMemberNos", unknown);
        ref.put("targetMemberIds", ids);
        long id = actionLog.writeWithReason(adminUserId, "PII_BREACH_RESPONSE", MENU, ip, JSON.writeValueAsString(ref),
                "유출 통지 요청 " + incidentNo + ": 대상 " + ids.size() + "명 (" + cut((String) incident.get("title"), 60) + ")", now());
        return new Requested(incidentNo, id, ids.size(), unknown);
    }

    /** 발송 (최고 관리자, 대상을 올린 사람이 아님) */
    @Transactional
    public Sent send(long adminUserId, String incidentNo, int seenTargetCnt, String ip) {
        locks.lock(List.of("PII_BREACH_SEND:" + incidentNo));
        Map<String, Object> incident = incident(incidentNo);
        JsonNode in = JSON.readTree((String) incident.get("referenceJson"));
        Detail d = detail(incidentNo);
        if (d.sent()) throw conflict("이미 통지를 보냈습니다.");
        if (d.pendingTargetCnt() == null) throw conflict("통지 대상을 먼저 올려야 합니다.");
        if (d.pendingRequestedBy() == adminUserId) throw new BusinessException(ErrorCode.ADMIN_SELF_CHANGE, "대상을 올린 관리자는 보낼 수 없습니다. 다른 최고 관리자가 확인하고 보냅니다.");
        if (d.pendingTargetCnt() != seenTargetCnt) throw conflict("대상 수가 화면과 다릅니다. 지금 " + d.pendingTargetCnt() + "명");
        JsonNode req = null;
        for (Map<String, Object> s : d.steps()) if ("NOTICE_REQUESTED".equals(s.get("step"))) req = JSON.readTree((String) s.get("referenceJson"));
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("사고번호", incidentNo);
        vars.put("유출항목", in.get("leakedItems").asString());
        vars.put("유출시점", in.get("leakedAtDesc").asString());
        vars.put("유출경위", in.get("causeDesc").asString());
        vars.put("대응조치", in.get("measuresDesc").asString());
        vars.put("피해구제절차", in.get("remedyDesc").asString());
        vars.put("문의처", in.get("contactDesc").asString());
        int n = 0;
        for (JsonNode m : req.get("targetMemberIds")) {
            long memberId = m.asLong();
            notifications.request(NotificationType.SYS_PII_BREACH_NOTICE, Recipient.member(memberId),
                    "SYS_PII_BREACH_NOTICE:" + incidentNo + ":" + memberId, "MBR_MEMBER", memberId, vars);
            n++;
        }
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("incidentNo", incidentNo);
        ref.put("step", "NOTICE_SENT");
        ref.put("requestedCnt", n);
        ref.put("noticeRequestLogTargetCnt", d.pendingTargetCnt());
        // 알림 행과 함께 커밋한다: 따로 커밋하면 알림 저장이 실패해도 "보냄"만 남아 다시 보낼 수 없다
        long id = actionLog.writeWithReasonTogether(adminUserId, "PII_BREACH_RESPONSE", MENU, ip, JSON.writeValueAsString(ref),
                "유출 통지 발송 " + incidentNo + ": " + n + "명", now());
        return new Sent(incidentNo, id, n);
    }

    /** 게시 시작·종료, 신고, 종결 기록 */
    @Transactional
    public long step(long adminUserId, String incidentNo, String step, String memo, String ip) {
        incident(incidentNo);
        if (!FREE_STEPS.contains(step)) throw invalid("단계는 " + FREE_STEPS + " 중 하나입니다.");
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("incidentNo", incidentNo);
        ref.put("step", step);
        ref.put("memo", need(memo, "내용", 1000));
        return actionLog.writeWithReason(adminUserId, "PII_BREACH_RESPONSE", MENU, ip, JSON.writeValueAsString(ref),
                "유출 대응 " + incidentNo + " " + step, now());
    }

    // ---------------------------------------------------------------- 도우미

    private List<Map<String, Object>> steps(String incidentNo) {
        if (incidentNo == null || !incidentNo.matches("PIB[0-9]{8}-[0-9]{2}")) throw invalid("사고 번호 형식은 PIB + 8자리 + - + 2자리입니다.");
        return mapper.stepsOf(incidentNo);
    }

    private Map<String, Object> incident(String incidentNo) {
        List<Map<String, Object>> s = steps(incidentNo);
        Map<String, Object> first = s.stream().filter(x -> "DETECTED".equals(x.get("step"))).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 사고 번호입니다: " + incidentNo));
        Map<String, Object> out = new LinkedHashMap<>(first);
        out.put("title", JSON.readTree((String) first.get("referenceJson")).get("title").asString());
        return out;
    }

    private static List<List<String>> chunks(List<String> all) {
        List<List<String>> out = new ArrayList<>();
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
