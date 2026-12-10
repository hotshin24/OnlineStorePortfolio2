package com.shop.product.media;

/** 미디어 파일 저장소 어댑터 (IM-197 A). 결제 PgClient·택배 CarrierClient와 같은 방식 */
public interface MediaStorage {

    /** 저장 결과: 저장소 상대 경로와 객체 버전(버전 관리가 없으면 NULL) */
    record Stored(String path, String objectVersion) {}

    Stored put(String path, byte[] bytes);
}
