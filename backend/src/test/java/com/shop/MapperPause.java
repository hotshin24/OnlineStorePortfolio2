package com.shop;

import com.shop.member.mapper.ConsentMapper;
import com.shop.member.mapper.MemberMapper;
import com.shop.notification.mapper.NotificationMapper;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 잠금 순서 시험용 훅 (STB-49, STB-51): 정한 매퍼 메서드를 부르기 직전에 한 번 멈춘다. 그 사이 다른 처리를 끼워 넣어 교착이 나는 순간을 매번 만든다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class MapperPause {

    static volatile String method;
    static volatile CountDownLatch reached, release;

    @Bean
    static BeanPostProcessor mapperPauseProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                for (Class<?> type : new Class<?>[]{MemberMapper.class, ConsentMapper.class, NotificationMapper.class})
                    if (type.isInstance(bean)) return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (px, m, args) -> {
                        pauseIf(m.getName());
                        try {
                            return m.invoke(bean, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
                return bean;
            }
        };
    }

    private static void pauseIf(String called) throws InterruptedException {
        CountDownLatch in, out;
        synchronized (MapperPause.class) {
            if (!called.equals(method)) return;
            method = null;   // 처음 부른 쪽만 멈춘다
            in = reached;
            out = release;
        }
        in.countDown();
        out.await(15, TimeUnit.SECONDS);
    }

    /** error가 null이면 성공 */
    public record Outcome(Object value, String error) {}

    public record Race(Outcome holder, Outcome intruder) {}

    /** holder가 mapperMethod 직전에 멈춘 사이 intruder를 시작하고, intruder가 잠금에 닿을 시간(1.5초)을 준 뒤 holder를 놓는다 */
    public static Race race(String mapperMethod, Callable<?> holder, Callable<?> intruder) throws Exception {
        CountDownLatch in = new CountDownLatch(1), out = new CountDownLatch(1);
        reached = in;
        release = out;
        method = mapperMethod;
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<?> h = ex.submit(holder);
            if (!in.await(20, TimeUnit.SECONDS)) throw new AssertionError("holder가 " + mapperMethod + "에 닿지 않음: " + outcome(h));
            Future<?> i = ex.submit(intruder);
            Thread.sleep(1500);
            out.countDown();
            return new Race(outcome(h), outcome(i));
        } finally {
            method = null;
            out.countDown();
            ex.shutdownNow();
        }
    }

    private static Outcome outcome(Future<?> f) throws Exception {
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
}
