package com.shop.ai.run;

import com.shop.ai.run.AiRows.Conversation;
import com.shop.ai.run.AiRows.Run;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 회원 모듈이 부르는 AI 쪽 창구 */
@Service
public class AiMemberSupport {

    private final AiMapper mapper;

    public AiMemberSupport(AiMapper mapper) { this.mapper = mapper; }

    /** 탈퇴 확정: 도는 실행을 끝내고, 질문·답·내용 해시를 비우고, 실행과 대화의 회원 연결을 끊는다. 횟수와 비용 기록은 남는다 (AI-80 A) */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forget(long memberId, LocalDateTime now) {
        for (long id : mapper.findActiveOfMember(memberId)) {
            Run r = new Run();
            r.aiRunId = id;
            r.endedAt = now;
            if (mapper.lockOpen(id, null) == null) continue;
            AiRunStore.closeOpenCalls(mapper, id, now);   // 늦은 답이 비용을 바꾸지 못하게 먼저 닫고 비용을 더한다
            mapper.revokeRun(r);
        }
        Run r = new Run();
        r.memberId = memberId;
        r.endedAt = now;
        mapper.unlinkRuns(r);
        Conversation c = new Conversation();
        c.memberId = memberId;
        c.startedAt = now;
        mapper.unlinkConversations(c);
    }
}
