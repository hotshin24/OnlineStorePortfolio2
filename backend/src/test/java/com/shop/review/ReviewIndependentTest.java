package com.shop.review;

import com.shop.common.photo.PhotoSanitizerTest;
import com.shop.TestcontainersConfiguration;
import com.shop.common.web.SalesChannel;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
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
 * 23번의 독립 시험: 상품평의 겹침, 집계, 정리, 도움돼요 거르기. 기대값은 확정표의 글에서 따로 정했다.
 * 자료를 만드는 도우미만 18번의 ReviewFlowTest와 같다. 두 문장 사이에 다른 처리를 끼워 넣어(Hook) 겹치는 순간을 매번 만든다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ReviewIndependentTest.Clocks.class, ReviewIndependentTest.Hook.class})
class ReviewIndependentTest {

    static final long BASE = 9_100_000;
    static final long HIDER = 3, APPROVER = 9;
    static final LocalDateTime DELIVERED = LocalDateTime.of(2026, 12, 1, 10, 0), NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String GOOD = "색이 사진과 같고 어깨가 편해요";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(ZoneId.of("Asia/Seoul")).toInstant()); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock independentReviewClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }


    /** 상품평 매퍼의 한 메서드 앞이나 뒤에 한 번만 끼어든다 */
    @TestConfiguration(proxyBeanMethods = false)
    static class Hook {
        static volatile String method;
        static volatile boolean before;
        static volatile Runnable work;
        static void before(String m, Runnable r) { before = true; work = r; method = m; }
        static void after(String m, Runnable r) { before = false; work = r; method = m; }
        static void clear() { method = null; work = null; }
        private static void fire(String name, boolean at) {
            if (!name.equals(method) || before != at) return;
            Runnable r = work;
            clear();
            r.run();
        }
        @Bean static org.springframework.beans.factory.config.BeanPostProcessor reviewJobMapperHook() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof com.shop.review.mapper.ReviewJobMapper m)) return bean;
                    return java.lang.reflect.Proxy.newProxyInstance(m.getClass().getClassLoader(), new Class<?>[]{com.shop.review.mapper.ReviewJobMapper.class}, (px, me, args) -> {
                        fire(me.getName(), true);
                        Object out;
                        try {
                            out = me.invoke(m, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                        fire(me.getName(), false);
                        return out;
                    });
                }
            };
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired ReviewSubmitService submits;
    @Autowired ReviewReportService reports;
    @Autowired ReviewObjectionService objections;
    @Autowired ReviewAdminService admin;
    @Autowired ReviewAdminQueryService adminQueries;
    @Autowired ReviewQueryService queries;
    @Autowired ReviewPhotoQueryService photos;
    @Autowired MediaStorage storage;

    @Autowired ReviewHelpfulService helpful;
    @Autowired ReviewReplyService replies;
    @Autowired ReviewLinkService links;
    @Autowired ReviewRetentionService retention;
    @Autowired ReviewMonitorService monitor;
    @Autowired com.shop.review.mapper.ReviewJobMapper jobMapper;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired com.shop.batch.BatchRunner batches;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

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

    private void policy(String code, String v) {
        assertThat(jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_CD = ?", v, code)).isEqualTo(1);
        codes.reload();
    }

    /** 다른 연결에서 끝까지 하고 돌아온다 */
    private static void elsewhere(Runnable r) {
        try (ExecutorService one = Executors.newSingleThreadExecutor()) {
            one.submit(r).get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 탈퇴 확정과 같은 순서: 회원 행을 배타로 잡고 상태를 바꾼 뒤 정리한다. 상태는 CHECK가 적은 "정지"로 대신한다 */
    private void withdraw(long memberId, Runnable afterMemberLock) {
        inTx(() -> {
            jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", Long.class, memberId);
            afterMemberLock.run();
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", memberId);
            links.onWithdrawn(memberId, NOW);
        });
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


    // ---- 도움돼요

    @Test
    @DisplayName("[23] 수를 센 뒤 반영했다고 적기 전에 취소가 끼어들어도, 다음 반영 뒤의 수는 실제로 눌린 수와 같다")
    void cancelBetweenCountAndMark() throws Exception {
        int n = 10;
        for (String at : List.of("markHelpfulApplied", "recountHelpful")) for (boolean appliedBefore : new boolean[]{false, true}) {
            long id = write(buy(n));
            long stays = BASE + n + 1, leaves = BASE + n + 2;
            n += 3;
            helpful.react(leaves, id, true, SalesChannel.PC);
            if (appliedBefore) applyHelpful();   // 이미 반영한 누름은 잠기지 않아 취소가 가운데에서 끝난다
            helpful.react(stays, id, true, SalesChannel.PC);
            try (ExecutorService one = Executors.newSingleThreadExecutor()) {
                java.util.concurrent.atomic.AtomicReference<Future<?>> cancel = new java.util.concurrent.atomic.AtomicReference<>();
                Hook.after(at, () -> {
                    cancel.set(one.submit(() -> { helpful.react(leaves, id, false, SalesChannel.PC); }));
                    try { cancel.get().get(1, TimeUnit.SECONDS); } catch (TimeoutException e) { /* 잠금을 기다리는 중: 반영이 끝나면 이어진다 */ } catch (Exception e) { throw new IllegalStateException(e); }
                });
                applyHelpful();
                cancel.get().get(20, TimeUnit.SECONDS);
            }
            applyHelpful();
            assertThat(helpfulCnt(id)).as(at + " 뒤에 취소, 앞서 반영 " + appliedBefore).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("[23] 몰림 거르기의 경계: 30명 중 새 회원이 딱 절반이면 그대로, 한 명 더 많으면 새 회원만 빠진다. 29명이면 모두 새 회원이어도 그대로")
    void burstBoundary() {
        policy("REVIEW_HELPFUL_GUARD_YN", "Y");
        jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = ? WHERE MEMBER_ID > ?", NOW.minusDays(60), BASE);
        jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = ? WHERE MEMBER_ID BETWEEN ? AND ?", NOW.minusDays(1), BASE + 2, BASE + 30);   // 새 회원 29명
        long all = write(buy(1)), half = write(buy(41)), over = write(buy(42));
        for (int m = 2; m <= 30; m++) helpful.react(BASE + m, all, true, SalesChannel.PC);
        for (int m = 16; m <= 45; m++) if (m != 41) helpful.react(BASE + m, half, true, SalesChannel.PC);
        helpful.react(BASE + 1, half, true, SalesChannel.PC);
        for (int m = 15; m <= 45; m++) if (m != 42 && m != 45) helpful.react(BASE + m, over, true, SalesChannel.PC);
        helpful.react(BASE + 1, over, true, SalesChannel.PC);
        applyHelpful();
        assertThat(helpfulCnt(all)).as("29명").isEqualTo(29);
        assertThat(helpfulCnt(half)).as("30명 중 새 회원 15명").isEqualTo(30);
        assertThat(helpfulCnt(over)).as("30명 중 새 회원 16명은 빠지고 14명").isEqualTo(14);
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("[23] 하루 한도: 한도까지는 세고 넘긴 것만 뺀다. 다음 날은 처음부터 센다")
    void dailyLimit() {
        policy("REVIEW_HELPFUL_GUARD_YN", "Y");
        policy("REVIEW_HELPFUL_DAILY_LIMIT", "10");
        List<Long> ids = new ArrayList<>();
        for (int n = 1; n <= 13; n++) ids.add(write(buy(n)));
        for (int n = 0; n < 12; n++) {
            clock.set(NOW.plusSeconds(n));
            helpful.react(BASE + 20, ids.get(n), true, SalesChannel.PC);
        }
        applyHelpful();
        assertThat(ids.stream().limit(12).mapToInt(this::helpfulCnt).sum()).isEqualTo(10);
        assertThat(helpfulCnt(ids.get(9))).isEqualTo(1);
        assertThat(helpfulCnt(ids.get(10))).isZero();
        clock.set(NOW.plusDays(1));
        helpful.react(BASE + 20, ids.get(12), true, SalesChannel.PC);
        applyHelpful();
        assertThat(helpfulCnt(ids.get(12))).isEqualTo(1);
    }

    @Test
    @DisplayName("[23] 관리자가 거른 누름을 되돌리는 동안 그 회원이 탈퇴해도 둘 다 끝난다")
    void restoreWhileWithdrawing() throws Exception {
        policy("REVIEW_HELPFUL_GUARD_YN", "Y");
        long id = write(buy(1));
        for (int n = 0; n < 13; n++) helpful.react(BASE + 3, id, n % 2 == 0, SalesChannel.PC);
        applyHelpful();
        assertThat(jobMapper.findExcludedHelpful(id)).hasSize(1);
        AtomicReference<Throwable> leaving = new AtomicReference<>();
        CountDownLatch locked = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                withdraw(BASE + 3, locked::countDown);
            } catch (Throwable e) {
                leaving.set(e);
            }
        });
        Hook.before("releaseHelpful", () -> {
            t.start();
            try {
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        Throwable restoring = catchThrowable(() -> helpful.restore(id, null, HIDER));
        t.join(30_000);
        assertThat(java.util.stream.Stream.of(restoring, leaving.get()).filter(Objects::nonNull).filter(e -> !(e instanceof BusinessException)).map(Throwable::toString).toList())
                .as("교착으로 되돌려진 쪽").isEmpty();
    }

    // ---- 정리

    @Test
    @DisplayName("[23] 정리 작업이 목록을 읽은 뒤 관리자가 다시 보인 사진은 지우지 않는다")
    void purgeAfterShown() {
        Item i = buy(1);
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of(photo(40, 40)));
        long photo = mine(i, id).photos().getFirst().mediaId();
        String path = jdbc.queryForObject("SELECT FILE_URL FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", String.class, photo);
        admin.hidePhoto(id, photo, ver(id), "OTHER", "다른 상품의 사진", HIDER);
        clock.set(jdbc.queryForObject("SELECT FILE_DELETE_DUE_AT FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", LocalDateTime.class, photo).plusHours(4));
        Hook.after("findDuePhotos", () -> elsewhere(() -> admin.showPhoto(id, photo, ver(id))));
        retention.purge();
        assertThat(jdbc.queryForList("SELECT MEDIA_DISPLAY_STATUS_CD FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", String.class, photo)).as("다시 보인 사진").containsExactly("PUBLISHED");
        assertThat(storage.read(path)).isNotEmpty();
    }

    // ---- 별점의 집계

    private String cache() {
        return jdbc.queryForObject("SELECT CONCAT(d.REVIEW_CNT, '/', COALESCE(d.REVIEW_AVERAGE_RATING_VAL, '-'), '/', d.SIZE_FEEDBACK_SMALL_CNT, '/', d.SIZE_FEEDBACK_TRUE_TO_SIZE_CNT, '/',"
                + " d.SIZE_FEEDBACK_LARGE_CNT) FROM PRD_STYLE_SALE_DETAIL d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID WHERE s.STYLE_NO = ?", String.class, styleNo);
    }

    private void aggregate() {
        jdbc.execute("CALL PRM_REVIEW_AGGREGATE_RUN('SCHEDULED', NULL, NULL, NULL)");
        assertThat(jdbc.queryForObject("SELECT r.BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PRM_REVIEW_AGGREGATE'"
                + " ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", String.class)).isEqualTo("SUCCEEDED");
    }

    private void anHourLater() {   // 앞의 변경은 지난번 집계가 이미 본 것으로
        jdbc.update("UPDATE PRM_REVIEW SET AGGREGATE_CHANGED_AT = NOW(6) - INTERVAL 1 HOUR WHERE ORDER_ITEM_ID > ?", BASE);
    }

    @Test
    @DisplayName("[23] 별점 평균과 수: 신고로 숨은 글은 세고 관리자가 숨긴 글은 빼고, 고치기와 지우기와 까닭이 바뀐 것이 다음 집계에 나온다")
    void averages() {
        clock.set(jdbc.queryForObject("SELECT NOW(6)", LocalDateTime.class));
        int[] stars = {5, 4, 4, 1, 2};
        long[] id = new long[5];
        Item[] it = new Item[5];
        for (int n = 0; n < 5; n++) {
            it[n] = buy(n + 1);
            id[n] = submits.write(it[n].memberId, it[n].orderNo, it[n].orderItemNo, new Input(stars[n], List.of("SMALL", "TRUE_TO_SIZE", "LARGE").get(n % 3), Map.of(), GOOD, List.of()), List.of());
        }
        aggregate();
        assertThat(cache()).as("5,4,4,1,2").isEqualTo("5/3.2/2/2/1");

        anHourLater();
        for (int m = 11; m <= 15; m++) report(m, id[3], null);
        admin.hide(id[4], ver(id[4]), "OTHER", "다른 상품 이야기", HIDER);
        aggregate();
        assertThat(cache()).as("신고로 숨은 1점은 세고 관리자가 숨긴 2점은 뺌").isEqualTo("4/3.5/2/1/1");

        anHourLater();
        submits.edit(it[0].memberId, id[0], ver(id[0]), new Input(3, "LARGE", Map.of(), GOOD, List.of()), List.of(), List.of());
        submits.delete(it[1].memberId, id[1]);
        aggregate();
        assertThat(cache()).as("3,4,1").isEqualTo("3/2.7/1/0/2");

        anHourLater();
        admin.hide(id[3], ver(id[3]), "OTHER", "욕설로 판단함", HIDER);   // 신고로 숨은 글을 관리자가 자기 판단으로 다시 숨김: 이제 세지 않는다
        aggregate();
        assertThat(cache()).as("까닭만 바뀜: 3,4").isEqualTo("2/3.5/0/0/2");
    }

    // ---- 신고 수와 매일 검증

    @Test
    @DisplayName("[23] 허위 신고 3번이 확정된 회원이 다른 글에 한 신고가 있어도 매일 검증이 잘못된 경보를 내지 않는다")
    void falseReporterElsewhere() {
        long other = write(buy(9));
        report(2, other, null);
        for (int n = 3; n <= 5; n++) {
            long id = write(buy(n));
            report(2, id, null);
            admin.dismissReports(id, ver(id), "BODY", null, pending(id), pending(id), "고의로 거짓 신고함", HIDER);
        }
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("[23] 허위가 잦은 회원의 옛 신고가 적힌 수에 남아 있어도 실제 네 명이면 숨기지 않고, 다섯 명째에 숨긴다")
    void staleCountDoesNotHide() {
        long target = write(buy(1));
        for (int m : new int[]{2, 3, 4, 5}) report(m, target, null);   // 이때 2번은 아직 허위가 잦은 회원이 아니다
        for (int n = 10; n <= 12; n++) {
            long id = write(buy(n));
            report(2, id, null);
            admin.dismissReports(id, ver(id), "BODY", null, pending(id), pending(id), "고의로 거짓 신고함", HIDER);
        }
        report(6, target, null);   // 적힌 수 4 + 1 = 5이지만 2번을 빼면 네 명
        assertThat(statusOf(target)).isEqualTo("PUBLISHED");
        assertThat(violations(NOW)).isEmpty();
        report(7, target, null);
        assertThat(statusOf(target)).isEqualTo("HIDDEN");
        assertThat(violations(NOW)).isEmpty();
    }

    // ---- 목록

    @Test
    @DisplayName("[23] 더 보기 사이에 별점을 고치고, 새 글을 쓰고, 한 글을 숨겨도: 줄곧 보이던 글은 한 번씩만 나온다. 첫 쪽의 전체 수는 끝까지 본 수와 같다")
    void listWhileChanging() {
        int next = 0;
        for (Sort sort : List.of(Sort.RATING_HIGH, Sort.RATING_LOW, Sort.NEW, Sort.HELPFUL)) {
            Map<Long, Item> all = new LinkedHashMap<>();
            for (int n = 0; n < 9; n++) {
                Item i = buy(++next);
                all.put(submits.write(i.memberId, i.orderNo, i.orderItemNo, input(1 + n % 5, GOOD), List.of()), i);
            }
            ListPage first = queries.list(SalesChannel.PC, styleNo, sort, null, null, false, null, 3);
            List<Long> shown = new ArrayList<>(first.items().stream().map(ListedReview::reviewId).toList());
            List<Long> rest = all.keySet().stream().filter(x -> !shown.contains(x)).toList();
            for (long up : List.of(rest.get(0), shown.get(0))) {
                Item i = all.get(up);
                submits.edit(i.memberId, up, ver(up), input(sort == Sort.RATING_LOW ? 1 : 5, GOOD), List.of(), List.of());
            }
            admin.hide(rest.get(1), ver(rest.get(1)), "OTHER", "다른 상품 이야기", HIDER);
            Item late = buy(++next);
            write(late);
            for (String c = first.nextCursor(); c != null; ) {
                ListPage p = queries.list(SalesChannel.PC, styleNo, sort, null, null, false, c, 3);
                p.items().forEach(x -> shown.add(x.reviewId()));
                c = p.nextCursor();
            }
            Set<Long> stayed = new HashSet<>(all.keySet());
            stayed.remove(rest.get(1));
            assertThat(shown).as(sort.name()).doesNotHaveDuplicates().containsAll(stayed).doesNotContain(rest.get(1));

            ListPage p = queries.list(SalesChannel.PC, styleNo, sort, null, null, false, null, 4);
            int total = p.totalCount(), seen = p.items().size();
            while (p.nextCursor() != null) seen += (p = queries.list(SalesChannel.PC, styleNo, sort, null, null, false, p.nextCursor(), 4)).items().size();
            assertThat(seen).as(sort + " 전체 수").isEqualTo(total);
            clean();
            rows();
            next = 0;
        }
    }

    // ---- 겹침

    @Test
    @DisplayName("[23] 쓰기와 배송 완료 취소가 겹쳐도: 받지 않은 것이 된 상품의 글이 보인 채 남지 않는다 (시작을 어긋나게 20번)")
    void writeWhileReverted() throws Exception {
        Set<String> kinds = new TreeSet<>();
        for (int n = 1; n <= 20; n++) {
            Item i = buy(n);
            int gap = (n - 10) * 3;
            List<Object> out = together(List.of(() -> { Thread.sleep(Math.max(0, gap)); return write(i); }, () -> {
                Thread.sleep(Math.max(0, -gap));
                inTx(() -> {
                    jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", Long.class, i.orderItemId);
                    jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ? FOR UPDATE", Long.class, i.orderItemId);
                    jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", i.orderItemId);
                    jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'SHIPPED', DELIVERED_AT = NULL, PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL,"
                            + " FINAL_STATUS_REACHED_AT = NULL WHERE ORDER_ITEM_ID = ?", i.orderItemId);
                    links.onOrderItemsChanged(List.of(i.orderItemId), NOW);
                });
                return "ok";
            }));
            assertThat(out.get(1)).isEqualTo("ok");
            if (out.get(0) instanceof Long id) {
                kinds.add("쓴 뒤 숨김");
                assertThat(statusOf(id)).isEqualTo("HIDDEN");
            } else {
                kinds.add("거절");
                assertThat(out.get(0)).isInstanceOf(BusinessException.class);
            }
        }
        System.out.println("[23] 쓰기∥취소에서 나온 차례: " + kinds);
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("[23] 배송 완료 취소로 숨은 글에 다섯 회원이 신고하거나, 다섯 신고로 숨은 뒤 배송 완료가 취소돼도: 다시 받았을 때 처리하지 않은 신고 다섯이 있으면 보이지 않는다. 두 회원이 여러 번 신고한 것은 둘로 센다 (D23-2, D23-9)")
    void redeliveredWithReports() {
        Map<String, String> ends = new TreeMap<>();
        for (String order : List.of("취소 먼저", "신고 먼저", "신고 두 명")) {
            clean();   // 같은 주문 번호로 다시 산다
            rows();
            Item i = buy(1);
            long id = write(i);
            Runnable revert = () -> {
                jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", i.orderItemId);
                inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
                assertThat(statusOf(id)).isEqualTo("HIDDEN");
            };
            int taken = 0, people = order.equals("신고 두 명") ? 2 : 5;
            if (order.equals("취소 먼저")) revert.run();
            for (int round = 0; round < 3; round++) for (int m = 2; m < 2 + people; m++) {
                try { report(m, id, null); taken++; } catch (BusinessException e) { assertThat(e.code()).isNotNull(); }
            }
            if (!order.equals("취소 먼저")) revert.run();
            int waiting = jdbc.queryForObject("SELECT COUNT(DISTINCT REPORTER_MEMBER_ID) FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND REPORT_RESULT_CD = 'PENDING'", Integer.class, id);
            box(i.orderItemId);
            inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
            ends.put(order, "받아들인 신고 " + taken + ", 기다리는 회원 " + waiting + ", 끝 " + statusOf(id) + " " + rounds(id));
            assertThat(statusOf(id)).as(order + " " + ends).isEqualTo(waiting >= 5 ? "HIDDEN" : "PUBLISHED");
        }
        System.out.println("[23] 다시 배송 완료와 신고: " + ends);
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("[23] 구매 확정 뒤에 한 벌도 못 받은 것으로 확정된 상품에는 새로 쓸 수 없다 (이미 쓴 글은 숨겨지므로 같은 기준)")
    void writeAfterFullShortage() {
        Item i = buy(1);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", i.orderItemId);   // 받은 수량 0, 주문 상품은 구매 확정 그대로
        assertThatThrownBy(() -> write(i)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("[23] 쓴 사람의 탈퇴, 신고 다섯, 도움돼요와 반영, 관리자 숨김, 쓴 사람의 삭제, 신고한 사람의 탈퇴가 한꺼번에 와도: 교착이 없고 매일 검증이 깨끗하다 (12번)")
    void everythingAtOnce() throws Exception {
        Map<String, Integer> ends = new TreeMap<>();
        for (int round = 0; round < 12; round++) {
            clean();
            rows();
            Item i = buy(1);
            long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of(photo(40, 40)));
            long other = write(buy(8));
            helpful.react(i.memberId, other, true, SalesChannel.PC);
            report(1, other, null);
            boolean delete = round % 3 == 0;
            Random rnd = new Random(23 + round);
            List<Callable<Object>> jobs = new ArrayList<>();
            for (int m = 2; m <= 6; m++) {
                int who = m;
                jobs.add(() -> { report(who, id, null); return "ok"; });
            }
            jobs.add(() -> { withdraw(i.memberId, () -> {}); return "ok"; });
            jobs.add(() -> { withdraw(BASE + 3, () -> {}); return "ok"; });
            jobs.add(() -> { helpful.react(BASE + 7, id, true, SalesChannel.APP); return "ok"; });
            jobs.add(() -> { helpful.apply(); return "ok"; });
            jobs.add(() -> { if (delete) submits.delete(i.memberId, id); else admin.hide(id, ver(id), "OTHER", "다른 상품 이야기", HIDER); return "ok"; });
            List<Callable<Object>> spread = jobs.stream().<Callable<Object>>map(j -> { int w = rnd.nextInt(40); return () -> { Thread.sleep(w); return j.call(); }; }).toList();
            List<Object> out = together(spread);
            assertThat(out).as(round + "번째").allSatisfy(o -> assertThat(o).isInstanceOfAny(String.class, BusinessException.class, RowVersionConflictException.class));
            assertThat(out.get(5)).as("쓴 사람의 탈퇴").isEqualTo("ok");
            assertThat(out.get(6)).as("신고한 사람의 탈퇴").isEqualTo("ok");
            applyHelpful();
            assertThat(jdbc.queryForList("SELECT 1 FROM PRM_REVIEW WHERE MEMBER_ID = ?", Integer.class, i.memberId)).isEmpty();
            for (String t : List.of("PRM_REVIEW_REPORT WHERE REPORTER_MEMBER_ID", "PRM_REVIEW_HELPFUL WHERE MEMBER_ID"))
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t + " IN (?, ?)", Integer.class, i.memberId, BASE + 3)).as(t).isZero();
            assertThat(helpfulCnt(id)).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_HELPFUL WHERE REVIEW_ID = ? AND HELPFUL_YN = 'Y'", Integer.class, id));
            assertThat(violations(NOW)).as(round + "번째").isEmpty();
            ends.merge(statusOf(id) + rounds(id), 1, Integer::sum);
        }
        System.out.println("[23] 한꺼번에의 끝: " + ends);
    }

    // ---- 판매자 답글 (PM-431 A)

    private void byAdmin(long who, Runnable r) {
        com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(who), () -> { r.run(); return 0; });
    }

    private void reply(long who, long id, String text, String why, List<Long> seen) {
        int v = ver(id);
        byAdmin(who, () -> replies.write(id, v, text, why, seen, who));
    }

    private void reportReply(int member, long id) { reports.report(BASE + member, id, "SELLER_REPLY", null, "ABUSIVE", null, SalesChannel.PC); }

    private String replyOf(long id) { return jdbc.queryForObject("SELECT SELLER_REPLY_CN FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, id); }

    private int logs(long id) { return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND TARGET_ROW_ID = ?", Integer.class, id); }

    private long replyPending() { return ((Number) adminQueries.counts(List.of(-1L)).get("reportPending")).longValue(); }

    private static String outcome(Object o) {
        return o instanceof BusinessException e ? e.code().name() : o instanceof RowVersionConflictException ? "VERSION" : o instanceof Exception e ? e.toString() : "ok";
    }

    @Test
    @DisplayName("[23] 답글: 두 관리자가 함께 처음 쓰거나 함께 고치거나, 고치기와 내리기가 겹치면 하나만 되고 변경 기록도 하나만 는다")
    void replyTwoAdmins() throws Exception {
        for (int n = 1; n <= 21; n++) {
            long id = write(buy(n));
            if (n % 3 != 0) reply(1, id, "고맙습니다", null, null);
            int v = ver(id), before = logs(id), kind = n % 3;
            List<Object> r = together(List.of(
                    () -> { byAdmin(HIDER, () -> replies.write(id, v, "첫째 글", kind == 0 ? null : "말투", null, HIDER)); return "ok"; },
                    () -> { byAdmin(APPROVER, () -> { if (kind == 1) replies.remove(id, v, "잘못 씀", null, APPROVER); else replies.write(id, v, "둘째 글", kind == 0 ? null : "말투", null, APPROVER); }); return "ok"; }));
            assertThat(r.stream().map(ReviewIndependentTest::outcome)).containsExactlyInAnyOrder("ok", "VERSION");
            assertThat(logs(id)).isEqualTo(before + 1);
            assertThat(replyOf(id)).isEqualTo("ok".equals(outcome(r.get(0))) ? "첫째 글" : kind == 1 ? null : "둘째 글");
        }
    }

    @Test
    @DisplayName("[23] 답글: 처리하는 동안 새 신고가 오면, 보지 못한 신고는 인정도 기각도 되지 않고, 내린 답글에 처리할 수 없는 신고가 남지 않는다")
    void replyReportWhileProcessing() throws Exception {
        Map<String, Integer> seenOutcomes = new TreeMap<>();
        for (int n = 1; n <= 40; n += 2) {
            long id = write(buy(n));
            reply(HIDER, id, "고객님 탓입니다", null, null);
            int late = n;   // 쓴 고객도 답글은 신고한다
            reportReply(n + 1, id);
            List<Long> seen = pending(id);
            int v = ver(id), kind = (n / 2) % 3;
            List<Object> r = together(List.of(() -> {
                byAdmin(APPROVER, () -> {
                    if (kind == 0) replies.write(id, v, "죄송합니다", "부적절", seen, APPROVER);
                    else if (kind == 1) replies.remove(id, v, "부적절", seen, APPROVER);
                    else replies.dismiss(id, v, seen, null, "문제없음", APPROVER);
                });
                return "ok";
            }, () -> { reportReply(late, id); return "ok"; }));
            String did = outcome(r.get(0)), came = outcome(r.get(1));
            seenOutcomes.merge(kind + " " + did + "/" + came, 1, Integer::sum);
            assertThat(did).isIn("ok", "REVIEW_STATE_CONFLICT");
            assertThat(came).isIn("ok", "REVIEW_NOT_FOUND");
            List<Long> done = jdbc.queryForList("SELECT REVIEW_REPORT_ID FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND REPORT_RESULT_CD <> 'PENDING'", Long.class, id);
            assertThat(done).as("화면에서 본 것만 처리된다").isEqualTo("ok".equals(did) ? seen : List.of());
            if (replyOf(id) == null) assertThat(pending(id)).as("내린 답글에 남은 신고").isEmpty();
            assertThat(statusOf(id)).isEqualTo("PUBLISHED");
        }
        System.out.println("[23] 답글 겹침 " + seenOutcomes);
    }

    @Test
    @DisplayName("[23] 답글: 신고가 남은 채 상품평이 지워지면(고객, 관리자) 처리할 수 없는 신고가 할 일 수에 남지 않는다. 30일 뒤에는 답글도 비워진다")
    void replyReportThenReviewDeleted() {
        long base = replyPending();
        Item a = buy(1), b = buy(2);
        buy(3);
        long mine = write(a), theirs = write(b);
        for (long id : List.of(mine, theirs)) { reply(HIDER, id, "고객님 탓입니다", null, null); reportReply(3, id); }
        assertThat(replyPending()).isEqualTo(base + 2);
        submits.delete(a.memberId, mine);
        byAdmin(APPROVER, () -> admin.delete(theirs, ver(theirs), "ABUSIVE", null, APPROVER));
        List<String> stuck = new ArrayList<>();
        for (long id : List.of(mine, theirs)) if (!pending(id).isEmpty()) {
            try { byAdmin(1, () -> replies.dismiss(id, ver(id), pending(id), null, "지운 상품평", 1)); } catch (BusinessException e) { stuck.add(statusOf(id) + " " + e.code()); }
        }
        System.out.println("[23] 지운 뒤 처리할 수 없는 답글 신고 " + stuck + ", 할 일 수 " + base + " → " + replyPending());
        clock.set(NOW.plusDays(31));
        retention.purge();
        assertThat(replyOf(mine)).isNull();
        assertThat(violations(NOW.plusDays(31))).isEmpty();
        assertThat(replyPending()).as("할 일 수").isEqualTo(base);
    }

    @Test
    @DisplayName("[23] 답글: 쓴 회원이 탈퇴해도 답글은 남고, 신고한 회원이 탈퇴하면 그 신고만 없어진다. 숨긴 상품평의 답글은 고객에게 보이지 않는다")
    void replyWithdrawAndHide() {
        Item a = buy(1);
        for (int i = 2; i <= 4; i++) buy(i);
        long id = write(a);
        reply(HIDER, id, "고맙습니다", null, null);
        reportReply(1, id); reportReply(2, id); reportReply(3, id);
        withdraw(BASE + 2, () -> {});
        assertThat(pending(id)).hasSize(2);
        withdraw(a.memberId, () -> {});
        assertThat(pending(id)).hasSize(1);
        assertThat(replyOf(id)).isEqualTo("고맙습니다");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND CREATED_BY IN (?, ?)", Integer.class, id, "" + (BASE + 1), "" + (BASE + 2))).isZero();
        byAdmin(APPROVER, () -> replies.dismiss(id, ver(id), pending(id), null, "문제없음", APPROVER));
        byAdmin(HIDER, () -> admin.hide(id, ver(id), "OTHER", "다른 상품 이야기", HIDER));
        assertThat(queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 30).items()).noneMatch(x -> x.reviewId() == id);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> reportReply(4, id));
        assertThat(violations(NOW)).isEmpty();
    }

    // ---- 자료 (18번의 도우미와 같다)

    @BeforeEach
    void rows() {
        clock.set(NOW);
        clean();
        // 테스트 데이터에 미리 든 상품평을 시험하는 동안만 치운다 (다른 상품으로 옮긴다. clean()이 되돌린다)
        Long seedStyle = jdbc.queryForObject("SELECT STYLE_ID FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = 1", Long.class);
        jdbc.update("UPDATE PRM_REVIEW r JOIN (SELECT c.STYLE_ID, c.STYLE_COLOR_ID, k.SKU_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID"
                + " WHERE s.ORIGINAL_STYLE_ID IS NULL AND s.STYLE_ID <> ? ORDER BY s.STYLE_ID DESC, k.SKU_ID LIMIT 1) o"
                + " SET r.STYLE_ID = o.STYLE_ID, r.STYLE_COLOR_ID = o.STYLE_COLOR_ID, r.SKU_ID = o.SKU_ID, r.REVIEW_GROUP_STYLE_ID = o.STYLE_ID WHERE r.ORDER_ITEM_ID <= ? AND r.REVIEW_GROUP_STYLE_ID = ?", seedStyle, BASE, seedStyle);
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = 1", String.class);
        for (long m = BASE + 1; m <= BASE + 45; m++) {
            clone("MBR_MEMBER", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + m, "MEMBER_NO", "'M" + (1_000_000_000L + m) + "'", "ANALYTICS_IDENTIFIER_VAL", "'" + UUID.randomUUID() + "'",
                    "CI_HASH", "UNHEX(SHA2('rv-ci-" + m + "', 256))"));
            clone("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + m, "EMAIL_HASH", "UNHEX(SHA2('rv-em-" + m + "', 256))",
                    "MOBILE_PHONE_NUMBER_HASH", "UNHEX(SHA2('rv-ph-" + m + "', 256))", "NICKNAME_NM", "'rv" + m + "'", "DEFAULT_DELIVERY_ADDRESS_ID", "NULL"));
        }
    }

    @AfterEach
    void clean() {
        Hook.clear();
        jdbc.update("UPDATE PRM_REVIEW r JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID JOIN PRD_STYLE s ON s.STYLE_ID = i.STYLE_ID JOIN PRD_SKU k ON k.SKU_ID = i.SKU_ID SET r.STYLE_ID = i.STYLE_ID, r.STYLE_COLOR_ID = k.STYLE_COLOR_ID, r.SKU_ID = i.SKU_ID, r.REVIEW_GROUP_STYLE_ID = COALESCE(s.ORIGINAL_STYLE_ID, s.STYLE_ID) WHERE r.ORDER_ITEM_ID <= ?", BASE);
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET REVIEW_CNT = 0, REVIEW_AVERAGE_RATING_VAL = NULL, SIZE_FEEDBACK_SMALL_CNT = 0, SIZE_FEEDBACK_TRUE_TO_SIZE_CNT = 0, SIZE_FEEDBACK_LARGE_CNT = 0, REVIEW_CACHE_UPDATED_AT = NULL");
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '30' WHERE CODE_CD = 'REVIEW_HELPFUL_BURST_MEMBER_CNT'");
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '100' WHERE CODE_CD = 'REVIEW_HELPFUL_DAILY_LIMIT'");
        String mine = "(SELECT REVIEW_ID FROM (SELECT REVIEW_ID FROM PRM_REVIEW WHERE ORDER_ITEM_ID > " + BASE + ") x)";
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND TARGET_ROW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_REPORT WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_HELPFUL WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_MEDIA WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_REVIEW_WRITER_SNAPSHOT WHERE REVIEW_ID IN " + mine);
        jdbc.update("UPDATE PRM_REVIEW SET CURRENT_REVIEW_MODERATION_ID = NULL, REVIEW_STATUS_CD = 'DELETED_BY_WRITER', CONTENT_PURGE_DUE_AT = COALESCE(CONTENT_PURGE_DUE_AT, NOW(6)) WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID IN " + mine);
        jdbc.update("UPDATE PRM_REVIEW_REWARD SET REPLACED_REVIEW_REWARD_ID = NULL WHERE REVIEW_ID IN " + mine);   // 적립이 생긴 뒤 (PM-201 A, 18번)
        jdbc.update("DELETE FROM PRM_REVIEW_REWARD WHERE REVIEW_ID IN " + mine);
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ? AND ORIGINAL_POINT_LEDGER_ID IS NOT NULL", BASE);
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ?", BASE);
        jdbc.update("DELETE FROM PRM_REVIEW WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID > ?", BASE);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", BASE);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD LIKE 'PRM_REVIEW%'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'PRM_REVIEW%')");
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'N' WHERE CODE_CD = 'REVIEW_HELPFUL_GUARD_YN'");
        codes.reload();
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
    private Item buy(int n) {
        long id = BASE + n, member = BASE + n;
        String no = "20261128-RV" + String.format("%04d", 2222 + n).replace('0', 'A').replace('1', 'B');
        clone("ORD_ORDER", "ORDER_ID = 1", Map.of("ORDER_ID", "" + id, "ORDER_NO", "'" + no + "'", "MEMBER_ID", "" + member, "ORDER_REQUEST_KEY_VAL", "'review-test-" + id + "'"));
        clone("ORD_ORDER_ITEM", "ORDER_ITEM_ID = 1", Map.of("ORDER_ITEM_ID", "" + id, "ORDER_ID", "" + id, "ORDER_ITEM_NO", "'" + no + "-01'"));
        String at = "'" + DELIVERED.toString().replace('T', ' ') + ":00'";
        clone("ORD_ORDER_ITEM_DETAIL", "ORDER_ITEM_ID = 1", Map.of("ORDER_ITEM_ID", "" + id, "DELIVERED_AT", at, "PURCHASE_CONFIRMED_AT", at, "FINAL_STATUS_REACHED_AT", at));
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
            return new MockMultipartFile("photos", "a.jpg", "image/jpeg", PhotoSanitizerTest.bytes(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpeg"));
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

}
