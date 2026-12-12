package com.shop.product.mapper;

import com.shop.product.domain.LifecycleRows;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 판매 상태·출시 전 취소·승인 전 삭제·세트 구성 (구현 IM-265 A~IM-276 A) */
@Mapper
public interface StyleLifecycleMapper {

    // ---------------------------------------------------------------- 판매 상태 (IM-266 A, IM-267 A)

    Map<String, Object> findStyleStatus(@Param("styleId") long styleId);

    Map<String, Object> findColorStatus(@Param("styleColorId") long styleColorId);

    Map<String, Object> findSkuStatus(@Param("skuId") long skuId);

    List<Map<String, Object>> findColorsOfStyle(@Param("styleId") long styleId);

    List<Map<String, Object>> findSkusOfColor(@Param("styleColorId") long styleColorId);

    int updateStyleSaleStatus(LifecycleRows.SaleStatus s);

    int updateColorSaleStatus(LifecycleRows.SaleStatus s);

    int updateSkuSaleStatus(LifecycleRows.SaleStatus s);

    // ---------------------------------------------------------------- 출시 전 취소 (IM-269 A)

    int dropStyle(LifecycleRows.Drop d);

    /** 반영 전·철회 안 된 가격 이력 행 (복귀 행이 아닌 것 먼저) */
    List<Map<String, Object>> findWaitingPriceHists(@Param("styleId") long styleId);

    // ---------------------------------------------------------------- 승인 전 삭제 (IM-270 A, IM-271 A)

    Map<String, Object> lockSeasonOfStyle(@Param("styleId") long styleId);

    Map<String, Object> findStyleForDelete(@Param("styleId") long styleId);

    /** 다른 업무 행이 가리키는 수: 이름 → 건수 */
    Map<String, Object> countBlockingRefs(@Param("styleId") long styleId);

    List<String> findMediaPaths(@Param("styleId") long styleId);

    int deleteSetComponentsOfStyle(@Param("styleId") long styleId);

    int deleteSkusOfStyle(@Param("styleId") long styleId);

    int deleteMediaOfStyle(@Param("styleId") long styleId);

    int deleteColorsOfStyle(@Param("styleId") long styleId);

    int deleteSaleDetail(@Param("styleId") long styleId);

    int deleteContent(@Param("styleId") long styleId);

    int deleteStyle(@Param("styleId") long styleId);

    int insertReserved(LifecycleRows.Reserved r);

    // ---------------------------------------------------------------- 세트 구성 (IM-273 A)

    /** 세트 SKU 행만 FOR UPDATE (IC-503 A), 스타일 구성 유형·구성품 수 */
    Map<String, Object> lockSetSku(@Param("skuId") long skuId);

    List<Map<String, Object>> findSkuStyles(@Param("skuIds") List<Long> skuIds);

    List<Map<String, Object>> lockComponents(@Param("setSkuId") long setSkuId);

    List<Map<String, Object>> findComponents(@Param("setSkuId") long setSkuId);

    Long findMediaStyle(@Param("mediaId") long mediaId);

    int insertComponent(LifecycleRows.SetComponent c);

    int updateComponent(LifecycleRows.SetComponent c);

    int deleteComponent(@Param("setSkuId") long setSkuId, @Param("componentSkuId") long componentSkuId);

    int verifyComponents(LifecycleRows.Verify v);

    /** 세트 풀기·되묶기·정정이 쓴 구성품 누적 수량 (IC-503 A ⑦, IC-504 A). use면 최초(비었을 때)·마지막 사용 일시도 */
    int addComponentUse(LifecycleRows.ComponentUse u);
}
