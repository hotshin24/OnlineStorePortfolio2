package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.EmailAccount;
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
import com.shop.order.service.OrderMemberSupport;
import com.shop.payment.service.PaymentMemberSupport;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 회원 탈퇴 신청·철회와 내 정보 변경 (구현 IM-237 A, IM-238 A~IM-240 A, IM-244 A~IM-246 A).
 * 회원 상태가 바뀔 때마다 SYS_STATUS_HIST 1행(정책명세 회원 상태 3항), 닉네임·이메일·비밀번호 변경은 SYS_DATA_CHANGE_LOG 1행(26-1).
 * 직권·사망 탈퇴, 예치금 출금(2차)은 이번 범위 밖 (IM-237 A). 본인 정보 갱신(휴대폰 변경·개명, C-14·C-15·C-18)은 구현 IM-377 A·IM-379 B,
 * 탈퇴 신청 비밀번호 확인(C-298 A)은 IM-375 A, 진행 중 거래 수(C-297 A)는 IM-376 A.
 */
@Service
public class MemberAccountService {

    /** 탈퇴 사유: CHECK에 열거하지 않고 공통코드의 사용 중인 값으로 확인한다 (C-156 A, CM-12 A). ADMIN_으로 시작하는 값은 직권 탈퇴 전용이다 (C-131 A) */
    static final String REASON_GROUP = "MEMBER_WITHDRAWAL_REASON", ADMIN_ONLY = "ADMIN_";
    static final String MEMBER = "MBR_MEMBER";
    static final String STATUS = "MEMBER_STATUS_CD";

    private final CodeCache codes;
    private final AuthService auth;
    private final MemberAccountMapper mapper;
    private final MemberMapper members;
    private final LoginAccountMapper accounts;
    private final StatusHistory history;
    private final DataChangeLog changes;
    private final NotificationService notifications;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final PasswordEncoder passwords;
    private final MemberPolicy props;
    private final MemberPasswordPolicy policy;
    private final IdentityVerificationService idv;
    private final OrderMemberSupport orders;
    private final PaymentMemberSupport payments;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    private final com.shop.member.sanction.SanctionService sanctions;

    public MemberAccountService(MemberAccountMapper mapper, MemberMapper members, LoginAccountMapper accounts, StatusHistory history,
                                DataChangeLog changes, NotificationService notifications, FieldCipher cipher, Hasher hasher,
                                PasswordEncoder passwords, MemberPolicy props, MemberPasswordPolicy policy, IdentityVerificationService idv,
                                OrderMemberSupport orders, PaymentMemberSupport payments, CodeCache codes, AuthService auth, Clock clock, com.shop.member.sanction.SanctionService sanctions) {
        this.codes = codes;
        this.auth = auth;
        this.sanctions = sanctions;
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
        this.policy = policy;
        this.idv = idv;
        this.orders = orders;
        this.payments = payments;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 관리자 대신 처리 (IM-882 A~IM-885 B)

    /** 회원번호 → 회원 ID */
    public long idOf(String memberNo) {
        Long id = memberNo == null ? null : mapper.findIdByMemberNo(memberNo.strip().toUpperCase());
        if (id == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        return id;
    }

    /**
     * 모든 기기에서 로그아웃 (사유 ADMIN). 남은 액세스 토큰도 MemberGuard가 바로 막는다 (IM-885 B).
     * 재발급과 겹치면 재발급이 방금 만든 토큰이 첫 UPDATE에 안 잡힐 수 있어 바뀐 행이 없을 때까지 돈다. 재발급은 토큰 → 회원 순으로 잠그므로 회원 행은 잠그지 않는다.
     *
     * @return 로그아웃한 토큰 행이 있었는지
     */
    @Transactional
    public boolean logoutAllByAdmin(long adminUserId, long memberId) {
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(adminUserId))) {
            boolean any = false;
            while (mapper.revokeOtherDevices(memberId, null, "ADMIN", now, new Write()) > 0) any = true;
            return any;
        }
    }

    /** 테스트 계정 지정·해제 (C-23). 지난 주문은 주문할 때 복사한 값 그대로다. @return 바뀌었는지 */
    @Transactional
    public boolean markTestAccount(long adminUserId, long memberId, boolean test) {
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(adminUserId))) {
            MemberState m = mapper.lockMember(memberId);
            if ("WITHDRAWN".equals(m.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "탈퇴한 회원입니다.");
            return mapper.updateTestAccount(memberId, test ? "Y" : "N", new Write()) == 1;
        }
    }

    // ------------------------------------------------------------------ 탈퇴

    /**
     * 탈퇴 신청 (39-3, C-127, C-153, C-184): 정상 회원만, 확정 예정 = 신청 시각 + 7×24시간.
     * 신청 전에 비밀번호를 다시 받아 대조하고, 틀리면 로그인 연속 실패 횟수에 함께 센다(5회면 잠금, C-298 A, 구현 IM-375 A).
     * 실패 횟수는 오류를 돌려줘도 남아야 해서 BusinessException에서 되돌리지 않는다(쓰기는 비밀번호 대조 뒤에만 있다).
     * 같은 트랜잭션에서 신청한 기기를 뺀 다른 기기의 토큰 계열을 폐기한다 (사유 WITHDRAWAL_REQUESTED, IM-240 A).
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public WithdrawalView requestWithdrawal(long memberId, Long deviceSessionId, String password, String reasonCd, String reasonDesc) {
        return requestWithdrawal(Actor.member(memberId), memberId, deviceSessionId, password, false, reasonCd, reasonDesc);
    }

    /** socialReauthenticated: 소셜만 쓰는 회원이 방금 그 제공자로 다시 로그인함 (C-298 A, 구현 IM-925 A). 이메일 로그인 행이 있으면 비밀번호를 본다 */
    @Transactional(noRollbackFor = BusinessException.class)
    public WithdrawalView requestWithdrawal(long memberId, Long deviceSessionId, String password, boolean socialReauthenticated, String reasonCd, String reasonDesc) {
        return requestWithdrawal(Actor.member(memberId), memberId, deviceSessionId, password, socialReauthenticated, reasonCd, reasonDesc);
    }

    /**
     * 고객센터 대리 접수 (C-151 A, 구현 IM-882 A·IM-884 A): 비밀번호 대신 상담원이 본인 확인을 하고, 같은 7일 유예·철회 규칙을 따른다.
     * 상태 이력의 행위자는 접수한 관리자이고 회원의 모든 기기를 로그아웃한다. 철회는 회원이 로그인해 직접 한다.
     */
    @Transactional
    public WithdrawalView requestWithdrawalByAdmin(long adminUserId, long memberId, String reasonCd, String reasonDesc) {
        return requestWithdrawal(Actor.admin(adminUserId), memberId, null, null, false, reasonCd, reasonDesc);
    }

    private WithdrawalView requestWithdrawal(Actor actor, long memberId, Long deviceSessionId, String password, boolean socialReauthenticated,
                                             String reasonCd, String reasonDesc) {
        boolean self = actor.type() == com.shop.common.actor.ActorType.MEMBER;
        String desc = reasonDesc == null || reasonDesc.isBlank() ? null : reasonDesc.strip();
        if (reasonCd != null && (reasonCd.startsWith(ADMIN_ONLY) || !codes.selectable(REASON_GROUP, reasonCd)))
            throw new BusinessException(ErrorCode.WITHDRAWAL_REASON_INVALID, "없는 탈퇴 사유입니다: " + reasonCd);
        if ("OTHER".equals(reasonCd) && desc == null)
            throw new BusinessException(ErrorCode.WITHDRAWAL_REASON_INVALID, "기타를 고르면 내용을 입력하세요.");
        if (!"OTHER".equals(reasonCd)) desc = null;   // 내용은 기타일 때만 (CK_MBR_MEMBER_WD_REASON_DESC)
        if (desc != null && desc.length() > 167)
            throw new BusinessException(ErrorCode.WITHDRAWAL_REASON_INVALID, "기타 내용은 167자까지입니다.");
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(actor)) {
            MemberState m = mapper.lockMember(memberId);
            if (m == null || !"ACTIVE".equals(m.memberStatusCd))
                throw new BusinessException(ErrorCode.WITHDRAWAL_NOT_ALLOWED,
                        "탈퇴를 신청할 수 없는 회원 상태입니다: " + (m == null ? null : m.memberStatusCd));
            if (self) checkPassword(memberId, password, socialReauthenticated, now);
            Write w = Write.of(memberId, now);
            w.scheduledAt = now.plus(props.withdrawalGracePeriod());
            w.reasonCd = reasonCd;
            w.reasonDesc = desc;
            if (mapper.requestWithdrawal(w) != 1)
                throw new BusinessException(ErrorCode.WITHDRAWAL_NOT_ALLOWED, "탈퇴를 신청할 수 없는 회원 상태입니다.");
            history.record(MEMBER, memberId, STATUS, "ACTIVE", "WITHDRAWAL_PENDING", self ? "본인 탈퇴 신청" : "고객센터 대리 탈퇴 접수", now);
            mapper.revokeOtherDevices(memberId, deviceSessionId, "WITHDRAWAL_REQUESTED", now, new Write());
            return new WithdrawalView("WITHDRAWAL_PENDING", now, w.scheduledAt, true, false, pendingTransactions(memberId));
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
            return new WithdrawalView(m.memberStatusCd, null, null, false, false, pendingTransactions(memberId));
        boolean beforeSchedule = m.withdrawalScheduledAt.isAfter(now);
        int pending = pendingTransactions(memberId);
        boolean prompt;
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            prompt = beforeSchedule && mapper.promptRevocation(memberId, now, new Write()) == 1;
        }
        return new WithdrawalView(m.memberStatusCd, m.withdrawalRequestedAt, m.withdrawalScheduledAt, beforeSchedule || pending > 0, prompt, pending);
    }

    /**
     * 철회 (C-125, C-130, C-146): 예정 시각 전이거나, 끝나지 않은 거래로 확정이 미뤄지는 동안의 유예 회원 (C-297 A, STB-66).
     * 거래가 없어 확정 배치만 기다리는 회원은 받지 않는다. 확정 배치도 회원 행을 먼저 잠그고 거래를 세므로 겹쳐도 한쪽만 성공한다 (C-138).
     */
    @Transactional
    public void revokeWithdrawal(long memberId) {
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            MemberState m = mapper.lockMember(memberId);
            if (m == null || mapper.revokeWithdrawal(memberId, now, pendingTransactions(memberId) > 0, new Write()) != 1)
                throw new BusinessException(ErrorCode.WITHDRAWAL_NOT_REVOCABLE, "철회할 수 있는 탈퇴 신청이 없습니다.");
            history.record(MEMBER, memberId, STATUS, "WITHDRAWAL_PENDING", "ACTIVE", "본인 탈퇴 철회", now);
            sanctions.afterWithdrawalRevoked(memberId);   // 유효한 전체 정지가 있으면 정지로 (C-130 A)
        }
    }

    /**
     * @param prompt                이번 조회에서 철회 안내를 띄울지 (첫 조회 한 번만)
     * @param pendingTransactionCnt 끝나지 않은 거래 수(진행 중이거나 반품이 끝나지 않은 주문 상품 + 완료되지 않은 환불 요청). 0이 아니면 확정 배치가 확정을 미룬다 (C-297 A)
     */
    public record WithdrawalView(String memberStatusCd, LocalDateTime requestedAt, LocalDateTime scheduledAt, boolean revocable, boolean prompt,
                                 int pendingTransactionCnt) {}

    /** 끝나지 않은 거래 수 (C-297 A, 구현 IM-376 A): 주문·결제 모듈에 회원 ID로 묻는다 */
    public int pendingTransactions(long memberId) {
        return orders.countOpenItems(memberId) + payments.countOpenRefunds(memberId);
    }

    /** 비밀번호 다시 확인 (C-298 A): 잠긴 계정은 423, 틀리면 횟수 +1(5회면 잠금 일시와 423), 맞으면 0으로 */
    private void checkPassword(long memberId, String password, boolean socialReauthenticated, LocalDateTime now) {
        EmailAccount acc = mapper.lockEmailAccount(memberId);
        if (acc == null) {
            // 소셜 로그인만 쓰는 회원은 그 제공자로 다시 로그인하게 한다 (C-298 A)
            if (socialReauthenticated) return;
            throw new BusinessException(ErrorCode.SOCIAL_REAUTH_REQUIRED, "연결된 소셜 계정으로 다시 로그인한 뒤 탈퇴를 신청하세요.");
        }
        if (password == null || password.isBlank()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "비밀번호를 입력하세요.");   // 빈 값은 실패 횟수에 넣지 않음
        if (acc.loginLockedAt != null) throw new BusinessException(ErrorCode.LOGIN_LOCKED, "로그인이 잠겼습니다. 본인인증으로 잠금을 해제하세요.");
        if (password == null || !passwords.matches(password, acc.passwordHash)) {
            int cnt = acc.consecutiveLoginFailureCnt + 1;
            LocalDateTime locked = cnt >= props.loginFailLockCount() ? now : null;
            mapper.recordPasswordFailure(acc.loginAccountId, cnt, locked, new Write());
            if (locked != null) throw new BusinessException(ErrorCode.LOGIN_LOCKED, "비밀번호를 여러 번 틀려 로그인이 잠겼습니다. 본인인증으로 잠금을 해제하세요.");
            throw new BusinessException(ErrorCode.PASSWORD_MISMATCH, "비밀번호가 맞지 않습니다.");
        }
        mapper.clearPasswordFailures(acc.loginAccountId, new Write());
    }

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
     * 비밀번호 변경 (6-1, 6-2, IM-244 A): 지금 비밀번호 확인 → 작성 규칙(C-294 A: 8자·2종류·이메일과 다름) → 지금·직전과 다를 것.
     * 직전 해시를 남기고 다음 안내일 = 오늘 + 90일. 모든 기기의 토큰 계열을 폐기하고(사유 PASSWORD_CHANGED),
     * 지금 비밀번호를 다시 확인한 이 기기에만 새 토큰을 준다 (비밀번호-토큰 수정 A, 2026-12-25). 기기를 모르는 토큰이면 null이고 다시 로그인한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)   // 틀린 횟수와 잠금은 거절해도 남는다
    public AuthTokens changePassword(long memberId, Long deviceSessionId, String session, String current, String next, String ip) {
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            requireActive(mapper.lockMember(memberId));
            LoginAccountRow acc = accounts.findEmailAccountForUpdate(memberId);
            if (acc == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "이메일 로그인 계정이 없습니다.");
            checkPassword(memberId, current, false, now);   // 로그인과 같은 잠금과 틀린 횟수 (새 로그인을 주므로)
            policy.check(next, cipher.decryptToString(members.findDetail(memberId).getEmailEnc()));   // C-294 A, 구현 IM-374 A
            String previous = mapper.findPreviousPasswordHash(memberId);
            if (passwords.matches(next, acc.getPasswordHash()) || (previous != null && passwords.matches(next, previous)))
                throw new BusinessException(ErrorCode.PASSWORD_REUSED, "지금이나 직전 비밀번호는 다시 쓸 수 없습니다.");
            // 기다리는 사이 이 기기가 로그아웃했으면 새 로그인을 만들지 않는다
            if (session != null && mapper.lockLiveTokens(memberId, session).isEmpty())
                throw new BusinessException(ErrorCode.UNAUTHORIZED, "로그아웃된 기기입니다. 다시 로그인하세요.");
            mapper.updatePassword(memberId, passwords.encode(next), acc.getPasswordHash(), now, nextNotice(now), new Write());
            mapper.revokeOtherDevices(memberId, null, "PASSWORD_CHANGED", now, new Write());
            changes.record("MBR_LOGIN_ACCOUNT", acc.getLoginAccountId(), change("PASSWORD_HASH", null, null), "SCREEN", null, null, now);
            return deviceSessionId == null ? null : auth.newSession(memberId, deviceSessionId, ip, now);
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

    // ------------------------------------------------------------------ 본인 정보 갱신 (C-14, C-15, C-18, 구현 IM-377 A·IM-379 B)

    /**
     * 휴대폰 변경·개명·생년월일 정정: 로그인 회원이 시작한 목적 UPDATE_IDENTITY_INFO 결과로만 바꾼다. 인증 CI가 회원 CI와 같아야 하고(아니면 409),
     * 결과 값(실명·생년월일·휴대폰·통신사·성별·내외국인)을 모두 갱신하고 파생값(휴대폰 해시, 조합 해시 2개, 생일 월일, 이메일 해시 같은 키 버전)을
     * 다시 계산한다. 가입 당시 연령대는 생년월일이 바뀔 때만 다시 계산한다. 재인증 요구는 N.
     * 새 번호를 다른 회원이 갖고 있으면(재할당, C-15) 그 회원의 휴대폰 값 4개를 비우고 재인증 요구 Y(행위자 SYSTEM). 두 회원 행은 ID 순으로 잠근다.
     * 정상 회원과 재인증 요구 회원만(가드가 이 경로를 열어 둔다). 탈퇴 유예 회원은 가드가 막는다.
     */
    @Transactional
    public void updateIdentity(long memberId, IdentityTicket t) {
        com.shop.member.domain.ExternalIdentityLogRow row = idv.usable(t, IdentityVerificationService.UPDATE_IDENTITY_INFO, memberId);
        JoinTicket r = t.result();
        LocalDateTime now = now();
        String ver = hasher.currentVersion();
        String phone = r.mobilePhone();
        java.util.List<Long> holders = lockPhoneHolders(phone, memberId);
        MemberState self = mapper.lockMember(memberId);
        if (self == null || !"ACTIVE".equals(self.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "정상 회원만 바꿀 수 있습니다.");
        if (!Arrays.equals(self.ciHash, row.getCiHash()))
            throw new BusinessException(ErrorCode.IDENTITY_MISMATCH, "본인인증 결과가 회원 정보와 다릅니다.");
        // 재할당 회원을 먼저 비운다: 휴대폰 해시 UK라 내 행을 먼저 바꾸면 중복 오류
        clearReassignedPhones(holders, memberId, now);
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            idv.consume(row, IdentityVerificationService.UPDATE_IDENTITY_INFO, memberId);
            MemberDetailRow before = members.findDetail(memberId);
            String email = cipher.decryptToString(before.getEmailEnc());
            com.shop.member.domain.AccountRows.IdentityWrite w = new com.shop.member.domain.AccountRows.IdentityWrite();
            w.memberId = memberId;
            w.memberNm = r.name();
            w.birthDt = r.birthDate();
            w.mobilePhoneNumberEnc = phone == null ? null : cipher.encrypt(phone);
            w.mobilePhoneNumberHash = phone == null ? null : hasher.hmac(ver, phone);
            w.mobileCarrierCd = r.mobileCarrierCd();
            w.emailHash = hasher.hmac(ver, Normalize.email(email));
            w.memberNameBirthDateHash = hasher.hmac(ver, r.name() + "|" + r.birthDate().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE));
            w.memberNameMobilePhoneNumberLastFourDigitsHash = phone == null || phone.length() < 4 ? null : hasher.hmac(ver, r.name() + "|" + phone.substring(phone.length() - 4));
            w.hashKeyVer = ver;
            w.birthMonthDayVal = r.birthDate().format(java.time.format.DateTimeFormatter.ofPattern("MMdd"));
            w.genderCd = r.genderCd();
            w.foreignerYn = r.foreigner() ? "Y" : "N";
            w.lastIdentityVerifiedAt = row.getVerificationCompletedAt();
            mapper.updateIdentityMember(w);
            mapper.updateIdentityDetail(w);
            if (!r.birthDate().equals(self.birthDt))
                mapper.updateJoinAgeGroup(memberId, com.shop.member.domain.JoinAttributionRow.ageGroup(
                        java.time.Period.between(r.birthDate(), self.joinedAt.toLocalDate()).getYears()), new Write());
            // 데이터 변경 로그: 바뀐 사실만 (26-1, C-16, C-18, 시스템 데이터 변경 대상)
            Map<String, Object[]> mc = new LinkedHashMap<>(), dc = new LinkedHashMap<>();   // 회원 행의 칸, 회원 상세 행의 칸
            if (!java.util.Objects.equals(self.memberNm, r.name())) mc.put("MEMBER_NM", new Object[] {null, null});
            if (!r.birthDate().equals(self.birthDt)) mc.put("BIRTH_DT", new Object[] {null, null});
            if (!mc.isEmpty()) changes.record(MEMBER, memberId, mc, "SCREEN", null, null, now);
            if (!Arrays.equals(before.getMobilePhoneNumberHash(), hasher.hmac(before.getHashKeyVer(), phone == null ? "" : phone)))
                dc.put("MOBILE_PHONE_NUMBER_ENC", new Object[] {null, null});
            if (!java.util.Objects.equals(before.getGenderCd(), r.genderCd())) dc.put("GENDER_CD", new Object[] {null, null});
            if (!java.util.Objects.equals(before.getForeignerYn(), w.foreignerYn)) dc.put("FOREIGNER_YN", new Object[] {null, null});
            if (!dc.isEmpty()) changes.record("MBR_MEMBER_DETAIL", memberId, dc, "SCREEN", null, null, now);
        }
    }

    // ------------------------------------------------------------------ 휴대폰 재할당 (C-15, 구현 IM-379 B). 본인 정보 갱신과 가입이 함께 쓴다

    /**
     * 이 번호를 가진 회원과 본인의 회원 행을 ID 순으로 잠근다. 기다리는 사이 보유자가 바뀔 수 있어 잠근 뒤 다시 읽는다.
     * 새 보유자의 ID가 이미 잠근 회원보다 작으면 순서를 지킬 수 없어 409로 끝낸다(다시 하면 된다). 다른 회원은 회원 ID만 읽는다.
     *
     * @param selfId 본인 회원 ID. 가입이면 null이고, 새 회원의 ID는 늘 더 크므로 이 뒤에 넣으면 순서가 맞는다
     * @return 잠근 뒤에도 이 번호를 가진 다른 회원
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> lockPhoneHolders(String phone, Long selfId) {
        TreeSet<Long> locked = new TreeSet<>();
        while (true) {
            List<Long> holders = phone == null ? List.of() : mapper.findIdsByPhoneHashes(hasher.hmacAllVersions(phone));
            TreeSet<Long> next = new TreeSet<>(holders);
            if (selfId != null) next.add(selfId);
            next.removeAll(locked);
            if (next.isEmpty()) return holders.stream().filter(id -> !id.equals(selfId)).toList();
            if (!locked.isEmpty() && next.first() < locked.last())
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "같은 휴대폰 번호가 다른 처리에서 바뀌었습니다. 다시 시도하세요.");
            for (Long id : next) {
                mapper.lockMemberRow(id);
                locked.add(id);
            }
        }
    }

    /** 잠근 이전 보유 회원의 휴대폰 값 4개를 비우고 재인증 요구를 Y로 (행위자 SYSTEM). 휴대폰 해시가 UK라 새 번호를 쓰기 전에 부른다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearReassignedPhones(List<Long> holders, long newOwnerId, LocalDateTime now) {
        try (ActorContext.Scope ignored = ActorContext.open(Actor.SYSTEM)) {
            for (long holder : holders) {
                mapper.clearReassignedPhone(holder, new Write());
                Map<String, Object[]> c = new LinkedHashMap<>();
                c.put("MOBILE_PHONE_NUMBER_ENC", new Object[] {null, null});
                c.put("IDENTITY_REVERIFICATION_REQUIRED_YN", new Object[] {"N", "Y"});
                changes.record("MBR_MEMBER_DETAIL", holder, c, "SCREEN", null, "휴대폰 번호 재할당 (회원 " + newOwnerId + " 본인인증)", now);
            }
        }
    }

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
