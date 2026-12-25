package com.shop.promotion.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.domain.PackRows.Candidate;
import com.shop.promotion.domain.PackRows.Item;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.domain.PromotionRows.Member;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.domain.PromotionRows.Target;
import com.shop.promotion.mapper.CouponPackMapper;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * 쿠폰 발급: 코드 입력, 관리자 지급 (확정설계 9-1). 다운로드는 쿠폰을 주문에 쓰는 기능과 함께 연다 (IM-1359 A). 1장 = 트랜잭션 1개.
 * 잠금 순서: 회원(배타) → 정의(공유, 중지와 줄을 섬) → 쿠폰 저장 → 규칙의 발급 누계(조건부 UPDATE) → 실적 기록.
 * 회원 행이 같은 회원의 동시 요청을 줄 세워 1인 한도를 지키고, 조건부 UPDATE가 선착순 한도를 지킨다.
 */
@Service
public class CouponIssueService {

    private final PromotionMapper mapper;
    private final CouponRecorder recorder;
    private final CouponPackMapper packs;
    private final CouponCodeLimiter limiter;
    private final ActionLogWriter actions;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CouponIssueService(PromotionMapper mapper, CouponPackMapper packs, CouponRecorder recorder, CouponCodeLimiter limiter, ActionLogWriter actions, TransactionTemplate tx, Clock clock) {
        this.mapper = mapper;
        this.recorder = recorder;
        this.packs = packs;
        this.limiter = limiter;
        this.actions = actions;
        this.tx = tx;
        this.clock = clock;
    }

    /** @param resultCd ISSUED, ALREADY_ISSUED 또는 거절한 오류 코드 */
    public record Granted(String memberNo, String resultCd, Long memberCouponId) {}

    /**
     * 코드 입력의 결과. issued가 false면 앞서 받은 쿠폰이 있어 새로 주지 않은 것이다.
     * @param ownedCnt 이 한도 기간에 받은 장수(회수한 장 포함). 한 장 더 받으려면 화면이 이 값을 그대로 보낸다
     * @param canReceiveMore 1인 한도가 남았는가
     */
    public record Entered(long memberCouponId, boolean issued, int ownedCnt, boolean canReceiveMore) {}

    static String normalize(String code) {
        return code == null ? "" : code.strip().toUpperCase(Locale.ROOT);
    }

    /**
     * 고객이 코드를 넣어 받는다. ownedCnt는 화면이 아는 "이 정책으로 받은 장수"이고 처음에는 0이다. 실제가 더 많으면 앞 요청이 이미 된 것이라
     * 새로 주지 않고 가진 쿠폰을 돌려준다. 답이 끊겨 다시 눌러도 한 장만 나간다 (확정설계 9-1).
     * 없는 코드, 멈춘 정책, 결재 전, 기간 밖은 까닭을 나누지 않고 같은 오류로 답한다
     */
    public Entered enterCode(long memberId, String rawCode, int ownedCnt) {
        String code = normalize(rawCode);
        String key = Long.toString(memberId);
        Long policyId;
        try {
            policyId = limiter.find(key, () -> code.matches("[A-Z0-9]{4,30}") ? mapper.findPolicyIdByCode(code) : null);
        } catch (CouponCodeLimiter.Blocked e) {
            throw new BusinessException(ErrorCode.COUPON_CODE_TOO_MANY_ATTEMPTS, "코드를 여러 번 틀렸습니다. 잠시 뒤 다시 하세요.");
        }
        if (policyId == null) throw badCode();
        try {
            return selfIssue(memberId, policyId, "CODE_ENTRY", "CODE", ownedCnt);
        } catch (BusinessException e) {
            if (e.code() != ErrorCode.COUPON_NOT_ISSUABLE) throw e;   // 코드는 맞았다
            limiter.failed(key);
            throw badCode();
        }
    }

    private Entered selfIssue(long memberId, long policyId, String route, String keyRoute, int ownedCnt) {
        return LockConflictRetry.run("쿠폰 발급", () -> Objects.requireNonNull(tx.execute(s -> {
            LocalDateTime now = now();
            Member m = mapper.lockMember(memberId);
            Policy p = openPolicy(policyId, now);
            if (!route.equals(p.defaultIssueMethodCd)) throw notIssuable();
            int actual = mapper.countIssued(policyId, memberId, periodStart(p, now));
            if (actual > ownedCnt) return new Entered(mapper.findLatestCouponId(policyId, memberId), false, actual, more(p, actual));
            String prefix = keyRoute + ":" + policyId + ":" + memberId + ":" + periodKey(p, now) + ":";
            check(m, p, now);
            return new Entered(insert(new Coupon(), m, p, route, prefix + (mapper.findMaxIssueSerial(prefix) + 1), null, null, now), true, actual + 1, more(p, actual + 1));
        })));
    }

    /**
     * 관리자 지급. 회원마다 트랜잭션을 나눠 한 명이 거절돼도 나머지는 받는다. 같은 요청 키를 다시 보내면 이미 준 회원에게 또 주지 않는다.
     * 회원 조건과 한도는 고객이 스스로 받을 때와 같이 본다.
     */
    public List<Granted> grant(long adminId, String policyNo, UUID requestKey, List<String> memberNos, String reason, String ip) {
        Long policyId = mapper.findPolicyId(policyNo);
        if (policyId == null) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_NOT_FOUND, "없는 할인 정책입니다.");
        List<Granted> out = new ArrayList<>();
        for (String no : new LinkedHashSet<>(memberNos)) out.add(grantOne(adminId, policyId, requestKey, no, reason.strip()));
        long issued = out.stream().filter(g -> "ISSUED".equals(g.resultCd())).count();
        actions.writeWithReason(adminId, "CREATE", DiscountPolicyService.COUPON_MENU, ip,
                "{\"policyNo\":\"" + policyNo + "\",\"requestKey\":\"" + requestKey + "\",\"requested\":" + out.size() + ",\"issued\":" + issued + "}", reason.strip(), now());
        return out;
    }

    private Granted grantOne(long adminId, long policyId, UUID requestKey, String memberNo, String reason) {
        Long memberId = mapper.findMemberId(memberNo);
        if (memberId == null) return new Granted(memberNo, ErrorCode.MEMBER_NOT_FOUND.name(), null);
        String key = "ADMIN:" + requestKey + ":" + memberId + ":" + policyId + ":1";
        try {
            return LockConflictRetry.run("쿠폰 관리자 지급", () -> tx.execute(s -> {
                LocalDateTime now = now();
                Member m = mapper.lockMember(memberId);
                Coupon had = mapper.findCouponByIssueKey(key);
                if (had != null) {
                    if (had.memberId != memberId || had.discountPolicyId != policyId || !"ADMIN_GRANT".equals(had.issueRouteCd))
                        throw new BusinessException(ErrorCode.COUPON_ISSUE_CONFLICT, "같은 발급 키로 다른 쿠폰이 있습니다.");
                    return new Granted(memberNo, "ALREADY_ISSUED", had.memberCouponId);
                }
                Policy p = openPolicy(policyId, now);
                check(m, p, now);
                return new Granted(memberNo, "ISSUED", insert(new Coupon(), m, p, "ADMIN_GRANT", key, adminId, reason, now));
            }));
        } catch (BusinessException e) {
            return new Granted(memberNo, e.code().name(), null);
        }
    }

    /**
     * 쿠폰팩 한 구성을 회원 한 명에게 (확정설계 9-1, 13-2). 없는 순번만 채우고, 한 장이라도 줄 수 없으면 모두 주지 않는다.
     * 잠금: 회원 → 구성 → 정의 → 쿠폰 → 규칙 → 실적 변경 기록
     * @param keyPeriod 등급 월 팩은 연월, 가입·첫 구매는 ONCE
     * @return 새로 준 장수. 이미 다 받았으면 0
     */
    public int issuePack(Item item, Candidate who, String route, String keyRoute, String keyPeriod, long batchRunId) {
        return LockConflictRetry.run("쿠폰팩 발급", () -> Objects.requireNonNull(tx.execute(s -> {
            LocalDateTime now = now();
            Member m = mapper.lockMember(who.memberId);
            Item i = packs.lockIssuableItem(item.couponPackItemId, item.firstIssuedAt == null);
            if (i == null) throw new BusinessException(ErrorCode.COUPON_PACK_STATE, "발급할 수 없는 쿠폰팩입니다.");
            if (!"GRADE_COUPON_PACK".equals(route) && packs.existsOtherPackCoupon(who.memberId, route, i.couponPackId))
                throw new BusinessException(ErrorCode.COUPON_LIMIT_REACHED, "다른 쿠폰팩으로 이미 받았습니다.");
            if (who.orderId != null && !packs.existsKeptItem(who.orderId))
                throw new BusinessException(ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE, "근거 주문이 모두 취소되거나 반품됐습니다.");
            // 가입·첫 구매 팩은 정책에 적지 않아도 신규 혜택 제한 기간이면 주지 않는다 (13-2)
            if (!"GRADE_COUPON_PACK".equals(route) && m != null && m.newMemberBenefitRestrictionEndDt != null && !m.newMemberBenefitRestrictionEndDt.isBefore(now.toLocalDate()))
                throw new BusinessException(ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE, "신규 혜택 제한 기간입니다.");
            Policy p = openPolicy(i.discountPolicyId, now);
            int n = 0;
            for (int serial = 1; serial <= i.issueQty; serial++) {
                String key = keyRoute + ":" + i.couponPackId + ":" + i.discountPolicyId + ":" + who.memberId + ":" + keyPeriod + ":" + serial;
                Coupon had = mapper.findCouponByIssueKey(key);
                if (had != null) {
                    if (had.memberId != who.memberId || had.discountPolicyId != i.discountPolicyId || !route.equals(had.issueRouteCd))
                        throw new BusinessException(ErrorCode.COUPON_ISSUE_CONFLICT, "같은 발급 키로 다른 쿠폰이 있습니다.");
                    continue;
                }
                check(m, p, now);
                Coupon c = new Coupon();
                c.couponPackItemId = i.couponPackItemId;
                c.issueSourceOccurredAt = who.occurredAt;
                c.issueSourceOrderId = who.orderId;
                c.batchRunId = batchRunId;
                insert(c, m, p, route, key, null, null, now);
                n++;
            }
            if (n > 0 && i.firstIssuedAt == null) packs.markFirstIssued(i.couponPackItemId, now);
            return n;
        })));
    }

    // ---------------------------------------------------------------- 공통

    private Policy openPolicy(long policyId, LocalDateTime now) {
        Policy p = mapper.lockPolicyShared(policyId);
        if (p == null || !isOpen(p, now)) throw notIssuable();
        return p;
    }

    static boolean isOpen(Policy p, LocalDateTime now) {
        return p.deletedAt == null && "Y".equals(p.useYn) && DiscountPolicyService.COUPON_TYPES.contains(p.discountPolicyTypeCd)
                && ("N".equals(p.approvalRequiredYn) || "APPROVED".equals(p.approvalStatusCd))
                && !now.isBefore(p.policyStartAt) && now.isBefore(p.policyEndAt);
    }

    /** 회원 조건(PM-19 A)과 1인 한도(PM-35 A). 어떤 조건에 걸렸는지는 알리지 않는다 */
    private void check(Member m, Policy p, LocalDateTime now) {
        boolean ok = m != null && "ACTIVE".equals(m.memberStatusCd) && "N".equals(m.testAccountYn)
                && "N".equals(p.employeeExcludedYn)   // 임직원인지 알 수 없는 동안에는 이 조건이 있는 정책을 주지 않는다
                && (p.newMemberJoinDayCnt == null || now.isBefore(m.joinedAt.plusDays(p.newMemberJoinDayCnt)))
                && (!"Y".equals(p.rejoinRestrictionAppliedYn) || m.newMemberBenefitRestrictionEndDt == null || m.newMemberBenefitRestrictionEndDt.isBefore(now.toLocalDate()))
                && gradeAllowed(m, mapper.findTargets(p.discountPolicyId, now))
                && !mapper.existsCouponSanction(m.memberId, now)
                && (!"Y".equals(p.firstPurchaseOnlyYn) || !mapper.existsConfirmedPurchase(m.memberId));
        if (!ok) throw new BusinessException(ErrorCode.COUPON_MEMBER_NOT_ELIGIBLE, "이 계정에서는 받을 수 없는 쿠폰입니다.");
        if (p.perMemberIssueLimitQty != null && mapper.countIssued(p.discountPolicyId, m.memberId, periodStart(p, now)) >= p.perMemberIssueLimitQty)
            throw new BusinessException(ErrorCode.COUPON_LIMIT_REACHED, "이미 받을 수 있는 만큼 받은 쿠폰입니다.");
    }

    private static boolean gradeAllowed(Member m, List<Target> targets) {
        boolean anyInclude = false, included = false;
        for (Target t : targets) {
            if (!"MEMBER_GRADE".equals(t.targetTypeCd)) continue;
            boolean same = m.gradeCd.equals(t.gradeCd);
            if ("EXCLUDE".equals(t.inclusionTypeCd)) {
                if (same) return false;
            } else {
                anyInclude = true;
                included |= same;
            }
        }
        return !anyInclude || included;
    }

    private long insert(Coupon c, Member m, Policy p, String route, String key, Long adminId, String detail, LocalDateTime now) {
        c.discountPolicyId = p.discountPolicyId;
        c.discountPolicyTypeCd = p.discountPolicyTypeCd;
        c.memberId = m.memberId;
        c.statusChangedAt = now;
        c.usageStartAt = now;
        c.expiresAt = "FIXED_END".equals(p.usagePeriodMethodCd) ? p.usageEndAt : now.plusDays(p.usageDayCnt);
        if (!c.expiresAt.isAfter(now)) throw notIssuable();
        c.issueRouteCd = route;
        c.issueKeyVal = key;
        c.issuedAt = now;
        c.issuedByAdminUserId = adminId;
        c.eventDetailDesc = detail;
        mapper.insertCoupon(c);
        if (mapper.increaseIssued(p.discountPolicyId) == 0) throw new BusinessException(ErrorCode.COUPON_SOLD_OUT, "준비한 쿠폰이 모두 나갔습니다.");
        recorder.record(c, "ISSUED", null, null, "AVAILABLE", 0, adminId, null, "ISSUED_COUPON_CNT", now);
        return c.memberCouponId;
    }

    private static boolean more(Policy p, int owned) {
        return p.perMemberIssueLimitQty == null || owned < p.perMemberIssueLimitQty;
    }

    private static String periodKey(Policy p, LocalDateTime now) {
        return switch (p.perMemberLimitPeriodCd == null ? "ALL" : p.perMemberLimitPeriodCd) {
            case "YEAR" -> now.format(DateTimeFormatter.ofPattern("yyyy"));
            case "MONTH" -> now.format(DateTimeFormatter.ofPattern("yyyyMM"));
            default -> "ALL";
        };
    }

    private static LocalDateTime periodStart(Policy p, LocalDateTime now) {
        return switch (p.perMemberLimitPeriodCd == null ? "ALL" : p.perMemberLimitPeriodCd) {
            case "YEAR" -> now.toLocalDate().withDayOfYear(1).atStartOfDay();
            case "MONTH" -> now.toLocalDate().withDayOfMonth(1).atStartOfDay();
            default -> null;
        };
    }

    private static BusinessException badCode() { return new BusinessException(ErrorCode.COUPON_CODE_INVALID, "쓸 수 없는 쿠폰 코드입니다."); }

    private static BusinessException notIssuable() { return new BusinessException(ErrorCode.COUPON_NOT_ISSUABLE, "지금 받을 수 없는 쿠폰입니다."); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
