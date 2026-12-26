package com.shop.product.service;

import com.shop.product.domain.StylePriceLock;
import com.shop.product.mapper.DiscountLimitMapper.AppliedChange;
import com.shop.product.service.PriceTimeline.Pair;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 한 스타일에 지금 적용되는 할인 한도와 특별 할인의 기준 (STB-123, 할인한도-1 B·5 수정 B·6 A).
 * <ul>
 * <li>한도: 스타일에 정한 값. 끝나는 때가 지났거나 정하지 않았으면 회사 기본. 넘는 할인은 누구도 요청할 수 없다.</li>
 * <li>기준: 한도를 올리기 전의 원래 한도. 이보다 큰 할인이 특별 할인이고 결재를 받는다. 나눠 올리거나 조금 낮춰도 올라가지 않는다.</li>
 * <li>당사자: 기준을 넘게 만든 한도 변경들의 요청자와 승인자. 특별 할인을 승인할 수 없다.</li>
 * </ul>
 */
record DiscountLimit(Integer styleRt, LocalDateTime endAt, int companyRt, Integer basisRt, List<Long> parties) {

    /** changes: 적용된 변경, 새 것부터 */
    static DiscountLimit of(StylePriceLock st, int companyRt, List<AppliedChange> changes) {
        if (changes.isEmpty()) return new DiscountLimit(st.discountLimitRt, st.discountLimitApplyEndAt, companyRt, null, List.of());
        int basis = changes.getFirst().specialDiscountBasisLimitRt();
        List<Long> parties = new ArrayList<>();
        for (AppliedChange c : changes) {
            if ("EXPAND".equals(c.limitChangeDirectionCd())) {
                parties.add(c.requestedByAdminUserId());
                parties.add(c.decidedByAdminUserId());
            }
            if (highestBefore(c, companyRt) <= basis) break;   // 이 변경 앞의 한도는 뒤에도 기준을 넘을 일이 없었다
        }
        return new DiscountLimit(st.discountLimitRt, st.discountLimitApplyEndAt, companyRt, basis, List.copyOf(parties));
    }

    /** 변경 앞의 한도가 그대로 이어졌다면 가질 수 있던 가장 큰 값. 끝나는 때가 있으면 그 뒤의 회사 기본도 본다 */
    private static int highestBefore(AppliedChange c, int companyRt) {
        int company = Math.max(c.companyDefaultLimitRt(), companyRt);
        if (c.beforeDiscountLimitRt() == null) return company;
        return c.beforeLimitApplyEndAt() == null ? c.beforeDiscountLimitRt() : Math.max(c.beforeDiscountLimitRt(), company);
    }

    DiscountLimit with(Integer rt, LocalDateTime end) { return new DiscountLimit(rt, end, companyRt, basisRt, parties); }

    int at(LocalDateTime t) { return styleRt != null && (endAt == null || t.isBefore(endAt)) ? styleRt : companyRt; }

    /** 스타일에 정한 값을 쓰는가. 아니면 회사 기본 */
    boolean styleOwn(LocalDateTime t) { return styleRt != null && (endAt == null || t.isBefore(endAt)); }

    int basisAt(LocalDateTime t) { return basisRt == null ? at(t) : Math.min(basisRt, at(t)); }

    /** over: 한도를 넘는 것 가운데 할인율이 가장 큰 쌍. special: 기준을 넘는 것이 있음 */
    record Judged(Pair over, boolean special) {}

    /** 판정 시각마다 그때의 한도와 견준다. 끝나는 때 뒤까지 이어지는 할인은 회사 기본으로도 본다 */
    Judged judge(Collection<Pair> pairs) {
        Pair over = null;
        boolean special = false;
        for (Pair p : pairs) {
            if (PriceBatchService.overLimit(p.sale().salePriceAmt, p.listAmt(), at(p.at())) && (over == null || p.deeper(over))) over = p;
            special |= PriceBatchService.overLimit(p.sale().salePriceAmt, p.listAmt(), basisAt(p.at()));
        }
        return new Judged(over, special);
    }
}
