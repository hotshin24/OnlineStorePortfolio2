package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.MediaUsageJobs;
import com.shop.product.service.MediaUsageService;
import com.shop.product.service.MediaUsageService.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 사진을 쇼핑몰 밖에 쓴 기록 (PC-405 A). 실제 MySQL. 상품 사진 1장과 마케팅 동의가 있는 상품평 사진 1 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MediaUsageTest.Clocks.class})
class MediaUsageTest {

    static final long A = 7, REVIEW_PHOTO = 1;
    static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 5, 8, 30);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(ZoneId.of("Asia/Seoul")).toInstant()); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock usageClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired MediaUsageService service;
    @Autowired MediaUsageJobs jobs;
    @Autowired PlatformTransactionManager tm;
    @Autowired MockMvc mvc;
    List<Map<String, Object>> kept;
    long media, maxRun, maxSend, reviewId;
    Map<String, Object> mediaBefore, photoBefore;

    @BeforeEach
    void start() {
        clock.set(NOW);
        kept = jdbc.queryForList("SELECT * FROM PRD_STYLE_MEDIA_USAGE");
        jdbc.update("DELETE FROM PRD_STYLE_MEDIA_USAGE");
        media = jdbc.queryForObject("SELECT MIN(STYLE_MEDIA_ID) FROM PRD_STYLE_MEDIA WHERE FILE_REVIEW_STATUS_CD = 'PASSED' AND DELETED_AT IS NULL AND USAGE_STOPPED_AT IS NULL", Long.class);
        mediaBefore = jdbc.queryForMap("SELECT USAGE_VALID_FROM_AT, USAGE_VALID_TO_AT FROM PRD_STYLE_MEDIA WHERE STYLE_MEDIA_ID = ?", media);
        jdbc.update("UPDATE PRD_STYLE_MEDIA SET USAGE_VALID_FROM_AT = NULL, USAGE_VALID_TO_AT = NULL WHERE STYLE_MEDIA_ID = ?", media);
        reviewId = jdbc.queryForObject("SELECT REVIEW_ID FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", Long.class, REVIEW_PHOTO);
        photoBefore = jdbc.queryForMap("SELECT MARKETING_USE_CONSENT_YN, MARKETING_USE_CONSENTED_AT, MARKETING_USE_REVOKED_AT FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", REVIEW_PHOTO);
        maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        maxSend = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM PRD_STYLE_MEDIA_USAGE");
        for (Map<String, Object> r : kept)
            jdbc.update("INSERT INTO PRD_STYLE_MEDIA_USAGE (" + String.join(", ", r.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(r.size(), "?")) + ")", r.values().toArray());
        jdbc.update("UPDATE PRD_STYLE_MEDIA SET USAGE_VALID_FROM_AT = ?, USAGE_VALID_TO_AT = ? WHERE STYLE_MEDIA_ID = ?", mediaBefore.get("USAGE_VALID_FROM_AT"), mediaBefore.get("USAGE_VALID_TO_AT"), media);
        jdbc.update("UPDATE PRM_REVIEW_MEDIA SET MARKETING_USE_CONSENT_YN = ?, MARKETING_USE_CONSENTED_AT = ?, MARKETING_USE_REVOKED_AT = ? WHERE REVIEW_MEDIA_ID = ?",
                photoBefore.get("MARKETING_USE_CONSENT_YN"), photoBefore.get("MARKETING_USE_CONSENTED_AT"), photoBefore.get("MARKETING_USE_REVOKED_AT"), REVIEW_PHOTO);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRD_STYLE_MEDIA_USAGE'");
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    private static <T> T as(long who, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(who), s::get);
    }

    private static void run(Runnable r) {
        as(A, () -> { r.run(); return null; });
    }

    private static void fails(ErrorCode code, Runnable r) {
        assertThatThrownBy(() -> run(r)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    private static Input input(Long style, Long review, LocalDateTime from, LocalDateTime to, LocalDateTime start, LocalDateTime end, Integer ver) {
        return new Input(style, review, "OWNED_SNS", "INSTAGRAM", "FEED", null, "국내 인스타그램만, 원본을 고치지 않음", from, to, start, end, "https://example.com/p", "겨울 코트", ver);
    }

    private long plan(Long style, Long review, LocalDateTime to, LocalDateTime end) {
        return as(A, () -> service.create(input(style, review, NOW.minusDays(10), to, NOW.minusHours(1), end, null), A));
    }

    private long posted(Long style, Long review, LocalDateTime to, LocalDateTime end) {
        long id = plan(style, review, to, end);
        run(() -> service.post(id, new PostInput(NOW.minusMinutes(5), "post-" + id, "https://www.instagram.com/p/" + id, 0), A));
        return id;
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT * FROM PRD_STYLE_MEDIA_USAGE WHERE STYLE_MEDIA_USAGE_ID = ?", id);
    }

    private String state(long id) {
        return (String) row(id).get("USAGE_STATUS_CD");
    }

    private int ver(long id) {
        return ((Number) row(id).get("ROW_VER")).intValue();
    }

    private void job(LocalDateTime at) {
        clock.set(at);
        assertThat(jobs.run().batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    private int alerts(String reason) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE ?", Integer.class, maxSend, "%:" + reason + ":%");
    }

    /** 이 게시 기록 하나의 알림. 전체를 세면 시험 자료의 다른 콘텐츠가 같은 날 끝나는 것까지 센다 */
    private int alerts(String reason, long usageId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE ?", Integer.class, maxSend, "%:" + reason + ":" + usageId + "-%");
    }

    @Test
    @DisplayName("예정 → 올림 → 내림 요청 → 내린 것 확인. 내린 때와 근거가 없거나 올리기 전이면 끝나지 않는다")
    void flow() {
        long id = posted(media, null, NOW.plusDays(60), NOW.plusDays(20));
        assertThat(state(id)).isEqualTo("POSTED");
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> service.confirmTakenDown(id, new TakenDownInput(NOW.minusHours(1), "SCHEDULE_END", "앱에서 봄", ver(id)), A));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> service.confirmTakenDown(id, new TakenDownInput(NOW, "SCHEDULE_END", " ", ver(id)), A));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> service.confirmTakenDown(id, new TakenDownInput(NOW, null, "앱에서 봄", ver(id)), A));
        run(() -> service.requestTakedown(id, ver(id), "WRONG_CONTENT", A));
        run(() -> service.confirmTakenDown(id, new TakenDownInput(NOW, null, "앱에서 게시물이 없는 것을 봄", ver(id)), A));
        assertThat(row(id)).containsEntry("USAGE_STATUS_CD", "ENDED").containsEntry("TAKEDOWN_REASON_CD", "WRONG_CONTENT").containsEntry("TAKEN_DOWN_CONFIRMED_BY_ADMIN_USER_ID", A);
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> service.requestTakedown(id, ver(id), "WRONG_CONTENT", A));
        assertThat(service.detail(id)).containsEntry("status", "ENDED").containsEntry("actions", List.of());
        assertThat(service.search(new Search(null, null, "ENDED", null, "STYLE", null, null, null, 0, 10), List.of(-1L)).totalCnt()).isEqualTo(1);
        assertThat(service.search(new Search(null, null, null, null, null, null, null, null, 0, 10), List.of()).totalCnt()).as("맡은 브랜드가 없으면 비어 있다").isZero();
    }

    @Test
    @DisplayName("끝난 계약으로는 올리지 못한다. 매체의 계약과 사진 자체의 기한 가운데 먼저 끝나는 것을 본다")
    void expiredRights() {
        long id = plan(media, null, NOW.plusDays(1), null);
        clock.set(NOW.plusDays(2));
        fails(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, () -> service.post(id, new PostInput(null, null, null, 0), A));
        fails(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, () -> service.post(id, new PostInput(NOW, null, null, 0), A));   // 올린 때를 앞당겨 적어도
        clock.set(NOW);
        jdbc.update("UPDATE PRD_STYLE_MEDIA SET USAGE_VALID_TO_AT = ? WHERE STYLE_MEDIA_ID = ?", NOW.minusMinutes(1), media);
        fails(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, () -> service.post(id, new PostInput(null, null, null, 0), A));
        jdbc.update("UPDATE PRD_STYLE_MEDIA SET USAGE_VALID_TO_AT = NULL WHERE STYLE_MEDIA_ID = ?", media);
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> service.create(input(media, null, NOW, NOW.plusDays(10), NOW, NOW.plusDays(11), null), A));
        fails(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, () -> service.create(input(media, null, NOW, null, NOW.minusDays(1), null, null), A));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> service.create(input(media, REVIEW_PHOTO, NOW, null, NOW, null, null), A));
        fails(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, () -> service.create(input(999_999L, null, NOW, null, NOW, null, null), A));
        assertThat(state(id)).isEqualTo("PLANNED");
    }

    @Test
    @DisplayName("동의를 거두면 예정은 취소되고, 게시 중은 계약이 그 시각에 끝나고 내림 요청이 된다. 다시 올릴 수 없고 상품 사진은 그대로다")
    void withdrawConsent() {
        long planned = plan(null, REVIEW_PHOTO, null, null), open = posted(null, REVIEW_PHOTO, null, null), other = posted(media, null, null, null);
        assertThatThrownBy(() -> service.withdrawReviewPhotos(List.of(REVIEW_PHOTO), NOW)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(withdraw()).isEqualTo(1);
        assertThat(List.of(state(planned), state(open), state(other))).containsExactly("CANCELED", "TAKEDOWN_REQUESTED", "POSTED");
        assertThat(row(open)).containsEntry("TAKEDOWN_REASON_CD", "RIGHTS_WITHDRAWN").containsEntry("RIGHTS_END_AT", NOW);
        fails(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, () -> service.create(input(null, REVIEW_PHOTO, NOW, null, NOW, null, null), A));
        assertThat(withdraw()).as("두 번 불러도 같다").isEqualTo(1);
        run(() -> service.confirmTakenDown(open, new TakenDownInput(NOW, "SCHEDULE_END", "앱에서 봄", ver(open)), A));
        assertThat(row(open)).as("고객이 거둔 까닭은 덮지 않는다").containsEntry("TAKEDOWN_REASON_CD", "RIGHTS_WITHDRAWN");
    }

    /** 상품평 서버와 같은 순서: 상품평 행을 잠그고, 동의를 끄고, 게시 기록을 거둔다 */
    private int withdraw() {
        return Objects.requireNonNull(as(A, () -> new TransactionTemplate(tm).execute(s -> {
            jdbc.queryForList("SELECT REVIEW_ID FROM PRM_REVIEW WHERE REVIEW_ID = ? FOR UPDATE", reviewId);
            jdbc.update("UPDATE PRM_REVIEW_MEDIA SET MARKETING_USE_CONSENT_YN = 'N', MARKETING_USE_REVOKED_AT = ? WHERE REVIEW_MEDIA_ID = ?", NOW, REVIEW_PHOTO);
            return service.withdrawReviewPhotos(List.of(REVIEW_PHOTO), NOW);
        })));
    }

    @RepeatedTest(10)
    @DisplayName("동의를 거두는 것과 올리는 것이 겹쳐도, 끝난 뒤에 게시 중으로 남는 기록은 없다")
    void withdrawWhilePosting() throws Exception {
        long id = plan(null, REVIEW_PHOTO, null, null);
        CyclicBarrier go = new CyclicBarrier(2);
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            Future<?> a = ex.submit(() -> { go.await(); return withdraw(); });
            Future<?> b = ex.submit(() -> {
                go.await();
                try {
                    run(() -> service.post(id, new PostInput(NOW, "x" + id, null, 0), A));
                } catch (BusinessException | org.springframework.dao.OptimisticLockingFailureException | com.shop.common.persistence.RowVersionConflictException e) {
                    return e.getClass().getSimpleName();
                }
                return "OK";
            });
            a.get(30, TimeUnit.SECONDS);
            b.get(30, TimeUnit.SECONDS);
        }
        assertThat(state(id)).isIn("CANCELED", "TAKEDOWN_REQUESTED");
    }

    @Test
    @DisplayName("같은 행 버전으로 내림 요청 두 건이 겹치면 한 건만 반영하고 나머지는 버전 충돌이다")
    void concurrentTakedownRequests() throws Exception {
        long id = posted(media, null, null, null);
        int version = ver(id);
        CyclicBarrier go = new CyclicBarrier(2);
        java.util.concurrent.Callable<String> request = () -> {
            go.await(10, TimeUnit.SECONDS);
            try {
                run(() -> service.requestTakedown(id, version, "SCHEDULE_END", A));
                return "OK";
            } catch (com.shop.common.persistence.RowVersionConflictException e) { return "CONFLICT"; }
        };
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            var first = ex.submit(request);
            var second = ex.submit(request);
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", "CONFLICT");
        }
        assertThat(state(id)).isEqualTo("TAKEDOWN_REQUESTED");
        assertThat(ver(id)).isEqualTo(version + 1);
    }

    @Test
    @DisplayName("매일 작업: 끝난 것은 내림 요청, 곧 끝나는 것은 한 번만 알림. 계약을 늘리면 끝나기 전에 다시 알린다")
    void daily() {
        long rights = posted(media, null, NOW.plusDays(40), null), plan = posted(media, null, NOW.plusDays(200), NOW.plusDays(3)), far = posted(media, null, null, null);
        job(NOW);
        assertThat(alerts("USAGE_EXPIRING", rights)).isZero();
        job(NOW.plusDays(12));
        int first = alerts("USAGE_EXPIRING", rights);
        assertThat(first).isPositive();
        assertThat(List.of(state(rights), state(plan), state(far))).containsExactly("POSTED", "TAKEDOWN_REQUESTED", "POSTED");
        assertThat(row(plan)).containsEntry("TAKEDOWN_REASON_CD", "SCHEDULE_END");
        job(NOW.plusDays(13));
        assertThat(alerts("USAGE_EXPIRING", rights)).as("두 번 알리지 않는다").isEqualTo(first);

        run(() -> service.update(rights, input(null, null, null, NOW.plusDays(80), null, null, ver(rights)), A));
        job(NOW.plusDays(41));
        assertThat(state(rights)).as("늘린 계약").isEqualTo("POSTED");
        job(NOW.plusDays(55));
        assertThat(alerts("USAGE_EXPIRING", rights)).as("새 끝을 다시 알린다").isEqualTo(first * 2);
        job(NOW.plusDays(80));
        assertThat(row(rights)).containsEntry("USAGE_STATUS_CD", "TAKEDOWN_REQUESTED").containsEntry("TAKEDOWN_REASON_CD", "ALLOWED_PERIOD_END");
        assertThat(alerts("TAKEDOWN_NEEDED")).isPositive();
        var page = service.search(new Search(null, null, null, null, null, "EXPIRED_OPEN", null, null, 0, 10), List.of(-1L));
        assertThat(page.totalCnt()).isEqualTo(1);
        assertThat(page.counts()).containsEntry("EXPIRED_OPEN", 1).containsEntry("PLAN_PASSED", 1);
    }

    @Test
    @DisplayName("내린 뒤 6개월이 지난 기록만 지운다. 아직 내리지 않은 것은 남는다")
    void retention() {
        long ended = posted(media, null, null, null), canceled = plan(media, null, null, null), open = posted(media, null, null, null);
        run(() -> service.confirmTakenDown(ended, new TakenDownInput(NOW, "SCHEDULE_END", "앱에서 봄", ver(ended)), A));
        run(() -> service.cancel(canceled, ver(canceled), "쓰지 않음", A));
        job(NOW.plusMonths(6).minusDays(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_MEDIA_USAGE", Integer.class)).isEqualTo(3);
        job(NOW.plusMonths(6).plusDays(1));
        assertThat(jdbc.queryForList("SELECT STYLE_MEDIA_USAGE_ID FROM PRD_STYLE_MEDIA_USAGE", Long.class)).containsExactly(open);
    }

    @Test
    @DisplayName("올린 뒤에는 용도와 사용처를 바꿀 수 없고, 같은 게시물을 두 번 적을 수 없고, 로그인하지 않으면 볼 수 없다")
    void guards() throws Exception {
        long a = posted(media, null, null, null), b = plan(media, null, null, null);
        run(() -> service.update(a, new Input(null, null, "PAID_AD", "YOUTUBE", "BANNER", null, "넓힌 계약", null, NOW.plusDays(9), null, null, null, null, ver(a)), A));
        assertThat(row(a)).containsEntry("USAGE_CHANNEL_CD", "INSTAGRAM").containsEntry("USAGE_PURPOSE_CD", "OWNED_SNS").containsEntry("RIGHTS_SCOPE_DESC", "넓힌 계약");
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> service.post(b, new PostInput(NOW, "post-" + a, null, 0), A));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> service.post(b, new PostInput(NOW, "p2", "http://example.com", 0), A));
        assertThat(state(b)).isEqualTo("PLANNED");
        mvc.perform(get("/api/admin/media-usages")).andExpect(status().isUnauthorized());
    }
}
