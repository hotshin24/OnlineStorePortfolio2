package com.shop.ai.run;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessResourceFailureException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** 지정한 AI 실행 저장의 DB 오류를 한 번만 만든다. 실제 호출은 FakeAiModelClient만 사용한다. */
@TestConfiguration(proxyBeanMethods = false)
class AiRunSaveFailureHook {
    private record Failure(long runId, String method, CountDownLatch reached) {}
    private static final AtomicReference<Failure> armed = new AtomicReference<>();
    private static volatile CountDownLatch reached;

    static void arm(long runId, String method) {
        reached = new CountDownLatch(1);
        armed.set(new Failure(runId, method, reached));
    }
    static void reset() { armed.set(null); reached = null; }
    static boolean awaitFailure() throws InterruptedException { return reached != null && reached.await(10, TimeUnit.SECONDS); }

    @Bean
    static BeanPostProcessor aiRunSaveFailureProcessor() {
        return new BeanPostProcessor() {
            @Override public Object postProcessAfterInitialization(Object bean, String name) {
                if (!(bean instanceof AiMapper mapper)) return bean;
                return Proxy.newProxyInstance(AiMapper.class.getClassLoader(), new Class<?>[]{AiMapper.class}, (proxy, method, args) -> {
                    Failure f = armed.get();
                    // INSERT 전 Run의 생성 ID는 아직 없다. 원본 매퍼가 같은 객체에 번호를 채우도록 그대로 전달한다.
                    Long id = null;
                    if (args != null && args.length > 0) {
                        if (args[0] instanceof AiRows.ModelCall call) id = call.aiRunId;
                        else if (args[0] instanceof AiRows.Run run) id = run.aiRunId;
                    }
                    boolean hit = f != null && f.method().equals(method.getName()) && (f.runId() < 0 || id != null && f.runId() == id)
                            && (!method.getName().equals("endRun") || ((AiRows.Run) args[0]).answerEnc != null)
                            && armed.compareAndSet(f, null);
                    if (hit && method.getName().equals("insertModelCall")) {
                        f.reached().countDown();
                        throw new DataAccessResourceFailureException("시험: 모델 호출 전 기록 INSERT 실패");
                    }
                    Object value;
                    try { value = method.invoke(mapper, args); }
                    catch (InvocationTargetException e) { throw e.getCause(); }
                    if (hit) {
                        f.reached().countDown();
                        throw new DataAccessResourceFailureException("시험: 답 UPDATE 뒤 저장 트랜잭션 실패");
                    }
                    return value;
                });
            }
        };
    }
}
