package com.shop.common;

import com.shop.common.persistence.Audited;

/** 테스트용 행: 공통코드 그룹 CMM_CODE_GROUP (ROW_VER와 시스템 컬럼 6개가 있음). */
public class CodeGroupRow extends Audited {
    private Long codeGroupId;
    private String codeGroupCd;
    private String codeGroupNm;
    private String codeGroupEnglishNm;
    private String ownerDomainCd;
    private Integer rowVer;

    public Long getCodeGroupId() { return codeGroupId; }
    public void setCodeGroupId(Long v) { codeGroupId = v; }
    public String getCodeGroupCd() { return codeGroupCd; }
    public void setCodeGroupCd(String v) { codeGroupCd = v; }
    public String getCodeGroupNm() { return codeGroupNm; }
    public void setCodeGroupNm(String v) { codeGroupNm = v; }
    public String getCodeGroupEnglishNm() { return codeGroupEnglishNm; }
    public void setCodeGroupEnglishNm(String v) { codeGroupEnglishNm = v; }
    public String getOwnerDomainCd() { return ownerDomainCd; }
    public void setOwnerDomainCd(String v) { ownerDomainCd = v; }
    public Integer getRowVer() { return rowVer; }
    public void setRowVer(Integer v) { rowVer = v; }
}
