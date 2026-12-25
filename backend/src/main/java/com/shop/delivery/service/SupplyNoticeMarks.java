package com.shop.delivery.service;

import com.shop.common.persistence.Audited;
import com.shop.delivery.mapper.DeliveryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 공급 곤란을 고객에게 알린 때를 결품이 난 출고 요청에도 남긴다 (전자상거래법 15조 2항, STB-79). 부르는 쪽이 주문 행을 잠근다 */
@Service
public class SupplyNoticeMarks {

    private final DeliveryMapper mapper;

    public SupplyNoticeMarks(DeliveryMapper mapper) { this.mapper = mapper; }

    /** 알림이 여러 번이면 가장 늦은 때 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void notified(long orderItemId, LocalDateTime at) { mapper.markSupplyDifficultyNotified(orderItemId, at, new Audited() {}); }
}
