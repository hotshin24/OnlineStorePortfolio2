package com.shop.inquiry.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.GuestRows.Applicant;
import com.shop.inquiry.domain.InquiryRows.Attachment;
import com.shop.inquiry.domain.InquiryRows.Inquiry;
import com.shop.inquiry.domain.InquiryRows.Message;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.inquiry.service.GuestCodeService.Checked;
import com.shop.inquiry.service.GuestCodeService.Outcome;
import com.shop.member.service.Normalize;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 비회원의 1:1 문의 접수 (CL-221 A). 휴대폰을 확인한 뒤에만 저장한다. 다시 보기는 {@link GuestCodeService} */
@Service
public class GuestInquiryService {

    public static final int NAME_MAX = 34;   // 신청인 이름 칸의 길이
    /** 산 주문을 골라야 하는 유형. 비회원 주문이 없는 동안에는 회원만 낸다 */
    private static final Set<String> NEEDS_ORDER = Set.of("DELIVERY_SHORTAGE_DAMAGE", "AFTER_SERVICE");

    /** 연락처와 확인. mobile은 숫자나 하이픈, agreementVersion은 고객이 본 수집 안내의 버전 */
    public record Contact(String name, String mobile, String agreementVersion, String codeId, String code) {}
    public record Input(String type, String title, String body, String name, String mobile, String agreementVersion, String codeId, String code) {
        Contact contact() { return new Contact(name, mobile, agreementVersion, codeId, code); }
    }

    /** 저장할 때 번호가 이미 쓰여 있음. 새로 저장한 사진을 되돌리려고 예외로 끝낸다 */
    static class CodeUsed extends RuntimeException {
        CodeUsed() { super(null, null, false, false); }
    }

    private final InquiryService inquiries;
    private final InquiryMapper mapper;
    private final GuestInquiryMapper guests;
    private final GuestCodeService codes;
    private final InquiryPolicy policy;
    private final StatusHistory history;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final String noticeVersion;

    public GuestInquiryService(InquiryService inquiries, InquiryMapper mapper, GuestInquiryMapper guests, GuestCodeService codes, InquiryPolicy policy, StatusHistory history, FieldCipher cipher,
                               Hasher hasher, @Value("${shop.inquiry.guest-notice-version:2026-12-25}") String noticeVersion) {
        this.inquiries = inquiries;
        this.mapper = mapper;
        this.guests = guests;
        this.codes = codes;
        this.policy = policy;
        this.history = history;
        this.cipher = cipher;
        this.hasher = hasher;
        this.noticeVersion = noticeVersion;
    }

    /** 비회원에게 보이는 유형인가 */
    public static boolean guestType(InquiryPolicy.Type t) {
        return t != null && t.open() && !NEEDS_ORDER.contains(t.code()) && !InquiryService.RIGHTS_GROUP.equals(t.groupCd());
    }

    public String noticeVersion() {
        return noticeVersion;
    }

    public String submit(Input in, List<MultipartFile> photos, SalesChannel channel, String cookie, String ip) {
        InquiryPolicy.Type type = policy.type(in.type());
        if (!guestType(type)) throw InquiryService.invalid("문의 유형을 골라 주세요.");
        String title = InquiryService.text(in.title(), InquiryService.TITLE_MAX, "제목"), body = InquiryService.text(in.body(), InquiryService.BODY_MAX, "내용");
        validate(in.contact());
        Checked c = codes.check(cookie, in.mobile(), in.codeId(), in.code(), ip);
        if (c.outcome() == Outcome.USED) return resent(c, type.code(), title, body);
        try {
            String no = inquiries.withFiles(photos, saved -> ActorContext.callAs(GuestCodeService.GUEST, () -> {
                LocalDateTime now = inquiries.now();
                accept(c, now);
                Inquiry q = received("GENERAL", type, title, channel, now);
                save(q, saved, body, now);
                guests.insertApplicant(applicant(q.inquiryId, "GUEST", in.contact(), now));
                return q.inquiryNo;
            }));
            codes.submitted(ip);
            return no;
        } catch (CodeUsed e) {   // 같은 요청이 두 번 와서 다른 쪽이 먼저 저장했다
            return resent(c, type.code(), title, body);
        }
    }

    // ---------------------------------------------------------------- 권리 요청과 함께 쓰는 것

    void validate(Contact c) {
        name(c.name(), "이름");
        GuestCodeService.phone(c.mobile());
        if (!noticeVersion.equals(c.agreementVersion())) throw InquiryService.invalid("개인정보 수집 안내가 바뀌었습니다. 쪽을 다시 열어 확인해 주세요.");
    }

    static String name(String raw, String what) {
        return InquiryService.text(Normalize.name(raw), NAME_MAX, what);
    }

    /** 번호를 쓰고 하루 접수 수를 본다. 같은 휴대폰의 접수는 한 줄로 선다 */
    void accept(Checked c, LocalDateTime now) {
        if (!codes.use(c, now)) throw new CodeUsed();
        if (guests.countReceivedSince(c.hashes(), now.toLocalDate().atStartOfDay()) >= policy.guestDailyLimit())
            throw new BusinessException(ErrorCode.CODE_DAILY_LIMIT, "오늘 낼 수 있는 문의 수를 넘었습니다. 급한 일은 전화로 알려 주세요.");
    }

    Inquiry received(String kind, InquiryPolicy.Type type, String title, SalesChannel channel, LocalDateTime now) {
        Inquiry q = new Inquiry();
        q.inquiryKindCd = kind;
        q.inquiryTypeCd = type.code();
        q.requestChannelCd = "CUSTOMER_SCREEN";
        q.salesChannelCd = channel.name();
        q.receivedAt = now;
        q.inquiryTitleNm = title;
        q.inquiryStatusCd = "RECEIVED";
        q.statusChangedAt = now;
        q.dueAt = inquiries.due(type, now);
        q.lastMessageAt = now;
        q.lastMessageWriterTypeCd = "CUSTOMER";
        return q;
    }

    void save(Inquiry q, List<Attachment> photos, String body, LocalDateTime now) {
        inquiries.insert(q, now);
        history.record(InquiryService.TABLE, q.inquiryId, "INQUIRY_STATUS_CD", null, "RECEIVED", null, now);
        inquiries.message(q.inquiryId, body, photos, now);
    }

    Applicant applicant(long inquiryId, String type, Contact c, LocalDateTime now) {
        Applicant a = contact(inquiryId, type, name(c.name(), "이름"), GuestCodeService.phone(c.mobile()));
        a.mobilePhoneVerifiedAt = now;
        a.privacyConsentedAt = now;
        a.privacyNoticeVer = noticeVersion;
        return a;
    }

    Applicant contact(long inquiryId, String type, String name, String phone) {
        String ver = hasher.currentVersion();
        Applicant a = new Applicant();
        a.inquiryId = inquiryId;
        a.applicantTypeCd = type;
        a.applicantNm = name;
        a.mobilePhoneNumberEnc = cipher.encrypt(phone);
        a.mobilePhoneNumberHash = hasher.hmac(ver, phone);
        a.hashKeyVer = Integer.valueOf(ver);
        a.resultNotificationChannelCd = "SMS";
        return a;
    }

    /** 답이 끊겨 다시 보낸 요청이면 앞에 저장한 문의의 번호를 준다. 내용이 다르면 번호를 새로 받아야 한다 */
    String resent(Checked c, String type, String title, String body) {
        for (Inquiry q : guests.findRecentOfPhone(c.hashes(), type, inquiries.now().minusMinutes(InquiryService.RESEND_MINUTES))) {
            List<Message> m = mapper.findMessages(q.inquiryId, true);
            if (title.equals(q.inquiryTitleNm) && !m.isEmpty() && body.equals(m.getFirst().messageBodyCn)) return q.inquiryNo;
        }
        throw GuestCodeService.expired();
    }
}
