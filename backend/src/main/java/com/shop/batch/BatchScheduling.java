package com.shop.batch;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 정기 실행 켜기 (IM-75 A). shop.batch.scheduling.enabled = true일 때만 @Scheduled가 돈다.
 * 테스트는 끄고 작업 서비스를 직접 부른다. 서버가 여러 대여도 작업 행 잠금이 한 번만 돌게 한다 (BT-3 A).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "shop.batch.scheduling.enabled", havingValue = "true")
public class BatchScheduling {
}
