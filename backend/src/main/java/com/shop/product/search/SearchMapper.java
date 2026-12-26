package com.shop.product.search;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SearchMapper {

    record CategoryName(Long categoryId, String pathKey, String nameKo, String nameEn) {}

    List<CategoryName> findCategoryNames();

    List<StyleFinder.Found> findByName(@Param("now") LocalDateTime now, @Param("channel") String channel, @Param("terms") List<SearchTerm> terms, @Param("gender") String gender,
                                       @Param("price") StyleFinder.PriceRange price, @Param("sort") String sort, @Param("after") StyleFinder.Found after, @Param("limit") int limit);
}
