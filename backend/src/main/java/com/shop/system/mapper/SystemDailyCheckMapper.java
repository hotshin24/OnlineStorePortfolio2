package com.shop.system.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 시스템 매일 검증 조회 (구현 IM-696 A, IM-735 A~IM-738 A). find…는 위반 행의 표본 키 */
@Mapper
public interface SystemDailyCheckMapper {

    /** 최근 다운로드 기록 중 대상 수가 상세 행 수와 다르거나, 기록이 없는 상세의 접속 기록 ID (SY-10 A) */
    List<Long> findDownloadMismatches(@Param("since") LocalDateTime since, @Param("max") int max);

    /** 로그 표의 최근 행이 가리키는 대상 테이블 이름들 */
    List<String> findTargetTables(@Param("log") String log, @Param("timeCol") String timeCol, @Param("since") LocalDateTime since);

    /** 테이블의 PK 첫 컬럼. DB에 없는 테이블이면 null */
    String findPkColumn(@Param("table") String table);

    /** 대상 테이블 이름이 DB에 없는 로그 행 */
    List<String> findUnknownTableTargets(@Param("log") String log, @Param("logIdCol") String logIdCol, @Param("timeCol") String timeCol,
                                         @Param("table") String table, @Param("since") LocalDateTime since, @Param("max") int max);

    /** 대상 행이 없는 로그 행. 규칙대로 지운 흔적이 있으면 뺀다 (IM-736 A). 표 이름은 information_schema에서 확인한 값만 넘긴다 */
    List<String> findMissingTargets(@Param("log") String log, @Param("logIdCol") String logIdCol, @Param("timeCol") String timeCol, @Param("table") String table,
                                    @Param("lookupTable") String lookupTable, @Param("idCol") String idCol, @Param("trace") String trace,
                                    @Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findBadStatusValues(@Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findMissingActionLogs(@Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findMissingAdmins(@Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findReusedKeys(@Param("max") int max);

    /** 집계 작업이 한 번이라도 성공했는가 (아직 돈 적 없는 DB는 대조하지 않음) */
    boolean hasSucceeded(@Param("jobCd") String jobCd);

    /** 두 집계 작업이 모두 성공한 마지막 기준 일자. 하나라도 성공한 적이 없으면 null */
    LocalDate findAggregatedUntil(@Param("salesJob") String salesJob, @Param("productJob") String productJob);

    List<String> findProductSumDiffs(@Param("to") LocalDate to, @Param("max") int max);

    int findReaggregateDays();

    void calcSales(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    void calcMembers(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    void calcProducts(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("until") LocalDateTime until);

    /** 다시 계산한 값(같은 연결의 임시 테이블)과 다르거나 통계에 없는 행 */
    List<String> findSalesDiffs(@Param("max") int max);

    List<String> findMemberDiffs(@Param("max") int max);

    List<String> findProductDiffs(@Param("max") int max);

    /** 통계에는 있으나 다시 계산하면 없는 상품 판매 행 */
    List<String> findProductExtras(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("max") int max);

    List<String> findGradeSumDiffs(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("max") int max);

    List<String> findBadChangeTargets(@Param("max") int max);

    List<String> findRolesWithoutRead(@Param("max") int max);

    List<String> findMissingBatchRuns(@Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findSelfReruns(@Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findBadFallbacks(@Param("since") LocalDateTime since, @Param("max") int max);

    List<String> findUnknownPgCodes(@Param("since") LocalDateTime since, @Param("max") int max);
}
