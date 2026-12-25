package com.shop.supply.service;

import com.shop.sourcing.service.SourcingCheckRules;
import com.shop.supply.mapper.SupplyMapper;
import com.shop.inventory.InventoryPolicy;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/** 운영자재 매일 검증 규칙. 생산·소싱 매일 검증이 함께 돌린다 */
@Component
public class SupplyCheckRules implements SourcingCheckRules {

    private final SupplyMapper mapper;
    private final InventoryPolicy policy;
    private final Clock clock;

    public SupplyCheckRules(SupplyMapper mapper, InventoryPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.clock = clock;
    }

    private LocalDateTime overdueBefore() { return LocalDateTime.now(clock).minusHours(policy.transferArrivalDueHours()); }

    @Override
    public List<String> rules() { return List.of("SUPPLY_LEDGER_SUM", "SUPPLY_USE_TYPE", "SUPPLY_REVERSAL", "SUPPLY_TRANSFER_QTY", "SUPPLY_TRANSFER_PAIR", "SUPPLY_DISPOSAL_LEDGER", "SUPPLY_PURCHASE_QTY", "SUPPLY_TRANSFER_OVERDUE"); }

    @Override
    public long count(String rule) { return mapper.countCheck(rule, overdueBefore()); }

    @Override
    public List<String> sample(String rule, int limit) { return mapper.check(rule, limit, overdueBefore()); }
}
