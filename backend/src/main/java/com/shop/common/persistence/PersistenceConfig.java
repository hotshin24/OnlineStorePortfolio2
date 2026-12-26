package com.shop.common.persistence;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.support.JdbcTransactionManager;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class PersistenceConfig {

    /** 시각은 이 Clock에서 얻는다(테스트에서 고정 시각으로 바꿀 수 있게). KST (MY-4 A). */
    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }

    /** 마이그레이션 뒤에 작업 계정과 운영 조회 계정의 권한을 맞춘다. 계정 이름을 주지 않으면 아무 일도 하지 않는다 (STB-117) */
    @Bean
    public DbAccounts dbAccounts(@Value("${shop.db.job.user:}") String jobUser, @Value("${shop.db.job.password:}") String jobPassword, @Value("${shop.db.reader.user:}") String readerUser) {
        return new DbAccounts(new DbAccounts.Account(jobUser, jobPassword), new DbAccounts.Account(readerUser, null));
    }

    /** 커밋 뒤에 할 일을 연결을 돌려준 다음에 돌린다 (AfterRelease). 나머지는 스프링 부트가 만들던 것과 같다 */
    @Bean
    public JdbcTransactionManager transactionManager(DataSource dataSource, ObjectProvider<TransactionManagerCustomizers> customizers) {
        JdbcTransactionManager tm = new AfterRelease.Manager(dataSource);
        customizers.ifAvailable(c -> c.customize(tm));
        return tm;
    }
}
