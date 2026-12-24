package com.shop.promotion.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.domain.PromotionRows.WalletRow;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/** 고객 쿠폰함. 끝났는지는 만료 배치가 아니라 서버의 지금 시각으로 정한다. 회수한 까닭과 관리자는 담지 않는다 */
@Service
public class CouponWalletService {

    private final PromotionMapper mapper;
    private final Clock clock;

    public CouponWalletService(PromotionMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public record Benefit(String method, BigDecimal value, Long maxAmt) {}

    public record CouponView(long memberCouponId, String kind, String name, Benefit benefit, long minPurchaseAmt, String notice, String status,
                             LocalDateTime usageStartAt, LocalDateTime expiresAt, String issueRoute, String orderNo, LocalDateTime usedAt, LocalDateTime endedAt) {}

    /** totalCount는 첫 쪽에만 */
    public record CouponPage(List<CouponView> items, String nextCursor, Long totalCount) {}

    public CouponPage list(long memberId, boolean ended, String cursor, int size) {
        int s = Math.clamp(size, 1, 50);
        LocalDateTime now = LocalDateTime.now(clock), at = null;
        Long id = null;
        if (cursor != null && !cursor.isBlank()) {
            try {
                String[] v = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|");
                at = LocalDateTime.parse(v[0]);
                id = Long.valueOf(v[1]);
            } catch (IllegalArgumentException | DateTimeException | ArrayIndexOutOfBoundsException e) {
                throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 위치가 올바르지 않습니다.");
            }
        }
        List<WalletRow> rows = mapper.findWallet(memberId, ended, now, null, at, id, s + 1);
        boolean more = rows.size() > s;
        if (more) rows = rows.subList(0, s);
        String next = more ? Base64.getUrlEncoder().withoutPadding().encodeToString((rows.getLast().sortAt + "|" + rows.getLast().memberCouponId).getBytes(StandardCharsets.UTF_8)) : null;
        return new CouponPage(rows.stream().map(r -> view(r, ended)).toList(), next, at == null ? mapper.countWallet(memberId, ended, now) : null);
    }

    public CouponView one(long memberId, long memberCouponId) {
        List<WalletRow> r = mapper.findWallet(memberId, false, LocalDateTime.now(clock), memberCouponId, null, null, 1);
        if (r.isEmpty()) throw new IllegalStateException("방금 받은 쿠폰을 찾지 못함: " + memberCouponId);
        return view(r.getFirst(), false);
    }

    private static CouponView view(WalletRow r, boolean ended) {
        BigDecimal value = r.discountRt != null ? r.discountRt : r.discountAmt != null ? BigDecimal.valueOf(r.discountAmt) : null;
        return new CouponView(r.memberCouponId, r.discountPolicyTypeCd, r.customerDisplayNm, new Benefit(r.benefitMethodCd, value, r.maxDiscountAmt), r.minPurchaseAmt,
                r.noticeDesc, r.statusCd, r.usageStartAt, r.expiresAt, r.issueRouteCd, r.orderNo, r.usedAt, ended ? r.sortAt : null);
    }
}
