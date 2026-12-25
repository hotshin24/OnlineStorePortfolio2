package com.shop.courier.mapper;

import com.shop.courier.domain.AccidentKind;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** 배송 사고 기한 감시 (배송 DC-221 A, 배치 BT-51 A). 읽기만 한다 */
@Mapper
public interface AccidentMonitorMapper {

    /** 도착했는데 기한이 빈, 끝나지 않은 연착 사고 */
    List<Long> findDelaysToFill(@Param("k") AccidentKind kind);

    /** 끝나지 않은 사고 가운데 챙길 것이 하나라도 있는 행. 경계 날짜는 부르는 쪽이 정책값으로 정한다 */
    List<Due> findDue(@Param("k") AccidentKind kind, @Param("today") LocalDate today, @Param("noticeUntil") LocalDate noticeUntil,
                      @Param("supplementUntil") LocalDate supplementUntil, @Param("liabilityUntil") LocalDate liabilityUntil);

    /** 담당 관리자가 사용 중이 아니면 adminUserId는 비어 있다 */
    class Due {
        public long accidentId;
        public Long adminUserId;
        public boolean notice;
        public boolean supplement;
        public boolean followup;
        public boolean compensation;
        public boolean objection;
        public boolean liability;
    }
}
