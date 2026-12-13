package com.shop.member.mapper;

import com.shop.member.domain.IdentityVerificationLogRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface IdentityVerificationLogMapper {

    int insertRequested(IdentityVerificationLogRow row);

    IdentityVerificationLogRow findRequestedByTransactionNo(String vendorTransactionNo);

    /** 요청 중(REQUESTED)인 행만 결과로 바꾼다. */
    int complete(IdentityVerificationLogRow row);

    IdentityVerificationLogRow find(@Param("id") long id, @Param("occurredAt") LocalDateTime occurredAt);

    /**
     * 결과를 한 번만 쓴다 (C-107, C-108): 성공·미사용·유효 시간 안·목적이 같고 회원 ID가 빈 행만 사용 일시와 회원 ID를 채운다. 0행이면 거부.
     */
    int consumeForJoin(@Param("row") IdentityVerificationLogRow row, @Param("validFrom") LocalDateTime validFrom);

    /** 가입 밖 목적의 결과를 한 번만 쓴다 (구현 IM-368 A). memberId가 null이면(아이디 찾기에서 회원 없음) 사용 일시만 채운다. */
    int consumeForPurpose(@Param("row") IdentityVerificationLogRow row, @Param("purposeCd") String purposeCd, @Param("memberId") Long memberId,
                          @Param("validFrom") LocalDateTime validFrom);
}
