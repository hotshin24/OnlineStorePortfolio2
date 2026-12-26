package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 재고 예외 행 (대사·감시 신호 등록·다시 찾기·관리자 처리, 구현 IM-297 A·IM-298 A·IM-300 A) */
public class StockExceptionView extends Audited {
    public Long stockExceptionId;
    public String stockExceptionTypeCd;
    public Long stockId;
    public Long inboundPlanId;
    public Long warehouseId;
    public String stockExceptionStatusCd;
    public LocalDateTime detectedAt;
    public Long firstReconciliationRunId;
    public Long lastReconciliationRunId;
    public String reconciliationBucketCd;
    public LocalDate reconciliationDt;
    public Integer firstBookQty;
    public Integer firstComparedQty;
    public Integer firstDifferenceQty;
    public Integer lastBookQty;
    public Integer lastComparedQty;
    public Integer lastDifferenceQty;
    public Long processedByAdminUserId;
    public LocalDateTime processedAt;
    public String handlingCn;
    public long rowVer;
    /** 마지막으로 찾은 실행이 같은 대사의 최근 완료 실행보다 오래됐는지 (최근 대사에서 사라짐, IM-297 A) */
    public Boolean outdated;
    /** 대상 상품과 그 현재고의 지금 수량 (관리자 05, 구현 IM-584 A). 입고 예정 대상이면 도착 현재고. 목록·상세 조회만 채운다 */
    public Long targetStockId;
    public String warehouseNm;
    public Long skuId;
    public String skuNo;
    public String styleNo;
    public String styleNm;
    public String colorDisplayNm;
    public String sizeCd;
    public Integer normalQty;
    public Integer defectiveQty;
    public Integer reservedQty;
    public Integer allocatedQty;
    /** 피킹 결품으로 이미 뺀 수량 (정정 포함, 없으면 0). 확인 중이고 0보다 크면 피킹 결품 조정 완료로 닫는다 (STB-121). 목록·상세 조회만 채운다 */
    public Integer pickShortageQty;
}
