package com.shop.common;

import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface CodeGroupTestMapper {
    int insert(CodeGroupRow row);
    int updateName(CodeGroupRow row);
    CodeGroupRow find(long codeGroupId);
}
