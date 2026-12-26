package com.shop.ai.run;

import com.shop.ai.agent.AiDefinition;
import com.shop.ai.run.AiRows.Version;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 서비스 15개의 운영 상태: 지금 이 서버가 새 요청을 받는가, 받지 않으면 왜인가. 읽기만 한다. 접수가 쓰는 판단을 그대로 불러 화면과 접수가 어긋나지 않게 한다.
 * 검증이 끝났는지와 지금 도는 실행은 다른 물음이라 여기서 말하지 않는다. 답한 서버 하나의 값이고, 사람마다의 권한과 하루 한도도 다루지 않는다
 */
@Service
public class AiServiceStatus {

    /** 이 서버에 등록되지 않은 것도 보여야 하므로 목록을 따로 둔다. 새 도우미를 더하면 여기에도 적는다 (빠지면 시험이 멈춘다) */
    static final List<String> CUSTOMER = List.of("PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER", "SIZE_HELPER", "STYLIST", "VOICE_SHOPPING"),
            ADMIN = List.of("OPERATIONS_MEETING", "PRICE_REVIEW", "AD_LABEL_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "BUSINESS_SIMULATOR", "PRODUCT_DRAFT", "DESIGN_DOC"),
            TEST = List.of("VIRTUAL_CUSTOMER");

    private final AiEngine engine;
    private final AiVersionService versions;
    private final AiProperties props;
    private final AiMapper mapper;
    private final Clock clock;

    public AiServiceStatus(AiEngine engine, AiVersionService versions, AiProperties props, AiMapper mapper, Clock clock) {
        this.engine = engine;
        this.versions = versions;
        this.props = props.closed(engine.definitions().keySet());   // 접수가 실제로 쓰는 숨김과 같게. 설정이 비면 닫힌 것을 운영 중이라고 하지 않는다
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * @param use            CUSTOMER, ADMIN, TEST
     * @param running        새 요청을 받는다. reasons가 비었을 때만 참
     * @param reasons        MODEL_OFF, SPEND_LIMIT, NOT_REGISTERED, VERSION_NOT_STARTED, VERSION_CHANGED와 AiRunService.Stop. 겹치면 모두
     * @param worksInMeeting 운영 회의실 안에서 일한다. 1:1을 숨긴 것과 상관없다. 회의실의 도우미가 아니면 null
     * @param fake           가짜 모델인가. 등록되지 않았으면 null
     * @param agentVer       사용 중인 설정 버전. 시작하지 않았으면 null
     */
    public record One(String agentCd, String use, boolean running, List<String> reasons, Boolean worksInMeeting, Boolean fake, Integer agentVer, LocalDateTime useStartedAt) {}

    /** @param modelMode OFF, FAKE, ANTHROPIC @param customerOpen 실제 모델을 고객에게 연 설정인가 */
    public record All(LocalDateTime readAt, String modelMode, boolean customerOpen, List<One> services) {}

    public All read() {
        List<String> server = new ArrayList<>();
        boolean off = engine.definitions().isEmpty();
        if (off) server.add("MODEL_OFF");
        else if (mapper.countSpendLimitAfter(props.spendLimitClearedAt(), null) > 0) server.add("SPEND_LIMIT");
        One meeting = one("OPERATIONS_MEETING", "ADMIN", server, false);
        List<One> all = new ArrayList<>();
        CUSTOMER.forEach(c -> all.add(one(c, "CUSTOMER", server, false)));
        ADMIN.forEach(c -> all.add(c.equals(meeting.agentCd()) ? meeting : one(c, "ADMIN", server, meeting.running())));
        TEST.forEach(c -> all.add(one(c, "TEST", server, false)));
        String mode = off ? "OFF" : engine.definitions().values().iterator().next().vendor();
        return new All(LocalDateTime.now(clock), mode, props.openToCustomers(), all);
    }

    private One one(String code, String use, List<String> server, boolean meetingRuns) {
        AiDefinition d = engine.definitions().get(code);
        Version v = versions.inUse(code);
        List<String> why = new ArrayList<>(server);
        if (d == null) {
            if (!why.contains("MODEL_OFF")) why.add("NOT_REGISTERED");
        } else {
            if (v == null) why.add("VERSION_NOT_STARTED");
            else if (!AiVersionService.same(v, d)) why.add("VERSION_CHANGED");
            AiRunService.stops(props, d).forEach(s -> why.add(s.name()));
        }
        Boolean inside = AiMeeting.MEMBERS.contains(code) ? meetingRuns && d != null && AiVersionService.same(v, d) : null;   // 회의실은 도우미의 버전만 본다
        return new One(code, use, why.isEmpty(), why, inside, d == null ? null : d.vendor().equals("FAKE"), v == null ? null : v.agentVer, v == null ? null : v.useStartedAt);
    }
}
