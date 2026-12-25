package com.shop.sourcing.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 하도급법 적용 판정 (WC-438 A, NS-123 A). 발주와 매입·지급이 같은 판정을 쓴다.
 * 중소기업이면 적용. 중견기업은 우리 회사가 상호출자제한기업집단 소속이거나 직전 연도 매출이 2조 원을 넘을 때만 적용.
 * 회사 전제는 정책값이라 바뀐 기록이 데이터 변경 로그에 남고, 확정한 발주에는 그때의 판정이 사본으로 남는다. 이미 확정한 발주는 바꾸지 않는다.
 * 전제를 확인한 날에서 1년이 지나면 매일 검증이 알린다.
 */
@Component
public class SubcontractRule implements SourcingCheckRules {

    static final String STALE = "COMPANY_PREMISE_STALE";
    private static final long LARGE_REVENUE_AMT = 2_000_000_000_000L;   // 하도급법 2조·13조 11항의 매출 기준

    private final PolicyValues policy;
    private final Clock clock;

    public SubcontractRule(PolicyValues policy, Clock clock) {
        this.policy = policy;
        this.clock = clock;
    }

    /** @param companySizeCd 협력사 규모 SME, MIDSIZE, LARGE, OVERSEAS */
    public String appliedYn(String companySizeCd) {
        return applied(companySizeCd, policy.amount(PolicyKey.SOURCING_COMPANY_ANNUAL_REVENUE_AMT), "Y".equals(policy.text(PolicyKey.SOURCING_COMPANY_BUSINESS_GROUP_YN))) ? "Y" : "N";
    }

    static boolean applied(String companySizeCd, long revenue, boolean businessGroup) {
        return "SME".equals(companySizeCd) || "MIDSIZE".equals(companySizeCd) && (businessGroup || revenue > LARGE_REVENUE_AMT);
    }

    @Override
    public List<String> rules() { return List.of(STALE); }

    @Override
    public long count(String rule) { return policy.date(PolicyKey.SOURCING_COMPANY_PREMISE_CONFIRMED_DT).plusYears(1).isBefore(LocalDate.now(clock)) ? 1 : 0; }

    @Override
    public List<String> sample(String rule, int limit) { return count(rule) == 0 ? List.of() : List.of("SOURCING_POLICY:COMPANY_PREMISE_CONFIRMED_DT"); }
}
