package com.shop.common.persistence;

/** 행 ID 하나로 UPDATE하는 매퍼 인자. 수정 3개는 AuditInterceptor가 채운다 */
public class IdRow extends Audited {
    private final long id;

    public IdRow(long id) {
        this.id = id;
    }

    public long getId() {
        return id;
    }
}
