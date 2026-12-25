package com.shop.production.mapper;

import com.shop.production.domain.ProductionPlanRow;
import com.shop.production.domain.SeasonPlanRow;
import com.shop.production.domain.StyleTargetCostRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 생산 계획, 시즌 생산 계획, 스타일 목표 원가 (4차, WC-415 A) */
@Mapper
public interface ProductionPlanMapper {

    int insertProductionPlan(ProductionPlanRow row);

    int updateProductionPlan(ProductionPlanRow row);

    ProductionPlanRow lockProductionPlan(@Param("id") long id);

    int insertSeasonPlan(SeasonPlanRow row);

    int updateSeasonPlan(SeasonPlanRow row);

    SeasonPlanRow lockSeasonPlan(@Param("id") long id);

    int insertStyleTargetCost(StyleTargetCostRow row);

    int updateStyleTargetCost(StyleTargetCostRow row);

    StyleTargetCostRow lockStyleTargetCost(@Param("id") long id);

    /** STYLE_ID, SEASON_ID, BRAND_ID, TOP_BRAND_ID(라인이면 상위 브랜드) */
    Map<String, Object> findStyle(@Param("styleNo") String styleNo);

    int maxRound(@Param("styleId") long styleId);

    int maxCostVer(@Param("styleId") long styleId);

    /** 이 계획을 가리키는, 취소하지 않은 발주 수. finished가 참이면 끝난 것, 거짓이면 진행 중인 것, null이면 모두 */
    long countOrders(@Param("planId") long planId, @Param("finished") Boolean finished);

    /** 결재를 올렸거나 확정한 발주 수 */
    long countPlacedOrders(@Param("planId") long planId);

    Map<String, Object> findSeasonPlanOf(@Param("seasonId") long seasonId, @Param("brandId") long brandId);

    /** 브랜드 행(라인 아님)인가 */
    int countTopBrand(@Param("brandId") long brandId);

    int countSeason(@Param("seasonId") long seasonId);

    long count(@Param("f") Filter f);

    List<Map<String, Object>> find(@Param("f") Filter f, @Param("limit") int limit, @Param("offset") long offset);

    Map<String, Object> findOne(@Param("planId") long planId);

    List<Map<String, Object>> findOrders(@Param("planId") long planId);

    /** 수량과 목표일이 바뀐 기록 */
    List<Map<String, Object>> findChanges(@Param("table") String table, @Param("rowId") long rowId);

    List<Map<String, Object>> findSeasonPlans(@Param("seasonId") Long seasonId, @Param("brands") List<Long> brands);

    List<Map<String, Object>> findTargetCosts(@Param("styleId") long styleId);

    Long findBrandOfPlan(@Param("planId") long planId);

    Long findBrandOfTargetCost(@Param("id") long id);

    /** @param status OPEN(끝나지 않은 것) | ALL | 상태 값. brands 담당 브랜드, 전체면 null */
    record Filter(String styleNo, Long seasonId, String status, Long approver, List<Long> brands) {}
}
