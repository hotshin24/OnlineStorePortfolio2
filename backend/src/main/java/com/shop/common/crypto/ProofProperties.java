package com.shop.common.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * 승인한 값이 뒤에 바뀌지 않았는지 확인하는 키 (WC-457 A). 개인정보 암호화 키나 검색용 해시의 키와 같은 값을 쓰지 않는다.
 *
 * @param keys    HMAC-SHA256 키, 버전 → Base64 32바이트. 옛 버전은 확인에만 쓴다. 비면 서버는 뜨지만 이 확인이 필요한 일은 503으로 막는다
 * @param version 새로 적을 때 쓰는 버전
 */
@ConfigurationProperties("shop.proof")
public record ProofProperties(Map<String, String> keys, String version) {}
