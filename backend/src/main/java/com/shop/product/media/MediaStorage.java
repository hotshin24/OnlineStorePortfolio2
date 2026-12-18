package com.shop.product.media;

/** 미디어 파일 저장소 어댑터 (IM-197 A). 결제 PgClient·택배 CarrierClient와 같은 방식 */
public interface MediaStorage {

    /** 저장 결과: 저장소 상대 경로와 객체 버전(버전 관리가 없으면 NULL) */
    record Stored(String path, String objectVersion) {}

    Stored put(String path, byte[] bytes);

    /** 파일 삭제 (승인 전 스타일 삭제의 커밋 뒤, 구현 IM-271 A). 없으면 아무것도 안 함 */
    void delete(String path);

    /** 파일 읽기 (가격 변경 엑셀 원본 내려받기, 구현 IM-779 A) */
    default byte[] read(String path) {
        throw new UnsupportedOperationException("이 저장소는 읽기를 지원하지 않습니다.");
    }
}
