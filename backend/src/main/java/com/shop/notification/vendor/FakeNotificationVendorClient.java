package com.shop.notification.vendor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 가짜 알림 업체 (구현 IM-229 A, shop.notification.vendor.client = fake). 기본은 접수 → 결과 조회 때 도달이다.
 * 테스트는 수신처·채널별로 다음 결과를 미리 정한다(접수 거절, 결과 실패). 인증번호·임시 비밀번호는 수신처별 마지막 값을 기억해 테스트가 읽는다.
 * 로컬에서 손으로 관리자 로그인을 할 수 있게 인증번호·임시 비밀번호는 로그에도 찍는다(가짜 구현에서만, 수신처는 끝 4자리, IM-117 A와 같음).
 */
@Component
@ConditionalOnProperty(name = "shop.notification.vendor.client", havingValue = "fake")
public class FakeNotificationVendorClient implements NotificationVendorClient {

    private static final Logger log = LoggerFactory.getLogger(FakeNotificationVendorClient.class);

    private final Clock clock;
    /** 요청 번호 앞에 붙이는 이 실행의 구분 (백엔드를 다시 켜도 이전 실행·데모 프로그램이 남긴 번호와 겹치지 않게, 관리자 03 데모 주문 뒤 찾은 UK 중복) */
    private final String run = Long.toString(System.currentTimeMillis(), 36).toUpperCase();
    private final AtomicLong seq = new AtomicLong();
    private final Map<String, Request> accepted = new ConcurrentHashMap<>();         // 업체 요청 번호 → 요청
    private final Map<String, String> byRequestKey = new ConcurrentHashMap<>();      // 우리 발송 ID → 업체 요청 번호 (같은 키 재전송은 같은 접수)
    private final Map<String, ConcurrentLinkedDeque<Object>> prepared = new ConcurrentHashMap<>();  // 수신처|채널 → 다음 결과
    private final Map<String, Map<String, String>> lastVariables = new ConcurrentHashMap<>();
    private final List<Request> calls = java.util.Collections.synchronizedList(new ArrayList<>());

    public FakeNotificationVendorClient(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Accepted send(Request r) {
        calls.add(r);
        Object next = take(r.recipient(), r.channelCd(), true);
        if (next instanceof VendorFailure f) throw f;
        if (next == NO_RESPONSE) throw new IllegalStateException("가짜 응답 없음");
        String no = byRequestKey.computeIfAbsent(r.requestKey(), k -> "FAKE" + run + String.format("%010d", seq.incrementAndGet()));
        accepted.put(no, r);
        lastVariables.put(r.recipient(), r.variables());
        if (r.variables().containsKey("인증번호") || r.variables().containsKey("임시비밀번호"))
            log.info("[가짜 알림] {} ****{} {}", r.channelCd(), tail(r.recipient()), r.variables().getOrDefault("인증번호", r.variables().get("임시비밀번호")));
        return new Accepted(no, now());
    }

    @Override
    public Result inquire(long vendorId, String vendorRequestNo) {
        Request r = accepted.get(vendorRequestNo);
        if (r == null) return null;
        Object next = take(r.recipient(), r.channelCd(), false);
        if (next instanceof Result res) return res;
        if (next == PENDING) return null;
        return new Result(true, now(), "0000", "성공", null);
    }

    // ---------------------------------------------------------------- 테스트용

    private static final Object PENDING = new Object();
    private static final Object NO_RESPONSE = new Object();

    /** 다음 send에 응답 없음 (접수됐는지 모름): 거절이 아니라 일반 오류로 끝난다 */
    public void prepareNoResponse(String recipient, String channelCd) {
        queue(recipient, channelCd, true).add(NO_RESPONSE);
    }

    /** 다음 send를 거절 (일시 오류 TEMPORARY_ERROR, 업체 오류 VENDOR_ERROR 등) */
    public void prepareSendFailure(String recipient, String channelCd, String failureReasonCd) {
        queue(recipient, channelCd, true).add(new VendorFailure("9999", "가짜 접수 거절", failureReasonCd));
    }

    /** 다음 결과 조회를 실패로 (수신 채널 사용 불가 CHANNEL_UNAVAILABLE 등) */
    public void prepareResultFailure(String recipient, String channelCd, String failureReasonCd) {
        queue(recipient, channelCd, false).add(new Result(false, now(), "3015", "가짜 결과 실패", failureReasonCd));
    }

    /** 다음 결과 조회에 아직 결과 없음 */
    public void prepareResultPending(String recipient, String channelCd) {
        queue(recipient, channelCd, false).add(PENDING);
    }

    public void clearPrepared() {
        prepared.clear();
    }

    public List<Request> calls() {
        synchronized (calls) {
            return List.copyOf(calls);
        }
    }

    public String lastCode(String recipient) {
        Map<String, String> v = lastVariables.get(recipient);
        return v == null ? null : v.get("인증번호");
    }

    public String lastPassword(String recipient) {
        Map<String, String> v = lastVariables.get(recipient);
        return v == null ? null : v.get("임시비밀번호");
    }

    private ConcurrentLinkedDeque<Object> queue(String recipient, String channelCd, boolean send) {
        return prepared.computeIfAbsent((send ? "S|" : "R|") + recipient + "|" + channelCd, k -> new ConcurrentLinkedDeque<>());
    }

    private Object take(String recipient, String channelCd, boolean send) {
        ConcurrentLinkedDeque<Object> q = prepared.get((send ? "S|" : "R|") + recipient + "|" + channelCd);
        return q == null ? null : q.poll();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String tail(String s) {
        return s.length() > 4 ? s.substring(s.length() - 4) : s;
    }
}
