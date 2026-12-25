package com.shop.inquiry.service;

import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.domain.InquiryRows.*;
import com.shop.inquiry.domain.GuestRows.LegalRequest;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.member.service.MemberLockSupport;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 상담원의 처리. 화면이 본 행 버전으로 저장한다 (CL-54 A~CL-64 A) */
@Service
public class InquiryAdminService {

    private static final Set<String> CLOSE_REASONS = Set.of("AGENT_CLOSED", "DUPLICATE_SPAM");
    private static final int REASON_MAX = 167;

    private final InquiryMapper mapper;
    private final GuestInquiryMapper guests;
    private final InquiryService inquiries;
    private final InquiryFiles files;
    private final MemberLockSupport memberLocks;
    private final NotificationService notifications;
    private final DataChangeLog changes;

    public InquiryAdminService(InquiryMapper mapper, GuestInquiryMapper guests, InquiryService inquiries, InquiryFiles files, MemberLockSupport memberLocks, NotificationService notifications, DataChangeLog changes) {
        this.mapper = mapper;
        this.guests = guests;
        this.inquiries = inquiries;
        this.files = files;
        this.memberLocks = memberLocks;
        this.notifications = notifications;
        this.changes = changes;
    }

    /** 담당을 정한다. 접수 상태였으면 처리 중이 된다 */
    @Transactional
    public void assign(long id, int rowVersion, long toAdminUserId) {
        LocalDateTime now = inquiries.now();
        Inquiry q = lock(id, rowVersion);
        requireNotEnded(q);
        if (!notifications.activeAdminsWithPermission("CLM_INQUIRY", "WRITE").contains(toAdminUserId)) throw InquiryService.invalid("문의를 처리할 수 있는 담당자를 골라 주세요.");
        assign(q, toAdminUserId, now);
        if ("RECEIVED".equals(q.inquiryStatusCd)) inquiries.change(q, "IN_PROGRESS", null, now);
        else inquiries.save(q);
    }

    private void assign(Inquiry q, long admin, LocalDateTime now) {
        if (Objects.equals(q.assignedAdminUserId, admin)) return;
        changes.record(InquiryService.TABLE, q.inquiryId, Map.of("ASSIGNED_ADMIN_USER_ID", new Object[]{q.assignedAdminUserId, admin}), "SCREEN", null, null, now);
        q.assignedAdminUserId = admin;
        q.assignedAt = now;
    }

    /**
     * 답변(ANSWERED)이나 되묻기(WAITING_CUSTOMER). 담당이 없으면 답한 사람이 담당이 된다. 고객에게 알림을 보낸다. 답변 내용은 알림에 넣지 않는다.
     * @param correctedMessageId 앞서 잘못 보낸 상담원 메시지를 바로잡는 글이면 그 번호
     */
    @Transactional
    public void answer(long id, int rowVersion, String rawBody, boolean askBack, Long correctedMessageId, long adminUserId) {
        String body = InquiryService.text(rawBody, InquiryService.BODY_MAX, "내용");
        LocalDateTime now = inquiries.now();
        Inquiry q = lock(id, rowVersion);
        requireNotEnded(q);
        if (!askBack) requireSettled(id);
        if (correctedMessageId != null) {
            Message old = mapper.findMessage(id, correctedMessageId);
            if (old == null || !"AGENT".equals(old.writerTypeCd) || !"Y".equals(old.customerVisibleYn)) throw InquiryService.invalid("바로잡을 답변을 확인해 주세요.");
        }
        Message m = agent(id, body, true, adminUserId, now);
        m.correctedInquiryMessageId = correctedMessageId;
        mapper.insertMessage(m);
        if (q.assignedAdminUserId == null) assign(q, adminUserId, now);
        if (q.firstRespondedAt == null) q.firstRespondedAt = now;
        q.lastMessageAt = now;
        q.lastMessageWriterTypeCd = "AGENT";
        if (!askBack) q.answeredAt = now;
        inquiries.change(q, askBack ? "WAITING_CUSTOMER" : "ANSWERED", null, now);
        notifications.request(NotificationType.CLM_INQUIRY_ANSWERED, recipient(q), NotificationType.CLM_INQUIRY_ANSWERED.name() + ":" + m.inquiryMessageId, "CLM_INQUIRY", id,
                Map.of("문의번호", q.inquiryNo));
    }

    /** 내부 메모. 고객에게 보이지 않고 상태도 바꾸지 않는다. 끝난 문의에도 남길 수 있다 */
    @Transactional
    public void memo(long id, String rawBody, long adminUserId) {
        String body = InquiryService.text(rawBody, InquiryService.BODY_MAX, "메모");
        Inquiry q = require(mapper.lock(id));
        mapper.insertMessage(agent(q.inquiryId, body, false, adminUserId, inquiries.now()));
    }

    @Transactional
    public void close(long id, int rowVersion, String reason) {
        if (reason == null || !CLOSE_REASONS.contains(reason)) throw InquiryService.invalid("종료 사유를 골라 주세요.");
        LocalDateTime now = inquiries.now();
        Inquiry q = lock(id, rowVersion);
        requireNotEnded(q);
        requireSettled(id);
        inquiries.end(q, "CLOSED", reason, null, now);
        inquiries.systemMessage(id, "STATUS_CHANGED", Map.of("status", "CLOSED"), now);
    }

    /** 분쟁이 남은 문의를 저절로 닫지 않게 한다 (CL-211 A 조건). 까닭을 비우면 푼다 */
    @Transactional
    public void hold(long id, int rowVersion, String reason) {
        Inquiry q = lock(id, rowVersion);
        requireNotEnded(q);
        q.autoCloseHoldReasonCn = reason == null || reason.isBlank() ? null : InquiryService.text(reason, REASON_MAX, "보류 까닭");
        if (mapper.saveHold(q) == 0) throw conflict(id);
    }

    /** 다른 고객의 정보가 든 글 등을 고객 화면에서 숨긴다. 행은 남는다 (CL-56 A) */
    @Transactional
    public void hideMessage(long id, int rowVersion, long messageId, String reason, long adminUserId) {
        String text = InquiryService.text(reason, REASON_MAX, "숨기는 까닭");
        lock(id, rowVersion);
        Message m = mapper.findMessage(id, messageId);
        if (m == null || "SYSTEM".equals(m.writerTypeCd) || !"Y".equals(m.customerVisibleYn)) throw InquiryService.invalid("숨길 수 있는 글이 아닙니다.");
        m.hiddenAt = inquiries.now();
        m.hiddenByAdminUserId = adminUserId;
        m.hiddenReasonCn = text;
        if (mapper.hideMessage(m) == 0) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 숨긴 글입니다.");
        mapper.bumpVersion(id);
    }

    /**
     * 신분증처럼 받지 않는 서류를 지운다. 되돌릴 수 없다. 파일을 먼저 지우고 행을 고친다: 거꾸로 하면 지우지 못한 파일의 자리를 잃는다.
     * 파일만 지워지고 저장이 되돌려지면 다시 눌러 끝낸다(없는 파일을 지우는 것은 오류가 아니다).
     */
    @Transactional
    public void deleteFile(long id, int rowVersion, long attachmentId) {
        LocalDateTime now = inquiries.now();
        lock(id, rowVersion);
        Attachment a = mapper.findAttachment(id, attachmentId, false);
        if (a == null) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 지운 파일입니다.");
        inquiries.systemMessage(id, "SENSITIVE_FILE_DELETED", null, now);
        mapper.markFileDeleted(attachmentId, now);
        mapper.bumpVersion(id);
        files.delete(a);
    }

    private static Message agent(long id, String body, boolean visible, long adminUserId, LocalDateTime now) {
        Message m = new Message();
        m.inquiryId = id;
        m.writerTypeCd = "AGENT";
        m.writtenByAdminUserId = adminUserId;
        m.customerVisibleYn = visible ? "Y" : "N";
        m.messageBodyCn = body;
        m.sentAt = now;
        return m;
    }

    /** 회원 → 문의 순서. 답변 알림이 회원을 가리키므로 문의를 먼저 잡으면 탈퇴 확정과 서로 기다린다 */
    private Inquiry lock(long id, int rowVersion) {
        Long member = require(mapper.find(id)).memberId;
        if (member != null) memberLocks.lockShared(member);
        Inquiry q = require(mapper.lock(id));
        if (q.rowVer != rowVersion) throw conflict(id);
        return q;
    }

    /** 탈퇴로 옮긴 문의는 화면에서 다루지 않는다. 비회원의 문의는 회원이 없다 */
    static Inquiry require(Inquiry q) {
        if (q == null || q.piiArchivedAt != null) throw InquiryService.notFound();
        return q;
    }

    static Recipient recipient(Inquiry q) {
        return q.memberId != null ? Recipient.member(q.memberId) : Recipient.guestInquirer();
    }

    /** 법정 요구는 결과를 정해야 끝난다. 답변만 하고 닫혀 기한을 놓치지 않게 (CL-222 A) */
    private void requireSettled(long id) {
        LegalRequest r = guests.findLegal(id);
        if (r != null && !r.settled()) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "요청의 결과를 먼저 정해 주세요. 더 물을 것이 있으면 되묻기로 보냅니다.");
    }

    private static void requireNotEnded(Inquiry q) {
        if (q.ended()) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "끝난 문의입니다.");
    }

    private static RowVersionConflictException conflict(long id) {
        return new RowVersionConflictException(InquiryService.TABLE, id);
    }
}
