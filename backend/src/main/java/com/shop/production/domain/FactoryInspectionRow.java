package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 공장 출고 전 검품. 고치지 않고 다음 순번을 더한다 (4차, WC-415 A) */
public class FactoryInspectionRow extends Audited {
    public Long factoryInspectionId;
    public Long purchaseOrderId;
    public Integer inspectionSn;
    public String factoryInspectionKindCd;
    public LocalDateTime inspectedAt;
    public String inspectionPlaceCn;
    public String inspectorTypeCd;
    public Long inspectorAdminUserId;
    public Long inspectionAgencyVendorId;
    public String aqlLevelVal;
    public Integer sampleQty;
    public Integer defectQty;
    public String factoryInspectionJudgmentCd;
    public String defectTypeJson;
    public String photoJson;
    public String memoCn;
}
