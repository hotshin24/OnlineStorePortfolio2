package com.shop.batch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 돈과 재고의 합계 검증 (STB-52). table과 idCol은 {@link SumChecks}의 상수만 받는다 */
@Mapper
public interface SumCheckMapper {
    SumChecks.Head head(@Param("table") String table, @Param("idCol") String idCol);

    long connectionId();

    Long stockSliceLast(@Param("from") long from, @Param("max") long max, @Param("limit") long limit);

    long seen(@Param("table") String table, @Param("idCol") String idCol, @Param("from") long from, @Param("to") long to);

    List<String> find(@Param("rule") String rule, @Param("from") long from, @Param("to") long to, @Param("since") LocalDateTime since, @Param("limit") int limit);

    long returnsNotCompared(@Param("from") long from, @Param("to") long to);

    long returnsCompared(@Param("from") long from, @Param("to") long to);
}
