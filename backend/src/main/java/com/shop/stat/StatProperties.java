package com.shop.stat;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 통계 조회 설정 (구현 IM-222 A). 값은 제안값 [확인 필요].
 *
 * @param maxSalesDays     매출 화면 한 번에 고르는 최대 일수
 * @param maxMemberDays    회원 화면 최대 일수
 * @param maxProductDays   상품 판매 순위 최대 일수
 * @param productLimitMax  상품 판매 순위 최대 행 수
 */
@ConfigurationProperties("shop.stat")
public record StatProperties(int maxSalesDays, int maxMemberDays, int maxProductDays, int productLimitMax) {
}
