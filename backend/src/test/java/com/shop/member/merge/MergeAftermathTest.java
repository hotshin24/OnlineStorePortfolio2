package com.shop.member.merge;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.merge.AccountMergeService.Request;
import com.shop.member.service.MemberLockSupport;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.service.CouponOrderService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 병합한 뒤와 병합이 막혔을 때: 되살아난 쿠폰의 주인, 기다리는 신청, 임직원 한도의 상태, 옮긴 예치금의 근거. 끝나면 DB를 버린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class MergeAftermathTest {

    static final long ASKER = 7, APPROVER = 1;
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);
    /** 가짜 서류 */
    // 근거: C34-050 — 정상 증빙 준비는 머리글뿐인 가짜 대신 쪽·본문·교차 참조가 있는 공용 PDF를 쓴다.
    static final byte[] PAPER = com.shop.EvidencePdfTestConfiguration.document();

    @TempDir static Path papers;

    @DynamicPropertySource
    static void evidenceRoot(DynamicPropertyRegistry r) { r.add("shop.member.merge.evidence-root", papers::toString); }

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountMergeService merges;
    @Autowired CouponOrderService coupons;
    @Autowired PromotionMapper promotions;
    @Autowired MemberLockSupport locks;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    /** s = 없어지는 회원, t = 남는 회원 */
    long s, t;

    @BeforeEach
    void members() {
        s = member();
        t = member();
    }

    // ---------------------------------------------------------------- 준비

    private long copy(String table, String where, Map<String, Object> change) { return com.shop.member.RowCopy.copy(jdbc, SEQ, table, where, change); }

    private static Map<String, Object> with(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private long member() {
        long id = copy("MBR_MEMBER", "MEMBER_ID = 1", Map.of());
        copy("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", with("MEMBER_ID", id, "DEFAULT_DELIVERY_ADDRESS_ID", null, "NICKNAME_NM", null));
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }

    private long order(long memberId) {
        long k = SEQ.incrementAndGet();
        StringBuilder no = new StringBuilder("20261201-");
        for (int i = 0; i < 6; i++, k /= 8) no.append((char) ('2' + k % 8));   // 주문번호에는 0과 1을 쓰지 않는다
        long id = copy("ORD_ORDER", "MEMBER_ID IS NOT NULL AND ORDER_STATUS_CD NOT IN ('PAYMENT_PENDING', 'PAYMENT_EXPIRED') ORDER BY ORDER_ID", with("MEMBER_ID", memberId, "ORDER_NO", no.toString()));
        copy("PAY_PAYMENT", "PAYMENT_STATUS_CD = 'APPROVED' AND PAYMENT_PURPOSE_CD = 'ORDER' ORDER BY PAYMENT_ID", with("MEMBER_ID", memberId, "ORDER_ID", id, "PAYMENT_NO", no + "001"));
        return id;
    }

    /** 이 주문에 쓴 쿠폰 */
    private long used(long memberId, long orderId) {
        LocalDateTime now = now();
        return copy("PRM_MEMBER_COUPON", "MEMBER_COUPON_ID = 8802", with("MEMBER_ID", memberId, "DISCOUNT_POLICY_ID", 102L, "COUPON_STATUS_CD", "USED", "STATUS_CHANGED_AT", now,
                "USAGE_START_AT", now.minusDays(10), "EXPIRES_AT", now.plusDays(30), "USED_ORDER_ID", orderId, "USED_AT", now, "ROW_VER", 0L));
    }

    /** 주문 취소처럼 주문 → 회원 순으로 잠그고 쿠폰을 되돌린다. 되살린 장수를 돌려준다 */
    private int restore(long orderId, long couponId) {
        return tx.execute(x -> {
            Long owner = jdbc.queryForObject("SELECT MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", Long.class, orderId);
            locks.lockShared(owner);
            return coupons.restore(orderId, List.of(couponId), "ORDER_CANCELED", now());
        });
    }

    private long ask() {
        return merges.request(new Request(s, t, "after-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", now().minusMinutes(5), now().minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람의 두 계정", "BASIC_CERTIFICATE", PAPER, true), ASKER);
    }

    /** 서류를 열어 본 관리자가 아는 값 */
    private String opened(long id) { return jdbc.queryForObject("SELECT LOWER(HEX(EVIDENCE_FILE_HASH)) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }

    private String approve(long id) { return merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id)).mergeStatusCd; }

    private void merge() { assertThat(approve(ask())).isEqualTo("COMPLETED"); }

    private Map<String, Object> coupon(long id) { return jdbc.queryForMap("SELECT MEMBER_ID, COUPON_STATUS_CD, USED_ORDER_ID, ROW_VER FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", id); }

    /** 사건:이전 상태:다음 상태:이동 전 회원 */
    private List<String> hist(long couponId) {
        return jdbc.queryForList("SELECT CONCAT(COUPON_EVENT_TYPE_CD, ':', BEFORE_STATUS_CD, ':', AFTER_STATUS_CD, ':', COALESCE(BEFORE_MEMBER_ID, 0)) FROM PRM_MEMBER_COUPON_HIST"
                + " WHERE MEMBER_COUPON_ID = ? ORDER BY AFTER_MEMBER_COUPON_ROW_VER", String.class, couponId);
    }

    private static void fails(String reason, ThrowingCallable r) {
        assertThatThrownBy(r).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(ErrorCode.MERGE_NOT_ALLOWED);
            assertThat(e.properties()).containsEntry("reason", reason);
        });
    }

    private static void await(CountDownLatch gate) {
        try {
            assertThat(gate.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- 쿠폰

    @Test
    @DisplayName("쿠폰: 병합한 뒤 주문을 취소하면 되살아난 쿠폰이 남는 회원의 쿠폰함에 들어가고 이력이 남는다. 두 번 불러도 한 번만 되살린다")
    void restoredCouponGoesToSurvivor() {
        long o = order(s), c = used(s, o);
        merge();
        assertThat(coupon(c)).as("쓴 쿠폰은 병합할 때 옮기지 않는다").containsEntry("MEMBER_ID", s);

        assertThat(restore(o, c)).isEqualTo(1);
        assertThat(restore(o, c)).isZero();
        assertThat(coupon(c)).containsEntry("MEMBER_ID", t).containsEntry("COUPON_STATUS_CD", "AVAILABLE").containsEntry("USED_ORDER_ID", null);
        assertThat(((Number) coupon(c).get("ROW_VER")).longValue()).isEqualTo(2);
        assertThat(hist(c)).containsExactly("RESTORED:USED:AVAILABLE:0", "MEMBER_MERGED:AVAILABLE:AVAILABLE:" + s);
        assertThat(promotions.countWallet(t, false, now())).isEqualTo(1);
        assertThat(promotions.countWallet(s, false, now())).isZero();
    }

    @Test
    @DisplayName("쿠폰: 이어서 합친 계정이면 맨 끝의 회원에게 간다")
    void restoredCouponFollowsChain() {
        long first = s, o = order(first), c = used(first, o);
        merge();
        s = t;
        t = member();
        merge();
        assertThat(restore(o, c)).isEqualTo(1);
        assertThat(coupon(c)).containsEntry("MEMBER_ID", t).containsEntry("COUPON_STATUS_CD", "AVAILABLE");
        assertThat(hist(c)).containsExactly("RESTORED:USED:AVAILABLE:0", "MEMBER_MERGED:AVAILABLE:AVAILABLE:" + first);
    }

    @Test
    @DisplayName("쿠폰: 합치지 않은 회원의 쿠폰은 그대로 자기 것이고, 남는 회원이 탈퇴를 마쳤으면 그 회원에게 옮기지 않는다")
    void restoredCouponStays() {
        long own = order(t), mine = used(t, own), o = order(s), c = used(s, o);
        assertThat(restore(own, mine)).isEqualTo(1);
        assertThat(coupon(mine)).containsEntry("MEMBER_ID", t);
        assertThat(hist(mine)).containsExactly("RESTORED:USED:AVAILABLE:0");

        merge();
        long gone = copy("MBR_MEMBER", "MEMBER_STATUS_CD = 'WITHDRAWN'", Map.of());
        jdbc.update("UPDATE MBR_ACCOUNT_MERGE_HIST SET TARGET_MEMBER_ID = ? WHERE SOURCE_MEMBER_ID = ?", gone, s);
        restore(o, c);
        assertThat(coupon(c)).containsEntry("MEMBER_ID", s);
        assertThat(hist(c)).noneMatch(h -> h.startsWith("MEMBER_MERGED"));
    }

    @Test
    @DisplayName("동시성: 병합이 도는 사이에 취소가 들어오면 병합이 끝나기를 기다렸다가 남는 회원에게 돌려준다")
    void cancelDuringMerge() throws Exception {
        long o = order(s), c = used(s, o), id = ask();
        String seen = merges.preview(id).fingerprint(), hash = opened(id);
        CountDownLatch held = new CountDownLatch(1), letGo = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            // 남는 회원을 잡고 있으면 병합은 주문을 잠근 채 여기서 기다린다
            Future<?> holder = pool.submit(() -> tx.executeWithoutResult(x -> {
                jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", Long.class, t);
                held.countDown();
                await(letGo);
            }));
            await(held);
            Future<String> merging = pool.submit(() -> merges.approve(id, APPROVER, seen, hash).mergeStatusCd);
            Thread.sleep(1000);
            Future<Integer> canceling = pool.submit(() -> restore(o, c));
            Thread.sleep(500);
            assertThat(canceling.isDone()).as("취소는 병합이 잡은 주문을 기다린다").isFalse();
            letGo.countDown();
            holder.get(30, TimeUnit.SECONDS);
            assertThat(merging.get(30, TimeUnit.SECONDS)).isEqualTo("COMPLETED");
            assertThat(canceling.get(30, TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertThat(coupon(c)).containsEntry("MEMBER_ID", t).containsEntry("COUPON_STATUS_CD", "AVAILABLE");
    }

    @Test
    @DisplayName("동시성: 취소가 먼저 쿠폰을 되살리면 병합은 미리 본 것과 달라 물러나고, 다시 승인하면 그 쿠폰도 한 번만 옮긴다")
    void mergeDuringCancel() throws Exception {
        long o = order(s), c = used(s, o), id = ask();
        String seen = merges.preview(id).fingerprint(), hash = opened(id);
        CountDownLatch restored = new CountDownLatch(1), finish = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> canceling = pool.submit(() -> tx.executeWithoutResult(x -> {
                restore(o, c);
                restored.countDown();
                await(finish);
            }));
            await(restored);
            Future<ErrorCode> merging = pool.submit(() -> {
                try {
                    merges.approve(id, APPROVER, seen, hash);
                    return null;
                } catch (BusinessException e) {
                    return e.code();
                }
            });
            Thread.sleep(500);
            finish.countDown();
            canceling.get(30, TimeUnit.SECONDS);
            assertThat(merging.get(30, TimeUnit.SECONDS)).isEqualTo(ErrorCode.MERGE_PREVIEW_CHANGED);
        }
        assertThat(coupon(c)).containsEntry("MEMBER_ID", s);
        assertThat(approve(id)).isEqualTo("COMPLETED");
        assertThat(coupon(c)).containsEntry("MEMBER_ID", t);
        assertThat(hist(c)).containsExactly("RESTORED:USED:AVAILABLE:0", "MEMBER_MERGED:AVAILABLE:AVAILABLE:" + s);
    }

    // ---------------------------------------------------------------- 막힌 신청

    @Test
    @DisplayName("보류: 결제가 끝나지 않았으면 두 번 승인해도 신청과 서류가 그대로이고, 끝난 뒤 같은 신청을 승인하면 합쳐진다")
    void waitingRequestResumes() {
        long o = order(s), id = ask();
        Map<String, Object> paid = jdbc.queryForMap("SELECT ORDER_STATUS_CD, PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", o);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = 'PAYMENT_PENDING', PAYMENT_COMPLETED_AT = NULL WHERE ORDER_ID = ?", o);
        for (int i = 0; i < 2; i++) {
            fails("PAYMENT_IN_PROGRESS", () -> approve(id));
            Map<String, Object> h = jdbc.queryForMap("SELECT MERGE_STATUS_CD, FAILURE_REASON_CD, EVIDENCE_FILE_URL FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", id);
            assertThat(h).containsEntry("MERGE_STATUS_CD", "REQUESTED").containsEntry("FAILURE_REASON_CD", null);
            assertThat(papers.resolve((String) h.get("EVIDENCE_FILE_URL"))).exists();
        }
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = ?, PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = ?", paid.get("ORDER_STATUS_CD"), paid.get("PAYMENT_COMPLETED_AT"), o);
        assertThat(approve(id)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o)).isEqualTo(t);
    }

    @Test
    @DisplayName("신청: 전체 정지된 계정이면 까닭과 함께 409이고 아무것도 남지 않는다")
    void suspendedAtRequest() {
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", s);
        fails("ACCOUNT_SUSPENDED", this::ask);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_ACCOUNT_MERGE_HIST WHERE SOURCE_MEMBER_ID = ?", Integer.class, s)).isZero();
    }

    // ---------------------------------------------------------------- 임직원 한도, 예치금

    private void limit(long memberId, int year, String status, long usedAmt) {
        jdbc.update("INSERT INTO MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT (MEMBER_ID, DISCOUNT_YEAR_VAL, LIMIT_STATUS_CD, STATUS_CHANGED_AT, BASE_DISCOUNT_LIMIT_AMT, ANNUAL_DISCOUNT_LIMIT_AMT, USED_DISCOUNT_AMT,"
                + " LIMIT_GRANTED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, NOW(6), 2000000, 2000000, ?, NOW(6), 'SYSTEM', 'test')", memberId, year, status, usedAmt);
    }

    private Map<String, Object> limitOf(long memberId, int year) {
        return jdbc.queryForMap("SELECT LIMIT_STATUS_CD, USED_DISCOUNT_AMT, MERGED_USED_DISCOUNT_AMT FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ? AND DISCOUNT_YEAR_VAL = ?", memberId, year);
    }

    @Test
    @DisplayName("임직원 한도: 자격이 이어지면 올해의 끝난 행을 다시 열고 쓴 금액은 그대로 더한다. 지난해 행과 임직원이 아닌 회원의 행은 열지 않는다")
    void limitReopens() {
        int year = LocalDate.now(clock).getYear();
        limit(t, year, "ELIGIBILITY_ENDED", 300_000);
        limit(t, year - 1, "ELIGIBILITY_ENDED", 50_000);
        limit(s, year, "AVAILABLE", 100_000);
        byte[] hash = new byte[32];
        ThreadLocalRandom.current().nextBytes(hash);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = 'Y', EMPLOYEE_VERIFIED_AT = NOW(6), EMPLOYEE_REVERIFICATION_DUE_DT = ?, EMPLOYEE_COMPANY_EMAIL_HASH = ? WHERE MEMBER_ID = ?",
                LocalDate.now(clock).plusMonths(6), hash, s);
        merge();
        assertThat(limitOf(t, year)).containsEntry("LIMIT_STATUS_CD", "AVAILABLE").containsEntry("USED_DISCOUNT_AMT", new BigDecimal(300_000)).containsEntry("MERGED_USED_DISCOUNT_AMT", new BigDecimal(100_000));
        assertThat(limitOf(t, year - 1)).containsEntry("LIMIT_STATUS_CD", "ELIGIBILITY_ENDED");

        members();
        limit(t, year, "ELIGIBILITY_ENDED", 300_000);
        merge();
        assertThat(limitOf(t, year)).containsEntry("LIMIT_STATUS_CD", "ELIGIBILITY_ENDED");
    }

    @Test
    @DisplayName("예치금: 옮긴 입금 행이 원래 원장을 가리켜 매일 검증이 종류가 바뀌지 않았는지 본다")
    void movedDepositKeepsOrigin() {
        long lot = copy("PAY_DEPOSIT_LEDGER", "DEPOSIT_LEDGER_ID = 1", with("MEMBER_ID", s));
        merge();
        assertThat(jdbc.queryForObject("SELECT ORIGINAL_DEPOSIT_LEDGER_ID FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ? AND DEPOSIT_TRANSACTION_TYPE_CD = 'MOVE_IN'", Long.class, t)).isEqualTo(lot);
    }
}
