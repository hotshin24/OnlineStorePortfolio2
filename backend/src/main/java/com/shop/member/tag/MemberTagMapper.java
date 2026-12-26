package com.shop.member.tag;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 회원에게 붙은 태그. 잠금 차례: 회원 → 동의 → 태그 → 붙은 태그 */
@Mapper
public interface MemberTagMapper {

    class Tag {
        public long tagId;
        public String assignmentRuleJson;
        public int assignmentRuleVer;
        public Integer defaultValidDayCnt;
    }

    class MemberTag extends Audited {
        public long memberTagId;
        public long memberId;
        public long tagId;
        public String tagAssignmentMethodCd;
        public LocalDateTime assignedAt;
        public Integer assignmentRuleVer;
        public String assignmentBasisJson;
        public Long assignmentBatchRunId;
        public LocalDateTime lastRuleMatchedAt;
        public LocalDateTime validUntilAt;
    }

    // ---- 바로 떼기와 지우기
    /** 조건으로 붙은 열린 태그를 모두 뗀다 */
    int releaseRuleTags(@Param("memberId") long memberId, @Param("reason") String reason, @Param("at") LocalDateTime at, @Param("runId") Long runId, @Param("w") Audited w);
    int deleteAll(@Param("memberId") long memberId);

    // ---- 계정 병합
    /** 두 회원의 태그 행을 번호 순으로 잠근다 */
    List<Long> lockOfMembers(@Param("s") long s, @Param("t") long t);
    /** 조건으로 붙은 것은 뗀 기록까지 지운다 */
    int deleteRuleTags(@Param("memberId") long memberId);
    /** 남는 회원에게 같은 태그가 붙어 있으면 없어지는 쪽을 닫는다 */
    int closeDuplicates(@Param("s") long s, @Param("t") long t, @Param("at") LocalDateTime at, @Param("w") Audited w);
    int move(@Param("s") long s, @Param("t") long t, @Param("w") Audited w);

    // ---- 밤 작업
    /** 지금 맞춤 기획전에 동의한 정상 회원, 회원 번호 순 */
    List<Long> findConsented(@Param("after") long after, @Param("limit") int limit);
    /** 회원을 잠근 뒤 다시 본다 */
    boolean isConsented(@Param("memberId") long memberId);
    /** 동의가 없는데 조건 태그가 붙어 있는 회원 */
    List<Long> findUnconsentedWithRuleTags(@Param("after") long after, @Param("limit") int limit);
    /** 탈퇴했는데 태그가 남은 회원 */
    List<Long> findWithdrawnWithTags(@Param("after") long after, @Param("limit") int limit);

    /** 쓰는 중인 조건 태그. 붙이는 동안 조건을 고치지 못하게 공유로 잡는다. 번호 순 */
    List<Tag> lockRuleTagsShared();
    List<Tag> findRuleTags();

    /** since 뒤에 구매를 확정한 주문 가운데 조건에 맞는 상품이 하나라도 있는 주문의 수 */
    int countOrders(@Param("memberId") long memberId, @Param("since") LocalDate since, @Param("r") TagRule rule);

    /** 이 회원의 조건으로 붙은 열린 태그 */
    List<MemberTag> lockOpenRuleTags(@Param("memberId") long memberId);
    int insert(MemberTag t);
    int markMatched(@Param("id") long id, @Param("at") LocalDateTime at, @Param("w") Audited w);
    int release(@Param("id") long id, @Param("reason") String reason, @Param("at") LocalDateTime at, @Param("runId") Long runId, @Param("w") Audited w);

    List<Long> findExpired(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    /** 사용을 멈추거나 지운 태그가 붙어 있는 것 */
    List<Long> findStopped(@Param("after") long after, @Param("limit") int limit);
    List<Long> findReleasedBefore(@Param("before") LocalDateTime before, @Param("after") long after, @Param("limit") int limit);
    int deleteReleased(@Param("id") long id, @Param("before") LocalDateTime before);
}
