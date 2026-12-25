package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 협력사 지급 계좌 1행 = 한 계좌의 한 버전 (SCM_SUPPLIER_BANK_ACCOUNT, WC-428 C). 등록한 뒤 순번, 버전, 통화, 은행, 번호, 예금주를 고치는 문장은 없다 */
public class SupplierBankAccountRow extends Audited {
    public Long supplierBankAccountId;
    public Long supplierVendorId;
    public Integer accountSn;
    public Integer accountVer;
    public String currencyCd;
    public String bankCd;
    public String bankIdentifierCd;
    public byte[] accountNumberEnc;
    public String maskedAccountNo;
    public byte[] accountNumberHash;
    public String hashKeyVer;
    public String accountHolderNm;
    public String accountHolderDifferenceReasonCn;
    public String supplierBankAccountStatusCd;
    public LocalDateTime applyStartAt;
    public LocalDateTime applyEndAt;
    public LocalDateTime changeRequestedAt;
    public String changeReasonCn;
    public String verificationMethodCd;
    public String verificationContactSourceCd;
    public LocalDateTime verificationContactConfirmedAt;
    public String maskedVerificationContactNo;
    public Long verifiedByAdminUserId;
    public LocalDateTime verifiedAt;
    public String verificationResultCn;
    public Long registeredByAdminUserId;
    public Long approvedByAdminUserId;
    public LocalDateTime approvedAt;
    public String statusChangeReasonCn;
    public LocalDate piiRetentionEndDt;
    public LocalDateTime piiPurgedAt;
    public long rowVer;
}
