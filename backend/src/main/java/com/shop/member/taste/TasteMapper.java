package com.shop.member.taste;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** MBR_PREFERENCE 회원 취향과 개인 설정의 개인화 칸 2개 (3차, C-404 B, C-407 A) */
@Mapper
public interface TasteMapper {

    class State {
        public LocalDateTime personalizationEnabledAt;
        public LocalDateTime preferenceResetAt;
        public long memberId;   // 읽는 칸이 모두 비면 MyBatis가 행이 없는 것처럼 null을 준다
    }

    class Item {
        public String preferenceDimensionCd;
        public Long categoryId;
        public String categoryPathKeyVal;
        public String categoryEnglishNm;
        public Integer categoryLevelVal;
        public String targetCd;
        public String targetNm;
        public String preferenceSourceCd;
        public BigDecimal preferenceScoreVal;
        public String scoreRuleVer;
        public LocalDateTime lastCalculatedAt;
        public int purchaseOrderCnt;
        public int returnExcludedOrderCnt;
        public LocalDateTime firstPurchasedAt;
    }

    class Calc extends Audited {
        public long memberId;
        public LocalDateTime from;
        public LocalDateTime now;
        public int halfLifeDays;
        public int halfScoreOrders;
        public String ruleVer;
    }

    class Pick extends Audited {
        public long memberId;
        public String dimension;
        public Long categoryId;
        public String targetCd;
        public int score;
        public LocalDateTime at;
    }

    State lockState(@Param("memberId") long memberId);
    List<Long> findOn(@Param("after") long after, @Param("limit") int limit);
    boolean isActive(@Param("memberId") long memberId);
    State findState(@Param("memberId") long memberId);
    int setEnabledAt(@Param("memberId") long memberId, @Param("at") LocalDateTime at, @Param("w") Audited w);
    int setResetAt(@Param("memberId") long memberId, @Param("at") LocalDateTime at, @Param("w") Audited w);

    /** 구매 이력에서 처음부터. 켠 회원을 잠근 뒤에만 부른다 */
    int insertCalculated(Calc c);
    int deleteCalculated(@Param("memberId") long memberId);
    int deleteAll(@Param("memberId") long memberId);
    int deletePicksExcept(@Param("memberId") long memberId, @Param("categoryIds") List<Long> categoryIds, @Param("colors") List<String> colors);
    int upsertPick(Pick p);
    List<Item> findItems(@Param("memberId") long memberId);
    /** 고를 수 있는 분류: 대분류와 중분류, 사용 중. 이미 고른 것은 사용 중지돼도 그대로 둘 수 있다 */
    List<Long> findPickableCategories(@Param("memberId") long memberId, @Param("ids") List<Long> ids);
    List<Long> findEnabledMembers(@Param("after") long after, @Param("limit") int limit);
    int movePicks(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);
}
