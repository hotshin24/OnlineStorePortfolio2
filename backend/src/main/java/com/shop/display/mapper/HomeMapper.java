package com.shop.display.mapper;

import com.shop.display.domain.HomeRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface HomeMapper {
    /** 지금 고객에게 보일 판. 상태 작업이 늦어도 시각으로 고른다 */
    Long findShown(@Param("now") LocalDateTime now);
    HomePage find(@Param("id") long id);
    List<HomeSection> findSections(@Param("pageId") long pageId);
    List<HomeItem> findItems(@Param("pageId") long pageId);
    List<Map<String, Object>> search(@Param("status") String status, @Param("offset") int offset, @Param("limit") int limit);
    int countSearch(@Param("status") String status);
    int maxVer();
    /** 승인했고 이미 시작한 판 가운데 이 시각이거나 더 늦게 시작한 것이 있는가 */
    boolean covered(@Param("id") long id, @Param("startAt") LocalDateTime startAt, @Param("now") LocalDateTime now);

    int insert(HomePage p);
    int update(HomePage p);
    int insertSection(HomeSection s);
    int insertItems(@Param("sectionId") long sectionId, @Param("type") String type, @Param("items") List<HomeItem> items, @Param("byType") String byType, @Param("by") String by, @Param("now") LocalDateTime now);
    int deleteItems(@Param("pageId") long pageId);
    int deleteSections(@Param("pageId") long pageId);

    List<Long> findToOpen(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    List<Long> findToEnd(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    boolean shouldEnd(@Param("id") long id, @Param("now") LocalDateTime now);
    List<Long> findToPurge(@Param("before") LocalDateTime before, @Param("after") long after, @Param("limit") int limit);
    int forget(@Param("id") long id);
}
