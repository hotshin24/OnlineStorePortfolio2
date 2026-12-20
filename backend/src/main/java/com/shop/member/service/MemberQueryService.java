package com.shop.member.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.member.domain.MemberDetailRow;
import com.shop.member.domain.MemberRow;
import com.shop.member.mapper.MemberMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 내 정보 조회. 마스킹은 앱이 한다(공통 결정 5번). */
@Service
public class MemberQueryService {

    private final MemberMapper members;
    private final FieldCipher cipher;
    private final com.shop.member.mapper.LoginAccountMapper logins;
    private final java.time.Clock clock;

    public MemberQueryService(MemberMapper members, FieldCipher cipher, com.shop.member.mapper.LoginAccountMapper logins, java.time.Clock clock) {
        this.members = members;
        this.cipher = cipher;
        this.logins = logins;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public MyInfo me(long memberId) {
        MemberRow m = members.findMember(memberId);
        MemberDetailRow d = members.findDetail(memberId);
        return new MyInfo(m.getMemberNo(), m.getMemberNm(), maskEmail(cipher.decryptToString(d.getEmailEnc())),
                maskPhone(cipher.decryptToString(d.getMobilePhoneNumberEnc())), d.getNicknameNm(), m.getMemberStatusCd(),
                members.findGradeCd(m.getGradeId()), noticeDue(memberId));
    }

    private boolean noticeDue(long memberId) {
        java.time.LocalDate next = logins.findPasswordChangeNextNoticeDt(memberId);
        return next != null && !next.isAfter(java.time.LocalDate.now(clock));
    }

    /** passwordChangeNoticeDue: 비밀번호 변경 안내 일자가 오늘이거나 지났다 (90일 안내, 구현 IM-513 A, Remind me later는 /me/password/notice-later) */
    public record MyInfo(String memberNo, String name, String maskedEmail, String maskedMobilePhone, String nickname,
                         String memberStatusCd, String gradeCd, boolean passwordChangeNoticeDue) {}

    /** kim1234@example.com → ki*****@example.com */
    public static String maskEmail(String email) {
        if (email == null) return null;
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        int keep = Math.min(2, at);
        return email.substring(0, keep) + "*".repeat(at - keep) + email.substring(at);
    }

    /** 김하늘 → 김*늘, 김하 → 김*, 남궁하늘 → 남**늘 */
    static String maskName(String name) {
        if (name == null || name.isEmpty()) return name;
        int n = name.codePointCount(0, name.length());
        if (n == 1) return "*";
        String first = new String(Character.toChars(name.codePointAt(0)));
        if (n == 2) return first + "*";
        String last = new String(Character.toChars(name.codePointBefore(name.length())));
        return first + "*".repeat(n - 2) + last;
    }

    /** 01012345678 → 010-****-5678 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 8) return phone == null ? null : "***";
        return phone.substring(0, 3) + "-****-" + phone.substring(phone.length() - 4);
    }
}
