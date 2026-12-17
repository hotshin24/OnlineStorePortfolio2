package com.shop.system.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 영업일 달력·외부 업체 관리 (SYS_BUSINESS_CALENDAR, SYS_EXTERNAL_VENDOR, 구현 IM-550 A) */
@Mapper
public interface SystemMasterMapper {

    // ---- 영업일 달력
    List<Map<String, Object>> findCalendar(@Param("from") LocalDate from, @Param("to") LocalDate to);

    Map<String, Object> lockCalendarDay(@Param("dt") LocalDate dt);

    int updateCalendarDay(@Param("dt") LocalDate dt, @Param("r") Map<String, Object> r, @Param("actorType") String actorType,
                          @Param("actor") String actor, @Param("at") LocalDateTime at);

    long countCalendar(@Param("from") LocalDate from, @Param("to") LocalDate to);

    List<LocalDate> findCalendarDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    // ---- 외부 업체
    /** 외부 업체 담당 관리자 후보 (관리자 13, IM-688 A) */
    List<Map<String, Object>> findActiveAdmins();

    List<Map<String, Object>> findVendors(@Param("typeCd") String typeCd, @Param("useYn") String useYn);

    Map<String, Object> findVendor(@Param("id") long id);

    Map<String, Object> lockVendor(@Param("id") long id);

    boolean existsVendorCode(@Param("vendorCd") String vendorCd);

    int insertVendor(@Param("r") Map<String, Object> r, @Param("actorType") String actorType, @Param("actor") String actor,
                     @Param("at") LocalDateTime at);

    int updateVendor(@Param("id") long id, @Param("r") Map<String, Object> r, @Param("actorType") String actorType,
                     @Param("actor") String actor, @Param("at") LocalDateTime at);
}
