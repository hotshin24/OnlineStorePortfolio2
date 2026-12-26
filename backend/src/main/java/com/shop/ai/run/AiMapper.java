package com.shop.ai.run;

import com.shop.ai.run.AiRows.Conversation;
import com.shop.ai.run.AiRows.ModelCall;
import com.shop.ai.run.AiRows.Run;
import com.shop.ai.run.AiRows.Spent;
import com.shop.ai.run.AiRows.StyleUnit;
import com.shop.ai.run.AiRows.ToolCall;
import com.shop.ai.run.AiRows.Version;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** AI 실행 저장. 상태를 바꾸는 UPDATE는 모두 이전 상태를 조건으로 하고, 0행이면 이미 다른 쪽이 끝낸 것이다 */
@Mapper
public interface AiMapper {

    List<Version> findVersions(@Param("agentCd") String agentCd);

    Version findLastVersion(@Param("agentCd") String agentCd);

    Version findInUse(@Param("agentCd") String agentCd);

    void insertVersion(Version v);

    int endUse(Version v);

    int startUse(Version v);

    /** 주인·에이전트가 맞고 아직 이어 물을 수 있는 대화. 없으면 null */
    Conversation findOpenConversation(@Param("no") String no, @Param("memberId") Long memberId, @Param("adminUserId") Long adminUserId,
                                      @Param("agentCd") String agentCd, @Param("now") LocalDateTime now);

    void insertConversation(Conversation c);

    int addQuestion(Conversation c);

    /** 같은 대화에서 끝난 질문과 답, 최근 것부터 */
    List<Run> findPreviousTurns(@Param("conversationId") long conversationId, @Param("limit") int limit);

    Run findByRequestKey(@Param("memberId") Long memberId, @Param("adminUserId") Long adminUserId, @Param("key") String key);

    /** 주인이 아니면 null */
    Run findOwn(@Param("runNo") String runNo, @Param("memberId") Long memberId, @Param("adminUserId") Long adminUserId);

    int countActive(@Param("memberId") Long memberId, @Param("adminUserId") Long adminUserId);

    int countAcceptedSince(@Param("memberId") Long memberId, @Param("adminUserId") Long adminUserId, @Param("since") LocalDateTime since);

    List<Spent> sumSpentSince(@Param("since") LocalDateTime since);

    int countSpendLimitAfter(@Param("after") LocalDateTime after, @Param("acceptedFrom") LocalDateTime acceptedFrom);

    void insertRun(Run r);

    int startRun(Run r);

    /** 다음 호출을 적기 전에. 취소되었거나 닫힌 실행이면 0행 */
    int progress(Run r);

    int requestCancel(Run r);

    int cancelAccepted(Run r);

    /** 차례를 기다리다 시간이 지남 */
    int queueTimeout(Run r);

    /** 끝 상태로. 성공은 취소를 요청하지 않았을 때만 된다. 실제 비용은 그 실행의 모델 호출 비용 합이다 */
    int endRun(Run r);

    /** 끝나지 않은 자식을 번호 순으로 잠그고 돌려준다. 부모보다 먼저 부른다 */
    List<Long> lockOpenChildren(@Param("parentId") long parentId);

    /** 끝나지 않은 실행을 잠근다. 이미 끝났거나, expiredAt을 주었는데 아직 만료되지 않았으면 null */
    Long lockOpen(@Param("runId") long runId, @Param("expiredAt") LocalDateTime expiredAt);

    /** 서버 중단으로 닫음. lockOpen으로 확인하고, 호출을 먼저 닫은 뒤 부른다(비용을 여기서 더한다) */
    int expireRun(Run r);

    List<Long> findExpired(@Param("now") LocalDateTime now);

    /** 화면에 보일 자식: 도우미, 상태, 질문, 답, 시각, 그 자식의 모델 호출이 쓴 토큰과 비용(actualCostAmt) */
    List<Run> findChildViews(@Param("parentId") long parentId);

    /** 상품 이름과 대분류: 회의실의 글에서 세는 말을 고르는 데 쓴다 */
    List<StyleUnit> findStyleUnits(@Param("styleNos") java.util.Collection<String> styleNos);

    /** 이 글에 이름이 그대로 적힌 상품. 긴 이름부터 */
    List<StyleUnit> findNamedStyles(@Param("text") String text);

    /** 자식마다의 도구 호출: 번호 순. 무엇을 조회했는지 정하는 데 쓴다 (AiReading) */
    List<ToolCall> findChildCalls(@Param("parentId") long parentId);

    /** 만료를 늘린다. 자식 → 부모 순으로 잠근다: 끝맺음(finishParent)과 진행 표시(progress)도 같은 순서라 1분마다의 연장이 끝맺음과 서로 막지 않는다. 한 트랜잭션에서 부른다 */
    default void extend(Collection<Long> ids, LocalDateTime expiresAt) {
        extendChildren(ids, expiresAt);
        extendOwn(ids, expiresAt);
    }

    int extendChildren(@Param("ids") Collection<Long> ids, @Param("expiresAt") LocalDateTime expiresAt);

    int extendOwn(@Param("ids") Collection<Long> ids, @Param("expiresAt") LocalDateTime expiresAt);

    List<Long> findCancelRequested(@Param("ids") Collection<Long> ids);

    void insertModelCall(ModelCall c);

    int endModelCall(ModelCall c);

    /** 실행 중이고 취소되지 않았으면 1. 자식이면 부모도 본다 */
    int countRunning(@Param("runId") long runId);

    int deleteUncalled(@Param("runId") long runId, @Param("callSn") int callSn);

    void insertToolCall(ToolCall c);

    int endToolCall(ToolCall c);

    int saveEvidence(ToolCall c);

    /** 탈퇴 확정: 이 회원의 실행을 모두 잠근다 */
    List<Run> lockOfMember(@Param("memberId") long memberId);

    int revokeModelCalls(@Param("aiRunId") long runId, @Param("at") LocalDateTime at);

    int revokeToolCalls(@Param("aiRunId") long runId, @Param("at") LocalDateTime at);

    /** 이 실행과 그 자식이 읽은 업무 자료: 성공한 도구 호출의 메뉴와 적용한 담당 범위 */
    List<AiRows.Read> findReads(@Param("runId") long runId);

    /** 점검한 상품의 브랜드와 자식 수. 접수 때 상품을 적지 못했으면 브랜드가 null */
    AiRows.Reviewed findReviewed(@Param("runId") long runId);

    /** 도는 실행을 권한 회수로 끝냄 (탈퇴) */
    int revokeRun(@Param("aiRunId") long runId, @Param("at") LocalDateTime at);

    int unlinkModelCalls(@Param("memberId") long memberId);

    int unlinkToolCalls(@Param("memberId") long memberId);

    int unlinkRuns(@Param("memberId") long memberId, @Param("day") LocalDateTime day);

    int unlinkConversations(@Param("memberId") long memberId, @Param("day") LocalDateTime day);

    int closeOpenModelCalls(ModelCall c);

    int closeOpenToolCalls(ToolCall c);

    /** 공통코드 정책값의 지금 값 */
    String findPolicyValue(@org.apache.ibatis.annotations.Param("group") String group, @org.apache.ibatis.annotations.Param("code") String code);

    /** 부모가 도는 중이 아니거나 취소를 눌렀으면 0행 */
    int insertSkipped(Run r);

    int insertChild(Run r);

    int endChild(Run r);

    List<Run> findChildAnswers(@Param("parentId") long parentId);

    int insertCustomer(Run r);

    /** 지금 도는 가상 고객. 여러 차례를 함께 열어도 합쳐서 센다 */
    int countActiveCustomers();

    Run findCustomer(@Param("runNo") String runNo, @Param("adminUserId") long adminUserId);

    /** 자식의 번호, 상태, 끝난 일시만 */
    List<Run> findChildren(@Param("parentId") long parentId);

    /** 아직 닫지 않은 가상 고객 시험(부모) */
    List<Run> findOpenTestRuns();
}
