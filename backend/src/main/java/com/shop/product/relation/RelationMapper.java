package com.shop.product.relation;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 스타일 연관 상품 (PRD_STYLE_RELATION, PC-403 A, PC-406 A) */
@Mapper
public interface RelationMapper {

    class Row extends Audited {
        public Long styleRelationId;
        public long styleId;
        public Long styleColorId;
        public long relatedStyleId;
        public Long relatedStyleColorId;
        public String relationTypeCd;
        public String relationTitleNm;
        public int sortSn = 1;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String useYn = "Y";
        public long registeredByAdminUserId;
        public int rowVer;
    }

    /** 관리자 화면의 한 줄 */
    class AdminRow {
        public long styleRelationId;
        public long styleId;
        public Long styleColorId;
        public String colorDisplayNm;
        public long relatedStyleId;
        public String relatedStyleNo;
        public String relatedStyleNm;
        public Long relatedStyleColorId;
        public String relatedColorDisplayNm;
        /** 짝 상품의 판매 상태. 중지나 단종이면 고객에게 보이지 않는다 */
        public String relatedSaleStatusCd;
        public String relationTypeCd;
        public String relationTitleNm;
        public int sortSn;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String useYn;
        public String registeredByAdminNm;
        public int rowVer;
    }

    /** 고객 화면에 보일 후보. 셋업 짝은 양쪽 상품에서 보이므로 뒤집은 행도 나온다 */
    record Pick(Long styleColorId, String styleNo, Long relatedStyleColorId, String relationTypeCd, String relationTitleNm) {}

    record Ref(long styleId, String styleStageCd, String saleStatusCd) {}

    List<Pick> findPicks(@Param("styleNo") String styleNo, @Param("types") List<String> types, @Param("now") LocalDateTime now);
    List<AdminRow> findForAdmin(@Param("styleId") long styleId);
    Row find(@Param("id") long id);
    Row lock(@Param("id") long id);
    Long lockStyle(@Param("styleId") long styleId);
    Ref findStyleByNo(@Param("styleNo") String styleNo);
    int countColor(@Param("styleId") long styleId, @Param("styleColorId") long styleColorId);
    int countOfStyle(@Param("styleId") long styleId);
    /** 같은 짝이 뒤집혀 이미 있는가 (셋업 짝) */
    int countReversed(Row r);
    /** 이 후속을 이으면 돌고 도는가: 후속을 따라가 처음 상품에 닿는다 */
    boolean reaches(@Param("from") long from, @Param("to") long to, @Param("except") Long except);
    void insert(Row r);
    int update(Row r);
    int delete(@Param("id") long id, @Param("rowVer") int rowVer);
    int deleteOfStyle(@Param("styleId") long styleId);
}
