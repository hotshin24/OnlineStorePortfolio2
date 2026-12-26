package com.shop;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.testcontainers.mysql.MySQLContainer;

/** 테스트 DB: 로컬 DB와 같은 MySQL 8.4 + db/conf/my.cnf (IM-5 A). 테스트 클래스가 함께 쓰도록 컨테이너 하나를 재사용한다. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysql(@Value("${shop.test.db.event-scheduler:ON}") String eventScheduler) {
        return new MySQLContainer("mysql:8.4")
                .withDatabaseName("shop")
                .withCommand("mysqld", "--event-scheduler=" + eventScheduler)
                .withConfigurationOverride("mysql-conf") // db/conf/my.cnf (build.gradle.kts의 processTestResources)
                .withEnv("TZ", "Asia/Seoul")
                .withUrlParam("characterEncoding", "UTF-8")
                .withUrlParam("connectionTimeZone", "Asia/Seoul");
    }
}
