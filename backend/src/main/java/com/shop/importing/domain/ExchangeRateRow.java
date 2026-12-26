package com.shop.importing.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 환율 1행 (SCM_EXCHANGE_RATE). 값은 고시한 숫자 그대로 (WC-413 A) */
public class ExchangeRateRow extends Audited {
    public Long exchangeRateId;
    public String currencyCd;
    public String exchangeRateTypeCd;
    public LocalDate applyStartDt;
    public LocalDate applyEndDt;
    public LocalDate rateNoticeDt;
    public BigDecimal exchangeRateVal;
    public Integer rateUnitQty;
    public String rateSourceCd;
    public String rateInputMethodCd;
    public Long correctedExchangeRateId;
    public String correctionReasonCn;
    public Long verifiedByAdminUserId;
    public LocalDateTime verifiedAt;
}
