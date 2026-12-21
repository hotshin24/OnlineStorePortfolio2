package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 재고 예외 INV_STOCK_EXCEPTION 중 결품이 만드는 현장 발견 행 (IM-84 A, 7-7 A). 대사 수량 칸(장부·비교·차이)은 대사 유형만 채우므로
 * (CK_INV_STOCK_EXCEPTION_RECON_COLUMNS) 결품 수량과 결품 처리 키는 처리 내용에 적는다. 정상 수량은 바꾸지 않고 실사 조정은 담당자가 한다.
 */
public class StockExceptionRow extends Audited {
    public Long stockExceptionId;
    public long stockId;
    public LocalDateTime detectedAt;
    public String handlingCn;
    public long rowVer;
    /** 처리 관리자 (조정 완료로 만드는 이동 중 분실 정리, 구현 IM-287 A) */
    public Long processedByAdminUserId;
}
