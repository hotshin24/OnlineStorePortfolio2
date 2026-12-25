package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 컬러 기준 견본 1장 (4차, WC-415 A) */
public class ColorSwatchRow extends Audited {
    public Long colorSwatchId;
    public String swatchNo;
    public Long colorId;
    public Integer colorStandardVer;
    public LocalDate madeDt;
    public LocalDate lastVerifiedDt;
    public LocalDate nextVerificationDueDt;
    public String swatchStatusCd;
    public String storageLocationDesc;
    public Long lentVendorId;
    public LocalDateTime lentAt;
    public LocalDate returnDueDt;
    public LocalDateTime disposedAt;
    public String disposalReasonCn;
    public Long rowVer;
}
