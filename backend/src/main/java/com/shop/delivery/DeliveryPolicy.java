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

    /** 사고의 기한이 이 일수 안이면 알린다: 택배사 통지, 보완 제출, 책임 소멸 (DC-221 A, CM-39 A) */
    public int accidentNoticeAlertDays() { return p.number(PolicyKey.DELIVERY_ACCIDENT_NOTICE_ALERT_DAYS); }
    public int accidentSupplementAlertDays() { return p.number(PolicyKey.DELIVERY_ACCIDENT_SUPPLEMENT_ALERT_DAYS); }
    public int accidentLiabilityAlertDays() { return p.number(PolicyKey.DELIVERY_ACCIDENT_LIABILITY_ALERT_DAYS); }

    /** 배송이 끝나지 않은 박스를 택배사에 다시 묻는 간격 (분, DC-274 B) */
    public int trackingInquiryIntervalMinutes() { return p.number(PolicyKey.DELIVERY_TRACKING_INQUIRY_INTERVAL); }

    /** 이 시간 동안 새 추적 기록이 없으면 추적 멈춤 (DC-275 B) */
    public int trackingStalledHours() { return p.number(PolicyKey.DELIVERY_TRACKING_STALLED_HOURS); }
}
