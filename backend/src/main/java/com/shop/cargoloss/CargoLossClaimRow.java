package com.shop.cargoloss;

import com.shop.common.persistence.Audited;

/** 해외 운송 손실 청구 1행 (SCM_CARGO_LOSS_CLAIM). 받은 금액 두 칸은 정산 서버가 원장에서 세어 적으므로 여기서 쓰지 않는다 */
public class CargoLossClaimRow extends Audited {
    public Long cargoLossClaimId;
    public String cargoLossClaimNo;
    public Long cargoShipmentId;
    public String lossClaimTypeCd;
    public Long counterpartyVendorId;
    public String lossItemJson;
    public java.time.LocalDate lossConfirmedDt;
    public String currencyCd;
    public java.math.BigDecimal claimForeignAmt;
    public java.math.BigDecimal claimExchangeRateVal;
    public java.math.BigDecimal claimKrwAmt;
    public java.math.BigDecimal acceptedForeignAmt;
    public String lossClaimStatusCd;
    public java.time.LocalDate claimDueDt;
    public String claimDueBasisCn;
    public java.time.LocalDate submittedDt;
    public String counterpartyClaimNo;
    public java.time.LocalDate decidedDt;
    public String decisionReasonCn;
    public String evidenceJson;
    public Long requestedByAdminUserId;
    public java.time.LocalDateTime requestedAt;
    public Long approvedByAdminUserId;
    public java.time.LocalDateTime approvedAt;
    public java.time.LocalDateTime closedAt;
    public String closeReasonCn;
    public Long responsibleAdminUserId;
    public Long rowVer;
}
