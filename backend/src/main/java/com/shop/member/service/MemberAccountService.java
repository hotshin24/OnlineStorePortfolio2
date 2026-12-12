package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberProperties;
import com.shop.member.domain.AccountRows.EmailCode;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.AccountRows.Write;
import com.shop.member.domain.LoginAccountRow;
import com.shop.member.domain.MemberDetailRow;
import com.shop.member.mapper.LoginAccountMapper;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.mapper.MemberMapper;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 회원 탈퇴 신청·철회와 내 정보 변경 (구현 IM-237 A, IM-238 A~IM-240 A, IM-244 A~IM-246 A).
 * 회원 상태가 바뀔 때마다 SYS_STATUS_HIST 1행(정책명세 회원 상태 3항), 닉네임·이메일·비밀번호 변경은 SYS_DATA_CHANGE_LOG 1행(26-1).
 * 휴대폰 변경·개명 재인증, 직권·사망 탈퇴, 예치금 출금(2차)은 이번 범위 밖 (IM-237 A).
 */
@Service
public class MemberAccountService {

    /** 본인 탈퇴 사유 14개 (C-153 B, C-156 A: CHECK에 열거하지 않고 앱이 공통코드 값으로 검증, 공통코드 시드 전이라 상수) */
    static final Set<String> SELF_REASONS = Set.of("LOW_USAGE", "PRICE_BENEFIT_DISSATISFACTION", "PRODUCT_DISSATISFACTION",
            "SIZE_FIT_DISSATISFACTION", "PRODUCT_ASSORTMENT_LACK", "DELIVERY_DISSATISFACTION", "RETURN_REFUND_DISSATISFACTION",
            "SERVICE_DISSATISFACTION", "APP_WEB_INCONVENIENCE", "SWITCH_TO_OTHER_MALL", "PRIVACY_CONCERN", "TOO_MANY_NOTIFICATIONS",
            "REJOIN_PLANNED", "OTHER");
    static final String MEMBER = "MBR_MEMBER";
    static final String STATUS = "MEMBER_STATUS_CD";

    private final MemberAccountMapper mapper;
    private final MemberMapper members;
    private final LoginAccountMapper accounts;
    private final StatusHistory history;
    private final DataChangeLog changes;
    private final NotificationService notifications;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final PasswordEncoder passwords;
    private final MemberProperties props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public MemberAccountService(MemberAccountMapper mapper, MemberMapper members, LoginAccountMapper accounts, StatusHistory history,
                                DataChangeLog changes, NotificationService notifications, FieldCipher cipher, Hasher hasher,
                                PasswordEncoder passwords, MemberProperties props, Clock clock) {
        this.mapper = mapper;
        this.members = members;
        this.accounts = accounts;
        this.history = history;
        this.changes = changes;
        this.notifications = notifications;
        this.cipher = cipher;
        this.hasher = hasher;
        this.passwords = passwords;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 탈퇴

    /**
     * 탈퇴 신청 (39-3, C-127, C-153, C-184): 정상 회원만, 확정 예정 = 신청 시각 + 7×24시간.
     * 같은 트랜잭션에서 신청한 기기를 뺀 다른 기기의 토큰 계열을 폐기한다 (사유 WITHDRAWAL_REQUESTED, IM-240 A).
     */
    @Transactional
    public WithdrawalView requestWithdrawal(long memberId, Long deviceSessionId, String reasonCd, String reasonDesc) {
        String desc = reasonDesc == null || reasonDesc.isBlank() ? null : reasonDesc.strip();
        if (reasonCd != null && !SELF_REASONS.contains(reasonCd))
            throw new BusinessException(ErrorCode.WITHDRAWAL_REASON_INVALID, "없는 탈퇴 사유입니다: " + reasonCd);
        if ("OTHER".equals(reasonCd) && desc == null)
            throw new BusinessException(ErrorCode.WITHDRAWAL_REASON_INVALID, "기타를 고르면 내용을 입력하세요.");
        if (!"OTHER".equals(reasonCd)) desc = null;   // 내용은 기타일 때만 (CK_MBR_MEMBER_WD_REASON_DESC)
        if (desc != null && desc.length() > 167)
            throw new BusinessException(ErrorCode.WITHDRAWAL_REASON_INVALID, "기타 내용은 167자까지입니다.");
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            MemberState m = mapper.lockMember(memberId);
            if (m == null || !"ACTIVE".equals(m.memberStatusCd))
                throw new BusinessException(ErrorCode.WITHDRAWAL_NOT_ALLOWED,
                        "탈퇴를 신청할 수 없는 회원 상태입니다: " + (m == null ? null : m.memberStatusCd));
            Write w = Write.of(memberId, now);
            w.scheduledAt = now.plus(props.withdrawalGracePeriod());
            w.reasonCd = reasonCd;
            w.reasonDesc = desc;
            if (mapper.requestWithdrawal(w) != 1)
                throw new BusinessException(ErrorCode.WITHDRAWAL_NOT_ALLOWED, "탈퇴를 신청할 수 없는 회원 상태입니다.");
            history.record(MEMBER, memberId, STATUS, "ACTIVE", "WITHDRAWAL_PENDING", "본인 탈퇴 신청", now);
            mapper.revokeOtherDevices(memberId, deviceSessionId, "WITHDRAWAL_REQUESTED", now, new Write());
            return new WithdrawalView("WITHDRAWAL_PENDING", now, w.scheduledAt, true, false);
        }
    }

    /**
     * 탈퇴 처리 상태 (39-4, C-129, C-146). 유예 중 첫 조회 때만 철회 안내를 띄운다: 안내 일시가 비어 있고 예정 시각 전인 행만
     * 조건부 UPDATE로 채우고, 1행이 바뀐 요청에만 prompt = true (PC와 앱에서 동시에 열어도 한 번만).
     */
    @Transactional
    public WithdrawalView withdrawal(long memberId) {
        LocalDateTime now = now();
        MemberState m = mapper.findMember(memberId);
        if (m == null) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "회원이 없습니다.");
        if (!"WITHDRAWAL_PENDING".equals(m.memberStatusCd))
            return new WithdrawalView(m.memberStatusCd, null, null, false, false);
        boolean revocable = m.withdrawalScheduledAt.isAfter(now);
        boolean prompt;
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            prompt = revocable && mapper.promptRevocation(memberId, now, new Write()) == 1;
        }
        return new WithdrawalView(m.memberStatusCd, m.withdrawalRequestedAt, m.withdrawalScheduledAt, revocable, prompt);
    }

    /** 철회 (C-125, C-130, C-146): 예정 시각 전 유예 회원만. 확정 배치와 겹쳐도 조건부 UPDATE라 한쪽만 성공한다 (C-138) */
    @Transactional
    public void revokeWithdrawal(long memberId) {
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            MemberState m = mapper.lockMember(memberId);
            if (m == null || mapper.revokeWithdrawal(memberId, now, new Write()) != 1)
                throw new BusinessException(ErrorCode.WITHDRAWAL_NOT_REVOCABLE, "철회할 수 있는 탈퇴 신청이 없습니다.");
            history.record(MEMBER, memberId, STATUS, "WITHDRAWAL_PENDING", "ACTIVE", "본인 탈퇴 철회", now);
        }
    }

    /**
     * @param prompt 이번 조회에서 철회 안내를 띄울지 (첫 조회 한 번만)
     */
    public record WithdrawalView(String memberStatusCd, LocalDateTime requestedAt, LocalDateTime scheduledAt, boolean revocable, boolean prompt) {}

    // ------------------------------------------------------------------ 닉네임

    /** 닉네임 변경 (37-2): 다른 회원이 쓰면 409. 이전·이후 값을 데이터 변경 로그에 (26-1) */
    @Transactional
    public void changeNickname(long memberId, String nickname) {
        String next = nickname == null || nickname.isBlank() ? null : nickname.strip();
        if (next != null && next.length() > 20) throw new BusinessException(ErrorCode.INVALID_REQUEST, "닉네임은 20자까지입니다.");
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            requireActive(mapper.lockMember(memberId));
            MemberDetailRow d = members.findDetail(memberId);
            if (java.util.Objects.equals(d.getNicknameNm(), next)) return;
            Long owner = next == null ? null : mapper.findIdByNickname(next);
            if (owner != null && owner != memberId) throw new BusinessException(ErrorCode.NICKNAME_IN_USE, "이미 사용 중인 닉네임입니다.");
            try {
                mapper.updateNickname(memberId, next, new Write());
            } catch (DuplicateKeyException e) {
                throw new BusinessException(ErrorCode.NICKNAME_IN_USE, "이미 사용 중인 닉네임입니다.");
            }
            changes.record("MBR_MEMBER_DETAIL", memberId, change("NICKNAME_NM", d.getNicknameNm(), next), "SCREEN", null, null, now);
        }
    }

    // ------------------------------------------------------------------ 비밀번호

    /**
     * 비밀번호 변경 (6-1, 6-2, IM-244 A): 지금 비밀번호 확인 → 작성 규칙(가입과 같음, 8~64자) → 지금·직전과 다를 것.
     * 직전 해시를 남기고 다음 안내일 = 오늘 + 90일. 바꾼 기기 말고 다른 기기의 토큰 계열은 폐기 (사유 PASSWORD_CHANGED).
     */
    @Transactional
    public void changePassword(long memberId, Long deviceSessionId, String current, String next) {
        if (next == null || next.length() < 8 || next.length() > 64)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "비밀번호는 8~64자입니다.");
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            requireActive(mapper.lockMember(memberId));
            LoginAccountRow acc = accounts.findEmailAccountForUpdate(memberId);
            if (acc == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "이메일 로그인 계정이 없습니다.");
            if (current == null || !passwords.matches(current, acc.getPasswordHash()))
                throw new BusinessException(ErrorCode.PASSWORD_MISMATCH, "지금 비밀번호가 맞지 않습니다.");
            String previous = mapper.findPreviousPasswordHash(memberId);
            if (passwords.matches(next, acc.getPasswordHash()) || (previous != null && passwords.matches(next, previous)))
                throw new BusinessException(ErrorCode.PASSWORD_REUSED, "지금이나 직전 비밀번호는 다시 쓸 수 없습니다.");
            mapper.updatePassword(memberId, passwords.encode(next), acc.getPasswordHash(), now, nextNotice(now), new Write());
            mapper.revokeOtherDevices(memberId, deviceSessionId, "PASSWORD_CHANGED", now, new Write());
            changes.record("MBR_LOGIN_ACCOUNT", acc.getLoginAccountId(), change("PASSWORD_HASH", null, null), "SCREEN", null, null, now);
        }
    }

    /** "다음에 하기" (6-1): 안내일만 오늘 + 90일 */
    @Transactional
    public LocalDate postponePasswordNotice(long memberId) {
        LocalDate next = nextNotice(now());
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            requireActive(mapper.lockMember(memberId));
            if (mapper.postponePasswordNotice(memberId, next, new Write()) != 1)
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "이메일 로그인 계정이 없습니다.");
        }
        return next;
    }

    // ------------------------------------------------------------------ 이메일

    /**
     * 이메일 변경 요청 (2, C-8, IM-245 A): 새 주소로 인증번호를 보낸다. 새 주소는 인증이 끝날 때까지 인증번호 행에만 둔다.
     * 다른 회원이 쓰는 주소면 409, 다시 보내기 간격 전이면 429, 남은 번호는 무효(RESENT). 발송은 커밋 뒤 바로 (SY-47 A, SY-49 A).
     */
    @Transactional
    public void requestEmailChange(long memberId, String email) {
        String next = Normalize.email(email);
        if (next == null || next.isBlank()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "이메일을 입력하세요.");
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            requireActive(mapper.lockMember(memberId));
            Long owner = members.findIdByEmailHashes(hasher.hmacAllVersions(next));
            if (owner != null && owner == memberId) throw new BusinessException(ErrorCode.INVALID_REQUEST, "지금 쓰는 이메일입니다.");
            if (owner != null) throw new BusinessException(ErrorCode.EMAIL_IN_USE, "이미 사용 중인 이메일입니다.");
            LocalDateTime last = mapper.findLastEmailCodeAt(memberId);
            if (last != null && last.plus(props.emailChange().resendInterval()).isAfter(now))
                throw new BusinessException(ErrorCode.VERIFICATION_TOO_SOON, "잠시 뒤 다시 요청하세요.");
            mapper.invalidateOpenEmailCodes(memberId, "RESENT", now, new Write());
            String code = String.format("%06d", random.nextInt(1_000_000));
            String ver = hasher.currentVersion();
            EmailCode c = new EmailCode();
            c.targetId = memberId;
            c.recipientHash = hasher.hmac(ver, next);
            c.recipientEnc = cipher.encrypt(next);
            c.hashKeyVer = ver;
            c.pendingValueEnc = cipher.encrypt(next);
            c.verificationCodeHash = hasher.hmac(ver, code);
            c.expiresAt = now.plus(props.emailChange().codeValidity());
            c.attemptLimitCnt = props.emailChange().attemptLimit();
            mapper.insertEmailCode(c);
            notifications.sendVerificationCode(Recipient.member(memberId), "EMAIL", next, c.verificationCodeId, code);
        }
    }

    /**
     * 이메일 변경 확인: 맞는 번호면 인증번호 행을 조건부 UPDATE로 사용 처리하고 회원 상세의 이메일·해시·인증 일시를 바꾼다.
     * 틀린 번호의 실패 횟수는 남아야 하므로 예외 대신 결과를 돌려준다(호출자가 오류로 바꾼다).
     * 같은 이메일로 다른 회원이 먼저 바꾸면 UK 충돌로 409 (전체 되돌림, IM-247 A 동시성).
     */
    @Transactional
    public EmailChangeResult confirmEmailChange(long memberId, String code) {
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            requireActive(mapper.lockMember(memberId));
            EmailCode c = mapper.lockLatestOpenEmailCode(memberId);
            if (c == null) return EmailChangeResult.EXPIRED;
            if (!c.expiresAt.isAfter(now)) {
                mapper.expireEmailCode(c.verificationCodeId, now, new Write());
                return EmailChangeResult.EXPIRED;
            }
            byte[] h = code == null ? null : hasher.hmac(c.hashKeyVer, code.strip());
            if (h == null || !Arrays.equals(h, c.verificationCodeHash)) {
                mapper.recordEmailCodeFailure(c.verificationCodeId, now, new Write());
                return c.failedAttemptCnt + 1 >= c.attemptLimitCnt ? EmailChangeResult.EXPIRED : EmailChangeResult.INVALID;
            }
            if (mapper.verifyEmailCode(c.verificationCodeId, h, now, new Write()) != 1) return EmailChangeResult.EXPIRED;
            String next = cipher.decryptToString(c.pendingValueEnc);
            Long owner = members.findIdByEmailHashes(hasher.hmacAllVersions(next));
            if (owner != null && owner != memberId) throw new BusinessException(ErrorCode.EMAIL_IN_USE, "이미 사용 중인 이메일입니다.");
            String ver = hasher.currentVersion();
            try {
                mapper.updateEmail(memberId, cipher.encrypt(next), hasher.hmac(ver, next), ver, now, new Write());
            } catch (DuplicateKeyException e) {
                throw new BusinessException(ErrorCode.EMAIL_IN_USE, "이미 사용 중인 이메일입니다.");
            }
            changes.record("MBR_MEMBER_DETAIL", memberId, change("EMAIL_ENC", null, null), "SCREEN", null, null, now);
            return EmailChangeResult.CHANGED;
        }
    }

    public enum EmailChangeResult { CHANGED, INVALID, EXPIRED }

    // ------------------------------------------------------------------ 도우미

    private static void requireActive(MemberState m) {
        if (m == null || !"ACTIVE".equals(m.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "정상 회원만 바꿀 수 있습니다.");
    }

    private static Map<String, Object[]> change(String column, Object before, Object after) {
        Map<String, Object[]> m = new LinkedHashMap<>();
        m.put(column, new Object[] {before, after});
        return m;
    }

    private LocalDate nextNotice(LocalDateTime now) {
        return now.toLocalDate().plusDays(props.passwordChangeNoticeCycle().toDays());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
