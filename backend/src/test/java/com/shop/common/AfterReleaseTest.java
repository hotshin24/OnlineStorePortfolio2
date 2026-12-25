package com.shop.common;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.service.AccessLogWriter;
import com.shop.admin.service.AdminAuthService;
import com.shop.common.persistence.AfterRelease;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 커밋 뒤에 할 일은 연결을 돌려준 다음에 돈다 (STB-113) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AfterReleaseTest {

    @Autowired PlatformTransactionManager tm;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminAuthService auth;

    private TransactionTemplate tx(int propagation) {
        TransactionTemplate t = new TransactionTemplate(tm);
        t.setPropagationBehavior(propagation);
        return t;
    }

    private boolean holding() {
        return TransactionSynchronizationManager.hasResource(dataSource) || TransactionSynchronizationManager.isSynchronizationActive();
    }

    @Test
    @DisplayName("미룬 일은 차례대로, 연결을 쥐지 않은 채 돌고, 부른 쪽은 그 뒤에 답을 받는다. 하나가 실패해도 던지지 않고 다음 일을 한다. 되돌리면 하지 않고, 트랜잭션이 없으면 바로 한다")
    void runsAfterRelease() {
        List<String> did = new ArrayList<>();
        TransactionTemplate t = tx(TransactionDefinition.PROPAGATION_REQUIRED);
        t.executeWithoutResult(s -> {
            jdbc.queryForObject("SELECT 1", Integer.class);
            AfterRelease.run(() -> did.add("1 " + holding()));
            AfterRelease.run(() -> { throw new IllegalStateException("업체 오류"); });
            AfterRelease.run(() -> t.executeWithoutResult(x -> AfterRelease.run(() -> did.add("2 " + holding()))));
            assertThat(did).isEmpty();
            assertThat(holding()).isTrue();
        });
        assertThat(did).containsExactly("1 false", "2 false");

        did.clear();
        assertThatThrownBy(() -> t.executeWithoutResult(s -> {
            AfterRelease.run(() -> did.add("되돌림"));
            throw new IllegalStateException("저장 실패");
        })).hasMessage("저장 실패");
        t.executeWithoutResult(s -> {});
        assertThat(did).as("되돌린 일이 다음 트랜잭션에 섞이지 않는다").isEmpty();
        AfterRelease.run(() -> did.add("바로"));
        assertThat(did).containsExactly("바로");
    }

    @Test
    @DisplayName("트랜잭션이 겹치면 가장 바깥 것이 연결을 돌려준 다음에 돈다. 안의 것이 커밋됐으면 바깥이 되돌려져도 한다")
    void nested() {
        List<String> did = new ArrayList<>();
        TransactionTemplate outer = tx(TransactionDefinition.PROPAGATION_REQUIRED), inner = tx(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThatThrownBy(() -> outer.executeWithoutResult(s -> {
            AfterRelease.run(() -> did.add("바깥"));
            inner.executeWithoutResult(x -> AfterRelease.run(() -> did.add("안 " + holding())));
            assertThat(did).isEmpty();
            throw new IllegalStateException("바깥 실패");
        })).hasMessage("바깥 실패");
        assertThat(did).containsExactly("안 false");
    }

    @Test
    @DisplayName("관리자 로그인 30건이 함께 와도 서로의 연결을 기다리지 않고, 거절된 로그인마다 접속 기록이 1행 남는다")
    void manyLogins() throws Exception {
        String id = "none" + UUID.randomUUID().toString().substring(0, 8);
        ExecutorService ex = Executors.newFixedThreadPool(30);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<ErrorCode>> fs = new ArrayList<>();
            for (int i = 0; i < 30; i++)
                fs.add(ex.submit(() -> {
                    go.await();
                    try { auth.login(id, "wrong", new AccessLogWriter.Request("127.0.0.1", "test")); return null; } catch (BusinessException e) { return e.code(); }
                }));
            go.countDown();
            for (Future<ErrorCode> f : fs) assertThat(f.get(25, TimeUnit.SECONDS)).isEqualTo(ErrorCode.ADMIN_LOGIN_FAILED);   // 연결을 기다리다 실패하는 시간은 30초
        } finally {
            ex.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ATTEMPTED_LOGIN_ID_VAL = ?", Integer.class, id)).isEqualTo(30);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE ATTEMPTED_LOGIN_ID_VAL = ?", id);
    }
}
