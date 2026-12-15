package com.shop.delivery;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 배송 설정값 (IM-67 A).
 *
 * @param carrierVendorId         택배사 외부 업체 ID. 외부 업체 마스터 SYS_EXTERNAL_VENDOR가 1차 DDL 밖(IM-8 A)이라 FK 없이 설정값으로 넣는다.
 *                                테스트 데이터의 택배사 행(41)과 같은 값 [확인 필요: 택배사 계약, 외부 업체 시드]
 * @param carrierNm               고객 화면에 보일 택배사 이름. 외부 업체 마스터가 1차 DDL 밖이라 데모 상수 (구현 IM-511 A)
 * @param carrierTrackingUrl      택배사 배송 조회 주소. {trackingNo} 자리에 송장번호를 넣는다. 데모 상수 (구현 IM-511 A)
 * @param missingReshipTargetDays 출고 누락 재발송의 내부 목표 출고 영업일 수. 원인 코드 MISSING_RESHIP의 ATTR1 정책값이 [미정]이라
 *                                설정값 2 [확인 필요] (IM-135 A)
 */
@ConfigurationProperties("shop.delivery")
public record DeliveryProperties(long carrierVendorId, int missingReshipTargetDays, String carrierNm, String carrierTrackingUrl) {
}
