package com.shop.member.mapper;

import com.shop.member.domain.AccountRows.EmailCode;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.AccountRows.EmailAccount;
import com.shop.member.domain.AccountRows.GuardState;
import com.shop.member.domain.AccountRows.IdentityWrite;
import com.shop.member.domain.AccountRows.Write;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 회원 탈퇴·내 정보 변경 (회원결정 39·28·6·2, 구현 IM-237 A~IM-246 A).
 * 상태를 바꾸는 UPDATE는 모두 이전 상태를 조건에 넣는 조건부 UPDATE이고, 0행이면 서비스가 거절한다.
 */
@Mapper
public interface MemberAccountMapper {

    /** 탈퇴 확정 때 분리 보관할 이름·연락처 (28-8, 구현 IM-862 A) */
    java.util.Map<String, Object> findContact(@Param("memberId") long memberId);

    /** 요청마다 회원 상태만 읽는다 (탈퇴 유예 차단 필터, IM-240 A) */
    String findStatus(long memberId);

    MemberState lockMember(long memberId);

    MemberState findMember(long memberId);

    /** 정상 회원만 탈퇴 유예로 (39-3, C-127, C-153). 기타 사유의 내용은 서비스가 검사한다 */
    int requestWithdrawal(@Param("w") Write w);

    /** 유예 중 첫 조회 때 한 번만 철회 안내 (39-4, C-129, C-146): 비어 있고 예정 시각 전일 때만 */
    int promptRevocation(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("w") Write audit);

    /** 철회: 예정 시각 전 유예 회원만 (C-125, C-146). 1차에는 제재 테이블이 없어 늘 정상으로 (C-130) */
    int revokeWithdrawal(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("deferred") boolean deferred, @Param("w") Write audit);

    /** 탈퇴 확정 대상: 예정 시각이 지난 유예 회원 (C-138) */
    List<Long> findWithdrawalTargets(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    /** 국외 이전 동의 이력이 한 번이라도 있는지 (28-6, C-135 A, 구현 IM-242 A) */
    int countAnalyticsTransferConsent(long memberId);

    /** 탈퇴 확정 비식별화 (28-1, 28-2, C-133, C-140): 예정 시각이 지난 유예 회원만 */
    int confirmWithdrawal(@Param("w") Write w);

    int deleteDetail(long memberId);

    int deleteLoginAccounts(long memberId);

    /** 기기·세션은 토큰 행 먼저, 기기 행 나중 (자기 참조 FK, 28-4, C-205) */
    int deleteTokens(long memberId);

    int deleteDevices(long memberId);

    /** 이 기기를 뺀 다른 기기의 살아 있는 토큰 행 폐기 (탈퇴 신청 C-184, 비밀번호 변경 IM-244 A). keepDeviceId가 NULL이면 모두 */
    int revokeOtherDevices(@Param("memberId") long memberId, @Param("keepDeviceId") Long keepDeviceId, @Param("reason") String reason,
                           @Param("now") LocalDateTime now, @Param("w") Write audit);

    Long findIdByNickname(String nickname);

    int updateNickname(@Param("memberId") long memberId, @Param("nickname") String nickname, @Param("w") Write audit);

    String findPreviousPasswordHash(long memberId);

    int updatePassword(@Param("memberId") long memberId, @Param("hash") String hash, @Param("previousHash") String previousHash,
                       @Param("now") LocalDateTime now, @Param("nextNotice") java.time.LocalDate nextNotice, @Param("w") Write audit);

    int postponePasswordNotice(@Param("memberId") long memberId, @Param("nextNotice") java.time.LocalDate nextNotice, @Param("w") Write audit);

    int updateEmail(@Param("memberId") long memberId, @Param("emailEnc") byte[] emailEnc, @Param("emailHash") byte[] emailHash,
                    @Param("hashKeyVer") String hashKeyVer, @Param("now") LocalDateTime now, @Param("w") Write audit);

    // ---- 이메일 변경 인증번호 (SYS_VERIFICATION_CODE, 목적 EMAIL_CHANGE, SY-16 A·SY-17 A) ----

    LocalDateTime findLastEmailCodeAt(long memberId);

    int invalidateOpenEmailCodes(@Param("memberId") long memberId, @Param("reason") String reason, @Param("now") LocalDateTime now,
                                 @Param("w") Write audit);

    int insertEmailCode(EmailCode row);

    EmailCode lockLatestOpenEmailCode(long memberId);

    int verifyEmailCode(@Param("id") long id, @Param("hash") byte[] hash, @Param("now") LocalDateTime now, @Param("w") Write audit);

    int recordEmailCodeFailure(@Param("id") long id, @Param("now") LocalDateTime now, @Param("w") Write audit);

    int expireEmailCode(@Param("id") long id, @Param("now") LocalDateTime now, @Param("w") Write audit);

    // ---- 계정 찾기·재설정·잠금 해제·탈퇴 비밀번호 확인 (구현 IM-369 A~IM-375 A) ----
    int countAliveOnDevice(@Param("memberId") long memberId, @Param("deviceId") long deviceId, @Param("now") java.time.LocalDateTime now);

    /** 이 로그인의 살아 있는 리프레시 토큰 행을 잠근다. 비어 있으면 이미 끊긴 로그인 */
    java.util.List<Long> lockLiveTokens(@Param("memberId") long memberId, @Param("session") String session);

    GuardState findGuardState(@Param("memberId") long memberId, @Param("deviceId") Long deviceId, @Param("session") String session);

    /** 관리자 대신 처리: 회원번호로 회원 ID (IM-882 A) */
    Long findIdByMemberNo(String memberNo);

    int updateTestAccount(@Param("memberId") long memberId, @Param("yn") String yn, @Param("w") Write audit);

    String findTestAccountYn(long memberId);
    EmailAccount lockEmailAccount(long memberId);
    Long findMemberIdByResetToken(byte[] hash);
    int setResetToken(@Param("loginAccountId") long loginAccountId, @Param("hash") byte[] hash, @Param("expiresAt") LocalDateTime expiresAt,
                      @Param("w") Write audit);
    int resetPassword(@Param("loginAccountId") long loginAccountId, @Param("hash") String hash, @Param("previousHash") String previousHash,
                      @Param("now") LocalDateTime now, @Param("nextNotice") java.time.LocalDate nextNotice, @Param("unlock") boolean unlock,
                      @Param("w") Write audit);
    int unlockLogin(@Param("loginAccountId") long loginAccountId, @Param("w") Write audit);
    int recordPasswordFailure(@Param("loginAccountId") long loginAccountId, @Param("cnt") int cnt, @Param("lockedAt") LocalDateTime lockedAt,
                              @Param("w") Write audit);
    int clearPasswordFailures(@Param("loginAccountId") long loginAccountId, @Param("w") Write audit);
    // ---- 본인 정보 갱신·휴대폰 재할당 (구현 IM-377 A·IM-379 B) ----
    List<Long> findIdsByPhoneHashes(@Param("hashes") List<byte[]> hashes);

    /** 회원 행만 잠근다. 다른 회원을 잠글 때 개인정보를 읽지 않으려고 ID만 돌려준다 */
    Long lockMemberRow(long memberId);
    int updateIdentityMember(IdentityWrite w);
    int updateIdentityDetail(IdentityWrite w);
    int clearReassignedPhone(@Param("memberId") long memberId, @Param("w") Write audit);
    int updateJoinAgeGroup(@Param("memberId") long memberId, @Param("ageGroupCd") String ageGroupCd, @Param("w") Write audit);
    // ---- 회원 매일 검증 (구현 IM-249 A) ----
    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);
}
