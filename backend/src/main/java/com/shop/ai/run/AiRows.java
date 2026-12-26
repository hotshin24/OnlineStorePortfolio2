package com.shop.ai.run;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** AI 테이블 5개의 행 (V28) */
public final class AiRows {

    private AiRows() {}

    public static class Version extends Audited {
        public Long aiAgentVersionId, useStartedByAdminUserId;
        public String aiAgentCd, agentVersionStatusCd, changeReasonCn, instructionCn, modelVendorCd, modelNm, modelOptionJson, toolListJson, resultSchemaJson, applicationVer;
        public int agentVer, modelCallLimitCnt, toolCallLimitCnt, childRunLimitCnt, requestOutputTokenLimitCnt;
        public long runInputTokenLimitCnt, runOutputTokenLimitCnt, requestInputTokenLimitCnt, modelCallTimeoutSecondCnt, runTimeoutSecondCnt;
        public byte[] contentHash;
        public BigDecimal inputTokenUnitPriceAmt, outputTokenUnitPriceAmt, cacheReadTokenUnitPriceAmt, cacheWriteTokenUnitPriceAmt, runCostLimitAmt;
        public LocalDate unitPriceVerifiedDt;
        public LocalDateTime useStartedAt, useEndedAt;
    }

    public static class Conversation extends Audited {
        public Long aiConversationId, memberId, adminUserId, startTargetRowId;
        public String conversationNo, aiUserTypeCd, aiAgentCd, salesChannelCd, startScreenFunctionCd, startTargetTableNm;
        public LocalDateTime startedAt, expiresAt;
    }

    public static class Run extends Audited {
        public Long aiRunId, aiConversationId, parentAiRunId, aiAgentVersionId, memberId, adminUserId, targetRowId;
        public int childSn;
        public String runNo, aiUserTypeCd, requestKeyVal, hashKeyVer, screenFunctionCd, targetTableNm, aiRunStatusCd, failureReasonCd, progressStepCd, aiBudgetTypeCd;
        public byte[] requestContentHash, questionEnc, answerEnc;
        public LocalDateTime acceptedAt, startedAt, endedAt, expiresAt, cancelRequestedAt;
        public BigDecimal expectedCostAmt, actualCostAmt;
        public LocalDate piiRetentionBaseDt, piiRetentionEndDt;
        /** 조회할 때만 */
        public String conversationNo, aiAgentCd, modelVendorCd, salesChannelCd;
        public Integer toolCallCnt;
        public Long inputTokens, outputTokens;
    }

    public static class ModelCall extends Audited {
        public Long aiModelCallId, retryOfAiModelCallId;
        public long aiRunId, permitWaitMillisecondCnt, inputTokenCnt, outputTokenCnt, cacheReadTokenCnt, cacheWriteTokenCnt;
        public int callSn, modelTurnSn, attemptSn;
        public String respondedModelNm, vendorRequestNo, modelCallStatusCd, stopReasonCd, failureReasonCd, vendorResultCodeRawVal, usageVerifiedYn;
        public LocalDateTime requestedAt, respondedAt;
        public BigDecimal costAmt;
    }

    public static class ToolCall extends Audited {
        public Long aiToolCallId, aiModelCallId;
        public long aiRunId;
        public int callSn;
        public Integer replyCallSn, resultCnt, sentCharacterCnt, freeTextCharacterCnt;
        public String modelCallRefVal, toolCd, aiExecutionLevelCd, menuCd, permissionActionCd, rejectionReasonCd, appliedScopeJson, parameterJson,
                toolCallStatusCd, failureReasonCd, resultTruncatedYn, evidenceJson;
        public LocalDateTime startedAt, endedAt, queryBaseAt;
    }

    /** 오늘 예산 구분별로 쓴 돈: 끝난 행은 실제 비용, 아니면 예상 비용 */
    public static class Spent {
        public String aiBudgetTypeCd;
        public BigDecimal amount;
    }

    /** 끝난 답이 읽은 업무 자료 한 종류 (IM-1027) */
    public static class Read {
        public String toolCd, menuCd, appliedScopeJson;
    }

    public static class Reviewed {
        public Long brandId;
        public int childCnt;
    }

    public static class StyleUnit {
        public String styleNo, styleNm, largeCategoryCd;
    }
}
