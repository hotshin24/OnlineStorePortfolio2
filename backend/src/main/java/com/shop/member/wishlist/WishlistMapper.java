package com.shop.member.wishlist;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 찜 (회원 C-402 A, V99). 회원과 스타일 컬러마다 한 행 */
@Mapper
public interface WishlistMapper {

    class Row extends Audited {
        public Long wishlistItemId;
        public long memberId;
        public long styleColorId;
        public LocalDateTime wishlistedAt;
        public String wishlistSourceCd;
        public String wishlistChannelCd;
        public Long sourceExhibitionId;
        public Long preferredSkuId;
        public BigDecimal wishlistedSalePriceAmt;
        public Long wishlistedPriceHistId;
    }

    Row find(@Param("memberId") long memberId, @Param("styleColorId") long styleColorId);

    void insert(Row row);

    int delete(@Param("memberId") long memberId, @Param("styleColorId") long styleColorId);

    List<Row> page(@Param("memberId") long memberId, @Param("at") LocalDateTime at, @Param("id") Long id, @Param("limit") int limit);

    int count(@Param("memberId") long memberId);

    /** 지금 판매가가 찜했을 때보다 낮은 찜 전부, 새 것부터. 보이는 상품인지는 상품 모듈이 다시 가린다 */
    List<Row> dropped(@Param("memberId") long memberId);

    List<Long> keys(@Param("memberId") long memberId);

    /** 지금 진행 중인 기획전의 번호. 끝났거나 없으면 null */
    Long findLiveExhibitionId(@Param("exhibitionNo") String exhibitionNo, @Param("now") LocalDateTime now);
}
