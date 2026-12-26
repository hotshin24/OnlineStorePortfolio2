package com.shop.ai.engine;

import com.shop.ai.model.AiImage;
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
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

/**
 * 실행 한 건의 반복: 모델 호출 → 도구 함께 조회 → 결과를 모델에. 엔진 스레드에서 돌고 트랜잭션을 열지 않는다.
 * 멈추는 까닭은 하나씩 이름이 있다. 재시도는 여기 한 곳에서만 한다.
 */
public class AiRunLoop {

    private static final Logger log = LoggerFactory.getLogger(AiRunLoop.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final int VENDOR_PROMPT_TOKENS = 1_000;   // 넉넉히 잡은 값. 실제 모델 시험에서 확인
    private static final int TOOLS_AT_ONCE = 4;   // 초안: DB 허가 2개에 몰리지 않게 함께 부르는 도구 수

    /** 시간과 재시도 (AI-85 B). 재시도는 호출마다 maxRetries번, 업체가 기다릴 시간을 알려 주지 않으면 retryMin~retryMax 사이 무작위 */
    public record Timing(int maxRetries, Duration retryMin, Duration retryMax, Duration modelTimeout, Duration total) {
        /** 확정한 초기값 */
        public static Timing initial() { return new Timing(1, Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(60), Duration.ofSeconds(120)); }

        Duration waitFor(AiModelException e) {
            return e.retryAfter() != null ? e.retryAfter() : Duration.ofNanos(ThreadLocalRandom.current().nextLong(retryMin.toNanos(), retryMax.toNanos() + 1));
        }
    }

    /** units = 숫자 칸 이름 → 단위. 도구 결과에 나온 칸의 것만 모델에 함께 준다 */
    public record Agent(String code, String model, String system, List<AiTool> tools, Timing timing, AiModelClient.Options options, Map<String, Object> resultSchema, Map<String, String> units) {}

    public enum End { SUCCEEDED, PARTIALLY_SUCCEEDED, CANCELED, FAILED }

    public enum Failure { MODEL_ERROR, MODEL_REFUSED, ANSWER_CUT, SPEND_LIMIT, TOKEN_LIMIT, COST_LIMIT, TIMEOUT, SERVER_STOPPED, CALL_LIMIT, SUBJECT_REVOKED, BAD_REPLY, INTERNAL }

    /** 조회하지 못한 도구와 까닭. partly = 같은 도구의 다른 조회는 성공했다 */
    public record Missed(String tool, AiToolGate.Denial denial, boolean partly, String why) {
        public Missed(String tool, AiToolGate.Denial denial, boolean partly) { this(tool, denial, partly, null); }
    }

    /**
     * answer = 검사하기 전의 모델 답, evidence = 자료 번호(r2) → 이번 실행의 도구 결과. 둘 다 성공일 때만 있다.
     * missed = 끝내 조회하지 못한 것. 모델이 말하지 않아도 서버가 화면에 밝힌다 (STB-156 HX-9)
     */
    public record Result(End end, Failure failure, String answer, Map<String, Outcome> evidence, List<Missed> missed) {
        public Result(End end, Failure failure, String answer, Map<String, Outcome> evidence) { this(end, failure, answer, evidence, List.of()); }

        public Result(End end, Failure failure, String answer) { this(end, failure, answer, Map.of()); }

        static Result failed(Failure f) { return new Result(End.FAILED, f, null); }
    }

    /** @param turn 몇 번째 모델 차례인지. 다시 불러도 같은 차례 @param retryOfSeq 다시 부른 원래 호출의 순번, 처음이면 null */
    public record ModelStart(int seq, int turn, int attempt, Integer retryOfSeq, AiRunAllowance.Charge upper) {}

    /** 답을 받았으면 stop, 오류면 error가 있다. 길이 초과와 거절도 답을 받은 것이다 */
    public record ModelEnd(int seq, AiRunAllowance.Charge charge, AiModelClient.Stop stop, AiModelException.Kind error, String vendorCode,
                           String requestId, String model, Duration permitWait) {}

    /** 실행이 이미 취소되었거나 닫힘. 기록하는 쪽이 던지고, 모델은 부르지 않는다 */
    public static class StoppedException extends RuntimeException {}

    /** 호출 기록 자리. 질문·답·조회 결과는 넘기지 않는다 */
    public interface Recorder {
        /**
         * 부르기 바로 전. DB 허가와 모델 허가를 함께 쥐지 않으려고 모델 허가를 받기 전에 저장한다. 저장에 실패하면 부르지 않는다.
         * upper를 먼저 적어 두면 끝난 기록이 오지 않아도 쓴 돈이 적게 잡히지 않는다
         */
        default void modelStarted(ModelStart start) {}

        /** 모델 허가를 얻은 뒤, 부르기 바로 앞. 짧은 조회 트랜잭션 안에서 불린다. 실행이나 부모가 이미 닫혔거나 취소되었으면 false (P0 D16) */
        default boolean stillRunning() { return true; }

        /** 시작을 적었지만 남은 시간 안에 모델 허가를 못 얻어 부르지 않았다 */
        default void modelNotCalled(int seq) {}

        default void modelEnded(ModelEnd end) {}

        /** seq는 모델 호출과 이어지는 실행 안 순번. 함께 부르는 도구도 답에 적힌 차례대로 이 스레드가 시작 전에 매긴다 */
        default void toolStarted(int seq, int modelSeq, String callId, String tool) {}

        /** sentChars = 모델에 돌려준 글자 수 */
        default void toolEnded(int seq, Outcome outcome, int sentChars) {}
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

    /** @param allowance 이 실행의 몫. 자식 실행에는 부모의 것을 그대로 넘긴다 */
    public Result run(Agent agent, AiRunAllowance allowance, AiSubject subject, String question, BooleanSupplier canceled, Recorder recorder) { return run(agent, allowance, subject, question, null, canceled, recorder); }

    /** @param image 질문에 붙인 사진, 없으면 null */
    public Result run(Agent agent, AiRunAllowance allowance, AiSubject subject, String question, AiImage image, BooleanSupplier canceled, Recorder recorder) { return run(agent, allowance, subject, question, image, AiTool.Talk.NONE, canceled, recorder); }

    /** @param talk 도구에 그대로 넘긴다 */
    public Result run(Agent agent, AiRunAllowance allowance, AiSubject subject, String question, AiImage image, AiTool.Talk talk, BooleanSupplier canceled, Recorder recorder) {
        Timing b = agent.timing();
        long end = allowance.deadline(b.total());
        Map<String, AiTool> tools = AiToolGate.index(agent.tools());
        List<AiModelClient.ToolSpec> specs = agent.tools().stream().map(t -> new AiModelClient.ToolSpec(t.name(), t.description(), t.schema(), t.requiredParams())).toList();
        // 접수에서 걸러도 앞선 대화, 상품 글, 시험 화면에 남아 있을 수 있어 보내기 바로 앞에서 한 번 더 (IM-1030)
        // 주문번호와 회원번호는 이 실행에서만 쓰는 임시 이름으로 바꿔 보내고 답과 도구 인자에서 되돌린다. 근거(evidence)와 기록은 원래 번호 그대로다 (대기-20)
        AiNumberAlias alias = new AiNumberAlias();
        alias.hide(talk.earlier());   // 앞에서 송장번호라고 적은 값을 먼저 알려 둔다. 그 질문은 모델에 주는 앞선 대화에서 이미 빠졌을 수 있다
        List<Message> messages = new ArrayList<>(List.of(Message.user(alias.hide(AiPrivateText.hide(AiPhoneNumber.hide(question))), image)));
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        List<Asked> asks = new ArrayList<>();
        int seq = 0, modelSeq = 0, turn = 0;   // seq = 모델·도구 호출이 함께 쓰는 실행 안 순번
        try {
            while (true) {
                Reply reply = null;
                turn++;
                Integer retryOf = null;
                for (int attempt = 1; reply == null; attempt++) {
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    Duration left = Duration.ofNanos(end - System.nanoTime());
                    if (left.isNegative() || left.isZero()) return Result.failed(Failure.TIMEOUT);
                    List<Message> soFar = List.copyOf(messages);
                    AiRunAllowance.Hold hold;
                    try {
                        hold = allowance.reserveModel(inputUpper(agent, soFar, specs));
                    } catch (AiRunAllowance.ExhaustedException e) {
                        // 끊긴 호출은 요금이 나갔을 수 있어 상한만큼 쓴 것으로 남는다. 다시 부를 몫이 모자라면 질문이 길어서가 아니라 모델 오류로 끝낸다 (14번이 실제 서버에서 찾음)
                        if (attempt > 1) return Result.failed(Failure.MODEL_ERROR);
                        throw e;
                    }
                    modelSeq = ++seq;
                    recorder.modelStarted(new ModelStart(modelSeq, turn, attempt, retryOf, hold.upper()));
                    long asked = System.nanoTime();
                    long[] waited = {-1};   // 허가를 받아 부르기 시작했으면 기다린 시간
                    try {
                        reply = permits.model(left, () -> !canceled.getAsBoolean() && recorder.stillRunning(), rest -> {
                            waited[0] = System.nanoTime() - asked;
                            return client.call(new AiModelClient.Request(agent.code(), agent.model(), agent.system(), soFar, specs,
                                hold.maxOutputTokens(), rest.compareTo(b.modelTimeout()) < 0 ? rest : b.modelTimeout(), agent.options(), agent.resultSchema()));
                        });
                        if (reply == null) throw new StoppedException();
                    } catch (StoppedException e) {   // 허가를 기다리는 동안 끝난 실행. 모델은 부르지 않았다
                        hold.cancel();
                        recorder.modelNotCalled(modelSeq);
                        throw e;
                    } catch (InterruptedException e) {
                        if (waited[0] < 0) {
                            hold.cancel();
                            recorder.modelNotCalled(modelSeq);
                        } else recorder.modelEnded(new ModelEnd(modelSeq, hold.settleUnknown(), null, AiModelException.Kind.INTERRUPTED, null, null, null, Duration.ofNanos(waited[0])));
                        throw e;
                    } catch (AiRejectedException e) {   // 남은 시간 안에 모델 허가를 못 얻음. 모델은 부르지 않았다
                        hold.cancel();
                        recorder.modelNotCalled(modelSeq);
                        return Result.failed(Failure.TIMEOUT);
                    } catch (AiModelException e) {
                        recorder.modelEnded(new ModelEnd(modelSeq, e.kind().free ? hold.settle(new AiModelClient.Usage(0, 0, 0, 0)) : hold.settleUnknown(), null, e.kind(), e.vendorCode(), null, null, Duration.ofNanos(waited[0])));
                        retryOf = modelSeq;
                        if (!e.kind().retryable || attempt > b.maxRetries()) return Result.failed(switch (e.kind()) {
                            case SPEND_LIMIT -> Failure.SPEND_LIMIT;
                            case REFUSED -> Failure.MODEL_REFUSED;
                            case BAD_REPLY -> Failure.BAD_REPLY;
                            case TIMEOUT -> Failure.TIMEOUT;
                            default -> Failure.MODEL_ERROR;
                        });
                        Duration wait = b.waitFor(e);
                        if (wait.toNanos() >= end - System.nanoTime()) return Result.failed(Failure.MODEL_ERROR);   // 기다려도 부를 시간이 없다
                        Thread.sleep(wait);
                        continue;
                    } catch (RuntimeException e) {   // 부르기 바로 앞의 확인에서 DB 오류. 부르지 않은 호출에 상한 비용이 남지 않게 (D25). 부른 뒤의 오류는 상한을 그대로 둔다
                        if (waited[0] < 0) {
                            hold.cancel();
                            recorder.modelNotCalled(modelSeq);
                        }
                        throw e;
                    }
                    // try 밖에서 적는다: 끝 기록을 저장하지 못한 것을 "부르지 않음"으로 읽고 과금된 호출의 행을 지우지 않게. 저장에 실패하면 상한 비용의 행이 남는다
                    recorder.modelEnded(new ModelEnd(modelSeq, hold.settle(reply.usage()), reply.stop(), null, null, reply.requestId(), reply.model(), Duration.ofNanos(waited[0])));
                }
                if (System.nanoTime() - end >= 0) return Result.failed(Failure.TIMEOUT);   // 늦게 온 답은 답으로도 도구 요청으로도 쓰지 않는다. 사용량은 위에서 적었다 (P0 D6)
                if (reply.stop() == AiModelClient.Stop.REFUSED) return Result.failed(Failure.MODEL_REFUSED);
                if (reply.stop() == AiModelClient.Stop.LENGTH) return Result.failed(Failure.ANSWER_CUT);   // 끊긴 답도 끊긴 도구 인자도 쓰지 않는다
                if (reply.calls().isEmpty()) {
                    if (reply.text() == null || reply.text().isBlank()) return Result.failed(Failure.BAD_REPLY);
                    if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                    return gate.stillAlive(subject) ? new Result(End.SUCCEEDED, null, alias.restore(reply.text()), evidence, missed(asks)) : Result.failed(Failure.SUBJECT_REVOKED);
                }
                if (canceled.getAsBoolean()) return new Result(End.CANCELED, null, null);
                if (reply.calls().stream().map(AiModelClient.ToolCall::id).distinct().count() < reply.calls().size()) return Result.failed(Failure.BAD_REPLY);   // 결과를 어느 요청에 돌려줄지 모른다
                allowance.reserveTools(reply.calls().size());
                List<Callable<Outcome>> work = new ArrayList<>();
                int firstToolSeq = seq + 1;
                for (AiModelClient.ToolCall c : reply.calls()) {
                    recorder.toolStarted(++seq, modelSeq, c.id(), AiToolGate.nameForRecord(tools, c.name()));
                    Map<String, Object> args = alias.restore(c.args());
                    work.add(() -> gate.call(subject, tools, c.name(), args, talk));
                }
                List<AiRunExecutor.Branch<Outcome>> done = new ArrayList<>();
                for (int i = 0; i < work.size(); i += TOOLS_AT_ONCE)
                    done.addAll(executor.fork(work.subList(i, Math.min(i + TOOLS_AT_ONCE, work.size())), Duration.ofNanos(Math.max(1_000_000, end - System.nanoTime()))));
                List<ToolResult> results = new ArrayList<>();
                boolean revoked = false;
                for (int i = 0; i < done.size(); i++) {
                    AiModelClient.ToolCall c = reply.calls().get(i);
                    Outcome o = done.get(i).ok() ? done.get(i).value() : Outcome.denied(AiToolGate.nameForRecord(tools, c.name()), AiToolGate.Denial.INTERRUPTED);
                    String sent = alias.hide(AiPrivateText.hide(AiPhoneNumber.hide(JSON.writeValueAsString(forModel(o, "r" + (firstToolSeq + i), agent.units())))));   // 관리자가 적은 글(요청 제목 등)에 든 번호 (IM-1030)
                    recorder.toolEnded(firstToolSeq + i, o, sent.length());
                    if (o.ok()) evidence.put("r" + (firstToolSeq + i), o);
                    asks.add(new Asked(o.tool(), c.args() == null ? Map.of() : c.args(), o.denial(), o.ok() ? com.shop.ai.tool.AiSeen.gap(o) : null));
                    revoked |= o.denial() != null && o.denial().fatal;
                    results.add(new ToolResult(c.id(), !o.ok(), sent));
                }
                if (revoked) return Result.failed(Failure.SUBJECT_REVOKED);
                messages.add(Message.model(reply));
                messages.add(Message.tools(results));
            }
        } catch (AiRunAllowance.ExhaustedException e) {
            return Result.failed(e.failure());
        } catch (StoppedException e) {
            return new Result(End.CANCELED, null, null);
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

    private record Asked(String tool, Map<String, Object> args, AiToolGate.Denial denial, String gap) {}

    /**
     * 끝내 조회하지 못한 것. 같은 도구를 같은 조건으로 다시 불러 성공했으면 뺀다. 조건을 잘못 적어 거절된 것은 고쳐 불러 성공했으면 뺀다.
     * 없는 도구를 부른 것은 조회할 자료가 없는 것이라 세지 않는다.
     */
    private static List<Missed> missed(List<Asked> asks) {
        Map<String, Missed> out = new LinkedHashMap<>();
        for (Asked a : asks) {
            if (a.gap() != null) {   // 성공했지만 찾지 못했거나 볼 수 있는 것만 받음
                out.putIfAbsent(a.tool(), new Missed(a.tool(), null, true, a.gap()));
                continue;
            }
            if (a.denial() == null || a.denial() == AiToolGate.Denial.TOOL) continue;
            boolean same = asks.stream().anyMatch(b -> b.denial() == null && b.tool().equals(a.tool()) && b.args().equals(a.args())), any = asks.stream().anyMatch(b -> b.denial() == null && b.tool().equals(a.tool()));
            if (!same && !(any && a.denial() == AiToolGate.Denial.ARGUMENT)) out.putIfAbsent(a.tool(), new Missed(a.tool(), a.denial(), any));
        }
        return List.copyOf(out.values());
    }

    /**
     * 이번 요청의 입력 토큰 상한: 보낼 글의 바이트 수(토큰 하나는 적어도 1바이트) + 그대로 돌려줄 지난 답의 몫 + 업체가 도구와 답 형식 때문에 붙이는 지시문.
     */
    private static long inputUpper(Agent agent, List<Message> messages, List<AiModelClient.ToolSpec> specs) {
        long bytes = JSON.writeValueAsBytes(List.of(agent.system(), messages, specs, agent.resultSchema() == null ? Map.of() : agent.resultSchema())).length;
        return bytes + VENDOR_PROMPT_TOKENS + messages.stream().filter(m -> m.turn() != null).mapToLong(m -> m.turn().tokensUpper()).sum()
                + messages.stream().filter(m -> m.image() != null).mapToLong(m -> m.image().tokensUpper()).sum();
    }

    /** 거절은 까닭만 알린다. 권한과 담당 범위는 구분하지 않는다 */
    /** 숫자 칸마다 단위. 실측처럼 안쪽에 든 칸도 본다 */
    private static void units(Object v, Map<String, String> labels, Map<String, String> out) {
        if (v instanceof Map<?, ?> m) m.forEach((k, x) -> {
            if (x instanceof Number && labels.containsKey(k.toString())) out.put(k.toString(), labels.get(k.toString()));
            else units(x, labels, out);
        });
        else if (v instanceof java.util.Collection<?> c) c.forEach(x -> units(x, labels, out));
    }

    private static Map<String, Object> forModel(Outcome o, String ref, Map<String, String> labels) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (o.ok()) {
            // 마지막 답은 ref와 줄 번호 i로 자료를 가리킨다. 값은 서버가 채운다 (구현 명세 2장)
            m.put("ref", ref);
            m.put("tool", o.tool());
            m.put("asOf", o.asOf().toString());
            m.put("conditions", o.conditions());
            Map<String, String> units = new LinkedHashMap<>();
            units(o.summary(), labels, units);
            units(o.rows(), labels, units);
            m.put("units", units);
            m.put("totalCnt", o.totalCnt());
            m.put("truncated", o.truncated());
            if (!o.summary().isEmpty()) m.put("summary", o.summary());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Map<String, Object> r : o.rows()) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("i", rows.size());
                x.putAll(r);
                rows.add(x);
            }
            m.put("rows", rows);
        } else {
            m.put("error", switch (o.denial()) {
                case PERMISSION, SCOPE, SUBJECT -> "권한 없음";
                case TOOL -> "없는 도구";
                case ARGUMENT -> "인자가 맞지 않음";
                case BUSY -> "지금 바쁨";
                case FAILED, INTERRUPTED -> "조회 실패";
            });
        }
        return m;
    }
}
