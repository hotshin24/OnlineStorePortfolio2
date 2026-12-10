package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 가격 이력 행 INSERT (IM-147 A). 복귀 행은 서버가 만든다 (PC-49 A) */
public class PriceHistInsert extends Audited {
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
    public int markdownRoundSn;
    public Long previousPriceHistId;
    /** 스타일 전체 특가 연장 복귀 행: 연장 대상 특가와 대체할 기존 복귀 행 (PC-281 A) */
    public Long extendedSalePriceHistId;
    public Long replacedRestorePriceHistId;
}
