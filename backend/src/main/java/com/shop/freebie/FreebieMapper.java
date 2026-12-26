package com.shop.freebie;

import com.shop.freebie.FreebieRows.Item;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface FreebieMapper {
    String maxItemCd();
    int insertItem(Item row);
    Item lockItem(@Param("id") long id);
    Item shareItem(@Param("id") long id);
    Item findItem(@Param("id") long id);
    List<Item> findItems();
    int updateItem(Item row);
    List<Long> activePolicies(@Param("id") long id, @Param("now") java.time.LocalDateTime now);
}
