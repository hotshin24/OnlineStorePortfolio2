package com.shop.common.persistence;

/**
 * 행 버전 낙관적 잠금. ROW_VER가 있는 테이블의 화면 수정 UPDATE는 매퍼에서
 * {@code SET …, ROW_VER = ROW_VER + 1 WHERE <PK> = #{id} AND ROW_VER = #{rowVer}} 로 쓰고, 바뀐 행 수를 여기에 넘긴다.
 * 상태 전이 UPDATE의 "이전 상태" 조건(배송 DC-174 A, 결제 3-5 C)도 같은 방식으로 0행이면 거절한다.
 */
public final class RowVersions {

    private RowVersions() {}

    public static void requireUpdated(int updatedRows, String table, Object id) {
        if (updatedRows == 0) throw new RowVersionConflictException(table, id);
        if (updatedRows > 1) throw new IllegalStateException(table + " " + id + " 조건부 UPDATE가 " + updatedRows + "행을 바꿈");
    }
}
