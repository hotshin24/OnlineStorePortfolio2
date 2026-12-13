package com.shop.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 관리자 알림 발송 조회 기간 (구현 IM-476 A). 회원번호로 찾을 때 기본 30일·최대 92일 [확인 필요], 주문번호로 찾으면 기간 없음.
 */
@ConfigurationProperties("shop.notification.query")
public record NotificationQueryProperties(int defaultDays, int maxDays, int maxPageSize) {
}
