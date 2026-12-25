package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 미성년 주문의 근거: 동의, 한도, 이 주문 전 그 달 사용액, 취소권 고지 (ORD_ORDER_SUPPLEMENT) */
public class MinorSupplementRow extends Audited {
    public long orderId;
    public LocalDate adulthoodDt;
    public Long legalGuardianConsentId;
    public Long guardianMonthlyLimitAmt;
    public long monthUsedBeforeOrderAmt;
    public LocalDateTime notifiedAt;
}
