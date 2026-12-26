package com.shop.stat.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 통계 조회 (구현 IM-217 A). 저장된 날짜는 통계 테이블을, 아직 집계되지 않은 날짜(오늘, 01:30 전의 전날)는 V15 계산 프로시저를 CALL로 읽는다.
 * 계산 프로시저와 집계 프로시저가 같은 정의를 쓰므로 두 숫자가 어긋나지 않는다 (ST-6 A).
 */
@Mapper
public interface StatMapper {

    /** 이 작업이 이 기준 일자로 성공한 실행이 있는지 (전날 행이 이미 집계됐는지) */
    boolean aggregated(@Param("jobCd") String jobCd, @Param("baseDt") LocalDate baseDt);

    List<Map<String, Object>> findSales(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** CALL SYS_STAT_SALES_CALC(from, to, until, 1) */
    List<Map<String, Object>> calcSales(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    List<Map<String, Object>> findMembers(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 홈 가입 카드: 저장 행은 그대로, 실시간은 V15의 가입 사건만 같은 조건으로 합산한다. */
    List<Map<String, Object>> findMemberJoins(@Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Map<String, Object>> calcMemberJoins(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    /** CALL SYS_STAT_MEMBER_CALC(from, to, until, 1) */
    List<Map<String, Object>> calcMembers(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    /** CALL PRD_SALES_CALC(from, to, until, 0): 세션 임시 테이블 tmp_prd_sales만 만든다. 같은 트랜잭션(연결)에서 productRank가 읽는다 */
    void prepareProductCalc(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    /**
     * 가입 유입 경로 (ST-23 A, 구현 IM-761 A·IM-762 A): 가입 유입 경로 행을 바로 묶는다. 가입 일자 [from, to], 테스트 계정 제외, 탈퇴 회원 포함.
     * basis JOIN(가입 직전) | FIRST_VISIT(첫 방문), groupBy SOURCE | SOURCE_MEDIUM | CAMPAIGN. 가입 수 많은 순
     */
    List<Map<String, Object>> attribution(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("basis") String basis,
                                          @Param("groupBy") String groupBy);

    /** 채널을 고르기 전, 저장된 집계 자체가 존재하는 날짜. 0건인 날도 포함한다. */
    List<LocalDate> salesDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 양수 주문 통계가 있지만 그 해 주문 원장이 전혀 없는 날짜. */
    List<LocalDate> statisticsOnlyDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Map<String, Object>> salesCreationDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Map<String, Object>> productCreationDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 날짜별 가장 늦은 최초 생성 날짜. 재집계 일시와 구분한다. */
    List<Map<String, Object>> memberDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 매출 집계가 있고, 결제 주문이 없거나 상품 집계가 있는 날짜. */
    List<LocalDate> productDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 상품별 판매 금액의 합계가 그날 매출 집계의 상품 금액과 같은 날. 매출 집계는 안 팔린 날에도 줄이 있어 줄이 없으면 집계가 안 된 날이다 */
    List<LocalDate> confirmedProductDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 상품 판매 순위: 저장 행 [from, storedTo] + (live면) 임시 테이블. 묶음 기준 SKU·STYLE·CATEGORY·BRAND, 판매 금액(할인 전) 큰 순 */
    List<Map<String, Object>> productRank(@Param("from") LocalDate from, @Param("storedTo") LocalDate storedTo, @Param("live") boolean live,
                                          @Param("groupBy") String groupBy, @Param("limit") int limit);
}
