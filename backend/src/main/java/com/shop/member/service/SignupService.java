package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberProperties;
import com.shop.member.domain.ConsentRow;
import com.shop.member.domain.IdentityVerificationLogRow;
import com.shop.member.domain.LoginAccountRow;
import com.shop.member.domain.MemberDetailRow;
import com.shop.member.domain.MemberRow;
import com.shop.member.mapper.ConsentMapper;
import com.shop.member.mapper.IdentityVerificationLogMapper;
import com.shop.member.mapper.LoginAccountMapper;
import com.shop.member.mapper.MemberMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 회원 가입 (4-2, C-107, C-183, C-188). 본인인증 결과 소비, 회원·회원 상세·이메일 로그인 계정·동의 행을 한 트랜잭션에서 만든다.
 * 회원 자격·실적과 개인 설정 테이블은 2차라 만들지 않는다(C-168, C-171). 상태 이력(SYS_STATUS_HIST)은 SYS 설계 뒤(IM-8 A).
 */
@Service
public class SignupService {

    /** 필수 동의 (17-3): 이용약관, 개인정보 수집·이용. DB CHECK와 같다. */
    static final Set<String> REQUIRED = Set.of("TERMS_OF_SERVICE", "PRIVACY_NOTICE");
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    private final MemberMapper members;
    private final LoginAccountMapper accounts;
    private final ConsentMapper consents;
    private final IdentityVerificationLogMapper logs;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final PasswordEncoder passwords;
    private final MemberProperties props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public SignupService(MemberMapper members, LoginAccountMapper accounts, ConsentMapper consents, IdentityVerificationLogMapper logs,
                         FieldCipher cipher, Hasher hasher, PasswordEncoder passwords, MemberProperties props, Clock clock) {
        this.members = members;
        this.accounts = accounts;
        this.consents = consents;
        this.logs = logs;
        this.cipher = cipher;
        this.hasher = hasher;
        this.passwords = passwords;
        this.props = props;
        this.clock = clock;
    }

    /** @return 공개 회원번호 */
    @Transactional
    public String signup(JoinTicket ticket, SignupCommand cmd) {
        if (ticket == null) throw invalid();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDate today = now.toLocalDate();

        IdentityVerificationLogRow idv = logs.find(ticket.logId(), ticket.occurredAt());
        if (idv == null || !"SUCCESS".equals(idv.getVerificationResultCd()) || !"JOIN".equals(idv.getVerificationPurposeCd())
                || idv.getUsedAt() != null || idv.getMemberId() != null
                || idv.getCompletedAt().isBefore(now.minus(props.identityResultValidity()))) throw invalid();
        if (Period.between(ticket.birthDate(), today).getYears() < 14)
            throw new BusinessException(ErrorCode.UNDER_14, "만 14세 미만은 가입할 수 없습니다.");
        checkConsents(cmd.consents());
        if (members.findIdByCiHash(idv.getCiHash()) != null)
            throw new BusinessException(ErrorCode.ALREADY_MEMBER, "이미 가입한 회원입니다. 아이디 찾기를 이용하세요.");
        String email = Normalize.email(cmd.email());
        if (members.findIdByEmailHashes(hasher.hmacAllVersions(email)) != null)
            throw new BusinessException(ErrorCode.EMAIL_IN_USE, "이미 사용 중인 이메일입니다.");
        Long gradeId = members.findDefaultGradeId(today);
        if (gradeId == null) throw new BusinessException(ErrorCode.NO_DEFAULT_GRADE, "가입 등급이 설정되지 않았습니다.");

        MemberRow m = new MemberRow().setMemberStatusCd("ACTIVE").setMemberStatusChangedAt(now).setJoinedAt(now)
                .setAnalyticsIdentifierVal(UUID.randomUUID().toString()).setCiHash(idv.getCiHash()).setMemberNm(ticket.name())
                .setBirthDt(ticket.birthDate()).setLastActivityAt(now).setGradeId(gradeId).setGradeAppliedAt(now);
        m.setCreatedByTypeCd(ActorType.MEMBER);
        m.setCreatedBy("0"); // INSERT 직후 본인 ID로 바꾼다
        insertWithMemberNo(m);
        long memberId = m.getMemberId();
        members.fillCreatedByMemberSelf(memberId);

        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            String ver = hasher.currentVersion();
            String phone = ticket.mobilePhone();
            members.insertDetail(new MemberDetailRow().setMemberId(memberId)
                    .setEmailEnc(cipher.encrypt(email)).setEmailHash(hasher.hmac(ver, email))
                    .setMobilePhoneNumberEnc(cipher.encrypt(phone)).setMobilePhoneNumberHash(hasher.hmac(ver, phone))
                    .setMobileCarrierCd(ticket.mobileCarrierCd())
                    .setMemberNameBirthDateHash(hasher.hmac(ver, ticket.name() + "|" + ticket.birthDate().format(YMD)))
                    .setMemberNameMobilePhoneLastFourDigitsHash(phone == null || phone.length() < 4 ? null
                            : hasher.hmac(ver, ticket.name() + "|" + phone.substring(phone.length() - 4)))
                    .setHashKeyVer(ver).setBirthMonthDayVal(ticket.birthDate().format(DateTimeFormatter.ofPattern("MMdd")))
                    .setGenderCd(ticket.genderCd()).setForeignerYn(ticket.foreigner() ? "Y" : "N")
                    .setNicknameNm(blankToNull(cmd.nickname())).setLastIdentityVerifiedAt(idv.getCompletedAt()));
            com.shop.member.domain.JoinAttributionRow ja = new com.shop.member.domain.JoinAttributionRow();
            ja.memberId = memberId;
            ja.joinChannelCd = cmd.channelCd();
            ja.joinLoginTypeCd = "EMAIL";   // 1차 가입은 이메일만 (소셜은 2차)
            ja.joinAgeGroupCd = com.shop.member.domain.JoinAttributionRow.ageGroup(Period.between(ticket.birthDate(), today).getYears());
            members.insertJoinAttribution(ja);   // 통계 가입 채널 (구현 IM-214 A, 회원 C-288 A)
            accounts.insert(new LoginAccountRow().setMemberId(memberId).setLoginTypeCd("EMAIL")
                    .setPasswordHash(passwords.encode(cmd.password())).setPasswordChangedAt(now)
                    .setPasswordChangeNextNoticeDt(today.plusDays(props.passwordChangeNoticeCycle().toDays())));
            for (SignupCommand.ConsentItem c : cmd.consents()) {
                consents.insert(new ConsentRow().setMemberId(memberId).setConsentItemCd(c.itemCd()).setAgreedYn(c.agreed() ? "Y" : "N")
                        .setTermsVer(blankToNull(c.termsVer())).setConsentChangedAt(now).setConsentPathCd("JOIN")
                        .setChannelCd(cmd.channelCd()).setRequestIp(cmd.requestIp()));
            }
            idv.setUsedAt(now).setMemberId(memberId);
            if (logs.consumeForJoin(idv, now.minus(props.identityResultValidity())) == 0) throw invalid();
        }
        return m.getMemberNo();
    }


    /** 공개 회원번호 M + 무작위 숫자 10자리, UK 충돌이면 다시 만든다 (5-2). MySQL은 UK 오류가 그 문장만 되돌려 트랜잭션은 이어진다. */
    private void insertWithMemberNo(MemberRow m) {
        for (int i = 0; ; i++) {
            m.setMemberNo(String.format("M%010d", Math.floorMod(random.nextLong(), 10_000_000_000L)));
            try {
                members.insertMember(m);
                return;
            } catch (DuplicateKeyException e) {
                String msg = String.valueOf(e.getMostSpecificCause().getMessage());
                if (msg.contains("UK_MBR_MEMBER_CI_HASH"))
                    throw new BusinessException(ErrorCode.ALREADY_MEMBER, "이미 가입한 회원입니다. 아이디 찾기를 이용하세요.");
                if (!msg.contains("UK_MBR_MEMBER_MEMBER_NO") || i >= 4) throw e;
            }
        }
    }

    private static void checkConsents(List<SignupCommand.ConsentItem> items) {
        for (String req : REQUIRED) {
            boolean ok = items != null && items.stream().anyMatch(c -> req.equals(c.itemCd()) && c.agreed()
                    && c.termsVer() != null && !c.termsVer().isBlank());
            if (!ok) throw new BusinessException(ErrorCode.REQUIRED_CONSENT_MISSING, "필수 동의가 없습니다: " + req);
        }
        if (items.stream().map(SignupCommand.ConsentItem::itemCd).distinct().count() != items.size())
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 동의 항목이 두 번 있습니다.");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.IDENTITY_VERIFICATION_INVALID, "본인인증 결과가 없거나 만료됐습니다. 다시 인증하세요.");
    }
}
