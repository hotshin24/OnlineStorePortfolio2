package com.shop.delivery.carrier;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 가짜 택배사 (IM-67 A, shop.delivery.courier.client = fake). 같은 요청 키면 같은 송장번호를 돌려준다.
 * 테스트는 prepareFailure로 다음 발번을 실패시킬 수 있다. 번호는 69로 시작하는 12자리(테스트 데이터 56…과 겹치지 않음).
 */
@Component
@ConditionalOnProperty(name = "shop.delivery.courier.client", havingValue = "fake")
public class FakeCourierClient implements CourierClient {

    /** 송장번호 12자리. 시작값에 이 실행의 구분(시각)을 더해 백엔드를 다시 켜도 이전 실행·데모 주문이 남긴 송장번호와 겹치지 않게 (관리자 04 확인 중 찾은 UK 중복) */
    private final AtomicLong seq = new AtomicLong(690_000_000_000L + (System.currentTimeMillis() / 1000 % 1_000_000) * 100_000L);
    private final Map<String, String> issued = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();
    /** 받는 사람 정보와 공동현관 비밀번호가 들어 있어 마지막 20건만 둔다 */
    private final Map<String, WaybillIssueRequest> requests = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, WaybillIssueRequest> eldest) { return size() > 20; }
    });
    private final Map<String, String> failures = new ConcurrentHashMap<>();

    @Override
    public String issue(WaybillIssueRequest r) {
        calls.computeIfAbsent(r.requestKey(), k -> new AtomicInteger()).incrementAndGet();
        requests.put(r.requestKey(), r);
        String fail = failures.remove(r.requestKey());
        if (fail != null) throw new CourierException(fail);
        return issued.computeIfAbsent(r.requestKey(), k -> Long.toString(seq.incrementAndGet()));
    }

    @Override
    public void cancel(String trackingNo) {
        calls.computeIfAbsent("CANCEL:" + trackingNo, k -> new AtomicInteger()).incrementAndGet();
        String fail = failures.remove("CANCEL:" + trackingNo);
        if (fail != null) throw new CourierException(fail);
    }

    /** 다음 한 번을 실패시킨다. 키는 발번 요청 키 또는 CANCEL:{송장번호} */
    public void prepareFailure(String requestKey, String message) {
        failures.put(requestKey, message);
    }

    /** 마지막으로 받은 발번 요청 (시험용) */
    public WaybillIssueRequest request(String requestKey) { return requests.get(requestKey); }

    public int calls(String requestKey) {
        AtomicInteger c = calls.get(requestKey);
        return c == null ? 0 : c.get();
    }
}
