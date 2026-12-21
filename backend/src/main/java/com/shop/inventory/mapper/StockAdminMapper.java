package com.shop.inventory.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 관리자 재고 현황 조회 (구현 IM-504 A~IM-509 A, 관리자 재고 화면 ①). 개인정보가 없어 행은 칸 이름 그대로 Map으로 돌려준다 */
@Mapper
public interface StockAdminMapper {

    /** 목록 조건. 상품 조건이 없어도 받는다 (IM-505 A). warehouseIds가 null이면 전체 담당 */
    class Filter {
        public List<Long> warehouseIds;
        public Long brandId;
        public Long seasonId;
        public String categoryPath;
        public String styleNo;
        public String skuNo;
        public String barcodeNo;
        public List<String> saleStatuses;
        public List<String> grades;          // A, B, C
        public boolean gradeUnrated;         // 미산정 (STOCK_GRADE_EVALUATION_YM NULL)
        public String compositionTypeCd;
        public boolean soldOut;
        public boolean availableZero;
        public boolean manualSafety;
        public boolean inspectionPending;
        public boolean defective;
        public boolean hold;
        public boolean openException;
        public String sort;                  // ORDERABLE, SOLD_OUT, LAST_OUTBOUND, LAST_INBOUND
    }

    long countStocks(@Param("f") Filter f);

    Map<String, Object> sumStocks(@Param("f") Filter f);

    List<Map<String, Object>> findStocks(@Param("f") Filter f, @Param("offset") int offset, @Param("size") int size);

    Map<String, Object> findStock(@Param("stockId") long stockId);

    List<Map<String, Object>> findSkuStocks(@Param("skuId") long skuId, @Param("exceptStockId") long exceptStockId);

    List<Map<String, Object>> findLedger(@Param("stockId") long stockId, @Param("before") Long before, @Param("from") LocalDate from,
                                         @Param("to") LocalDate to, @Param("limit") int limit);

    List<Map<String, Object>> findCommitments(@Param("stockId") long stockId, @Param("statuses") List<String> statuses,
                                              @Param("before") Long before, @Param("limit") int limit);

    List<Map<String, Object>> findOpenTransfers(@Param("stockId") long stockId);

    List<Map<String, Object>> findCheckingExceptions(@Param("stockId") long stockId);

    /** 검색 칸 선택 목록 (관리자 05, 구현 IM-583 A): 번호·이름만. 사용 중지도 재고가 남을 수 있어 함께 주고 USE_YN으로 알린다 */
    List<Map<String, Object>> findBrandOptions();

    List<Map<String, Object>> findSeasonOptions();

    List<Map<String, Object>> findCategoryOptions();
}
