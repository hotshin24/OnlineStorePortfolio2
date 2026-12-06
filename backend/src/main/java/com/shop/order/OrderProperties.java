package com.shop.order;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 주문 정책값. 공통코드 정책 그룹 시드가 생기면 그 값을 읽게 바꾼다 (재고 IM-42 A와 같은 방식).
 *
 * @param baseDeliveryFee       기본 배송비 (원). 정책값이 없어 제안값 [확인 필요] (IM-48 A)
 * @param returnDeliveryFee     주문 당시 단순 변심 반품 배송비 편도 (원) [확인 필요] (OC-94 A)
 * @param freeShippingThreshold 몰 전체 무료배송 기준 금액 (ORDER_POLICY FREE_SHIPPING_THRESHOLD [예]). null이면 기준 없음
 * @param paymentDueDefault     통합 결제창 공통 결제 기한 (ORDER_POLICY PAYMENT_DUE_DEFAULT, 값 [미정]이라 제안값, IM-49 A)
 * @param listDefaultMonths     고객 주문 목록 기본 조회 기간 (OC-90 A "기본 조회는 최근 3개월")
 */
@ConfigurationProperties("shop.order")
public record OrderProperties(long baseDeliveryFee, long returnDeliveryFee, Long freeShippingThreshold,
                              Duration paymentDueDefault, int listDefaultMonths) {
}
