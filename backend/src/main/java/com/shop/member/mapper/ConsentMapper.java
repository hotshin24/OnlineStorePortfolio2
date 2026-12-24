package com.shop.member.mapper;

import com.shop.common.persistence.Audited;
import com.shop.member.domain.ConsentRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ConsentMapper {

    /** 동의 1행을 현재 행으로 넣는다 (CURRENT_YN Y). 가입은 항목마다, 마이페이지는 바뀐 항목만 (C-198 A). */
    int insert(ConsentRow row);

    /** 회원의 현재 행 (항목마다 최대 1행, 함수 UK) */
    List<ConsentRow> findCurrent(@Param("memberId") long memberId);

    /** 이전 현재 행을 내림: CURRENT_YN N, 안내 발송 일시는 새 현재 행으로 옮기므로 비움 (C-201 A, CK_MBR_CONSENT_NOTICE_SENT_AT) */
    int retire(@Param("consentId") long consentId, @Param("w") Audited audit);

    /** 탈퇴 확정: 모든 동의 행의 현재 표시를 풀고 안내 발송 일시와 요청 IP를 비움. 증빙(항목·일시·버전)은 그대로 (C-200 A, STB-70) */
    int closeOnWithdrawal(@Param("memberId") long memberId, @Param("w") Audited audit);

    /** 이미 탈퇴한 회원 중 위 값이 남은 회원 (STB-70 전에 확정된 회원 정리용), 회원 ID 순 */
    List<Long> findWithdrawnWithOpenConsents(@Param("afterId") long afterId, @Param("limit") int limit);

    /** 광고 수신 처리 결과 통지 결과 반영 (NT-62 A): 목록의 광고 행 중 아직 비어 있는 행에 같은 시각 */
    int markResultNotified(@Param("ids") List<Long> ids, @Param("at") LocalDateTime at, @Param("w") Audited audit);
}
