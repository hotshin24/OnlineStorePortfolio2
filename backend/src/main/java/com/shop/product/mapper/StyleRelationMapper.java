package com.shop.product.mapper;

import com.shop.product.domain.StyleRelation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface StyleRelationMapper {
    /** 이 상품에서 고른 줄과, 다른 상품에서 이 상품을 셋업 짝으로 고른 줄 */
    List<StyleRelation> findOf(@Param("styleId") long styleId);
    StyleRelation find(@Param("id") long id);
    /** 기준 상품의 줄을 고치는 일은 스타일 행으로 줄을 선다 */
    List<Long> lockStyles(@Param("styleIds") List<Long> styleIds);
    String findStyleNo(@Param("styleId") long styleId);
    int countStyle(@Param("styleId") long styleId);
    int countColor(@Param("styleId") long styleId, @Param("styleColorId") long styleColorId);
    int countSame(StyleRelation r);
    List<Long> findSuccessors(@Param("styleId") long styleId, @Param("exceptId") Long exceptId);
    int nextSort(@Param("styleId") long styleId);
    List<Map<String, Object>> findColors(@Param("styleId") long styleId);
    int insert(StyleRelation r);
    int update(StyleRelation r);
    int delete(@Param("id") long id, @Param("rowVer") int rowVer);
}
