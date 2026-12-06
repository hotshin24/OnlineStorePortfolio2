package com.shop.delivery;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 배송 설정값 (IM-67 A).
 *
 * @param carrierVendorId 택배사 외부 업체 ID. 외부 업체 마스터 SYS_EXTERNAL_VENDOR가 1차 DDL 밖(IM-8 A)이라 FK 없이 설정값으로 넣는다.
 *                        테스트 데이터의 택배사 행(41)과 같은 값 [확인 필요: 택배사 계약, 외부 업체 시드]
 */
@ConfigurationProperties("shop.delivery")
public record DeliveryProperties(long carrierVendorId) {
}
