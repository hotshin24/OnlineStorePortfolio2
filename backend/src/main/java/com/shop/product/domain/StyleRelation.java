package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 연관 상품 한 줄 (PRD_STYLE_RELATION, PC-403 A). 이름 칸은 조회할 때만 찬다 */
public class StyleRelation extends Audited {
    public Long styleRelationId;
    public Long styleId;
    public Long styleColorId;
    public Long relatedStyleId;
    public Long relatedStyleColorId;
    public String relationTypeCd;
    public String relationTitleNm;
    public Integer sortSn;
    public LocalDateTime displayStartAt;
    public LocalDateTime displayEndAt;
    public String useYn;
    public Long registeredByAdminUserId;
    public Integer rowVer;

    public String styleNo;
    public String styleNm;
    public String colorCd;
    public String colorDisplayNm;
    public String relatedStyleNo;
    public String relatedStyleNm;
    public String relatedStageCd;
    public String relatedSaleStatusCd;
    public String relatedColorCd;
    public String relatedColorDisplayNm;
    public String relatedColorSaleStatusCd;
    public String registeredByAdminNm;
}
