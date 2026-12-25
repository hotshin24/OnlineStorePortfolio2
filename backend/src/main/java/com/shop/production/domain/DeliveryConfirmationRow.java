package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 납기 확인 기록. 고치거나 지우지 않고 다음 순번을 더한다 (4차, WC-415 A) */
public class DeliveryConfirmationRow extends Audited {
    public Long deliveryConfirmationId;
    public Long inboundPlanId;
    public Integer confirmationSn;
    public LocalDateTime confirmedAt;
    public LocalDate confirmedDueDt;
    public LocalDate previousDueDt;
    public Integer confirmedQty;
    public String delayReasonCd;
    public String delayReasonCn;
    public LocalDate nextCheckDt;
    public Long confirmedByAdminUserId;
    public String confirmationChannelCd;
    public String evidenceFileUrl;
    public LocalDateTime planAppliedAt;
}
