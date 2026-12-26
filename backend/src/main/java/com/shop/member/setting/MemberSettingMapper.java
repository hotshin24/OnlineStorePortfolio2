package com.shop.member.setting;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 회원 개인 설정 (C-326 A, V270). 회원마다 한 행. 지금은 정보성 알림의 수신 여부만 읽고 쓴다 */
@Mapper
public interface MemberSettingMapper {

    class Row extends Audited {
        public long memberId;
        public String restockNotificationYn;
        public String launchNotificationYn;
        public String priceDropNotificationYn;
        public long rowVer;
    }

    /** 표의 기본값으로 한 행. 이미 있으면 그대로 둔다 */
    int insertDefault(Row row);

    Row find(@Param("memberId") long memberId);

    int updateNotifications(Row row);

    int turnOnPriceDrop(Row row);

    int delete(@Param("memberId") long memberId);
}
