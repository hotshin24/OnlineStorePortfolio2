package com.shop.batch;

import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 앱 배치 등록부 (구현 IM-431 A). 빈이 만들어질 때 {@link BatchJob}이 붙은 메서드를 (작업 코드, 빈, 메서드)로 모은다.
 * 빈은 트랜잭션 프록시일 수 있어 프록시에서 부를 수 있는 메서드로 바꿔 둔다. 같은 작업 코드가 두 번이면 시작을 멈춘다.
 */
@Component
public class BatchJobs implements BeanPostProcessor {

    private record Entry(Object bean, Method method) {}

    private final Map<String, Entry> jobs = new TreeMap<>();
    private final Set<String> checks = new TreeSet<>();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        Class<?> target = AopUtils.getTargetClass(bean);
        ReflectionUtils.doWithMethods(target, m -> {
            BatchJob a = AnnotationUtils.findAnnotation(m, BatchJob.class);
            if (a == null) return;
            if (m.getParameterCount() != 0 || !BatchRunRow.class.equals(m.getReturnType()))
                throw new IllegalStateException("@BatchJob 메서드는 인자 없이 BatchRunRow를 돌려줘야 합니다: " + m);
            Entry before = jobs.put(a.value(), new Entry(bean, AopUtils.selectInvocableMethod(m, bean.getClass())));
            Scheduled at = AnnotationUtils.findAnnotation(m, Scheduled.class);
            if (at != null && BatchScheduling.CHECK.equals(at.scheduler())) checks.add(a.value());
            if (before != null) throw new IllegalStateException("같은 작업 코드가 두 번 등록됐습니다: " + a.value());
        });
        return bean;
    }

    public boolean contains(String jobCd) {
        return jobs.containsKey(jobCd);
    }

    public Set<String> codes() {
        return jobs.keySet();
    }

    /** 검증 전용 스케줄러에서 도는 작업 (STB-56) */
    public Set<String> checkCodes() {
        return checks;
    }

    /** 등록된 본문을 부른다. 실행 계기는 호출자가 {@link BatchRunner#withLaunch}로 정한다 */
    public BatchRunRow run(String jobCd) {
        Entry e = jobs.get(jobCd);
        if (e == null) throw new IllegalArgumentException("등록되지 않은 앱 배치: " + jobCd);
        try {
            return (BatchRunRow) e.method().invoke(e.bean());
        } catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof RuntimeException r) throw r;
            throw new IllegalStateException(ex.getCause());
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
