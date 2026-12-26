package com.shop.courier.mapper;

import com.shop.courier.domain.CourierRate;
import com.shop.courier.domain.RemoteArea;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 택배사 운임표와 도서산간 기준표 */
@Mapper
public interface CourierBasisMapper {
    CourierRate lockRate(long courierRateId);
    int countRateOverlap(CourierRate r);
    int insertRate(CourierRate r);
    int updateRate(CourierRate r);
    int deleteRate(CourierRate r);
    int countRateReferences(long courierRateId);
    List<CourierRate> listRates(@Param("type") String type, @Param("box") String box, @Param("area") String area, @Param("dt") LocalDate dt, @Param("unverifiedOnly") boolean unverifiedOnly,
                                @Param("size") int size, @Param("offset") long offset);
    long countRates(@Param("type") String type, @Param("box") String box, @Param("area") String area, @Param("dt") LocalDate dt, @Param("unverifiedOnly") boolean unverifiedOnly);
    /** 그날 쓸 수 있는 행: 확인됐고, 확인된 입력 정정으로 바뀌지 않았고, 기간이 맞는 것. 공유 잠금 */
    List<CourierRate> findUsableRates(@Param("vendorId") long vendorId, @Param("type") String type, @Param("service") String service, @Param("box") String box,
                                      @Param("area") String area, @Param("dt") LocalDate dt, @Param("lock") String lock);
    int markRateApplied(@Param("id") long courierRateId, @Param("at") LocalDateTime at);

    RemoteArea lockArea(long remoteAreaPostcodeId);
    int countAreaOverlap(RemoteArea r);
    int insertArea(RemoteArea r);
    int updateArea(RemoteArea r);
    int deleteArea(RemoteArea r);
    int countAreaReferences(long remoteAreaPostcodeId);
    List<RemoteArea> listAreas(@Param("postalCode") String postalCode, @Param("area") String area, @Param("source") String source, @Param("dt") LocalDate dt,
                               @Param("unverifiedOnly") boolean unverifiedOnly, @Param("size") int size, @Param("offset") long offset);
    long countAreas(@Param("postalCode") String postalCode, @Param("area") String area, @Param("source") String source, @Param("dt") LocalDate dt, @Param("unverifiedOnly") boolean unverifiedOnly);
}
