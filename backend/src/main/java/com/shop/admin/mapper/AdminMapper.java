package com.shop.admin.mapper;

import com.shop.admin.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AdminMapper {

    AdminUserRow lockUserByLoginId(String loginId);

    AdminUserRow lockUser(long adminUserId);

    /** 인증 실패 1회: 실패 수 +1, 기준에 닿으면 같은 문장에서 잠금 (AD-6 A). 이전 상태 조건(사용·대기) */
    int recordFailure(@Param("row") AdminUserRow row, @Param("limit") int limit, @Param("now") LocalDateTime now);

    /** 2차 인증 성공: 실패 수 0, 마지막 로그인 */
    int recordLoginSuccess(AdminUserRow row);

    int changePassword(AdminUserRow row);

    int insertPermissionChangeHist(AccessRightChangeHistRow row);

    // 세션
    int insertSession(AdminSessionRow row);

    AdminSessionRow findSessionByHash(byte[] tokenHash);

    AdminSessionRow findSession(@org.apache.ibatis.annotations.Param("adminSessionId") long adminSessionId);

    AdminSessionRow lockSession(long adminSessionId);

    int touchSession(AdminSessionRow row);

    int verifySessionSecondFactor(AdminSessionRow row);

    int endSession(AdminSessionRow row);

    /** 그 관리자의 열린 세션을 모두 끊는다 (잠금·퇴사·역할 회수, AD-15 A) */
    int endOpenSessions(@Param("adminUserId") long adminUserId, @Param("reason") String reason, @Param("now") LocalDateTime now,
                        @Param("row") AdminSessionRow audit);

    // 인증번호
    int insertVerificationCode(VerificationCodeRow row);

    VerificationCodeRow lockLatestOpenCode(@Param("targetId") long adminUserId);

    int invalidateOpenCodes(@Param("targetId") long adminUserId, @Param("reason") String reason, @Param("now") LocalDateTime now,
                            @Param("row") VerificationCodeRow audit);

    int recordCodeFailure(@Param("row") VerificationCodeRow row, @Param("now") LocalDateTime now);

    int verifyCode(@Param("row") VerificationCodeRow row, @Param("now") LocalDateTime now);

    int invalidateCode(@Param("row") VerificationCodeRow row, @Param("reason") String reason, @Param("now") LocalDateTime now);

    LocalDateTime findLastSentAt(byte[] recipientHash);

    int countSentSince(@Param("recipientHash") byte[] recipientHash, @Param("since") LocalDateTime since);

    // 접속 기록
    int insertAccessLog(AccessLogRow row);

    /** 조회·가림 해제 접속 기록 (정보주체·사유·대량 조회 칸까지, IM-320 A) */
    int insertQueryAccessLog(AccessLogRow row);

    /** 다운로드 대상 회원 상세 (SY-10 A). log는 insertQueryAccessLog로 넣은 행 */
    int insertAccessSubjects(@Param("log") AccessLogRow log, @Param("memberIds") java.util.List<Long> memberIds);

    // 권한·담당 범위
    List<String> findEffectivePermissions(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);

    /** 효력 있는 창고 범위: 전체면 -1, 아니면 창고 ID */
    List<Long> findWarehouseScopes(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);

    AdminUserRow findUser(long adminUserId);

    /** 브랜드 범위: 전체 담당, 그 브랜드, 또는 그 브랜드의 상위 브랜드를 담당하면 1 이상 (AD-13 A, IM-149 A) */
    int countBrandScope(@org.apache.ibatis.annotations.Param("adminUserId") long adminUserId, @org.apache.ibatis.annotations.Param("brandId") long brandId,
                        @org.apache.ibatis.annotations.Param("now") java.time.LocalDateTime now);

    List<Long> findBrandScopes(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);

    /** 관리자 작업 로그 (구현 IM-215 A) */
    int insertActionLog(com.shop.admin.domain.ActionLogRow row);
}
