package com.shop.display.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** PRM_SEARCH_DICTIONARY 한 행 */
public class DictionaryRow extends Audited {
    public Long searchDictionaryId;
    public String dictionaryTypeCd;
    public String keywordVal;
    public String normalizedKeywordVal;
    public String targetKeywordJson;
    public String bidirectionalYn = "N";
    public String blockedReasonCd;
    public String matchMethodCd;
    public String exceptionKeywordJson;
    public String searchAppliedYn = "N";
    public String reviewAppliedYn = "N";
    public String qnaAppliedYn = "N";
    public String inquiryAppliedYn = "N";
    public int sortSn;
    public LocalDateTime displayStartAt;
    public LocalDateTime displayEndAt;
    public String dictionaryStatusCd;
    public LocalDateTime statusChangedAt;
    public String registrationReasonCn;
    public Long registeredByAdminUserId;
    public LocalDateTime impactCheckedAt;
    public Integer impactCheckedCnt;
    public Integer impactMatchedCnt;
    public Long reviewedByAdminUserId;
    public LocalDateTime reviewedAt;
    public String rejectionReasonCn;
    public Long previousSearchDictionaryId;
    public int rowVer;
    /** 읽을 때만: 관리자 이름 */
    public String registeredByAdminNm;
    public String reviewedByAdminNm;
}
