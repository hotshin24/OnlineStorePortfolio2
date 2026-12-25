package com.shop.sourcing.mapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/** 한 행 저장·잠금 (4차 핵심). lock은 번호 순으로 잠근다 */
@Mapper
public interface SourcingRowMapper {

    int insertSupplier(com.shop.sourcing.domain.SupplierRow row);

    int updateSupplier(com.shop.sourcing.domain.SupplierRow row);

    List<com.shop.sourcing.domain.SupplierRow> lockSuppliers(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertPurchaseOrder(com.shop.sourcing.domain.PurchaseOrderRow row);

    int updatePurchaseOrder(com.shop.sourcing.domain.PurchaseOrderRow row);

    List<com.shop.sourcing.domain.PurchaseOrderRow> lockPurchaseOrders(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertPurchaseOrderLine(com.shop.sourcing.domain.PurchaseOrderLineRow row);

    int updatePurchaseOrderLine(com.shop.sourcing.domain.PurchaseOrderLineRow row);

    List<com.shop.sourcing.domain.PurchaseOrderLineRow> lockPurchaseOrderLines(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertPurchaseOrderChange(com.shop.sourcing.domain.PurchaseOrderChangeRow row);

    int updatePurchaseOrderChange(com.shop.sourcing.domain.PurchaseOrderChangeRow row);

    List<com.shop.sourcing.domain.PurchaseOrderChangeRow> lockPurchaseOrderChanges(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertPurchaseOrderDocument(com.shop.sourcing.domain.PurchaseOrderDocumentRow row);

    /** 작성 중인 판만 고친다. 0이면 이미 발급한 판 (WC-406 A) */
    int updatePurchaseOrderDocumentDraft(com.shop.sourcing.domain.PurchaseOrderDocumentRow row);

    List<com.shop.sourcing.domain.PurchaseOrderDocumentRow> lockPurchaseOrderDocuments(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);
}
