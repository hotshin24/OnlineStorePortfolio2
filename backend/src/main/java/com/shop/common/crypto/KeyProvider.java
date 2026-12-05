package com.shop.common.crypto;

import javax.crypto.SecretKey;
import java.util.List;

/** 암호화·HMAC 키를 주는 곳 (IM-23 A). 지금은 설정값 구현 하나이고, 운영 KMS 봉투 암호화 구현은 배포 단계에 바꿔 끼운다. */
public interface KeyProvider {

    int currentEncryptionVersion();

    SecretKey encryptionKey(int version);

    String currentHmacVersion();

    SecretKey hmacKey(String version);

    /** 조회할 때 쓰는 HMAC 버전 목록(지금 버전 먼저). 키 교체 기간에는 두 키로 모두 찾는다 (C-25). */
    List<String> hmacVersions();

    SecretKey ciHmacKey();
}
