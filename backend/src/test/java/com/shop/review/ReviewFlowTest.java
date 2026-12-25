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

    @Test
    @DisplayName("금칙어: 광고 문구가 든 상품평과 답글은 저장되지 않고 걸린 말을 알려 준다. 정당한 불만은 저장된다")
    void bannedWords() {
        Item i = buy(1);
        assertThatThrownBy(() -> submits.write(i.memberId, i.orderNo, i.orderItemNo, input(1, "더 싼 곳 알려드려요 카톡 문의 주세요"), List.of()))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.BANNED_WORD_FOUND));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW WHERE ORDER_ITEM_ID = ?", Integer.class, i.orderItemId)).isZero();
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(1, "최악의 바느질. 불량이 왔어요. 환불해 주세요"), List.of());
        assertThatThrownBy(() -> replies.write(id, ver(id), "카톡 문의 주세요", null, null, APPROVER))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.BANNED_WORD_FOUND));
    }

    @Test
    @DisplayName("주문 연결: 반품하면 숨기고 배송 완료를 되돌리면 숨기고, 다시 받으면 푼다. 신고로 숨긴 것은 풀지 않는다. 두 번 불러도 같다")
    void orderLink() {
        Item i = buy(1);
        long id = write(i);
        int before = ver(id);
        inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
        assertThat(ver(id)).as("바뀐 것이 없으면 그대로").isEqualTo(before);

        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", i.orderItemId);
        inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
        inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
        assertThat(rounds(id)).containsExactly("DELIVERY_REVERTED/ACTIVE");
        box(i.orderItemId);
        inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");

        admin.hide(id, ver(id), "OTHER", "다른 상품 이야기", HIDER);
        inTx(() -> links.onOrderItemsChanged(List.of(i.orderItemId), NOW));
        assertThat(statusOf(id)).as("관리자가 숨긴 것은 그대로").isEqualTo("HIDDEN");
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("도움돼요: 두 번 눌러도 하나, 취소하면 빠지고, 자기 글은 거절, 수는 모아서 반영한다. 거르기가 꺼져 있으면 되풀이해도 센다")
    void helpfulCount() {
        Item i = buy(1);
        long id = write(i);
        refused(ErrorCode.REVIEW_SELF_REACTION, () -> helpful.react(i.memberId, id, true, SalesChannel.PC));
        helpful.react(BASE + 2, id, true, SalesChannel.PC);
        helpful.react(BASE + 2, id, true, SalesChannel.PC);
        for (int n = 0; n < 12; n++) helpful.react(BASE + 3, id, n % 2 == 0, SalesChannel.APP);
        helpful.react(BASE + 3, id, true, SalesChannel.APP);
        assertThat(helpfulCnt(id)).as("누를 때는 글을 고치지 않음").isZero();
        applyHelpful();
        assertThat(helpfulCnt(id)).isEqualTo(2);
        assertThat(queries.reactions(BASE + 2, List.of(id)).getFirst().helpfulByMe()).isTrue();
        helpful.react(BASE + 2, id, false, SalesChannel.PC);
        applyHelpful();
        assertThat(helpfulCnt(id)).isEqualTo(1);
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("도움돼요 거르기를 켜면: 되풀이한 누름은 수에서 빠지고, 관리자가 되돌리면 다시 세고 다시 거르지 않는다")
    void helpfulGuard() {
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'Y' WHERE CODE_CD = 'REVIEW_HELPFUL_GUARD_YN'");
        codes.reload();
        long id = write(buy(1));
        for (int n = 0; n < 13; n++) helpful.react(BASE + 3, id, n % 2 == 0, SalesChannel.PC);
        helpful.react(BASE + 4, id, true, SalesChannel.PC);
        applyHelpful();
        assertThat(helpfulCnt(id)).isEqualTo(1);
        assertThat(jobMapper.findExcludedHelpful(id)).singleElement().satisfies(x -> assertThat(x).containsEntry("reason", "EXCESSIVE_REACTION"));
        assertThat(helpful.restore(id, null, HIDER)).isEqualTo(1);
        applyHelpful();
        assertThat(helpfulCnt(id)).isEqualTo(2);
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> helpful.restore(id, null, HIDER));
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("탈퇴: 글과 별점은 남고 쓴 사람과 이의 내용은 없어진다. 사진은 막히고, 그 회원의 신고와 도움돼요는 빠진다. 숨김은 풀리지 않는다")
    void withdrawal() {
        Item i = buy(1), j = buy(2);
        long mine = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of(photo(40, 40)));
        long others = write(j);
        report(1, others, null);
        helpful.react(i.memberId, others, true, SalesChannel.PC);
        applyHelpful();
        admin.hide(mine, ver(mine), "OTHER", "다른 상품 이야기", HIDER);
        objections.object(i.memberId, mine, null, "제 번호는 이렇습니다");
        LocalDateTime at = NOW.plusHours(5);
        inTx(() -> links.onWithdrawn(i.memberId, at));

        Map<String, Object> r = jdbc.queryForMap("SELECT MEMBER_ID, WRITER_DEIDENTIFIED_AT, REVIEW_BODY_CN, REVIEW_STATUS_CD, CREATED_BY FROM PRM_REVIEW WHERE REVIEW_ID = ?", mine);
        assertThat(r).containsEntry("MEMBER_ID", null).containsEntry("REVIEW_BODY_CN", GOOD).containsEntry("REVIEW_STATUS_CD", "HIDDEN");
        assertThat(r.get("WRITER_DEIDENTIFIED_AT")).isEqualTo(NOW.toLocalDate().atStartOfDay());
        assertThat(rounds(mine)).containsExactly("OTHER/ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID = ? AND OBJECTION_CN IS NOT NULL", Integer.class, mine)).isZero();
        assertThat(jdbc.queryForList("SELECT DISTINCT MEDIA_DISPLAY_STATUS_CD FROM PRM_REVIEW_MEDIA WHERE REVIEW_ID = ?", String.class, mine)).containsExactly("REMOVED_BY_WRITER");
        assertThat(pending(others)).isEmpty();
        assertThat(helpfulCnt(others)).isZero();
        String no = String.valueOf(i.memberId);
        for (String t : List.of("PRM_REVIEW", "PRM_REVIEW_WRITER_SNAPSHOT", "PRM_REVIEW_MODERATION", "PRM_REVIEW_MEDIA", "PRM_REVIEW_REPORT", "PRM_REVIEW_HELPFUL"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t + " WHERE ? IN (CREATED_BY, COALESCE(UPDATED_BY, ''))", Integer.class, no)).as(t).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND CREATED_BY = ?", Integer.class, no)).isZero();
        assertThat(violations(at)).isEmpty();
        admin.judgeObjection(mine, ver(mine), active(mine, null), modVer(active(mine, null)), true, "이 상품 이야기가 맞음", List.of(), APPROVER);
        assertThat(statusOf(mine)).as("탈퇴 뒤에도 심사는 이어지고 알림은 보내지 않음").isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("정리: 지운 글은 30일 뒤 비우고, 숨긴 사진은 기한이 지나면 파일까지 지운다. 권리침해로 가린 글은 기한이 지나도 그대로다")
    void purge() {
        Item i = buy(1), j = buy(2), k = buy(3);
        long deleted = write(i), hidden = submits.write(j.memberId, j.orderNo, j.orderItemNo, input(4, GOOD), List.of(photo(40, 40))), rights = write(k);
        long photo = mine(j, hidden).photos().getFirst().mediaId();
        String path = jdbc.queryForObject("SELECT FILE_URL FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", String.class, photo);
        submits.delete(i.memberId, deleted);
        admin.hidePhoto(hidden, photo, ver(hidden), "OTHER", "다른 상품의 사진", HIDER);
        admin.startRights(rights, null, ver(rights), NOW.minusHours(1), "상호를 지워 달라는 이메일", HIDER);
        assertThat(jobMapper.findOldPhotos(NOW.plusYears(1), 0, 1000)).contains(photo);
        assertThat(jobMapper.findOldPhotos(NOW.minusYears(10), 0, 1000)).doesNotContain(photo);

        clock.set(NOW.plusDays(29));
        assertThat(retention.purge().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT REVIEW_BODY_CN FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, deleted)).isEqualTo(GOOD);
        clock.set(NOW.plusDays(120));
        assertThat(retention.purge().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT REVIEW_BODY_CN FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, deleted)).isNull();
        assertThat(jdbc.queryForList("SELECT 1 FROM PRM_REVIEW_MEDIA WHERE REVIEW_MEDIA_ID = ?", Integer.class, photo)).isEmpty();
        assertThatThrownBy(() -> storage.read(path)).isInstanceOf(Exception.class);
        assertThat(statusOf(rights)).isEqualTo("HIDDEN");
        assertThat(violations(NOW.plusDays(120))).extracting(v -> v.substring(0, v.indexOf(':'))).containsOnly("RIGHTS_OVERDUE", "RIGHTS_NOT_NOTIFIED");
    }

    @Test
    @DisplayName("임시조치 알림: 가린 다음 날과 7일 전, 3일 전부터는 매일 승인 권한자에게, 하루 전부터와 지난 뒤에는 최고 관리자에게도 간다")
    void tempMeasureAlerts() {
        long id = write(buy(1));
        admin.startRights(id, null, ver(id), NOW.minusHours(1), "상호를 지워 달라는 이메일", HIDER);
        LocalDateTime end = jdbc.queryForObject("SELECT TEMP_MEASURE_END_AT FROM PRM_REVIEW_MODERATION WHERE REVIEW_MODERATION_ID = ?", LocalDateTime.class, active(id, null));
        Map<Integer, Boolean> sent = new LinkedHashMap<>();
        for (int left : List.of(8, 7, 5, 3, 1, -2)) {
            clock.set(end.toLocalDate().minusDays(left).atTime(9, 15));
            assertThat(monitor.tempMeasures().batchRunStatusCd).isEqualTo("SUCCEEDED");
            sent.put(left, jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Integer.class,
                    "PRM_REVIEW_TEMP_MEASURE_EXPIRING:" + clock.instant().atZone(clock.getZone()).toLocalDate().toString().replace("-", "") + ":%") > 0);
        }
        assertThat(sent).containsExactly(Map.entry(8, false), Map.entry(7, true), Map.entry(5, false), Map.entry(3, true), Map.entry(1, true), Map.entry(-2, true));
        assertThat(statusOf(id)).isEqualTo("HIDDEN");
        assertThat(monitor.dailyCheck().batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("임시조치: 법률 검토 전이라 저절로 다시 보이거나 지우지 않는다. 기한이 지난 뒤 한 달 동안 상품평 작업을 매일 모두 돌려도 상품평·제한·사진 행과 파일이 그대로다 (PM-432 C)")
    void overdueTempMeasureChangesNothing() {
        Item i = buy(1);
        long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, input(5, GOOD), List.of(photo(60, 40)));
        admin.startRights(id, null, ver(id), NOW.minusHours(1), "상호를 지워 달라는 이메일", HIDER);
        LocalDateTime end = jdbc.queryForObject("SELECT TEMP_MEASURE_END_AT FROM PRM_REVIEW_MODERATION WHERE REVIEW_MODERATION_ID = ?", LocalDateTime.class, active(id, null));
        String file = jdbc.queryForObject("SELECT FILE_URL FROM PRM_REVIEW_MEDIA WHERE REVIEW_ID = ?", String.class, id);
        List<Object> before = rowsOf(id);
        for (int day = -1; day <= 30; day++) {
            clock.set(end.toLocalDate().plusDays(day).atTime(9, 15));
            monitor.tempMeasures();
            retention.purge();
            helpful.apply();
            monitor.dailyCheck();
        }
        assertThat(rowsOf(id)).isEqualTo(before);
        assertThat(statusOf(id)).isEqualTo("HIDDEN");
        assertThat(storage.read(file)).isNotEmpty();
    }

    @Test
    @DisplayName("상품평 제한: 쓰기와 고치기를 막고 지우기와 이의제기는 막지 않는다. 기간이 지나면 다시 쓴다")
    void sanctioned() {
        Item a = buy(1), b = buy(1 + 1);
        long id = write(a);
        for (long m : List.of(a.memberId, b.memberId))
            jdbc.update("INSERT INTO MBR_SANCTION (MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT,"
                    + " REQUESTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'REVIEW', 'ADMIN', 'REVIEWTEST', 'ACTIVE', ?, ?, ?, 1, 'ADMIN', '1')", m, NOW, NOW, NOW.plusDays(7));
        assertThatThrownBy(() -> write(b)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MEMBER_RESTRICTED));
        assertThatThrownBy(() -> submits.edit(a.memberId, id, ver(id), input(1, GOOD), List.of(), List.of())).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MEMBER_RESTRICTED));
        submits.delete(a.memberId, id);
        clock.set(NOW.plusDays(7));
        write(b);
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

    @Test
    @DisplayName("판매자 답글: 고객에게 보이고, 신고가 와도 상품평과 답글이 그대로다. 쓰거나 고친 관리자는 그 신고를 처리하지 못하고 다른 관리자가 고친다. 앞의 글과 까닭이 남는다 (PM-431 A)")
    void sellerReply() {
        Item a = buy(1);
        buy(2);
        buy(3);
        long id = write(a);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> reportReply(2, id));
        refused(ErrorCode.REVIEW_INPUT_INVALID, () -> byAdmin(HIDER, () -> replies.write(id, ver(id), "010-1234-5678로 전화 주세요", null, null, HIDER)));
        byAdmin(HIDER, () -> replies.write(id, ver(id), "고객님 체형 문제입니다", null, null, HIDER));
        assertThat(queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 10).items()).filteredOn(x -> x.reviewId() == id).singleElement()
                .satisfies(x -> assertThat(x.sellerReply().text()).isEqualTo("고객님 체형 문제입니다"));

        reportReply(1, id);   // 상품평을 쓴 고객도 답글은 신고한다
        reportReply(2, id);
        refused(ErrorCode.REVIEW_ALREADY_REPORTED, () -> reportReply(2, id));
        assertThat(jdbc.queryForMap("SELECT REVIEW_STATUS_CD, OPEN_REPORT_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", id).values().toString()).isEqualTo("[PUBLISHED, 0]");
        List<Long> seen = replyReports(id);
        assertThat(allowed(id, HIDER, "REPLY_WRITE")).isFalse();
        assertThat(allowed(id, APPROVER, "REPLY_WRITE")).isTrue();
        assertThat(allowed(id, APPROVER, "REPORT_PROCESS")).as("답글 신고는 상품평의 신고 처리로 다루지 않는다").isFalse();
        for (Runnable r : List.<Runnable>of(() -> replies.write(id, ver(id), "고침", "까닭", seen, HIDER), () -> replies.remove(id, ver(id), "까닭", seen, HIDER),
                () -> replies.dismiss(id, ver(id), seen, null, "문제없음", HIDER))) refused(ErrorCode.REVIEW_REPLY_SAME_ADMIN, () -> byAdmin(HIDER, r));

        reportReply(3, id);   // 화면을 연 뒤에 온 신고
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> byAdmin(APPROVER, () -> replies.write(id, ver(id), "불편을 드려 죄송합니다", "부적절한 표현", seen, APPROVER)));
        refused(ErrorCode.REVIEW_INPUT_INVALID, () -> byAdmin(APPROVER, () -> replies.write(id, ver(id), "불편을 드려 죄송합니다", " ", replyReports(id), APPROVER)));
        byAdmin(APPROVER, () -> replies.write(id, ver(id), "불편을 드려 죄송합니다", "부적절한 표현", replyReports(id), APPROVER));
        assertThat(replyReports(id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND REPORT_RESULT_CD = 'ACCEPTED'", Integer.class, id)).isEqualTo(3);
        List<Map<String, Object>> history = list(adminQueries.detail(id, ROOT, List.of()).body(), "replyHistory");
        assertThat(history).extracting(x -> x.get("beforeText")).containsExactly("고객님 체형 문제입니다", null);
        assertThat(history.getFirst().get("reason")).isEqualTo("부적절한 표현");

        buy(4);
        reportReply(4, id);
        for (long who : List.of(HIDER, APPROVER)) refused(ErrorCode.REVIEW_REPLY_SAME_ADMIN, () -> byAdmin(who, () -> replies.dismiss(id, ver(id), replyReports(id), null, "문제없음", who)));   // 처음 쓴 사람도, 고친 사람도
        byAdmin(ROOT, () -> replies.dismiss(id, ver(id), replyReports(id), replyReports(id), "문제없음", ROOT));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND FALSE_REPORT_YN = 'Y'", Integer.class, id)).isEqualTo(1);

        byAdmin(APPROVER, () -> replies.remove(id, ver(id), "잘못 단 답글", null, APPROVER));   // 신고가 없으면 고친 사람도 내린다
        assertThat(queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 10).items()).filteredOn(x -> x.reviewId() == id).singleElement()
                .satisfies(x -> assertThat(x.sellerReply()).isNull());
        assertThat(jdbc.queryForObject("SELECT REVIEW_STATUS_CD FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, id)).isEqualTo("PUBLISHED");
    }

    private Object replyText(long id) {
        return queries.list(SalesChannel.PC, styleNo, Sort.NEW, null, null, false, null, 10).items().stream().filter(x -> x.reviewId() == id).findFirst().orElseThrow().sellerReply();
    }

    @Test
    @DisplayName("답글 임시 숨김: 서로 다른 회원 5명이 신고하면 답글만 가린다. 새 회원은 세지 않고, 상품평과 별점은 그대로다. 기각하거나 고치면 다시 보이고, 바뀐 답글은 다시 신고할 수 있다 (답글-숨김 조건부 B)")
    void replyHidden() {
        Item a = buy(1);
        for (int n = 2; n <= 7; n++) buy(n);
        long id = write(a);
        byAdmin(HIDER, () -> replies.write(id, ver(id), "처음 답글", null, null, HIDER));
        jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = ? WHERE MEMBER_ID = ?", NOW.minusDays(6), BASE + 2);
        for (int n = 2; n <= 6; n++) reportReply(n, id);
        assertThat(replyText(id)).as("가입 7일 미만은 받되 세지 않는다").isNotNull();
        assertThat(list(adminQueries.detail(id, ROOT, List.of()).body(), "reports")).extracting(x -> x.get("notCountedReason")).containsExactlyInAnyOrder("NEW_MEMBER", null, null, null, null);

        reportReply(7, id);
        assertThat(replyText(id)).isNull();
        assertThat(jdbc.queryForMap("SELECT REVIEW_STATUS_CD, OPEN_REPORT_CNT, CURRENT_REVIEW_MODERATION_ID FROM PRM_REVIEW WHERE REVIEW_ID = ?", id).values().toString()).isEqualTo("[PUBLISHED, 0, null]");
        assertThat(jdbc.queryForMap("SELECT MODERATION_TARGET_CD, MODERATION_STATUS_CD, REPORT_CNT FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID = ?", id).values().toString()).isEqualTo("[SELLER_REPLY, ACTIVE, 5]");
        assertThat(queries.mineOne(a.memberId, id)).satisfies(m -> { assertThat(m.replyUnderReview()).isTrue(); assertThat(m.sellerReply()).isNull(); assertThat(m.status()).isEqualTo("PUBLISHED"); });
        assertThat(queries.reactions(BASE + 7, List.of(id)).getFirst()).satisfies(r -> { assertThat(r.replyReportedByMe()).isTrue(); assertThat(r.reportedByMe()).isFalse(); });
        assertThat(((Map<?, ?>) adminQueries.detail(id, ROOT, List.of()).body().get("sellerReply")).get("hiddenAt")).isEqualTo(NOW);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> reportReply(1, id));
        refused(ErrorCode.REVIEW_REPLY_SAME_ADMIN, () -> byAdmin(HIDER, () -> replies.dismiss(id, ver(id), replyReports(id), null, "문제없음", HIDER)));

        List<Long> all = replyReports(id);
        byAdmin(APPROVER, () -> replies.dismiss(id, ver(id), all.subList(0, 3), null, "문제없음", APPROVER));
        assertThat(replyText(id)).as("남은 신고를 모두 볼 때까지 가린다").isNull();
        byAdmin(APPROVER, () -> replies.dismiss(id, ver(id), all.subList(3, 6), null, "문제없음", APPROVER));
        assertThat(replyText(id)).isNotNull();

        clock.set(NOW.plusHours(1));
        byAdmin(HIDER, () -> replies.write(id, ver(id), "고친 답글", "설명 보탬", null, HIDER));
        for (int n = 3; n <= 7; n++) reportReply(n, id);   // 앞 답글을 신고한 회원도 바뀐 답글은 다시 신고한다
        assertThat(replyText(id)).isNull();
        clock.set(NOW.plusHours(2));
        byAdmin(APPROVER, () -> replies.write(id, ver(id), "다시 고친 답글", "부적절한 표현", replyReports(id), APPROVER));
        assertThat(replyText(id)).isNotNull();
        assertThat(jdbc.queryForList("SELECT MODERATION_STATUS_CD FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID = ?", String.class, id)).containsOnly("REPUBLISHED");

        for (int n = 3; n <= 7; n++) reportReply(n, id);
        submits.delete(a.memberId, id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_MODERATION WHERE REVIEW_ID = ? AND MODERATION_STATUS_CD = 'ACTIVE'", Integer.class, id)).isZero();
        List<Long> left = replyReports(id);   // 상품평을 지운 뒤에도, 답글을 비운 뒤에도 남은 신고를 닫을 수 있다
        assertThat(left).hasSize(5);
        byAdmin(ROOT, () -> replies.dismiss(id, ver(id), left.subList(0, 2), null, "지운 상품평", ROOT));
        jdbc.update("UPDATE PRM_REVIEW SET REVIEW_BODY_CN = NULL, DETAIL_RATING_JSON = NULL, SELLER_REPLY_CN = NULL, SELLER_REPLIED_BY_ADMIN_USER_ID = NULL, SELLER_REPLIED_AT = NULL, SELLER_REPLY_UPDATED_AT = NULL, CONTENT_PURGED_AT = ? WHERE REVIEW_ID = ?", NOW.plusDays(31), id);
        refused(ErrorCode.REVIEW_REPLY_SAME_ADMIN, () -> byAdmin(APPROVER, () -> replies.dismiss(id, ver(id), left.subList(2, 5), null, "지운 상품평", APPROVER)));
        byAdmin(ROOT, () -> replies.dismiss(id, ver(id), left.subList(2, 5), null, "지운 상품평", ROOT));
        assertThat(replyReports(id)).isEmpty();
    }

    @Test
    @DisplayName("신고 취소: 처리 전의 자기 신고만 거두고 세지 않는다. 다시 신고하지 못하고, 이미 가려진 글과 답글은 담당자가 볼 때까지 그대로다")
    void cancelReport() {
        Item a = buy(1);
        for (int n = 2; n <= 6; n++) buy(n);
        long id = write(a);
        for (int n = 2; n <= 5; n++) report(n, id, null);
        assertThat(queries.reactions(BASE + 2, List.of(id)).getFirst().reportCancelable()).isTrue();
        reports.cancel(BASE + 2, id, "BODY", null);
        assertThat(queries.reactions(BASE + 2, List.of(id)).getFirst()).satisfies(r -> { assertThat(r.reportCancelable()).isFalse(); assertThat(r.reportedByMe()).isTrue(); });
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> reports.cancel(BASE + 2, id, "BODY", null));
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> reports.cancel(BASE + 7, id, "BODY", null));
        refused(ErrorCode.REVIEW_ALREADY_REPORTED, () -> report(2, id, null));
        report(6, id, null);
        assertThat(statusOf(id)).as("거둔 하나를 빼면 네 명").isEqualTo("PUBLISHED");
        buy(7);
        report(7, id, null);
        assertThat(statusOf(id)).isEqualTo("HIDDEN");
        for (int n = 3; n <= 7; n++) reports.cancel(BASE + n, id, "BODY", null);
        assertThat(statusOf(id)).as("모두 거두어도 저절로 풀지 않는다").isEqualTo("HIDDEN");
        byAdmin(APPROVER, () -> admin.republish(id, ver(id)));
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");

        submits.edit(a.memberId, id, ver(id), input(5, GOOD), List.of(), List.of(photo(200, 200), photo(300, 200)));
        List<Long> photos = mine(a, id).photos().stream().map(MyPhoto::mediaId).toList();
        report(2, id, photos.getLast());
        assertThat(queries.reactions(BASE + 2, List.of(id)).getFirst().cancelablePhotoIds()).containsExactly(photos.getLast());
        assertThat(queries.reactions(BASE + 3, List.of(id)).getFirst().cancelablePhotoIds()).as("남의 신고는 보이지 않는다").isEmpty();
        reports.cancel(BASE + 2, id, "MEDIA", photos.getLast());
        assertThat(queries.reactions(BASE + 2, List.of(id)).getFirst().cancelablePhotoIds()).isEmpty();

        byAdmin(HIDER, () -> replies.write(id, ver(id), "답글", null, null, HIDER));
        for (int n = 2; n <= 6; n++) reportReply(n, id);
        for (int n = 2; n <= 6; n++) reports.cancel(BASE + n, id, "SELLER_REPLY", null);
        assertThat(replyText(id)).isNull();
        assertThat(violations(NOW)).isEmpty();
        refused(ErrorCode.REVIEW_REPLY_SAME_ADMIN, () -> byAdmin(HIDER, () -> replies.dismiss(id, ver(id), List.of(), null, "문제없음", HIDER)));
        byAdmin(APPROVER, () -> replies.dismiss(id, ver(id), List.of(), null, "문제없음", APPROVER));
        assertThat(replyText(id)).isNotNull();
        assertThat(jdbc.queryForList("SELECT DISTINCT PROCESSED_BY_ADMIN_USER_ID FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = ? AND REPORT_RESULT_CD = 'CANCELED'", Long.class, id)).containsExactly((Long) null);
    }

    // ---------------------------------------------------------------- 적립 (PM-408 A). 테스트 데이터에는 포토 2,000원 정책(107)만 있어 작성 500원을 더한다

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

    private void waitForConfirm(Item i) {
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'DELIVERED', PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL, FINAL_STATUS_REACHED_AT = NULL WHERE ORDER_ITEM_ID = ?", i.orderItemId);
    }

    @Test
    @DisplayName("적립: 글 500원, 사진을 더하면 차이 1,500원, 사진을 빼면 그만큼 거두고 다시 올려도 주지 않는다. 지우면 모두 거둬 0원이고 원장과 맞다")
    void rewardLife() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = write(a);
        assertThat(points.balance(a.memberId)).isEqualTo(500);
        editPhotos(a, id, List.of(), photo(200, 200));
        assertThat(points.balance(a.memberId)).isEqualTo(2000);
        editPhotos(a, id, List.of());
        assertThat(points.balance(a.memberId)).isEqualTo(500);
        editPhotos(a, id, List.of(), photo(200, 200));
        assertThat(points.balance(a.memberId)).as("사진 몫은 평생 한 번").isEqualTo(500);
        submits.delete(a.memberId, id);
        submits.delete(a.memberId, id);
        assertThat(points.balance(a.memberId)).isZero();
        assertThat(rewardsOf(id)).containsExactly("REVIEW_WRITTEN 500 500 REVOKED", "PHOTO_ADDED 1500 1500 REVOKED");
        assertThat(monitor.dailyCheck().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForList("SELECT LEDGER_VERIFICATION_STATUS_CD FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", String.class, id)).containsOnly("MATCHED");
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("적립: 처음부터 사진으로 쓰면 2,000원, 사진을 모두 빼면 작성 적립 500원만 남는다. 신고로 잠시 가린 사진은 거두지 않는다")
    void rewardPhoto() {
        Item a = buy(1);
        writtenPolicy(500, null);
        long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, input(5, GOOD), List.of(photo(200, 200)));
        assertThat(points.balance(a.memberId)).isEqualTo(2000);
        long media = mine(a, id).photos().getFirst().mediaId();
        admin.hidePhoto(id, media, ver(id), "ABUSIVE", null, HIDER);
        editPhotos(a, id, List.of(media));
        assertThat(points.balance(a.memberId)).isEqualTo(2000);
        admin.hide(id, ver(id), "ABUSIVE", null, HIDER);
        assertThat(points.balance(a.memberId)).as("숨긴 것만으로는 거두지 않는다").isEqualTo(2000);
        admin.republish(id, ver(id));
        editPhotos(a, id, List.of());
        assertThat(rewardsOf(id)).containsExactly("PHOTO_REVIEW_WRITTEN 2000 1500 PARTIALLY_REVOKED");
        admin.delete(id, ver(id), "ABUSIVE", null, APPROVER);
        assertThat(points.balance(a.memberId)).isZero();
        assertThat(rewardsOf(id)).containsExactly("PHOTO_REVIEW_WRITTEN 2000 2000 REVOKED");
    }

    @Test
    @DisplayName("적립: 작성 적립이 포토 적립보다 크면 사진을 붙여도 작성 적립을 받고, 사진을 빼도 그대로다 (23번이 찾음)")
    void rewardPhotoSmaller() {
        Item a = buy(1);
        writtenPolicy(3000, null);
        long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, input(5, GOOD), List.of(photo(200, 200)));
        assertThat(rewardsOf(id)).containsExactly("REVIEW_WRITTEN 3000 0 GRANTED");
        editPhotos(a, id, List.of());
        assertThat(rewardsOf(id)).containsExactly("REVIEW_WRITTEN 3000 0 GRANTED");
        assertThat(points.balance(a.memberId)).isEqualTo(3000);
    }

    @Test
    @DisplayName("적립: 구매 확정 전이면 예정이라 쓸 수 없고, 구매를 확정하면 쓸 수 있다. 예정인 동안 사진을 빼면 예정을 새로 만든다")
    void rewardScheduled() {
        Item a = buy(1), b = buy(2);
        writtenPolicy(500, null);
        waitForConfirm(a);
        waitForConfirm(b);
        long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, input(5, GOOD), List.of(photo(200, 200)));
        assertThat(points.balance(a.memberId)).isZero();
        editPhotos(a, id, List.of());
        assertThat(rewardsOf(id)).containsExactly("PHOTO_REVIEW_WRITTEN 2000 2000 REVOKED", "REVIEW_WRITTEN 500 0 GRANTED");
        assertThat(points.balance(a.memberId)).isZero();
        confirms.confirmByCustomer(a.memberId, a.orderNo, a.orderItemNo);
        assertThat(points.balance(a.memberId)).isEqualTo(500);
        assertThat(jdbc.queryForObject("SELECT EXPIRES_DT FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'CONFIRMED'", LocalDate.class, a.memberId)).isEqualTo(LocalDate.of(2027, 12, 6));

        long other = write(b);
        submits.delete(b.memberId, other);
        confirms.confirmByCustomer(b.memberId, b.orderNo, b.orderItemNo);
        assertThat(points.balance(b.memberId)).as("취소한 예정은 확정되지 않는다").isZero();
        monitor.dailyCheck();
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("적립: 고객 사정으로 모두 반품하면 거두고, 돌려받은 것이 모두 회사 잘못이면 거두지 않는다 (PM-201 A)")
    void rewardReturn() {
        Item a = buy(1), b = buy(2);
        writtenPolicy(500, null);
        write(a);
        write(b);
        claimed(b, "C20261206-900000", "DEFECTIVE");
        returned(a, 0);
        returned(b, 0);
        returned(a, 0);
        assertThat(points.balance(a.memberId)).isZero();
        assertThat(points.balance(b.memberId)).isEqualTo(500);
    }

    /** 불량으로 신청한 반품. confirmed: 검수가 정한 최종 사유 */
    private void claimed(Item i, String claimNo, String confirmed) {
        String no = "'" + claimNo + "'";
        clone("CLM_CLAIM", "CLAIM_ID = 1", Map.of("CLAIM_ID", "" + i.orderItemId, "CLAIM_NO", no, "REQUEST_GROUP_NO", no, "ORDER_ID", "" + i.orderItemId, "MEMBER_ID", "" + i.memberId, "FAULT_PARTY_CD", "'SELLER'"));
        clone("CLM_CLAIM_ITEM", "CLAIM_ID = 1 ORDER BY CLAIM_ITEM_ID LIMIT 1", Map.of("CLAIM_ITEM_ID", "" + i.orderItemId, "CLAIM_ID", "" + i.orderItemId, "ORDER_ITEM_ID", "" + i.orderItemId, "CUSTOMER_REASON_CD", "'DEFECTIVE'",
                "CONFIRMED_REASON_CD", "'" + confirmed + "'"));
    }

    @Test
    @DisplayName("적립: 구매 확정 전에 회사 잘못으로 모두 반품하면 그때 한 번 확정한다. 신청이 아니라 검수가 정한 사유를 보고, 뒤에 고객 사정으로 바뀌면 한 번만 거둔다 (PM-201 A, D23-62)")
    void rewardReturnBeforeConfirm() {
        Item a = buy(1), b = buy(2);
        writtenPolicy(500, null);
        waitForConfirm(a);
        waitForConfirm(b);
        long kept = write(a), taken = write(b);
        claimed(a, "C20261206-900000", "DEFECTIVE");
        claimed(b, "C20261206-900001", "SIMPLE_CHANGE_OF_MIND");
        for (int again = 0; again < 2; again++) {
            returned(a, 0);
            returned(b, 0);
            assertThat(points.balance(a.memberId)).isEqualTo(500);
            assertThat(points.balance(b.memberId)).isZero();
        }
        assertThat(rewardsOf(kept)).containsExactly("REVIEW_WRITTEN 500 0 GRANTED");
        assertThat(rewardsOf(taken)).containsExactly("REVIEW_WRITTEN 500 500 REVOKED");
        jdbc.update("UPDATE CLM_CLAIM_ITEM SET CONFIRMED_REASON_CD = 'SIMPLE_CHANGE_OF_MIND' WHERE CLAIM_ITEM_ID = ?", a.orderItemId);
        returned(a, 0);
        returned(a, 0);
        assertThat(points.balance(a.memberId)).isZero();
        assertThat(rewardsOf(kept)).containsExactly("REVIEW_WRITTEN 500 500 REVOKED");
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("적립: 예산이 모자라면 상품평은 쓰되 주지 않고 나중에 소급하지 않는다. 잔액이 모자라면 있는 만큼만 거두고, 예산도 거둔 만큼만 돌아온다")
    void rewardBudget() {
        Item a = buy(1), b = buy(2);
        long policy = writtenPolicy(500, 700L);
        long id = write(a), none = write(b);
        assertThat(points.balance(b.memberId)).isZero();
        assertThat(budgetUsed(policy)).isEqualTo(500);
        inTx(() -> points.reserveUse(a.memberId, a.orderItemId, 300));
        submits.delete(a.memberId, id);
        assertThat(rewardsOf(id)).containsExactly("REVIEW_WRITTEN 500 200 PARTIALLY_REVOKED");
        assertThat(budgetUsed(policy)).isEqualTo(300);
        editPhotos(b, none, List.of());
        assertThat(rewardsOf(none)).isEmpty();
        assertThat(violations(NOW)).as("못 거둔 것은 담당자가 본다").isEqualTo(List.of());
    }

    @Test
    @DisplayName("적립: 쓴 적립을 못 거둔 것은 부족으로 알리고, 쓰지 못하고 기한이 지나 사라진 것은 부족이 아니다 (23번이 찾음)")
    void rewardShortageWithoutExpired() {
        Item used = buy(1), lapsed = buy(2);
        writtenPolicy(500, null);
        long spentReview = write(used), lapsedReview = write(lapsed);
        inTx(() -> points.reserveUse(used.memberId, used.orderItemId, 300));
        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE MEMBER_ID = ?", NOW.toLocalDate().minusDays(1), lapsed.memberId);
        inTx(() -> points.expire(lapsed.memberId));
        submits.delete(used.memberId, spentReview);
        submits.delete(lapsed.memberId, lapsedReview);
        List<Long> shorts = jdbc.queryForList("SELECT REVIEW_REWARD_ID FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", Long.class, spentReview);
        long gone = jdbc.queryForObject("SELECT REVIEW_REWARD_ID FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = ?", Long.class, lapsedReview);
        assertThat(jobMapper.check("REWARD_SHORTAGE", NOW, NOW.minusYears(1), 3, 1000)).contains(String.valueOf(shorts.getFirst())).doesNotContain(String.valueOf(gone));
        assertThat(points.balance(lapsed.memberId)).isZero();
    }

    @Test
    @DisplayName("예산 겹침: 같은 적립을 여덟 번 함께 적어도 한 번만 쓰고, 되돌리기 여덟 번도 한 번만 돌아온다. 적립과 되돌리기가 섞여도 교착이 없다")
    void rewardBudgetConcurrent() throws Exception {
        Item a = buy(1);
        long policy = writtenPolicy(500, 10_000L);
        write(a);
        long ledger = jdbc.queryForObject("SELECT POINT_LEDGER_ID FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ?", Long.class, a.memberId);
        List<Callable<Object>> jobs = new ArrayList<>();
        for (int n = 0; n < 8; n++) {
            jobs.add(() -> { inTx(() -> budgets.accrue(policy, "TEST:1", 300, ledger, NOW)); return "ok"; });
            jobs.add(() -> { inTx(() -> budgets.reverseAccrual(policy, "TEST:1", "X", 300, ledger, NOW)); return "ok"; });
        }
        assertThat(together(jobs)).containsOnly("ok");
        inTx(() -> budgets.reverseAccrual(policy, "TEST:1", "X", 300, ledger, NOW));
        assertThat(budgetUsed(policy)).isEqualTo(500);
        refused(ErrorCode.BUDGET_EVENT_CONFLICT, () -> inTx(() -> budgets.reverseAccrual(policy, "TEST:1", "Y", 1, ledger, NOW)));
    }

    @Test
    @DisplayName("적립 겹침: 지우기와 반품, 구매 확정과 지우기가 함께 와도 준 것보다 많이 거두지 않고 끝은 0원이다")
    void rewardConcurrent() throws Exception {
        writtenPolicy(500, 100_000L);
        for (int n = 1; n <= 6; n++) {
            Item i = buy(n);
            if (n % 2 == 0) waitForConfirm(i);
            long id = write(i);
            boolean even = n % 2 == 0;
            assertThat(together(List.of(
                    () -> { submits.delete(i.memberId, id); return "ok"; },
                    () -> { if (even) confirms.confirmByCustomer(i.memberId, i.orderNo, i.orderItemNo); else returned(i, 30); return "ok"; }))).as("차례 " + n).containsOnly("ok");
            assertThat(points.balance(i.memberId)).isZero();
            assertThat(rewardsOf(id)).containsExactly("REVIEW_WRITTEN 500 500 REVOKED");
        }
        assertThat(budgetUsed(BASE + 501)).isZero();
        monitor.dailyCheck();
        assertThat(violations(NOW)).isEmpty();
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
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ? AND ORIGINAL_POINT_LEDGER_ID IS NOT NULL", BASE);
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ?", BASE);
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
    private Item buy(int n) {
        long id = BASE + n, member = BASE + n;
        String no = "20261128-RV" + String.format("%04d", 2222 + n).replace('0', 'A').replace('1', 'B');
        clone("ORD_ORDER", "ORDER_ID = 1", Map.of("ORDER_ID", "" + id, "ORDER_NO", "'" + no + "'", "MEMBER_ID", "" + member, "ORDER_REQUEST_KEY_VAL", "'review-test-" + id + "'"));
        clone("ORD_ORDER_DETAIL", "ORDER_ID = 1", Map.of("ORDER_ID", "" + id));   // 구매 확정이 주문을 잠글 때 함께 읽는다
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

    @Test
    @DisplayName("키와 평소 사이즈: 동의해야 저장되고 처음은 비공개다. 공개한 것만 목록에 나오고, 빼거나 지우거나 동의를 거두면 없어진다")
    void bodyInfo() {
        Item a = buy(1), b = buy(2);
        var options = queries.writable(a.memberId, a.orderNo, null, null).items().getFirst().bodyInfoOptions();
        assertThat(options.consentNeeded()).isTrue();
        assertThat(options.usualSizes()).isNotEmpty();
        String size = options.usualSizes().getFirst();
        refused(ErrorCode.REVIEW_INPUT_INVALID, () -> submits.write(a.memberId, a.orderNo, a.orderItemNo, body(172, size, true, null), List.of()));
        refused(ErrorCode.REVIEW_INPUT_INVALID, () -> submits.write(a.memberId, a.orderNo, a.orderItemNo, body(99, size, true, true), List.of()));
        refused(ErrorCode.REVIEW_INPUT_INVALID, () -> submits.write(a.memberId, a.orderNo, a.orderItemNo, body(172, "NOPE", true, true), List.of()));
        assertThat(consents.bodyConsentId(a.memberId)).as("거절된 요청은 동의도 남기지 않는다").isNull();

        long id = submits.write(a.memberId, a.orderNo, a.orderItemNo, body(172, size, null, true), List.of());
        Long consent = consents.bodyConsentId(a.memberId);
        assertThat(bodyRow(id)).containsEntry("HEIGHT_CM_VAL", 172).containsEntry("SIZE_CD", size).containsEntry("BODY_CONSENT_ID", consent).containsEntry("BODY_DISCLOSED_YN", "N");
        assertThat(listed(id).bodyInfo()).as("고르지 않으면 보이지 않는다").isNull();
        assertThat(mine(a, id).bodyInfo().heightCm()).isEqualTo(172);
        assertThat(mine(a, id).bodyInfoOptions().consentNeeded()).isFalse();

        submits.edit(a.memberId, id, ver(id), body(173, null, true, null), List.of(), List.of());
        assertThat(listed(id).bodyInfo()).isEqualTo(new ReviewBodyInfoService.View(173, null, true));
        submits.edit(a.memberId, id, ver(id), input(5, GOOD), List.of(), List.of());
        assertThat(bodyRow(id)).containsEntry("HEIGHT_CM_VAL", null).containsEntry("BODY_CONSENT_ID", null).containsEntry("BODY_INFORMATION_PURGE_REASON_CD", "DELETED_BY_WRITER");
        submits.edit(a.memberId, id, ver(id), body(174, size, true, null), List.of(), List.of());
        assertThat(bodyRow(id)).containsEntry("BODY_INFORMATION_PURGE_REASON_CD", null);
        refused(ErrorCode.REVIEW_NOT_FOUND, () -> bodies.remove(b.memberId, id));
        bodies.remove(a.memberId, id);
        bodies.remove(a.memberId, id);
        assertThat(mine(a, id).bodyInfo()).isNull();

        submits.edit(a.memberId, id, ver(id), body(174, size, true, null), List.of(), List.of());
        long other = submits.write(b.memberId, b.orderNo, b.orderItemNo, body(160, null, true, true), List.of());
        consents.change(a.memberId, List.of(new com.shop.member.service.ConsentService.Change("BODY_INFORMATION", false, null)), "PC", "127.0.0.1");
        assertThat(bodyRow(id)).containsEntry("HEIGHT_CM_VAL", null).containsEntry("SIZE_CD", null).containsEntry("BODY_DISCLOSED_YN", "N").containsEntry("BODY_INFORMATION_PURGE_REASON_CD", "CONSENT_REVOKED");
        assertThat(listed(id).bodyInfo()).isNull();
        assertThat(listed(other).bodyInfo().heightCm()).as("다른 회원 것은 그대로").isEqualTo(160);
        inTx(() -> links.onWithdrawn(b.memberId, NOW.plusHours(5)));
        assertThat(bodyRow(other)).containsEntry("HEIGHT_CM_VAL", null).containsEntry("BODY_INFORMATION_PURGE_REASON_CD", "MEMBER_WITHDRAWN");
        assertThat(violations(NOW.plusHours(5))).isEmpty();
    }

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
        assertThat(statusOf(id)).isEqualTo("DELETED_BY_WRITER");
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

    @Test
    @DisplayName("밖에 걸린 상품평 사진: 마케팅 동의를 거두거나, 사진을 빼거나, 글을 지우거나, 관리자가 지우면 같은 순간 내림 요청이 된다")
    void postedPhotoTakedown() {
        try {
            Item i = buy(1), j = buy(2);
            Input agreed = new Input(5, "TRUE_TO_SIZE", Map.of(), GOOD, List.of(true, true, true));
            long id = submits.write(i.memberId, i.orderNo, i.orderItemNo, agreed, List.of(photo(300, 400), photo(200, 200), photo(250, 200)));
            List<Long> p = mine(i, id).photos().stream().map(MyPhoto::mediaId).toList();
            long a = postOutside(p.get(0)), b = postOutside(p.get(1)), c = postOutside(p.get(2));
            writes.marketingConsent(i.memberId, id, p.get(0), false);
            assertThat(usageOf(a)).isEqualTo("TAKEDOWN_REQUESTED/RIGHTS_WITHDRAWN");
            assertThat(jdbc.queryForObject("SELECT USAGE_STATUS_CD FROM PRD_STYLE_MEDIA_USAGE WHERE STYLE_MEDIA_USAGE_ID = ?", String.class, b)).as("다른 사진은 그대로").isEqualTo("POSTED");
            submits.edit(i.memberId, id, ver(id), input(5, GOOD), List.of(p.get(0), p.get(2)), List.of());
            assertThat(usageOf(b)).isEqualTo("TAKEDOWN_REQUESTED/RIGHTS_WITHDRAWN");
            submits.delete(i.memberId, id);
            assertThat(usageOf(c)).isEqualTo("TAKEDOWN_REQUESTED/RIGHTS_WITHDRAWN");

            long other = submits.write(j.memberId, j.orderNo, j.orderItemNo, agreed, List.of(photo(300, 400)));
            long d = postOutside(mine(j, other).photos().getFirst().mediaId());
            byAdmin(HIDER, () -> admin.delete(other, ver(other), "ABUSIVE", null, HIDER));
            assertThat(usageOf(d)).isEqualTo("TAKEDOWN_REQUESTED/RIGHTS_WITHDRAWN");
        } finally {
            jdbc.update("DELETE FROM PRD_STYLE_MEDIA_USAGE WHERE EXTERNAL_POST_URL LIKE 'https://www.instagram.com/p/review%'");
            jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRD_STYLE_MEDIA_USAGE'");
        }
    }

    @Test
    @DisplayName("신고: 서로 다른 회원 5명이 되면 숨긴다. 같은 회원의 되풀이, 고치기 전 판의 신고, 허위 확정 3번인 회원의 신고는 세지 않는다")
    void reportCounting() {
        Item i = buy(1);
        long id = write(i);
        refused(ErrorCode.REVIEW_SELF_REACTION, () -> report(1, id, null));
        for (int m = 2; m <= 5; m++) report(m, id, null);
        refused(ErrorCode.REVIEW_ALREADY_REPORTED, () -> report(2, id, null));
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");

        submits.edit(i.memberId, id, ver(id), input(5, GOOD + " 추천"), List.of(), List.of());
        assertThat(jdbc.queryForObject("SELECT OPEN_REPORT_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", Integer.class, id)).isZero();
        report(6, id, null);
        assertThat(statusOf(id)).as("고치기 전 신고 4건과 합치지 않음").isEqualTo("PUBLISHED");
        for (int m = 2; m <= 4; m++) report(m, id, null);
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");

        // 회원 7은 다른 글 셋에서 고의적인 허위로 확정됨
        for (int n = 2; n <= 4; n++) {
            long other = write(buy(n));
            report(7, other, null);
            admin.dismissReports(other, ver(other), "BODY", null, pending(other), pending(other), "없는 일을 적은 신고", HIDER);
        }
        report(7, id, null);
        assertThat(statusOf(id)).as("허위 3번인 회원은 기록만 남음").isEqualTo("PUBLISHED");
        List<Map<String, Object>> seen = list(adminQueries.detail(id, ROOT, List.of()).body(), "reports");
        assertThat(seen).filteredOn(x -> Boolean.TRUE.equals(x.get("counted"))).hasSize(4);
        assertThat(seen).extracting(x -> x.get("notCountedReason")).contains("FALSE_REPORTER", "OLD_VERSION");

        report(8, id, null);
        assertThat(statusOf(id)).isEqualTo("HIDDEN");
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

    @Test
    @DisplayName("겹침 (3번 요청 ①): 반품 확인과 관리자의 숨김 해제가 어느 쪽이 먼저여도 교착 없이 끝나고, 반품한 상품평은 숨은 채로 남는다")
    void returnWhileRepublish() throws Exception {
        for (int n = 1; n <= 8; n++) {
            Item i = buy(n);
            long id = write(i);
            admin.hide(id, ver(id), "OTHER", "다른 상품 이야기", HIDER);
            int v = ver(id);
            boolean returnFirst = n % 2 == 0;
            List<Object> out = together(List.of(
                    () -> { pause(returnFirst ? 0 : 60); return returned(i, 80); },
                    () -> { pause(returnFirst ? 60 : 0); admin.republish(id, v); return "ok"; }));
            assertThat(out).as("차례 " + n).allSatisfy(x -> assertThat("ok".equals(x) || x instanceof BusinessException || x instanceof RowVersionConflictException).as(String.valueOf(x)).isTrue());
            assertThat(out.getFirst()).as("반품은 상품평 때문에 되돌아가지 않음").isEqualTo("ok");
            assertThat(statusOf(id)).isEqualTo("HIDDEN");
        }
        assertThat(violations(NOW)).isEmpty();
    }

    @Test
    @DisplayName("겹침 (3번 요청 ②): 신고한 회원의 탈퇴 확정과 그 상품평의 반품 확인이 겹쳐도 교착 없이 둘 다 끝나고 신고 수가 맞다")
    void returnWhileReporterWithdraws() throws Exception {
        for (int n = 1; n <= 4; n++) {
            Item i = buy(n);
            long id = write(i), reporter = BASE + n + 4;
            report(n + 4, id, null);
            boolean returnFirst = n % 2 == 0;
            List<Object> out = together(List.of(
                    () -> { pause(returnFirst ? 0 : 60); return returned(i, 80); },
                    () -> {
                        pause(returnFirst ? 60 : 0);
                        inTx(() -> {
                            jdbc.queryForList("SELECT 1 FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", reporter);
                            links.onWithdrawn(reporter, NOW);
                            pause(80);
                        });
                        return "ok";
                    }));
            assertThat(out).as("차례 " + n).containsOnly("ok");
            assertThat(statusOf(id)).isEqualTo("HIDDEN");
            assertThat(pending(id)).isEmpty();
            assertThat(jdbc.queryForObject("SELECT OPEN_REPORT_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", Integer.class, id)).isZero();
        }
        assertThat(violations(NOW)).isEmpty();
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
        assertThat(statusOf(id)).isEqualTo("HIDDEN");
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> admin.dismissReports(id, ver(id), "BODY", null, all, List.of(), "상품에 관한 글임", HIDER));
        admin.dismissReports(id, ver(id), "BODY", null, all.subList(2, 5), List.of(), "상품에 관한 글임", HIDER);
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
        assertThat(rounds(id)).containsExactly("REPORT_ACCUMULATED/REPUBLISHED");

        long other = write(buy(2));
        report(3, other, null);
        report(4, other, null);
        List<Long> two = pending(other);
        admin.acceptReports(other, ver(other), "BODY", null, two.subList(0, 1), "ADVERTISEMENT", null, HIDER);
        assertThat(rounds(other)).containsExactly("ADVERTISEMENT/ACTIVE");
        admin.dismissReports(other, ver(other), "BODY", null, two.subList(1, 2), List.of(), "중복 신고", HIDER);
        assertThat(statusOf(other)).as("인정한 숨김은 남은 신고를 기각해도 풀리지 않음").isEqualTo("HIDDEN");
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
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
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
        assertThat(statusOf(id)).isEqualTo("HIDDEN");

        // 다른 사유로 대체된 숨김은 뒤의 까닭이 풀리면 되살아난다
        Item j = buy(2);
        long b = write(j);
        admin.hide(b, ver(b), "ADVERTISEMENT", null, HIDER);
        admin.startRights(b, null, ver(b), NOW.minusHours(3), "사진 속 사람이 본인이라고 전화함", HIDER);
        refused(ErrorCode.REVIEW_STATE_CONFLICT, () -> admin.republish(b, ver(b)));
        admin.judgeRights(b, ver(b), active(b, null), false, "본인이 아님을 확인함", APPROVER);
        assertThat(rounds(b)).containsExactly("ADVERTISEMENT/SUPERSEDED", "RIGHTS_INFRINGEMENT_TEMP/REPUBLISHED", "ADVERTISEMENT/ACTIVE");
        admin.republish(b, ver(b));
        assertThat(statusOf(b)).as("이어진 회차에서 판단했으므로 끝남").isEqualTo("PUBLISHED");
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
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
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

    @Test
    @DisplayName("HTTP: 로그인 없이 쓸 수 없고, 사진과 함께 쓰면 201, 숨긴 사진은 바로 404. MD는 보기만 되고 처리는 403, 열람 사유가 없으면 400, 상세를 열면 접속 기록이 남는다")
    void http() throws Exception {
        List<Map<String, Object>> saved = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, LAST_LOGIN_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 3)");
        try {
            String hash = passwords.encode("Shop!Pass2026");
            for (long id : new long[]{1, 3})
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt("0109000" + String.format("%04d", id)), id);
            Item i = buy(1);
            String url = "/api/members/orders/" + i.orderNo + "/items/" + i.orderItemNo + "/review";
            MockMultipartFile body = new MockMultipartFile("review", "", "application/json",
                    ("{\"rating\": 5, \"sizeFeedback\": \"TRUE_TO_SIZE\", \"body\": \"" + GOOD + "\", \"newPhotos\": [{\"marketingUse\": false}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            MockMultipartFile jpg = (MockMultipartFile) photo(60, 60);
            mvc.perform(multipart(url).file(body).file(jpg)).andExpect(status().isUnauthorized());
            mvc.perform(multipart(url).file(body).file(jpg).header("Authorization", token(i.memberId))).andExpect(status().isPayloadTooLarge());   // 길이를 말하지 않는 요청
            org.springframework.test.web.servlet.request.RequestPostProcessor sized = q -> {
                q.setContent(new byte[1000]);
                return q;
            };
            mvc.perform(multipart(url).file(body).file(new MockMultipartFile("photos", "a.jpg", "image/jpeg", "<svg/>".getBytes())).with(sized).header("Authorization", token(i.memberId)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REVIEW_PHOTO_INVALID"));
            MvcResult w = mvc.perform(multipart(url).file(body).file(jpg).with(sized).header("Authorization", token(i.memberId))).andExpect(status().isCreated()).andReturn();
            int id = com.jayway.jsonpath.JsonPath.read(w.getResponse().getContentAsString(), "$.reviewId"), photo = com.jayway.jsonpath.JsonPath.read(w.getResponse().getContentAsString(), "$.photos[0].mediaId");
            String image = "/api/reviews/" + id + "/media/" + photo;
            mvc.perform(get(image)).andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff")).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-cache")));
            mvc.perform(get("/api/products/" + styleNo + "/reviews").header("X-Sales-Channel", "PC")).andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(i.orderNo))));
            mvc.perform(put("/api/members/reviews/" + id + "/helpful").header("Authorization", token(BASE + 2)).header("X-Sales-Channel", "PC")).andExpect(status().isNoContent());

            String admins = "/api/admin/reviews/" + id, hide = "{\"reason\": \"OTHER\", \"detail\": \"다른 상품 이야기\", \"rowVersion\": 0}";
            // 이정민: MD와 가격 결재. 상품평은 보기만 된다 (김하늘은 고객 응대를 함께 가져 처리할 수 있다)
            Login md = login("plan.lee", 3);
            mvc.perform(md.with(get("/api/admin/reviews"))).andExpect(status().isOk());
            mvc.perform(md.with(get(admins))).andExpect(status().isBadRequest());
            int seen = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = 3", Integer.class);
            mvc.perform(md.with(get(admins)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = 3", Integer.class)).isEqualTo(seen + 1);
            for (String path : List.of("/hide", "/republish", "/delete", "/reports/accept", "/reports/dismiss", "/objection/accept", "/media/" + photo + "/hide", "/rights", "/rights/judge", "/helpful/restore"))
                mvc.perform(md.with(post(admins + path)).header("X-Access-Reason", "CUSTOMER_INQUIRY").contentType(MediaType.APPLICATION_JSON).content(hide)).andExpect(status().isForbidden());
            assertThat(statusOf(id)).isEqualTo("PUBLISHED");
            Login root = login("admin.root", 1);
            mvc.perform(post(admins + "/hide").cookie(root.session, root.csrf).header("X-Access-Reason", "CUSTOMER_INQUIRY").contentType(MediaType.APPLICATION_JSON).content(hide)).andExpect(status().isForbidden());
            mvc.perform(root.with(post(admins + "/hide")).header("X-Access-Reason", "CUSTOMER_INQUIRY").contentType(MediaType.APPLICATION_JSON).content(hide)).andExpect(status().isOk());
            mvc.perform(get(image)).andExpect(status().isNotFound());
            mvc.perform(get("/api/members/me/reviews/" + id + "/media/" + photo).header("Authorization", token(i.memberId))).andExpect(status().isOk());
            mvc.perform(get("/api/members/me/reviews/" + id + "/media/" + photo).header("Authorization", token(BASE + 2))).andExpect(status().isNotFound());
        } finally {
            for (Map<String, Object> a : saved)
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, LAST_LOGIN_AT = ? WHERE ADMIN_USER_ID = ?", a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"),
                        a.get("LAST_LOGIN_AT"), a.get("ADMIN_USER_ID"));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> body, String key) {
        return (List<Map<String, Object>>) body.get(key);
    }
}
