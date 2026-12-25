package com.shop.delivery;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

/** 배송 정책값. 공통코드에서 읽고 화면에서 바꾸면 최대 1분 안에 반영된다 (구현 IM-570 A) */
@Component
public class DeliveryPolicy {

    private final PolicyValues p;

    public DeliveryPolicy(PolicyValues p) {
        this.p = p;
    }

    /** 박스의 상품 값 합계가 이 금액을 넘으면 신고 가액을 적는다 (원, DECLARED_VALUE_THRESHOLD, DC-10 B) */
    public long declaredValueThreshold() { return p.amount(PolicyKey.DELIVERY_DECLARED_VALUE_THRESHOLD); }

    /** 회수에 실패한 뒤 다시 접수하는 횟수. 처음 접수는 세지 않는다 (PICKUP_RETRY_MAX, DC-267 A) */
    public int pickupRetryMax() { return p.number(PolicyKey.DELIVERY_PICKUP_RETRY_MAX); }

    /** 출고 누락 재발송의 내부 목표 출고 영업일 수 (DC-233 A) */
    public int missingReshipTargetDays() { return p.number(PolicyKey.DELIVERY_TARGET_DAYS_MISSING_RESHIP); }

    /** 비주문 출고의 내부 목표 출고 영업일 수. 등록할 때 날짜를 고르면 그 날짜가 먼저다 (DC-235 B) */
    public int nonOrderTargetDays() { return p.number(PolicyKey.DELIVERY_TARGET_DAYS_NON_ORDER); }
}
