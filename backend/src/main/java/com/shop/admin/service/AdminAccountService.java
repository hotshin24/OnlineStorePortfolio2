package com.shop.admin.service;

import com.shop.admin.AdminPolicy;
import com.shop.admin.domain.AdminAccountRows.*;
import com.shop.admin.domain.AdminSessionRow;
import com.shop.admin.mapper.AdminAccountMapper;
import com.shop.admin.mapper.AdminMapper;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 관리자 계정 관리 (구현 결정 IM-201 A~IM-208 A, 관리자 AD-2 A~AD-7 A, AD-11 A~AD-14 A, AD-19 A).
 * <ul>
 *   <li>모든 처리는 대상 관리자 계정 행을 먼저 잠근다(FOR UPDATE). 같은 관리자에 대한 부여·회수·상태 처리가 차례로 돈다.</li>
 *   <li>자기 계정의 역할·범위·상태·재설정은 409 (AD-12 A, IM-204 A). 자기 비밀번호는 로그인 뒤 비밀번호 변경으로.</li>
 *   <li>권한 부여·변경·말소마다 같은 트랜잭션에서 권한 변경 이력 1행 (AD-19 A). 변경 전·후 JSON에는 코드·번호·기간·상태만.</li>
 *   <li>퇴사·정지·역할 회수·재설정은 그 관리자의 열린 세션을 끊는다 (AD-15 A, IM-208 A).</li>
 *   <li>임시 비밀번호는 서버가 작성 규칙에 맞게 만들어 본인 휴대폰 문자로만 보낸다(응답에 넣지 않음, IM-205 A).</li>
 * </ul>
 */
@Service
public class AdminAccountService {

    static final Pattern LOGIN_ID = Pattern.compile("^[a-z0-9._]{4,50}$");
    static final Set<String> STATUSES = Set.of("PENDING", "ACTIVE", "LOCKED", "RETIRED");
    /** 관리자가 직접 고르는 권한 변경 사유. 퇴사는 퇴사 처리만, 인증 실패 초과·장기 미사용은 자동 잠금만 (AD-19 A) */
    static final Set<String> MANUAL_REASONS = Set.of("HIRED", "DUTY_CHANGED", "TEMPORARY_DUTY", "SECURITY_ACTION",
            "PERMISSION_STRUCTURE_CHANGED", "PERIODIC_REVIEW", "OTHER");
    /** 관리자가 고르는 회수 사유. RETIRED는 퇴사 처리만 (AD-11 A) */
    static final Set<String> REVOKE_REASONS = Set.of("DUTY_CHANGED", "PERIOD_SHORTENED", "SECURITY_ACTION", "OTHER");
    static final String SUPER_ADMIN = "SUPER_ADMIN";
    private static final Pattern JSON_STR = Pattern.compile("\"([^\"]+)\"");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ", LOWER = "abcdefghijkmnpqrstuvwxyz", DIGIT = "23456789", SPECIAL = "!@#$%^&*-_=+?";

    public record RoleGrant(Long adminRoleId, LocalDateTime validFromAt, LocalDateTime validToAt) {}

    public record ScopeGrant(String scopeTypeCd, String allTargetYn, Long warehouseId, Long brandId, LocalDateTime validFromAt, LocalDateTime validToAt) {}

    public record CreateInput(String loginId, String employeeNo, String adminNm, String mobilePhone, String email,
                              List<RoleGrant> roles, List<ScopeGrant> scopes, String reasonCd, String reasonCn) {}

    public record Reason(String reasonCd, String reasonCn) {}

    public record Created(long adminUserId, String loginId, String adminUserStatusCd, List<Long> adminUserRoleIds, List<Long> adminUserScopeIds) {}

    public record Granted(long adminUserId, long id, LocalDateTime validFromAt, LocalDateTime validToAt) {}

    public record Changed(long adminUserId, String adminUserStatusCd, String lockReasonCd, int endedSessionCnt) {}

    public record Retired(long adminUserId, int revokedRoleCnt, int revokedScopeCnt, int endedSessionCnt, LocalDate piiRetentionEndDt) {}

    private final AdminAccountMapper mapper;
    private final AdminMapper auth;
    private final NotificationService notifications;   // 인증번호·임시 비밀번호 문자 (구현 IM-233 A, 전에는 SmsSender)
    private final PasswordEncoder passwords;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final AdminPolicy props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public AdminAccountService(AdminAccountMapper mapper, AdminMapper auth, NotificationService notifications, PasswordEncoder passwords, FieldCipher cipher,
                               Hasher hasher, AdminPolicy props, Clock clock) {
        this.mapper = mapper;
        this.auth = auth;
        this.notifications = notifications;
        this.passwords = passwords;
        this.cipher = cipher;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 조회

    public List<Map<String, Object>> list(String status, String q, Integer limit) {
        if (status != null && !STATUSES.contains(status)) throw invalid("상태 값이 아닙니다: " + status);
        int n = limit == null ? 50 : Math.max(1, Math.min(limit, 200));
        return mapper.findUsers(status, q == null || q.isBlank() ? null : q.trim(), n);
    }

    /** 발급·역할·범위 부여 고를 값 (구현 IM-724 A): 계정 메뉴 READ만으로 역할·창고·브랜드 이름을 보게 */
    public record Options(List<Map<String, Object>> roles, List<Map<String, Object>> warehouses, List<Map<String, Object>> brands) {}

    public Options options() {
        return new Options(mapper.findRoleOptions(), mapper.findWarehouseOptions(), mapper.findBrandOptions());
    }

    public Map<String, Object> detail(long adminUserId) {
        Map<String, Object> u = mapper.findUserDetail(adminUserId);
        if (u == null) throw notFound();
        Map<String, Object> out = new LinkedHashMap<>(u);
        byte[] phone = (byte[]) out.remove("mobilePhoneNumberEnc");
        byte[] email = (byte[]) out.remove("emailEnc");
        out.put("mobilePhoneMasked", phone == null ? null : maskPhone(cipher.decryptToString(phone)));
        out.put("emailMasked", email == null ? null : maskEmail(cipher.decryptToString(email)));
        out.put("roles", mapper.findUserRoles(adminUserId));
        out.put("scopes", mapper.findUserScopes(adminUserId));
        out.put("hists", mapper.findHists(adminUserId, 50));
        return out;
    }

    // ------------------------------------------------------------------ 연락처 변경 (AD-49 A, 구현 IM-443 A)

    /** 연락처 변경 결과. changedItems는 바뀐 항목 이름(MOBILE_PHONE_NUMBER, EMAIL)이고 값은 돌려주지 않는다 */
    public record ContactChanged(long adminUserId, List<String> changedItems, int endedSessionCnt) {}

    /**
     * 휴대폰·이메일 변경 (AD-49 A, IM-443 A). 계정·권한 관리자만(권한은 컨트롤러), 본인 계정은 409, 퇴사 계정은 409.
     * phone·email은 바꿀 것만 준다(null = 그대로, 이메일 빈 문자열 = 지움, 휴대폰은 지울 수 없음). 바뀐 것이 없으면 400, 휴대폰 해시가 다른 계정과 같으면 409.
     * 암호문·해시는 지금 키 버전으로 둘 다 다시 쓴다(행에 해시 키 버전이 하나라). 그 관리자의 열린 세션을 끊는다(FORCED_TERMINATION).
     * 관리자 작업 로그 UPDATE 1행은 컨트롤러가 커밋 뒤 남긴다(바뀐 항목 이름만).
     */
    @Transactional
    public ContactChanged changeContact(long actorId, long adminUserId, String phone, String email) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        User u = lockUser(adminUserId);
        if ("RETIRED".equals(u.adminUserStatusCd)) throw state("퇴사한 계정의 연락처는 바꿀 수 없습니다.");
        String curPhone = u.mobilePhoneNumberEnc == null ? null : cipher.decryptToString(u.mobilePhoneNumberEnc);
        String curEmail = u.emailEnc == null ? null : cipher.decryptToString(u.emailEnc);
        String newPhone = curPhone, newEmail = curEmail;
        if (phone != null) {
            newPhone = normalizePhone(phone);
            if (newPhone == null) throw invalid("휴대폰 번호(숫자 10~11자리)가 아닙니다.");
        }
        if (email != null) {
            newEmail = email.isBlank() ? null : email.trim().toLowerCase(Locale.ROOT);
            if (newEmail != null && (!newEmail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || newEmail.length() > 254)) throw invalid("이메일 형식이 아닙니다.");
        }
        List<String> changed = new ArrayList<>();
        if (!java.util.Objects.equals(curPhone, newPhone)) changed.add("MOBILE_PHONE_NUMBER");
        if (!java.util.Objects.equals(curEmail, newEmail)) changed.add("EMAIL");
        if (changed.isEmpty()) throw invalid("바뀐 연락처가 없습니다.");
        if (changed.contains("MOBILE_PHONE_NUMBER")) {
            Long other = mapper.findUserIdByPhoneHash(hasher.hmacAllVersions(newPhone));
            if (other != null && other != adminUserId) throw duplicate("휴대폰 번호");
        }
        String ver = hasher.currentVersion();
        u.mobilePhoneNumberEnc = cipher.encrypt(newPhone);
        u.mobilePhoneNumberHash = hasher.hmac(ver, newPhone);
        u.emailEnc = newEmail == null ? null : cipher.encrypt(newEmail);
        u.emailHash = newEmail == null ? null : hasher.hmac(ver, newEmail);
        u.hashKeyVer = ver;
        if (mapper.updateContact(u) == 0) throw state("계정이 다른 처리에서 바뀌었습니다.");
        int ended = endSessions(adminUserId, "FORCED_TERMINATION", now);
        return new ContactChanged(adminUserId, changed, ended);
    }

    // ------------------------------------------------------------------ 발급 (IM-206 A)

    @Transactional
    public Created create(long actorId, CreateInput in) {
        LocalDateTime now = now();
        String reason = in.reasonCd() == null ? "HIRED" : in.reasonCd();
        checkReason(reason, in.reasonCn());
        if (in.loginId() == null || !LOGIN_ID.matcher(in.loginId()).matches()) throw invalid("로그인 ID는 영문 소문자·숫자·점·밑줄 4~50자입니다.");
        if (blank(in.employeeNo()) || in.employeeNo().trim().length() > 20) throw invalid("사번은 1~20자입니다.");
        if (blank(in.adminNm()) || in.adminNm().trim().length() > 34) throw invalid("이름은 1~34자입니다.");
        String phone = normalizePhone(in.mobilePhone());
        if (phone == null) throw invalid("휴대폰 번호(숫자 10~11자리)는 필수입니다. 2차 인증과 임시 비밀번호 문자에 씁니다.");
        String email = in.email() == null || in.email().isBlank() ? null : in.email().trim().toLowerCase(Locale.ROOT);
        if (email != null && (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || email.length() > 254)) throw invalid("이메일 형식이 아닙니다.");
        if (mapper.findUserIdByLoginId(in.loginId()) != null) throw duplicate("로그인 ID");
        if (mapper.findUserIdByEmployeeNo(in.employeeNo().trim()) != null) throw duplicate("사번");
        if (mapper.findUserIdByPhoneHash(hasher.hmacAllVersions(phone)) != null) throw duplicate("휴대폰 번호");
        String ver = hasher.currentVersion();
        String temp = temporaryPassword(in.loginId());
        User u = new User();
        u.loginId = in.loginId();
        u.employeeNo = in.employeeNo().trim();
        u.adminNm = in.adminNm().trim();
        u.statusChangedAt = now;
        u.mobilePhoneNumberEnc = cipher.encrypt(phone);
        u.mobilePhoneNumberHash = hasher.hmac(ver, phone);
        u.emailEnc = email == null ? null : cipher.encrypt(email);
        u.emailHash = email == null ? null : hasher.hmac(ver, email);
        u.hashKeyVer = ver;
        u.passwordHash = passwords.encode(temp);
        u.passwordChangedAt = now;
        mapper.insertUser(u);
        Hist h = hist("ACCOUNT_CREATED", u.adminUserId, actorId, reason, in.reasonCn(), now);
        h.afterValueJson = json(map("ADMIN_USER_STATUS_CD", "PENDING"));
        mapper.insertHist(h);
        List<Long> roleIds = new ArrayList<>(), scopeIds = new ArrayList<>();
        for (RoleGrant g : in.roles() == null ? List.<RoleGrant>of() : in.roles())
            roleIds.add(insertRole(actorId, u.adminUserId, g, reason, in.reasonCn(), now).id());
        for (ScopeGrant g : in.scopes() == null ? List.<ScopeGrant>of() : in.scopes())
            scopeIds.add(insertScope(actorId, u.adminUserId, g, reason, in.reasonCn(), now).id());
        notifications.sendTemporaryPassword(phone, temp);
        return new Created(u.adminUserId, u.loginId, "PENDING", roleIds, scopeIds);
    }

    // ------------------------------------------------------------------ 역할 (AD-11 A, AD-12 A)

    @Transactional
    public Granted grantRole(long actorId, long adminUserId, RoleGrant g, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        if ("RETIRED".equals(u.adminUserStatusCd)) throw state("퇴사한 계정에는 부여할 수 없습니다.");
        return insertRole(actorId, adminUserId, g, r.reasonCd(), r.reasonCn(), now);
    }

    @Transactional
    public Changed revokeRole(long actorId, long adminUserId, long adminUserRoleId, String revocationReasonCd, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        if (revocationReasonCd == null || !REVOKE_REASONS.contains(revocationReasonCd)) throw invalid("회수 사유는 " + REVOKE_REASONS + " 중 하나입니다.");
        if ("OTHER".equals(revocationReasonCd) && blank(r.reasonCn())) throw invalid("회수 사유가 기타이면 상세 사유가 필요합니다.");
        User u = lockUser(adminUserId);
        UserRole ur = mapper.lockUserRole(adminUserRoleId);
        if (ur == null || ur.adminUserId != adminUserId) throw notFound();
        if (ur.revokedAt != null) throw conflict("이미 회수된 역할입니다.");
        revokeRoleRow(actorId, ur, revocationReasonCd, r.reasonCn(), r.reasonCd(), now);
        int ended = endSessions(adminUserId, "FORCED_TERMINATION", now);
        return new Changed(adminUserId, u.adminUserStatusCd, u.lockReasonCd, ended);
    }

    /** 기간 변경 (IM-207 A): 회수되지 않은 행만. 시작은 아직 시작 전인 행만 바꾸고, 종료는 지금 이후(또는 기한 없음). 지금으로 당기는 것은 회수로 */
    @Transactional
    public Granted changeRolePeriod(long actorId, long adminUserId, long adminUserRoleId, LocalDateTime from, LocalDateTime to, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        if ("RETIRED".equals(u.adminUserStatusCd)) throw state("퇴사한 계정입니다.");
        UserRole ur = mapper.lockUserRole(adminUserRoleId);
        if (ur == null || ur.adminUserId != adminUserId) throw notFound();
        if (ur.revokedAt != null) throw conflict("이미 회수된 역할입니다.");
        LocalDateTime[] p = newPeriod(ur.validFromAt, ur.validToAt, from, to, now);
        Map<String, Object> before = map("VALID_FROM_AT", ts(ur.validFromAt), "VALID_TO_AT", ts(ur.validToAt));
        ur.validFromAt = p[0];
        ur.validToAt = p[1];
        if (mapper.updateUserRolePeriod(ur) != 1) throw conflict("이미 회수된 역할입니다.");
        Hist h = hist("ROLE_PERIOD_CHANGED", adminUserId, actorId, r.reasonCd(), r.reasonCn(), now);
        h.adminRoleId = ur.adminRoleId;
        h.adminUserRoleId = ur.adminUserRoleId;
        h.beforeValueJson = json(before);
        h.afterValueJson = json(map("VALID_FROM_AT", ts(p[0]), "VALID_TO_AT", ts(p[1])));
        mapper.insertHist(h);
        return new Granted(adminUserId, adminUserRoleId, p[0], p[1]);
    }

    // ------------------------------------------------------------------ 담당 범위 (AD-13 A, AD-14 A)

    @Transactional
    public Granted grantScope(long actorId, long adminUserId, ScopeGrant g, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        if ("RETIRED".equals(u.adminUserStatusCd)) throw state("퇴사한 계정에는 부여할 수 없습니다.");
        return insertScope(actorId, adminUserId, g, r.reasonCd(), r.reasonCn(), now);
    }

    /** 범위 회수는 세션을 끊지 않는다 (AD-15 A가 말하는 것은 역할 회수, 요청마다 범위를 다시 읽음) */
    @Transactional
    public Changed revokeScope(long actorId, long adminUserId, long adminUserScopeId, String revocationReasonCd, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        if (revocationReasonCd == null || !REVOKE_REASONS.contains(revocationReasonCd)) throw invalid("회수 사유는 " + REVOKE_REASONS + " 중 하나입니다.");
        if ("OTHER".equals(revocationReasonCd) && blank(r.reasonCn())) throw invalid("회수 사유가 기타이면 상세 사유가 필요합니다.");
        User u = lockUser(adminUserId);
        UserScope us = mapper.lockUserScope(adminUserScopeId);
        if (us == null || us.adminUserId != adminUserId) throw notFound();
        if (us.revokedAt != null) throw conflict("이미 회수된 범위입니다.");
        revokeScopeRow(actorId, us, revocationReasonCd, r.reasonCn(), r.reasonCd(), now);
        return new Changed(adminUserId, u.adminUserStatusCd, u.lockReasonCd, 0);
    }

    @Transactional
    public Granted changeScopePeriod(long actorId, long adminUserId, long adminUserScopeId, LocalDateTime from, LocalDateTime to, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        if ("RETIRED".equals(u.adminUserStatusCd)) throw state("퇴사한 계정입니다.");
        UserScope us = mapper.lockUserScope(adminUserScopeId);
        if (us == null || us.adminUserId != adminUserId) throw notFound();
        if (us.revokedAt != null) throw conflict("이미 회수된 범위입니다.");
        LocalDateTime[] p = newPeriod(us.validFromAt, us.validToAt, from, to, now);
        Map<String, Object> before = map("VALID_FROM_AT", ts(us.validFromAt), "VALID_TO_AT", ts(us.validToAt));
        us.validFromAt = p[0];
        us.validToAt = p[1];
        if (mapper.updateUserScopePeriod(us) != 1) throw conflict("이미 회수된 범위입니다.");
        Hist h = scopeHist("SCOPE_PERIOD_CHANGED", us, actorId, r.reasonCd(), r.reasonCn(), now);
        h.beforeValueJson = json(before);
        h.afterValueJson = json(map("VALID_FROM_AT", ts(p[0]), "VALID_TO_AT", ts(p[1])));
        mapper.insertHist(h);
        return new Granted(adminUserId, adminUserScopeId, p[0], p[1]);
    }

    // ------------------------------------------------------------------ 상태 (AD-4 A, AD-7 A)

    /** 관리자 정지: 사용·대기 → 잠금(관리자 정지), 세션 종료 */
    @Transactional
    public Changed suspend(long actorId, long adminUserId, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        if (!"ACTIVE".equals(u.adminUserStatusCd) && !"PENDING".equals(u.adminUserStatusCd))
            throw state("사용·대기 계정만 정지할 수 있습니다. 지금 상태: " + u.adminUserStatusCd);
        setStatus(u, "LOCKED", "ADMIN_SUSPENDED", u.consecutiveAuthenticationFailureCnt, now);
        int ended = endSessions(adminUserId, "ACCOUNT_DEACTIVATED", now);
        Hist h = hist("ACCOUNT_LOCKED", adminUserId, actorId, r.reasonCd(), r.reasonCn(), now);
        h.beforeValueJson = json(map("ADMIN_USER_STATUS_CD", u.adminUserStatusCd));
        h.afterValueJson = json(map("ADMIN_USER_STATUS_CD", "LOCKED", "LOCK_REASON_CD", "ADMIN_SUSPENDED"));
        mapper.insertHist(h);
        return new Changed(adminUserId, "LOCKED", "ADMIN_SUSPENDED", ended);
    }

    /**
     * 잠금 해제 (AD-4 A, IM-204 A): 관리자 정지는 최고 관리자 역할만, 장기 미사용은 계정 관리 권한 + 확인 내용(상세 사유) 필수,
     * 인증 실패 초과는 비밀번호 재설정으로만.
     */
    @Transactional
    public Changed unlock(long actorId, long adminUserId, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        if (!"LOCKED".equals(u.adminUserStatusCd)) throw state("잠긴 계정이 아닙니다. 지금 상태: " + u.adminUserStatusCd);
        switch (u.lockReasonCd) {
            case "FAILED_ATTEMPT_LIMIT" -> throw state("인증 실패 초과 잠금은 비밀번호 재설정으로 풉니다.");
            case "ADMIN_SUSPENDED" -> {
                if (mapper.countEffectiveRoleCd(actorId, SUPER_ADMIN, now) == 0)
                    throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "관리자 정지는 최고 관리자만 풀 수 있습니다.");
            }
            case "LONG_INACTIVE" -> {
                if (blank(r.reasonCn())) throw invalid("장기 미사용 해제는 부서장 확인 내용(상세 사유)이 필요합니다.");
            }
            default -> throw state("알 수 없는 잠금 사유: " + u.lockReasonCd);
        }
        setStatus(u, "ACTIVE", null, 0, now);
        Hist h = hist("ACCOUNT_UNLOCKED", adminUserId, actorId, r.reasonCd(), r.reasonCn(), now);
        h.beforeValueJson = json(map("ADMIN_USER_STATUS_CD", "LOCKED", "LOCK_REASON_CD", u.lockReasonCd));
        h.afterValueJson = json(map("ADMIN_USER_STATUS_CD", "ACTIVE"));
        mapper.insertHist(h);
        return new Changed(adminUserId, "ACTIVE", null, 0);
    }

    /**
     * 비밀번호 재설정 (IM-201 A, IM-205 A): 임시 비밀번호를 본인 휴대폰 문자로, 상태 대기(첫 로그인 때 변경), 세션 종료.
     * 인증 실패 초과 잠금이면 함께 풀고 해제 이력을 남긴다. 다른 사유의 잠금은 먼저 해제한다.
     */
    @Transactional
    public Changed resetPassword(long actorId, long adminUserId, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        checkReason(r.reasonCd(), r.reasonCn());
        User u = lockUser(adminUserId);
        boolean failLocked = "LOCKED".equals(u.adminUserStatusCd) && "FAILED_ATTEMPT_LIMIT".equals(u.lockReasonCd);
        if (!"ACTIVE".equals(u.adminUserStatusCd) && !"PENDING".equals(u.adminUserStatusCd) && !failLocked)
            throw state("이 상태에서는 재설정할 수 없습니다: " + u.adminUserStatusCd + (u.lockReasonCd == null ? "" : " " + u.lockReasonCd));
        if (u.mobilePhoneNumberEnc == null) throw new BusinessException(ErrorCode.ADMIN_PHONE_MISSING, "휴대폰 번호가 없어 임시 비밀번호를 보낼 수 없습니다.");
        String phone = cipher.decryptToString(u.mobilePhoneNumberEnc).replaceAll("[^0-9]", "");
        String temp = temporaryPassword(u.loginId);
        List<String> hist = new ArrayList<>();
        hist.add(u.passwordHash);
        if (u.previousPasswordHashJson != null) {
            Matcher m = JSON_STR.matcher(u.previousPasswordHashJson);
            while (m.find()) hist.add(m.group(1));
        }
        User w = new User();
        w.adminUserId = adminUserId;
        w.passwordHash = passwords.encode(temp);
        w.passwordChangedAt = now;
        w.previousPasswordHashJson = "[" + String.join(", ", hist.stream().limit(props.passwordHistoryCount()).map(x -> "\"" + x + "\"").toList()) + "]";
        w.statusChangedAt = "PENDING".equals(u.adminUserStatusCd) ? u.statusChangedAt : now;
        w.expectStatusCd = u.adminUserStatusCd;
        if (mapper.resetPassword(w) != 1) throw state("계정 상태가 바뀌었습니다.");
        int ended = endSessions(adminUserId, "FORCED_TERMINATION", now);
        if (failLocked) {
            Hist h = hist("ACCOUNT_UNLOCKED", adminUserId, actorId, r.reasonCd(), r.reasonCn(), now);
            h.beforeValueJson = json(map("ADMIN_USER_STATUS_CD", "LOCKED", "LOCK_REASON_CD", "FAILED_ATTEMPT_LIMIT"));
            h.afterValueJson = json(map("ADMIN_USER_STATUS_CD", "PENDING"));
            mapper.insertHist(h);
        }
        notifications.sendTemporaryPassword(phone, temp);
        return new Changed(adminUserId, "PENDING", null, ended);
    }

    /** 퇴사 (AD-7 A, AD-27 A): 상태 퇴사, 역할·범위 모두 회수(사유 퇴사), 세션 종료, 보유 사유·기산일·파기 예정일. 되돌리지 않는다 */
    @Transactional
    public Retired retire(long actorId, long adminUserId, Reason r) {
        LocalDateTime now = now();
        notSelf(actorId, adminUserId);
        if (r.reasonCn() != null && r.reasonCn().length() > 334) throw invalid("상세 사유는 334자 이하입니다.");
        User u = lockUser(adminUserId);
        if ("RETIRED".equals(u.adminUserStatusCd)) throw state("이미 퇴사한 계정입니다.");
        List<UserRole> roles = mapper.lockOpenUserRoles(adminUserId);
        List<UserScope> scopes = mapper.lockOpenUserScopes(adminUserId);
        LocalDate base = now.toLocalDate();
        User w = new User();
        w.adminUserId = adminUserId;
        w.statusChangedAt = now;
        w.piiRetentionBaseDt = base;
        w.piiRetentionEndDt = base.plusDays(props.retiredContactRetention().toDays());
        w.expectStatusCd = u.adminUserStatusCd;
        if (mapper.retire(w) != 1) throw state("계정 상태가 바뀌었습니다.");
        Hist h = hist("ACCOUNT_RETIRED", adminUserId, actorId, "RETIRED", r.reasonCn(), now);
        h.beforeValueJson = json(map("ADMIN_USER_STATUS_CD", u.adminUserStatusCd));
        h.afterValueJson = json(map("ADMIN_USER_STATUS_CD", "RETIRED"));
        mapper.insertHist(h);
        for (UserRole ur : roles) revokeRoleRow(actorId, ur, "RETIRED", null, "RETIRED", now);
        for (UserScope us : scopes) revokeScopeRow(actorId, us, "RETIRED", null, "RETIRED", now);
        int ended = endSessions(adminUserId, "ACCOUNT_DEACTIVATED", now);
        return new Retired(adminUserId, roles.size(), scopes.size(), ended, w.piiRetentionEndDt);
    }

    // ------------------------------------------------------------------ 내부

    private Granted insertRole(long actorId, long adminUserId, RoleGrant g, String reasonCd, String reasonCn, LocalDateTime now) {
        if (g == null || g.adminRoleId() == null) throw invalid("역할 ID가 필요합니다.");
        Role role = mapper.findRoleForShare(g.adminRoleId());   // 역할 사용 중지(역할 행 FOR UPDATE)와 차례를 맞춤 (구현 IM-445 A)
        if (role == null || role.deletedAt != null || !"Y".equals(role.useYn)) throw invalid("사용 중인 역할이 아닙니다: " + g.adminRoleId());
        UserRole open = mapper.findOpenUserRole(adminUserId, g.adminRoleId());
        if (open != null) throw conflict(open.validToAt != null && !open.validToAt.isAfter(now)
                ? "기간이 지난 같은 역할 행(" + open.adminUserRoleId + ")이 회수되지 않고 남아 있습니다. 기간 변경으로 늘리거나 회수한 뒤 부여하세요."
                : "이미 부여된 역할입니다 (" + open.adminUserRoleId + ").");
        LocalDateTime[] p = period(g.validFromAt(), g.validToAt(), now);
        UserRole ur = new UserRole();
        ur.adminUserId = adminUserId;
        ur.adminRoleId = g.adminRoleId();
        ur.validFromAt = p[0];
        ur.validToAt = p[1];
        ur.grantedByAdminUserId = actorId;
        mapper.insertUserRole(ur);
        Hist h = hist("ROLE_GRANTED", adminUserId, actorId, reasonCd, reasonCn, now);
        h.adminRoleId = ur.adminRoleId;
        h.adminUserRoleId = ur.adminUserRoleId;
        h.afterValueJson = json(map("VALID_FROM_AT", ts(p[0]), "VALID_TO_AT", ts(p[1])));
        mapper.insertHist(h);
        return new Granted(adminUserId, ur.adminUserRoleId, p[0], p[1]);
    }

    private Granted insertScope(long actorId, long adminUserId, ScopeGrant g, String reasonCd, String reasonCn, LocalDateTime now) {
        if (g == null || g.scopeTypeCd() == null || !Set.of("WAREHOUSE", "BRAND").contains(g.scopeTypeCd()))
            throw invalid("범위 유형은 WAREHOUSE, BRAND 중 하나입니다.");
        boolean all = "Y".equals(g.allTargetYn());
        if (g.allTargetYn() != null && !Set.of("Y", "N").contains(g.allTargetYn())) throw invalid("전체 여부는 Y 또는 N입니다.");
        boolean wh = "WAREHOUSE".equals(g.scopeTypeCd());
        Long target = wh ? g.warehouseId() : g.brandId();
        Long other = wh ? g.brandId() : g.warehouseId();
        if (other != null || (all ? target != null : target == null))
            throw invalid(all ? "전체 범위에는 대상을 비웁니다." : (wh ? "창고 범위에는 창고 ID 하나만 넣습니다." : "브랜드 범위에는 브랜드 ID 하나만 넣습니다."));
        if (!all && (wh ? mapper.countWarehouse(target) : mapper.countBrand(target)) == 0) throw invalid("없는 대상입니다: " + target);
        UserScope open = mapper.findOpenUserScope(adminUserId, g.scopeTypeCd(), all ? 0 : target);
        if (open != null) throw conflict(open.validToAt != null && !open.validToAt.isAfter(now)
                ? "기간이 지난 같은 범위 행(" + open.adminUserScopeId + ")이 회수되지 않고 남아 있습니다. 기간 변경으로 늘리거나 회수한 뒤 부여하세요."
                : "이미 부여된 범위입니다 (" + open.adminUserScopeId + ").");
        LocalDateTime[] p = period(g.validFromAt(), g.validToAt(), now);
        UserScope us = new UserScope();
        us.adminUserId = adminUserId;
        us.scopeTypeCd = g.scopeTypeCd();
        us.allTargetYn = all ? "Y" : "N";
        us.warehouseId = all || !wh ? null : target;
        us.brandId = all || wh ? null : target;
        us.validFromAt = p[0];
        us.validToAt = p[1];
        us.grantedByAdminUserId = actorId;
        mapper.insertUserScope(us);
        Hist h = scopeHist("SCOPE_GRANTED", us, actorId, reasonCd, reasonCn, now);
        h.afterValueJson = json(map("VALID_FROM_AT", ts(p[0]), "VALID_TO_AT", ts(p[1])));
        mapper.insertHist(h);
        return new Granted(adminUserId, us.adminUserScopeId, p[0], p[1]);
    }

    private void revokeRoleRow(long actorId, UserRole ur, String revocationReasonCd, String revocationReasonCn, String histReasonCd, LocalDateTime now) {
        ur.revokedAt = now;
        ur.revokedByAdminUserId = actorId;
        ur.revocationReasonCd = revocationReasonCd;
        ur.revocationReasonCn = revocationReasonCn;
        if (mapper.revokeUserRole(ur) != 1) throw conflict("이미 회수된 역할입니다.");
        Hist h = hist("ROLE_REVOKED", ur.adminUserId, actorId, histReasonCd, revocationReasonCn, now);
        h.adminRoleId = ur.adminRoleId;
        h.adminUserRoleId = ur.adminUserRoleId;
        h.beforeValueJson = json(map("REVOKED_AT", null));
        h.afterValueJson = json(map("REVOKED_AT", ts(now), "REVOCATION_REASON_CD", revocationReasonCd));
        mapper.insertHist(h);
    }

    private void revokeScopeRow(long actorId, UserScope us, String revocationReasonCd, String revocationReasonCn, String histReasonCd, LocalDateTime now) {
        us.revokedAt = now;
        us.revokedByAdminUserId = actorId;
        us.revocationReasonCd = revocationReasonCd;
        us.revocationReasonCn = revocationReasonCn;
        if (mapper.revokeUserScope(us) != 1) throw conflict("이미 회수된 범위입니다.");
        Hist h = scopeHist("SCOPE_REVOKED", us, actorId, histReasonCd, revocationReasonCn, now);
        h.beforeValueJson = json(map("REVOKED_AT", null));
        h.afterValueJson = json(map("REVOKED_AT", ts(now), "REVOCATION_REASON_CD", revocationReasonCd));
        mapper.insertHist(h);
    }

    private Hist scopeHist(String type, UserScope us, long actorId, String reasonCd, String reasonCn, LocalDateTime now) {
        Hist h = hist(type, us.adminUserId, actorId, reasonCd, reasonCn, now);
        h.scopeTypeCd = us.scopeTypeCd;
        h.allTargetYn = us.allTargetYn;
        h.warehouseId = us.warehouseId;
        h.brandId = us.brandId;
        h.adminUserScopeId = us.adminUserScopeId;
        return h;
    }

    private Hist hist(String type, long target, long actorId, String reasonCd, String reasonCn, LocalDateTime now) {
        Hist h = new Hist();
        h.accessRightChangeTypeCd = type;
        h.processedAt = now;
        h.targetAdminUserId = target;
        h.accessRightChangeReasonCd = reasonCd;
        h.accessRightChangeReasonCn = blank(reasonCn) ? null : reasonCn.trim();
        h.processedByAdminUserId = actorId;
        return h;
    }

    private void setStatus(User u, String status, String lockReason, int failCnt, LocalDateTime now) {
        User w = new User();
        w.adminUserId = u.adminUserId;
        w.adminUserStatusCd = status;
        w.lockReasonCd = lockReason;
        w.consecutiveAuthenticationFailureCnt = failCnt;
        w.statusChangedAt = now;
        w.expectStatusCd = u.adminUserStatusCd;
        if (mapper.updateStatus(w) != 1) throw state("계정 상태가 바뀌었습니다.");
    }

    private int endSessions(long adminUserId, String reason, LocalDateTime now) {
        return auth.endOpenSessions(adminUserId, reason, now, new AdminSessionRow());
    }

    /** 새 부여 기간: 시작 생략이면 지금, 시작은 지금 이후, 종료는 시작·지금보다 뒤 (AD-11 A) */
    private LocalDateTime[] period(LocalDateTime from, LocalDateTime to, LocalDateTime now) {
        LocalDateTime f = from == null ? now : from.truncatedTo(ChronoUnit.MICROS);
        if (f.isBefore(now)) throw invalid("유효 시작 일시는 지금 이후입니다.");
        if (to != null && !to.isAfter(f)) throw invalid("유효 종료 일시는 시작보다 뒤입니다.");
        return new LocalDateTime[]{f, to == null ? null : to.truncatedTo(ChronoUnit.MICROS)};
    }

    /** 기간 변경 (IM-207 A): 시작은 아직 시작 전인 행만 지금 이후로, 종료는 지금 이후 또는 기한 없음 */
    private LocalDateTime[] newPeriod(LocalDateTime oldFrom, LocalDateTime oldTo, LocalDateTime from, LocalDateTime to, LocalDateTime now) {
        LocalDateTime f = oldFrom;
        if (from != null && !from.truncatedTo(ChronoUnit.MICROS).equals(oldFrom)) {
            if (!oldFrom.isAfter(now)) throw invalid("이미 시작된 행의 유효 시작 일시는 바꿀 수 없습니다.");
            f = from.truncatedTo(ChronoUnit.MICROS);
            if (f.isBefore(now)) throw invalid("유효 시작 일시는 지금 이후입니다.");
        }
        LocalDateTime t = to == null ? null : to.truncatedTo(ChronoUnit.MICROS);
        if (t != null && !t.isAfter(now)) throw invalid("종료를 지금 이전으로 당기려면 회수하세요.");
        if (t != null && !t.isAfter(f)) throw invalid("유효 종료 일시는 시작보다 뒤입니다.");
        if (Objects.equals(f, oldFrom) && Objects.equals(t, oldTo)) throw invalid("바뀐 기간이 없습니다.");
        return new LocalDateTime[]{f, t};
    }

    private User lockUser(long adminUserId) {
        User u = mapper.lockUser(adminUserId);
        if (u == null) throw notFound();
        return u;
    }

    private void checkReason(String reasonCd, String reasonCn) {
        if (reasonCd == null || !MANUAL_REASONS.contains(reasonCd)) throw invalid("권한 변경 사유는 " + new TreeSet<>(MANUAL_REASONS) + " 중 하나입니다.");
        if ("OTHER".equals(reasonCd) && blank(reasonCn)) throw invalid("사유가 기타이면 상세 사유가 필요합니다.");
        if (reasonCn != null && reasonCn.length() > 334) throw invalid("상세 사유는 334자 이하입니다.");
    }

    private static void notSelf(long actorId, long adminUserId) {
        if (actorId == adminUserId) throw new BusinessException(ErrorCode.ADMIN_SELF_CHANGE, "자기 계정의 권한·상태는 바꿀 수 없습니다.");
    }

    /** 작성 규칙(AD-24 A)을 지키는 임시 비밀번호. 헷갈리는 글자(0, O, 1, l, I)는 뺀다 */
    String temporaryPassword(String loginId) {
        String all = UPPER + LOWER + DIGIT + SPECIAL;
        for (int tries = 0; tries < 100; tries++) {
            char[] c = new char[props.temporaryPasswordLength()];
            c[0] = UPPER.charAt(random.nextInt(UPPER.length()));
            c[1] = LOWER.charAt(random.nextInt(LOWER.length()));
            c[2] = DIGIT.charAt(random.nextInt(DIGIT.length()));
            c[3] = SPECIAL.charAt(random.nextInt(SPECIAL.length()));
            for (int i = 4; i < c.length; i++) c[i] = all.charAt(random.nextInt(all.length()));
            for (int i = c.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                char x = c[i];
                c[i] = c[j];
                c[j] = x;
            }
            String pw = new String(c);
            if (PasswordRules.violations(pw, loginId, props).isEmpty()) return pw;
        }
        throw new IllegalStateException("임시 비밀번호를 만들지 못했습니다");
    }

    static String normalizePhone(String raw) {
        if (raw == null) return null;
        String d = raw.replaceAll("[^0-9]", "");
        return d.matches("^01[0-9]{8,9}$") ? d : null;
    }

    static String maskPhone(String phone) {
        String d = phone.replaceAll("[^0-9]", "");
        return d.length() < 8 ? "****" : d.substring(0, 3) + "-****-" + d.substring(d.length() - 4);
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0) return "****";
        return email.charAt(0) + "****" + email.substring(at);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static String ts(LocalDateTime t) {
        return t == null ? null : TS.format(t);
    }

    static String json(Map<String, Object> m) {
        List<String> parts = new ArrayList<>();
        m.forEach((k, v) -> parts.add("\"" + k + "\": " + (v == null ? "null" : "\"" + v.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"")));
        return "{" + String.join(", ", parts) + "}";
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException invalid(String msg) {
        return new BusinessException(ErrorCode.ADMIN_INPUT_INVALID, msg);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.ADMIN_USER_NOT_FOUND, "관리자 계정·부여 행이 없습니다.");
    }

    private static BusinessException duplicate(String what) {
        return new BusinessException(ErrorCode.ADMIN_ACCOUNT_DUPLICATE, "이미 쓰는(또는 퇴사자가 쓴) " + what + "입니다.");
    }

    private static BusinessException state(String msg) {
        return new BusinessException(ErrorCode.ADMIN_ACCOUNT_STATE, msg);
    }

    private static BusinessException conflict(String msg) {
        return new BusinessException(ErrorCode.ADMIN_GRANT_CONFLICT, msg);
    }
}
