package com.shop.member.mapper;

import com.shop.member.domain.DeviceSessionRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface DeviceSessionMapper {

    DeviceSessionRow findDevice(@Param("memberId") long memberId, @Param("deviceIdentifierVal") String deviceIdentifierVal);

    int insertDevice(DeviceSessionRow row);

    int touchDevice(DeviceSessionRow row);

    int insertToken(DeviceSessionRow row);

    DeviceSessionRow findTokenByHash(byte[] refreshTokenHash);

    /** 회전: 아직 회전·폐기되지 않았고 만료 전인 행만 (조건부 UPDATE, 7-3, C-111). */
    int rotate(DeviceSessionRow row);

    /** 같은 계열의 폐기되지 않은 토큰 행을 모두 폐기한다 (재사용 감지 7-3, 로그아웃). */
    int revokeFamily(@Param("family") String family, @Param("reason") String reason, @Param("now") LocalDateTime now,
                     @Param("row") DeviceSessionRow audit);
}
