package com.shop.payable.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.payable.mapper.PayableCheckMapper;
import com.shop.sourcing.service.SourcingCheckRules;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 매입, 지급, 입고 원가, 업체 반품에서 DB 제약으로 막지 못하는 약속 (4차). 생산·소싱 매일 검증(SCM_SOURCING_DAILY_CHECK)이 발주·입고 규칙 뒤에 이어 본다.
 * 여러 행이나 여러 표를 함께 봐야 하는 것만 둔다. 고치지 않고 알리기만 한다.
 */
@Component
public class PayableCheckRules implements SourcingCheckRules {

    private static final List<String> RULES = List.of("PAYABLE_LEDGER_CONFIRM", "PAYABLE_SHIPMENT_CONFIRM", "PAYABLE_LEDGER_REVERSAL", "PAYABLE_LEDGER_COPY", "PAYABLE_PAYMENT_SUM", "PAYABLE_PAYMENT_LEDGER", "PAYABLE_OVER_INSPECTED", "BANK_ACCOUNT_PERIOD", "PAYABLE_ACCOUNT", "PAYABLE_OVER_SHIPPED",
            "PAYABLE_REFUND", "PAYABLE_RETURN_DEDUCTION", "PAYABLE_RECEIPT_COST", "PAYABLE_LEGAL_DUE", "PAYABLE_LEGAL_OVERDUE");

    private final PayableCheckMapper mapper;
    private final PolicyValues policy;
    private final Clock clock;

    public PayableCheckRules(PayableCheckMapper mapper, PolicyValues policy, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    public List<String> rules() { return RULES; }

    @Override
    public long count(String rule) { return mapper.countCheck(rule, LocalDate.now(clock), days(), noticeDays()); }

    @Override
    public List<String> sample(String rule, int limit) { return mapper.check(rule, limit, LocalDate.now(clock), days(), noticeDays()); }

    private int noticeDays() { return policy.number(PolicyKey.SOURCING_INSPECTION_NOTICE_DUE_DAYS); }

    private int days() { return policy.number(PolicyKey.SOURCING_SUBCONTRACT_PAYMENT_DUE_DAYS); }
}
