package com.shop.sourcing.service;

import java.util.List;

/** 거래를 끝내지 못하게 막는 남은 일을 더하는 자리 (WC-437 A). 협력사 행을 FOR UPDATE로 잠근 트랜잭션에서 부른다 */
public interface SupplierOpenWork {

    /** kindCd 예: VENDOR_RETURN, UNPAID_LEDGER, SUPPLIER_PAYMENT. refNo는 화면에 보일 번호 */
    record Item(String kindCd, String refNo) {}

    List<Item> find(long supplierVendorId);
}
