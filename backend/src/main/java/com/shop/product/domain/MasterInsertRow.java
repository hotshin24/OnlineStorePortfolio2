package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.util.LinkedHashMap;

/** 상품 마스터 행 INSERT (구현 IM-481 A). 테이블·컬럼 이름은 서비스의 허용 목록에서만 온다 */
public class MasterInsertRow extends Audited {
    public String table;
    public LinkedHashMap<String, Object> values = new LinkedHashMap<>();
    public Long id;
}
