package com.shop.batch;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableConfigurationProperties(BatchProperties.class)
public class BatchConfig {

    /**
     * 관리자 수동 실행·재실행 전용 스레드 하나 (배치 BT-57 A, 구현 IM-430 A). 요청은 검사만 하고 202로 응답하고 실행은 여기서 차례로 한다.
     * 대기열이 차면 503. 앱을 끌 때 대기 중 실행은 버리고(작업 행이 남지 않음) 실행 중인 것은 끝날 때까지 기다린다.
     */
    @Bean(name = "batchManualExecutor")
    public ThreadPoolTaskExecutor batchManualExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(1);
        ex.setMaxPoolSize(1);
        ex.setQueueCapacity(20);
        ex.setThreadNamePrefix("batch-manual-");
        ex.setWaitForTasksToCompleteOnShutdown(true);
        ex.setAwaitTerminationSeconds(60);
        return ex;
    }
}
