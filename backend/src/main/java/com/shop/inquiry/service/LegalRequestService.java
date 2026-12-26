package com.shop.inquiry.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.GuestRows.*;
import com.shop.inquiry.domain.InquiryRows.Inquiry;
import com.shop.inquiry.domain.InquiryRows.Message;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.inquiry.service.GuestCodeService.Checked;
import com.shop.inquiry.service.GuestCodeService.Outcome;
import com.shop.inquiry.service.GuestInquiryService.CodeUsed;
import com.shop.inquiry.service.GuestInquiryService.Contact;
import com.shop.inquiry.service.GuestTickets.Ticket;
import com.shop.member.domain.ExternalIdentityLogRow;
import com.shop.member.service.IdentityTicket;
import com.shop.member.service.IdentityVerificationService;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.service.Normalize;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 개인정보 요구와 권리침해 요청 (CL-222 A, 고객센터2 확정표 2장). 문의와 법정 요구를 함께 만들고, 결과는 사람이 정한다.
 * 휴대폰 확인은 본인 확인이 아니다. 요구를 들어주는 결과는 로그인, 본인인증, 대리권 확인 가운데 하나가 있어야 하고 DB도 같은 것을 막는다.
 */
@Service
public class LegalRequestService implements NotificationBusinessApplier {

    static final String RIGHTS = "RIGHTS_INFRINGEMENT", PRIVACY = "PRIVACY_REQUEST";
    private static final int SCOPE_MAX = 334, REASON_MAX = 334, BODY_MAX = 2000, PAGE_MAX = 500;
    private static final Map<String, String> REQUESTERS = Map.of("SELF", "GUEST", "LEGAL_REPRESENTATIVE", "LEGAL_REPRESENTATIVE", "DELEGATE", "DELEGATE");
    private static final Set<String> RESULTS = Set.of("ACCEPTED", "PARTIALLY_LIMITED", "DEFERRED", "REFUSED"), ACTIONS = Set.of("DELETED", "TEMP_MEASURE", "NO_ACTION");
    private static final String CONTACT = "고객센터";

    /** request는 개인정보 요구 종류이거나 RIGHTS_INFRINGEMENT. 회원은 연락처와 번호를 비운다 */
    public record Input(String request, String requester, String subjectName, String pageUrl, String body, String name, String mobile, String agreementVersion, String codeId, String code) {}
    public record Received(String inquiryNo, LocalDateTime receivedAt, LocalDate dueDate) {}

    private final GuestInquiryMapper legals;
    private final InquiryMapper mapper;
    private final InquiryService inquiries;
    private final GuestInquiryService guests;
    private final GuestCodeService codes;
    private final InquiryPolicy policy;
    private final CodeCache cache;
    private final MemberLockSupport memberLocks;
    private final NotificationService notifications;
    private final FieldCipher cipher;
    private final IdentityVerificationService identities;
    private final Hasher hasher;
    private final GuestAttempts attempts;
    private final TransactionTemplate tx;

    public LegalRequestService(GuestInquiryMapper legals, InquiryMapper mapper, InquiryService inquiries, GuestInquiryService guests, GuestCodeService codes, InquiryPolicy policy, CodeCache cache,
                               MemberLockSupport memberLocks, NotificationService notifications, FieldCipher cipher, IdentityVerificationService identities, Hasher hasher, GuestAttempts attempts,
                               PlatformTransactionManager tm) {
        this.legals = legals;
        this.mapper = mapper;
        this.inquiries = inquiries;
        this.guests = guests;
        this.codes = codes;
        this.policy = policy;
        this.cache = cache;
        this.memberLocks = memberLocks;
        this.notifications = notifications;
        this.cipher = cipher;
        this.identities = identities;
        this.hasher = hasher;
        this.attempts = attempts;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 접수

    private record Draft(String kind, InquiryPolicy.Type type, String request, String applicantType, String title, String body, String scope) {}

    /** @param memberId 로그인했으면 그 회원. 제재나 탈퇴 유예 중이어도 받는다 */
    public Received submit(Long memberId, Input in, SalesChannel channel, String cookie, String ip) {
        Draft d = draft(in);
        if (memberId != null) return tx.execute(s -> member(memberId, d, channel));
        Contact contact = new Contact(in.name(), in.mobile(), in.agreementVersion(), in.codeId(), in.code());
        guests.validate(contact);
        Checked c = codes.check(cookie, in.mobile(), in.codeId(), in.code(), ip);
        if (c.outcome() == Outcome.USED) return view(guests.resent(c, d.type.code(), d.title, d.body));
        try {
            Received r = ActorContext.callAs(GuestCodeService.GUEST, () -> tx.execute(s -> {
                LocalDateTime now = inquiries.now();
                guests.accept(c, now);
                Inquiry q = guests.received(d.kind, d.type, d.title, channel, now);
                guests.save(q, List.of(), d.body, now);
                legals.insertApplicant(guests.applicant(q.inquiryId, d.applicantType, contact, now));
                return legal(q, d, false, now);
            }));
            codes.submitted(ip);
            return r;
        } catch (CodeUsed e) {
            return view(guests.resent(c, d.type.code(), d.title, d.body));
        }
    }

    private Received member(long memberId, Draft d, SalesChannel channel) {
        LocalDateTime now = inquiries.now();
        mapper.lockMember(memberId);   // 답이 끊겨 다시 보낸 요청이 두 건이 되지 않게
        for (Inquiry old : mapper.findRecent(memberId, d.type.code(), now.minusMinutes(InquiryService.RESEND_MINUTES))) {
            List<Message> m = mapper.findMessages(old.inquiryId, true);
            if (d.title.equals(old.inquiryTitleNm) && !m.isEmpty() && d.body.equals(m.getFirst().messageBodyCn)) return view(old.inquiryNo);
        }
        Inquiry q = guests.received(d.kind, d.type, d.title, channel, now);
        q.memberId = memberId;
        guests.save(q, List.of(), d.body, now);
        boolean self = "GUEST".equals(d.applicantType);
        if (!self) {   // 회원이 남을 대신해 냈다: 확인 전화를 걸 이름과 번호를 계정에서 옮긴다
            Map<String, Object> m = mapper.findMemberContact(memberId);
            if (m == null || m.get("name") == null || m.get("phone") == null) throw InquiryService.invalid("계정의 이름과 휴대폰 번호를 먼저 확인해 주세요.");
            legals.insertApplicant(guests.contact(q.inquiryId, d.applicantType, GuestInquiryService.name((String) m.get("name"), "이름"), cipher.decryptToString((byte[]) m.get("phone"))));
        }
        return legal(q, d, self, now);
    }

    private Received legal(Inquiry q, Draft d, boolean loggedInSelf, LocalDateTime now) {
        LegalRequest r = new LegalRequest();
        r.inquiryId = q.inquiryId;
        r.inquiryKindCd = d.kind;
        r.privacyRequestTypeCd = d.request;
        r.requestScopeCn = d.scope;
        r.legalDueAt = d.request == null ? now.plusDays(1) : q.dueAt;   // 개인정보는 관리자 목표와 같은 접수 기한. 권리침해는 "지체 없이": 하루 [제안]
        if (loggedInSelf) {
            r.identityVerificationMethodCd = "MEMBER_LOGIN";
            r.identityVerifiedAt = now;
        }
        legals.insertLegal(r);
        return new Received(q.inquiryNo, q.receivedAt, r.legalDueAt.toLocalDate());
    }

    private Received view(String inquiryNo) {
        Inquiry q = mapper.findByNo(inquiryNo);
        return new Received(q.inquiryNo, q.receivedAt, legals.findLegal(q.inquiryId).legalDueAt.toLocalDate());
    }

    private Draft draft(Input in) {
        boolean rights = RIGHTS.equals(in.request());
        CodeRows.Value request = rights || in.request() == null ? null : cache.find("PRIVACY_REQUEST_TYPE", in.request());
        if (!rights && (request == null || !"Y".equals(request.useYn))) throw InquiryService.invalid("요청의 종류를 골라 주세요.");
        String who = in.requester() == null ? null : REQUESTERS.get(in.requester());
        if (who == null) throw InquiryService.invalid("누구의 정보인지 골라 주세요.");
        InquiryPolicy.Type type = policy.type(rights ? RIGHTS : PRIVACY);
        if (type == null || !type.open()) throw new BusinessException(ErrorCode.INQUIRY_NOT_OPEN, "아직 화면에서 받지 않는 요청입니다.");
        String text = InquiryService.text(in.body(), BODY_MAX, "내용");
        StringBuilder head = new StringBuilder();
        if (rights) head.append("Page: ").append(InquiryService.text(in.pageUrl(), PAGE_MAX, "쪽 주소")).append('\n');
        if (!"GUEST".equals(who)) head.append("For: ").append(GuestInquiryService.name(in.subjectName(), "정보주체의 이름")).append('\n');
        String body = head.isEmpty() ? text : head.append('\n').append(text).toString();
        return new Draft(rights ? RIGHTS : PRIVACY, type, rights ? null : in.request(), who, rights ? "Rights violation report" : "Privacy request: " + request.codeEnglishNm, body,
                cut(rights ? InquiryService.text(in.pageUrl(), PAGE_MAX, "쪽 주소") : text));
    }

    /** 요청 범위 칸은 짧다. 전체 글은 문의의 첫 메시지에 있다 */
    private static String cut(String s) {
        return s.codePointCount(0, s.length()) <= SCOPE_MAX ? s : s.substring(0, s.offsetByCodePoints(0, SCOPE_MAX - 1)) + "…";
    }

    // ---------------------------------------------------------------- 비회원의 본인 확인

    /**
     * 비회원이 자기 요구의 본인인증을 마쳤다. 이름과 휴대폰이 신청인과 같을 때만 확인한 것으로 하고, 그 요구 하나에만 쓴다.
     * 받은 생년월일과 CI는 저장하지 않는다. 대리인은 본인인증을 해도 대리권이 확인된 것이 아니라 여기서 받지 않는다.
     */
    public void verifyIdentity(Ticket opened, IdentityTicket identity) {
        String purpose = IdentityVerificationService.PRIVACY_REQUEST;
        ExternalIdentityLogRow row = identities.usable(identity, purpose, null);
        if (!attempts.acquire("identity:" + opened.inquiryId(), GuestAttempts.RECOVERY_MAX, GuestAttempts.DAY)) throw new BusinessException(ErrorCode.CODE_DAILY_LIMIT, "오늘은 더 확인할 수 없습니다.");
        String phone = Normalize.phone(identity.result().mobilePhone()), name = Normalize.name(identity.result().name());
        boolean same = Boolean.TRUE.equals(ActorContext.callAs(GuestCodeService.GUEST, () -> tx.execute(s -> {
            Inquiry q = lockInquiry(opened.inquiryId());
            Applicant a = legals.lockApplicant(q.inquiryId);
            LegalRequest r = legals.lockLegal(q.inquiryId);
            if (r == null || !r.privacy() || a == null) throw InquiryService.invalid("개인정보에 관한 요청이 아닙니다.");
            if (a.representative()) throw InquiryService.invalid("대리인의 요청은 고객센터에서 대리권을 확인합니다.");
            if (r.settled() || q.ended()) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 결과를 정한 요청입니다.");
            identities.consume(row, purpose, null);   // 맞지 않아도 이 인증은 다시 쓰지 못한다
            if (phone == null || name == null || !name.equals(Normalize.name(a.applicantNm)) || legals.findForLookup(q.inquiryNo, hasher.hmacAllVersions(phone)) == null) return false;
            r.identityVerificationMethodCd = "IDENTITY_VERIFICATION";
            r.identityVerifiedAt = inquiries.now();
            save(r);
            mapper.bumpVersion(q.inquiryId);
            return true;
        })));
        if (!same) throw new BusinessException(ErrorCode.RECOVERY_MISMATCH, "확인한 정보가 문의와 맞지 않습니다.");
    }

    // ---------------------------------------------------------------- 처리

    /** 대리권을 확인했다. 무엇을 보고 확인했는지 적는다. 서류의 번호는 적지 않는다 */
    @Transactional
    public void verifyRepresentative(long id, int rowVersion, String basis, long adminUserId) {
        String text = InquiryService.text(basis, REASON_MAX, "확인한 내용");
        LocalDateTime now = inquiries.now();
        lockInquiry(id);
        Applicant a = legals.lockApplicant(id);
        LegalRequest r = lock(id, rowVersion);
        if (a == null || !a.representative()) throw InquiryService.invalid("대리인이 낸 요청이 아닙니다.");
        if (r.settled()) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 결과를 정한 요청입니다.");
        r.identityVerificationMethodCd = "REPRESENTATIVE_AUTHORITY";
        r.identityVerifiedAt = now;
        r.identityVerifiedByAdminUserId = adminUserId;
        r.representationBasisCn = text;
        save(r);
    }

    /**
     * 결과를 정하고 알린다. 연기한 것은 뒤에 마지막 결과로 바꾼다. 마지막 결과는 바꾸지 못한다.
     * @param result 개인정보 요구면 수용·일부 제한·연기·거절, 권리침해면 삭제·임시조치·조치 안 함
     */
    @Transactional
    public void decide(long id, int rowVersion, String result, String rawReason, LocalDate deferredUntil, long adminUserId) {
        LocalDateTime now = inquiries.now();
        Inquiry q = lockInquiry(id);
        LegalRequest r = lock(id, rowVersion);
        if (r.settled()) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 결과를 정한 요청입니다.");
        if (q.ended()) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "끝난 문의입니다.");
        if (result == null || !(r.privacy() ? RESULTS : ACTIONS).contains(result)) throw InquiryService.invalid("결과를 골라 주세요.");
        if (Set.of("ACCEPTED", "PARTIALLY_LIMITED").contains(result) && r.identityVerifiedAt == null)
            throw new BusinessException(ErrorCode.LEGAL_IDENTITY_REQUIRED, "본인이나 대리권을 확인한 뒤에 정할 수 있습니다. 휴대폰 번호를 확인한 것은 본인 확인이 아닙니다.");
        boolean defer = "DEFERRED".equals(result), needsReason = !Set.of("ACCEPTED", "DELETED", "TEMP_MEASURE").contains(result);
        String reason = needsReason || rawReason != null && !rawReason.isBlank() ? InquiryService.text(rawReason, REASON_MAX, "까닭") : null;
        if (defer && (deferredUntil == null || !deferredUntil.isAfter(now.toLocalDate()))) throw InquiryService.invalid("연기가 끝나는 날을 내일 이후로 골라 주세요.");
        if (r.privacy()) r.privacyResultCd = result;
        else r.rightsActionCd = result;
        r.resultDecidedAt = now;
        r.processedByAdminUserId = adminUserId;
        r.resultReasonCn = reason;
        r.resultNotifiedAt = null;
        if (defer) {
            r.deferralReasonCn = reason;
            r.deferredUntilDt = deferredUntil;
            r.deferralNotifiedAt = null;
        }
        save(r);
        if (!defer) {   // 연기는 아직 처리 중이다
            if (q.firstRespondedAt == null) q.firstRespondedAt = now;
            q.answeredAt = now;
            inquiries.change(q, "ANSWERED", null, now);
            inquiries.systemMessage(id, "STATUS_CHANGED", Map.of("status", "ANSWERED"), now);
        } else {
            q.dueAt = deferredUntil.atStartOfDay();
            inquiries.save(q);
        }
        notify(q, r);
    }

    private void notify(Inquiry q, LegalRequest r) {
        NotificationType type = r.privacy() ? NotificationType.CLM_PRIVACY_REQUEST_RESULT : NotificationType.CLM_RIGHTS_ACTION_NOTICE;
        String until = "DEFERRED".equals(r.privacyResultCd) ? " (" + r.deferredUntilDt + "까지)" : "", reason = r.resultReasonCn == null ? "" : "사유: " + r.resultReasonCn + ". ";
        String result = name(r.privacy() ? "PRIVACY_REQUEST_RESULT" : "INQUIRY_RIGHTS_ACTION", r.privacy() ? r.privacyResultCd : r.rightsActionCd) + until;
        Map<String, String> vars = r.privacy()
                ? Map.of("요구종류", name("PRIVACY_REQUEST_TYPE", r.privacyRequestTypeCd), "문의번호", q.inquiryNo, "처리결과", result, "사유", reason, "문의처", CONTACT)
                : Map.of("문의번호", q.inquiryNo, "처리결과", result, "사유", reason, "문의처", CONTACT);
        notifications.request(type, InquiryAdminService.recipient(q), type.name() + ":" + q.inquiryId + ":" + r.rowVer, InquiryService.TABLE, q.inquiryId, vars);
    }

    private String name(String group, String code) {
        CodeRows.Value v = cache.find(group, code);
        return v == null ? code : v.codeNm;
    }

    /** 상담원이 접수 때 적은 번호로 다시 걸어 확인했다: 잠금만 푼다. 내용을 보여 주거나 번호를 바꾸지 않는다 (CL-228) */
    @Transactional
    public void unlockLookup(long id) {
        lockInquiry(id);
        Applicant a = legals.lockApplicant(id);
        if (a == null || a.lookupLockedAt == null && a.lookupFailureCnt == 0) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "잠긴 문의가 아닙니다.");
        legals.saveLookup(id, 0, null);
    }

    public record ContactView(String name, String mobile) {}

    @Transactional(readOnly = true)
    public ContactView contact(long id) {
        InquiryAdminService.require(mapper.find(id));
        Applicant a = legals.findApplicant(id);
        if (a == null || a.applicantNm == null) throw InquiryService.notFound();
        return new ContactView(a.applicantNm, a.mobilePhoneNumberEnc == null ? null : cipher.decryptToString(a.mobilePhoneNumberEnc));
    }

    /** 회원 → 문의 → 신청인 → 법정 요구 */
    private Inquiry lockInquiry(long id) {
        Long member = InquiryAdminService.require(mapper.find(id)).memberId;
        if (member != null) memberLocks.lockShared(member);
        return InquiryAdminService.require(mapper.lock(id));
    }

    private LegalRequest lock(long id, int rowVersion) {
        LegalRequest r = legals.lockLegal(id);
        if (r == null) throw InquiryService.invalid("개인정보나 권리에 관한 요청이 아닙니다.");
        if (r.rowVer != rowVersion) throw new RowVersionConflictException("CLM_INQUIRY_LEGAL_REQUEST", id);
        return r;
    }

    private void save(LegalRequest r) {
        if (legals.saveLegal(r) == 0) throw new RowVersionConflictException("CLM_INQUIRY_LEGAL_REQUEST", r.inquiryId);
        r.rowVer++;
    }

    // ---------------------------------------------------------------- 통지한 때

    @Override
    public boolean supports(String type) {
        return NotificationType.CLM_PRIVACY_REQUEST_RESULT.name().equals(type) || NotificationType.CLM_RIGHTS_ACTION_NOTICE.name().equals(type);
    }

    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) {
        String[] key = row.sendKeyVal.split(":");
        legals.markNotified(Long.parseLong(key[1]), Integer.parseInt(key[2]), at);
    }
}
