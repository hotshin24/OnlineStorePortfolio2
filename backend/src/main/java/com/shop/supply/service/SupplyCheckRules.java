package com.shop.supply.service;

import com.shop.sourcing.service.SourcingCheckRules;
import com.shop.supply.mapper.SupplyMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/** 운영자재 매일 검증 규칙. 생산·소싱 매일 검증이 함께 돌린다 */
@Component
public class SupplyCheckRules implements SourcingCheckRules {

    private final SupplyMapper mapper;

    public SupplyCheckRules(SupplyMapper mapper) { this.mapper = mapper; }

    @Override
    public List<String> rules() { return List.of("SUPPLY_LEDGER_SUM", "SUPPLY_USE_TYPE", "SUPPLY_REVERSAL"); }

    @Override
    public long count(String rule) { return mapper.countCheck(rule); }

    @Override
    public List<String> sample(String rule, int limit) { return mapper.check(rule, limit); }
}
