package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 재고 등급 기준의 "등급 없음" 버전 1행 (재고 IC-309 A~IC-315 A·IC-449 A~IC-463 A, 구현 IM-632 A). 산정 규칙·자동 계산 칸은 A·B·C 전용이라 담지 않는다 */
public class GradeStandardRow extends Audited {
    public Long gradeStandardId;
    public String gradeNm;
    public int sortSn;
    public LocalDate applyStartDt, applyEndDt;
    public String useYn;
    public int safetyQty;
    public Integer reorderQty;
    public int storageSafetyQty;
    public Integer storageReorderQty;
    public Integer noOutboundReviewDayCnt;
    public Long previousId;
    public String reasonCd, reasonCn;
    public Long approvedByAdminUserId;
    public LocalDateTime approvedAt;
    public LocalDate reviewDueDt;
    public LocalDateTime defaultsAppliedAt;
}
