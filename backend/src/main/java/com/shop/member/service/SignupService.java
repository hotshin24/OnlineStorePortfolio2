package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.ConsentRow;
import com.shop.member.domain.ExternalIdentityLogRow;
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
 * 회원 자격·실적과 개인 설정 테이블은 2차라 만들지 않는다(C-168, C-171). 가입도 상태 이력(없음 → 정상) 1행 (구현 IM-238 A).
 * 인증한 번호를 다른 회원이 갖고 있으면(재할당, C-15) 그 회원의 휴대폰 값을 비우고 재인증을 요구한 뒤 가입한다. 계정은 합치지 않는다.
 * 같은 CI의 탈퇴 회원 중 재가입 신규 혜택 제한이 끝나지 않은 사람이 있으면 가장 늦은 만료일을 새 회원 행에 복사한다 (39-2, C-134 A, IM-243 A).
 */
@Service
public class SignupService {

    /** 필수 동의 (17-3): 이용약관, 개인정보 수집·이용. DB CHECK와 같다. */
    static final Set<String> REQUIRED = com.shop.member.domain.ConsentItems.REQUIRED;
    /** 동의(Y)일 때 문서 버전이 필요한 개인정보 동의 5개 (MBR_CONSENT TERMS_VER 설명) */
    static final Set<String> VERSIONED_OPTIONAL = com.shop.member.domain.ConsentItems.VERSIONED_OPTIONAL;
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    private final MemberMapper members;
    private final com.shop.member.mapper.MemberGradeMapper grades;
    private final LoginAccountMapper accounts;
    private final ConsentMapper consents;
    private final IdentityVerificationLogMapper logs;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final PasswordEncoder passwords;
    private final MemberPolicy props;
    private final MemberPasswordPolicy policy;
    private final com.shop.common.history.StatusHistory history;
    private final AdConsentNotices adNotices;
    private final JoinAttributions attributions;
    private final com.shop.member.social.SocialAccounts socials;
    private final com.shop.member.mapper.MemberAccountMapper memberLocks;
    private final MemberAccountService memberAccounts;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    private final com.shop.member.setting.MemberSettingService settings;
    private final com.shop.member.eligibility.EligibilityService eligibility;

    public SignupService(MemberMapper members, com.shop.member.mapper.MemberGradeMapper grades, LoginAccountMapper accounts, ConsentMapper consents, IdentityVerificationLogMapper logs,
                         FieldCipher cipher, Hasher hasher, PasswordEncoder passwords, MemberPolicy props,
                         com.shop.common.history.StatusHistory history, MemberPasswordPolicy policy, AdConsentNotices adNotices, JoinAttributions attributions,
                         com.shop.member.social.SocialAccounts socials, com.shop.member.mapper.MemberAccountMapper memberLocks,
                         MemberAccountService memberAccounts, Clock clock,
                         com.shop.member.setting.MemberSettingService settings, com.shop.member.eligibility.EligibilityService eligibility) {
        this.memberAccounts = memberAccounts;
        this.memberLocks = memberLocks;
        this.eligibility = eligibility;
        this.settings = settings;
        this.members = members;
        this.grades = grades;
        this.accounts = accounts;
        this.consents = consents;
        this.logs = logs;
        this.cipher = cipher;
        this.hasher = hasher;
        this.passwords = passwords;
        this.props = props;
        this.policy = policy;
        this.history = history;
        this.adNotices = adNotices;
        this.attributions = attributions;
        this.socials = socials;
        this.clock = clock;
    }

    /**
     * 가입 진행 쿠키의 본인인증 결과를 가입 전에 보여 준다 (구현 IM-463 A, 설계 로그인·가입 화면 ①).
     * 가입과 같은 검사로 쓸 수 있는 결과인지 확인하고 소비하지 않는다. 같은 CI 회원이 있으면 가린 이메일(탈퇴로 지워졌으면 NULL)을 준다.
     */
    @Transactional(readOnly = true)
    public JoinPreview preview(JoinTicket ticket) {
        if (ticket == null) throw invalid();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        ExternalIdentityLogRow idv = logs.find(ticket.logId(), ticket.occurredAt());
        if (idv == null || !"SUCCESS".equals(idv.getVerificationResultCd()) || !"JOIN".equals(idv.getVerificationPurposeCd())
                || idv.getVerificationResultUsedAt() != null || idv.getMemberId() != null
                || idv.getVerificationCompletedAt().isBefore(now.minus(props.identityResultValidity()))) throw invalid();
        Long memberId = members.findIdByCiHash(idv.getCiHash());
        String maskedEmail = null;
        if (memberId != null) {
            MemberDetailRow d = members.findDetail(memberId);
            if (d != null && d.getEmailEnc() != null) maskedEmail = MemberQueryService.maskEmail(cipher.decryptToString(d.getEmailEnc()));
        }
        boolean under14 = Period.between(ticket.birthDate(), now.toLocalDate()).getYears() < 14;
        return new JoinPreview(MemberQueryService.maskName(ticket.name()), ticket.birthDate(),
                MemberQueryService.maskPhone(ticket.mobilePhone()), under14, memberId != null, maskedEmail);
    }

    public record JoinPreview(String maskedName, LocalDate birthDate, String maskedMobilePhone, boolean under14,
                              boolean alreadyMember, String maskedEmail) {}

    /**
     * 소셜 가입 정보 (구현 IM-925 A·IM-926 A): 이메일 로그인 행 대신 그 소셜 로그인 행을 만든다(비밀번호 없음, 3-3).
     * 응답 원문·리프레시 토큰은 암호문. 제공자가 인증한 이메일이면 회원 상세 이메일 인증을 Y로 (30-7).
     */
    public record SocialJoin(String provider, String externalId, boolean emailVerified, byte[] profileJsonEnc, byte[] refreshTokenEnc) {}

    public record Created(long memberId, String memberNo) {}

    /** @return 공개 회원번호 */
    @Transactional
    public String signup(JoinTicket ticket, SignupCommand cmd) {
        return create(ticket, cmd, null).memberNo();
    }

    /** 소셜 가입 (구현 IM-926 A): 본인인증 결과를 쓰고, 이메일 로그인 행 대신 소셜 로그인 행 */
    @Transactional
    public Created signupSocial(JoinTicket ticket, SignupCommand cmd, SocialJoin social) {
        return create(ticket, cmd, social);
    }

    /**
     * 이미 가입한 사람이 소셜로 시작한 경우 (구현 IM-927 B, 설계 29-1 "중복 계정은 소셜 연결로 미리 막는다"):
     * 가입용 본인인증 결과의 CI가 기존 회원과 같으면 그 결과를 소비하고 소셜 로그인 행을 그 회원에 붙인다. 같은 수단이 이미 있으면 409.
     * @return 연결한 회원 ID, CI가 같은 회원이 없으면 null(새로 가입)
     */
    @Transactional
    public Long linkByIdentity(JoinTicket ticket, SocialJoin social) {
        if (ticket == null) throw invalid();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        ExternalIdentityLogRow idv = usableJoin(ticket, now);
        Long memberId = members.findIdByCiHash(idv.getCiHash());
        if (memberId == null) return null;
        var member = memberLocks.lockMember(memberId);   // 회원 행 → 로그인 계정 행 순서 (STB-49)
        if (member != null && "WITHDRAWAL_PENDING".equals(member.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWAL_PENDING, "탈퇴 유예 중에는 새 로그인 수단을 연결할 수 없습니다. 탈퇴를 철회한 뒤 다시 시도하세요.");
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            idv.setVerificationResultUsedAt(now).setMemberId(memberId);
            if (logs.consumeForJoin(idv, now.minus(props.identityResultValidity())) == 0) throw invalid();
            socials.insertSocialFor(memberId, social, now);
        }
        return memberId;
    }

    private ExternalIdentityLogRow usableJoin(JoinTicket ticket, LocalDateTime now) {
        ExternalIdentityLogRow idv = logs.find(ticket.logId(), ticket.occurredAt());
        if (idv == null || !"SUCCESS".equals(idv.getVerificationResultCd()) || !"JOIN".equals(idv.getVerificationPurposeCd())
                || idv.getVerificationResultUsedAt() != null || idv.getMemberId() != null
                || idv.getVerificationCompletedAt().isBefore(now.minus(props.identityResultValidity()))) throw invalid();
        return idv;
    }

    private Created create(JoinTicket ticket, SignupCommand cmd, SocialJoin social) {
        if (ticket == null) throw invalid();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDate today = now.toLocalDate();

        ExternalIdentityLogRow idv = usableJoin(ticket, now);
        if (Period.between(ticket.birthDate(), today).getYears() < 14)
            throw new BusinessException(ErrorCode.UNDER_14, "만 14세 미만은 가입할 수 없습니다.");
        checkConsents(cmd.consents());
        if (social == null) policy.check(cmd.password(), cmd.email());   // C-294 A, 구현 IM-374 A (소셜 가입은 비밀번호 없음)
        if (members.findIdByCiHash(idv.getCiHash()) != null)
            throw new BusinessException(ErrorCode.ALREADY_MEMBER, "이미 가입한 회원입니다. 아이디 찾기를 이용하세요.");
        String email = Normalize.email(cmd.email());
        if (members.findIdByEmailHashes(hasher.hmacAllVersions(email)) != null)
            throw new BusinessException(ErrorCode.EMAIL_IN_USE, "이미 사용 중인 이메일입니다.");
        Long gradeId = members.findDefaultGradeId(today);
        if (gradeId == null) throw new BusinessException(ErrorCode.NO_DEFAULT_GRADE, "가입 등급이 설정되지 않았습니다.");
        // 통신사가 다시 준 번호면 이전 보유 회원을 새 회원 행보다 먼저 잠근다 (C-15, 회원 ID 순)
        List<Long> holders = memberAccounts.lockPhoneHolders(ticket.mobilePhone(), null);

        MemberRow m = new MemberRow().setMemberStatusCd("ACTIVE").setMemberStatusChangedAt(now).setJoinedAt(now)
                .setAnalyticsIdentifierVal(UUID.randomUUID().toString()).setCiHash(idv.getCiHash()).setMemberNm(ticket.name())
                .setBirthDt(ticket.birthDate()).setLastActivityAt(now).setGradeId(gradeId).setGradeAppliedAt(now)
                .setNewMemberBenefitRestrictionEndDt(members.findRejoinRestrictionEnd(idv.getCiHash(), today));
        m.setCreatedByTypeCd(ActorType.MEMBER);
        m.setCreatedBy("0"); // INSERT 직후 본인 ID로 바꾼다
        insertWithMemberNo(m);
        long memberId = m.getMemberId();
        members.fillCreatedByMemberSelf(memberId);
        memberAccounts.clearReassignedPhones(holders, memberId, now);   // 휴대폰 해시가 UK라 내 상세 행보다 먼저 비운다

        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            history.record("MBR_MEMBER", memberId, "MEMBER_STATUS_CD", null, "ACTIVE", "회원 가입", now);
            String ver = hasher.currentVersion();
            String phone = ticket.mobilePhone();
            members.insertDetail(new MemberDetailRow().setMemberId(memberId)
                    .setEmailEnc(cipher.encrypt(email)).setEmailHash(hasher.hmac(ver, email))
                    .setMobilePhoneNumberEnc(cipher.encrypt(phone)).setMobilePhoneNumberHash(hasher.hmac(ver, phone))
                    .setMobileCarrierCd(ticket.mobileCarrierCd())
                    .setMemberNameBirthDateHash(hasher.hmac(ver, ticket.name() + "|" + ticket.birthDate().format(YMD)))
                    .setMemberNameMobilePhoneNumberLastFourDigitsHash(phone == null || phone.length() < 4 ? null
                            : hasher.hmac(ver, ticket.name() + "|" + phone.substring(phone.length() - 4)))
                    .setHashKeyVer(ver).setBirthMonthDayVal(ticket.birthDate().format(DateTimeFormatter.ofPattern("MMdd")))
                    .setGenderCd(ticket.genderCd()).setForeignerYn(ticket.foreigner() ? "Y" : "N")
                    .setNicknameNm(blankToNull(cmd.nickname())).setLastIdentityVerifiedAt(idv.getVerificationCompletedAt()));
            settings.create(memberId);   // 개인 설정 1행 (C-326 A)
            eligibility.create(memberId);   // 자격·제한·실적 1행 (C-171 A)
            com.shop.member.domain.JoinAttributionRow ja = new com.shop.member.domain.JoinAttributionRow();
            ja.memberId = memberId;
            ja.joinChannelCd = cmd.salesChannelCd();
            ja.joinLoginTypeCd = social == null ? "EMAIL" : social.provider();   // 소셜 로그인 1차 (구현 IM-925 A)
            ja.joinAgeGroupCd = com.shop.member.domain.JoinAttributionRow.ageGroup(Period.between(ticket.birthDate(), today).getYears());
            grades.insertHist(com.shop.member.domain.MemberGradeRows.Hist.of(memberId, null, gradeId, "JOIN", now, null));   // 첫 등급 (구현 IM-671 A)
            attributions.fill(ja, cmd.attribution());   // UTM·유입 도메인·OS (구현 IM-758 A~IM-760 A)
            members.insertJoinAttribution(ja);   // 통계 가입 채널 (구현 IM-214 A, 회원 C-288 A)
            if (social == null) {
                accounts.insert(new LoginAccountRow().setMemberId(memberId).setLoginTypeCd("EMAIL")
                        .setPasswordHash(passwords.encode(cmd.password())).setPasswordChangedAt(now)
                        .setNextPasswordChangeNoticeDt(today.plusDays(props.passwordChangeNoticeCycle().toDays())));
            } else {
                socials.insertSocialFor(memberId, social, now);
                if (social.emailVerified()) socials.markEmailVerified(memberId, now);
            }
            java.util.List<AdConsentNotices.Changed> joined = new java.util.ArrayList<>();
            for (SignupCommand.ConsentItem c : cmd.consents()) {
                if (com.shop.member.domain.ConsentItems.CLOSED.contains(c.itemCd()) || com.shop.member.domain.ConsentItems.AFTER_JOIN.contains(c.itemCd())) continue;   // 옛 화면이 보내도 가입은 된다 (결정 48번 B)
                ConsentRow row = new ConsentRow().setMemberId(memberId).setConsentItemCd(c.itemCd()).setAgreedYn(c.agreed() ? "Y" : "N")
                        .setTermsVer(termsVer(c)).setConsentChangedAt(now).setConsentPathCd("JOIN")
                        .setSalesChannelCd(cmd.salesChannelCd()).setRequestIp(cmd.requestIp());
                consents.insert(row);
                joined.add(new AdConsentNotices.Changed(row, null));
            }
            // 가입 직후 광고 수신 4개의 처리 결과를 한 메시지로 (C-116 A, C-301 A, 구현 IM-534 A): 체크하지 않은 항목은 거부
            adNotices.request(memberId, joined);
            idv.setVerificationResultUsedAt(now).setMemberId(memberId);
            if (logs.consumeForJoin(idv, now.minus(props.identityResultValidity())) == 0) throw invalid();
        }
        return new Created(memberId, m.getMemberNo());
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

    /**
     * 동의 행 문서 버전 (C-299 A, 구현 IM-378 A): 요청 본문 값은 쓰지 않고 서버 설정값을 복사한다.
     * 이용약관·고지 확인은 언제나, 개인정보 동의 5개는 동의(Y)일 때만 버전이 있고 나머지는 NULL (MBR_CONSENT TERMS_VER CHECK).
     */
    private String termsVer(SignupCommand.ConsentItem c) {
        boolean need = REQUIRED.contains(c.itemCd()) || (c.agreed() && VERSIONED_OPTIONAL.contains(c.itemCd()));
        if (!need) return null;
        String v = props.termsVersions() == null ? null : props.termsVersions().get(c.itemCd());
        if (v == null || v.isBlank()) throw new IllegalStateException("동의 항목 문서 버전 설정이 없습니다: shop.member.terms-versions." + c.itemCd());
        return v;
    }

    private static void checkConsents(List<SignupCommand.ConsentItem> items) {
        for (String req : REQUIRED) {
            boolean ok = items != null && items.stream().anyMatch(c -> req.equals(c.itemCd()) && c.agreed());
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
