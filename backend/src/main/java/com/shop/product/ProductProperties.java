package com.shop.product;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 상품 정책값. 공통코드 상품 정책 그룹(PRODUCT_POLICY)을 DB에서 읽기 전까지 설정값으로 둔다.
 *
 * @param noticeRegulationRevisionDt 적용 상품정보제공고시 개정 시행일. 고시 첫 버전 행의 NOTICE_REGULATION_REVISION_DT (PC-202 A). 값 [확인 필요] (IM-174 A)
 * @param maxDiscountRateDefault 회사 기본 최대 할인율 (%) MAX_DISCOUNT_RATE_DEFAULT. 스타일 MAX_DISCOUNT_RT가 NULL일 때 (PC-35 A). 값 [확인 필요] (IM-150 A)
 */
@ConfigurationProperties("shop.product")
public record ProductProperties(int maxDiscountRateDefault, java.time.LocalDate noticeRegulationRevisionDt) {
}
