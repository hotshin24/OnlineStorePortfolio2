package com.shop.ai.engine;

import com.shop.ai.model.AiModelClient.Usage;
import com.shop.ai.engine.AiRunLoop.Failure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

/**
 * 실행 한 건이 쓸 수 있는 몫 (AI-83, AI-85). 부모와 자식이 <b>이 객체 하나를 함께</b> 써서, 동시에 불러도 합계가 넘지 않는다.
 * 모델을 부르기 전에 그 호출의 최대치를 빼 두고 답이 오면 실제 값으로 고친다. 답을 못 받은 호출은 요금이 나갔을 수 있어 최대치 그대로 둔다.
 */
public class AiRunAllowance {

    private static final Logger log = LoggerFactory.getLogger(AiRunAllowance.class);
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    /** 어느 도우미도, 끊겨서 다시 부른 때에도 실행 하나가 넘지 못하는 입력 (AI-83 추가값, DB의 CHECK와 같은 값) */
    private static final long RUN_INPUT_MAX = 120_000;
    /** 끊긴 뒤 남은 답 몫이 이보다 작으면 다시 부르지 않는다: 답이 중간에 잘려 돈만 나간다 */
    private static final int LEAST_REPLY_AFTER_LOSS = 500;

    /** 100만 토큰당 단가 (USD). 호출 하나의 비용마다 6자리로 올린다: 실행의 비용이 호출 비용의 합과 같아야 한다 */
    public record Prices(BigDecimal input, BigDecimal output, BigDecimal cacheRead, BigDecimal cacheWrite) {
        BigDecimal of(Usage u) {
            return input.multiply(BigDecimal.valueOf(u.input())).add(output.multiply(BigDecimal.valueOf(u.output())))
                    .add(cacheRead.multiply(BigDecimal.valueOf(u.cacheRead()))).add(cacheWrite.multiply(BigDecimal.valueOf(u.cacheWrite())))
                    .divide(MILLION).setScale(6, RoundingMode.CEILING);
        }

        BigDecimal highestInput() { return input.max(cacheRead).max(cacheWrite); }
    }

    /** 설정 버전에 적힌 상한 */
    public record Caps(int modelCalls, int toolCalls, long inputTokens, long outputTokens, long requestInputTokens, int requestOutputTokens,
                       BigDecimal cost, Prices prices) {
        /** 입력이 10만 토큰부터 비싸지는 모델이 있어 그 아래로만 둔다 */
        public Caps {
            requestInputTokens = Math.min(requestInputTokens, 99_999);
        }

        /** 토큰을 끝까지 쓸 때의 비용. 접수할 때 예약할 금액의 기준 (6자리 올림) */
        public BigDecimal fullCost() {
            return prices.highestInput().multiply(BigDecimal.valueOf(inputTokens)).add(prices.output().multiply(BigDecimal.valueOf(outputTokens)))
                    .divide(MILLION).setScale(6, RoundingMode.CEILING);
        }
    }

    /** 호출 하나의 정산. confirmed가 false면 사용량을 몰라 최대치로 적은 추정 */
    public record Charge(Usage usage, BigDecimal cost, boolean confirmed) {}

    /** 몫이 모자라 부르지 않는다. 실행이 이 까닭으로 끝난다 */
    public static class ExhaustedException extends RuntimeException {
        private final transient Failure failure;

        ExhaustedException(Failure failure) {
            super(failure.name());
            this.failure = failure;
        }

        public Failure failure() { return failure; }
    }

    /** 부르기 전에 빼 둔 몫 */
    public final class Hold {
        private final Usage max;
        private final BigDecimal cost;
        private Charge charge;

        private Hold(Usage max, BigDecimal cost) {
            this.max = max;
            this.cost = cost;
        }

        public int maxOutputTokens() { return (int) max.output(); }

        /** 부르기 전에 적어 둘 상한값. 답이 오지 않으면 이 값이 그대로 남는다 */
        public Charge upper() { return new Charge(max, cost, false); }

        /** 답이 왔거나, 업체가 처리하지 않은 것이 확실한 오류(사용량 0) */
        public Charge settle(Usage actual) {
            synchronized (AiRunAllowance.this) {
                if (charge != null) return charge;
                if (closed) return charge = upper();   // 이미 상한으로 정산이 끝남
                BigDecimal real = caps.prices().of(actual);
                input += inputOf(actual) - max.input();
                output += actual.output() - max.output();
                spent = spent.add(real).subtract(cost);
                if (inputOf(actual) > max.input() || real.compareTo(cost) > 0) log.warn("AI 호출이 빼 둔 몫을 넘음: 입력 {}/{}", inputOf(actual), max.input());
                return charge = new Charge(actual, real, true);
            }
        }

        /** 답을 못 받음 (시간 초과, 끊김, 서버 오류). 몫을 돌려주지 않는다 */
        public Charge settleUnknown() {
            synchronized (AiRunAllowance.this) {
                if (charge != null) return charge;
                if (lostInput == 0) lostInput = max.input();   // 처음 끊긴 하나만. 비용과 호출 수에는 그대로 남는다
                return charge = upper();
            }
        }

        /** 부르지도 않음 */
        void cancel() {
            synchronized (AiRunAllowance.this) {
                if (charge != null) return;
                settle(new Usage(0, 0, 0, 0));
                modelCalls--;
            }
        }
    }

    private final Caps caps;
    private int modelCalls, toolCalls;
    private long input, output;
    /** 답을 못 받은 첫 호출의 입력 상한. 끊긴 것 때문에 다시 부르기가 도우미의 입력 한도에 막히지 않게 이만큼만 더 준다 (STB-96) */
    private long lostInput;
    private BigDecimal spent = BigDecimal.ZERO;
    private long deadline;
    private boolean closed;

    public AiRunAllowance(Caps caps) {
        this.caps = caps;
    }

    /**
     * 실행 전체의 마감 (System.nanoTime 기준). 처음 부른 쪽이 정하고 자식은 같은 마감을 쓴다: 부모가 끝난 뒤 자식만 계속하지 않는다 (P0 D11)
     */
    public synchronized long deadline(Duration total) {
        if (deadline == 0) deadline = System.nanoTime() + total.toNanos();
        return deadline;
    }

    /** 실행이 끝났다. 남은 갈래는 모델도 도구도 새로 부르지 못하고, 늦게 온 답은 금액을 바꾸지 못한다 (P0 D11·D12) */
    public synchronized void close() { closed = true; }

    private void requireOpen() {
        if (closed) throw new AiRunLoop.StoppedException();
        if (deadline != 0 && System.nanoTime() - deadline >= 0) throw new ExhaustedException(Failure.TIMEOUT);
    }

    /** @param inputUpper 입력 토큰의 상한. 보낼 요청의 바이트 수를 넣는다 (토큰 하나는 적어도 1바이트) */
    public Hold reserveModel(long inputUpper) { return reserveModel(inputUpper, Keep.NONE); }

    /** 이만큼은 다른 갈래가 쓰게 남긴다 */
    public record Keep(int modelCalls, long input, long output) {
        static final Keep NONE = new Keep(0, 0, 0);
    }

    /** 같은 몫을 함께 쓰되, 이 갈래는 모델을 calls번까지만 부르고 keep만큼은 건드리지 못한다. 한 갈래가 다 써서 마지막 정리를 못 하는 일을 막는다 */
    public AiRunAllowance share(int calls, Keep keep) {
        AiRunAllowance whole = this;
        return new AiRunAllowance(caps) {
            private int left = calls;

            @Override public long deadline(Duration total) { return whole.deadline(total); }
            @Override public void close() { throw new IllegalStateException("갈래가 전체를 닫지 않는다"); }
            @Override public BigDecimal spent() { return whole.spent(); }
            @Override public void reserveTools(int count) { whole.reserveTools(count); }

            @Override public synchronized Hold reserveModel(long inputUpper) {
                if (left <= 0) throw new ExhaustedException(Failure.CALL_LIMIT);
                Hold h = whole.reserveModel(inputUpper, keep);
                left--;
                return h;
            }
        };
    }

    private synchronized Hold reserveModel(long inputUpper, Keep keep) {
        requireOpen();
        // 끊긴 호출을 다시 부르느라 수를 다 썼으면 질문이 길어서가 아니다. 회의에서 넷이 함께 끊기면 남은 하나가 여기에 닿는다 (STB-96, 3번이 찾음)
        if (modelCalls >= caps.modelCalls() - keep.modelCalls()) throw new ExhaustedException(lostInput > 0 ? Failure.MODEL_ERROR : Failure.CALL_LIMIT);
        long out = Math.min(caps.requestOutputTokens(), caps.outputTokens() - keep.output() - output);
        BigDecimal inputCost = caps.prices().highestInput().multiply(BigDecimal.valueOf(inputUpper));
        if (lostInput > 0) {   // 비용 상한은 그대로다. 남은 돈이 모자라면 답의 길이를 줄여 부르고, 너무 짧아지면 부르지 않는다
            BigDecimal left = caps.cost().subtract(spent).multiply(MILLION).subtract(inputCost);
            out = Math.min(out, left.signum() <= 0 ? 0 : left.divide(caps.prices().output(), 0, RoundingMode.DOWN).longValue());
            if (out < Math.min(LEAST_REPLY_AFTER_LOSS, caps.requestOutputTokens())) out = 0;
        }
        long inputCap = Math.min(caps.inputTokens() + lostInput, Math.max(caps.inputTokens(), RUN_INPUT_MAX));
        if (inputUpper > caps.requestInputTokens()) throw new ExhaustedException(Failure.TOKEN_LIMIT);
        // 끊긴 호출이 있었으면 질문이 길어서가 아니라 모델과의 연결 때문에 몫이 모자란 것이다
        if (input + inputUpper > inputCap - keep.input() || out <= 0) throw new ExhaustedException(lostInput > 0 ? Failure.MODEL_ERROR : Failure.TOKEN_LIMIT);
        BigDecimal cost = inputCost.add(caps.prices().output().multiply(BigDecimal.valueOf(out))).divide(MILLION).setScale(6, RoundingMode.CEILING);
        if (spent.add(cost).compareTo(caps.cost()) > 0) throw new ExhaustedException(Failure.COST_LIMIT);
        modelCalls++;
        input += inputUpper;
        output += out;
        spent = spent.add(cost);
        return new Hold(new Usage(inputUpper, out, 0, 0), cost);
    }

    /** 답 하나가 부른 도구를 한꺼번에. 넘으면 하나도 부르지 않는다 */
    public synchronized void reserveTools(int count) {
        requireOpen();
        if (toolCalls + count > caps.toolCalls()) throw new ExhaustedException(Failure.CALL_LIMIT);
        toolCalls += count;
    }

    /** 지금까지의 비용. 답을 기다리는 호출은 최대치로 센다. 실행이 끝난 뒤에는 정산할 금액 */
    public synchronized BigDecimal spent() { return spent; }

    public synchronized long inputTokens() { return input; }

    public synchronized long outputTokens() { return output; }

    public synchronized int modelCalls() { return modelCalls; }

    static long inputOf(Usage u) { return u.input() + u.cacheRead() + u.cacheWrite(); }
}
