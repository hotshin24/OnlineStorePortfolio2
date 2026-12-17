package com.shop.admin.query;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 개인정보 다운로드용 조회 (구현 IM-690 A). 조건은 화면 목록(AdminQueryMapper의 orderWhere·memberWhere)을 그대로 쓰고, 건수도 그쪽 count로 센다 */
@Mapper
public interface AdminPiiDownloadMapper {

    List<Map<String, Object>> findMembers(@Param("f") AdminQueryMapper.Filter f, @Param("limit") int limit);

    List<Map<String, Object>> findOrders(@Param("f") AdminQueryMapper.Filter f, @Param("limit") int limit);
}
