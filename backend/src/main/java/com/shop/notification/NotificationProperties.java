package com.shop.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 알림 설정값 중 공통코드 정책 키가 없는 것 (구현 IM-568 A). 정책값은 {@link NotificationPolicy}.
 *
 * @param messageVendorCd 알림톡·문자 업체 코드 (구현 IM-549 A, 시드 업체 5 DEMO_MESSAGE)
 * @param emailVendorCd   이메일 업체 코드 (시드 업체 6 DEMO_EMAIL)
 * @param pageSize        배치가 한 번에 잡는 행 수
 */
@ConfigurationProperties("shop.notification")
public record NotificationProperties(String messageVendorCd, String emailVendorCd, int pageSize) {
}
