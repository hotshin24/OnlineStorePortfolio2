package com.shop.notification.service;

import com.shop.common.persistence.DbErrors;
import com.shop.common.vendor.ExternalVendors;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.member.service.MemberLockSupport;
import com.shop.notification.NotificationPolicy;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationTemplateRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.RecipientContact;
import com.shop.notification.mapper.NotificationMapper;
import com.shop.notification.vendor.NotificationVendorClient;
import com.shop.notification.vendor.NotificationVendorClient.Accepted;
import com.shop.notification.vendor.NotificationVendorClient.Request;
import com.shop.notification.vendor.NotificationVendorClient.Result;
import com.shop.notification.vendor.NotificationVendorClient.VendorFailure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 발송 행 한 건을 보내고 결과를 반영한다 (알림 NT-2 A, NT-6 A, NT-18 A~NT-22 A, 구현 IM-229 A).
 * 순서: 잡기 트랜잭션(대기 → 발송 중, 잠금 만료 일시가 잡은 표시) → 커밋 → 수신처 복호화·업체 호출(트랜잭션 밖) → 결과 트랜잭션.
 * 결과 트랜잭션은 발송 행을 잠그고, 아직 발송 중이고 잠금 만료 일시가 잡을 때 값과 같을 때만 쓴다(잠금이 만료돼 다른 실행이 다시 잡았으면 쓰지 않음).
 * 같은 행을 다시 보낼 때 업체 요청 키는 발송 ID라 업체가 같은 접수로 본다.
 * 끝나지 않고 되풀이되지 않게 모든 시도를 재시도 횟수로 센다 (NT-22 A, STB-71): 업체를 부르기 전 오류는 업체 오류로 끝내 다음 채널로 넘기고,
 * 결과를 저장하지 못해 잠금이 만료된 행은 같은 요청 키로만 다시 보내고 한도 뒤에는 다른 채널로 보내지 않는다.
 * 업체의 응답 없음은 다르다: 일시 오류로 보고 한도 뒤 다음 채널로 넘긴다 (NT-22 A, NT-20 A). 접수됐는데 답만 못 받았으면 두 채널에 모두 갈 수 있지만,
 * 업체에 닿지 못했을 가능성이 커서 "두 번 가더라도 간다"를 고른 것이다. 잠금 만료가 되풀이되는 것은 우리 서버나 DB의 문제라 업체가 이미 접수했을
 * 가능성이 크고, 다음 채널도 같은 까닭으로 멈출 것이라 사람이 확인하게 한다. 두 가지가 섞이면 마지막 시도의 결과를 따른다.
 * 잠금 순서: 발송 행 → 업무 행 (업무 반영, 업무 반영 다시 처리 모두).
 */
@Component
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);

    /** 같은 채널에서 다시 보낼 실패 (NT-22 A). 나머지는 다음 채널로 (NT-20 A) */
    static final Set<String> RETRY_REASONS = Set.of("TEMPORARY_ERROR", "VENDOR_ERROR");

    static final String INSTANCE = instanceName();

    private final NotificationMapper mapper;
    private final NotificationVendorClient vendor;
    private final NotificationPolicy props;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final ObjectProvider<NotificationBusinessApplier> appliers;   // 업무 모듈 → 알림 서비스 → 발송기 순환을 피해 늦게 찾는다
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate nested;

    private final ExternalVendors vendors;
    private final MemberLockSupport members;

    public NotificationSender(NotificationMapper mapper, NotificationVendorClient vendor, NotificationPolicy props, FieldCipher cipher,
                              Hasher hasher, ObjectProvider<NotificationBusinessApplier> appliers, Clock clock, PlatformTransactionManager tm,
                              ExternalVendors vendors, MemberLockSupport members) {
        this.members = members;
        this.vendors = vendors;
        this.mapper = mapper;
        this.vendor = vendor;
        this.props = props;
        this.cipher = cipher;
        this.hasher = hasher;
        this.appliers = appliers;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.nested = new TransactionTemplate(tm);
        this.nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    /**
     * 잡은 행: ID와 잡을 때 쓴 잠금 만료 일시.
     * @param exhausted 결과를 남기지 못한 시도가 재시도 한도를 넘음. 보내지 않고 실패로 끝낸다
     */
    public record Claim(long id, LocalDateTime lockExpiresAt, boolean exhausted) {
        public Claim(long id, LocalDateTime lockExpiresAt) { this(id, lockExpiresAt, false); }
    }

    // ------------------------------------------------------------------ 잡기

    /**
     * 보낼 행을 잡는다 (NT-22 A): 예정 일시가 지난 대기 행과 잠금이 만료된 발송 중 행, 우선순위 순, 다른 실행이 잠근 행은 건너뜀(SKIP LOCKED).
     * 잠금이 만료된 인증번호 행은 다시 보내지 않고 업체 오류로 끝낸다 (시스템 SY-47 A 반영 해석).
     */
    public List<Claim> claim(int limit) {
        return claim(limit, null);
    }

    /** keyScope: 이 발송 키와 그 하위 키(키 + ':')만 잡는다 (테스트가 한 업무의 행만 보낼 때) */
    public List<Claim> claim(int limit, String keyScope) {
        return tx.execute(s -> {
            LocalDateTime now = now();
            List<Claim> out = new ArrayList<>();
            for (long id : mapper.lockClaimable(now, limit, keyScope)) {
                NotificationSendRow r = mapper.findSend(id);
                if (NotificationType.isDirect(r.notificationTypeCd)) {
                    fail(r, "VENDOR_ERROR", null, "바로 보내는 알림의 잠금 만료", now);
                    continue;
                }
                LocalDateTime lock = now.plus(props.lockTimeout());
                boolean unfinished = "SENDING".equals(r.notificationSendStatusCd);   // 잠금 만료: 앞 시도가 결과를 남기지 못함
                boolean exhausted = unfinished && r.retryCnt >= props.retryCount();
                mapper.markSending(id, lock, INSTANCE, now, unfinished && !exhausted ? 1 : 0, ActorContext.current().type().name(), ActorContext.current().id());
                out.add(new Claim(id, lock, exhausted));
            }
            return out;
        });
    }

    // ------------------------------------------------------------------ 보내기

    /** 잡은 행 하나를 보낸다. 반환: 접수 여부 */
    public boolean send(Claim c) {
        NotificationSendRow r = mapper.findSend(c.id());
        if (!"SENDING".equals(r.notificationSendStatusCd) || !c.lockExpiresAt().equals(r.lockExpiresAt)) return false;
        if (c.exhausted()) return finishUnknown(c);
        NotificationBusinessApplier business = applier(r);
        if (adRefused(r)) return hold(c, new NotificationBusinessApplier.Hold(null), business, "AD_CONSENT_MISSING");
        NotificationBusinessApplier.Hold hold = business == null ? null : business.beforeSend(r);
        if (hold != null) return hold(c, hold, business, "BUSINESS_CONDITION_GONE");
        String recipient = recipientOf(r);
        if (recipient == null)   // 수신처가 없거나 비어 있으면 이 채널은 실패로 끝내고 다음 채널로 (구현 IM-225 반영 해석)
            return finishFailure(c, "RECIPIENT_INVALID", null, "수신처 없음", true);
        Map<String, String> vars;
        try {
            vars = textVariables(r.templateVariableJson);
        } catch (RuntimeException e) {
            return notCalled(c, e, true);
        }
        return call(c, r, recipient, vars, true);
    }

    /** 인증번호 바로 보내기 (SY-47 A): 재시도·대체 없음 */
    public void sendDirect(long id, LocalDateTime lockExpiresAt, String recipient, Map<String, String> vars) {
        try {
            call(new Claim(id, lockExpiresAt), mapper.findSend(id), recipient, vars, false);
        } catch (RuntimeException e) {
            log.warn("바로 보내는 알림 {} 결과 반영 실패", id, DbErrors.forLog(e));
        }
    }

    private boolean call(Claim c, NotificationSendRow r, String recipient, Map<String, String> vars, boolean retryAndFallback) {
        Request request;
        byte[] contentHash;
        String ver;
        byte[] recipientHash;
        try {   // 여기까지는 업체를 부르지 않았다: 템플릿 없음, 업체 사용 중지, 키 오류
            NotificationTemplateRow t = mapper.findTemplate(r.notificationTemplateId);
            if (t == null) throw new IllegalStateException("템플릿이 없습니다");
            String title = render(t.titleCn, vars);
            String body = render(t.bodyCn, vars);
            long vendorId = t.externalVendorId != null ? t.externalVendorId
                    : "EMAIL".equals(r.notificationChannelCd) ? vendors.id(props.emailVendorCd()) : vendors.id(props.messageVendorCd());
            contentHash = Hasher.sha256((title == null ? "" : title) + "\n" + body);
            ver = hasher.currentVersion();
            recipientHash = hasher.hmac(ver, recipient);
            request = new Request(vendorId, Long.toString(r.notificationSendId), r.notificationChannelCd, recipient, t.vendorTemplateCd, title, body, vars);
        } catch (RuntimeException e) {
            return notCalled(c, e, retryAndFallback);
        }
        Accepted a;
        try {
            a = vendor.send(request);
        } catch (VendorFailure f) {
            return finishFailure(c, f.failureReasonCd, f.vendorResultCodeRawVal, f.getMessage(), retryAndFallback);
        } catch (RuntimeException e) {   // 응답 없음 등: 접수됐는지 모르므로 같은 요청 키로 다시 보낸다
            log.warn("알림 발송 {} 업체 호출 실패", r.notificationSendId, e);
            return finishFailure(c, "TEMPORARY_ERROR", null, e.getClass().getSimpleName(), retryAndFallback);
        }
        return Boolean.TRUE.equals(tx.execute(s -> {
            lockMemberFor(r, false);
            NotificationSendRow cur = lockClaimed(c);
            if (cur == null) return false;
            LocalDateTime now = now();
            cur.previousStatusCd = "SENDING";
            cur.notificationSendStatusCd = "ACCEPTED";
            cur.statusChangedAt = now;
            cur.vendorAcceptedAt = a.acceptedAt();
            cur.externalVendorId = request.vendorId();
            cur.vendorRequestNo = a.vendorRequestNo();
            cur.contentHash = contentHash;
            cur.recipientHash = recipientHash;
            cur.recipientHashKeyVer = Integer.valueOf(ver);
            cur.lockExpiresAt = null;
            cur.lockOwnerInstanceNm = null;
            if (Set.of("EMAIL", "APP_PUSH").contains(cur.notificationChannelCd)) {   // 도달 결과가 없는 채널은 접수가 결과 (CK_SYS_NOTIFICATION_SEND_RESULT_AT)
                cur.resultConfirmedAt = a.acceptedAt();
                cur.retainUntilAt = retainUntil(cur);
                applyInResult(cur, a.acceptedAt());
            }
            write(cur, now);
            return true;
        }));
    }

    /** 광고인데 그 채널의 광고 수신 동의가 지금 없음. 만든 뒤에 거부한 회원에게 이미 예약된 광고가 나가지 않게 종류와 상관없이 본다 (IM-1579 A) */
    private boolean adRefused(NotificationSendRow r) {
        if (!"Y".equals(r.advertisingYn)) return false;
        String item = switch (r.notificationChannelCd) {
            case "EMAIL" -> "ADVERTISING_EMAIL";
            case "APP_PUSH" -> "ADVERTISING_PUSH";
            default -> "ADVERTISING_SMS";
        };
        return r.memberId == null || !mapper.isAdAgreed(r.memberId, item);
    }

    /** 업무 조건 때문에 지금 보내지 않음: 그때까지 대기로 돌리거나, 조건이 사라졌으면 발송 안 함으로 끝낸다. 재시도 횟수는 세지 않는다 */
    private boolean hold(Claim c, NotificationBusinessApplier.Hold hold, NotificationBusinessApplier business, String suppressReason) {
        tx.executeWithoutResult(s -> {
            NotificationSendRow cur = lockClaimed(c);
            if (cur == null) return;
            LocalDateTime now = now();
            cur.previousStatusCd = "SENDING";
            cur.statusChangedAt = now;
            cur.lockExpiresAt = null;
            cur.lockOwnerInstanceNm = null;
            if (hold.until() != null) {
                cur.notificationSendStatusCd = "PENDING";
                cur.scheduledSendAt = hold.until();
            } else {
                cur.notificationSendStatusCd = "SUPPRESSED";
                cur.suppressReasonCd = suppressReason;
                cur.resultConfirmedAt = now;
                cur.retainUntilAt = retainUntil(cur);
            }
            write(cur, now);
            if (hold.until() == null && business != null) business.onSuppressed(cur);
        });
        return false;
    }

    /** 업체를 부르기 전에 난 오류: 보낸 것이 없으므로 업체 오류와 같게 재시도하고, 한도 뒤 다음 채널로 (STB-71) */
    private boolean notCalled(Claim c, RuntimeException e, boolean retryAndFallback) {
        log.warn("알림 발송 {} 업체 호출 전 오류", c.id(), e);
        return finishFailure(c, "VENDOR_ERROR", null, "업체 호출 전 오류: " + e.getClass().getSimpleName(), retryAndFallback);
    }

    /** 결과를 남기지 못한 시도만 되풀이됨: 업체가 접수했을 수 있어 다른 채널로 보내지 않고, 법정 통지면 관리자가 확인하게 한다 (STB-71) */
    private boolean finishUnknown(Claim c) {
        tx.executeWithoutResult(s -> {
            NotificationSendRow cur = lockClaimed(c);
            if (cur == null) return;
            LocalDateTime now = now();
            fail(cur, "TEMPORARY_ERROR", null, "발송 결과를 저장하지 못한 채 재시도 한도를 넘음. 업체 접수 여부 확인 필요", now);
            alertFinalFailure(cur, now);
        });
        return false;
    }

    private boolean finishFailure(Claim c, String reason, String vendorCd, String message, boolean retryAndFallback) {
        tx.executeWithoutResult(s -> {
            lockMemberFor(mapper.findSend(c.id()), true);
            NotificationSendRow cur = lockClaimed(c);
            if (cur == null) return;
            LocalDateTime now = now();
            if (retryAndFallback && RETRY_REASONS.contains(reason) && cur.retryCnt < props.retryCount()) {
                cur.previousStatusCd = "SENDING";
                cur.notificationSendStatusCd = "PENDING";
                cur.statusChangedAt = now;
                cur.scheduledSendAt = now.plus(props.retryInterval());
                cur.retryCnt++;
                cur.vendorResultCodeRawVal = vendorCd;
                cur.vendorResultMessageCn = cut(message);
                cur.lockExpiresAt = null;
                cur.lockOwnerInstanceNm = null;
                write(cur, now);
                return;
            }
            fail(cur, reason, vendorCd, message, now);
            if (retryAndFallback) afterFailure(cur, now);
        });
        return false;
    }

    /**
     * 발송 행을 잠그기 전에: 회원에게 다음 채널의 행을 새로 넣거나(회원 FK 확인이 회원 행을 공유 잠금) 회원에 딸린 행에 반영할 때만 회원 행을 먼저 잠근다.
     * 탈퇴 확정은 회원 행을 잡은 뒤 발송 행을 고치므로, 거꾸로 잡으면 교착이 난다 (STB-51, STB-112).
     */
    private void lockMemberFor(NotificationSendRow r, boolean failed) {
        if (r.memberId == null) return;
        NotificationBusinessApplier a = failed ? null : applier(r);
        if (failed || a != null && a.locksMemberFirst()) members.lockShared(r.memberId);
    }

    private NotificationSendRow lockClaimed(Claim c) {
        NotificationSendRow cur = mapper.lockSend(c.id());
        if (!"SENDING".equals(cur.notificationSendStatusCd) || !c.lockExpiresAt().equals(cur.lockExpiresAt)) return null;
        return cur;
    }

    // ------------------------------------------------------------------ 결과 조회 (NT-18 A)

    /** 접수 행의 결과를 업체에 묻고 반영한다. 반환: 결과가 있었는지 */
    public boolean inquire(long id) {
        NotificationSendRow r = mapper.findSend(id);
        if (!"ACCEPTED".equals(r.notificationSendStatusCd) || r.resultConfirmedAt != null) return false;
        Result res = vendor.inquire(r.externalVendorId, r.vendorRequestNo);
        if (res == null) return false;
        tx.executeWithoutResult(s -> {
            lockMemberFor(r, !res.delivered());
            NotificationSendRow cur = mapper.lockSend(id);
            if (!"ACCEPTED".equals(cur.notificationSendStatusCd) || cur.resultConfirmedAt != null) return;
            LocalDateTime now = now();
            cur.vendorResultCodeRawVal = res.vendorResultCodeRawVal();
            cur.vendorResultMessageCn = cut(res.vendorResultMessage());
            if (res.delivered()) {
                cur.previousStatusCd = "ACCEPTED";
                cur.notificationSendStatusCd = "DELIVERED";
                cur.statusChangedAt = now;
                cur.resultConfirmedAt = res.resultConfirmedAt();
                cur.retainUntilAt = retainUntil(cur);
                applyInResult(cur, res.resultConfirmedAt());
                write(cur, now);
            } else {
                cur.previousStatusCd = "ACCEPTED";
                fail(cur, res.failureReasonCd() == null ? "OTHER" : res.failureReasonCd(), res.vendorResultCodeRawVal(), res.vendorResultMessage(), now);
                afterFailure(cur, now);
            }
        });
        return true;
    }

    // ------------------------------------------------------------------ 업무 반영 (NT-19 A)

    /** 업무 반영 다시 처리 (작업 SYS_NOTIFICATION_APPLY_RETRY). 반환: 이번에 반영했는지 */
    public boolean applyRetry(long id) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            lockMemberFor(mapper.findSend(id), false);
            NotificationSendRow cur = mapper.lockSend(id);
            if (!"Y".equals(cur.businessApplyRequiredYn) || cur.businessAppliedAt != null || cur.resultConfirmedAt == null || applier(cur) == null) return false;
            LocalDateTime at = "DELIVERED".equals(cur.notificationSendStatusCd) ? cur.resultConfirmedAt : cur.vendorAcceptedAt;
            applier(cur).apply(cur, at);   // 다시 처리는 저장점 없이: 실패하면 이 트랜잭션 전체를 되돌리고 다음 실행에서 다시
            return mapper.markApplied(id, now(), new NotificationSendRow()) == 1;   // 행위자 칸은 AuditInterceptor가 채움
        }));
    }

    /** 결과 트랜잭션 안의 저장점에서 업무 반영. 실패하면 업무 쪽만 되돌리고 반영 완료 일시를 비워 둔다 (다시 처리 배치) */
    private void applyInResult(NotificationSendRow cur, LocalDateTime at) {
        if (!"Y".equals(cur.businessApplyRequiredYn) || applier(cur) == null) return;   // 처리기가 아직 없는 종류는 반영 대기로 남김
        try {
            nested.executeWithoutResult(s -> applier(cur).apply(cur, at));
            cur.businessAppliedAt = now();
        } catch (RuntimeException e) {
            log.warn("알림 발송 {} 업무 반영 실패, 다시 처리 배치가 처리", cur.notificationSendId, DbErrors.forLog(e));
        }
    }

    private NotificationBusinessApplier applier(NotificationSendRow r) {
        return appliers.orderedStream().filter(a -> a.supports(r.notificationTypeCd)).findFirst().orElse(null);   // 1차 구현은 주문 3종만
    }

    // ------------------------------------------------------------------ 실패·대체 (NT-6 A, NT-20 A)

    private void fail(NotificationSendRow cur, String reason, String vendorCd, String message, LocalDateTime now) {
        if (cur.previousStatusCd == null) cur.previousStatusCd = cur.notificationSendStatusCd;
        cur.notificationSendStatusCd = "FAILED";
        cur.statusChangedAt = now;
        cur.failureReasonCd = reason;
        if (vendorCd != null) cur.vendorResultCodeRawVal = vendorCd;
        if (message != null) cur.vendorResultMessageCn = cut(message);
        cur.resultConfirmedAt = now;
        cur.retainUntilAt = retainUntil(cur);
        cur.lockExpiresAt = null;
        cur.lockOwnerInstanceNm = null;
        write(cur, now);
    }

    /** 다음 채널이 있으면 대체 행(시도 + 1, 원래 행을 가리킴), 없고 법정 통지면 관리자에게 최종 실패 알림 */
    private void afterFailure(NotificationSendRow failed, LocalDateTime now) {
        NotificationType type = failed.type();
        for (String ch = type.nextChannel(failed.notificationChannelCd); ch != null; ch = type.nextChannel(ch)) {
            NotificationTemplateRow t = mapper.findCurrentTemplate(type.name(), ch, now);
            if (t == null) continue;
            NotificationSendRow n = copyRequest(failed, ch, t.notificationTemplateId, now);
            n.sendAttemptSn = failed.sendAttemptSn + 1;
            n.fallbackOfNotificationSendId = failed.notificationSendId;
            mapper.insertSend(n);
            return;
        }
        alertFinalFailure(failed, now);
    }

    /** 법정 통지의 최종 실패를 알림 발송 조회 권한이 있는 관리자에게 알린다 */
    private void alertFinalFailure(NotificationSendRow failed, LocalDateTime now) {
        NotificationType type = failed.type();
        if (!type.legalNotice) return;
        NotificationBusinessApplier business = applier(failed);
        if (business != null && !business.alertOnFinalFailure(failed)) return;   // 업무 모듈이 다시 보낼 예정 (구현 IM-602 A)
        NotificationTemplateRow t = mapper.findCurrentTemplate(NotificationType.SYS_NOTIFICATION_FINAL_FAILURE_ALERT.name(), "EMAIL", now);
        if (t == null) {
            log.error("법정 통지 최종 실패 {} 관리자 알림 템플릿이 없습니다", failed.notificationSendId);
            return;
        }
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("알림종류", type.name());
        vars.put("업무번호", failed.businessRefTypeCd + ":" + failed.businessRefId);
        vars.put("발송번호", Long.toString(failed.notificationSendId));
        for (long admin : mapper.findActiveAdminsWithPermission("SYS_NOTIFICATION", "READ", now)) {
            NotificationSendRow a = new NotificationSendRow();
            a.sendKeyVal = NotificationType.SYS_NOTIFICATION_FINAL_FAILURE_ALERT.name() + ":" + failed.notificationSendId + ":" + admin;
            a.sendAttemptSn = 1;
            a.notificationTypeCd = NotificationType.SYS_NOTIFICATION_FINAL_FAILURE_ALERT.name();
            a.notificationChannelCd = "EMAIL";
            a.notificationTemplateId = t.notificationTemplateId;
            a.notificationSendStatusCd = "PENDING";
            a.statusChangedAt = now;
            a.scheduledSendAt = now;
            a.recipientTypeCd = "ADMIN";
            a.adminUserId = admin;
            a.templateVariableJson = NotificationService.JSON.writeValueAsString(vars);
            a.sendPrioritySn = NotificationType.SYS_NOTIFICATION_FINAL_FAILURE_ALERT.priority;
            a.businessRefTypeCd = "SYS_NOTIFICATION_SEND";
            a.businessRefId = failed.notificationSendId;
            mapper.insertSend(a);
        }
    }

    private static NotificationSendRow copyRequest(NotificationSendRow f, String channel, long templateId, LocalDateTime now) {
        NotificationSendRow n = new NotificationSendRow();
        n.sendKeyVal = f.sendKeyVal;
        n.notificationTypeCd = f.notificationTypeCd;
        n.notificationChannelCd = channel;
        n.notificationTemplateId = templateId;
        n.notificationSendStatusCd = "PENDING";
        n.statusChangedAt = now;
        n.scheduledSendAt = now;
        n.recipientTypeCd = f.recipientTypeCd;
        n.memberId = f.memberId;
        n.orderId = f.orderId;
        n.adminUserId = f.adminUserId;
        n.advertisingYn = f.advertisingYn;
        n.templateVariableJson = f.templateVariableJson;
        n.sendPrioritySn = f.sendPrioritySn;
        n.businessRefTypeCd = f.businessRefTypeCd;
        n.businessRefId = f.businessRefId;
        n.businessApplyRequiredYn = f.businessApplyRequiredYn;
        return n;
    }

    // ------------------------------------------------------------------ 도우미

    private void write(NotificationSendRow cur, LocalDateTime now) {
        if (mapper.updateState(cur) == 0)
            throw new IllegalStateException("알림 발송 " + cur.notificationSendId + "이 다른 처리에서 바뀌었습니다.");
    }

    private LocalDateTime retainUntil(NotificationSendRow r) {
        Integer m = r.type().retentionMonths;
        return r.resultConfirmedAt.plusMonths(m == null ? props.defaultRetentionMonths() : m);
    }

    /** 수신처 원문 (휴대폰은 숫자만, 이메일은 소문자). 회원·관리자만 (비회원 주문은 1차 구현 밖) */
    private String recipientOf(NotificationSendRow r) {
        RecipientContact c = switch (r.recipientTypeCd) {
            case "MEMBER" -> mapper.findMemberContact(r.memberId);
            case "ADMIN" -> mapper.findAdminContact(r.adminUserId);
            case "GUEST_INQUIRER" -> "CLM_INQUIRY".equals(r.businessRefTypeCd) ? mapper.findInquirerContact(r.businessRefId) : null;
            default -> null;
        };
        if (c == null) return null;
        try {
            return contact(c, r.notificationChannelCd);
        } catch (RuntimeException e) {   // 복호화 실패 (키 교체 누락 등): 이 채널은 수신처 오류로
            log.warn("알림 발송 {} 수신처 복호화 실패", r.notificationSendId, e);
            return null;
        }
    }

    private String contact(RecipientContact c, String channelCd) {
        if ("EMAIL".equals(channelCd)) {
            if (c.emailEnc == null) return null;
            String e = cipher.decryptToString(c.emailEnc).trim().toLowerCase();
            return e.isEmpty() ? null : e;
        }
        if (c.mobilePhoneNumberEnc == null) return null;
        String p = cipher.decryptToString(c.mobilePhoneNumberEnc).replaceAll("[^0-9]", "");
        return p.isEmpty() ? null : p;
    }

    /** 변수 JSON → 치환용 글자 맵. 목록 등 글자가 아닌 값(동의행ID, NT-62 A)은 JSON 글자로 둔다 (템플릿 본문에는 쓰지 않는 값) */
    static Map<String, String> textVariables(String json) {
        Map<String, Object> raw = NotificationService.JSON.readValue(json == null ? "{}" : json, new TypeReference<LinkedHashMap<String, Object>>() {});
        Map<String, String> out = new LinkedHashMap<>();
        raw.forEach((k, v) -> out.put(k, v == null ? "" : v instanceof String t ? t : NotificationService.JSON.writeValueAsString(v)));
        return out;
    }

    static String render(String text, Map<String, String> vars) {
        if (text == null) return null;
        String s = text;
        for (Map.Entry<String, String> e : vars.entrySet()) s = s.replace("#{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        return s;
    }

    private static String cut(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String instanceName() {
        try {
            return InetAddress.getLocalHost().getHostName() + ":" + ManagementFactory.getRuntimeMXBean().getPid();
        } catch (Exception e) {
            return "app:" + ManagementFactory.getRuntimeMXBean().getPid();
        }
    }
}
