package com.shop.inventory.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 창고 이동·세트 풀기·되묶기 조회 (관리자 06, 구현 IM-589 A~IM-591 A). 개인정보가 없어 행은 칸 이름 그대로 Map으로 돌려준다 */
@Mapper
public interface StockMoveAdminMapper {

    /** 창고 이동 목록 조건. scopeIds가 null이면 전체 담당 */
    class TransferFilter {
        public List<Long> scopeIds;
        public String status;
        public Long fromWarehouseId;
        public Long toWarehouseId;
        public LocalDate plannedFrom;
        public LocalDate plannedTo;
        public String styleNo;
        public String skuNo;
        public boolean overdue;
        public boolean lossPending;
        /** 도착했는데 취소할지 기다릴지 정하지 않은 수량이 있음 (STB-109) */
        public boolean decisionPending;
        public LocalDateTime now;
    }

    /** 세트 처리 목록 조건. warehouseIds가 null이면 전체 담당 */
    class ConversionFilter {
        public List<Long> warehouseIds;
        public List<String> reasons;
        public String skuNo;
        public LocalDate from;
        public LocalDate to;
    }

    List<Map<String, Object>> findShortageOrders(@Param("ids") java.util.Collection<Long> orderItemIds);

    long countTransfers(@Param("f") TransferFilter f);

    List<Map<String, Object>> findTransfers(@Param("f") TransferFilter f, @Param("offset") int offset, @Param("size") int size);

    Map<String, Object> findTransfer(@Param("id") long id, @Param("now") LocalDateTime now);

    /** 이 이동에 걸렸던 주문 확보 (지금 입고 대기 + 실물 전환·양품 부족 해제로 끝난 것) */
    List<Map<String, Object>> findTransferCommitments(@Param("id") long id);

    List<Map<String, Object>> findTransferLedgers(@Param("id") long id);

    List<Map<String, Object>> findSetSkus();

    Map<String, Object> findSetSku(@Param("skuId") long skuId, @Param("warehouseId") long warehouseId);

    List<Map<String, Object>> findSetComponents(@Param("skuId") long skuId, @Param("warehouseId") long warehouseId);

    long countConversions(@Param("f") ConversionFilter f);

    List<Map<String, Object>> findConversions(@Param("f") ConversionFilter f, @Param("offset") int offset, @Param("size") int size);
}
