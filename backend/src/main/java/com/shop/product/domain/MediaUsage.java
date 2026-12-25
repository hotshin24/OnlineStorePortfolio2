package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 사진을 쇼핑몰 밖에 쓴 기록 한 건 (PRD_STYLE_MEDIA_USAGE, PC-405 A). 이름과 사진 칸은 조회할 때만 찬다 */
public class MediaUsage extends Audited {
    public Long styleMediaUsageId;
    public Long styleMediaId;
    /** 상품평 사진. FK가 없다: 고객이 지운 뒤에도 기록은 남는다 */
    public Long reviewMediaId;
    public String usagePurposeCd;
    public String usageChannelCd;
    public String placementCd;
    public Long campaignId;
    public String rightsScopeDesc;
    public LocalDateTime rightsStartAt;
    public LocalDateTime rightsEndAt;
    public LocalDateTime rightsExpiryNotifiedAt;
    public String usageStatusCd;
    public LocalDateTime plannedStartAt;
    public LocalDateTime plannedEndAt;
    public LocalDateTime postedAt;
    public LocalDateTime takedownRequestedAt;
    public String takedownReasonCd;
    public LocalDateTime takenDownAt;
    public Long takenDownConfirmedByAdminUserId;
    public String takenDownEvidenceCn;
    public String externalPostIdentifierVal;
    public String externalPostUrl;
    public String landingUrl;
    public String postCaptionCn;
    public Long registeredByAdminUserId;
    public int rowVer;

    public Long styleId;
    public String styleNo;
    public String styleNm;
    public Long brandId;
    public String mediaUrl;
    /** 상품 사진 자체의 사용 기한 */
    public LocalDateTime mediaValidToAt;
    public String campaignNm;
    public String registeredByAdminNm;
    public String takenDownConfirmedByAdminNm;

    /** 쓸 수 있는 마지막 때: 이 매체의 계약과 사진 자체의 기한 가운데 먼저 끝나는 것 */
    public LocalDateTime usableUntil() {
        if (rightsEndAt == null) return mediaValidToAt;
        return mediaValidToAt == null || rightsEndAt.isBefore(mediaValidToAt) ? rightsEndAt : mediaValidToAt;
    }
}
