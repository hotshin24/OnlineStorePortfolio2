package com.shop.order;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 주문 정책값 (구현 IM-568 A). 값은 공통코드 ORDER_POLICY에서 읽고 화면에서 바꾸면 최대 1분 안에 반영된다 (IM-570 A).
 * 범위는 공통코드 허용 최소·최대가 막는다 (CM-56 A). 자동 구매 확정 하한 7일도 그 범위다.
 * 정책 키가 없는 값(조회 시작일 5년)만 설정 파일 shop.order.list-max-start-years에서 읽는다.
 */
@Component
public class OrderPolicy {

    private final PolicyValues p;
    private final int listMaxStartYears;

    public OrderPolicy(PolicyValues p, @Value("${shop.order.list-max-start-years:5}") int listMaxStartYears) {
        this.p = p;
        this.listMaxStartYears = listMaxStartYears;
    }

    /** 회원 장바구니 줄 수 상한 (CART_MEMBER_MAX_ROWS, OC-369 A) */
    public int cartMemberMaxRows() { return p.number(PolicyKey.ORDER_CART_MEMBER_MAX_ROWS); }

    /** 기본 배송비 (원, BASE_DELIVERY_FEE, CM-36 A) */
    public long baseDeliveryFee() { return p.amount(PolicyKey.ORDER_BASE_DELIVERY_FEE); }

    /** 단순 변심 반품 배송비 편도 (원, RETURN_DELIVERY_FEE, OC-94 A) */
    public long returnDeliveryFee() { return p.amount(PolicyKey.ORDER_RETURN_DELIVERY_FEE); }

    /** 몰 전체 무료배송 기준 금액 (원, FREE_SHIPPING_THRESHOLD) */
    public Long freeShippingThreshold() { return p.amount(PolicyKey.ORDER_FREE_SHIPPING_THRESHOLD); }

    /** 통합 결제창 공통 결제 기한 (PAYMENT_DUE_DEFAULT, CM-41 A) */
    public Duration paymentDueDefault() { return p.duration(PolicyKey.ORDER_PAYMENT_DUE_DEFAULT); }

    /** 고른 결제 수단의 결제 기한 (PAYMENT_DUE_CARD·PAYMENT_DUE_EASY_PAY, CM-41 A, 구현 IM-963 A). 2차 수단은 그 수단을 열 때 더한다 */
    public Duration paymentDue(String paymentMethodCd) {
        return p.duration(switch (paymentMethodCd) {
            case "CARD" -> PolicyKey.ORDER_PAYMENT_DUE_CARD;
            case "EASY_PAY" -> PolicyKey.ORDER_PAYMENT_DUE_EASY_PAY;
            default -> throw new IllegalArgumentException("결제 기한 정책값이 없는 결제 수단: " + paymentMethodCd);
        });
    }

    /** 고객 주문 목록 기본 조회 개월 (ORDER_LIST_DEFAULT_PERIOD, CM-37 A) */
    public int listDefaultMonths() { return p.number(PolicyKey.ORDER_LIST_DEFAULT_PERIOD); }

    /** 고객 주문 목록 한 번에 조회할 수 있는 최대 개월 (ORDER_LIST_MAX_PERIOD, CM-45 A) */
    public int listMaxMonths() { return p.number(PolicyKey.ORDER_LIST_MAX_PERIOD); }

    /** 조회 시작일이 오늘에서 몇 년 안이어야 하는지 (CM-45 A, 설정값) */
    public int listMaxStartYears() { return listMaxStartYears; }

    /** 자동 구매 확정 일수 (AUTO_PURCHASE_CONFIRM_DAYS 7~30, IM-110 A) */
    public int autoPurchaseConfirmDays() { return p.number(PolicyKey.ORDER_AUTO_PURCHASE_CONFIRM_DAYS); }

    /** 최소 결제 금액 (원, MIN_PAYMENT_AMOUNT, 3-8 C, CM-43 A) */
    public long minPaymentAmount() { return p.amount(PolicyKey.ORDER_MIN_PAYMENT_AMOUNT); }

    /** 재판매 의심 기준: 같은 스타일 합계 수량 (RESALE_DETECT_QTY, CM-44 A) */
    public int resaleDetectQty() { return p.number(PolicyKey.ORDER_RESALE_DETECT_QTY); }

    /** 재판매 의심 기준: 합산하는 일수 (RESALE_DETECT_PERIOD, CM-44 A) */
    public int resaleDetectDays() { return p.number(PolicyKey.ORDER_RESALE_DETECT_PERIOD); }

    /** 결제 만료 주문 보관 일수 (EXPIRED_ORDER_RETENTION 30일, CM-42 A, 화면 수정 불가 IM-571 B) */
    public int expiredOrderRetentionDays() { return p.number(PolicyKey.ORDER_EXPIRED_ORDER_RETENTION); }
}
