package com.shop.landedcost.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.landedcost.mapper.ReceiptCostMapper;
import com.shop.landedcost.mapper.ReceiptCostMapper.Filter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 입고 원가 조회 (4차, WC-407 A). 원가는 입고와 검수가 저절로 만들어 사람이 고치는 길이 없다 */
@Service
@Transactional(readOnly = true)
public class ReceiptCostQueryService {

    private final ReceiptCostMapper mapper;

    public ReceiptCostQueryService(ReceiptCostMapper mapper) { this.mapper = mapper; }

    public Map<String, Object> list(Filter f, int page, int size) {
        if (page < 1 || size < 1 || size > 100 || f.status() != null && !Set.of("PROVISIONAL", "CONFIRMED").contains(f.status())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 조건이 틀렸습니다.");
        return Map.of("page", page, "size", size, "totalCnt", mapper.count(f), "items", CamelRows.all(mapper.find(f, size, (long) (page - 1) * size)));
    }

    public List<Map<String, Object>> summary(String purchaseOrderNo) { return CamelRows.all(mapper.findSummary(purchaseOrderNo)); }
}
