package com.shop.common.code;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 공통코드 캐시 (CM-21 A, 구현 IM-569 A·IM-570 A).
 * <ul>
 *   <li>앱이 뜰 때 모두 읽고 앱이 쓰는 정책값({@link PolicyKey})을 확인한다. 하나라도 없거나 틀리면 기동을 멈춘다.</li>
 *   <li>그 뒤 정해진 주기(설정값 shop.code.refresh-interval, 1분)마다 바뀐 행이 있는지 보고, 있으면 전체를 다시 읽는다.
 *       화면에서 저장한 서버는 커밋 직후 바로 다시 읽는다({@link #reload}).</li>
 *   <li>실행 중 다시 읽은 정책값이 틀리면 그 키만 마지막 정상 값을 쓰고 오류 로그를 남긴다. 주문이 멈추지 않게 하려는 것이다.</li>
 *   <li>읽기는 늘 이 클래스의 스레드에서 한다: 호출한 쪽 트랜잭션의 옛 스냅샷을 읽지 않는다.</li>
 * </ul>
 */
@Component
public class CodeCache {

    private static final Logger log = LoggerFactory.getLogger(CodeCache.class);

    private record Snapshot(CodeRows.Stamp stamp, Map<String, Map<String, CodeRows.Value>> values, Map<String, String> groupUse) {}

    private final CodeMapper mapper;
    private final Duration interval;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "code-cache");
        t.setDaemon(true);
        return t;
    });
    private volatile Snapshot now;

    public CodeCache(CodeMapper mapper, @Value("${shop.code.refresh-interval:1m}") Duration interval) {
        this.mapper = mapper;
        this.interval = interval;
    }

    @PostConstruct
    void start() {
        Snapshot s = read();
        List<String> bad = new ArrayList<>();
        for (PolicyKey k : PolicyKey.values()) {
            String why = k.problem(get(s, k.group, k.code));
            if (why != null) bad.add(k.group + "." + k.code + ": " + why);
        }
        if (!bad.isEmpty()) throw new IllegalStateException("공통코드 정책값이 틀려 시작하지 않습니다: " + String.join(", ", bad));
        now = s;
        worker.scheduleWithFixedDelay(this::refreshQuietly, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    /** 지금 바로 다시 읽는다 (화면에서 저장한 뒤) */
    public void reload() {
        try {
            worker.submit(this::load).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            log.error("공통코드 다시 읽기 실패, 다음 주기에 다시 봄", e);
        }
    }

    private void refreshQuietly() {
        try {
            if (!mapper.stamp().same(now.stamp())) load();
        } catch (RuntimeException e) {
            log.error("공통코드 다시 읽기 실패, 이전 값을 계속 씀", e);
        }
    }

    private void load() {
        Snapshot old = now, s = read();
        for (PolicyKey k : PolicyKey.values()) {
            String why = k.problem(get(s, k.group, k.code));
            if (why == null) continue;
            log.error("공통코드 정책값 오류 {}.{}: {}. 마지막 정상 값 {}을 계속 씀", k.group, k.code, why, get(old, k.group, k.code).attr1Val);
            s.values().computeIfAbsent(k.group, g -> new LinkedHashMap<>()).put(k.code, get(old, k.group, k.code));
        }
        now = s;
    }

    private Snapshot read() {
        CodeRows.Stamp stamp = mapper.stamp();   // 표식을 먼저 읽는다: 읽는 사이 바뀐 것은 다음 주기에 다시 읽음
        Map<String, Map<String, CodeRows.Value>> m = new LinkedHashMap<>();
        for (CodeRows.Value v : mapper.findValues()) m.computeIfAbsent(v.codeGroupCd, g -> new LinkedHashMap<>()).put(v.codeCd, v);
        Map<String, String> use = new LinkedHashMap<>();
        for (CodeRows.Group g : mapper.findGroups()) use.put(g.codeGroupCd, g.useYn);
        return new Snapshot(stamp, m, use);
    }

    private static CodeRows.Value get(Snapshot s, String group, String code) {
        Map<String, CodeRows.Value> g = s.values().get(group);
        return g == null ? null : g.get(code);
    }

    public CodeRows.Value find(String group, String code) {
        return get(now, group, code);
    }

    /** 그룹의 값 (정렬 순서대로, 사용 중지 포함) */
    public Map<String, CodeRows.Value> values(String group) {
        return Collections.unmodifiableMap(now.values().getOrDefault(group, Map.of()));
    }

    /** 새로 고를 수 있는 값인가: 그룹도 값도 사용 중 (CM-12 A, CM-23 A) */
    public boolean selectable(String group, String code) {
        CodeRows.Value v = find(group, code);
        return v != null && "Y".equals(v.useYn) && "Y".equals(now.groupUse().get(group));
    }
}
