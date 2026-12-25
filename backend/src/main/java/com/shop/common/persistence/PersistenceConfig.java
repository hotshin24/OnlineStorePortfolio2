package com.shop.common.persistence;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class PersistenceConfig {

    /** 시각은 이 Clock에서 얻는다(테스트에서 고정 시각으로 바꿀 수 있게). KST (MY-4 A). */
    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
