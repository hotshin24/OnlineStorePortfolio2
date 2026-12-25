package com.shop.promotion;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 프로모션 정책값 (공통코드 PROMOTION_POLICY). 결재 기준 두 개의 행이 없는 DB에서도 앱이 떠야 해서 PolicyKey의 필수 목록에 넣지 않는다.
 * 값이 없으면 비어 있고, 부르는 쪽이 정책 저장을 거절한다. 임의의 값으로 채우지 않는다.
 */
@Component
public class PromotionPolicy {

    private final CodeCache cache;

    public PromotionPolicy(CodeCache cache) {
        this.cache = cache;
    }

    /** 결재 필요 할인율 한도(%) */
    public Optional<BigDecimal> approvalDiscountRtLimit() {
        return text("APPROVAL_DISCOUNT_RT_LIMIT").map(BigDecimal::new);
    }

    /** 결재 필요 비용 한도(원) */
    public Optional<Long> approvalBudgetAmtLimit() {
        return text("APPROVAL_BUDGET_AMT_LIMIT").map(Long::valueOf);
    }

    private Optional<String> text(String code) {
        CodeRows.Value v = cache.find("PROMOTION_POLICY", code);
        return v == null || v.attr1Val == null || v.attr1Val.isBlank() ? Optional.empty() : Optional.of(v.attr1Val.strip());
    }
}
