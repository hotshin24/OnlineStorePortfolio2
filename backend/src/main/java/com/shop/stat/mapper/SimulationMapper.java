package com.shop.stat.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 할인 시뮬레이터가 읽는 것. 조회만 한다 */
@Mapper
public interface SimulationMapper {

    /**
     * 품번의 SKU마다 지금 가격, 판매 상태, 기간의 판매 집계, 모든 창고의 일반 주문 가능 수량. 순위 조회와 달리 줄 수를 자르지 않는다.
     * 한 문장으로 읽어 가격과 재고가 같은 때의 값이다. 품번이 없으면 빈 목록
     */
    List<Map<String, Object>> skus(@Param("styleNo") String styleNo, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 품번의 날짜마다 판매 수량과 금액. 팔린 것이 없는 날은 줄이 없다 */
    List<Map<String, Object>> daily(@Param("styleNo") String styleNo, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
