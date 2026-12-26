package com.shop.inquiry.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.GuestRows.*;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.service.GuestTickets.Kind;
import com.shop.inquiry.service.GuestTickets.Ticket;
import com.shop.member.domain.ExternalIdentityLogRow;
import com.shop.member.service.IdentityTicket;
import com.shop.member.service.IdentityVerificationService;
import com.shop.member.service.Normalize;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 비회원 문의의 휴대폰 확인과 다시 보기 (CL-221 A, CL-227 수정 A, 고객센터2 확정표 1장).
 * <ul>
 *   <li>다시 보기는 문의 번호와 휴대폰이 둘 다 맞을 때만 문자를 보낸다. 맞지 않아도 답, 걸리는 시간, 틀렸을 때의 말과 잠김까지 같다.</li>
 *   <li>번호는 받겠다고 한 브라우저에서만 넣는다. 다른 브라우저에서 넣은 것은 실패로 세지 않고 거절한다.</li>
 *   <li>실패는 번호 하나, 문의, 휴대폰, 접속 주소에서 따로 센다. 번호를 다시 받거나 주소를 바꿔도 문의와 휴대폰의 수가 이어진다.</li>
 *   <li>휴대폰마다 이름 잠금으로 한 줄로 세운다: 같은 번호를 동시에 넣어도 한 번만 성공하고, 한도를 넘겨 넣어 볼 수 없다.</li>
 *   <li>휴대폰 확인은 그 번호가 신청인의 것이라는 뜻일 뿐 본인 확인이 아니다 (CL-222 A 조건).</li>
 * </ul>
 */
@Service
public class GuestCodeService {

    private static final Logger log = LoggerFactory.getLogger(GuestCodeService.class);
    static final String CREATE = "GUEST_INQUIRY_CREATE", LOOKUP = "GUEST_INQUIRY_LOOKUP";
    /** 비회원의 처리에 남기는 행위자. 전화번호나 이름을 적지 않는다 */
    static final Actor GUEST = Actor.guest("INQUIRY");
    /** 구현 상수: 맞는 문의가 있을 때와 없을 때의 응답 시간을 이만큼으로 맞춘다 */
    private static final long SAME_TIME_MS = 300;

    /** @param cookie 이 브라우저에 줄 쿠키 값 */
    public record Issued(String codeId, long expiresInSec, long resendInSec, String cookie) {}
    /** 문의를 열어 줌 */
    public record Access(String cookie, Duration valid) {}
    enum Outcome { OK, INVALID, EXPIRED, LOCKED, USED }
    record Checked(Outcome outcome, long rowId, String phone, List<byte[]> hashes) {}

    private final GuestInquiryMapper mapper;
    private final GuestTickets tickets;
    private final GuestAttempts attempts;
    private final InquiryPolicy policy;
    private final PolicyValues values;
    private final NotificationService notifications;
    private final IdentityVerificationService identities;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final NamedLock names;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    /** 문자는 답한 뒤에 보낸다: 업체를 부르는 시간으로 맞는 문의가 있는지 드러나지 않게. 밀리면 버리고 고객이 다시 누른다 */
    private final ThreadPoolExecutor sending = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(200), Thread.ofPlatform().name("guest-code-", 0).daemon().factory(),
            (r, e) -> log.warn("비회원 인증번호 문자가 밀려 보내지 못함"));

    public GuestCodeService(GuestInquiryMapper mapper, GuestTickets tickets, GuestAttempts attempts, InquiryPolicy policy, PolicyValues values, NotificationService notifications,
                            IdentityVerificationService identities, FieldCipher cipher, Hasher hasher, NamedLock names, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.tickets = tickets;
        this.attempts = attempts;
        this.policy = policy;
        this.values = values;
        this.notifications = notifications;
        this.identities = identities;
        this.cipher = cipher;
        this.hasher = hasher;
        this.names = names;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    @PreDestroy
    void stop() {
        sending.shutdown();
    }

    // ---------------------------------------------------------------- 번호 받기

    /** 접수할 때. 아직 문의가 없어 대상 없이 휴대폰으로 센다 */
    public Issued sendForSubmit(String mobile, String ip) {
        return send(Kind.SUBMIT, mobile, "", ip);
    }

    /** 다시 볼 때. 맞는 문의가 없어도 같은 답을 한다 */
    public Issued sendForView(String mobile, String inquiryNo, String ip) {
        long until = System.nanoTime() + SAME_TIME_MS * 1_000_000;
        try {
            return send(Kind.VIEW, mobile, number(inquiryNo), ip);
        } finally {
            sleepUntil(until);
        }
    }

    private Issued send(Kind kind, String rawMobile, String inquiryNo, String ip) {
        String phone = phone(rawMobile);
        List<byte[]> hashes = hasher.hmacAllVersions(phone);
        String ver = hasher.currentVersion(), key = HexFormat.of().formatHex(hasher.hmac(ver, phone));
        countIp(ip);
        LocalDateTime now = now(), expires = now.plusMinutes(policy.guestCodeMinutes());
        Duration resend = values.duration(PolicyKey.SYS_VERIFICATION_RESEND_MIN_INTERVAL);
        int daily = values.number(PolicyKey.SYS_VERIFICATION_DAILY_SEND_LIMIT);
        String code = String.format("%06d", random.nextInt(1_000_000));
        long rowId = ActorContext.callAs(GUEST, () -> tx.execute(s -> {
            lock(key);
            Applicant a = kind == Kind.VIEW ? mapper.findForLookup(inquiryNo, hashes) : null;
            boolean real = kind == Kind.SUBMIT || a != null;
            boolean locked = kind == Kind.SUBMIT ? mapper.sumFailuresSince(hashes, CREATE, lockFrom(now)) >= policy.guestAttemptLimit()
                    : real ? locked(mapper.lockApplicant(a.inquiryId), now) : decoyLocked(key, hashes, now);
            if (locked) throw locked();
            LocalDateTime last = mapper.findLastSentAt(hashes);
            boolean soon = last != null && last.plus(resend).isAfter(now) || !real && attempts.count("send:" + key, resend) > 0;
            if (soon) throw new BusinessException(ErrorCode.VERIFICATION_TOO_SOON, "잠시 뒤 다시 요청하세요.");
            if (mapper.countSentSince(hashes, now.minusHours(24)) + (real ? 0 : attempts.count("send:" + key, GuestAttempts.DAY)) >= daily)
                throw new BusinessException(ErrorCode.CODE_DAILY_LIMIT, "오늘 받을 수 있는 인증번호 수를 넘었습니다.");
            if (!real) {
                attempts.acquire("send:" + key, Integer.MAX_VALUE, GuestAttempts.DAY);
                return 0L;
            }
            String purpose = kind == Kind.SUBMIT ? CREATE : LOOKUP;
            mapper.invalidateOpen(purpose, a == null ? null : a.inquiryId, hashes, now, new Write());
            Code c = new Code();
            c.verificationPurposeCd = purpose;
            c.verificationTargetTypeCd = a == null ? "CONTACT" : "INQUIRY";
            c.targetId = a == null ? null : a.inquiryId;
            c.recipientHash = hasher.hmac(ver, phone);
            c.recipientEnc = cipher.encrypt(phone);
            c.hashKeyVer = ver;
            c.verificationCodeHash = hasher.hmac(ver, code);
            c.expiresAt = expires;
            c.attemptLimitCnt = policy.guestAttemptLimit();
            mapper.insertCode(c);
            return c.verificationCodeId;
        }));
        if (rowId != 0) sending.execute(() -> sms(rowId, phone, code));
        Ticket t = new Ticket(kind, UUID.randomUUID().toString(), rowId, key, inquiryNo, 0, expires);
        return new Issued(t.codeId(), Duration.between(now, expires).toSeconds(), resend.toSeconds(), tickets.seal(t));
    }

    private void sms(long rowId, String phone, String code) {
        try {
            ActorContext.runAs(GUEST, () -> tx.executeWithoutResult(s -> notifications.sendVerificationCode(Recipient.guestInquirer(), "SMS", phone, rowId, code)));
        } catch (RuntimeException e) {
            log.warn("비회원 인증번호 {} 문자를 보내지 못함", rowId, com.shop.common.persistence.DbErrors.forLog(e));
        }
    }

    // ---------------------------------------------------------------- 다시 보기

    /** 번호가 맞으면 그 문의 하나를 여는 쿠키를 준다 */
    public Access open(String cookie, String inquiryNo, String codeId, String code, String ip) {
        String no = number(inquiryNo);
        countIp(ip);
        LocalDateTime now = now();
        Ticket t = ticket(cookie, Kind.VIEW, codeId, now);
        if (t == null || !t.inquiryNo().equals(no)) throw expired();
        long[] opened = {0};
        Outcome o = t.rowId() == 0 ? decoyFail(t.phone(), now) : ActorContext.callAs(GUEST, () -> tx.execute(s -> {
            lock(t.phone());
            // 잠금 차례: 신청인 → 인증번호. 문의를 파기하면 신청인이 먼저 없어진다
            Applicant a = mapper.findGuestByNo(no);
            if (a != null) a = mapper.lockApplicant(a.inquiryId);
            Code c = mapper.lockCode(t.rowId());
            if (a == null || c == null || !LOOKUP.equals(c.verificationPurposeCd) || !a.inquiryId.equals(c.targetId)) return Outcome.EXPIRED;
            if (locked(a, now)) return Outcome.LOCKED;
            if (!usable(c, now)) return Outcome.EXPIRED;
            if (!matches(c, code)) {
                mapper.recordFailure(c.verificationCodeId, now, new Write());
                int fails = (a.lookupLockedAt == null ? a.lookupFailureCnt : 0) + 1;   // 잠금이 지난 문의는 처음부터 다시 센다
                List<byte[]> hashes = List.of(c.recipientHash, a.mobilePhoneNumberHash);
                boolean byPhone = mapper.sumFailuresSince(hashes, LOOKUP, lockFrom(now)) >= policy.guestAttemptLimit(), lock = byPhone || fails >= policy.guestAttemptLimit();
                mapper.saveLookup(a.inquiryId, fails, lock ? now : null);
                if (byPhone) mapper.lockLookupOfPhone(hashes, now);
                return lock ? Outcome.LOCKED : Outcome.INVALID;
            }
            if (mapper.verify(c.verificationCodeId, now, new Write()) != 1) return Outcome.EXPIRED;
            mapper.saveLookup(a.inquiryId, 0, null);
            opened[0] = a.inquiryId;
            return Outcome.OK;
        }));
        if (o != Outcome.OK) throw refused(o);
        attempts.release("ip:" + ip, 2);   // 번호를 받을 때와 넣을 때 센 것
        return access(opened[0], t.rowId(), no, now);
    }

    private Access access(long inquiryId, long rowId, String no, LocalDateTime now) {
        Duration valid = Duration.ofMinutes(policy.guestAccessMinutes());
        return new Access(tickets.seal(new Ticket(Kind.ACCESS, UUID.randomUUID().toString(), rowId, "", no, inquiryId, now.plus(valid))), valid);
    }

    /** 열어 준 문의. 끝났거나 고친 쿠키면 401. 문의가 잠겨도 이미 연 화면은 끝날 때까지 보인다 */
    public Ticket opened(String cookie) {
        Ticket t = tickets.open(cookie, Kind.ACCESS, now());
        if (t == null) throw new BusinessException(ErrorCode.GUEST_ACCESS_EXPIRED, "볼 수 있는 시간이 끝났습니다. 휴대폰 번호를 다시 확인해 주세요.");
        return t;
    }

    // ---------------------------------------------------------------- 접수의 확인

    /** 사진을 읽기 전에 번호부터 본다. 아직 쓰지 않는다: 실제로 쓰는 것은 문의를 저장하는 트랜잭션의 {@link #use} */
    Checked check(String cookie, String mobile, String codeId, String code, String ip) {
        String phone = phone(mobile);
        countIp(ip);
        LocalDateTime now = now();
        Ticket t = ticket(cookie, Kind.SUBMIT, codeId, now);
        List<byte[]> hashes = hasher.hmacAllVersions(phone);
        if (t == null || !t.phone().equals(HexFormat.of().formatHex(hasher.hmac(hasher.currentVersion(), phone)))) throw expired();
        Outcome o = ActorContext.callAs(GUEST, () -> tx.execute(s -> {
            lock(t.phone());
            Code c = mapper.lockCode(t.rowId());
            if (c == null || !CREATE.equals(c.verificationPurposeCd)) return Outcome.EXPIRED;
            if (c.verifiedAt != null) return matches(c, code) ? Outcome.USED : Outcome.EXPIRED;
            if (mapper.sumFailuresSince(hashes, CREATE, lockFrom(now)) >= policy.guestAttemptLimit()) return Outcome.LOCKED;
            if (!usable(c, now)) return Outcome.EXPIRED;
            if (matches(c, code)) return Outcome.OK;
            mapper.recordFailure(c.verificationCodeId, now, new Write());
            return mapper.sumFailuresSince(hashes, CREATE, lockFrom(now)) >= policy.guestAttemptLimit() ? Outcome.LOCKED : Outcome.INVALID;
        }));
        if (o != Outcome.OK && o != Outcome.USED) throw refused(o);
        return new Checked(o, t.rowId(), t.phone(), hashes);
    }

    /** 문의를 저장하는 트랜잭션에서 번호를 쓴다. 이미 썼으면 false */
    boolean use(Checked c, LocalDateTime now) {
        lock(c.phone());
        return mapper.verify(c.rowId(), now, new Write()) == 1;
    }

    void submitted(String ip) {
        attempts.release("ip:" + ip, 2);
    }

    // ---------------------------------------------------------------- 잠겼을 때 주인이 여는 길 (CL-227 수정 A, CL-228)

    /**
     * 본인인증의 이름과 휴대폰이 신청인과 같으면 잠금을 풀고 그 문의 하나를 연다. 받은 이름, 생년월일, CI는 견준 뒤 문의에 적지 않는다.
     * 다르면 무엇이 다른지, 그 번호의 문의가 있는지 알리지 않는다. 맞지 않아도 그 인증은 한 번 쓴 것이다.
     * 여기의 본인인증은 문의를 여는 데만 쓰고 개인정보 요구의 본인 확인이 되지 않는다.
     */
    public Access recover(IdentityTicket identity, String inquiryNo, String ip) {
        String no = number(inquiryNo), purpose = IdentityVerificationService.GUEST_INQUIRY_RECOVERY;
        countIp(ip);
        ExternalIdentityLogRow row = identities.usable(identity, purpose, null);
        if (!attempts.acquire("recover:" + no, GuestAttempts.RECOVERY_MAX, GuestAttempts.DAY)) throw new BusinessException(ErrorCode.CODE_DAILY_LIMIT, "오늘은 더 확인할 수 없습니다.");
        String phone = Normalize.phone(identity.result().mobilePhone()), name = Normalize.name(identity.result().name());
        Long id = ActorContext.callAs(GUEST, () -> tx.execute(s -> {
            identities.consume(row, purpose, null);
            if (phone == null || name == null) return null;
            lock(HexFormat.of().formatHex(hasher.hmac(hasher.currentVersion(), phone)));
            Applicant a = mapper.findForLookup(no, hasher.hmacAllVersions(phone));
            if (a == null || !name.equals(Normalize.name(a.applicantNm)) || mapper.lockApplicant(a.inquiryId) == null) return null;
            mapper.saveLookup(a.inquiryId, 0, null);
            return a.inquiryId;
        }));
        if (id == null) throw new BusinessException(ErrorCode.RECOVERY_MISMATCH, "확인한 정보가 문의와 맞지 않습니다.");
        attempts.release("ip:" + ip, 1);
        return access(id, 0, no, now());
    }

    // ----------------------------------------------------------------

    boolean locked(Applicant a, LocalDateTime now) {
        return a != null && a.lookupLockedAt != null && a.lookupLockedAt.isAfter(lockFrom(now));
    }

    private LocalDateTime lockFrom(LocalDateTime now) {
        return now.minusMinutes(policy.guestLockMinutes());
    }

    private Duration lockPeriod() {
        return Duration.ofMinutes(policy.guestLockMinutes());
    }

    private boolean decoyLocked(String phone, List<byte[]> hashes, LocalDateTime now) {
        return attempts.count("lock:" + phone, lockPeriod()) > 0 || mapper.sumFailuresSince(hashes, LOOKUP, lockFrom(now)) >= policy.guestAttemptLimit();
    }

    private Outcome decoyFail(String phone, LocalDateTime now) {
        List<byte[]> hash = List.of(HexFormat.of().parseHex(phone));
        if (decoyLocked(phone, hash, now)) return Outcome.LOCKED;
        attempts.acquire("fail:" + phone, Integer.MAX_VALUE, lockPeriod());
        if (attempts.count("fail:" + phone, lockPeriod()) + mapper.sumFailuresSince(hash, LOOKUP, lockFrom(now)) < policy.guestAttemptLimit()) return Outcome.INVALID;
        attempts.clear("fail:" + phone);
        attempts.acquire("lock:" + phone, Integer.MAX_VALUE, lockPeriod());
        return Outcome.LOCKED;
    }

    private Ticket ticket(String cookie, Kind kind, String codeId, LocalDateTime now) {
        Ticket t = tickets.open(cookie, kind, now);
        return t == null || !t.codeId().equals(codeId) ? null : t;
    }

    private static boolean usable(Code c, LocalDateTime now) {
        return c.verifiedAt == null && c.invalidatedAt == null && c.expiresAt.isAfter(now);
    }

    private boolean matches(Code c, String code) {
        return code != null && MessageDigest.isEqual(hasher.hmac(c.hashKeyVer, code.strip()), c.verificationCodeHash);
    }

    private void lock(String phone) {
        names.lock(List.of("guest-inquiry:" + phone));
    }

    private void countIp(String ip) {
        if (!attempts.acquire("ip:" + ip, GuestAttempts.IP_MAX, GuestAttempts.IP_WINDOW)) throw new BusinessException(ErrorCode.GUEST_TRY_LIMIT_EXCEEDED, "여러 번 시도했습니다. 잠시 뒤 다시 해 주세요.");
    }

    static String phone(String raw) {
        String p = Normalize.phone(raw);
        if (p == null || !p.matches("01[016789]\\d{7,8}")) throw InquiryService.invalid("휴대폰 번호를 확인해 주세요.");
        return p;
    }

    private static String number(String raw) {
        String no = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (!no.matches("Q\\d{8}-\\d{6}")) throw InquiryService.invalid("문의 번호를 확인해 주세요.");
        return no;
    }

    static BusinessException refused(Outcome o) {
        return switch (o) {
            case INVALID -> new BusinessException(ErrorCode.CODE_INVALID, "인증번호가 맞지 않습니다.");
            case LOCKED -> locked();
            default -> expired();
        };
    }

    static BusinessException expired() {
        return new BusinessException(ErrorCode.CODE_EXPIRED, "인증번호가 끝났습니다. 새로 받아 주세요.");
    }

    private static BusinessException locked() {
        return new BusinessException(ErrorCode.GUEST_CODE_LOCKED, "여러 번 틀려 잠시 잠겼습니다.");
    }

    private static void sleepUntil(long nano) {
        try {
            TimeUnit.NANOSECONDS.sleep(nano - System.nanoTime());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
