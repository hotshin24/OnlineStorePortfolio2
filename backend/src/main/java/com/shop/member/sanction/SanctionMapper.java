package com.shop.member.sanction;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 회원 제재. 쓰는 처리는 늘 회원 행 → 제재 행 순으로 잠근다 */
@Mapper
public interface SanctionMapper {
    Long findMemberIdByNo(String memberNo);
    /** 회원 상태. 잠근다 */
    String lockMemberStatus(long memberId);
    int changeMemberStatus(@Param("memberId") long memberId, @Param("from") String from, @Param("to") String to, @Param("now") LocalDateTime now, @Param("row") Audited row);
    Long findMemberIdOf(long sanctionId);
    List<SanctionRow> lockByMember(long memberId);
    List<SanctionRow> findByMember(long memberId);
    /** 잠그지 않고 지금 유효한 제한만 */
    List<String> findEffectiveTypes(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
    int countOrder(@Param("id") long id, @Param("memberId") long memberId);
    int countPayment(@Param("id") long id, @Param("memberId") long memberId);
    int countClaim(@Param("id") long id, @Param("memberId") long memberId);
    int clearTexts(@Param("memberId") long memberId, @Param("row") Audited row);
    /** 이 제재의 마지막 해제 요청 이력. 거절되었거나 승인된 것도 준다 */
    com.shop.common.history.StatusHistRow findLastReleaseRequest(long sanctionId);
    /** 탈퇴 확정: 해제 요청·거절·승인 이력에 적은 글을 비운다 */
    int clearHistoryTexts(@Param("memberId") long memberId, @Param("row") Audited row);
    int insert(SanctionRow r);
    int update(SanctionRow r);
    List<Map<String, Object>> list(@Param("status") String status, @Param("type") String type, @Param("releaseRequested") boolean releaseRequested, @Param("size") int size, @Param("offset") long offset);
    long count(@Param("status") String status, @Param("type") String type, @Param("releaseRequested") boolean releaseRequested);
    /** 기간이 지났는데 아직 "적용"인 제재가 있거나, 전체 정지가 유효한데 상태가 정상인 회원. 번호 순 */
    List<Long> findMembersToSync(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("size") int size);

    // ---------------- 매일 검증 (SanctionChecks)
    List<String> check(@Param("rule") String rule, @Param("now") LocalDateTime now, @Param("lagged") LocalDateTime lagged);
    /** 승인 없이 건 제한이 있고, 예정한 기간을 모두 더하면 30일을 넘는 회원. 자세한 판정은 SanctionChecks가 한다 */
    List<Long> findSumCandidates(@Param("limitDays") int limitDays);
}
