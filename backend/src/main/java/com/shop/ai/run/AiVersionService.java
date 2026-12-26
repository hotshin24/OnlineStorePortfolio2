package com.shop.ai.run;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.run.AiRows.Version;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 설정 버전 (AI-82 A). 코드의 정의가 바뀌면 등록만 하고, 사용 시작은 최고 관리자가 한다 */
@Service
public class AiVersionService {

    private static final Logger log = LoggerFactory.getLogger(AiVersionService.class);

    private final AiMapper mapper;
    private final AiProperties props;
    private final AdminAuthorization authz;
    private final ActionLogWriter actions;
    private final Clock clock;

    public AiVersionService(AiMapper mapper, AiProperties props, AdminAuthorization authz, ActionLogWriter actions, Clock clock) {
        this.mapper = mapper;
        this.props = props;
        this.authz = authz;
        this.actions = actions;
        this.clock = clock;
    }

    /** 마지막 버전과 내용이 같으면 아무것도 하지 않는다. 예전 내용으로 되돌려도 새 버전이 된다 */
    void register(AiDefinition d) {
        Version last = mapper.findLastVersion(d.code());
        byte[] hash = d.contentHash();
        if (last != null && Arrays.equals(last.contentHash, hash)) return;
        Version v = new Version();
        v.aiAgentCd = d.code();
        v.agentVer = last == null ? 1 : last.agentVer + 1;
        v.changeReasonCn = last == null ? "첫 등록" : "배포한 코드의 설정이 바뀜";
        v.instructionCn = d.instruction();
        v.modelVendorCd = d.vendor();
        v.modelNm = d.model();
        v.modelOptionJson = d.optionsJson();
        v.toolListJson = d.toolsJson();
        v.resultSchemaJson = d.resultSchemaJson();
        v.contentHash = hash;
        v.applicationVer = props.applicationVersion();
        v.inputTokenUnitPriceAmt = d.caps().prices().input();
        v.outputTokenUnitPriceAmt = d.caps().prices().output();
        v.cacheReadTokenUnitPriceAmt = d.caps().prices().cacheRead();
        v.cacheWriteTokenUnitPriceAmt = d.caps().prices().cacheWrite();
        v.unitPriceVerifiedDt = d.priceVerified();
        v.modelCallLimitCnt = d.caps().modelCalls();
        v.toolCallLimitCnt = d.caps().toolCalls();
        v.childRunLimitCnt = d.childLimit();
        v.runInputTokenLimitCnt = d.caps().inputTokens();
        v.runOutputTokenLimitCnt = d.caps().outputTokens();
        v.requestInputTokenLimitCnt = d.caps().requestInputTokens();
        v.requestOutputTokenLimitCnt = d.caps().requestOutputTokens();
        v.modelCallTimeoutSecondCnt = d.timing().modelTimeout().toSeconds();
        v.runTimeoutSecondCnt = d.timing().total().toSeconds();
        v.runCostLimitAmt = d.caps().cost();
        try {
            mapper.insertVersion(v);
            log.info("AI 설정 버전 등록 {} v{}", d.code(), v.agentVer);
        } catch (DuplicateKeyException e) {
            log.info("AI 설정 버전을 다른 서버가 먼저 등록함 {} v{}", d.code(), v.agentVer);
        }
    }

    /** 사용 중인 버전. 시작한 것이 없으면 null */
    Version inUse(String agentCd) { return mapper.findInUse(agentCd); }

    static boolean same(Version v, AiDefinition d) { return v != null && Arrays.equals(v.contentHash, d.contentHash()); }

    /** 지금 코드와 내용이 같은 사용 중 버전. 없거나 다르면 null이고 접수를 받지 않는다 */
    Long usable(AiDefinition d) {
        Version v = inUse(d.code());
        return same(v, d) ? v.aiAgentVersionId : null;
    }

    /** 지금 코드와 내용이 같은 등록된 버전. 사용을 시작하지 않았어도 준다. 앱이 켜질 때 등록하므로 늘 있다 */
    long registered(AiDefinition d) {
        return mapper.findVersions(null).stream().filter(v -> v.aiAgentCd.equals(d.code()) && Arrays.equals(v.contentHash, d.contentHash())).findFirst().orElseThrow().aiAgentVersionId;
    }

    public List<Version> list(long adminUserId) {
        requireSuper(adminUserId);
        return mapper.findVersions(null);
    }

    /** 쓰던 버전을 끝내고 이 버전을 쓴다. 지금 코드와 내용이 다른 버전은 시작할 수 없다 */
    @Transactional
    public void start(long adminUserId, String requestIp, long versionId, Map<String, AiDefinition> definitions) {
        requireSuper(adminUserId);
        Version v = mapper.findVersions(null).stream().filter(x -> x.aiAgentVersionId == versionId).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 AI 설정 버전입니다."));
        AiDefinition d = definitions.get(v.aiAgentCd);
        if (d == null || !Arrays.equals(d.contentHash(), v.contentHash)) throw new BusinessException(ErrorCode.AI_UNAVAILABLE, "배포된 코드와 내용이 다른 버전입니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        v.useEndedAt = now;
        v.useStartedAt = now;
        v.useStartedByAdminUserId = adminUserId;
        mapper.endUse(v);
        if (mapper.startUse(v) == 0) throw new BusinessException(ErrorCode.AI_INPUT_INVALID, "등록 상태인 버전만 시작할 수 있습니다.");
        actions.writeWithReasonTogether(adminUserId, "STATUS_CHANGE", "SYS_AI_AGENT_VERSION", requestIp,
                AiRunStore.JSON.writeValueAsString(Map.of("aiAgentVersionId", versionId, "agentCd", v.aiAgentCd, "agentVer", v.agentVer)), "AI 설정 버전 사용 시작", now);
    }

    private void requireSuper(long adminUserId) {
        if (!authz.isSuperAdmin(adminUserId)) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "최고 관리자만 할 수 있습니다.");
    }
}
