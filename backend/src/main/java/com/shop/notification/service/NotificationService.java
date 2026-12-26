package com.shop.notification.service;

import com.shop.common.persistence.AfterRelease;
import com.shop.common.vendor.ExternalVendors;
import com.shop.notification.NotificationPolicy;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationTemplateRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.mapper.NotificationMapper;
import com.shop.notification.vendor.NotificationVendorClient;
import com.shop.notification.vendor.NotificationVendorClient.Request;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 다른 모듈이 알림을 요청하는 곳 (구현 IM-225 A~IM-233 A).
 * 업무 트랜잭션 안에서 대기 행(시도 1, 첫 채널)을 INSERT하고, 보내는 일은 발송 배치가 한다 (NT-2 A).
 * 같은 발송 키의 시도 1 행이 이미 있으면 새로 만들지 않는다 (UK 발송 키 + 시도 순번, NT-4 A).
 */
@Service
public class NotificationService {

    public static final JsonMapper JSON = JsonMapper.builder().build();   // 변수 JSON (업무 반영 처리기도 읽음)

    private final NotificationMapper mapper;
    private final NotificationSender sender;
    private final NotificationVendorClient vendor;
    private final NotificationPolicy props;
    private final Clock clock;

    private final ExternalVendors vendors;

    public NotificationService(NotificationMapper mapper, NotificationSender sender, NotificationVendorClient vendor,
                               NotificationPolicy props, Clock clock, ExternalVendors vendors) {
        this.vendors = vendors;
        this.mapper = mapper;
        this.sender = sender;
        this.vendor = vendor;
        this.props = props;
        this.clock = clock;
    }

    /** 발송 키의 시도 1 행 번호, 없으면 null */
    public Long firstAttemptId(String sendKey) { return mapper.findFirstAttemptId(sendKey); }

    /** 같은 발송 키로 이미 요청했는지 */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean requested(String sendKey) {
        return mapper.findFirstAttemptId(sendKey) != null;
    }

    /**
     * 알림 요청. 호출자 트랜잭션 필수 (업무 행과 함께 커밋, 결제 승인 트랜잭션 IM-230 A).
     *
     * @param refTypeCd  업무 참조 유형 (값 참조, NT-25 A)
     * @param variables  템플릿 치환 변수. 개인정보를 넣지 않는다 (NT-11 A). 값은 글자가 기본이고, 업무 반영이 읽는 목록(광고 수신 결과 통지의 동의행ID, NT-62 A)도 넣을 수 있다
     * @return 시도 1 행 ID (이미 있으면 그 행)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long request(NotificationType type, Recipient to, String sendKey, String refTypeCd, Long refId, Map<String, ?> variables) {
        Long existing = mapper.findFirstAttemptId(sendKey);
        if (existing != null) return existing;
        LocalDateTime now = now();
        String channel = type.channels.get(0);
        NotificationTemplateRow t = mapper.findCurrentTemplate(type.name(), channel, now);
        if (t == null) throw new IllegalStateException("사용 중인 알림 템플릿이 없습니다: " + type + " " + channel);
        NotificationSendRow r = new NotificationSendRow();
        r.sendKeyVal = sendKey;
        r.sendAttemptSn = 1;
        r.notificationTypeCd = type.name();
        r.notificationChannelCd = channel;
        r.notificationTemplateId = t.notificationTemplateId;
        r.notificationSendStatusCd = "PENDING";
        r.statusChangedAt = now;
        r.scheduledSendAt = now;
        setRecipient(r, to);
        r.advertisingYn = type.advertising ? "Y" : "N";
        r.templateVariableJson = JSON.writeValueAsString(variables);
        r.sendPrioritySn = type.priority;
        r.businessRefTypeCd = refTypeCd;
        r.businessRefId = refId;
        r.businessApplyRequiredYn = type.applyRequired ? "Y" : "N";
        mapper.insertSend(r);
        return r.notificationSendId;
    }

    /** 업무가 취소된 알림을 거둔 결과: 요청한 적 없거나 보내지 못함 / 아직 보내기 전이라 취소함 / 이미 나갔거나 나가는 중 */
    public enum Withdrawn { NONE, CANCELED, ALREADY_SENT }

    /**
     * 그 업무 행의 이 종류 알림 중 아직 보내지 않은 행을 취소한다 (알림 NT-65 A). 취소를 먼저 하고 남은 상태를 읽으므로,
     * 그 사이 발송 배치가 잡은 행은 이미 나간 것으로 본다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Withdrawn withdraw(NotificationType type, String refTypeCd, long refId, long memberId) {
        LocalDateTime now = now();
        int months = type.retentionMonths == null ? props.defaultRetentionMonths() : type.retentionMonths;
        int canceled = mapper.cancelPendingByRef(type.name(), refTypeCd, refId, memberId, now, now.plusMonths(months), new NotificationSendRow());
        if (mapper.existsSentByRef(type.name(), refTypeCd, refId, memberId)) return Withdrawn.ALREADY_SENT;
        return canceled > 0 ? Withdrawn.CANCELED : Withdrawn.NONE;
    }

    /** 그 발송 키의 알림이 고객에게 닿았는지. finished = 다른 수단으로 다시 보낼 것도 남지 않음, deliveredAt = 닿은 시각(없으면 null) */
    public record Reach(boolean requested, boolean finished, LocalDateTime deliveredAt) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Reach reach(String sendKey) {
        var rows = mapper.findStates(sendKey);
        LocalDateTime at = rows.stream().filter(r -> r.notificationSendStatusCd.equals("DELIVERED")).map(r -> r.resultConfirmedAt).findFirst().orElse(null);
        boolean open = rows.stream().anyMatch(r -> List.of("PENDING", "SENDING", "ACCEPTED").contains(r.notificationSendStatusCd));
        return new Reach(!rows.isEmpty(), !rows.isEmpty() && !open, at);
    }

    /** 이 접두어로 시작하는 키의 알림이 살아 있는가: 기다리는 중, 보내는 중, 보냄 */
    public boolean hasLive(String sendKeyPrefix) { return mapper.countLive(sendKeyPrefix) > 0; }

    /** 같은 접두어로 시작하는 발송 키의 시도 1 행 수 (공급 곤란 통지 차수, 계약 서면 다시 보내기 차수) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int countRequests(String sendKeyPrefix) {
        return mapper.countFirstAttempts(sendKeyPrefix);
    }

    /** 위와 같되 요청한 행위자 유형(BATCH, ADMIN)별로 센다: 계약 서면 자동·관리자 재발송 한도를 따로 (구현 IM-601 A) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int countRequestsBy(String sendKeyPrefix, String actorTypeCd) {
        return mapper.countFirstAttemptsBy(sendKeyPrefix, actorTypeCd);
    }

    /** 발송 키의 시도 1을 요청한 행위자 유형. 대체 행은 발송 배치가 만들어 시도 1로 본다 (구현 IM-602 A) */
    @Transactional(propagation = Propagation.MANDATORY)
    public String requesterTypeCd(String sendKey) {
        return mapper.findRequesterTypeCd(sendKey);
    }

    /**
     * 인증번호 문자·이메일 (시스템 SY-47 A, SY-49 A, 구현 IM-233 A). 대기열을 거치지 않는다 (아래 sendDirectNow).
     *
     * @param recipient 정규화한 휴대폰 번호(숫자만) 또는 이메일
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendVerificationCode(Recipient to, String channelCd, String recipient, long verificationCodeId, String code) {
        sendDirectNow(NotificationType.SYS_VERIFICATION_CODE, channelCd, to, recipient, NotificationType.SYS_VERIFICATION_CODE.name() + ":" + verificationCodeId,
                "SYS_VERIFICATION_CODE", verificationCodeId, "{}", Map.of("인증번호", code));
    }

    /**
     * 비밀번호 재설정 링크 메일 (회원 C-295 A, 알림 NT-57 A, 구현 IM-373 B). 인증번호와 같은 대기열 예외: 링크의 토큰 원문은 본문에만 넣고
     * 발송 행 변수 JSON에는 만료 시각만 남긴다. 업무 참조는 회원(발송 행 업무 참조 유형 값에 로그인 계정이 없어 회원으로, 반영 해석).
     *
     * @param sendKeyPart 발송 키 뒤쪽 {로그인 계정 ID}:{토큰 발급 일시 yyyyMMddHHmmss}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendPasswordResetLink(long memberId, String email, String sendKeyPart, String link, String expiresHm) {
        sendDirectNow(NotificationType.MBR_PASSWORD_RESET_LINK, "EMAIL", Recipient.member(memberId), email,
                NotificationType.MBR_PASSWORD_RESET_LINK.name() + ":" + sendKeyPart, "MBR_MEMBER", memberId,
                "{\"만료시각\":\"" + expiresHm + "\"}", Map.of("링크", link, "만료시각", expiresHm));
    }

    /**
     * 대기열을 거치지 않는 발송 (SY-47 A, NT-57 A): 업무 행과 같은 트랜잭션에서 발송 행을 발송 중으로 넣고, 커밋 뒤 업체를 바로 부른다.
     * 원문은 메모리(vars)에만 두고 storedVariableJson에는 넣지 않는다. 실패해도 재시도·대체하지 않는다. 잠금이 만료돼 남은 행은
     * 발송 배치가 부르지 않고 업체 오류로 끝낸다 (SY-47 A 반영 때 더한 해석).
     */
    private void sendDirectNow(NotificationType type, String channelCd, Recipient to, String recipient, String sendKey, String refTypeCd,
                               long refId, String storedVariableJson, Map<String, String> vars) {
        LocalDateTime now = now();
        NotificationTemplateRow t = mapper.findCurrentTemplate(type.name(), channelCd, now);
        if (t == null) throw new IllegalStateException("사용 중인 템플릿이 없습니다: " + type + " " + channelCd);
        NotificationSendRow r = new NotificationSendRow();
        r.sendKeyVal = sendKey;
        r.sendAttemptSn = 1;
        r.notificationTypeCd = type.name();
        r.notificationChannelCd = channelCd;
        r.notificationTemplateId = t.notificationTemplateId;
        r.notificationSendStatusCd = "SENDING";
        r.statusChangedAt = now;
        r.scheduledSendAt = now;
        r.lockExpiresAt = now.plus(props.lockTimeout());
        r.lockOwnerInstanceNm = NotificationSender.INSTANCE;
        setRecipient(r, to);
        r.templateVariableJson = storedVariableJson;
        r.sendPrioritySn = type.priority;
        r.businessRefTypeCd = refTypeCd;
        r.businessRefId = refId;
        mapper.insertSend(r);
        long id = r.notificationSendId;
        LocalDateTime claim = r.lockExpiresAt;
        AfterRelease.run(() -> sender.sendDirect(id, claim, recipient, vars));   // 커밋하고 연결을 돌려준 다음 (STB-113)
    }

    /**
     * 임시 비밀번호 문자 (관리자 계정 관리 IM-205 A). 알림 종류가 없어 발송 행을 남기지 않고 업체를 바로 부른다 (구현 IM-233 A 반영 해석).
     * 실패는 호출자에게 그대로 던진다.
     */
    public void sendTemporaryPassword(String phone, String temporaryPassword) {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("임시비밀번호", temporaryPassword);
        vendor.send(new Request(vendors.id(props.messageVendorCd()), "TEMP_PW:" + UUID.randomUUID(), "SMS", phone, null, null,
                "[예시몰] 관리자 임시 비밀번호 #{임시비밀번호}. 로그인 뒤 바로 바꾸세요.", vars));
    }

    /**
     * 탈퇴 확정 트랜잭션에서 그 회원의 알림 정리 (알림 NT-24 A, 회원 C-262 A, 구현 IM-241 A): 대기 행은 취소하고,
     * 끝난 행은 수신처 해시와 키 버전을 NULL로 바꾼다. 발송 중인 행은 결과가 나면 다음 탈퇴 정리 대상이 아니므로 건드리지 않는다
     * (발송 중은 잠금 만료 2분 안에 끝나고, 확정 뒤 새 대기 행은 생기지 않는다).
     * @return {취소한 행 수, 해시를 비운 행 수}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int[] forgetMember(long memberId) {
        LocalDateTime now = now();
        List<String> longTypes = new java.util.ArrayList<>();
        Integer longMonths = null;
        for (NotificationType t : NotificationType.values()) {
            if (t.retentionMonths != null) { longTypes.add(t.name()); longMonths = t.retentionMonths; }
        }
        int canceled = mapper.cancelPendingForMember(memberId, now, longTypes, now.plusMonths(longMonths == null ? props.defaultRetentionMonths() : longMonths),
                now.plusMonths(props.defaultRetentionMonths()), new NotificationSendRow());
        int cleared = mapper.clearRecipientHashForMember(memberId, new NotificationSendRow());
        return new int[] {canceled, cleared};
    }

    /**
     * 유출 통지를 지금 쓰는 문구로 보내면 생기는 문제, 채널마다 (STB-99): 빠진 법정 항목, 쓰는 문구 없음, 완성된 글이 한도를 넘음(잘리면 법정 항목이 빠진다).
     * 비었으면 보내도 된다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<String> legalNoticeProblems(NotificationType type, Map<String, String> variables) {
        LocalDateTime now = now();
        List<String> out = new java.util.ArrayList<>();
        for (String channel : type.channels) {
            NotificationTemplateRow t = mapper.findCurrentTemplate(type.name(), channel, now);
            if (t == null) out.add(channel + " 문구 없음");
            else {
                for (String item : TemplateRules.missingLegalItems(type, t.titleCn, t.bodyCn)) out.add(channel + " 문구에 빠진 항목: " + item);
                String body = t.bodyCn;
                for (Map.Entry<String, String> v : variables.entrySet()) body = body.replace("#{" + v.getKey() + "}", v.getValue());
                String over = TemplateRules.tooLong(channel, body);
                if (over != null) out.add(over);
            }
        }
        return out;
    }

    /** 템플릿 버전 번호 (계약 서면 교부 템플릿 버전 사본, OC-118 A) */
    public int templateVersion(long notificationTemplateId) {
        return mapper.findTemplate(notificationTemplateId).templateVer;
    }

    private void setRecipient(NotificationSendRow r, Recipient to) {
        r.recipientTypeCd = to.typeCd();
        switch (to.typeCd()) {
            case "MEMBER" -> r.memberId = to.id();
            case "ADMIN" -> r.adminUserId = to.id();
            case "GUEST_INQUIRER" -> {}
            default -> r.orderId = to.id();
        }
    }

    /** 효력 있는 이 역할을 가진 사용 중 관리자 (대기-59 A) */
    public List<Long> activeAdminsWithRole(String roleCd) {
        return mapper.findActiveAdminsWithRole(roleCd, now());
    }

    /** 효력 있는 역할로 (메뉴, 동작) 권한을 가진 사용 중 관리자 (알림 받는 사람, 구현 IM-232 A·IM-254 A) */
    public List<Long> activeAdminsWithPermission(String menu, String action) {
        return mapper.findActiveAdminsWithPermission(menu, action, now());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
