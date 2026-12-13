package com.shop.notification;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.domain.TemplateAdminRow;
import com.shop.notification.service.NotificationSendQueryService;
import com.shop.notification.service.NotificationService;
import com.shop.notification.service.NotificationTemplateService;
import com.shop.notification.service.NotificationTemplateService.Draft;
import com.shop.notification.service.NotificationTemplateService.Expect;
import com.shop.notification.service.TemplateRules;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 관리자 알림 템플릿과 발송 조회 (알림 NT-10 A, NT-58 A, NT-59 A, 구현 IM-471 A~IM-480 A). 운영 관리자 7이 새 버전을 쓰고 최고 관리자 1이 승인·사용 시작한다.
 * 대상은 환불 완료 안내 알림톡(테스트 데이터 템플릿 29, v1). 시각은 2026-12-06 12:00부터 테스트가 옮긴다.
 * 모두 커밋되므로 끝나면 이번 템플릿·발송 행을 지우고 기존 템플릿 행의 사용 기간을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, NotificationTemplateTest.Clocks.class})
class NotificationTemplateTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long WRITER = 7, APPROVER = 1;
    static final String TYPE = "PAY_REFUND_COMPLETED", CH = "ALIMTALK";
    static final String BODY = "[예시몰] 주문 #{주문번호} 환불 #{환불금액}이 끝났습니다(#{환불수단}).";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired NotificationTemplateService templates;
    @Autowired NotificationSendQueryService sends;
    @Autowired NotificationService notifications;
    @Autowired PlatformTransactionManager tm;

    long maxTemplateId, maxSendId;
    List<Map<String, Object>> savedTemplates;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxTemplateId = jdbc.queryForObject("SELECT MAX(NOTIFICATION_TEMPLATE_ID) FROM SYS_NOTIFICATION_TEMPLATE", Long.class);
        maxSendId = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        savedTemplates = jdbc.queryForList("SELECT NOTIFICATION_TEMPLATE_ID, USE_START_AT, USE_END_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_NOTIFICATION_TEMPLATE");
    }

    @AfterEach
    void restore() {
        clock.set(NOW);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND FALLBACK_OF_NOTIFICATION_SEND_ID IS NOT NULL", maxSendId);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSendId);
        // 새 템플릿을 먼저 지운 뒤 기존 행 사용 기간을 되돌린다 (지금 쓰는 행 함수 UK)
        jdbc.update("DELETE FROM SYS_NOTIFICATION_TEMPLATE WHERE NOTIFICATION_TEMPLATE_ID > ?", maxTemplateId);
        for (Map<String, Object> r : savedTemplates)
            jdbc.update("UPDATE SYS_NOTIFICATION_TEMPLATE SET USE_START_AT = ?, USE_END_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ?"
                    + " WHERE NOTIFICATION_TEMPLATE_ID = ?", r.get("USE_START_AT"), r.get("USE_END_AT"), r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"),
                    r.get("UPDATED_AT"), r.get("NOTIFICATION_TEMPLATE_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    private <T> T as(long adminId, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(adminId), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static Expect ex(TemplateAdminRow t) {
        return new Expect(t.templateApprovalStatusCd, t.getUpdatedAt());
    }

    private TemplateAdminRow draft(String body) {
        return as(WRITER, () -> templates.create(WRITER, new Draft(TYPE, CH, null, null, body, null, null, "문구 다듬기")));
    }

    /** 작성 → 검수 요청 → 승인 (업체 코드) */
    private TemplateAdminRow approved(String body) {
        TemplateAdminRow t = draft(body);
        TemplateAdminRow r = as(WRITER, () -> templates.requestReview(t.notificationTemplateId, ex(t)));
        return as(APPROVER, () -> templates.approve(r.notificationTemplateId, APPROVER, "pay_refund_completed_v" + r.templateVersionNo, ex(r)));
    }

    private long requestNotice(String key) {
        return new TransactionTemplate(tm).execute(st -> ActorContext.callAs(Actor.batch("TEST"), () ->
                notifications.request(NotificationType.PAY_REFUND_COMPLETED, Recipient.member(1), key, "PAY_REFUND_REQUEST", 1L,
                        Map.of("주문번호", "20261206-TEST01", "환불금액", "1,000원", "환불수단", "카드"))));
    }

    private long templateOfSend(long sendId) {
        return jdbc.queryForObject("SELECT NOTIFICATION_TEMPLATE_ID FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", Long.class, sendId);
    }

    private static void code(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- 템플릿 (IM-471 A~IM-475 A)

    @Test
    @DisplayName("작성 → 검수 요청 → 승인: 새 버전 v2·작성 중·작성자, 변수 목록 JSON 자동, 알림톡 승인은 업체 코드 필수, 작성자 승인 409, 반려는 사유 필수")
    void writeReviewApprove() {
        TemplateAdminRow t = draft(BODY);
        assertThat(t.templateVersionNo).isEqualTo(2);
        assertThat(t.templateApprovalStatusCd).isEqualTo("DRAFT");
        assertThat(t.writtenByAdminUserId).isEqualTo(WRITER);
        assertThat(t.variableKeyJson).contains("주문번호").contains("환불금액").contains("환불수단");
        TemplateAdminRow r = as(WRITER, () -> templates.requestReview(t.notificationTemplateId, ex(t)));
        assertThat(r.templateApprovalStatusCd).isEqualTo("IN_REVIEW");
        assertThat(r.reviewRequestedAt).isEqualTo(NOW);
        code(() -> as(WRITER, () -> templates.approve(r.notificationTemplateId, WRITER, "x", ex(r))), ErrorCode.TEMPLATE_SELF_APPROVAL);
        code(() -> as(APPROVER, () -> templates.approve(r.notificationTemplateId, APPROVER, " ", ex(r))), ErrorCode.TEMPLATE_INVALID);
        code(() -> as(APPROVER, () -> templates.approve(r.notificationTemplateId, APPROVER, "code", ex(t))), ErrorCode.TEMPLATE_STATE_CONFLICT);
        TemplateAdminRow a = as(APPROVER, () -> templates.approve(r.notificationTemplateId, APPROVER, "pay_refund_completed_v2", ex(r)));
        assertThat(a.templateApprovalStatusCd).isEqualTo("APPROVED");
        assertThat(a.approvedByAdminUserId).isEqualTo(APPROVER);
        assertThat(a.vendorTemplateCd).isEqualTo("pay_refund_completed_v2");
        assertThat(a.externalVendorId).isEqualTo(5L);
        // 반려
        TemplateAdminRow d2 = draft(BODY);
        TemplateAdminRow r2 = as(WRITER, () -> templates.requestReview(d2.notificationTemplateId, ex(d2)));
        TemplateAdminRow j = as(APPROVER, () -> templates.reject(r2.notificationTemplateId, APPROVER, "카카오 반려: 버튼 없음", ex(r2)));
        assertThat(j.templateApprovalStatusCd).isEqualTo("REJECTED");
        // 반려 행을 고치면 작성 중으로
        TemplateAdminRow e = as(WRITER, () -> templates.update(j.notificationTemplateId, new Draft(null, null, null, null, BODY + " 감사합니다.", null, null, null), ex(j)));
        assertThat(e.templateApprovalStatusCd).isEqualTo("DRAFT");
        assertThat(e.rejectReasonCn).isNull();
    }

    @Test
    @DisplayName("문구 검사: 종류가 넘기지 않는 변수 400, 변수 목록 JSON이 본문과 다르면 400, 채널 밖 400, 원본 복사는 원본 문구로")
    void validation() {
        code(() -> draft(BODY + " #{환불일자}"), ErrorCode.TEMPLATE_INVALID);
        code(() -> as(WRITER, () -> templates.create(WRITER, new Draft(TYPE, CH, null, null, BODY, "[{\"key\":\"주문번호\"}]", null, null))), ErrorCode.TEMPLATE_INVALID);
        code(() -> as(WRITER, () -> templates.create(WRITER, new Draft(TYPE, "EMAIL", null, "제목", BODY, null, null, null))), ErrorCode.TEMPLATE_INVALID);
        TemplateAdminRow c = as(WRITER, () -> templates.create(WRITER, new Draft(null, null, 29L, null, null, null, null, "v1 복사")));
        assertThat(c.notificationTypeCd).isEqualTo(TYPE);
        assertThat(c.bodyCn).contains("#{환불금액}");
    }

    @Test
    @DisplayName("광고 표기 검사(광고성 종류만): 알림톡 앞 (광고)·끝 무료 수신거부, 이메일 제목 (광고)·한글·영문 수신거부 (NT-37 A, IM-475 A)")
    void advertisingLabels() {
        TemplateRules.checkAdvertising(NotificationType.PAY_REFUND_COMPLETED, "ALIMTALK", null, "광고 아님");   // 광고성이 아니면 검사하지 않음
        TemplateRules.checkAdvertisingLabels("ALIMTALK", null, "(광고) 예시몰 쿠폰이 왔습니다. 무료 수신거부 080-000-0000");
        code(() -> TemplateRules.checkAdvertisingLabels("ALIMTALK", null, "쿠폰이 왔습니다. 무료 수신거부 080-000-0000"), ErrorCode.TEMPLATE_INVALID);
        code(() -> TemplateRules.checkAdvertisingLabels("SMS", null, "(광고) 쿠폰이 왔습니다."), ErrorCode.TEMPLATE_INVALID);
        TemplateRules.checkAdvertisingLabels("EMAIL", "(광고) 12월 쿠폰", "<p>쿠폰</p><p>수신거부 | unsubscribe</p>");
        code(() -> TemplateRules.checkAdvertisingLabels("EMAIL", "12월 쿠폰", "<p>수신거부 | unsubscribe</p>"), ErrorCode.TEMPLATE_INVALID);
        code(() -> TemplateRules.checkAdvertisingLabels("EMAIL", "(광고) 12월 쿠폰", "<p>수신거부</p>"), ErrorCode.TEMPLATE_INVALID);
        assertThat(TemplateRules.variables("#{a} #{b}", "#{a}")).containsExactly("a", "b");
    }

    @Test
    @DisplayName("사용 시작: 미래 예약이면 그 시각까지 v1, 그 뒤 새 버전을 발송기가 씀, 옛 버전 종료 = 같은 시각, 예약 중 다시 시작 409, 지금 시작은 바로 교체")
    void startNowAndScheduled() {
        TemplateAdminRow a = approved(BODY);
        LocalDateTime at = NOW.plusHours(1);
        TemplateAdminRow s = as(APPROVER, () -> templates.start(a.notificationTemplateId, at, ex(a)));
        assertThat(s.useStartAt).isEqualTo(at);
        assertThat(jdbc.queryForObject("SELECT USE_END_AT FROM SYS_NOTIFICATION_TEMPLATE WHERE NOTIFICATION_TEMPLATE_ID = 29", LocalDateTime.class)).isEqualTo(at);
        assertThat(templateOfSend(requestNotice("PAY_REFUND_COMPLETED:T-" + UUID.randomUUID()))).isEqualTo(29L);
        // 예약 중 다른 버전 시작 409
        TemplateAdminRow b = approved(BODY + " 감사합니다.");
        code(() -> as(APPROVER, () -> templates.start(b.notificationTemplateId, null, ex(b))), ErrorCode.TEMPLATE_START_PENDING);
        clock.set(at);
        assertThat(templateOfSend(requestNotice("PAY_REFUND_COMPLETED:T-" + UUID.randomUUID()))).isEqualTo(a.notificationTemplateId);
        // 지금 시작: 바로 교체
        clock.set(at.plusMinutes(5));
        TemplateAdminRow b2 = as(APPROVER, () -> templates.start(b.notificationTemplateId, null, ex(b)));
        assertThat(b2.useStartAt).isEqualTo(at.plusMinutes(5));
        assertThat(templateOfSend(requestNotice("PAY_REFUND_COMPLETED:T-" + UUID.randomUUID()))).isEqualTo(b.notificationTemplateId);
        // 지금 쓰는 버전보다 낮은 버전은 409, 과거 시각 400
        code(() -> as(APPROVER, () -> templates.start(a.notificationTemplateId, null, ex(s))), ErrorCode.TEMPLATE_STATE_CONFLICT);
        code(() -> as(APPROVER, () -> templates.start(b.notificationTemplateId, NOW, ex(b2))), ErrorCode.TEMPLATE_INVALID);
    }

    @Test
    @DisplayName("삭제: 작성 중은 지워지고, 발송 기록이 가리키는 행·승인된 행은 409")
    void deleteTemplate() {
        TemplateAdminRow d = draft(BODY);
        as(WRITER, () -> { templates.delete(d.notificationTemplateId, ex(d)); return null; });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_TEMPLATE WHERE NOTIFICATION_TEMPLATE_ID = ?", Integer.class, d.notificationTemplateId)).isZero();
        TemplateAdminRow a = approved(BODY);
        code(() -> as(WRITER, () -> { templates.delete(a.notificationTemplateId, ex(a)); return null; }), ErrorCode.TEMPLATE_STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 발송 조회 (IM-476 A·IM-477 A)

    @Test
    @DisplayName("발송 조회: 회원번호·주문번호 없으면 400, 회원번호로 목록(관리자 알림 빠짐)·상세 시도 묶음, 정보주체 회원")
    void sendLookup() {
        code(() -> sends.sends(new NotificationSendQueryService.Search(null, null, null, null, null, null, null), null, null), ErrorCode.INVALID_REQUEST);
        String key = "PAY_REFUND_COMPLETED:T-" + UUID.randomUUID();
        long id = requestNotice(key);
        String memberNo = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = 1", String.class);
        NotificationSendQueryService.Page p = sends.sends(new NotificationSendQueryService.Search(memberNo, null, TYPE, null, null, null, null), 1, 20);
        assertThat(p.items()).anySatisfy(r -> assertThat(r).containsEntry("SEND_KEY_VAL", key).containsEntry("MEMBER_NO", memberNo));
        assertThat(p.items()).noneMatch(r -> "ADMIN".equals(r.get("RECIPIENT_TYPE_CD")));
        assertThat(p.condition()).contains("회원번호").contains("2026-11-07~2026-12-06");
        NotificationSendQueryService.Detail d = sends.send(id);
        assertThat(d.memberId()).isEqualTo(1L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> attempts = (List<Map<String, Object>>) d.body().get("attempts");
        assertThat(attempts).hasSize(1);
        assertThat(attempts.getFirst()).containsEntry("TEMPLATE_VERSION_NO", 1).doesNotContainKey("RECIPIENT_HASH");
        code(() -> sends.sends(new NotificationSendQueryService.Search(memberNo, null, null, null, null, LocalDate.of(2026, 1, 1), NOW.toLocalDate()), 1, 20),
                ErrorCode.INVALID_REQUEST);
    }

    // ---------------------------------------------------------------- 동시성 (IM-480 A)

    @Test
    @DisplayName("동시성: 같은 종류·채널 두 버전을 동시에 미래 사용 시작하면 하나만 되고 하나는 예약 중 409")
    void concurrentStart() throws Exception {
        TemplateAdminRow a = approved(BODY);
        TemplateAdminRow b = approved(BODY + " 감사합니다.");
        LocalDateTime at = NOW.plusHours(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> ta = () -> { go.await(); try { as(APPROVER, () -> templates.start(a.notificationTemplateId, at, ex(a))); return "OK"; } catch (BusinessException e) { return e.code().name(); } };
        Callable<String> tb = () -> { go.await(); try { as(APPROVER, () -> templates.start(b.notificationTemplateId, at, ex(b))); return "OK"; } catch (BusinessException e) { return e.code().name(); } };
        Future<String> fa = pool.submit(ta);
        Future<String> fb = pool.submit(tb);
        go.countDown();
        List<String> out = List.of(fa.get(30, TimeUnit.SECONDS), fb.get(30, TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(out).containsExactlyInAnyOrder("OK", "TEMPLATE_START_PENDING");
    }

    @Test
    @DisplayName("동시성: 같은 초안을 같은 화면 상태로 두 번 고치면 하나만 되고 하나는 409")
    void concurrentUpdate() throws Exception {
        TemplateAdminRow d = draft(BODY);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> task = () -> { go.await(); try { as(WRITER, () -> templates.update(d.notificationTemplateId,
                new Draft(null, null, null, null, BODY + " " + UUID.randomUUID().toString().substring(0, 4), null, null, null), ex(d))); return "OK"; }
                catch (BusinessException e) { return e.code().name(); } };
        Future<String> fa = pool.submit(task);
        Future<String> fb = pool.submit(task);
        go.countDown();
        List<String> out = List.of(fa.get(30, TimeUnit.SECONDS), fb.get(30, TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(out).containsExactlyInAnyOrder("OK", "TEMPLATE_STATE_CONFLICT");
    }
}
