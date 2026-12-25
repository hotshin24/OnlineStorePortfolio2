package com.shop.product.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 잠근 스타일 행의 가격 판정 값 */
public class StylePriceLock {
    public Long styleId;
    public BigDecimal listPriceAmt;
    /** 스타일 지정 최대 할인율 (%), NULL이면 요청 당시 회사 기본 */
    public Integer discountLimitRt;
    /** 지나면 회사 기본 한도 (STB-123) */
    public LocalDateTime discountLimitApplyEndAt;
    public Long responsibleMdAdminUserId;
}
