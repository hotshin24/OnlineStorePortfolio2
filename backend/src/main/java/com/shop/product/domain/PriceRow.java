package com.shop.product.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 가격 이력 행 1개와 그 요청의 상태·결재 근거 (가격 반영 배치, IM-139 A). 배치가 바꾼 값은 같은 트랜잭션 안에서 이 객체에도 적는다 */
public class PriceRow {
    public Long priceHistId;
    public Long priceChangeRequestId;
    public Long styleId;
    public Long styleColorId;
    public Long skuId;
    public String priceRowTypeCd;
    public BigDecimal listPriceAmt;
    public BigDecimal salePriceAmt;
    public BigDecimal extraPriceAmt;
    public LocalDateTime applyStartAt;
    public LocalDateTime applyEndAt;
    public String priceChangeReasonCd;
    public Long extendedSalePriceHistId;
    public Long replacedRestorePriceHistId;
    /** 마지막으로 종료 일시를 바꾼 요청 (종료 변경 겹쳐쓰기 판정, PC-184 A) */
    public Long applyEndChangeRequestId;
    public Long previousPriceHistId;
    public int markdownRoundSn;
    public LocalDateTime appliedAt;
    public LocalDateTime endedAt;
    public LocalDateTime revokedAt;
    public String priceRevocationReasonCd;
    public Long supersededByPriceHistId;

    // 요청
    public String requestStatusCd;
    public String approvalStatusCd;
    public Long approvalDecidedByAdminUserId;
    public String approvalBasisJson;
    public Integer requestDefaultDiscountLimitRt;

    public boolean isList() { return "LIST_PRICE".equals(priceRowTypeCd); }
    public boolean isSale() { return "SALE_PRICE".equals(priceRowTypeCd); }
    public boolean isExtra() { return "SKU_EXTRA_PRICE".equals(priceRowTypeCd); }

    /** 반영할 수 있는 요청: 요청 완료이고 결재가 필요 없거나 승인됨. 작성 중·결재 대기·반려·기한 경과는 반영하지 않는다 */
    public boolean reflectable() {
        return "REQUESTED".equals(requestStatusCd) && ("NOT_REQUIRED".equals(approvalStatusCd) || "APPROVED".equals(approvalStatusCd));
    }

    /** 반영 전이고 철회되지 않은 행 */
    public boolean waiting() {
        return appliedAt == null && revokedAt == null;
    }

    /** 반영됐고 끝나지 않은 행 (지금 캐시가 가리키는 행) */
    public boolean active() {
        return appliedAt != null && endedAt == null;
    }

    public BigDecimal amount() {
        return isList() ? listPriceAmt : isSale() ? salePriceAmt : extraPriceAmt;
    }
}
