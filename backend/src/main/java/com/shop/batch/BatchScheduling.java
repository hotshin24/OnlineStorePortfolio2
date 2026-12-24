package com.shop.batch;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 정기 실행 켜기 (IM-75 A). shop.batch.scheduling.enabled = true일 때만 @Scheduled가 돈다.
 * 테스트는 끄고 작업 서비스를 직접 부른다. 서버가 여러 대여도 작업 행 잠금이 한 번만 돌게 한다 (BT-3 A).
 *
 * <p>스케줄러가 둘이고 스레드는 하나씩이다 (STB-56). 업무 작업끼리는 전처럼 겹치지 않고, 매일 검증과 재고 대사 7개만 따로 돈다.
 * 그래서 검증이 오래 걸려도 결제 결과 조회와 환불 처리가 기다리지 않는다. 검증 스레드를 늘리면 오래 열린 조회가 함께 늘어 하나로 둔다.
 *
 * <p>둘 다 직접 만든다. 스프링 부트는 TaskScheduler 빈이 하나라도 있으면 기본 스케줄러를 만들지 않으므로, 검증용만 만들면 업무 작업까지 그 스레드에서 돈다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "shop.batch.scheduling.enabled", havingValue = "true")
public class BatchScheduling {

    /** 매일 검증과 재고 대사의 @Scheduled(scheduler = …) */
    public static final String CHECK = "checkTaskScheduler";

    /** 업무 작업. scheduler를 적지 않은 @Scheduled는 이 이름의 빈에서 돈다. 스프링 부트의 기본값 그대로(스레드 1개, scheduling-) */
    @Bean("taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.build();
    }

    /** 끌 때: 도는 규칙이 끝나 실행 행을 닫기를 기다린 뒤에 접속 풀을 닫는다. 새 규칙은 시작하지 않는다({@link BatchRunner#runCheck}) */
    @Bean(CHECK)
    @DependsOn("dataSource")
    public ThreadPoolTaskScheduler checkTaskScheduler(BatchProperties props) {
        ThreadPoolTaskScheduler s = new ThreadPoolTaskScheduler();
        s.setPoolSize(1);
        s.setThreadNamePrefix(props.check().threadNamePrefix());
        s.setWaitForTasksToCompleteOnShutdown(true);
        s.setAwaitTerminationMillis(props.check().shutdownWait().toMillis());
        s.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);   // 다음 날 예약까지 기다리지 않게
        return s;
    }
}
