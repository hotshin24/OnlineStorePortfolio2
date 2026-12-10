package com.shop.product.media;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 상품 미디어 파일 저장 (구현 IM-197 A).
 *
 * @param storage 저장소 구현. 지금은 로컬 폴더(local)만 있고 운영 클라우드 저장소는 배포 단계 [확인 필요]
 * @param root    로컬 저장 폴더 (MEDIA_URL은 이 아래 상대 경로)
 * @param maxImageBytes 이미지 한 파일 최대 바이트, maxVideoBytes 영상 한 파일 최대 바이트 (제안값 [확인 필요])
 */
@ConfigurationProperties("shop.product.media")
public record MediaProperties(String storage, String root, long maxImageBytes, long maxVideoBytes) {
}
