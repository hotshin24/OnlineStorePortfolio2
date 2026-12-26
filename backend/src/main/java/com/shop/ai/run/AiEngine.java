package com.shop.ai.run;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiImage;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelSettings;
import com.shop.ai.model.anthropic.AnthropicModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjects;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.crypto.FieldCipher;
import com.shop.member.service.MemberGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI 실행 엔진. 스레드, 허가, 모델 연결을 이 안에서만 만들고 Bean으로 내놓지 않는다(5번 R4: 정기 배치가 AI 스레드를 쓰지 않게).
 * 모델이 꺼져 있으면(기본) 에이전트가 없고 접수도 받지 않는다. 만료 정리는 엔진이 가진 스레드가 하고 정기 배치를 쓰지 않는다 (AI-86 A).
 */
@Component
@EnableConfigurationProperties(AiProperties.class)
public class AiEngine implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(AiEngine.class);
    private static final Duration KEEP_EVERY = Duration.ofMinutes(1);

    private final AiRunExecutor executor;
    private final AiRunStore store;
    private final AiRunLoop loop;
    private final AiToolGate gate;
    private final Map<String, com.shop.ai.tool.AiTool> reads;
    private final AiReview review;
    private final AiMeeting meeting;
    private final AiCallPermits permits;
    private final AiCatalog catalog;
    private final Map<String, AiDefinition> definitions;
    private final AiVersionService versions;
    private final PolicyValues policies;
    /** 이 서버가 맡은 실행 → 취소 표시 */
    private final Map<Long, Mine> mine = new ConcurrentHashMap<>();

    private record Mine(AtomicBoolean canceled, AiRunExecutor.Ticket ticket) {}

    private Thread keeper;
    private volatile Runnable everyMinute = () -> {};

    public AiEngine(AiProperties props, ObjectProvider<AiModelClient> testClient, AiCatalog catalog, AiTestEnvironment testEnv, AiVersionService versions, PolicyValues policies, AiMapper mapper, AdminAuthorization authz,
                    AdminSessionService sessions, MemberGuard members, FieldCipher cipher, PlatformTransactionManager tx, Clock clock, Environment env) {
        if (props.model().mode() == AiModelSettings.Mode.FAKE && env.acceptsProfiles(Profiles.of("prod"))) throw new IllegalStateException("운영에서는 테스트 모델을 켤 수 없습니다");
        AiModelClient client = testClient.getIfAvailable(props.model()::open);
        AiEngineLimits limits = AiEngineLimits.initial();
        this.permits = new AiCallPermits(limits, tx);
        this.catalog = catalog;
        this.executor = new AiRunExecutor(limits);
        AiSubjects subjects = new AiSubjects(sessions, members, clock);
        this.store = new AiRunStore(mapper, permits, authz, subjects, cipher, clock, props.finderServerText(), props.voiceServerText());
        this.gate = new AiToolGate(permits, authz, subjects, clock);
        this.loop = client == null ? null : new AiRunLoop(client, permits, gate, executor);
        this.review = new AiReview(store, loop, executor, catalog.review());
        String vendor = client instanceof AnthropicModelClient ? "ANTHROPIC" : "FAKE";
        Map<String, AiDefinition> defs = new java.util.LinkedHashMap<>(client == null ? Map.of() : catalog.definitions(vendor));
        if (client != null && testEnv.open()) defs.put("VIRTUAL_CUSTOMER", catalog.virtualCustomer(vendor));
        this.definitions = java.util.Collections.unmodifiableMap(defs);
        this.versions = versions;
        this.meeting = new AiMeeting(store, loop, gate, reads = catalog.meetingReads(), executor, definitions, versions, () -> policies.number(com.shop.common.code.PolicyKey.STOCK_LOW_REMAINING_DISPLAY_QTY));
        this.policies = policies;
        log.info("AI 모델 {}", props.model());
    }

    /** 꺼져 있으면 빈 것 */
    public Map<String, AiDefinition> definitions() { return definitions; }

    /** 지금 쓰는 자리 (관측용, 읽기만) */
    public record Load(int runs, int modelCalls, int dbAccesses) {}

    public Load load() { return new Load(executor.runningCount(), permits.modelInUse(), permits.toolDbInUse()); }

    @EventListener(ApplicationReadyEvent.class)
    public void ready() {
        definitions.values().forEach(versions::register);
        keeper = Thread.ofPlatform().daemon().name("ai-keeper").start(() -> {
            try {
                while (true) {
                    keep();
                    Thread.sleep(KEEP_EVERY);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    void keep() throws InterruptedException {
        try {
            for (long id : store.keepAlive(List.copyOf(mine.keySet()))) cancel(id);
            store.closeExpired();
            everyMinute.run();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            log.warn("AI 실행 정리 실패. 1분 뒤 다시 함: {}", e.getClass().getSimpleName());
        }
    }

    /** 점검할 상품의 행 번호 (끝난 답을 다시 볼 때 담당 브랜드를 확인하려고 접수 때 적는다) */
    Long reviewTarget(long adminUserId, String styleNo) { return catalog.review().styleId(adminUserId, styleNo); }

    AiRunStore store() { return store; }

    AiRunLoop loop() { return loop; }

    AiToolGate gate() { return gate; }

    Map<String, com.shop.ai.tool.AiTool> reads() { return reads; }

    AiRunExecutor executor() { return executor; }

    /** 단계마다 밖에서 묻는 실행(가상 고객). 끝낼 때까지 만료를 늘리고, 취소하면 canceled가 켜진다 */
    void hold(long runId, AtomicBoolean canceled) { mine.put(runId, new Mine(canceled, null)); }

    void release(long runId) { mine.remove(runId); }

    /** 1분마다 함께 할 일 */
    void everyMinute(Runnable work) { this.everyMinute = work; }

    int closeExpired() throws Exception { return store.closeExpired(); }

    /** 접수 트랜잭션 안에서. 커밋되면 시작한다. 자리가 없으면 AiRejectedException이고 접수도 되돌려진다. keep은 저장하기 바로 전의 답에 대화 상태를 이어 적는 것 */
    void submit(long runId, AiDefinition def, AiSubject subject, String prompt, String targetNo, AiImage image, AiTool.Talk talk, UnaryOperator<AiAnswer> keep) {
        AtomicBoolean canceled = new AtomicBoolean();
        AiRunExecutor.Ticket[] ticket = {null};
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { mine.put(runId, new Mine(canceled, ticket[0])); }
        });
        ticket[0] = executor.submitAfterCommit(def.lane(), def.lane() == AiRunExecutor.Lane.REALTIME ? policies.duration(PolicyKey.AI_RUN_QUEUE_WAIT_LIMIT) : null,
                () -> execute(runId, def, subject, prompt, targetNo, image, talk, keep, canceled), () -> queueTimedOut(runId));
    }

    private void queueTimedOut(long runId) {
        try {
            store.queueTimedOut(runId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("AI 대기 만료 저장 실패. 만료되면 서버 중단으로 닫힘: 실행 {} {}", runId, e.getClass().getSimpleName());
        } finally {
            mine.remove(runId);
        }
    }

    private void execute(long runId, AiDefinition def, AiSubject subject, String prompt, String targetNo, AiImage image, AiTool.Talk talk, UnaryOperator<AiAnswer> keep, AtomicBoolean canceled) {
        try {
            if (!store.start(runId)) return;
            if (def.review()) {
                review.run(runId, def, (AiSubject.Admin) subject, targetNo, canceled::get);
                return;
            }
            if (def.meeting()) {
                meeting.run(runId, def, (AiSubject.Admin) subject, prompt, talk.state() instanceof tools.jackson.databind.JsonNode n && !n.isMissingNode() ? n : null, canceled::get);
                return;
            }
            AiRunAllowance allowance = new AiRunAllowance(def.caps());
            String asked = withContext(def, prompt);
            AiRunLoop.Result r = loop.run(def.agent(), allowance, subject, asked, image, talk, canceled::get, store.recorder(runId, def));
            allowance.close();
            boolean stopping = Thread.interrupted();   // 끄는 중이어도 끝맺음은 저장해 본다. 못 하면 다시 켠 뒤 만료 정리가 닫는다
            store.finish(runId, def, subject, asked, image != null, r, keep);
            if (stopping) Thread.currentThread().interrupt();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("AI 실행 저장 실패. 만료되면 서버 중단으로 닫힘: 실행 {} {}", runId, e.getClass().getSimpleName());
        } finally {
            mine.remove(runId);
        }
    }

    /** 못 읽어도 실행은 계속한다. 모델이 도구로 확인할 수 있다 */
    private String withContext(AiDefinition def, String prompt) throws InterruptedException {
        java.util.concurrent.Callable<String> context = catalog.context(def.code());
        if (context == null) return prompt;
        try {
            return permits.toolQuery(true, context) + "\n" + prompt;
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            log.warn("AI 질문에 붙일 자료를 읽지 못함: {} {}", def.code(), e.getClass().getSimpleName());
            return prompt;
        }
    }

    void cancel(long runId) {
        Mine m = mine.get(runId);
        if (m == null) return;
        m.canceled().set(true);
        if (m.ticket() == null) return;
        m.ticket().abandon();
        if (m.ticket().abandoned()) mine.remove(runId);
    }

    @Override
    public void destroy() throws InterruptedException {
        if (keeper != null) keeper.interrupt();
        executor.close();
        for (int i = 0; i < 50 && executor.runningCount() > 0; i++) Thread.sleep(100);   // 도는 실행이 끝맺음을 저장할 틈
    }
}
