package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 표시 내용 이력 첫 버전 행 (PRD_STYLE_DISPLAY_CONTENT_HIST, PC-194 A·PC-300 A) */
public class DisplayHistInsert extends Audited {
    public Long styleDisplayContentHistId;
    public Long styleId;
    public Long styleColorId;
    public Long skuId;
    public String styleDisplayContentTypeCd;
    public int contentVer;
    public String contentJson;
    public byte[] contentHash;
    public int contentSchemaVer = 1;
    public String mediaEvidenceJson;
    public LocalDateTime displayStartAt;
    public String displayChangeReasonCd = "INITIAL_PUBLICATION";
    public String displayChangeReasonCn;   // 오기 정정·기타면 필수 (PC-199 A, 구현 IM-195 A)
    public String changedItemKeyJson;     // 직전 버전에서 바뀐 항목 키 (IM-194 A)
    public Long contentAuthorAdminUserId;
    public Long approvedByAdminUserId;      // 검수 승인 관리자 (PC-201 A, 구현 IM-178 A)
    public Long approvalStatusHistId;   // 근거 검수 상태 이력 (SYS_STATUS_HIST)
    public String itemNoticeGroupCd;
    public LocalDate noticeRegulationRevisionDt;
    public String sourceVersionRefJson;
}
