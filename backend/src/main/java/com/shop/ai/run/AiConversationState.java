package com.shop.ai.run;

import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;

/**
 * 대화에 이어지는 상태(상품 찾기의 조건, 보인 상품, 뺀 상품)를 여는 곳 (AI-108 B, AI-110 C). 상태의 모양은 엔진이 모른다.
 * 접수 트랜잭션 안에서 부르므로 DB와 모델을 부르지 않는 계산이어야 한다.
 */
public interface AiConversationState {

    boolean supports(String agentCd);

    /** 바뀌지 않는 상태 하나. 도구는 받은 것을 고치지 않고 새 상태를 결과(Rows.state)에 담는다 */
    Object open(Opening o) throws Refused;

    /** 질문 앞에 붙여 모델에 알려 줄 지금 조건과 보인 상품의 차례. 없으면 빈 글 */
    String note(Object state);

    /** 이 대화에서 고객에게 보인 상품인가 (더 보기로 보인 것까지) */
    boolean shown(Object state, String styleNo);

    /**
     * @param conversationNo 새 대화면 null
     * @param lastRunNo      같은 대화의 마지막 성공한 실행, 없으면 null
     * @param lastAnswer     그 답의 저장한 본문, 없으면 null
     * @param stateToken     화면이 보낸 것, 없으면 null
     * @param choice         고른 단추. 엔진이 lastAnswer에서 찾은 것이고 없으면 null
     */
    record Opening(long memberId, String conversationNo, String lastRunNo, JsonNode lastAnswer, String stateToken, JsonNode choice, LocalDateTime now) {}

    /** 남의 것, 끝난 대화, 고친 토큰, 바탕 실행이나 조건이 바뀐 것. 까닭은 고객에게 가르지 않는다 */
    class Refused extends RuntimeException {
        public Refused(String why) { super(why); }
    }
}
