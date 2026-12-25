package com.shop.notification.service;

import com.shop.common.vendor.ExternalVendors;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.NotificationPolicy;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.TemplateAdminRow;
import com.shop.notification.mapper.NotificationAdminMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 관리자 알림 템플릿 (알림 NT-10 A, NT-58 A, 구현 IM-471 A~IM-475 A, IM-479 A).
 * <ul>
 *   <li>템플릿 행은 종류 × 채널의 문구 한 버전. 새 버전은 작성 중으로 만들고(원본 버전을 주면 복사), 작성 중·반려 행만 고친다(반려 행을 고치면 작성 중으로).</li>
 *   <li>검수 요청 → 검수 중. 알림톡은 카카오 검수 결과(승인이면 업체 템플릿 코드)를, 그 밖 채널은 내용을 승인 권한 관리자가 승인·반려한다.
 *       작성한 관리자는 승인·반려할 수 없다 (NT-58 A).</li>
 *   <li>사용 시작은 승인과 따로(IM-472 A): 시작 일시(지금 또는 미래)에 새 버전을 쓰고, 같은 트랜잭션에서 지금 쓰는 옛 버전의 사용 종료를 같은 시각으로.
 *       예약된 버전이 있으면 409, 지금 쓰는 버전보다 낮은 버전은 409.</li>
 *   <li>테이블에 행 버전이 없어 모든 변경은 화면에서 본 상태·수정 일시가 같을 때만 한다(IM-479 A).</li>
 *   <li>문구 검사: 변수는 종류의 변수 목록 안, 광고성 종류는 채널별 표기(IM-474 A, IM-475 A). 저장·검수 요청·승인 때 검사.</li>
 * </ul>
 */
@Service
public class NotificationTemplateService {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> TITLE_CHANNELS = Set.of("EMAIL", "LMS", "APP_PUSH");

    /** 새 버전·수정 입력. 원본 버전 ID를 주면 비운 칸은 원본에서 복사한다 */
    public record Draft(String typeCd, String channelCd, Long sourceTemplateId, String titleCn, String bodyCn, String variableKeyJson,
                        String buttonJson, String changeReasonCn) {}

    /** 화면에서 본 상태와 수정 일시 (IM-479 A) */
    public record Expect(String statusCd, LocalDateTime updatedAt) {}

    private final NotificationAdminMapper mapper;
    private final NotificationPolicy props;
    private final Clock clock;

    private final ExternalVendors vendors;

    public NotificationTemplateService(NotificationAdminMapper mapper, NotificationPolicy props, Clock clock, ExternalVendors vendors) {
        this.vendors = vendors;
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TemplateAdminRow> list(String typeCd, String channelCd, String statusCd) {
        return mapper.findTemplates(blank(typeCd), blank(channelCd), blank(statusCd));
    }

    /** 상세: 템플릿 행과 같은 종류·채널의 버전 목록 */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        TemplateAdminRow t = get(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("template", t);
        m.put("variables", new TreeSet<>(TemplateRules.VARIABLES.getOrDefault(type(t.notificationTypeCd), Set.of())));
        m.put("versions", mapper.findTemplates(t.notificationTypeCd, t.notificationChannelCd, null));
        return m;
    }

    @Transactional
    public TemplateAdminRow create(long adminId, Draft d) {
        TemplateAdminRow t = new TemplateAdminRow();
        TemplateAdminRow src = d.sourceTemplateId() == null ? null : get(d.sourceTemplateId());
        t.notificationTypeCd = src != null ? src.notificationTypeCd : d.typeCd();
        t.notificationChannelCd = src != null ? src.notificationChannelCd : d.channelCd();
        if (src != null && ((d.typeCd() != null && !d.typeCd().equals(t.notificationTypeCd)) || (d.channelCd() != null && !d.channelCd().equals(t.notificationChannelCd))))
            throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "원본 버전과 다른 종류·채널로 복사할 수 없습니다.");
        t.titleCn = pick(d.titleCn(), src == null ? null : src.titleCn);
        t.bodyCn = pick(d.bodyCn(), src == null ? null : src.bodyCn);
        t.buttonJson = pick(d.buttonJson(), src == null ? null : src.buttonJson);
        t.variableKeyJson = d.variableKeyJson();
        t.changeReasonCn = d.changeReasonCn();
        t.writtenByAdminUserId = adminId;
        validate(t);
        t.templateVer = mapper.nextVersionNo(t.notificationTypeCd, t.notificationChannelCd);
        t.templateApprovalStatusCd = "DRAFT";
        mapper.insertTemplate(t);
        return get(t.notificationTemplateId);
    }

    /** 작성 중·반려 행만 고친다. 반려 행을 고치면 작성 중으로 돌리고 반려 사유를 비운다 */
    @Transactional
    public TemplateAdminRow update(long id, Draft d, Expect e) {
        TemplateAdminRow t = get(id);
        if (!Set.of("DRAFT", "REJECTED").contains(t.templateApprovalStatusCd))
            throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, "작성 중·반려 템플릿만 고칠 수 있습니다. 지금 " + t.templateApprovalStatusCd);
        if (d.titleCn() != null) t.titleCn = blank(d.titleCn());
        if (d.bodyCn() != null) t.bodyCn = d.bodyCn();
        if (d.buttonJson() != null) t.buttonJson = blank(d.buttonJson());
        t.variableKeyJson = d.variableKeyJson();
        if (d.changeReasonCn() != null) t.changeReasonCn = blank(d.changeReasonCn());
        validate(t);
        t.templateApprovalStatusCd = "DRAFT";
        t.rejectReasonCn = null;
        return save(t, e);
    }

    @Transactional
    public TemplateAdminRow requestReview(long id, Expect e) {
        TemplateAdminRow t = get(id);
        state(t, "DRAFT");
        validate(t);
        t.templateApprovalStatusCd = "IN_REVIEW";
        t.reviewRequestedAt = now();
        return save(t, e);
    }

    /** 승인 (NT-58 A): 작성자 아님, 알림톡은 카카오 승인 업체 템플릿 코드 필수 (IM-473 A) */
    @Transactional
    public TemplateAdminRow approve(long id, long adminId, String vendorTemplateCd, Expect e) {
        TemplateAdminRow t = get(id);
        state(t, "IN_REVIEW");
        notSelf(t, adminId);
        validate(t);
        if ("ALIMTALK".equals(t.notificationChannelCd)) {
            if (blank(vendorTemplateCd) == null) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "알림톡은 카카오 검수 승인 업체 템플릿 코드가 필요합니다.");
            if (vendorTemplateCd.length() > 100) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "업체 템플릿 코드는 100자까지입니다.");
            t.vendorTemplateCd = vendorTemplateCd.strip();
            t.externalVendorId = vendors.id(props.messageVendorCd());
        }
        t.templateApprovalStatusCd = "APPROVED";
        t.approvedAt = now();
        t.approvedByAdminUserId = adminId;
        return save(t, e);
    }

    /** 반려 (NT-58 A): 사유 필수 500자 (CK_SYS_NOTIFICATION_TEMPLATE_REJECT_REASON) */
    @Transactional
    public TemplateAdminRow reject(long id, long adminId, String reason, Expect e) {
        TemplateAdminRow t = get(id);
        state(t, "IN_REVIEW");
        notSelf(t, adminId);
        if (blank(reason) == null || reason.length() > 500) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "반려 사유를 500자까지 적어 주세요.");
        t.templateApprovalStatusCd = "REJECTED";
        t.rejectReasonCn = reason.strip();
        t.approvedByAdminUserId = adminId;
        return save(t, e);
    }

    /**
     * 사용 시작 (NT-10 A, 구현 IM-472 A): 같은 종류·채널 행을 모두 잠근 뒤, 예약된 버전이 없고 지금 쓰는 버전보다 높은 버전이면
     * 지금 쓰는 버전의 사용 종료 = 시작 일시, 이 버전의 사용 시작 = 시작 일시. 시작 일시를 비우면 지금.
     */
    @Transactional
    public TemplateAdminRow start(long id, LocalDateTime startAt, Expect e) {
        LocalDateTime now = now();
        LocalDateTime at = startAt == null ? now : startAt.truncatedTo(ChronoUnit.MICROS);
        if (at.isBefore(now)) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "사용 시작 일시는 지금 이후여야 합니다.");
        TemplateAdminRow t0 = get(id);
        List<TemplateAdminRow> all = mapper.lockTypeChannel(t0.notificationTypeCd, t0.notificationChannelCd);
        TemplateAdminRow t = all.stream().filter(r -> r.notificationTemplateId == id).findFirst().orElseThrow();
        state(t, "APPROVED");
        if (t.useStartAt != null) throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, "이미 사용을 시작했거나 예약한 버전입니다.");
        if (all.stream().anyMatch(r -> r.useStartAt != null && r.useStartAt.isAfter(now)))
            throw new BusinessException(ErrorCode.TEMPLATE_START_PENDING, "같은 종류·채널에 사용 시작을 예약한 버전이 있습니다.");
        Optional<TemplateAdminRow> current = all.stream()
                .filter(r -> r.useStartAt != null && !r.useStartAt.isAfter(now) && (r.useEndAt == null || r.useEndAt.isAfter(now))).findFirst();
        if (current.isPresent()) {
            TemplateAdminRow c = current.get();
            if (c.templateVer > t.templateVer)
                throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, "지금 쓰는 v" + c.templateVer + "보다 낮은 버전입니다.");
            mapper.endUse(c.notificationTemplateId, at, new TemplateAdminRow());
        }
        t.useStartAt = at;
        return save(t, e);
    }

    /** 작성 중·반려이고 발송 행이 가리키지 않을 때만 물리 삭제 (NT-10 A) */
    @Transactional
    public void delete(long id, Expect e) {
        TemplateAdminRow t = get(id);
        if (!Set.of("DRAFT", "REJECTED").contains(t.templateApprovalStatusCd))
            throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, "작성 중·반려 템플릿만 지울 수 있습니다.");
        if (mapper.countSendsOf(id) > 0) throw new BusinessException(ErrorCode.TEMPLATE_IN_USE, "발송 기록이 가리키는 템플릿은 지울 수 없습니다.");
        if (mapper.deleteTemplate(id, e.statusCd(), e.updatedAt()) == 0)
            throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, "템플릿이 다른 처리에서 바뀌었습니다. 다시 불러오세요.");
    }

    // ---------------------------------------------------------------- 도우미

    private TemplateAdminRow save(TemplateAdminRow t, Expect e) {
        t.expectStatusCd = e.statusCd();
        t.expectUpdatedAt = e.updatedAt();
        if (mapper.updateTemplate(t) == 0)
            throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, "템플릿이 다른 처리에서 바뀌었습니다. 다시 불러오세요.");
        return get(t.notificationTemplateId);
    }

    private TemplateAdminRow get(long id) {
        TemplateAdminRow t = mapper.findTemplate(id);
        if (t == null) throw new BusinessException(ErrorCode.TEMPLATE_NOT_FOUND, "알림 템플릿이 없습니다. " + id);
        return t;
    }

    private static void state(TemplateAdminRow t, String expected) {
        if (!expected.equals(t.templateApprovalStatusCd))
            throw new BusinessException(ErrorCode.TEMPLATE_STATE_CONFLICT, expected + " 상태에서만 할 수 있습니다. 지금 " + t.templateApprovalStatusCd);
    }

    private static void notSelf(TemplateAdminRow t, long adminId) {
        if (t.writtenByAdminUserId != null && t.writtenByAdminUserId == adminId)
            throw new BusinessException(ErrorCode.TEMPLATE_SELF_APPROVAL, "작성한 관리자는 승인·반려할 수 없습니다.");
    }

    private static NotificationType type(String typeCd) {
        try {
            return NotificationType.valueOf(typeCd);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "1차 알림 종류가 아닙니다: " + typeCd);
        }
    }

    /** 채널·제목·본문·버튼 모양, 변수 목록(IM-474 A), 광고 표기(IM-475 A). 변수 목록 JSON을 비우면 본문에서 만든다 */
    private void validate(TemplateAdminRow t) {
        NotificationType type = type(t.notificationTypeCd);
        if (!type.channels.contains(t.notificationChannelCd))
            throw new BusinessException(ErrorCode.TEMPLATE_INVALID, type.name() + " 알림은 " + type.channels + " 채널만 씁니다.");
        if (blank(t.bodyCn) == null) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "본문을 적어 주세요.");
        boolean titled = TITLE_CHANNELS.contains(t.notificationChannelCd);
        if (titled && blank(t.titleCn) == null) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, t.notificationChannelCd + " 템플릿은 제목이 필요합니다.");
        if (!titled) t.titleCn = null;
        if (t.titleCn != null && t.titleCn.length() > 100) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "제목은 100자까지입니다.");
        if (!"ALIMTALK".equals(t.notificationChannelCd)) t.buttonJson = null;
        if (t.changeReasonCn != null && t.changeReasonCn.length() > 500) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "변경 사유는 500자까지입니다.");
        List<String> used = TemplateRules.variables(t.titleCn, t.bodyCn);
        TemplateRules.checkVariables(type, used);
        TemplateRules.checkLegalItems(type, t.titleCn, t.bodyCn);
        TemplateRules.checkAdvertising(type, t.notificationChannelCd, t.titleCn, t.bodyCn);
        if (blank(t.variableKeyJson) == null) {
            List<Map<String, Object>> keys = new ArrayList<>();
            for (String v : used) keys.add(new LinkedHashMap<>(Map.of("key", v, "pii", false)));
            t.variableKeyJson = JSON.writeValueAsString(keys);
        } else {
            Set<String> listed = new TreeSet<>();
            JsonNode n;
            try {
                n = JSON.readTree(t.variableKeyJson);
            } catch (RuntimeException ex) {
                throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "변수 목록 JSON을 읽을 수 없습니다.");
            }
            if (!n.isArray()) throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "변수 목록 JSON은 배열입니다.");
            for (JsonNode x : n) listed.add(x.path("key").asString());
            if (!listed.equals(new TreeSet<>(used)))
                throw new BusinessException(ErrorCode.TEMPLATE_INVALID, "변수 목록 JSON " + listed + "이 본문 변수 " + new TreeSet<>(used) + "와 다릅니다.");
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String pick(String a, String b) {
        return a != null ? blank(a) : b;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
