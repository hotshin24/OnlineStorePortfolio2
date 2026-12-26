package com.shop.promotion.mapper;

import com.shop.promotion.domain.PackRows.Candidate;
import com.shop.promotion.domain.PackRows.Item;
import com.shop.promotion.domain.PackRows.Pack;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CouponPackMapper {

    int findMaxPackSerial(@Param("prefix") String prefix);
    int insertPack(Pack p);
    int updatePack(Pack p);
    int updatePackUse(Pack p);
    int deletePack(Pack p);
    List<Pack> findPacks(@Param("typeCd") String typeCd, @Param("useYn") String useYn);
    Pack findPack(@Param("packNo") String packNo);
    /** 팩 행을 배타로 잡는다. 구성을 넣거나 고치는 일과 켜고 끄는 일은 모두 이 잠금 아래에서 한다 */
    List<Pack> lockPacks(@Param("ids") List<Long> ids);
    Long findActivePackId(@Param("typeCd") String typeCd);
    boolean existsGradeOf(@Param("packId") long packId);

    int insertItem(Item i);
    int updateItem(Item i);
    int verifyItem(Item i);
    int shortenItem(Item i);
    int stopItem(Item i);
    List<Item> findItems(@Param("packId") long packId);
    boolean existsOverlap(@Param("i") Item i);

    // 발급
    List<Item> findIssuableItems(@Param("typeCd") String typeCd, @Param("from") LocalDate from, @Param("to") LocalDate to);
    /** 팩이 사용 중이고 구성이 확인되고 멈추지 않았을 때만. 첫 발급이면 배타, 아니면 공유 */
    Item lockIssuableItem(@Param("itemId") long itemId, @Param("exclusive") boolean exclusive);
    int markFirstIssued(@Param("itemId") long itemId, @Param("now") LocalDateTime now);
    List<Candidate> findGradeCandidates(@Param("i") Item i, @Param("month") LocalDate month, @Param("keyMonth") String keyMonth, @Param("after") long after, @Param("size") int size);
    List<Candidate> findJoinCandidates(@Param("i") Item i, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("after") long after, @Param("size") int size);
    List<Candidate> findFirstPurchaseCandidates(@Param("i") Item i, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("after") long after, @Param("size") int size);
    boolean existsOtherPackCoupon(@Param("memberId") long memberId, @Param("routeCd") String routeCd, @Param("packId") long packId);
    boolean existsKeptItem(@Param("orderId") long orderId);
}
