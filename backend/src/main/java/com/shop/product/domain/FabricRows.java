package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 원단, 상품의 원단, 기능성 표시 (PC-401 A, PC-407 A). 이름 칸은 조회할 때만 찬다 */
public final class FabricRows {

    private FabricRows() {}

    public static class Fabric extends Audited {
        public Long fabricId;
        public String fabricCd;
        public String fabricNm;
        public String fabricStructureCd;
        public String compositionJson;
        public Integer compositionVer;
        public LocalDateTime compositionChangedAt;
        public Long compositionChangedByAdminUserId;
        public String compositionEvidenceFileUrl;
        public Long compositionVerifiedByAdminUserId;
        public LocalDateTime compositionVerifiedAt;
        public Integer fabricWeightGramPerSquareMeterVal;
        public String thicknessCd;
        public String stretchCd;
        public String sheernessCd;
        public String recommendedCareSymbolJson;
        public String fabricDesc;
        public Long responsibleAdminUserId;
        public String useYn;
        public String fabricStopReasonCd;
        public String fabricStopReasonCn;
        public LocalDateTime useStatusChangedAt;
        public Long successorFabricId;
        public Integer rowVer;
        public String changedByNm;
        public String verifiedByNm;
        public String responsibleNm;
        public String successorFabricCd;
        public Integer outdatedStyleCnt;
    }

    public static class StyleFabric extends Audited {
        public Long styleFabricId;
        public Long styleId;
        public Long styleColorId;
        public Integer pieceSn;
        public String fabricPartCd;
        public String fabricPartNm;
        public Long fabricId;
        public String noticeIncludedYn;
        public String noticeCompositionJson;
        public Integer fabricCompositionVer;
        public String finishedEvidenceFileUrl;
        public Integer sortSn;
        public String applyStartManufacturedYm;
        public String applyEndManufacturedYm;
        public Long registeredByAdminUserId;
        public Long verifiedByAdminUserId;
        public LocalDateTime verifiedAt;
        public LocalDateTime appliedEndAt;
        public Integer rowVer;
        public String colorDisplayNm;
        public String fabricCd;
        public String fabricNm;
        public Integer currentVer;
        public String registeredByNm;
        public String verifiedByNm;

        public boolean current() {
            return verifiedAt != null && appliedEndAt == null;
        }

        public boolean pending() {
            return verifiedAt == null;
        }

        /** 한 자리: 컬러, 구성품, 부위 */
        public String slot() {
            return (styleColorId == null ? "-" : styleColorId) + "/" + pieceSn + "/" + fabricPartCd;
        }
    }

    public static class Claim extends Audited {
        public Long styleFunctionalClaimId;
        public Long styleId;
        public String functionalClaimCd;
        public String claimTextCn;
        public Integer sortSn;
        public String testTargetCd;
        public Long fabricId;
        public Integer fabricCompositionVer;
        public String testReportFileUrl;
        public byte[] testReportFileSha256Hash;
        public String testAgencyNm;
        public String testReportNo;
        public LocalDate testIssuedDt;
        public String testMethodNm;
        public String testResultCn;
        public LocalDate reportValidUntilDt;
        public String functionalClaimStatusCd;
        public LocalDateTime statusChangedAt;
        public Long registeredByAdminUserId;
        public Long approvedByAdminUserId;
        public LocalDateTime approvedAt;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String functionalClaimStopReasonCd;
        public Integer rowVer;
        public String fabricCd;
        public String styleNo;
        public String registeredByNm;
        public String approvedByNm;
    }

    public static class StyleRef {
        public Long styleId;
        public String styleNo;
        public String styleNm;
        public Integer pieceQty;
        public String styleCompositionTypeCd;
        public Long brandId;
        public Long fabricId;
        public String fabricCd;
        public Integer verifiedVer;
        public Integer currentVer;
        public LocalDateTime changedAt;
    }

    public static class Piece {
        public Integer pieceSn;
        public String nm;
    }
}
