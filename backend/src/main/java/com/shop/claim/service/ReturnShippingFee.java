package com.shop.claim.service;

import com.shop.claim.domain.ClaimRows;
import com.shop.claim.mapper.ClaimMapper;
import com.shop.claim.mapper.ReturnShippingFeeMapper;
import com.shop.claim.mapper.ReturnShippingFeeMapper.Claim;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 고객이 부담하는 반품 배송비를 환불에서 뺀다 (CL-19 A, CL-34 A, CL-217 A).
 * <ul>
 *   <li>택배로 회수한 반품만이다. 고객이 직접 부친 상품은 고객이 이미 냈고, 택배사가 잃어버린 상품의 환불에서는 빼지 않는다.</li>
 *   <li>판매자 잘못이면 받지 않는다. 단순 변심이나 사이즈 사유면 신청할 때 등급의 월 무료 횟수를 먼저 쓴다.</li>
 *   <li>한 회수에 한 번: 고객이 부담할 클레임 가운데 번호가 가장 작은 살아 있는 것이 낸다. 이미 낸 클레임이 있으면 나머지는 면제다.</li>
 *   <li>같은 회수의 다른 클레임이 무료 횟수로 이미 끝냈거나, 낼 차례였는데 환불액이 없어 못 냈으면 나머지는 면제다. 그래야 확인하는 순서와 상관없이 고객이 내는 돈과 쓰는 횟수가 같다.</li>
 *   <li>환불이 한 번이라도 끝난 클레임의 면제는 다시 매기지 않는다. 환불액보다 배송비가 크면 같은 클레임의 다음 환불에서 나머지를 뺀다.</li>
 * </ul>
 * 호출자가 주문을 잠근 뒤 부른다. 여기서는 함께 묶인 클레임을 번호 순으로 잠근다.
 */
@Service
public class ReturnShippingFee {
    /** 한 클레임이 이번 환불에서 낼 금액. fee와 remote는 아직 내지 않은 나머지 */
    record Share(Claim claim, String waiver, long fee, long remote, boolean freeCount, Integer limit, Integer useSn) {}

    /** @param due 이번 환불에서 빼야 할 금액. 환불액이 모자라면 덜 뺀다 */
    public record Due(long due, List<Share> shares) {
        public static final Due NONE = new Due(0, List.of());
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ReturnShippingFeeMapper mapper;
    private final ClaimMapper claims;
    private final NamedLock locks;

    public ReturnShippingFee(ReturnShippingFeeMapper mapper, ClaimMapper claims, NamedLock locks) {
        this.mapper = mapper;
        this.claims = claims;
        this.locks = locks;
    }

    /** @param sellerFault 이번 확인으로 정해질 클레임별 판매자 잘못. 저장 전이라 행에는 아직 없다 @param simple 이번에 확정할 사유가 무료 횟수를 쓸 수 있는 사유인지. 확정하지 않으면 null */
    @Transactional(propagation = Propagation.MANDATORY)
    public Due due(Map<Long, Boolean> sellerFault, Boolean simple) {
        List<Share> out = new ArrayList<>();
        long sum = 0;
        for (var e : sellerFault.entrySet()) {
            List<Claim> all = mapper.lock(mapper.findSamePickup(e.getKey()));
            Claim c = all.stream().filter(x -> x.claimId == e.getKey()).findFirst().orElseThrow();
            if (!"COURIER_PICKUP".equals(c.pickupMethodCd)) continue;
            all.forEach(x -> x.sellerFault = sellerFault.getOrDefault(x.claimId, x.sellerFault));   // 이번에 함께 확정하는 사유는 아직 행에 없다
            Share s = share(c, all, e.getValue(), simple == null ? c.freeCountReason : simple);
            out.add(s);
            sum += s.fee + s.remote;
        }
        return out.isEmpty() ? Due.NONE : new Due(sum, out);
    }

    private Share share(Claim c, List<Claim> all, boolean seller, boolean freeReason) {
        if (seller) return waived(c, "SELLER_FAULT");
        boolean refunded = c.approvedQty > 0;
        long paid = c.customerShippingFeeAmt + c.remoteAreaShippingFeeAmt;
        if (refunded && paid == 0 && c.shippingFeeWaiverReasonCd != null) return waived(c, c.shippingFeeWaiverReasonCd);
        if (paid == 0) {
            if ("CARRIER_FAULT".equals(c.shippingFeeWaiverReasonCd) || "GRADE_FREE_SHIPPING".equals(c.shippingFeeWaiverReasonCd)) return waived(c, c.shippingFeeWaiverReasonCd);
            for (Claim o : all) {
                if (o.claimId == c.claimId) continue;
                if (o.customerShippingFeeAmt + o.remoteAreaShippingFeeAmt > 0) return waived(c, "SAME_PICKUP_CHARGED");
                // 먼저 확인한 쪽이 이 회수의 배송비를 맡았다: 무료 횟수를 썼거나, 환불액이 없어 못 냈다
                if (o.approvedQty > 0 && !o.sellerFault && "COURIER_PICKUP".equals(o.pickupMethodCd) && (o.shippingFeeWaiverReasonCd == null || "GRADE_FREE_COUNT".equals(o.shippingFeeWaiverReasonCd)))
                    return waived(c, "SAME_PICKUP_CHARGED");
                if (o.claimId < c.claimId && o.claimStatusCd.equals("APPROVED") && o.approvedQty == 0 && !o.sellerFault && "COURIER_PICKUP".equals(o.pickupMethodCd)) return waived(c, "SAME_PICKUP_CHARGED");
            }
            Share free = freeReason && c.memberId != null ? free(c) : null;
            if (free != null) return free;
        }
        return new Share(c, null, Math.max(0, c.orderFee - c.customerShippingFeeAmt), Math.max(0, c.orderRemoteFee - c.remoteAreaShippingFeeAmt), false, null, null);
    }

    /** 신청한 달의 무료 횟수가 남았으면 쓴다. 같은 회원의 두 반품이 마지막 한 번을 함께 쓰지 않게 이름으로 줄을 세운다 */
    private Share free(Claim c) {
        Integer limit = mapper.findFreeLimit(c.memberId, c.requestedAt);
        if (limit != null && limit == 0) return null;
        locks.lock(List.of("FREE_RETURN:" + c.memberId));
        LocalDateTime month = c.requestedAt.toLocalDate().withDayOfMonth(1).atStartOfDay();
        int used = mapper.countFreeUsed(c.memberId, month, month.plusMonths(1), c.claimId);
        return limit != null && used >= limit ? null : new Share(c, "GRADE_FREE_COUNT", 0, 0, true, limit, used + 1);
    }

    private static Share waived(Claim c, String why) {
        boolean free = why.equals("GRADE_FREE_COUNT");
        return new Share(c, why, 0, 0, free, null, null);
    }

    /** 환불을 저장한 뒤: 뺀 금액과 면제 사유를 클레임에 적고, 환불마다 뺀 내역을 이력 한 줄로 남긴다. 매일 검증이 환불과 맞춰 본다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Due due, long deducted, String refundKey, LocalDateTime now) {
        Actor a = ActorContext.current();
        long left = deducted;
        for (Share s : due.shares) {
            if (s.fee + s.remote == 0 && java.util.Objects.equals(s.waiver, s.claim.shippingFeeWaiverReasonCd)) continue;   // 바뀐 것이 없다
            long fee = Math.min(left, s.fee), remote = Math.min(left - fee, s.remote);
            left -= fee + remote;
            Claim c = s.claim;
            ClaimRows.Claim now0 = claims.lockClaimById(c.claimId);   // 같은 트랜잭션에서 도착 확인이 행 버전을 올렸다
            c.rowVer = now0.rowVer;
            c.customerShippingFeeAmt += fee;
            c.remoteAreaShippingFeeAmt += remote;
            c.shippingFeeWaiverReasonCd = s.waiver;
            c.freeCountUsedYn = s.freeCount ? "Y" : "N";
            if (mapper.update(c, s.limit, s.useSn, now, a.type().name(), a.id()) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
            ClaimRows.Hist h = new ClaimRows.Hist();
            h.claimId = c.claimId;
            h.beforeStatusCd = h.afterStatusCd = now0.claimStatusCd;
            h.statusChangeReasonCd = "REFUND_REQUESTED";
            Map<String, Object> j = new LinkedHashMap<>();
            j.put("refund", refundKey);
            j.put("returnFee", fee);
            j.put("remoteFee", remote);
            if (s.waiver != null) j.put("waiver", s.waiver);
            h.statusChangeDetailDesc = JSON.writeValueAsString(j);
            h.occurredAt = now;
            h.claimRowVer = now0.rowVer + 1;
            claims.insertHist(h);
        }
    }

    /** 이미 써 버려 거두지 못한 구매 적립을 환불에서 뺀 내역. 환불 요청에는 뺀 뒤의 금액만 남으므로 반품 신청의 이력에 적어 매일 검증이 맞춰 본다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordPointShortage(long orderItemId, long amt, String refundKey, LocalDateTime now) {
        Actor a = ActorContext.current();
        Long claimId = mapper.findLastClaim(orderItemId);
        if (claimId == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "적립 부족분을 기록할 반품 신청을 찾을 수 없습니다.");
        ClaimRows.Claim c = claims.lockClaimById(claimId);
        if (mapper.touch(c.claimId, c.rowVer, now, a.type().name(), a.id()) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        ClaimRows.Hist h = new ClaimRows.Hist();
        h.claimId = c.claimId;
        h.beforeStatusCd = h.afterStatusCd = c.claimStatusCd;
        h.statusChangeReasonCd = "REFUND_REQUESTED";
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("refund", refundKey);
        j.put("pointShortage", amt);
        h.statusChangeDetailDesc = JSON.writeValueAsString(j);
        h.occurredAt = now;
        h.claimRowVer = c.rowVer + 1;
        claims.insertHist(h);
    }
}
