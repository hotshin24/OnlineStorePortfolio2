package com.shop.payment.pg;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * 가짜 PG (IM-54 A, 로컬·테스트 전용). shop.payment.pg.client = fake 일 때만 뜨고 모든 PG 코드를 맡는다.
 * 결제 키마다 테스트가 {@link #prepare}로 정한 결과를 돌려주고, 없으면 신한카드(토스 발급사 코드 4V) 일시불 승인을 돌려준다.
 * 결제 키별 호출 수를 센다 (중복 승인 방지 시험, IM-61 A).
 * 조회(IM-78 A)는 테스트가 {@link #prepareInquiry}로 정한 결과를, 없으면 그 결제 키로 승인해 준 결과를, 그것도 없으면 거래 없음을 돌려준다.
 */
@Component
@ConditionalOnProperty(name = "shop.payment.pg.client", havingValue = "fake")
public class FakePgClient implements PgClient {

    /** 승인 요청 하나를 받아 응답하거나 예외를 던지는 결과 */
    public interface Outcome extends Function<Request, PgPayment> {}

    public record Request(String pgCd, String paymentKey, String orderId, long amount) {}

    private final Map<String, Outcome> prepared = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();
    private final Map<String, Outcome> preparedInquiry = new ConcurrentHashMap<>();
    private final Map<String, PgPayment> approved = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> inquiries = new ConcurrentHashMap<>();
    private final Clock clock;

    public FakePgClient(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean supports(String pgCd) {
        return true;
    }

    @Override
    public PgPayment confirm(String pgCd, String paymentKey, String orderId, long amount) {
        calls.computeIfAbsent(paymentKey, k -> new AtomicInteger()).incrementAndGet();
        Request r = new Request(pgCd, paymentKey, orderId, amount);
        Outcome o = prepared.get(paymentKey);
        PgPayment p = o != null ? o.apply(r) : cardApproval(r, OffsetDateTime.now(clock));
        if ("DONE".equals(p.status())) approved.put(paymentKey, p);
        return p;
    }

    @Override
    public PgPayment inquire(String pgCd, String paymentKey, String orderId) {
        String key = paymentKey != null ? paymentKey : orderId;
        inquiries.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
        Outcome o = preparedInquiry.get(key);
        if (o != null) return o.apply(new Request(pgCd, paymentKey, orderId, 0));
        PgPayment p = paymentKey == null ? null : approved.get(paymentKey);
        if (p == null) throw new PgNotFoundException("NOT_FOUND_PAYMENT " + key);
        return p;
    }

    /** 테스트: 이 결제 키(없으면 결제번호)의 조회 결과를 정한다. Request.amount는 0 */
    public void prepareInquiry(String key, Outcome outcome) {
        preparedInquiry.put(key, outcome);
    }

    public int inquiries(String key) {
        AtomicInteger n = inquiries.get(key);
        return n == null ? 0 : n.get();
    }

    /** 테스트: 이 결제 키의 결과를 정한다 */
    public void prepare(String paymentKey, Outcome outcome) {
        prepared.put(paymentKey, outcome);
    }

    public int calls(String paymentKey) {
        AtomicInteger n = calls.get(paymentKey);
        return n == null ? 0 : n.get();
    }

    /** 신한카드 개인 신용 일시불 승인 (즉시 할인 없음) */
    public static PgPayment cardApproval(Request r, OffsetDateTime at) {
        PgPayment.Card card = new PgPayment.Card(r.amount(), "4V", "4V", "43301234****123*", 0, false, null,
                "00012345", false, "신용", "개인", "APP_CARD");
        return new PgPayment("DONE", r.paymentKey(), "txrd_" + r.paymentKey(), "카드", at, r.amount(), r.amount(), null, true,
                card, null, "https://fake-pg.local/receipt/" + r.paymentKey());
    }

    /** 카카오페이 머니 cash + 카드 나머지 승인 */
    public static PgPayment easyPayApproval(Request r, OffsetDateTime at, long cash) {
        PgPayment.Card card = cash >= r.amount() ? null : new PgPayment.Card(r.amount() - cash, "61", "61", "53651234****456*", 0,
                false, null, "00067890", false, "신용", "개인", "EASY_PAY_AUTH");
        return new PgPayment("DONE", r.paymentKey(), "txrd_" + r.paymentKey(), "간편결제", at, r.amount(), r.amount(), null, true,
                card, new PgPayment.EasyPay("카카오페이", cash, 0), "https://fake-pg.local/receipt/" + r.paymentKey());
    }
}
