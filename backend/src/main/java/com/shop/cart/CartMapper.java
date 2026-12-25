package com.shop.cart;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 회원 장바구니 (주문 2-1 A, V273). 회원과 SKU마다 한 행 */
@Mapper
public interface CartMapper {

    class Row extends Audited {
        public Long cartId;
        public long memberId;
        public long skuId;
        public int itemQty;
        public BigDecimal addedSalePriceAmt;
        public BigDecimal addedDisplayPriceAmt;
        public String addedThumbnailUrl;
        public String addedSourceTypeCd;
        public Long exhibitionId;
        public LocalDateTime lastCartActivityAt;
        public String restockRequestedYn;
    }

    /** 새로 담거나 바꾼 것부터 */
    List<Row> list(@Param("memberId") long memberId);

    Row find(@Param("cartId") long cartId, @Param("memberId") long memberId);

    Row findBySku(@Param("memberId") long memberId, @Param("skuId") long skuId);

    int count(@Param("memberId") long memberId);

    void insert(Row row);

    /** 수량, 담을 때 값, 경로, 마지막 활동 시각을 바꾸고 가격 인하 알림 기록과 고른 쿠폰은 옵션이 바뀔 때 비운다 */
    int update(Row row);

    int updateQty(Row row);

    int delete(@Param("cartIds") List<Long> cartIds, @Param("memberId") long memberId);

    int deleteOfMember(@Param("memberId") long memberId);

    /** 장바구니에서 온 주문의 SKU. 바로 구매나 비회원 주문이면 비어 있다 */
    List<Long> findOrderedSkus(@Param("orderId") long orderId);

    /** 주문한 뒤 담거나 바꾼 행은 남긴다 (OC-389 A) */
    int deleteOrdered(@Param("orderId") long orderId, @Param("memberId") long memberId, @Param("skuIds") List<Long> skuIds);

    List<Long> findRequestedSkus(@Param("memberId") long memberId);

    int markRestock(@Param("memberId") long memberId, @Param("skuIds") List<Long> skuIds, @Param("w") Audited w);

    List<Long> findStaleRestock();

    int clearRestock(@Param("ids") List<Long> ids, @Param("w") Audited w);

    /** 그 회원의 재입고 신청 표시를 신청 테이블에 맞춘다 (OC-49 B) */
    default void syncRestock(long memberId, Audited w) { markRestock(memberId, findRequestedSkus(memberId), w); }

    /** 신청이 지워진 표시를 끈다. 단종이나 기한이 지나 신청을 지운 뒤에 부른다. 한 번에 5,000줄까지이고 남은 것은 다음 날 */
    default void clearStaleRestock(Audited w) {
        List<Long> ids = findStaleRestock();
        if (!ids.isEmpty()) clearRestock(ids, w);
    }
}
