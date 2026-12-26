package com.shop.ai.run;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.MeetingWords;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.engine.AiRunLoop.End;
import com.shop.ai.engine.AiRunLoop.Failure;
import com.shop.ai.engine.AiRunLoop.ModelEnd;
import com.shop.ai.engine.AiRunLoop.ModelStart;
import com.shop.ai.model.AiModelClient.Usage;
import com.shop.ai.run.AiRows.ModelCall;
import com.shop.ai.run.AiRows.Run;
import com.shop.ai.run.AiRows.ToolCall;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjectCheck;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.crypto.FieldCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * 도는 실행의 저장: 시작, 호출마다의 기록, 끝맺음. 엔진 스레드에서만 부르고 모두 AI의 DB 허가를 거친다 (인계 12-2).
 * 호출은 부르기 전에 상한 비용으로 적으므로, 어느 순간 서버가 꺼져도 쓴 돈이 적게 잡히지 않는다.
 */
class AiRunStore {

    private static final Logger log = LoggerFactory.getLogger(AiRunStore.class);
    static final JsonMapper JSON = JsonMapper.builder().build();
    /** 살아 있다는 표시의 길이. 엔진이 1분마다 늘린다 */
    static final Duration ALIVE = Duration.ofMinutes(5);

    private final AiMapper mapper;
    private final AiCallPermits permits;
    private final AdminAuthorization authz;
    private final FieldCipher cipher;
    private final AiSubjectCheck subjects;
    private final Clock clock;

    private final boolean finderServerText;
    private final boolean voiceServerText;

    AiRunStore(AiMapper mapper, AiCallPermits permits, AdminAuthorization authz, AiSubjectCheck subjects, FieldCipher cipher, Clock clock, boolean finderServerText, boolean voiceServerText) {
        this.voiceServerText = voiceServerText;
        this.finderServerText = finderServerText;
        this.subjects = subjects;
        this.mapper = mapper;
        this.permits = permits;
        this.authz = authz;
        this.cipher = cipher;
        this.clock = clock;
    }

    LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    /** 접수 → 실행 중. 그사이 취소되었거나 닫혔으면 false */
    boolean start(long runId) throws Exception {
        Run r = run(runId);
        r.startedAt = now();
        return permits.save(() -> mapper.startRun(r)) == 1;
    }

    /** 정한 시간 안에 차례가 오지 않음. 모델을 부르지 않았으므로 비용은 0이고, 시작 일시가 없는 시간 초과로 남는다 (AI-95 B) */
    void queueTimedOut(long runId) throws Exception {
        Run r = run(runId);
        r.endedAt = now();
        permits.save(() -> mapper.queueTimeout(r));
    }

    private Run run(long runId) {
        Run r = new Run();
        r.aiRunId = runId;
        r.expiresAt = now().plus(ALIVE);
        return r;
    }

    /** 실행 하나의 호출 기록 */
    AiRunLoop.Recorder recorder(long runId, AiDefinition def) { return recorder(runId, AiToolGate.index(def.tools())); }

    /** @param tools 이 실행이 부를 수 있는 도구. 서버가 직접 부르는 것은 모델 호출 없이 적는다(modelSeq 0) */
    AiRunLoop.Recorder recorder(long runId, Map<String, AiTool> tools) {
        Map<Integer, Long> modelIds = new HashMap<>();
        Map<Integer, Integer> replySn = new HashMap<>();
        return new AiRunLoop.Recorder() {
            @Override
            public void modelStarted(ModelStart s) {
                save(() -> {
                    step(runId, "MODEL");
                    ModelCall c = new ModelCall();
                    c.aiRunId = runId;
                    c.callSn = s.seq();
                    c.modelTurnSn = s.turn();
                    c.attemptSn = s.attempt();
                    c.retryOfAiModelCallId = s.retryOfSeq() == null ? null : modelIds.get(s.retryOfSeq());
                    c.requestedAt = now();
                    usage(c, s.upper().usage());
                    c.costAmt = s.upper().cost();
                    mapper.insertModelCall(c);
                    modelIds.put(s.seq(), c.aiModelCallId);
                    return null;
                });
            }

            @Override
            public boolean stillRunning() { return mapper.countRunning(runId) == 1; }

            @Override
            public void modelNotCalled(int seq) { save(() -> mapper.deleteUncalled(runId, seq)); }

            @Override
            public void modelEnded(ModelEnd e) {
                ModelCall c = new ModelCall();
                c.aiRunId = runId;
                c.callSn = e.seq();
                c.modelCallStatusCd = e.error() == null ? "SUCCEEDED" : "FAILED";
                c.stopReasonCd = e.stop() == null ? null : e.stop().name();
                c.failureReasonCd = e.error() == null ? null : e.error().name();
                c.vendorResultCodeRawVal = cut(e.vendorCode(), 50);
                c.vendorRequestNo = cut(e.requestId(), 100);
                c.respondedModelNm = cut(e.model(), 100);
                c.permitWaitMillisecondCnt = e.permitWait().toMillis();
                c.respondedAt = now();
                usage(c, e.charge().usage());
                c.usageVerifiedYn = e.charge().confirmed() ? "Y" : "N";
                c.costAmt = e.charge().cost();
                save(() -> {
                    // 이미 닫힌 실행에 늦게 온 답. 행에는 미리 적은 상한이 남고 실제 비용은 여기에만 남는다 (D23)
                    if (mapper.endModelCall(c) == 0) log.warn("닫힌 AI 호출에 늦게 온 결과: 실행 {} 순번 {} 비용 {} 확인 {}", runId, e.seq(), c.costAmt, c.usageVerifiedYn);
                    return null;
                });
            }

            @Override
            public void toolStarted(int seq, int modelSeq, String callId, String tool) {
                AiTool t = tools.get(tool);
                ToolCall c = new ToolCall();
                c.aiRunId = runId;
                c.callSn = seq;
                c.aiModelCallId = modelIds.get(modelSeq);
                c.replyCallSn = modelSeq == 0 ? null : replySn.merge(modelSeq, 1, Integer::sum);
                c.modelCallRefVal = callId;
                c.toolCd = tool;
                c.aiExecutionLevelCd = t == null ? null : "QUERY";
                c.menuCd = t == null ? null : t.menu();
                c.permissionActionCd = c.menuCd == null ? null : "READ";
                c.startedAt = now();
                save(() -> {
                    step(runId, tool);
                    mapper.insertToolCall(c);
                    return null;
                });
            }

            @Override
            public void toolEnded(int seq, Outcome o, int sentChars) {
                ToolCall c = new ToolCall();
                c.aiRunId = runId;
                c.callSn = seq;
                c.endedAt = now();
                c.sentCharacterCnt = sentChars;
                c.resultTruncatedYn = o.truncated() ? "Y" : "N";
                if (o.ok()) {
                    c.toolCallStatusCd = "SUCCEEDED";
                    c.parameterJson = JSON.writeValueAsString(o.args());
                    c.resultCnt = com.shop.ai.tool.AiSeen.count(o);
                    c.queryBaseAt = o.asOf();
                    c.freeTextCharacterCnt = o.freeTextChars();
                    Map<String, Object> scope = new java.util.LinkedHashMap<>();   // 끝난 답을 다시 볼 때 AiAnswerAccess가 읽는다
                    if (o.menus() != null) scope.put("menus", o.menus());
                    if (o.warehouses() != null) scope.put("warehouses", o.warehouses().all() ? "ALL" : o.warehouses().ids());
                    if (o.brands() != null) scope.put("brands", o.brands().all() ? "ALL" : o.brands().ids());
                    if (!scope.isEmpty()) c.appliedScopeJson = JSON.writeValueAsString(scope);
                } else switch (o.denial()) {
                    case BUSY, FAILED, INTERRUPTED -> {
                        c.toolCallStatusCd = "FAILED";
                        c.failureReasonCd = o.denial() == AiToolGate.Denial.FAILED ? "QUERY_FAILED" : o.denial().name();
                    }
                    default -> {
                        c.toolCallStatusCd = "REJECTED";
                        c.rejectionReasonCd = o.denial().name();
                    }
                }
                save(() -> mapper.endToolCall(c));
            }
        };
    }

    /** 다음 호출로 넘어가도 되는지 함께 본다. 취소되었거나 이미 닫힌 실행이면 모델도 도구도 부르지 않는다 */
    private void step(long runId, String step) {
        Run r = run(runId);
        r.progressStepCd = step;
        if (mapper.progress(r) == 0) throw new AiRunLoop.StoppedException();
    }

    private static void usage(ModelCall c, Usage u) {
        c.inputTokenCnt = u.input();
        c.outputTokenCnt = u.output();
        c.cacheReadTokenCnt = u.cacheRead();
        c.cacheWriteTokenCnt = u.cacheWrite();
    }

    /** 글을 쓰지 않는 도우미는 고른 항목만 읽고 문장은 서버가 쓴다 (AI-141 B) */
    private static AiAnswer read(AiDefinition def, String given, AiRunLoop.Result result, AiAnswerReader.Rules rules) {
        com.shop.ai.answer.AiPhrases p = AiCatalog.phrases(def.code());
        AiAnswer a = p == null ? AiAnswerReader.read(result.answer(), given, result.evidence(), rules) : AiAnswerReader.readPicks(result.answer(), result.evidence(), rules, p);
        return com.shop.ai.answer.Executions.settle(a, result.answer(), result.evidence(), result.missed(), rules, p != null);
    }

    /** 회의실의 부분에는 모델이 쓴 글이 없다 (회의글-1 A). 여기서 바꿔 저장하므로 카드, 보고서, 음성, 다음 회차, 다시 열기가 모두 서버의 글을 읽는다 */
    private AiAnswer meetingPart(AiDefinition def, String given, AiRunLoop.Result result, AiAnswerReader.Rules rules, MeetingConflicts.Focus focus) {
        Map<String, Goods> goods = goods(result.evidence().values().stream().filter(Outcome::ok).flatMap(o -> o.rows().stream()).map(r -> r.get("styleNo")).filter(java.util.Objects::nonNull).map(Object::toString).collect(java.util.stream.Collectors.toSet()));
        String key = MeetingWords.key(result.evidence().values(), no -> goods.getOrDefault(no, Goods.UNKNOWN));
        AiAnswer.Meeting own = new AiAnswer.Meeting(List.of(), List.of(), List.of(), List.of(), null, null, null, List.of(), null, null, facts(def, result, goods, focus), null)
                .withKeyLines(key == null ? List.of() : List.of(new AiAnswer.KeyLine(def.code(), key)));
        if (AiCatalog.phrases(def.code()) != null) {   // 고르기만 하는 도우미의 글은 이미 서버의 것이다
            AiAnswer p = read(def, given, result, rules);
            return p == null ? null : p.withMeeting(own);
        }
        AiAnswer a = AiAnswerReader.readRows(result.answer(), result.evidence(), rules, MeetingWords.text(result.evidence().values(), no -> goods.getOrDefault(no, Goods.UNKNOWN)));
        AiAnswer done = com.shop.ai.answer.Executions.settle(a, result.answer(), result.evidence(), result.missed(), rules, true);
        return done == null ? null : done.withMeeting(own);
    }

    /** 이 도우미가 읽은 상품의 값. 종합을 기다리지 않고 도우미가 끝난 때에 화면이 읽는다 */
    private static List<AiAnswer.ProductFacts> facts(AiDefinition def, AiRunLoop.Result result, Map<String, Goods> goods, MeetingConflicts.Focus focus) {
        List<MeetingConflicts.Seen> seen = result.evidence().values().stream().filter(Outcome::ok).map(o -> focus.narrow(MeetingConflicts.seen(def.name(), o))).filter(java.util.Objects::nonNull).toList();   // 정한 요청이 있으면 다른 요청의 값은 여기에도 싣지 않는다 (HX-41)
        List<String> nos = seen.stream().flatMap(s -> s.rows().stream()).map(r -> r.get("styleNo")).filter(java.util.Objects::nonNull).map(Object::toString).filter(focus::has).distinct().toList();
        return MeetingFacts.of(nos, seen, 0, no -> goods.getOrDefault(no, Goods.UNKNOWN), null, null, List.of(), null, java.util.Set.of());
    }

    /** 질문에 이름을 그대로 적은 상품의 품번. 더 긴 이름의 일부로만 나온 이름은 뺀다 */
    List<String> named(String text) {
        List<AiRows.StyleUnit> l = mapper.findNamedStyles(text);
        return l.stream().filter(s -> l.stream().noneMatch(o -> o.styleNm.length() > s.styleNm.length() && o.styleNm.toLowerCase(java.util.Locale.ROOT).contains(s.styleNm.toLowerCase(java.util.Locale.ROOT)))).map(s -> s.styleNo).toList();
    }

    /** 품번 → 상품 이름과 세는 말. 품번은 모두 이 사람이 조회한 결과에서 온 것이다 */
    Map<String, Goods> goods(Collection<String> styleNos) {
        if (styleNos.isEmpty()) return Map.of();
        Map<String, Goods> m = new java.util.HashMap<>();
        for (AiRows.StyleUnit s : mapper.findStyleUnits(styleNos)) m.put(s.styleNo, new Goods(s.styleNm, MeetingWords.unit(s.largeCategoryCd)));
        return m;
    }

    private static String cut(String s, int max) { return s == null || s.length() <= max ? s : s.substring(0, max); }

    /** 끝 상태로 바꾸고 비용을 확정한다. 이미 닫힌 실행이면 늦게 온 결과를 버린다 */
    void finish(long runId, AiDefinition def, AiSubject subject, String given, boolean photoSent, AiRunLoop.Result result, java.util.function.UnaryOperator<AiAnswer> keep) throws Exception {
        permits.save(() -> {
            AiRunLoop.End end = result.end();
            Failure failure = result.failure();
            AiAnswer answer = null;
            if (end == End.SUCCEEDED) {
                Collection<String> menus = subject instanceof AiSubject.Admin a ? authz.permissions(a.adminUserId()) : List.of();
                AiAnswerReader.Rules rules = new AiAnswerReader.Rules(menus, def.labels(), def.drafts(), AiCatalog.TOOL_NAMES, def.forAdmin(), def.noFreeText(), def.voice(), def.image(), photoSent).voiceText(voiceServerText);
                answer = read(def, given, result, finderServerText && def.code().equals("PRODUCT_FINDER") ? rules.forFinder() : rules);
                if (answer == null) {
                    end = End.FAILED;
                    failure = Failure.BAD_REPLY;
                } else {
                    answer = keep.apply(answer);
                    if (!result.missed().isEmpty()) end = End.PARTIALLY_SUCCEEDED;   // 조회하지 못한 것이 있는데 성공이라고 하지 않는다 (HX-9)
                }
            }
            if (close(runId, subject, end, failure, answer)) saveEvidence(runId, result);
            return null;
        });
    }

    /** 자식으로 나눈 실행의 끝맺음. 끝내지 못한 자식도 함께 닫는다 */
    void finishParent(long runId, List<Long> children, AiSubject subject, End end, Failure failure, AiAnswer answer) throws Exception {
        permits.save(() -> {
            for (long id : children) {
                Run c = run(id);
                c.endedAt = now();
                c.aiRunStatusCd = end == End.CANCELED ? end.name() : End.FAILED.name();
                c.failureReasonCd = end == End.CANCELED ? null : (failure == null ? Failure.TIMEOUT : failure).name();
                mapper.endChild(c);
                closeOpenCalls(id, c.endedAt);
            }
            return close(runId, subject, end, failure, answer);
        });
    }

    /** 저장 트랜잭션 안에서. 답까지 저장했으면 true */
    private boolean close(long runId, AiSubject subject, End end, Failure failure, AiAnswer answer) throws Exception {
        Run r = run(runId);
        r.endedAt = now();
        r.aiRunStatusCd = end.name();
        r.failureReasonCd = failure == null ? null : failure.name();
        if (answer != null) r.answerEnc = cipher.encrypt(JSON.writeValueAsString(answer));
        if (r.answerEnc != null && !subjects.alive(subject)) {   // 답을 저장하는 바로 그 트랜잭션에서 한 번 더 (P0 D8·E6)
            r.aiRunStatusCd = End.FAILED.name();
            r.failureReasonCd = Failure.SUBJECT_REVOKED.name();
            r.answerEnc = null;
        }
        if (mapper.endRun(r) == 0) {
            // 이미 닫혔거나, 답이 온 뒤 저장하기 전에 취소를 눌렀다. 취소라면 취소로 끝낸다
            r.aiRunStatusCd = End.CANCELED.name();
            r.failureReasonCd = null;
            r.answerEnc = null;
            if (mapper.endRun(r) == 0) return false;
        }
        closeOpenCalls(runId, r.endedAt);
        return r.answerEnc != null;
    }

    /** 자식을 만든다. work는 만들기 전에 할 조회이고 같은 트랜잭션에서 돈다: 찾은 목록이 모델을 부르기 전에 저장된다 (구현 명세 #16) */
    <T> T openChildren(Callable<T> work) throws Exception { return permits.toolQuery(false, work); }

    /** openChildren 안에서. 부모가 이미 닫혔거나 취소되었으면 StoppedException */
    long insertChild(long parentId, int childSn, AiAnswer answer) { return insertChild(parentId, childSn, null, null, answer); }

    /** @param versionId 자식의 설정 버전, 부모와 같으면 null @param question 자식에게 나눠 준 질문, 없으면 null */
    long insertChild(long parentId, int childSn, Long versionId, String question, AiAnswer answer) {
        Run r = run(0);
        r.aiRunId = null;
        r.runNo = java.util.UUID.randomUUID().toString();
        r.parentAiRunId = parentId;
        r.childSn = childSn;
        r.aiAgentVersionId = versionId;
        if (question != null) r.questionEnc = cipher.encrypt(question);
        r.startedAt = now();
        if (answer != null) r.answerEnc = cipher.encrypt(JSON.writeValueAsString(answer));
        if (mapper.insertChild(r) == 0) throw new AiRunLoop.StoppedException();
        return r.aiRunId;
    }

    /** 시작하지 못한 자식 (AI-226 B). openChildren 안에서. 질문은 남기지 않는다 */
    void insertSkipped(long parentId, int childSn, long versionId, String reason) {
        Run r = run(0);
        r.aiRunId = null;
        r.runNo = java.util.UUID.randomUUID().toString();
        r.parentAiRunId = parentId;
        r.childSn = childSn;
        r.aiAgentVersionId = versionId;
        r.failureReasonCd = reason;
        r.endedAt = now();
        if (mapper.insertSkipped(r) == 0) throw new AiRunLoop.StoppedException();
    }

    /** 자식의 답을 검사해 답과 근거를 저장한다. 쓸 수 없는 답이면 null이고 자식은 실패로 남는다 */
    AiAnswer finishChild(long runId, AiDefinition def, AiSubject.Admin me, String given, AiRunLoop.Result result) { return finishChild(runId, def, me, given, result, MeetingConflicts.Focus.EVERYTHING); }

    AiAnswer finishChild(long runId, AiDefinition def, AiSubject.Admin me, String given, AiRunLoop.Result result, MeetingConflicts.Focus focus) {
        AiAnswer a = result.end() != End.SUCCEEDED ? null
                : com.shop.ai.answer.Executions.part(meetingPart(def, given, result, new AiAnswerReader.Rules(authz.permissions(me.adminUserId()), def.labels(), Map.of(), AiCatalog.TOOL_NAMES, true).forMeeting(), focus), result.evidence());
        boolean saved = endChild(runId, a != null ? result.missed().isEmpty() && !result.evidence().isEmpty() ? End.SUCCEEDED : End.PARTIALLY_SUCCEEDED : result.end() == End.CANCELED ? End.CANCELED : End.FAILED, a != null || result.end() == End.CANCELED ? null : result.end() == End.SUCCEEDED ? Failure.BAD_REPLY : result.failure(), a, () -> { if (a != null) saveEvidence(runId, result); });
        return saved ? a : null;
    }

    Collection<String> menus(AiSubject.Admin a) { return authz.permissions(a.adminUserId()); }

    private void saveEvidence(long runId, AiRunLoop.Result result) {
        AiAnswerReader.usedRows(result.answer(), result.evidence()).forEach((ref, rows) -> {
            ToolCall c = new ToolCall();
            c.aiRunId = runId;
            c.callSn = Integer.parseInt(ref.substring(1));
            c.evidenceJson = JSON.writeValueAsString(rows);
            mapper.saveEvidence(c);
        });
    }

    /** answer가 null이면 먼저 적어 둔 목록을 그대로 둔다 */
    void endChild(long runId, End end, Failure failure, AiAnswer answer) { endChild(runId, end, failure, answer, () -> {}); }

    /** @param more 자식을 이번에 닫았을 때만 같은 트랜잭션에서 할 저장. 이미 닫힌 자식(시간 초과)에는 아무것도 적지 않는다 @return 이번에 닫았으면 true */
    private boolean endChild(long runId, End end, Failure failure, AiAnswer answer, Runnable more) {
        Run r = run(runId);
        r.endedAt = now();
        r.aiRunStatusCd = end.name();
        r.failureReasonCd = failure == null ? null : failure.name();
        if (answer != null) r.answerEnc = cipher.encrypt(JSON.writeValueAsString(answer));
        boolean[] closed = {false};
        save(() -> {
            if (mapper.endChild(r) == 0) return null;
            closeOpenCalls(runId, r.endedAt);
            more.run();
            closed[0] = true;
            return null;
        });
        return closed[0];
    }

    /** 가상 고객 시험의 부모: 고객이 모두 끝날 때까지 만료를 늘린다 */
    void extend(long runId) { save(() -> { mapper.extend(List.of(runId), now().plus(ALIVE)); return null; }); }

    /** 부모의 끝맺음. 로그인이 끝난 뒤에도 닫는다: 답은 몇 명이 끝냈는지뿐이고 성공이 있을 때만 남긴다 */
    void closeTestRun(Run r, AiAnswer answer) {
        if (r.aiRunStatusCd.endsWith("SUCCEEDED")) r.answerEnc = cipher.encrypt(JSON.writeValueAsString(answer));
        save(() -> mapper.endRun(r));
    }

    boolean alive(AiSubject subject) { return subjects.alive(subject); }

    boolean permitted(AiSubject.Admin a, String permission) { return authz.permissions(a.adminUserId()).contains(permission); }

    private void closeOpenCalls(long runId, LocalDateTime at) {
        ModelCall m = new ModelCall();
        m.aiRunId = runId;
        m.respondedAt = at;
        mapper.closeOpenModelCalls(m);
        ToolCall t = new ToolCall();
        t.aiRunId = runId;
        t.endedAt = at;
        mapper.closeOpenToolCalls(t);
    }

    /** 이 서버에서 도는 실행의 만료를 늘리고, 다른 서버에서 취소한 것을 돌려준다 */
    List<Long> keepAlive(Collection<Long> runIds) throws Exception {
        if (runIds.isEmpty()) return List.of();
        return permits.save(() -> {
            mapper.extend(runIds, now().plus(ALIVE));
            return mapper.findCancelRequested(runIds);
        });
    }

    /** 만료된 접수·실행을 서버 중단으로 닫는다. 모델을 다시 부르지 않고 그때까지의 비용을 남긴다. 부모는 남은 자식과 한 트랜잭션에서 닫는다 */
    int closeExpired() throws Exception {
        int n = 0;
        for (long id : permits.save(() -> mapper.findExpired(now()))) n += permits.save(() -> expire(id));
        if (n > 0) log.warn("서버 중단으로 닫은 AI 실행 {}건", n);
        return n;
    }

    /** 자식 → 부모 순으로 잠그고, 늦은 답이 비용을 바꾸지 못하게 호출을 모두 닫은 뒤 비용을 더한다 */
    private int expire(long id) {
        List<Long> children = mapper.lockOpenChildren(id);
        LocalDateTime at = now();
        if (mapper.lockOpen(id, at) == null) return 0;   // 그사이 끝났거나 만료가 늘었다
        for (long c : children) stop(c, at);
        stop(id, at);
        return 1 + children.size();
    }

    private void stop(long id, LocalDateTime at) {
        closeOpenCalls(id, at);
        Run r = run(id);
        r.endedAt = at;
        mapper.expireRun(r);
    }

    private void save(Callable<?> work) {
        try {
            permits.save(work);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("저장이 끊김");
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
