package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 판매 상태·출시 전 취소·승인 전 삭제·세트 구성 (구현 IM-265 A~IM-276 A)이 쓰는 행. 행위자 칸은 AuditInterceptor가 채운다 */
public final class LifecycleRows {

    private LifecycleRows() {}

    /** 스타일·컬러·SKU 판매 상태 전이 (조건부 UPDATE: 지금 상태 = fromCd) */
    public static class SaleStatus extends Audited {
        public long id;
        public String fromCd;
        public String toCd;
        public LocalDateTime at;
        public LocalDateTime discontinuedAt;
        public String discontinuationReasonCd;
    }

    /** 출시 전 취소 (IM-269 A) */
    public static class Drop extends Audited {
        public long styleId;
        public String fromStageCd;
        public String reasonCd;
        public LocalDateTime at;
        public boolean cancelInspection;
    }

    /** 재사용 금지 값 (SYS_RETIRED_KEY, IM-270 A) */
    public static class Reserved extends Audited {
        public Long retiredKeyId;
        public String retiredKeyTypeCd;
        public String retiredKeyVal;
        public String sourceTableNm;
        public long sourceRowId;
        public String retirementReasonCd;
        public LocalDateTime sourceCreatedAt;
    }

    /** 세트 구성 행 (IM-273 A). 구성 칸 4개 + 표시·작업 기준 칸 */
    public static class SetComponent extends Audited {
        public long setSkuId;
        public long componentSkuId;
        public int componentQty;
        public int pieceSn;
        public String componentRoleCd;
        public String breakdownLabelActionCd;
        public String breakdownLabelPositionCn;
        public String repackLabelActionCd;
        public Integer breakdownWorkSortSn;
        public Integer repackWorkSortSn;
        public String breakdownWorkInstructionCn;
        public String repackWorkInstructionCn;
        public String componentDisplayNm;
        public Integer componentDisplaySortSn;
        public String componentPurchaseLinkYn;
        public String setPurchaseLinkYn;
        public Long componentPreviewStyleMediaId;
        /** 구성 칸이 바뀌어 확인을 비울지 */
        public boolean clearVerification;
    }

    /** 세트 풀기·되묶기 사용 기록 (구현 IM-279 A, IM-280 A): 누적 증감(0 미만이면 CHECK가 막음) */
    public static class ComponentUse extends Audited {
        public long setSkuId;
        public long componentSkuId;
        public int breakdownDelta;
        public int repackDelta;
        public boolean use;
        public LocalDateTime at;
    }

    /** 구성 확인 (조건부 UPDATE) */
    public static class Verify extends Audited {
        public long setSkuId;
        public long adminId;
        public LocalDateTime at;
    }
}
