package com.shop.display.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 고객 메뉴와 그 조건 (PM-401 A) */
public final class MenuRows {

    private MenuRows() {}

    public static class Menu extends Audited {
        public Long displayCategoryId;
        public String depth1Cd;
        public String depth2Cd;
        public String depth3Cd;
        public String displayCategoryPathKeyVal;
        public String parentPathKeyVal;
        public String displayCategoryNm;
        public String displayCategoryEnNm;
        public int sortSn;
        public String defaultSortMethodCd;
        public String useYn;
        public LocalDateTime useStatusChangedAt;
        public String stopReasonCd;
        public String stopReasonCn;
        public Long successorDisplayCategoryId;
        public Long responsibleAdminUserId;
        public int rowVer;
    }

    /** 조건 하나. 종류에 맞는 대상 칸 하나만 찬다 */
    public static class Rule extends Audited {
        public Long displayRuleId;
        public long displayCategoryId;
        public String ruleConditionTypeCd;
        public String inclusionTypeCd;
        public Long categoryId;
        public String targetGenderCd;
        public Long brandId;
        public Long seasonId;
        public LocalDateTime applyStartAt;
        public LocalDateTime applyEndAt;
        public String useYn;
        public String registrationReasonCn;
        public Long registeredByAdminUserId;
        /** 관리 분류의 경로. 하위 분류의 상품도 맞다 */
        public String categoryPath;
        /** 화면에 보일 대상의 이름 */
        public String targetNm;
    }

    /** 직접 넣거나 뺀 상품, 맨 앞 고정 */
    public static class MenuItem extends Audited {
        public long displayCategoryId;
        public long styleId;
        public String inclusionTypeCd;
        public Integer pinSn;
        public LocalDateTime pinStartAt;
        public LocalDateTime pinEndAt;
        public LocalDateTime applyEndAt;
        public String exceptionReasonCn;
        public String styleNo;
        public String styleNm;
    }

    /** 지금 고객에게 보이는 상품에서 조건을 판정할 때 쓰는 것만 */
    public static class MenuStyle {
        public long styleId;
        public String styleNo;
        public String categoryPath;
        public String targetGenderCd;
        public long brandId;
        public Long parentBrandId;
        public long seasonId;
        /** 보이는 컬러가 있어 목록의 수에 세는 것 */
        public boolean hasColor;
    }
}
