package com.shop.promotion.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberLockSupport;
import com.shop.promotion.domain.PromotionRows.AdminCoupon;
import com.shop.promotion.domain.PromotionRows.AdminCouponHist;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** 관리자의 회원 쿠폰 조회, 이력, 한 장 회수. 이름과 연락처는 다루지 않는다 */
@Service
public class MemberCouponAdminService {

    static final int DEFAULT_DAYS = 30, MAX_DAYS = 92;

    private final MemberLockSupport members;
    private final PromotionMapper mapper;
    private final CouponRecorder recorder;
    private final ActionLogWriter actions;
    private final Clock clock;

    public MemberCouponAdminService(MemberLockSupport members, PromotionMapper mapper, CouponRecorder recorder, ActionLogWriter actions, Clock clock) {
        this.members = members;
        this.mapper = mapper;
        this.recorder = recorder;
        this.actions = actions;
        this.clock = clock;
    }

    public record Search(String memberNo, String policyNo, String statusCd, String issueRouteCd, LocalDate from, LocalDate to) {}

    /** @param condition 접속 기록에 남길 조회 조건 */
    public record Page(int page, int size, long totalCnt, List<AdminCoupon> items, @com.fasterxml.jackson.annotation.JsonIgnore String condition) {}

    /** 회원번호나 정책 번호가 있으면 기간 없이 찾는다. 둘 다 없으면 발급 기간(기본 30일, 최대 92일) */
    public Page list(Search q, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        LocalDate from = q.from(), to = q.to(), today = LocalDate.now(clock);
        if (blank(q.memberNo()) && blank(q.policyNo())) {
            if (to == null) to = today;
            if (from == null) from = to.minusDays(DEFAULT_DAYS - 1);
        }
        if (from != null && to != null && (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "발급 기간은 " + MAX_DAYS + "일까지 찾을 수 있습니다.");
        Search x = new Search(trim(q.memberNo()), trim(q.policyNo()), trim(q.statusCd()), trim(q.issueRouteCd()), from, to);
        LocalDateTime fromAt = from == null ? null : from.atStartOfDay(), toAt = to == null ? null : to.plusDays(1).atStartOfDay();
        return new Page(p, s, mapper.countAdminCoupons(x, fromAt, toAt), mapper.findAdminCoupons(x, fromAt, toAt, s, (p - 1) * s), x.toString());
    }

    public List<AdminCouponHist> history(long memberCouponId) {
        return mapper.findAdminCouponHists(memberCouponId);
    }

    /** 이 쿠폰의 회원 ID (접속 기록의 정보주체) */
    public long memberId(long memberCouponId) {
        List<Coupon> c = mapper.findCouponsByIds(List.of(memberCouponId));
        if (c.isEmpty()) throw new BusinessException(ErrorCode.COUPON_NOT_FOUND, "없는 쿠폰입니다.");
        return c.getFirst().memberId;
    }

    /** 잘못 준 쿠폰 한 장 회수. 사용 가능한 쿠폰만 된다. 주문이 예약했거나 쓴 쿠폰은 주문을 먼저 정리해야 한다 */
    @Transactional
    public void revoke(long adminId, long memberCouponId, long seenRowVer, String reason, String ip) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        List<Coupon> found = mapper.findCouponsByIds(List.of(memberCouponId));
        if (found.isEmpty()) throw new BusinessException(ErrorCode.COUPON_NOT_FOUND, "없는 쿠폰입니다.");
        members.lockShared(found.getFirst().memberId);   // 회원 → 정책 → 쿠폰 순 (D23-28)
        mapper.lockPolicyShared(found.getFirst().discountPolicyId);
        Coupon c = mapper.lockCouponsByIds(List.of(memberCouponId)).getFirst();
        RowVersions.requireUpdated(c.rowVer == seenRowVer ? 1 : 0, "PRM_MEMBER_COUPON", memberCouponId);
        if (!"AVAILABLE".equals(c.couponStatusCd)) throw new BusinessException(ErrorCode.COUPON_NOT_REVOCABLE, "사용 가능한 쿠폰만 회수할 수 있습니다.");
        c.revocationReasonCd = "ADMIN_REVOKED";
        c.statusChangedAt = now;
        c.eventDetailDesc = reason.strip();
        RowVersions.requireUpdated(mapper.revokeCoupon(c), "PRM_MEMBER_COUPON", memberCouponId);
        recorder.record(c, "REVOKED", "ADMIN_REVOKED", "AVAILABLE", "REVOKED", c.rowVer + 1, adminId, null, "REVOKED_COUPON_CNT", now);
        actions.write(adminId, "STATUS_CHANGE", DiscountPolicyService.COUPON_MENU, ip, null, now, "PRM_MEMBER_COUPON", memberCouponId);
    }

    private static boolean blank(String v) { return v == null || v.isBlank(); }

    private static String trim(String v) { return blank(v) ? null : v.strip(); }
}
