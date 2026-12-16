package com.shop.common.vendor;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Map;

/** 외부 업체 코드로 찾기 (구현 IM-549 A) */
@Mapper
public interface VendorMapper {

    Map<String, Object> findByCode(@Param("vendorCd") String vendorCd);
}
