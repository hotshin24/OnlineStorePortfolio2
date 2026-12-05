package com.shop.member.mapper;

import com.shop.member.domain.ConsentRow;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ConsentMapper {

    /** 가입 동의: 항목마다 현재 행 1행 (CURRENT_YN 기본 Y, 경로 JOIN). */
    int insert(ConsentRow row);
}
