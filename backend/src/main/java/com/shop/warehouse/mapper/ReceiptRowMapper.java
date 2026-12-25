package com.shop.warehouse.mapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/** 한 행 저장·잠금 (4차 핵심). lock은 번호 순으로 잠근다 */
@Mapper
public interface ReceiptRowMapper {

    int insertReceipt(com.shop.warehouse.domain.ReceiptRow row);

    int updateReceipt(com.shop.warehouse.domain.ReceiptRow row);

    List<com.shop.warehouse.domain.ReceiptRow> lockReceipts(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertReceiptLine(com.shop.warehouse.domain.ReceiptLineRow row);

    int updateReceiptLine(com.shop.warehouse.domain.ReceiptLineRow row);

    List<com.shop.warehouse.domain.ReceiptLineRow> lockReceiptLines(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertReceiptInspection(com.shop.warehouse.domain.ReceiptInspectionRow row);

    int updateReceiptInspection(com.shop.warehouse.domain.ReceiptInspectionRow row);

    List<com.shop.warehouse.domain.ReceiptInspectionRow> lockReceiptInspections(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertReceiptInspectionLine(com.shop.warehouse.domain.ReceiptInspectionLineRow row);

    int updateReceiptInspectionLine(com.shop.warehouse.domain.ReceiptInspectionLineRow row);

    List<com.shop.warehouse.domain.ReceiptInspectionLineRow> lockReceiptInspectionLines(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertStockLot(com.shop.warehouse.domain.StockLotRow row);

    int updateStockLot(com.shop.warehouse.domain.StockLotRow row);

    List<com.shop.warehouse.domain.StockLotRow> lockStockLots(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertDeliveryReceipt(com.shop.warehouse.domain.DeliveryReceiptRow row);

    int updateDeliveryReceipt(com.shop.warehouse.domain.DeliveryReceiptRow row);

    List<com.shop.warehouse.domain.DeliveryReceiptRow> lockDeliveryReceipts(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);
}
