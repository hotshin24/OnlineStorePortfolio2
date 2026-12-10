package com.shop.common.history;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 범용 상태 이력 (SYS_STATUS_HIST, 구현 IM-178 A) */
@Mapper
public interface StatusHistMapper {

    int insert(StatusHistRow row);

    /** 대상 행의 상태 컬럼이 마지막으로 그 값이 된 이력 행 (없으면 NULL) */
    StatusHistRow findLast(@Param("table") String table, @Param("targetId") long targetId, @Param("column") String column,
                           @Param("afterStatusCd") String afterStatusCd);
}
