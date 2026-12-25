package com.shop.display.mapper;

import com.shop.display.domain.MenuRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface MenuMapper {
    List<Menu> findMenus();
    Menu findByPath(@Param("path") String path);
    Menu find(@Param("id") long id);
    Menu lock(@Param("id") long id);
    /** @param menuIds null이면 모든 메뉴 */
    List<Rule> findRules(@Param("menuIds") Collection<Long> menuIds);
    List<MenuItem> findItems(@Param("menuIds") Collection<Long> menuIds);
    List<MenuStyle> findVisibleStyles(@Param("now") LocalDateTime now, @Param("channel") String channel);

    int insert(Menu m);
    int update(Menu m);
    int deleteRules(@Param("menuId") long menuId);
    int deleteItems(@Param("menuId") long menuId);
    int insertRules(@Param("rules") List<Rule> rules, @Param("byType") String byType, @Param("by") String by, @Param("now") LocalDateTime now);
    int insertItems(@Param("items") List<MenuItem> items, @Param("byType") String byType, @Param("by") String by, @Param("now") LocalDateTime now);
    /** 있는 번호만 */
    List<Long> existing(@Param("type") String type, @Param("ids") Collection<Long> ids);
    int countActiveAdmin(@Param("adminUserId") long adminUserId);
    List<Map<String, Object>> findCategoryOptions();
    List<Map<String, Object>> findBrandOptions();
    List<Map<String, Object>> findSeasonOptions();
    List<Map<String, Object>> findAdminOptions();
}
