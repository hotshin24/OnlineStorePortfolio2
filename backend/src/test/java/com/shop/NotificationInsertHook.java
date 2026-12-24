package com.shop;

import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.mapper.NotificationMapper;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 잠금 순서 시험용 훅 (3번 세션): 알림 매퍼를 감싸 정한 알림 종류의 발송 행 INSERT 직전(또는 직후)에 멈추거나 오류를 낸다.
 * 알림 행 INSERT는 회원 FK 확인으로 회원 행을 공유 잠금하므로, 그 순간에 다른 트랜잭션을 끼워 넣어 잠금 순서를 시험한다.
 * 스파이는 인터페이스 매퍼의 실제 메서드를 부르지 못해 JDK 프록시로 감싼다. 시험이 끝나면 {@link #reset()}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class NotificationInsertHook {

    /** DEADLOCK_ONCE = 처음 한 번만 교착 예외(재시도 시험) */
    public enum Mode { PAUSE_BEFORE, PAUSE_AFTER, FAIL, DEADLOCK_ONCE }

    /** 알림 종류 대신 주는 값: 반품 신청 행(CLM_CLAIM) INSERT 직전에서 멈춘다. 이 INSERT도 회원 FK 확인으로 회원 행을 공유 잠금한다 (STB-43) */
    public static final String CLAIM = "CLM_CLAIM";

    static volatile String type;
    static volatile Mode mode;
    static volatile CountDownLatch reached, release;

    /** type 알림 행 INSERT에서 mode대로. 멈춤이면 reached를 열고 release를 기다린다 (최대 15초) */
    public static void arm(String notificationType, Mode m, CountDownLatch reachedLatch, CountDownLatch releaseLatch) {
        reached = reachedLatch;
        release = releaseLatch;
        mode = m;
        type = notificationType;
    }

    public static void reset() {
        type = null;
        mode = null;
        reached = null;
        release = null;
    }

    @Bean
    static BeanPostProcessor notificationInsertHookProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                if (bean instanceof com.shop.claim.mapper.ClaimMapper claims)
                    return Proxy.newProxyInstance(claims.getClass().getClassLoader(), new Class<?>[]{com.shop.claim.mapper.ClaimMapper.class}, (px, m, args) -> {
                        if (CLAIM.equals(type) && mode == Mode.PAUSE_BEFORE && "insertClaim".equals(m.getName())) pause();
                        try {
                            return m.invoke(claims, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
                if (!(bean instanceof NotificationMapper target)) return bean;
                return Proxy.newProxyInstance(NotificationMapper.class.getClassLoader(), new Class<?>[]{NotificationMapper.class}, (px, m, args) -> {
                    String t = type;
                    Mode md = mode;
                    boolean hit = t != null && "insertSend".equals(m.getName()) && args[0] instanceof NotificationSendRow r && t.equals(r.notificationTypeCd);
                    if (hit && md == Mode.DEADLOCK_ONCE) {
                        mode = null;
                        throw new org.springframework.dao.DeadlockLoserDataAccessException("시험: 교착", null);
                    }
                    if (hit && md == Mode.FAIL) throw new org.springframework.dao.DataAccessResourceFailureException("시험: 알림 INSERT 실패");
                    if (hit && md == Mode.PAUSE_BEFORE) pause();
                    Object out;
                    try {
                        out = m.invoke(target, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (hit && md == Mode.PAUSE_AFTER) pause();
                    return out;
                });
            }
        };
    }

    /** 한쪽 결과: 값 또는 예외 요약 */
    public record Outcome(Object value, String error) {
        public boolean ok() {
            return error == null;
        }
    }

    /** retries = 이 경합 동안 잠금 충돌 재시도 횟수 (0이어야 순서가 맞은 것) */
    public record Race(Outcome holder, Outcome intruder, long retries) {}

    /**
     * holder 트랜잭션이 type 알림 INSERT 지점(mode)에서 멈춘 사이 intruder를 시작하고, intruder가 잠금에 닿을 시간(1.5초)을 준 뒤 holder를 놓는다.
     * 순서가 어긋나 있으면 이 사이에 교착(1213)이 나고 한쪽이 되돌려진다.
     */
    public static Race race(String type, Mode mode, java.util.concurrent.Callable<?> holder, java.util.concurrent.Callable<?> intruder) throws Exception {
        long retries0 = com.shop.common.persistence.LockConflictRetry.retryCount();
        CountDownLatch in = new CountDownLatch(1), rel = new CountDownLatch(1);
        arm(type, mode, in, rel);
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<?> h = ex.submit(holder);
            if (!in.await(20, TimeUnit.SECONDS)) throw new AssertionError("holder가 " + type + " 알림 INSERT에 닿지 않음: " + outcome(h));
            java.util.concurrent.Future<?> i = ex.submit(intruder);
            Thread.sleep(1500);
            rel.countDown();
            Outcome ho = outcome(h), io = outcome(i);
            return new Race(ho, io, com.shop.common.persistence.LockConflictRetry.retryCount() - retries0);
        } finally {
            rel.countDown();
            reset();
            ex.shutdownNow();
        }
    }

    private static Outcome outcome(java.util.concurrent.Future<?> f) throws InterruptedException {
        try {
            return new Outcome(f.get(30, TimeUnit.SECONDS), null);
        } catch (java.util.concurrent.ExecutionException e) {
            StringBuilder b = new StringBuilder();
            for (Throwable t = e.getCause(); t != null; t = t.getCause()) b.append(b.isEmpty() ? "" : " <- ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
            return new Outcome(null, b.toString());
        } catch (java.util.concurrent.TimeoutException e) {
            return new Outcome(null, "시간 초과");
        }
    }

    private static void pause() throws InterruptedException {
        CountDownLatch in = reached, rel = release;
        if (in == null) return;
        in.countDown();
        rel.await(15, TimeUnit.SECONDS);
    }
}
