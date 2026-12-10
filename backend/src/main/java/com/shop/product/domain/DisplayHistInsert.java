package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 표시 내용 이력 첫 버전 행 (PRD_DISPLAY_CONTENT_HIST, PC-194 A·PC-300 A) */
public class DisplayHistInsert extends Audited {
    public Long displayContentHistId;
    public Long styleId;
    public Long styleColorId;
    public Long skuId;
    public String displayContentTypeCd;
    public int contentVersionNo;
    public String contentJson;
    public byte[] contentHash;
    public int contentSchemaVer = 1;
    public String mediaEvidenceJson;
    public LocalDateTime displayStartAt;
    public String displayChangeReasonCd = "INITIAL_PUBLICATION";
    public Long contentAuthorAdminId;
    public String itemNoticeGroupCd;
    public LocalDate noticeRegulationRevisionDt;
    public String sourceVersionRefsJson;
}
