package com.shop.system.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 시스템 매일 검증 조회 (구현 IM-696 A) */
@Mapper
public interface SystemDailyCheckMapper {

    /** 최근 다운로드 기록 중 대상 수가 상세 행 수와 다르거나, 기록이 없는 상세의 접속 기록 ID (SY-10 A) */
    List<Long> findDownloadMismatches(@Param("since") LocalDateTime since, @Param("max") int max);
}
