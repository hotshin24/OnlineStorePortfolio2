package com.shop.common.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * 개인정보 암호화 키 (공통 결정 5번, 구현 결정 IM-23 A). 로컬·테스트는 환경 변수로 받는다(.env, 테스트 config/application.yml).
 * 키는 Base64로 쓴 32바이트. 버전은 1~255 (암호문 첫 바이트).
 *
 * @param encryptionKeys     AES-256-GCM 키, 버전 → 키. 옛 버전은 복호화에만 쓴다
 * @param encryptionVersion  새로 암호화할 때 쓰는 버전
 * @param hmacKeys           검색용 해시 HMAC 키, 버전(HASH_KEY_VER) → 키
 * @param hmacVersion        새로 계산할 때 쓰는 버전
 * @param ciHmacKey          CI 해시 전용 키. 원문이 없어 교체하지 않는다 (C-25)
 */
@ConfigurationProperties("shop.crypto")
public record CryptoProperties(Map<Integer, String> encryptionKeys, int encryptionVersion,
                               Map<String, String> hmacKeys, String hmacVersion, String ciHmacKey) {
}
