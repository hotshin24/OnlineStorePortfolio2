package com.shop.common.history;

import org.apache.ibatis.annotations.Mapper;

/** 데이터 변경 로그 SYS_DATA_CHANGE_LOG (구현 IM-239 A). 앱 DB 계정은 INSERT·SELECT만 쓴다 (SY-29 A). */
@Mapper
public interface DataChangeLogMapper {

    int insert(DataChangeLog.Row row);
}
