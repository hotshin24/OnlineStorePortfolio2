package com.shop.importing.mapper;

import com.shop.importing.domain.ExchangeRateRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 환율 (생산·소싱 WC-413 A) */
@Mapper
public interface ExchangeRateMapper {

    int insert(ExchangeRateRow row);

    ExchangeRateRow lock(@Param("id") long id);

    int verify(ExchangeRateRow row);

    Long findCorrectionOf(@Param("id") long id);

    /** 기간이 겹치는 처음 고시 (정정 행은 원래 행과 기간이 같아 보지 않는다) */
    List<Long> findOverlapping(@Param("currencyCd") String currencyCd, @Param("typeCd") String typeCd, @Param("startDt") LocalDate startDt, @Param("endDt") LocalDate endDt);

    /** 그날 쓰는 환율: 확인을 마쳤고, 확인을 마친 정정이 뒤에 없는 행 */
    ExchangeRateRow findEffective(@Param("currencyCd") String currencyCd, @Param("typeCd") String typeCd, @Param("dt") LocalDate dt);

    List<Map<String, Object>> findRates(@Param("currencyCd") String currencyCd, @Param("typeCd") String typeCd, @Param("from") LocalDate from, @Param("to") LocalDate to,
                                        @Param("unverifiedOnly") boolean unverifiedOnly, @Param("limit") int limit, @Param("offset") long offset);

    long countRates(@Param("currencyCd") String currencyCd, @Param("typeCd") String typeCd, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("unverifiedOnly") boolean unverifiedOnly);

    /** 기간 안에서 가장 늦은 확인된 매매기준율 */
    ExchangeRateRow findLatestBase(@Param("currencyCd") String currencyCd, @Param("from") LocalDate from, @Param("to") LocalDate to);

}
