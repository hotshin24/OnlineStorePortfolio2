package com.shop.ai.run;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** AI 사용량 화면의 조회. 기간은 접수 일시로 from 이상 until 미만 */
@Mapper
public interface AiUsageMapper {

    List<Map<String, Object>> sumReserved(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> sumByBudget(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> countDaily(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> sumDaily(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> sumDailyReserved(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    Map<String, Object> countRuns(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    Map<String, Object> sumTokens(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> sumByModel(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> countByAgent(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> sumByAgent(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    List<Map<String, Object>> countFailures(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    long countRunList(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until, @Param("agentCd") String agentCd, @Param("status") String status);

    List<Map<String, Object>> findRunList(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until, @Param("agentCd") String agentCd, @Param("status") String status,
                                          @Param("size") int size, @Param("offset") long offset);

    long countTestRuns();

    List<Map<String, Object>> findTestRuns(@Param("runNo") String runNo, @Param("size") int size, @Param("offset") long offset);

    List<Map<String, Object>> findTestCustomers(@Param("parentIds") List<Long> parentIds);
}
