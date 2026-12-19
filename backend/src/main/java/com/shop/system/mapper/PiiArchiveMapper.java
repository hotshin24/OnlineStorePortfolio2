package com.shop.system.mapper;

import com.shop.system.service.PiiArchive.Row;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PiiArchiveMapper {

    void insert(Row row);

    Row find(@Param("table") String table, @Param("rowId") long rowId);
}
