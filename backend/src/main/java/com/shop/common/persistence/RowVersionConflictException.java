package com.shop.common.persistence;

/** 행 버전(ROW_VER) 조건부 UPDATE가 0행을 바꿨을 때: 다른 요청이 먼저 고쳤다. API는 409로 돌려준다. */
public class RowVersionConflictException extends RuntimeException {

    private final String table;
    private final Object id;

    public RowVersionConflictException(String table, Object id) {
        super(table + " " + id + " 행이 다른 요청에서 먼저 바뀌었습니다");
        this.table = table;
        this.id = id;
    }

    public String getTable() { return table; }
    public Object getId() { return id; }
}
