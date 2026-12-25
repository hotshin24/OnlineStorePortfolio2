package com.shop.display.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 메인 화면의 판, 구역, 칸 (PM-199 A) */
public final class HomeRows {

    private HomeRows() {}

    public static class HomePage extends Audited {
        public Long displayPageId;
        public int pageVer;
        public String pageNm;
        public Long previousDisplayPageId;
        public String changeReasonCn;
        public String metaTitleNm;
        public String metaDesc;
        public String shareImageUrl;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String displayStatusCd;
        public Long writtenByAdminUserId;
        public int rowVer;
        public List<HomeSection> sections = new ArrayList<>();
    }

    public static class HomeSection extends Audited {
        public Long displaySectionId;
        public long displayPageId;
        public String sectionTypeCd;
        public String bannerLayoutCd;
        public String sectionTitleNm;
        public String sectionTextCn;
        public int sortSn;
        public String moreLinkUrl;
        public Long autoSourceDisplayCategoryId;
        public String autoTargetGenderCd;
        public Integer autoItemLimitCnt;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String displayChannelJson;
        public List<HomeItem> items = new ArrayList<>();
    }

    public static class HomeItem extends Audited {
        public long displaySectionId;
        public String sectionTypeCd;
        public Long styleId;
        public Long styleColorId;
        public Long exhibitionId;
        public Long displayContentId;
        public Long linkDisplayCategoryId;
        public String linkUrl;
        public String itemTitleNm;
        public String itemTextCn;
        public String buttonLabelNm;
        public String pcImageUrl;
        public String mobileImageUrl;
        public String alternativeTextCn;
        public int sortSn;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String styleNo;
        public String styleNm;
        public String colorNm;
        public String colorCd;
        public String exhibitionNo;
        public String exhibitionNm;
        public String contentNo;
        public String contentTitleNm;
        public String menuNm;
    }
}
