package com.shop.review;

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
import org.springframework.mock.web.MockMultipartFile;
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

/**
 * 상품평 서버의 흐름을 실제 MySQL로 본다. 23번의 기대값과는 따로 만든 것이다.
 * 테스트 데이터의 주문 1(회원 1, 배송 완료)을 본떠 회원 10명과 배송 완료된 주문 상품을 만들고, 끝나면 만든 행만 지운다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ReviewFlowTest.Clocks.class})
class ReviewFlowTest {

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

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock reviewClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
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

    String styleNo;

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
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", BASE);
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
        clone("DLV_SHIPMENT_WAYBILL_ITEM", "SHIPMENT_WAYBILL_ID = 1 AND SHIPMENT_REQUEST_ITEM_ID = 1", Map.of("SHIPMENT_REQUEST_ITEM_ID", "" + id, "STOCK_COMMITMENT_ID", "NULL"));
        return new Item(member, id, no, no + "-01");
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

    private String status(long reviewId) {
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

    @Test
    @DisplayName("쓰기: 사본과 첫 이력이 남고 목록에 나온다. 두 번째는 거절, 고치면 덮어쓰고, 지우면 끝 상태라 다시 쓸 수 없다")
    void writeEditDelete() {
        Item i = buy(1);
        WritablePage w = queries.writable(i.memberId, i.orderNo, null, null);
        assertThat(w.items()).hasSize(1);
        assertThat(w.written()).isEmpty();
        assertThat(queries.writable(i.memberId, null, null, null).totalCount()).isEqualTo(1);

        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, new Input(4, "SMALL", Map.of("THICKNESS", "THICK"), GOOD, List.of()), List.of());
        MyReview m = mine(i, id);
        assertThat(m.rating()).isEqualTo(4);
        assertThat(m.detailRatings()).containsExactly(Map.entry("THICKNESS", "THICK"));
        assertThat(m.colorName()).isNotBlank();
        assertThat(jdbc.queryForList("SELECT AFTER_STATUS_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND TARGET_ROW_ID = ?", String.class, id)).containsExactly("PUBLISHED");
        assertThat(queries.writable(i.memberId, i.orderNo, null, null).written()).extracting(Written::reviewId).containsExactly(id);
        refused(ErrorCode.REVIEW_ALREADY_WRITTEN, () -> write(i));
        refused(ErrorCode.REVIEW_INPUT_INVALID, () -> submits.edit(i.memberId, id, 0, new Input(4, "SMALL", Map.of("THICKNESS", "VERY"), GOOD, List.of()), List.of(), List.of()));

        submits.edit(i.memberId, id, 0, input(2, "빨고 나니 조금 줄었어요 아쉽네요"), List.of(), List.of());
        assertThat(mine(i, id).rating()).isEqualTo(2);
        assertThatThrownBy(() -> submits.edit(i.memberId, id, 0, input(3, GOOD), List.of(), List.of())).isInstanceOf(RowVersionConflictException.class);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> submits.edit(BASE + 2, id, 1, input(3, GOOD), List.of(), List.of()));

        submits.delete(i.memberId, id);
        submits.delete(i.memberId, id);
        assertThat(status(id)).isEqualTo("DELETED_BY_WRITER");
        refused(ErrorCode.REVIEW_ALREADY_WRITTEN, () -> write(i));
    }

    @Test
    @DisplayName("90일: 끝나는 시각 전에는 쓰고 고치고, 지난 뒤에는 거절하지만 지우기와 신고와 이의는 된다")
    void period() {
        Item a = buy(1), b = buy(2);
        clock.set(DELIVERED.plusDays(90).minusSeconds(1));
        long id = write(a);
        clock.set(DELIVERED.plusDays(90).plusSeconds(1));
        refused(ErrorCode.REVIEW_PERIOD_ENDED, () -> write(b));
        refused(ErrorCode.REVIEW_PERIOD_ENDED, () -> submits.edit(a.memberId, id, 0, input(1, GOOD), List.of(), List.of()));
        assertThat(queries.writable(b.memberId, null, null, null).items()).isEmpty();
        report(3, id, null);
        admin.hide(id, ver(id), "ABUSIVE", null, HIDER);
        objections.object(a.memberId, id, null, "욕설이 없습니다");
        submits.delete(a.memberId, id);
        assertThat(rounds(id)).containsExactly("ABUSIVE/CLOSED_BY_WRITER_DELETION");
    }

    @Test
    @DisplayName("글에 전화번호 모양이 있으면 저장하되 숨긴다. 목록에는 나오지 않고 쓴 사람은 까닭을 본다")
    void personalInfo() {
        Item i = buy(1);
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, "문의는 010-1234-5678 로 주세요 좋아요"), List.of());
        MyReview m = mine(i, id);
        assertThat(m.status()).isEqualTo("HIDDEN");
        assertThat(rounds(id)).containsExactly("PERSONAL_INFO_EXPOSED/ACTIVE");
        assertThat(queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 10).items()).extracting(ListedReview::reviewId).doesNotContain(id);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> report(2, id, null));
    }

    @Test
    @DisplayName("사진: 새 그림으로 저장되고, 남기지 않은 사진은 바로 막히고 파일과 행이 지워진다. 상품평을 지우면 모두 파기된다")
    void photoLifecycle() {
        Item i = buy(1);
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, new Input(5, "TRUE_TO_SIZE", Map.of(), GOOD, List.of(true, false)), List.of(photo(300, 400), photo(200, 200)));
        List<MyPhoto> p = mine(i, id).photos();
        assertThat(p).extracting(MyPhoto::marketingUse).containsExactly(true, false);
        long first = p.get(0).mediaId(), second = p.get(1).mediaId();
        String file = jdbc.queryForObject("SELECT FILE_URL FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", String.class, first);
        assertThat(photos.read(photos.requirePublic(id, first))).startsWith(0xFF, 0xD8);
        assertThat(queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, true, null, 10).items()).extracting(ListedReview::reviewId).contains(id);

        submits.edit(i.memberId, id, ver(id), new Input(5, "TRUE_TO_SIZE", Map.of(), GOOD, List.of(false)), List.of(second), List.of(photo(100, 100)));
        assertThat(mine(i, id).photos()).hasSize(2).extracting(MyPhoto::mediaId).startsWith(second).doesNotContain(first);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> photos.requirePublic(id, first));
        assertThatThrownBy(() -> storage.read(file)).as("파일도 지워짐").isInstanceOf(Exception.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", Integer.class, first)).isZero();
        refused(ErrorCode.REVIEW_PHOTO_INVALID, () -> submits.edit(i.memberId, id, ver(id), input(5, GOOD), mine(i, id).photos().stream().map(MyPhoto::mediaId).toList(),
                List.of(photo(10, 10), photo(10, 10), photo(10, 10), photo(10, 10))));

        submits.delete(i.memberId, id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_MEDIA WHERE REVIEW_ID = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT PHOTO_REVIEW_YN FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, id)).isEqualTo("N");
    }

    @Test
    @DisplayName("신고: 서로 다른 회원 5명이 되면 숨긴다. 같은 회원의 되풀이, 고치기 전 판의 신고, 허위 확정 3번인 회원의 신고는 세지 않는다")
    void reportCounting() {
        Item i = buy(1);
        long id = write(i);
        refused(ErrorCode.REVIEW_SELF_REACTION, () -> report(1, id, null));
        for (int m = 2; m <= 5; m++) report(m, id, null);
        refused(ErrorCode.REVIEW_ALREADY_REPORTED, () -> report(2, id, null));
        assertThat(status(id)).isEqualTo("PUBLISHED");

        submits.edit(i.memberId, id, ver(id), input(5, GOOD + " 추천"), List.of(), List.of());
        assertThat(jdbc.queryForObject("SELECT OPEN_REPORT_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", Integer.class, id)).isZero();
        report(6, id, null);
        assertThat(status(id)).as("고치기 전 신고 4건과 합치지 않음").isEqualTo("PUBLISHED");
        for (int m = 2; m <= 4; m++) report(m, id, null);
        assertThat(status(id)).isEqualTo("PUBLISHED");

        // 회원 7은 다른 글 셋에서 고의적인 허위로 확정됨
        for (int n = 2; n <= 4; n++) {
            long other = write(buy(n));
            report(7, other, null);
            admin.dismissReports(other, ver(other), "BODY", null, pending(other), pending(other), "없는 일을 적은 신고", HIDER);
        }
        report(7, id, null);
        assertThat(status(id)).as("허위 3번인 회원은 기록만 남음").isEqualTo("PUBLISHED");
        List<Map<String, Object>> seen = list(adminQueries.detail(id, ROOT, List.of()).body(), "reports");
        assertThat(seen).filteredOn(x -> Boolean.TRUE.equals(x.get("counted"))).hasSize(4);
        assertThat(seen).extracting(x -> x.get("notCountedReason")).contains("FALSE_REPORTER", "OLD_VERSION");

        report(8, id, null);
        assertThat(status(id)).isEqualTo("HIDDEN");
        assertThat(rounds(id)).containsExactly("REPORT_ACCUMULATED/ACTIVE");
    }

    @Test
    @DisplayName("동시에: 여섯 명이 한꺼번에 신고해도 교착 없이 모두 남고 한 번만 숨긴다. 같은 상품평을 두 번 눌러 써도 하나만 생긴다")
    void concurrent() throws Exception {
        Item i = buy(1);
        List<Callable<Object>> twice = List.of(() -> write(i), () -> write(i));
        List<Object> written = together(twice);
        assertThat(written).filteredOn(Long.class::isInstance).hasSize(1);
        assertThat(written).filteredOn(BusinessException.class::isInstance).singleElement().satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo(ErrorCode.REVIEW_ALREADY_WRITTEN));
        long id = (Long) written.stream().filter(Long.class::isInstance).findFirst().orElseThrow();

        List<Object> out = together(LongStream.rangeClosed(2, 7).<Callable<Object>>mapToObj(m -> () -> { report((int) m, id, null); return "ok"; }).toList());
        assertThat(rounds(id)).containsExactly("REPORT_ACCUMULATED/ACTIVE");
        assertThat(pending(id)).as("숨긴 뒤에 온 한 명은 이미 볼 수 없는 글이라 거절됨").hasSize(5);
        assertThat(out).filteredOn("ok"::equals).hasSize(5);
        assertThat(out).filteredOn(BusinessException.class::isInstance).hasSize(1);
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

    @Test
    @DisplayName("신고 기각: 처리 전 신고가 남으면 숨김 그대로, 모두 기각하면 다시 보인다. 신고를 인정하면 숨김이 굳는다")
    void dismissAndAccept() {
        long id = write(buy(1));
        for (int m = 2; m <= 6; m++) report(m, id, null);
        List<Long> all = pending(id);
        admin.dismissReports(id, ver(id), "BODY", null, all.subList(0, 2), List.of(), "상품에 관한 글임", HIDER);
        assertThat(status(id)).isEqualTo("HIDDEN");
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> admin.dismissReports(id, ver(id), "BODY", null, all, List.of(), "상품에 관한 글임", HIDER));
        admin.dismissReports(id, ver(id), "BODY", null, all.subList(2, 5), List.of(), "상품에 관한 글임", HIDER);
        assertThat(status(id)).isEqualTo("PUBLISHED");
        assertThat(rounds(id)).containsExactly("REPORT_ACCUMULATED/REPUBLISHED");

        long other = write(buy(2));
        report(3, other, null);
        report(4, other, null);
        List<Long> two = pending(other);
        admin.acceptReports(other, ver(other), "BODY", null, two.subList(0, 1), "ADVERTISEMENT", null, HIDER);
        assertThat(rounds(other)).containsExactly("ADVERTISEMENT/ACTIVE");
        admin.dismissReports(other, ver(other), "BODY", null, two.subList(1, 2), List.of(), "중복 신고", HIDER);
        assertThat(status(other)).as("인정한 숨김은 남은 신고를 기각해도 풀리지 않음").isEqualTo("HIDDEN");
    }

    @Test
    @DisplayName("이의: 숨긴 관리자와 신고를 인정한 관리자는 판단하지 못하고, 이의가 있는 동안 다른 단추로 끝낼 수 없다. 인정하면 본 신고를 함께 기각하고 다시 보인다")
    void objection() {
        Item i = buy(1);
        long id = write(i);
        for (int m = 2; m <= 6; m++) report(m, id, null);
        List<Long> all = pending(id);
        admin.acceptReports(id, ver(id), "BODY", null, all.subList(0, 1), "ABUSIVE", null, HIDER);
        objections.object(i.memberId, id, null, "사실만 적었습니다");
        refused(ErrorCode.REVIEW_OBJECTION_NOT_ALLOWED, () -> objections.object(i.memberId, id, null, "한 번 더"));
        refused(ErrorCode.REVIEW_OBJECTION_PENDING, () -> admin.republish(id, ver(id)));
        refused(ErrorCode.REVIEW_OBJECTION_PENDING, () -> admin.delete(id, ver(id), "ABUSIVE", null, ROOT));
        refused(ErrorCode.REVIEW_OBJECTION_PENDING, () -> admin.hide(id, ver(id), "UNRELATED", null, ROOT));
        long m = active(id, null);
        refused(ErrorCode.REVIEW_OBJECTION_SAME_ADMIN, () -> admin.judgeObjection(id, ver(id), m, modVer(m), true, null, all, HIDER));
        admin.judgeObjection(id, ver(id), m, modVer(m), true, null, all, APPROVER);
        assertThat(status(id)).isEqualTo("PUBLISHED");
        assertThat(pending(id)).isEmpty();
        assertThat(mine(i, id).status()).isEqualTo("PUBLISHED");

        admin.hide(id, ver(id), "UNRELATED", null, HIDER);
        clock.set(NOW.plusDays(90));
        refused(ErrorCode.REVIEW_OBJECTION_NOT_ALLOWED, () -> objections.object(i.memberId, id, null, "늦었습니다"));
        refused(ErrorCode.REVIEW_OBJECTION_NOT_ALLOWED, () -> objections.object(BASE + 1, write2(), null, "숨기지 않은 글"));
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

    @Test
    @DisplayName("다시 보이기 전에 남은 까닭을 다시 본다: 그사이 반품했으면 반품으로, 신고 5명이면 신고로 숨김을 잇고 한 번도 게시되지 않는다")
    void releaseChecksEverything() {
        Item i = buy(1);
        long id = write(i);
        admin.hide(id, ver(id), "ABUSIVE", null, HIDER);
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET RETURNED_QTY = 1, ORDER_ITEM_STATUS_CD = 'RETURNED', PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL WHERE ORDER_ITEM_ID = ?", i.orderItemId);
        refused(ErrorCode.REVIEW_HOLD_REMAINS, () -> admin.republish(id, ver(id)));
        objections.object(i.memberId, id, null, "욕이 아닙니다");
        long m = active(id, null);
        admin.judgeObjection(id, ver(id), m, modVer(m), true, null, List.of(), APPROVER);
        assertThat(rounds(id)).containsExactly("ABUSIVE/REPUBLISHED", "ORDER_RETURNED/ACTIVE");
        assertThat(status(id)).isEqualTo("HIDDEN");

        // 다른 사유로 대체된 숨김은 뒤의 까닭이 풀리면 되살아난다
        Item j = buy(2);
        long b = write(j);
        admin.hide(b, ver(b), "ADVERTISEMENT", null, HIDER);
        admin.startRights(b, null, ver(b), NOW.minusHours(3), "사진 속 사람이 본인이라고 전화함", HIDER);
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> admin.republish(b, ver(b)));
        admin.judgeRights(b, ver(b), active(b, null), false, "본인이 아님을 확인함", APPROVER);
        assertThat(rounds(b)).containsExactly("ADVERTISEMENT/SUPERSEDED", "RIGHTS_INFRINGEMENT_TEMP/REPUBLISHED", "ADVERTISEMENT/ACTIVE");
        admin.republish(b, ver(b));
        assertThat(status(b)).as("이어진 회차에서 판단했으므로 끝남").isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("권리침해: 최신순 목록에 안내 자리만 남고, 가린 동안 5명이 신고했어도 풀 때 신고로 잇는다. 사진을 지우기로 하면 바로 파기 예정이 된다")
    void rights() {
        Item i = buy(1);
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of(photo(50, 50)));
        long photo = mine(i, id).photos().getFirst().mediaId();
        for (int m = 2; m <= 5; m++) report(m, id, null);
        admin.startRights(id, null, ver(id), NOW.minusDays(1), "상호를 지워 달라는 이메일", HIDER);
        ListPage page = queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 20);
        ListedReview notice = page.items().stream().filter(x -> x.reviewId() == id).findFirst().orElseThrow();
        assertThat(notice.body()).isNull();
        assertThat(notice.rating()).isNull();
        assertThat(notice.photos()).isNullOrEmpty();
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> photos.requirePublic(id, photo));
        long m = active(id, null);
        admin.applicantNotified(id, m);
        jdbc.update("INSERT INTO PRM_REVIEW_REPORT (REVIEW_ID, REPORTER_MEMBER_ID, REPORTED_EDIT_CNT, REPORT_REASON_CD, REPORT_TARGET_CD, SALES_CHANNEL_CD, REPORT_RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 0, 'ABUSIVE', 'BODY', 'PC', 'PENDING', 'MEMBER', '6')", id, BASE + 6);
        objections.object(i.memberId, id, null, "제 가게 이름입니다");
        refused(ErrorCode.REVIEW_OBJECTION_PENDING, () -> admin.judgeRights(id, ver(id), m, false, "확인함", APPROVER));
        admin.judgeObjection(id, ver(id), m, modVer(m), true, null, List.of(), APPROVER);
        assertThat(rounds(id)).containsExactly("RIGHTS_INFRINGEMENT_TEMP/REPUBLISHED", "REPORT_ACCUMULATED/ACTIVE");
        assertThat(pending(id)).as("권리침해 이의를 인정한 것은 신고를 판단한 것이 아님").hasSize(5);

        admin.startRights(id, photo, ver(id), NOW.minusHours(1), "사진 속 얼굴이 본인임", HIDER);
        admin.judgeRights(id, ver(id), active(id, photo), true, "본인 사진을 허락 없이 올림", APPROVER);
        assertThat(jdbc.queryForObject("SELECT FILE_DELETE_DUE_AT FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", LocalDateTime.class, photo)).isEqualTo(NOW);
    }

    @Test
    @DisplayName("사진 신고 5명이면 그 사진만 가리고 글은 그대로다. 신고된 사진을 글쓴이가 빼면 막히기만 하고 30일 안에 신고가 처리되면 바로 파기된다")
    void photoReports() {
        Item i = buy(1);
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of(photo(50, 50), photo(60, 60)));
        long a = mine(i, id).photos().get(0).mediaId(), b = mine(i, id).photos().get(1).mediaId();
        for (int m = 2; m <= 6; m++) report(m, id, a);
        assertThat(status(id)).isEqualTo("PUBLISHED");
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> photos.requirePublic(id, a));
        assertThat(photos.requirePublic(id, b)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT FILE_DELETE_DUE_AT FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", LocalDateTime.class, a)).isEqualTo(NOW.plusDays(90));

        report(7, id, b);
        submits.edit(i.memberId, id, ver(id), input(5, GOOD), List.of(a), List.of());
        assertThat(jdbc.queryForMap("SELECT MEDIA_DISPLAY_STATUS_CD AS S, FILE_DELETE_DUE_AT AS D FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", b))
                .containsEntry("S", "REMOVED_BY_WRITER").containsEntry("D", NOW.plusDays(30));
        assertThat(mine(i, id).photos()).extracting(MyPhoto::mediaId).containsExactly(a);
        List<Long> ofB = jdbc.queryForList("SELECT REVIEW_REPORT_ID FROM PRM_REVIEW_REPORT WHERE REVIEW_MEDIA_ID = ?", Long.class, b);
        admin.dismissReports(id, ver(id), "MEDIA", b, ofB, List.of(), "문제없는 사진", HIDER);
        assertThat(jdbc.queryForObject("SELECT FILE_DELETE_DUE_AT FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", LocalDateTime.class, b)).isEqualTo(NOW);

        List<Long> ofA = jdbc.queryForList("SELECT REVIEW_REPORT_ID FROM PRM_REVIEW_REPORT WHERE REVIEW_MEDIA_ID = ?", Long.class, a);
        admin.dismissReports(id, ver(id), "MEDIA", a, ofA, List.of(), "문제없는 사진", HIDER);
        assertThat(photos.requirePublic(id, a)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT FILE_DELETE_DUE_AT FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", LocalDateTime.class, a)).isNull();
    }

    @Test
    @DisplayName("더 보기: 네 정렬 모두 쪽 사이에 도움돼요 수가 바뀌어도 모든 글이 한 번씩 나온다")
    void paging() {
        Set<Long> all = new HashSet<>();
        for (int n = 1; n <= 7; n++) {
            Item i = buy(n);
            clock.set(NOW.plusMinutes(n / 3));
            all.add(submits.write(i.memberId, i.orderNo, i.orderItemNo, input(1 + n % 5, GOOD), List.of()));
        }
        for (Sort sort : Sort.values()) {
            List<Long> shown = new ArrayList<>();
            String cursor = null;
            int guard = 0;
            do {
                ListPage p = queries.list(SalesChannel.PC, styleNo, sort, null, null, false, cursor, 2);
                p.items().forEach(x -> shown.add(x.reviewId()));
                cursor = p.nextCursor();
                jdbc.update("UPDATE PRM_REVIEW SET HELPFUL_CNT = FLOOR(RAND() * 9) WHERE ORDER_ITEM_ID > ?", BASE);
            } while (cursor != null && guard++ < 50);
            assertThat(shown).as(sort.name()).doesNotHaveDuplicates().containsAll(all);
        }
    }

    @Test
    @DisplayName("관리자 목록과 상세: 조건과 정렬이 모두 돌고, 고친 뒤에도 신고된 글이 맨 위이며, 담당 브랜드 밖의 글은 나오지 않는다")
    void adminQueries() {
        Item i = buy(1);
        long first = write(i), later = write(buy(2));
        report(3, later, null);
        clock.set(NOW.plusHours(1));
        report(3, first, null);
        submits.edit(i.memberId, first, ver(first), input(5, GOOD + " 추천"), List.of(), List.of());
        report(4, first, null);
        Search open = new Search(null, null, null, null, null, null, true, "BODY", false, false, null, "OLDEST_REPORT", 1, 10);
        List<Map<String, Object>> rows = adminQueries.list(open, List.of(-1L)).items();
        assertThat(rows).extracting(x -> x.get("reviewId")).containsSubsequence(first, later);
        assertThat(rows.getFirst()).containsEntry("priorityReview", true).containsEntry("countedMembers", 1).doesNotContainKeys("memberNo", "memberId");
        for (String sort : List.of("NEW", "OLDEST_OBJECTION", "TEMP_MEASURE_END"))
            assertThat(adminQueries.list(new Search("PUBLISHED", null, 5, styleNo, null, null, false, null, false, false, null, sort, 1, 10), List.of(-1L)).totalCnt()).isGreaterThanOrEqualTo(2);
        assertThat(adminQueries.list(open, List.of(999L)).items()).isEmpty();
        assertThat(adminQueries.counts(List.of(-1L))).containsKeys("reportPending", "tempMeasureOverdue");

        admin.hide(first, ver(first), "OTHER", "다른 상품 이야기", HIDER);
        objections.object(i.memberId, first, null, "이 상품 이야기입니다");
        Map<String, Object> d = adminQueries.detail(first, HIDER, List.of("PRM_REVIEW:READ", "PRM_REVIEW:WRITE", "PRM_REVIEW:APPROVE")).body();
        assertThat(list(d, "actions")).filteredOn(x -> "OBJECTION_JUDGE".equals(x.get("action"))).singleElement().satisfies(x -> assertThat(x).containsEntry("reason", "SAME_ADMIN"));
        assertThat(list(d, "history")).hasSize(2);
        assertThat(list(d, "moderations").getFirst()).containsEntry("reason", "OTHER");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> body, String key) {
        return (List<Map<String, Object>>) body.get(key);
    }
}
