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
 * 취소(IM-90 A)는 테스트가 {@link #prepareCancel}로 정한 결과를, 없으면 DONE을 돌려주고 취소번호별 호출 수를 센다. 취소 조회는
 * {@link #prepareCancelInquiry}로 정한 결과를, 없으면 그 번호로 DONE이 된 취소를, 그것도 없으면 거래 없음을 돌려준다.
 * 조회(IM-78 A)는 테스트가 {@link #prepareInquiry}로 정한 결과를, 없으면 그 결제 키로 승인해 준 결과를, 그것도 없으면 거래 없음을 돌려준다.
 */
@Component
@ConditionalOnProperty(name = "shop.payment.pg.client", havingValue = "fake")
public class FakePgClient implements PgClient {
    @Override public String environmentCode() { return "FAKE"; }

    /** 승인 요청 하나를 받아 응답하거나 예외를 던지는 결과 */
    public interface Outcome extends Function<Request, PgPayment> {}

    public record Request(String pgCd, String paymentKey, String orderId, long amount) {}

    private final Map<String, Outcome> prepared = new ConcurrentHashMap<>();
    private final Map<String, java.util.function.Supplier<String>> cards = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();
    private final Map<String, Outcome> preparedInquiry = new ConcurrentHashMap<>();
    private final Map<String, PgPayment> approved = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> inquiries = new ConcurrentHashMap<>();
    private final Map<String, CancelOutcome> preparedCancel = new ConcurrentHashMap<>();
    private final Map<String, CancelOutcome> preparedCancelInquiry = new ConcurrentHashMap<>();
    private final Map<String, PgCancel> doneCancels = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> cancelCalls = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> cancelInquiries = new ConcurrentHashMap<>();
    private final Clock clock;

    /** 취소 요청 하나를 받아 응답하거나 예외를 던지는 결과 */
    public interface CancelOutcome extends Function<CancelRequest, PgCancel> {}

    public record CancelRequest(String pgCd, String paymentKey, String cancelNo, long amount, long taxFreeAmount, String reason, int call) {}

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

    /** 정하지 않은 결제 키는 키마다 다른 카드로 본다 */
    @Override
    public String cardIdentifier(String pgCd, String paymentKey, String orderId) {
        java.util.function.Supplier<String> s = cards.get(paymentKey);
        return s != null ? s.get() : "fakecard_" + Integer.toHexString(paymentKey.hashCode());
    }

    private final Map<String, String> issuers = new ConcurrentHashMap<>();

    @Override
    public String cardIssuer(String pgCd, String paymentKey, String orderId) { return issuers.get(paymentKey); }

    /** 테스트: 승인 전에 알려 줄 카드사 코드. 정하지 않으면 PG가 알려 주지 않는 것으로 본다 */
    public void prepareIssuer(String paymentKey, String issuerCode) { issuers.put(paymentKey, issuerCode); }

    /** 테스트: 이 결제 키로 인증한 카드를 정한다 (null = PG가 값을 주지 않음, 예외를 던지면 조회 실패) */
    public void prepareCard(String paymentKey, java.util.function.Supplier<String> card) {
        cards.put(paymentKey, card);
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

    @Override
    public PgCancel cancel(String pgCd, String paymentKey, String cancelNo, long amount, long taxFreeAmount, String reason) {
        int n = cancelCalls.computeIfAbsent(cancelNo, k -> new AtomicInteger()).incrementAndGet();
        CancelRequest r = new CancelRequest(pgCd, paymentKey, cancelNo, amount, taxFreeAmount, reason, n);
        CancelOutcome o = preparedCancel.get(cancelNo);
        PgCancel c = o != null ? o.apply(r) : doneCancel(r, OffsetDateTime.now(clock));
        if (c.done()) doneCancels.put(cancelNo, c);
        return c;
    }

    @Override
    public PgCancel inquireCancel(String pgCd, String paymentKey, String cancelNo) {
        int n = cancelInquiries.computeIfAbsent(cancelNo, k -> new AtomicInteger()).incrementAndGet();
        CancelOutcome o = preparedCancelInquiry.get(cancelNo);
        if (o != null) return o.apply(new CancelRequest(pgCd, paymentKey, cancelNo, 0, 0, null, n));
        PgCancel c = doneCancels.get(cancelNo);
        if (c == null) throw new PgNotFoundException("NOT_FOUND_CANCEL " + cancelNo);
        return c;
    }

    /** 테스트: 이 취소번호의 취소 결과를 정한다. CancelRequest.call = 이 번호로 몇 번째 호출인지 (1부터) */
    public void prepareCancel(String cancelNo, CancelOutcome outcome) {
        preparedCancel.put(cancelNo, outcome);
    }

    /** 테스트: 이 취소번호의 조회 결과를 정한다 */
    public void prepareCancelInquiry(String cancelNo, CancelOutcome outcome) {
        preparedCancelInquiry.put(cancelNo, outcome);
    }

    public int cancelCalls(String cancelNo) {
        AtomicInteger n = cancelCalls.get(cancelNo);
        return n == null ? 0 : n.get();
    }

    public int cancelInquiries(String cancelNo) {
        AtomicInteger n = cancelInquiries.get(cancelNo);
        return n == null ? 0 : n.get();
    }

    /** 즉시 할인 없는 취소 완료 */
    public static PgCancel doneCancel(CancelRequest r, OffsetDateTime at) {
        return new PgCancel("DONE", "txcl_" + r.cancelNo(), r.amount(), at, 0, 0, 0, null, "https://fake-pg.local/cancel/" + r.cancelNo());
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
                card, null, "https://fake-pg.local/receipt/" + r.paymentKey(), r.orderId());
    }

    /** 카카오페이 머니 cash + 카드 나머지 승인 */
    public static PgPayment easyPayApproval(Request r, OffsetDateTime at, long cash) {
        PgPayment.Card card = cash >= r.amount() ? null : new PgPayment.Card(r.amount() - cash, "61", "61", "53651234****456*", 0,
                false, null, "00067890", false, "신용", "개인", "EASY_PAY");
        return new PgPayment("DONE", r.paymentKey(), "txrd_" + r.paymentKey(), "간편결제", at, r.amount(), r.amount(), null, true,
                card, new PgPayment.EasyPay("카카오페이", cash, 0), "https://fake-pg.local/receipt/" + r.paymentKey(), r.orderId());
    }
}
