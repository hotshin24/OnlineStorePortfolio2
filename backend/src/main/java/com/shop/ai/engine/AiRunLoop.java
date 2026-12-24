package com.shop.ai.engine;

import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.Message;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.ToolResult;
import com.shop.ai.model.AiModelException;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

/**
 * 실행 한 건의 반복: 모델 호출 → 도구 함께 조회 → 결과를 모델에. 엔진 스레드에서 돌고 트랜잭션을 열지 않는다.
 * 멈추는 까닭은 하나씩 이름이 있다. 재시도는 여기 한 곳에서만 한다.
 */
public class AiRunLoop {

    private static final Logger log = LoggerFactory.getLogger(AiRunLoop.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 호출 수·재시도·시간 제한. AI-83·AI-85 답 전이라 지금은 시험 코드가 넣는 임시값만 있다 */
    public record Budget(int maxModelCalls, int maxToolCalls, int maxRetries, Duration retryWait, Duration modelTimeout, Duration total, int maxOutputTokens) {}

    public record Agent(String code, String model, String system, List<AiTool> tools, Budget budget) {}

    public enum End { SUCCEEDED, CANCELED, FAILED }

    public enum Failure { MODEL_ERROR, MODEL_REFUSED, ANSWER_CUT, SPEND_LIMIT, TIMEOUT, SERVER_STOPPED, CALL_LIMIT, SUBJECT_REVOKED, BAD_REPLY, INTERNAL }

    public record Result(End end, Failure failure, String answer) {
        static Result failed(Failure f) { return new Result(End.FAILED, f, null); }
    }

    /** 호출 기록 자리. 저장은 2번 테이블이 정해진 뒤 붙인다. 질문·답·조회 결과는 넘기지 않는다 */
    public interface Recorder {
        /** 부르기 바로 전(모델 허가를 받은 뒤). 저장에 실패하면 부르지 않는다. 끝난 기록이 없으면 비용이 나갔을 수 있는 호출이다 */
        default void modelStarted(int seq, int attempt) {}

        default void modelEnded(int seq, int attempt, AiModelClient.Usage usage, AiModelException.Kind error, String requestId) {}

        /** seq는 모델 호출과 이어지는 실행 안 순번. 함께 부르는 도구도 답에 적힌 차례대로 이 스레드가 시작 전에 매긴다 */
        default void toolStarted(int seq, int modelSeq, String callId, String tool) {}

        default void toolEnded(int seq, Outcome outcome) {}
    }

    private final AiModelClient client;
    private final AiCallPermits permits;
    private final AiToolGate gate;
    private final AiRunExecutor executor;

    public AiRunLoop(AiModelClient client, AiCallPermits permits, AiToolGate gate, AiRunExecutor executor) {
        this.client = client;
        this.permits = permits;
        this.gate = gate;
        this.executor = executor;
    }

    public Result run(Agent agent, AiSubject subject, String question, BooleanSupplier canceled, Recorder recorder) {
        Budget b = agent.budget();
        long end = System.nanoTime() + b.total().toNanos();
        Map<String, AiTool> tools = AiToolGate.index(agent.tools());
        List<AiModelClient.ToolSpec> specs = agent.tools().stream().map(t -> new AiModelClient.ToolSpec(t.name(), t.description(), t.schema(), t.requiredParams())).toList();
        List<Message> messages = new ArrayList<>(List.of(Message.user(question)));
        int seq = 0, modelSeq = 0, modelCalls = 0, toolCalls = 0;   // seq = 모델·도구 호출이 함께 쓰는 실행 안 순번
        try {
            while (true) {
                Reply reply = null;
                for (int attempt = 1; reply == null; attempt++) {
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    Duration left = Duration.ofNanos(end - System.nanoTime());
                    if (left.isNegative() || left.isZero()) return Result.failed(Failure.TIMEOUT);
                    if (modelCalls == b.maxModelCalls()) return Result.failed(Failure.CALL_LIMIT);
                    modelCalls++;
                    modelSeq = ++seq;
                    int callSeq = modelSeq, callAttempt = attempt;
                    List<Message> soFar = List.copyOf(messages);
                    try {
                        reply = permits.model(left, rest -> {
                            recorder.modelStarted(callSeq, callAttempt);
                            return client.call(new AiModelClient.Request(agent.code(), agent.model(), agent.system(), soFar, specs,
                                b.maxOutputTokens(), rest.compareTo(b.modelTimeout()) < 0 ? rest : b.modelTimeout()));
                        });
                        recorder.modelEnded(modelSeq, attempt, reply.usage(), null, reply.requestId());
                    } catch (AiRejectedException e) {   // 남은 시간 안에 모델 허가를 못 얻음. 모델은 부르지 않았다
                        return Result.failed(Failure.TIMEOUT);
                    } catch (AiModelException e) {
                        recorder.modelEnded(modelSeq, attempt, null, e.kind(), null);
                        if (!e.kind().retryable || attempt > b.maxRetries()) return Result.failed(switch (e.kind()) {
                            case SPEND_LIMIT -> Failure.SPEND_LIMIT;
                            case REFUSED -> Failure.MODEL_REFUSED;
                            case BAD_REPLY -> Failure.BAD_REPLY;
                            case TIMEOUT -> Failure.TIMEOUT;
                            default -> Failure.MODEL_ERROR;
                        });
                        Thread.sleep(b.retryWait());
                    }
                }
                if (reply.stop() == AiModelClient.Stop.REFUSED) return Result.failed(Failure.MODEL_REFUSED);
                if (reply.stop() == AiModelClient.Stop.LENGTH) return Result.failed(Failure.ANSWER_CUT);   // 끊긴 답도 끊긴 도구 인자도 쓰지 않는다
                if (reply.calls().isEmpty())
                    return reply.text() == null || reply.text().isBlank() ? Result.failed(Failure.BAD_REPLY) : new Result(End.SUCCEEDED, null, reply.text());
                if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                if ((toolCalls += reply.calls().size()) > b.maxToolCalls()) return Result.failed(Failure.CALL_LIMIT);
                List<Callable<Outcome>> work = new ArrayList<>();
                int firstToolSeq = seq + 1;
                for (AiModelClient.ToolCall c : reply.calls()) {
                    recorder.toolStarted(++seq, modelSeq, c.id(), AiToolGate.nameForRecord(tools, c.name()));
                    work.add(() -> gate.call(subject, tools, c.name(), c.args()));
                }
                Duration left = Duration.ofNanos(Math.max(1_000_000, end - System.nanoTime()));
                List<AiRunExecutor.Branch<Outcome>> done = executor.fork(work, left);
                List<ToolResult> results = new ArrayList<>();
                boolean revoked = false;
                for (int i = 0; i < done.size(); i++) {
                    AiModelClient.ToolCall c = reply.calls().get(i);
                    Outcome o = done.get(i).ok() ? done.get(i).value() : new Outcome(AiToolGate.nameForRecord(tools, c.name()), AiToolGate.Denial.FAILED, Map.of(), List.of(), 0, false);
                    recorder.toolEnded(firstToolSeq + i, o);
                    revoked |= o.denial() != null && o.denial().fatal;
                    results.add(new ToolResult(c.id(), !o.ok(), JSON.writeValueAsString(forModel(o))));
                }
                if (revoked) return Result.failed(Failure.SUBJECT_REVOKED);
                messages.add(Message.model(reply));
                messages.add(Message.tools(results));
            }
        } catch (InterruptedException e) {
            // 지금 실행 스레드를 끊는 것은 앱을 끌 때뿐이다 (취소는 canceled로 온다). 자식 실행을 붙이면 부모의 시간 초과와 나눠야 한다
            Thread.currentThread().interrupt();
            return Result.failed(Failure.SERVER_STOPPED);
        } catch (Exception e) {
            if (Thread.currentThread().isInterrupted()) return Result.failed(Failure.SERVER_STOPPED);   // 닫힌 스레드 풀이 도구를 거절함
            // 오류 글에는 질문이나 조회한 값이 들어 있을 수 있어 종류와 난 자리만 남긴다
            StackTraceElement at = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
            log.error("AI 실행 내부 오류 {} {} {}", agent.code(), e.getClass().getName(), at);
            return Result.failed(Failure.INTERNAL);
        }
    }

    /** 거절은 까닭만 알린다. 권한과 담당 범위는 구분하지 않는다 */
    private static Map<String, Object> forModel(Outcome o) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (o.ok()) {
            m.put("rows", o.rows());
            m.put("totalCnt", o.totalCnt());
            m.put("truncated", o.truncated());
        } else {
            m.put("error", switch (o.denial()) {
                case PERMISSION, SCOPE, SUBJECT -> "권한 없음";
                case TOOL -> "없는 도구";
                case ARGUMENT -> "인자가 맞지 않음";
                case BUSY -> "지금 바쁨";
                case FAILED -> "조회 실패";
            });
        }
        return m;
    }
}
