package com.shop.member.social;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 소셜 로그인 계정 행(MBR_LOGIN_ACCOUNT, 로그인 수단이 EMAIL이 아닌 행)과 외부 인증 연동 로그의 소셜 이벤트 행 (구현 IM-925 A) */
@Mapper
public interface SocialAccountMapper {

    class Row extends Audited {
        public Long loginAccountId;
        public Long memberId;
        public String loginTypeCd;
        public String externalAccountIdentifierVal;
        public byte[] providerProfileJsonEnc;
        public byte[] providerRefreshTokenEnc;
        public Integer providerTokenRevocationAttemptCnt;
        public LocalDateTime lastLoginAt;
        public String memberStatusCd;
        public LocalDateTime createdAtValue;
    }

    class Event extends Audited {
        public Long memberId;
        public LocalDateTime occurredAt;
        public String requestIp;
        public String loginTypeCd;
        public String externalAccountIdentifierVal;
        public String eventTypeCd;
        public String resultCd;
        public String providerErrorRawVal;
        public String failureReasonCn;
    }

    /** 이메일 행 포함 회원의 로그인 수단 (해제 대기 행 포함, 화면은 시도 횟수 0인 행만 연결됨으로) */
    record Method(String loginTypeCd, LocalDateTime connectedAt, LocalDateTime lastLoginAt, int revokeAttemptCnt) {}

    /** 잠그지 않고 계정의 주인만 (회원 행을 먼저 잠그려고) */
    Long findMemberIdByExternal(@Param("type") String type, @Param("externalId") String externalId);

    Row lockByExternal(@Param("type") String type, @Param("externalId") String externalId);

    Row lockByMemberAndType(@Param("memberId") long memberId, @Param("type") String type);

    Row lockById(long loginAccountId);

    int insertSocial(Row row);

    int updateLogin(Row row);

    int markRevokePending(@Param("id") long loginAccountId, @Param("attempt") int attempt, @Param("w") Row w);

    int deleteById(long loginAccountId);

    List<Method> methods(long memberId);

    List<Long> socialIdsOfMember(long memberId);

    List<Long> findRevokePending(@Param("after") long after, @Param("limit") int limit);

    int insertEvent(Event e);

    /** 소셜 가입: 제공자가 인증한 이메일이면 인증 Y (30-7) */
    int markEmailVerified(@Param("memberId") long memberId, @Param("at") LocalDateTime at, @Param("w") Row w);
}
