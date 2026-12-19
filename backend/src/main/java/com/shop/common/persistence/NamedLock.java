package com.shop.common.persistence;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.TreeSet;

/**
 * 업무 키 이름 잠금 (MySQL GET_LOCK, 결제 PYC-105 A·PYC-155 A). 아직 행이 없어 행 잠금으로 막을 수 없는 "겹치면 안 되는 저장"을 한 줄로 세운다.
 * <ul>
 *   <li>트랜잭션 안에서만 부른다. 잠금은 그 트랜잭션의 연결에 걸리고, 커밋·롤백 뒤 같은 연결에서 푼다(이름 잠금은 커밋 때 저절로 풀리지 않는다).</li>
 *   <li>여러 개면 이름순으로 잡아 서로 기다리는 일을 막는다. 이름이 64자를 넘으면 접두어 + SHA-256 앞 40자로 줄인다.</li>
 *   <li>대기 시간을 넘으면 409 RESOURCE_BUSY.</li>
 * </ul>
 */
@Component
public class NamedLock {

    private static final Logger log = LoggerFactory.getLogger(NamedLock.class);
    private static final int WAIT_SECONDS = 5;

    private final JdbcTemplate jdbc;

    public NamedLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lock(Collection<String> names) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("이름 잠금은 트랜잭션 안에서만 잡는다");
        TreeSet<String> sorted = new TreeSet<>();
        for (String n : names) sorted.add(shorten(n));
        for (String n : sorted) {
            Integer got = jdbc.queryForObject("SELECT GET_LOCK(?, ?)", Integer.class, n, WAIT_SECONDS);
            if (got == null || got != 1) throw new BusinessException(ErrorCode.RESOURCE_BUSY, "같은 대상을 다른 요청이 처리하고 있습니다. 잠시 뒤 다시 하세요.");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    try {
                        jdbc.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, n);   // 트랜잭션이 쓰던 연결이 아직 이 스레드에 묶여 있다
                    } catch (RuntimeException e) {
                        log.error("이름 잠금 풀기 실패 (연결이 닫히면 풀림): {}", n, e);
                    }
                }
            });
        }
    }

    static String shorten(String name) {
        if (name.length() <= 64) return name;
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            int cut = name.indexOf(':');
            String prefix = cut < 0 || cut > 22 ? name.substring(0, 22) : name.substring(0, cut);
            return prefix + ":" + HexFormat.of().formatHex(h).substring(0, 40);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
