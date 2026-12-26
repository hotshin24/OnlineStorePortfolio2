package com.shop.review;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.SalesChannel;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.point.PointLedgerService;
import com.shop.product.media.MediaStorage;
import com.shop.review.service.*;
import com.shop.review.service.ReviewAdminQueryService.Search;
import com.shop.review.service.ReviewQueryService.*;
import com.shop.review.service.ReviewWriteService.Input;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 상품평 서버의 흐름을 실제 MySQL로 본다. 23번의 기대값과는 따로 만든 것이다.
 * 테스트 데이터의 주문 1(회원 1, 배송 완료)을 본떠 회원 10명과 배송 완료된 주문 상품을 만들고, 끝나면 만든 행만 지운다.
 */
@SpringBootTest
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ReviewRewardIndependentTest.Clocks.class})
class ReviewRewardIndependentTest {

    static final long BASE = 9_100_000;
    static final long HIDER = 3, APPROVER = 9, ROOT = 1;
    static final LocalDateTime DELIVERED = LocalDateTime.of(2026, 12, 1, 10, 0), NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String GOOD = "색이 사진과 같고 어깨가 편해요";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(ZoneId.of("Asia/Seoul")).toInstant()); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    /** 합쳐진 계정: 옛 회원 → 남은 회원. 병합 서버가 아직 없어 이 표로 대신한다 */
    static final Map<Long, Long> MERGED = new ConcurrentHashMap<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary com.shop.payment.point.MemberMergeView mergedMembers() {
            return new com.shop.payment.point.MemberMergeView() {
                @Override public Collection<Long> absorbedBy(long m) { return MERGED.entrySet().stream().filter(e -> e.getValue() == m).map(Map.Entry::getKey).toList(); }
                @Override public long survivorOf(long m) { return MERGED.getOrDefault(m, m); }
            };
        }
        @Bean @Primary MovableClock reviewClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired ReviewSubmitService submits;
    @Autowired ReviewWriteService writes;
    @Autowired ReviewReportService reports;
    @Autowired ReviewObjectionService objections;
    @Autowired ReviewAdminService admin;
    @Autowired ReviewAdminQueryService adminQueries;
    @Autowired ReviewQueryService queries;
    @Autowired ReviewPhotoQueryService photos;
    @Autowired MediaStorage storage;

    @Autowired ReviewHelpfulService helpful;
    @Autowired ReviewReplyService replies;
    @Autowired ReviewBodyInfoService bodies;
    @Autowired com.shop.member.service.ConsentService consents;
    @Autowired ReviewLinkService links;
    @Autowired ReviewRetentionService retention;
    @Autowired ReviewMonitorService monitor;
    @Autowired com.shop.payment.point.PointLedgerService points;
    @Autowired com.shop.promotion.service.DiscountBudgetService budgets;
    @Autowired com.shop.order.service.PurchaseConfirmService confirms;
    @Autowired com.shop.review.mapper.ReviewJobMapper jobMapper;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired com.shop.batch.BatchRunner batches;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    @Autowired MockMvc mvc;
    @Autowired com.shop.common.security.JwtProperties jwtProps;
    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    String styleNo;

    private void inTx(Runnable r) {
        new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(s -> r.run());
    }

    private int helpfulCnt(long reviewId) {
        return jdbc.queryForObject("SELECT HELPFUL_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", Integer.class, reviewId);
    }

    private void applyHelpful() {
        assertThat(helpful.apply().batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    /** 매일 검증의 모든 규칙. 시험이 만든 상품평에서 찾은 것만 "규칙:번호"로 */
    private List<String> violations(LocalDateTime at) {
        Set<String> mine = new HashSet<>(jdbc.queryForList("SELECT CAST(REVIEW_ID AS CHAR) FROM PRM_REVIEW WHERE ORDER_ITEM_ID > ? UNION SELECT CAST(REVIEW_MODERATION_ID AS CHAR)"
                + " FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID IN (SELECT REVIEW_ID FROM PRM_REVIEW WHERE ORDER_ITEM_ID > ?)", String.class, BASE, BASE));
        List<String> out = new ArrayList<>();
        for (String rule : ReviewMonitorService.RULES) {
            assertThat(jobMapper.countCheck(rule, at, at.minusYears(1), 3)).isGreaterThanOrEqualTo(0);
            jobMapper.check(rule, at, at.minusYears(1), 3, 1000).stream().filter(mine::contains).forEach(id -> out.add(rule + ":" + id));
        }
        return out;
    }










    private void byAdmin(long adminUserId, Runnable r) {
        com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(adminUserId), () -> { r.run(); return 0; });
    }

    private List<Long> replyReports(long id) {
        return jdbc.queryForList("SELECT REVIEW_REPORT_ID FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND REPORT_TARGET_CD = 'SELLER_REPLY' AND REPORT_RESULT_CD = 'PENDING' ORDER BY 1", Long.class, id);
    }

    private void reportReply(int member, long id) {
        reports.report(BASE + member, id, "SELLER_REPLY", null, "ABUSIVE", null, SalesChannel.PC);
    }

    private boolean allowed(long id, long adminUserId, String action) {
        return list(adminQueries.detail(id, adminUserId, List.of("PRM_REVIEW:READ", "PRM_REVIEW:WRITE")).body(), "actions").stream()
                .filter(x -> action.equals(x.get("action"))).allMatch(x -> Boolean.TRUE.equals(x.get("allowed")));
    }


    private Object replyText(long id) {
        return queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 10).items().stream().filter(x -> x.reviewId() == id).findFirst().orElseThrow().sellerReply();
    }



    // ---------------------------------------------------------------- 적립 (PM-408 A). 테스트 데이터에는 포토 2,000원 정책(107)만 있어 작성 500원을 더한다

    // ---------------------------------------------------------------- 23번 독립 시험

    private long takenFromLedger(long id) {
        return jdbc.queryForObject("SELECT COALESCE(-SUM(l.POINT_AMT), 0) FROM PAY_POINT_LEDGER l JOIN PRM_REVIEW_REWARD w ON w.POINT_LEDGER_ID = l.ORIGINAL_POINT_LEDGER_ID WHERE w.REVIEW_ID = ? AND l.POINT_TRANSACTION_TYPE_CD = 'ACCRUAL_CLAWBACK'", Long.class, id);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] 기한이 지난 적립: 소멸 작업이 이미 돌았음 {0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @DisplayName("[23] 쓰지 않아 기한이 지난 상품평 적립은 이미 사라졌다. 그 뒤에 상품평을 지워도 회원이 따로 받은 적립금에서 빼지 않는다")
    void expiredRewardNotTakenAgain(boolean expired) {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = write(a);
        LocalDateTime later = LocalDateTime.of(2028, 1, 10, 12, 0);
        inTx(() -> points.grant(new PointLedgerService.Accrual(a.memberId, "ACCRUAL:S23:OTHER", "OTHER", "EVENT", 1000, "다른 적립", null, a.orderItemId, null, BASE + 501), LocalDate.of(2028, 12, 31)));
        assertThat(points.balance(a.memberId)).isEqualTo(1500);
        clock.set(later);
        if (expired) inTx(() -> points.expire(a.memberId));
        assertThat(points.balance(a.memberId)).as("상품평 적립 500원은 기한이 지남").isEqualTo(1000);
        submits.delete(a.memberId, id);
        System.out.println("[23] 기한 지난 적립 뒤 지우기 (소멸 작업 " + expired + "): 1000 → " + points.balance(a.memberId) + " " + rewardsOf(id));
        assertThat(points.balance(a.memberId)).as("PYC-256 B").isEqualTo(1000);
        books(a.memberId);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] 일부는 쓰고 일부는 소멸: {0}원 사용, 사진만 뺌 {1} → 다른 적립금에서 {2}원 거둠")
    @org.junit.jupiter.params.provider.CsvSource({"200,false,200", "500,false,500", "0,false,0", "2000,false,2000", "500,true,0", "1700,true,1200", "0,true,0"})
    @DisplayName("[23] 포토 적립 2,000원의 일부를 쓰고 나머지가 소멸한 뒤 글을 지우거나 사진만 뺀다. 거두는 것은 실제로 쓴 금액에서 남겨도 되는 금액(지우면 0원, 사진만 빼면 500원)을 뺀 만큼이다")
    void partlyUsedPartlyExpired(long used, boolean photoOnly, long taken) {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, input(5, GOOD), List.of(photo(200, 200)));
        if (used > 0) inTx(() -> { points.reserveUse(a.memberId, a.orderItemId, used); points.confirmUse(a.orderItemId); });
        inTx(() -> points.grant(new PointLedgerService.Accrual(a.memberId, "ACCRUAL:S23:OTHER", "OTHER", "EVENT", 3000, "다른 적립", null, a.orderItemId, null, BASE + 501), LocalDate.of(2028, 12, 31)));
        clock.set(LocalDateTime.of(2028, 1, 10, 12, 0));
        inTx(() -> points.expire(a.memberId));
        assertThat(points.balance(a.memberId)).isEqualTo(3000);
        if (photoOnly) {
            // 90일이 지나 고객은 고치지 못한다. 관리자가 사진을 지우기로 확정한 것과 같은 셈을 본다
            long ledger = jdbc.queryForObject("SELECT POINT_LEDGER_ID FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", Long.class, id);
            var c = new java.util.concurrent.atomic.AtomicReference<PointLedgerService.Clawback>();
            inTx(() -> c.set(points.clawbackTo(ledger, "REVIEW:PHOTO_REMOVED", 1500, 0, null, null)));
            System.out.println("[23] 일부만 거둠, 쓴 것 " + used + ": " + c.get());
        } else submits.delete(a.memberId, id);
        long took = 3000 - points.balance(a.memberId);
        System.out.println("[23] PYC-256 B: 쓴 것 " + used + (photoOnly ? " 사진만" : " 글 삭제") + " → 거둔 것 " + took + ", 기대 " + taken);
        assertThat(took).isEqualTo(taken);
        books(a.memberId);
    }

    /** 원장의 합 = 적립 건마다 남은 금액의 합이고, 남은 금액은 음수가 없다 */
    private void books(long memberId) {
        Map<String, Object> m = jdbc.queryForMap("SELECT COALESCE(SUM(IF(POINT_LEDGER_STATUS_CD = 'CANCELED', 0, POINT_AMT)), 0) AS S, COALESCE(SUM(REMAINING_AMT), 0) AS R, COALESCE(MIN(REMAINING_AMT), 0) AS L FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ?", memberId);
        assertThat(((Number) m.get("S")).longValue()).as("원장 합계 = 남은 금액 " + m).isEqualTo(((Number) m.get("R")).longValue());
        assertThat(((Number) m.get("L")).longValue()).isGreaterThanOrEqualTo(0);
    }

    private void other(Item a, long amt) {
        inTx(() -> points.grant(new PointLedgerService.Accrual(a.memberId, "ACCRUAL:S23:OTHER:" + a.memberId, "OTHER", "EVENT", amt, "다른 적립", null, a.orderItemId, null, BASE + 501), LocalDate.of(2028, 12, 31)));
    }

    private void use(Item a, long amt) { inTx(() -> { points.reserveUse(a.memberId, a.orderItemId, amt); points.confirmUse(a.orderItemId); }); }

    @Test
    @DisplayName("[23] PYC-256 B 일부 회수 뒤 또 회수: 2,000원에서 200원을 쓰고, 사진을 빼 1,500원을 거두고, 남은 300원이 사라진 뒤 글을 지우면 200원만 다른 적립금에서 거둔다. 다시 지워도 그대로다")
    void partialThenExpiredThenDeleted() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, input(5, GOOD), List.of(photo(200, 200)));
        use(a, 200);
        editPhotos(a, id, List.of());
        assertThat(points.balance(a.memberId)).as("2,000 − 200 − 1,500").isEqualTo(300);
        other(a, 3000);
        clock.set(LocalDateTime.of(2028, 1, 10, 12, 0));
        inTx(() -> points.expire(a.memberId));
        assertThat(points.balance(a.memberId)).isEqualTo(3000);
        for (int i = 0; i < 2; i++) {
            submits.delete(a.memberId, id);
            System.out.println("[23] PYC-256 B 일부 회수 뒤 지우기 " + (i + 1) + ": 3000 → " + points.balance(a.memberId) + " " + rewardsOf(id));
            assertThat(points.balance(a.memberId)).isEqualTo(2800);
        }
        books(a.memberId);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] PYC-256 B 다시 준 적립: 다시 준 것도 사라짐 {0} → 다른 적립금 {1}원")
    @org.junit.jupiter.params.provider.CsvSource({"false,3000,3000", "true,3000,3000"})
    @DisplayName("[23] 주문에 잡아 둔 사이 기한이 지나, 풀리면서 새 기한으로 다시 준 적립. 원장에는 원래 건이 소멸로 적히지만 돈은 살아 있다. 살아 있으면 지울 때 그 500원을 거두고, 그것마저 사라졌으면 거두지 않는다")
    void reissuedReward(boolean gone, long before, long after) {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = write(a);
        inTx(() -> points.reserveUse(a.memberId, a.orderItemId, 500));
        other(a, before);
        clock.set(LocalDateTime.of(2028, 1, 10, 12, 0));
        inTx(() -> points.releaseUse(a.orderItemId));
        assertThat(points.balance(a.memberId)).as("다시 준 500원이 살아 있음").isEqualTo(before + 500);
        if (gone) {
            clock.set(LocalDateTime.of(2028, 7, 10, 12, 0));
            inTx(() -> points.expire(a.memberId));
            assertThat(points.balance(a.memberId)).isEqualTo(before);
        }
        submits.delete(a.memberId, id);
        System.out.println("[23] PYC-256 B 다시 준 적립, 사라짐 " + gone + " → " + points.balance(a.memberId) + " " + rewardsOf(id));
        assertThat(points.balance(a.memberId)).isEqualTo(after);
        books(a.memberId);
    }

    private long rewardLedger(long reviewId) { return jdbc.queryForObject("SELECT POINT_LEDGER_ID FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", Long.class, reviewId); }

    private PointLedgerService.Clawback take(long ledger, String cause, long due) {
        var c = new AtomicReference<PointLedgerService.Clawback>();
        inTx(() -> c.set(points.clawbackTo(ledger, cause, due, 0, null, null)));
        return c.get();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] PYC-256 B 계정을 합쳐 옮긴 적립: 옮긴 뒤 사라짐 {0} → 지우면 {1}원 거둠")
    @org.junit.jupiter.params.provider.CsvSource({"false,500", "true,200"})
    @DisplayName("[23] 500원을 받아 200원을 쓴 뒤 다른 계정으로 합쳤다. 남은 300원이 살아 있으면 500원을, 새 계정에서 사라졌으면 쓴 200원만 새 계정에서 거둔다")
    void movedReward(boolean gone, long taken) {
        Item a = buy(1), b = buy(2);
        writtenPolicy(500, null);
        long id = write(a);
        use(a, 200);
        other(b, 1000);
        long ledger = rewardLedger(id);
        try {
            inTx(() -> points.move(a.memberId, b.memberId));
            MERGED.put(a.memberId, b.memberId);
            assertThat(points.balance(b.memberId)).isEqualTo(1300);
            if (gone) {
                clock.set(LocalDateTime.of(2028, 1, 10, 12, 0));
                inTx(() -> points.expire(b.memberId));
                assertThat(points.balance(b.memberId)).isEqualTo(1000);
            }
            long before = points.balance(b.memberId);
            take(ledger, "S23:MOVED", 500);
            System.out.println("[23] PYC-256 B 옮긴 적립, 사라짐 " + gone + ": " + before + " → " + points.balance(b.memberId));
            assertThat(before - points.balance(b.memberId)).isEqualTo(taken);
            assertThat(points.balance(a.memberId)).isZero();
            books(b.memberId);
        } finally { MERGED.clear(); }
    }

    @Test
    @DisplayName("[23] PYC-256 B 합계 기준: 100 → 100 → 250 → 200 → 500 → 900으로 물어도 늘어난 만큼만 거두고 500원을 넘지 않는다")
    void totalsOnlyGrow() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long ledger = rewardLedger(write(a));
        other(a, 1000);
        long[] due = {100, 100, 250, 200, 500, 900}, left = {1400, 1400, 1250, 1250, 1000, 1000};
        for (int i = 0; i < due.length; i++) {
            take(ledger, "S23:TOTAL:" + i, due[i]);
            assertThat(points.balance(a.memberId)).as(i + "번째, 합계 " + due[i]).isEqualTo(left[i]);
        }
        books(a.memberId);
    }

    @Test
    @DisplayName("[23] PYC-256 B 같은 요청 키는 처음 결과를 돌려준다: 처음에 잔액이 없어 0원을 거두었으면, 나중에 적립금이 생긴 뒤 같은 요청이 다시 와도 더 거두지 않는다")
    void sameCauseAfterNothingTaken() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long ledger = rewardLedger(write(a));
        use(a, 500);
        var first = take(ledger, "S23:SAME", 500);
        assertThat(first.takenAmt()).isZero();
        assertThat(first.shortageAmt()).isEqualTo(500);
        other(a, 1000);
        var again = take(ledger, "S23:SAME", 500);
        System.out.println("[23] PYC-256 B 처음 0원 뒤 같은 요청: " + again + ", 잔액 " + points.balance(a.memberId));
        assertThat(points.balance(a.memberId)).isEqualTo(1000);
    }

    @Test
    @DisplayName("[23] PYC-256 B 거두는 중에 서버가 죽은 것처럼 DB 연결을 끊는다: 아무것도 남지 않고, 같은 요청을 다시 하면 한 번만 거둔다")
    void connectionKilled() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long ledger = rewardLedger(write(a));
        use(a, 200);
        other(a, 1000);
        assertThatThrownBy(() -> inTx(() -> {
            points.clawbackTo(ledger, "S23:KILL", 500, 0, null, null);
            long con = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
            try (ExecutorService other = Executors.newSingleThreadExecutor()) { other.submit(() -> jdbc.execute("KILL " + con)).get(); } catch (Exception e) { throw new IllegalStateException(e); }
        })).isNotNull();
        assertThat(points.balance(a.memberId)).as("끊긴 것은 없던 일").isEqualTo(1300);
        books(a.memberId);
        for (int i = 0; i < 2; i++) assertThat(take(ledger, "S23:KILL", 500).takenAmt()).isEqualTo(500);
        assertThat(points.balance(a.memberId)).isEqualTo(800);
        books(a.memberId);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] PYC-256 B 쓰기 {0}원과 지우기가 동시에")
    @org.junit.jupiter.params.provider.ValueSource(longs = {300, 700, 1200})
    void useWhileDeleting(long amt) throws Exception {
        writtenPolicy(500, null);
        Map<String, Integer> seen = new TreeMap<>();
        for (int n = 1; n <= 9; n++) {
            Item a = buy(n);
            long id = write(a);
            other(a, 1000);
            List<Object> r = together(List.of(() -> { use(a, amt); return "씀"; }, () -> { submits.delete(a.memberId, id); return "지움"; }, () -> { submits.delete(a.memberId, id); return "지움"; }));
            assertThat(r).as("거절은 업무 거절뿐").allMatch(o -> o instanceof String || o instanceof BusinessException);
            assertThat(r).contains("지움");
            boolean used = r.contains("씀");
            assertThat(used || amt == 1200).as("1,000원으로 치를 수 있는 금액은 늘 쓸 수 있다 " + r).isTrue();
            long left = points.balance(a.memberId);
            assertThat(left).as(r.toString()).isEqualTo(Math.max(0, 1500 - (used ? amt : 0) - 500));
            books(a.memberId);
            submits.delete(a.memberId, id);
            assertThat(points.balance(a.memberId)).isEqualTo(left);
            seen.merge((used ? "씀" : "못 씀") + " → " + left, 1, Integer::sum);
        }
        System.out.println("[23] PYC-256 B 쓰기와 지우기 " + amt + ": " + seen);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] PYC-256 B 소멸 작업과 지우기가 동시에, 미리 쓴 것 {0}원")
    @org.junit.jupiter.params.provider.ValueSource(longs = {0, 200, 500})
    void expireWhileDeleting(long used) throws Exception {
        writtenPolicy(500, null);
        Item[] all = new Item[10];
        long[] ids = new long[10];
        for (int n = 1; n <= 9; n++) {
            all[n] = buy(n);
            ids[n] = write(all[n]);
            if (used > 0) use(all[n], used);
            other(all[n], 1000);
        }
        clock.set(LocalDateTime.of(2028, 1, 10, 12, 0));
        for (int n = 1; n <= 9; n++) {
            Item a = all[n];
            long id = ids[n];
            List<Object> r = together(List.of(() -> { inTx(() -> points.expire(a.memberId)); return "소멸"; }, () -> { submits.delete(a.memberId, id); return "지움"; }, () -> { inTx(() -> points.expire(a.memberId)); return "소멸"; }));
            assertThat(r).containsExactly("소멸", "지움", "소멸");
            inTx(() -> points.expire(a.memberId));
            submits.delete(a.memberId, id);
            assertThat(points.balance(a.memberId)).as("어느 차례든 실제로 쓴 " + used + "원만 거둠").isEqualTo(1000 - used);
            books(a.memberId);
        }
        System.out.println("[23] PYC-256 B 소멸과 지우기, 쓴 것 " + used + ": 9번 모두 " + (1000 - used));
    }

    @Test
    @DisplayName("[23] 구매 확정, 반품, 사진 더하기와 빼기, 숨김과 풀기, 지우기를 아무 차례로나 되풀이한다. 남은 적립이 따로 셈한 값과 늘 같고 한 번도 더 주지 않는다")
    void anyOrder() {
        for (int seed = 0; seed < 40; seed++) {
            java.util.Random rnd = new java.util.Random(seed);
            rows();
            writtenPolicy(500, 1_000_000L);
            Item a = buy(1);
            boolean confirmed = rnd.nextBoolean(), withPhoto = rnd.nextBoolean(), everPhoto = withPhoto, photo = withPhoto, returned = false, deleted = false, hidden = false;
            if (!confirmed) waitForConfirm(a);
            long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, input(5, GOOD), withPhoto ? List.of(photo(200, 200)) : List.of());
            long want = withPhoto ? 2000 : 500;
            StringBuilder did = new StringBuilder("차례 " + seed + (confirmed ? " 확정" : " 미확정") + (withPhoto ? " 사진" : ""));
            for (int step = 0; step < 9; step++) {
                String op = List.of("확정", "사진+", "사진-", "반품", "숨김", "풀기", "지움", "다시알림", "다시알림").get(rnd.nextInt(9));
                try {
                    switch (op) {
                        case "확정" -> { if (confirmed || returned) continue; confirms.confirmByCustomer(a.memberId, a.orderNo, a.orderItemNo); confirmed = true; }
                        case "사진+" -> { if (deleted || returned || hidden || photo) continue; editPhotos(a, id, List.of(), photo(200, 200)); photo = true; if (!everPhoto) { everPhoto = true; want += 1500; } }
                        case "사진-" -> { if (deleted || returned || hidden || !photo) continue; editPhotos(a, id, List.of()); photo = false; want = 500; }
                        case "반품" -> { if (returned || step < 4) continue; returned(a, 0); returned = true; want = 0; }
                        case "숨김" -> { if (deleted || returned || hidden) continue; admin.hide(id, ver(id), "ABUSIVE", null, HIDER); hidden = true; }
                        case "풀기" -> { if (deleted || returned || !hidden) continue; admin.republish(id, ver(id)); hidden = false; }
                        case "지움" -> { if (deleted || hidden || step < 5) continue; submits.delete(a.memberId, id); deleted = true; want = 0; }
                        default -> inTx(() -> links.onOrderItemsChanged(List.of(a.orderItemId), NOW));
                    }
                } catch (BusinessException e) {
                    throw new AssertionError(did + " → " + op + ": " + e.getMessage(), e);
                }
                did.append(" → ").append(op);
                long scheduled = jdbc.queryForObject("SELECT COALESCE(SUM(POINT_AMT), 0) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'SCHEDULED'", Long.class, a.memberId);
                assertThat(points.balance(a.memberId) + scheduled).as(did.toString()).isEqualTo(want);
                assertThat(scheduled == 0 || !confirmed).as("확정한 뒤 예정이 남지 않음: " + did).isTrue();
                assertThat(budgetUsed(BASE + 501)).as("예산 = 그 행사로 남은 적립: " + did).isEqualTo(jdbc.queryForObject("SELECT COALESCE(SUM(REWARD_AMT - REVOKED_AMT), 0) FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ? AND DISCOUNT_POLICY_ID = ?", Long.class, id, BASE + 501));
            }
            if (seed < 5) System.out.println("[23] " + did + " = " + want + "원 " + rewardsOf(id));
            monitor.dailyCheck();
            assertThat(jdbc.queryForList("SELECT LEDGER_VERIFICATION_STATUS_CD FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", String.class, id)).as(did.toString()).containsOnly("MATCHED");
        }
    }

    @Test
    @DisplayName("[23] 한 상품평에 여러 요청이 한꺼번에 와도 (사진 더하기 둘, 사진 빼기, 확정 둘, 다시 알림, 지우기) 교착이 없고, 주고 거둔 것이 원장과 같으며, 지운 뒤에는 0원이다")
    void burst() throws Exception {
        writtenPolicy(500, 1_000_000L);
        for (int n = 1; n <= 8; n++) {
            Item a = buy(n);
            waitForConfirm(a);
            long id = write(a);
            int v = ver(id);
            boolean del = n % 2 == 0;
            List<Callable<Object>> jobs = new ArrayList<>(List.of(
                    () -> { submits.edit(a.memberId, id, v, input(5, GOOD), List.of(), List.of(photo(200, 200))); return "사진"; },
                    () -> { submits.edit(a.memberId, id, v, input(5, GOOD), List.of(), List.of(photo(210, 210))); return "사진"; },
                    () -> { confirms.confirmByCustomer(a.memberId, a.orderNo, a.orderItemNo); return "확정"; },
                    () -> { confirms.confirmByCustomer(a.memberId, a.orderNo, a.orderItemNo); return "확정"; },
                    () -> { inTx(() -> links.onOrderItemsChanged(List.of(a.orderItemId), NOW)); return "알림"; }));
            if (del) jobs.add(() -> { submits.delete(a.memberId, id); return "지움"; });
            List<Object> r = together(jobs);
            assertThat(r).as("거절은 업무 거절이나 행 버전뿐").allMatch(o -> o instanceof String || o instanceof BusinessException || o instanceof RowVersionConflictException);
            long photos = r.stream().filter("사진"::equals).count();
            assertThat(photos).as("같은 판의 사진 고치기는 하나만").isLessThanOrEqualTo(1);
            long want = del && r.contains("지움") ? 0 : photos == 1 ? 2000 : 500;
            System.out.println("[23] 한꺼번에 " + n + ": " + r.stream().map(o -> o instanceof Exception e ? e.getClass().getSimpleName() : o).toList() + " → " + points.balance(a.memberId) + "원 " + rewardsOf(id));
            assertThat(points.balance(a.memberId)).isEqualTo(want);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'SCHEDULED'", Long.class, a.memberId)).isZero();
        }
        monitor.dailyCheck();
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("[23] 적립을 써 버린 뒤 지우면 남은 것만 거두고 잔액이 음수가 되지 않는다. 다시 지우거나 나중에 적립을 받아도 더 거두지 않는다")
    void usedThenDeleted() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = write(a);
        inTx(() -> points.reserveUse(a.memberId, a.orderItemId, 500));
        submits.delete(a.memberId, id);
        assertThat(points.balance(a.memberId)).isZero();
        assertThat(rewardsOf(id)).containsExactly("REVIEW_WRITTEN 500 0 PARTIALLY_REVOKED");
        inTx(() -> points.grant(new PointLedgerService.Accrual(a.memberId, "ACCRUAL:S23:OTHER", "OTHER", "EVENT", 1000, "다른 적립", null, a.orderItemId, null, BASE + 501), LocalDate.of(2027, 12, 31)));
        submits.delete(a.memberId, id);
        returned(a, 0);
        assertThat(points.balance(a.memberId)).isEqualTo(1000);
        assertThat(takenFromLedger(id)).isZero();
        monitor.dailyCheck();
        assertThat(jdbc.queryForList("SELECT LEDGER_VERIFICATION_STATUS_CD FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", String.class, id)).containsOnly("MATCHED");
    }

    /** @param budget 예산. 없으면 null @return 정책 번호 */
    private long writtenPolicy(long amt, Long budget) {
        long id = BASE + 501;
        clone("PRM_DISCOUNT_POLICY", "DISCOUNT_POLICY_ID = 107", Map.of("DISCOUNT_POLICY_ID", "" + id, "DISCOUNT_POLICY_NO", "'PRM26119901'", "DISCOUNT_AMT", "" + amt));
        clone("PRM_DISCOUNT_POLICY_RULE", "DISCOUNT_POLICY_ID = 107", Map.of("DISCOUNT_POLICY_ID", "" + id, "ACCRUAL_TRIGGER_CD", "'REVIEW_WRITTEN'",
                "BUDGET_AMT", "" + budget, "BUDGET_EXHAUSTION_BASE_AMT", budget == null ? "NULL" : "" + amt));
        return id;
    }

    /** 적립마다 "유형 금액 거둔 금액 상태" */
    private List<String> rewardsOf(long id) {
        return jdbc.queryForList("SELECT CONCAT_WS(' ', REWARD_TYPE_CD, REWARD_AMT, REVOKED_AMT, REWARD_STATUS_CD) FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ? ORDER BY REVIEW_REWARD_ID", String.class, id);
    }

    private long budgetUsed(long policyId) {
        return jdbc.queryForObject("SELECT BUDGET_USED_AMT FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = ?", Long.class, policyId);
    }

    private void editPhotos(Item i, long id, List<Long> keep, MultipartFile... add) {
        submits.edit(i.memberId, id, ver(id), input(5, GOOD), keep, List.of(add));
    }

    // 근거: ord_content.py OC-396 A·OC-398 A, V47 — 배송 완료 준비 자료에도 예정일과 근거를 함께 둔다(고정 자료 정책 7일).
    private void waitForConfirm(Item i) {
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = DATE(DELIVERED_AT) + INTERVAL 8 DAY, AUTO_PURCHASE_CONFIRM_BASIS_CD = 'POLICY_AT_DELIVERY', ORDER_ITEM_STATUS_CD = 'DELIVERED', PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL, FINAL_STATUS_REACHED_AT = NULL WHERE ORDER_ITEM_ID = ?", i.orderItemId);
    }






    /** 불량으로 신청한 반품. confirmed: 검수가 정한 최종 사유 */
    private void claimed(Item i, String claimNo, String confirmed) {
        String no = "'" + claimNo + "'";
        clone("CLM_CLAIM", "CLAIM_ID = 1", Map.of("CLAIM_ID", "" + i.orderItemId, "CLAIM_NO", no, "REQUEST_GROUP_NO", no, "ORDER_ID", "" + i.orderItemId, "MEMBER_ID", "" + i.memberId, "FAULT_PARTY_CD", "'SELLER'"));
        clone("CLM_CLAIM_ITEM", "CLAIM_ID = 1 ORDER BY CLAIM_ITEM_ID LIMIT 1", Map.of("CLAIM_ITEM_ID", "" + i.orderItemId, "CLAIM_ID", "" + i.orderItemId, "ORDER_ITEM_ID", "" + i.orderItemId, "CUSTOMER_REASON_CD", "'DEFECTIVE'",
                "CONFIRMED_REASON_CD", "'" + confirmed + "'"));
    }





    private List<Object> rowsOf(long id) {
        List<Object> out = new ArrayList<>();
        for (String t : List.of("PRM_REVIEW", "PRM_REVIEW_MODERATION", "PRM_REVIEW_MEDIA")) out.add(jdbc.queryForList("SELECT * FROM " + t + " WHERE REVIEW_ID = ?", id).stream()
                .map(r -> r.entrySet().stream().map(e -> e.getKey() + "=" + (e.getValue() instanceof byte[] b ? HexFormat.of().formatHex(b) : e.getValue())).toList()).toList());
        return out;
    }

    @BeforeEach
    void rows() {
        clock.set(NOW);
        clean();
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = 1", String.class);
        for (long m = BASE + 1; m <= BASE + 10; m++) {
            clone("MBR_MEMBER", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + m, "MEMBER_NO", "'M" + (1_000_000_000L + m) + "'", "ANALYTICS_IDENTIFIER_VAL", "'" + UUID.randomUUID() + "'",
                    "CI_HASH", "UNHEX(SHA2('rv-ci-" + m + "', 256))"));
            clone("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + m, "EMAIL_HASH", "UNHEX(SHA2('rv-em-" + m + "', 256))",
                    "MOBILE_PHONE_NUMBER_HASH", "UNHEX(SHA2('rv-ph-" + m + "', 256))", "NICKNAME_NM", "'rv" + m + "'", "DEFAULT_DELIVERY_ADDRESS_ID", "NULL"));
        }
    }

    @AfterEach
    void clean() {
        String mine = "(SELECT REVIEW_ID FROM (SELECT REVIEW_ID FROM PRM_REVIEW WHERE ORDER_ITEM_ID > " + BASE + ") x)";
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND TARGET_ROW_ID IN " + mine);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND TARGET_ROW_ID IN " + mine);
        jdbc.update("UPDATE PRM_REVIEW_REWARD SET REPLACED_REVIEW_REWARD_ID = NULL WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_REWARD WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID > ? AND SOURCE_BUDGET_LEDGER_ID IS NOT NULL", BASE);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID > ?", BASE);
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ? ORDER BY POINT_LEDGER_ID DESC", BASE);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID > ?", BASE);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY WHERE DISCOUNT_POLICY_ID > ?", BASE);
        jdbc.update("DELETE FROM CLM_CLAIM_ITEM WHERE CLAIM_ID > ?", BASE);
        jdbc.update("DELETE FROM CLM_CLAIM WHERE CLAIM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM PRM_REVIEW_REPORT WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_HELPFUL WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_MEDIA WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_WRITER_SNAPSHOT WHERE REVIEW_ID IN " + mine);
        jdbc.update("UPDATE PRM_REVIEW SET CURRENT_REVIEW_MODERATION_ID = NULL, REVIEW_STATUS_CD = 'DELETED_BY_WRITER', CONTENT_PURGE_DUE_AT = COALESCE(CONTENT_PURGE_DUE_AT, NOW(6)) WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", BASE);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD LIKE 'PRM_REVIEW%'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'PRM_REVIEW%')");
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'N' WHERE CODE_CD = 'REVIEW_HELPFUL_GUARD_YN'");
        codes.reload();
        jdbc.update("DELETE FROM MBR_SANCTION WHERE MEMBER_ID > ?", BASE);
        jdbc.update("DELETE FROM MBR_CONSENT WHERE MEMBER_ID > ?", BASE);
        jdbc.update("DELETE FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID > ?", BASE);
        jdbc.update("DELETE FROM MBR_MEMBER WHERE MEMBER_ID > ?", BASE);
    }

    /** 있는 행을 몇 칸만 바꿔 그대로 베낀다. 생성 컬럼은 뺀다 */
    private void clone(String table, String where, Map<String, String> over) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION = ''"
                + " ORDER BY ORDINAL_POSITION", String.class, table);
        assertThat(cols).containsAll(over.keySet());
        int n = jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") SELECT " + cols.stream().map(c -> over.getOrDefault(c, c)).collect(Collectors.joining(", "))
                + " FROM " + table + " WHERE " + where);
        assertThat(n).as(table).isEqualTo(1);
    }

    record Item(long memberId, long orderItemId, String orderNo, String orderItemNo) {}

    /** n번째 회원이 산 배송 완료 상품 */
    // 근거: ord_content.py OC-396 A·OC-398 A, V47 — 배송 완료 준비 자료에도 예정일과 근거를 함께 둔다(고정 자료 정책 7일).
    private Item buy(int n) {
        long id = BASE + n, member = BASE + n;
        String no = "20261128-RV" + String.format("%04d", 2222 + n).replace('0', 'A').replace('1', 'B');
        clone("ORD_ORDER", "ORDER_ID = 1", Map.of("ORDER_ID", "" + id, "ORDER_NO", "'" + no + "'", "MEMBER_ID", "" + member, "ORDER_REQUEST_KEY_VAL", "'review-test-" + id + "'"));
        clone("ORD_ORDER_DETAIL", "ORDER_ID = 1", Map.of("ORDER_ID", "" + id));   // 구매 확정이 주문을 잠글 때 함께 읽는다
        clone("ORD_ORDER_ITEM", "ORDER_ITEM_ID = 1", Map.of("ORDER_ITEM_ID", "" + id, "ORDER_ID", "" + id, "ORDER_ITEM_NO", "'" + no + "-01'"));
        String at = "'" + DELIVERED.toString().replace('T', ' ') + ":00'";
        clone("ORD_ORDER_ITEM_DETAIL", "ORDER_ITEM_ID = 1", Map.of("ORDER_ITEM_ID", "" + id, "DELIVERED_AT", at, "AUTO_PURCHASE_CONFIRM_DUE_DT", "DATE(" + at + ") + INTERVAL 8 DAY", "AUTO_PURCHASE_CONFIRM_BASIS_CD", "'POLICY_AT_DELIVERY'", "PURCHASE_CONFIRMED_AT", at, "FINAL_STATUS_REACHED_AT", at));
        clone("DLV_SHIPMENT_REQUEST_ITEM", "SHIPMENT_REQUEST_ITEM_ID = 1", Map.of("SHIPMENT_REQUEST_ITEM_ID", "" + id, "ORDER_ITEM_ID", "" + id));
        box(id);
        return new Item(member, id, no, no + "-01");
    }

    /** 배송 완료된 박스에 담긴 줄 */
    private void box(long id) {
        clone("DLV_SHIPMENT_WAYBILL_ITEM", "SHIPMENT_WAYBILL_ID = 1 AND SHIPMENT_REQUEST_ITEM_ID = 1", Map.of("SHIPMENT_REQUEST_ITEM_ID", "" + id, "STOCK_COMMITMENT_ID", "NULL"));
    }

    private static Input input(int rating, String body) {
        return new Input(rating, "TRUE_TO_SIZE", Map.of(), body, List.of());
    }

    private long write(Item i) {
        return submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of());
    }

    private static MultipartFile photo(int w, int h) {
        try {
            return new MockMultipartFile("photos", "a.jpg", "image/jpeg", com.shop.common.photo.PhotoSanitizerTest.bytes(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpeg"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void report(int member, long reviewId, Long mediaId) {
        reports.report(BASE + member, reviewId, mediaId == null ? "BODY" : "MEDIA", mediaId, "ABUSIVE", null, SalesChannel.PC);
    }

    private MyReview mine(Item i, long reviewId) {
        return queries.mineOne(i.memberId, reviewId);
    }

    private String statusOf(long reviewId) {
        return jdbc.queryForObject("SELECT REVIEW_STATUS_CD FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, reviewId);
    }

    private int ver(long reviewId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_REVIEW WHERE REVIEW_ID = ?", Integer.class, reviewId);
    }

    /** 회차마다 "사유/상태" */
    private List<String> rounds(long reviewId) {
        return jdbc.queryForList("SELECT CONCAT(HIDDEN_REASON_CD, '/', MODERATION_STATUS_CD) FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID = ? ORDER BY MODERATION_SN", String.class, reviewId);
    }

    private long active(long reviewId, Long mediaId) {
        return jdbc.queryForObject("SELECT REVIEW_MODERATION_ID FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID = ? AND MODERATION_STATUS_CD = 'ACTIVE' AND REVIEW_MEDIA_ID <=> ?", Long.class, reviewId, mediaId);
    }

    private int modVer(long moderationId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_REVIEW_MODERATION WHERE REVIEW_MODERATION_ID = ?", Integer.class, moderationId);
    }

    private List<Long> pending(long reviewId) {
        return jdbc.queryForList("SELECT REVIEW_REPORT_ID FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND REPORT_RESULT_CD = 'PENDING' ORDER BY 1", Long.class, reviewId);
    }

    private static void refused(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    // ----------------------------------------------------------------

    private static Input body(Integer height, String size, Boolean shown, Boolean consent) {
        return new Input(5, "TRUE_TO_SIZE", Map.of(), GOOD, List.of(), new ReviewBodyInfoService.Given(height, size, shown, consent), "PC", "127.0.0.1");
    }

    private Map<String, Object> bodyRow(long reviewId) {
        return jdbc.queryForMap("SELECT HEIGHT_CM_VAL, COALESCE(USUAL_TOP_SIZE_CD, USUAL_BOTTOM_SIZE_CD, USUAL_WAIST_SIZE_CD, USUAL_SHOE_SIZE_CD) AS SIZE_CD, BODY_CONSENT_ID, BODY_DISCLOSED_YN, BODY_INFORMATION_PURGE_REASON_CD"
                + " FROM PRM_REVIEW_WRITER_SNAPSHOT WHERE REVIEW_ID = ?", reviewId);
    }

    private ReviewQueryService.ListedReview listed(long reviewId) {
        return queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 30).items().stream().filter(l -> l.reviewId() == reviewId).findFirst().orElseThrow();
    }






    @Autowired com.shop.product.service.MediaUsageService usages;

    /** 이 상품평 사진을 인스타그램에 올렸다는 기록 */
    private long postOutside(long mediaId) {
        long[] id = new long[1];
        byAdmin(HIDER, () -> {
            id[0] = usages.create(new com.shop.product.service.MediaUsageService.Input(null, mediaId, "OWNED_SNS", "INSTAGRAM", "FEED", null, "국내 인스타그램만", NOW.minusDays(1), NOW.plusDays(90),
                    NOW.minusHours(1), NOW.plusDays(30), "https://example.com/p", "시험", null), HIDER);
            usages.post(id[0], new com.shop.product.service.MediaUsageService.PostInput(NOW, "review-" + mediaId, "https://www.instagram.com/p/review" + mediaId, 0), HIDER);
        });
        return id[0];
    }

    private String usageOf(long id) {
        return jdbc.queryForObject("SELECT CONCAT(USAGE_STATUS_CD, '/', TAKEDOWN_REASON_CD) FROM PRD_STYLE_MEDIA_USAGE WHERE STYLE_MEDIA_USAGE_ID = ?", String.class, id);
    }




    /** 반품 확인이 하는 순서 그대로: 주문과 주문 상품 상세를 잠그고 고친 뒤 맨 끝에서 상품평에 알린다. pause 동안 잠금을 쥔 채 기다린다 */
    private Object returned(Item i, long pause) {
        inTx(() -> {
            jdbc.queryForList("SELECT 1 FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", i.orderItemId);
            jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET RETURNED_QTY = 1, ORDER_ITEM_STATUS_CD = 'RETURNED', PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL WHERE ORDER_ITEM_ID = ?", i.orderItemId);
            pause(pause);
            links.onOrderItemsChanged(List.of(i.orderItemId), NOW);
            pause(pause);
        });
        return "ok";
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }



    private static List<Object> together(List<Callable<Object>> jobs) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(jobs.size())) {
            List<Future<Object>> fs = jobs.stream().map(j -> pool.submit(() -> {
                start.await();
                try {
                    return j.call();
                } catch (Exception e) {
                    return e;
                }
            })).toList();
            start.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        }
    }



    private long write2() {
        clock.set(NOW);
        long id = submits.write(BASE + 1, item1b().orderNo, item1b().orderItemNo, input(5, GOOD), List.of());
        return id;
    }

    private Item second;

    /** 회원 1의 두 번째 주문 */
    private Item item1b() {
        if (second == null) {
            Item x = buy(9);
            jdbc.update("UPDATE ORD_ORDER SET MEMBER_ID = ? WHERE ORDER_ID = ?", BASE + 1, x.orderItemId);
            second = new Item(BASE + 1, x.orderItemId, x.orderNo, x.orderItemNo);
        }
        return second;
    }






    private String token(long memberId) {
        return "Bearer " + new com.shop.common.security.JwtService(jwtProps, clock).issue(com.shop.common.security.TokenAudience.MEMBER, memberId).value();
    }

    record Login(jakarta.servlet.http.Cookie session, jakarta.servlet.http.Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"" + loginId + "\", \"password\": \"Shop!Pass2026\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"" + sms.lastCode("0109000" + String.format("%04d", adminId)) + "\"}"))
                .andExpect(status().isNoContent());
        return l;
    }


    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> body, String key) {
        return (List<Map<String, Object>>) body.get(key);
    }
}
