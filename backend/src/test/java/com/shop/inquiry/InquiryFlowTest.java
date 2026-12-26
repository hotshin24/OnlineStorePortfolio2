package com.shop.inquiry;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inquiry.service.*;
import com.shop.inquiry.service.InquiryService.Input;
import com.shop.inquiry.service.InquiryService.Report;
import com.shop.product.media.MediaStorage;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 고객센터: 1:1 문의, 상품 Q&A, 자주 묻는 질문 (고객센터 확정표 4장, 5장). 실제 MySQL */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, InquiryFlowTest.Clocks.class})
class InquiryFlowTest {

    static final long BASE = 9_200_000, ROOT = 1;
    static final LocalDateTime DELIVERED = LocalDateTime.of(2026, 12, 1, 10, 0), NOW = LocalDateTime.of(2026, 12, 6, 12, 0);   // 일요일

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(ZoneId.of("Asia/Seoul")).toInstant()); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock inquiryClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired InquiryService inquiries;
    @Autowired InquiryQueryService queries;
    @Autowired InquiryAdminService admin;
    @Autowired InquiryJobs jobs;
    @Autowired InquiryEvaluationService evaluations;
    @Autowired InquiryWithdrawalService withdrawals;
    @Autowired QuestionService questions;
    @Autowired FaqService faqs;
    @Autowired MediaStorage storage;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    @Autowired MockMvc mvc;
    @Autowired com.shop.common.security.JwtProperties jwtProps;
    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    String styleNo;

    @BeforeEach
    void rows() {
        clock.set(NOW);
        clean();
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = 1", String.class);
        for (long m = BASE + 1; m <= BASE + 4; m++) {
            clone("MBR_MEMBER", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + m, "MEMBER_NO", "'M" + (1_000_000_000L + m) + "'", "ANALYTICS_IDENTIFIER_VAL", "'" + UUID.randomUUID() + "'",
                    "CI_HASH", "UNHEX(SHA2('nq-ci-" + m + "', 256))"));
            clone("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + m, "EMAIL_HASH", "UNHEX(SHA2('nq-em-" + m + "', 256))",
                    "MOBILE_PHONE_NUMBER_HASH", "UNHEX(SHA2('nq-ph-" + m + "', 256))", "NICKNAME_NM", "'nq" + m + "'", "DEFAULT_DELIVERY_ADDRESS_ID", "NULL"));
        }
    }

    @AfterEach
    void clean() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", BASE);
        List<Long> mine = jdbc.queryForList("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE CREATED_AT >= '2026-12-06' AND INQUIRY_NO LIKE 'Q202612%'", Long.class);
        for (long id : mine) {
            jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'CLM_INQUIRY' AND TARGET_ROW_ID = ?", id);
            jdbc.update("DELETE f FROM CLM_INQUIRY_ATTACHMENT f JOIN CLM_INQUIRY_MESSAGE m ON m.INQUIRY_MESSAGE_ID = f.INQUIRY_MESSAGE_ID WHERE m.INQUIRY_ID = ?", id);
            jdbc.update("DELETE FROM CLM_INQUIRY_EVALUATION WHERE INQUIRY_ID = ?", id);
            jdbc.update("UPDATE CLM_INQUIRY_MESSAGE SET CORRECTED_INQUIRY_MESSAGE_ID = NULL WHERE INQUIRY_ID = ?", id);
            jdbc.update("DELETE FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ?", id);
            jdbc.update("UPDATE CLM_INQUIRY SET PARENT_INQUIRY_ID = NULL WHERE PARENT_INQUIRY_ID = ?", id);
        }
        for (long id : mine) jdbc.update("DELETE FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", id);
        jdbc.update("DELETE FROM CLM_PRODUCT_QNA WHERE CREATED_AT >= '2026-12-06'");
        jdbc.update("DELETE FROM CLM_FAQ WHERE FAQ_QUESTION_CN LIKE '시험:%'");
        jdbc.update("DELETE FROM SYS_PII_ARCHIVE WHERE MEMBER_ID > ?", BASE);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD LIKE 'CLM_INQUIRY%'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'CLM_INQUIRY%')");
        jdbc.update("DELETE FROM MBR_SANCTION WHERE MEMBER_ID > ?", BASE);
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", BASE);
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

    /** n번째 회원이 산 상품 */
    private Item buy(int n) {
        long id = BASE + n, member = BASE + n;
        String no = "20261128-NQ" + String.format("%04d", 2222 + n).replace('0', 'A').replace('1', 'B');
        clone("ORD_ORDER", "ORDER_ID = 1", Map.of("ORDER_ID", "" + id, "ORDER_NO", "'" + no + "'", "MEMBER_ID", "" + member, "ORDER_REQUEST_KEY_VAL", "'inquiry-test-" + id + "'"));
        clone("ORD_ORDER_ITEM", "ORDER_ITEM_ID = 1", Map.of("ORDER_ITEM_ID", "" + id, "ORDER_ID", "" + id, "ORDER_ITEM_NO", "'" + no + "-01'"));
        String at = "'" + DELIVERED.toString().replace('T', ' ') + ":00'";
        clone("ORD_ORDER_ITEM_DETAIL", "ORDER_ITEM_ID = 1", Map.of("ORDER_ITEM_ID", "" + id, "DELIVERED_AT", at, "PURCHASE_CONFIRMED_AT", at, "FINAL_STATUS_REACHED_AT", at));
        return new Item(member, id, no, no + "-01");
    }

    private static MultipartFile photo(int w, int h) {
        try {
            return new MockMultipartFile("photos", "a.jpg", "image/jpeg", com.shop.common.photo.PhotoSanitizerTest.bytes(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpeg"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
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

    // ---------------------------------------------------------------- 도우미

    private void inTx(Runnable r) {
        new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(s -> r.run());
    }

    private static Input input(String type, Item i) {
        return new Input(type, "언제 오나요", "어제 온다고 했는데 아직이에요", i == null ? null : i.orderNo, null, null, null, null, null);
    }

    private int opened;

    private String open(int n) {   // 제목이 같으면 다시 보낸 것으로 보므로 매번 다르게
        return inquiries.open(BASE + n, new Input("DELIVERY_STATUS", "언제 오나요 " + ++opened, "어제 온다고 했는데 아직이에요", null, null, null, null, null, null), List.of(), SalesChannel.PC);
    }

    private int qty(Item i) {
        return jdbc.queryForObject("SELECT ORDER_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Integer.class, i.orderItemId);
    }

    private long id(String no) {
        return jdbc.queryForObject("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Long.class, no);
    }

    private int ver(String no) {
        return jdbc.queryForObject("SELECT ROW_VER FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Integer.class, no);
    }

    private String state(String no) {
        return jdbc.queryForObject("SELECT CONCAT_WS('/', INQUIRY_STATUS_CD, CLOSE_REASON_CD) FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", String.class, no);
    }

    private LocalDateTime due(String no) {
        return jdbc.queryForObject("SELECT DUE_AT FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", LocalDateTime.class, no);
    }

    private void answer(String no, boolean askBack) {
        admin.answer(id(no), ver(no), "오늘 출발했습니다", askBack, null, ROOT);
    }

    private static void refused(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> body, String key) {
        return (List<Map<String, Object>>) body.get(key);
    }

    private void ran(com.shop.batch.BatchRunRow r) {
        assertThat(r.batchRunStatusCd).as(jdbc.queryForList("SELECT ERROR_SUMMARY_CN FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", r.batchRunId).toString()).isEqualTo("SUCCEEDED");
    }

    // ---------------------------------------------------------------- 문의

    @Test
    @DisplayName("묻고 답하기: 목표 시각은 영업일로 정하고, 답하면 비우고 알린다. 이어 물으면 다시 처리 중. 메모와 상담원 이름은 고객에게 없다")
    void talk() {
        String no = open(1);
        assertThat(no).matches("Q20261206-\\d{6}");
        assertThat(state(no)).isEqualTo("RECEIVED");
        assertThat(due(no)).as("일요일에 받으면 월요일 같은 시각").isEqualTo(LocalDateTime.of(2026, 12, 7, 12, 0));
        admin.assign(id(no), ver(no), ROOT);
        assertThat(state(no)).isEqualTo("IN_PROGRESS");
        admin.memo(id(no), "택배사에 전화함", ROOT);
        answer(no, false);
        assertThat(state(no)).isEqualTo("ANSWERED");
        assertThat(due(no)).isNull();
        assertThat(jdbc.queryForList("SELECT NOTIFICATION_CHANNEL_CD FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_ANSWERED'", String.class)).containsExactly("ALIMTALK");
        assertThat(queries.mine(BASE + 1, (String) null).items()).singleElement().satisfies(x -> assertThat(x).containsEntry("unread", true));

        Map<String, Object> mine = queries.mineOne(BASE + 1, no);
        assertThat(mine).containsEntry("canReply", true).containsEntry("canWithdraw", false).containsEntry("replyUntil", NOW.plusDays(7)).doesNotContainKeys("dueAt", "assignedAdminUserId");
        assertThat(list(mine, "messages")).extracting(m -> m.get("writer")).containsExactly("CUSTOMER", "AGENT");
        assertThat(mine.toString()).doesNotContain("택배사에 전화함").doesNotContain("adminName");
        assertThat(queries.mine(BASE + 1, (String) null).items()).singleElement().satisfies(x -> assertThat(x).containsEntry("unread", false));

        clock.set(NOW.plusDays(6));
        inquiries.reply(BASE + 1, no, "아직도 안 왔어요", List.of());
        assertThat(state(no)).isEqualTo("IN_PROGRESS");
        assertThat(due(no)).isAfter(NOW.plusDays(6));
        LocalDateTime first = due(no);
        clock.set(NOW.plusDays(6).plusHours(3));
        inquiries.reply(BASE + 1, no, "한 가지 더요", List.of());
        assertThat(due(no)).as("이미 기다리는 중이면 목표를 늦추지 않는다").isEqualTo(first);
        answer(no, true);
        assertThat(state(no)).isEqualTo("WAITING_CUSTOMER");
        InquiryQueryService.Detail d = queries.detail(id(no));
        assertThat(list(d.body(), "messages")).hasSize(6).anySatisfy(m -> assertThat(m).containsEntry("memo", true).containsEntry("body", "택배사에 전화함"));
        assertThat(list(d.body(), "history")).extracting(h -> h.get("afterStatus")).containsExactly("RECEIVED", "IN_PROGRESS", "ANSWERED", "IN_PROGRESS", "WAITING_CUSTOMER");
    }

    @Test
    @DisplayName("남의 것: 남의 문의와 주문은 없는 것과 같다. 미수령 신고는 그 주문의 상품과 수량까지만. 아직 열지 않은 유형은 거절")
    void others() {
        Item a = buy(1), b = buy(2);
        String no = inquiries.open(a.memberId, new Input("DELIVERY_SHORTAGE_DAMAGE", "하나가 없어요", "상자에 없었어요", a.orderNo, a.orderItemNo, null, null,
                List.of(new Report(a.orderItemNo, "SHORTAGE", 1)), null), List.of(), SalesChannel.PC);
        assertThat(list(queries.detail(id(no)).body(), "deliveryReport")).singleElement().satisfies(x -> assertThat(x).containsEntry("orderItemNo", a.orderItemNo).containsEntry("qty", 1));
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> queries.mineOne(b.memberId, no));
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> inquiries.reply(b.memberId, no, "저도요", List.of()));
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> inquiries.withdraw(b.memberId, no));
        refused(ErrorCode.ORDER_NOT_FOUND, () -> inquiries.open(b.memberId, input("DELIVERY_STATUS", a), List.of(), SalesChannel.PC));
        refused(ErrorCode.ORDER_NOT_FOUND, () -> inquiries.open(b.memberId, new Input("RETURN", "반품", "반품이요", b.orderNo, a.orderItemNo, null, null, null, null), List.of(), SalesChannel.PC));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> inquiries.open(a.memberId, new Input("DELIVERY_SHORTAGE_DAMAGE", "없어요", "없어요", a.orderNo, null, null, null,
                List.of(new Report(a.orderItemNo, "SHORTAGE", 999)), null), List.of(), SalesChannel.PC));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> inquiries.open(a.memberId, new Input("DELIVERY_SHORTAGE_DAMAGE", "둘 다", "둘 다", a.orderNo, null, null, null,
                List.of(new Report(a.orderItemNo, "SHORTAGE", qty(a)), new Report(a.orderItemNo, "DAMAGE", 1)), null), List.of(), SalesChannel.PC));
        for (String closed : List.of("PRIVACY_REQUEST", "RIGHTS_INFRINGEMENT", "EXCHANGE", "DELIVERY"))
            refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> inquiries.open(a.memberId, input(closed, null), List.of(), SalesChannel.PC));
        assertThat(queries.options().types()).extracting(InquiryQueryService.TypeView::code).contains("DELIVERY_STATUS").doesNotContain("PRIVACY_REQUEST", "EXCHANGE");
    }

    @Test
    @DisplayName("철회와 끝난 문의: 답변 전에만 거두고, 끝난 문의와 7일이 지난 답변에는 이어 쓸 수 없어 새 문의로 잇는다")
    void ended() {
        String a = open(1), b = open(1);
        inquiries.withdraw(BASE + 1, a);
        inquiries.withdraw(BASE + 1, a);
        assertThat(state(a)).isEqualTo("WITHDRAWN");
        refused(ErrorCode.INQUIRY_CLOSED, () -> inquiries.reply(BASE + 1, a, "다시요", List.of()));
        answer(b, false);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> inquiries.withdraw(BASE + 1, b));
        clock.set(NOW.plusDays(7));
        refused(ErrorCode.INQUIRY_CLOSED, () -> inquiries.reply(BASE + 1, b, "늦었나요", List.of()));
        String c = inquiries.open(BASE + 1, new Input("DELIVERY_STATUS", "이어서", "이어서 묻습니다", null, null, null, null, null, b), List.of(), SalesChannel.APP);
        assertThat(queries.mineOne(BASE + 1, c)).containsEntry("parentInquiryNo", b);
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> inquiries.open(BASE + 2, new Input("DELIVERY_STATUS", "이어서", "남의 문의", null, null, null, null, null, b), List.of(), SalesChannel.APP));
        assertThat(jdbc.queryForObject("SELECT PII_RETENTION_END_DT FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", LocalDate.class, a)).isEqualTo(NOW.toLocalDate().plusYears(3));
    }

    @Test
    @DisplayName("사진: 본인만 보고, 담당자가 신분증을 지우면 파일이 없어지고 고객에게 안내가 남는다. 저장이 되돌려지면 파일도 남지 않는다")
    void photos() {
        String no = inquiries.open(BASE + 1, input("DELIVERY_STATUS", null), List.of(photo(40, 40), photo(30, 30)), SalesChannel.PC);
        long photo = ((Number) list(list(queries.mineOne(BASE + 1, no), "messages").getFirst(), "photos").getFirst().get("attachmentId")).longValue();
        assertThat(queries.myFile(BASE + 1, no, photo)).isNotEmpty();
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> queries.myFile(BASE + 2, no, photo));
        String path = jdbc.queryForObject("SELECT FILE_URL FROM CLM_INQUIRY_ATTACHMENT WHERE INQUIRY_ATTACHMENT_ID = ?", String.class, photo);
        assertThat(path).startsWith("inquiries/");
        admin.deleteFile(id(no), ver(no), photo);
        assertThatThrownBy(() -> storage.read(path)).isInstanceOf(RuntimeException.class);
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> queries.myFile(BASE + 1, no, photo));
        assertThat(list(queries.mineOne(BASE + 1, no), "messages")).extracting(m -> m.get("event")).contains("SENSITIVE_FILE_DELETED");
        refused(ErrorCode.INQUIRY_PHOTO_INVALID, () -> inquiries.open(BASE + 1, input("DELIVERY_STATUS", null), List.of(new MockMultipartFile("photos", "a.jpg", "image/jpeg", "<svg/>".getBytes())), SalesChannel.PC));
        refused(ErrorCode.INQUIRY_PHOTO_INVALID, () -> inquiries.open(BASE + 1, input("DELIVERY_STATUS", null), Collections.nCopies(6, photo(20, 20)), SalesChannel.PC));
    }

    @Test
    @DisplayName("담당자 화면: 옛 화면의 저장은 거절. 숨긴 글은 고객에게 없다. 정정은 앞 답변만. 권한 없는 관리자는 담당이 될 수 없다")
    void agents() {
        String no = open(1);
        answer(no, false);
        int old = ver(no) - 1;
        assertThatThrownBy(() -> admin.answer(id(no), old, "늦은 답", false, null, ROOT)).isInstanceOf(com.shop.common.persistence.RowVersionConflictException.class);
        long wrong = ((Number) list(queries.mineOne(BASE + 1, no), "messages").getLast().get("messageId")).longValue(), question = ((Number) list(queries.mineOne(BASE + 1, no), "messages").getFirst().get("messageId")).longValue();
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> admin.answer(id(no), ver(no), "바로잡습니다", false, question, ROOT));
        admin.answer(id(no), ver(no), "바로잡습니다", false, wrong, ROOT);
        admin.hideMessage(id(no), ver(no), wrong, "다른 고객의 주소", ROOT);
        assertThat(list(queries.mineOne(BASE + 1, no), "messages")).extracting(m -> m.get("body")).containsExactly("어제 온다고 했는데 아직이에요", "바로잡습니다");
        assertThat(list(queries.detail(id(no)).body(), "messages")).hasSize(3);
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> admin.assign(id(no), ver(no), 3));
        admin.close(id(no), ver(no), "AGENT_CLOSED");
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> admin.answer(id(no), ver(no), "끝난 뒤", false, null, ROOT));
        admin.memo(id(no), "끝난 뒤의 메모", ROOT);
        assertThat(queries.search("CLOSED", null, null, false, false, false, false, no, null, null, null, null, null, null, null).totalCnt()).isEqualTo(1);
        assertThat(queries.search(null, "DELIVERY_STATUS", ROOT, false, true, true, false, null, "M1", "20261209-XXXXXX", NOW.toLocalDate(), NOW.toLocalDate(), "NEW", 1, 10).totalCnt()).isZero();
        assertThat(queries.counts(ROOT)).containsKeys("unassigned", "mine", "overdue", "open");
    }

    @Test
    @DisplayName("문의 제한: 상품 문의, 기타 문의, 상품 Q&A만 막는다. 산 주문의 배송·환불·반품, 회원 정보(이의)는 받고 이어 묻기도 같다. 주문을 고르지 않은 환불 문의와 남의 주문은 받지 않는다 (CL-223 A)")
    void sanctioned() {
        Item mine = buy(1), other = buy(2);
        String product = inquiries.open(BASE + 1, input("OTHER_INQUIRY", null), List.of(), SalesChannel.PC), order = inquiries.open(BASE + 1, input("PAYMENT_REFUND", mine), List.of(), SalesChannel.PC);
        jdbc.update("INSERT INTO MBR_SANCTION (MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT,"
                + " REQUESTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'INQUIRY', 'ADMIN', 'INQUIRYTEST', 'ACTIVE', ?, ?, ?, 1, 'ADMIN', '1')", BASE + 1, NOW, NOW, NOW.plusDays(7));
        for (String type : List.of("OTHER_INQUIRY", "PRODUCT_INFO", "BENEFIT", "PAYMENT_REFUND"))
            refused(ErrorCode.INQUIRY_RESTRICTED, () -> inquiries.open(BASE + 1, input(type, null), List.of(), SalesChannel.PC));
        refused(ErrorCode.INQUIRY_RESTRICTED, () -> inquiries.open(BASE + 1, input("OTHER_INQUIRY", mine), List.of(), SalesChannel.PC));
        refused(ErrorCode.INQUIRY_RESTRICTED, () -> questions.ask(BASE + 1, SalesChannel.PC, styleNo, new QuestionService.Input("OTHER", "질문", false, null, null)));
        refused(ErrorCode.INQUIRY_RESTRICTED, () -> inquiries.reply(BASE + 1, product, "이어서", List.of()));
        assertThatThrownBy(() -> inquiries.open(BASE + 1, input("PAYMENT_REFUND", other), List.of(), SalesChannel.PC)).isInstanceOf(BusinessException.class);
        for (String type : List.of("DELIVERY_STATUS", "ORDER_CHANGE", "RETURN")) inquiries.open(BASE + 1, input(type, mine), List.of(), SalesChannel.PC);
        inquiries.open(BASE + 1, input("ACCOUNT", null), List.of(), SalesChannel.PC);
        inquiries.reply(BASE + 1, order, "환불은 언제 되나요", List.of());
        inquiries.open(BASE + 2, input("OTHER_INQUIRY", null), List.of(), SalesChannel.PC);
        clock.set(NOW.plusDays(7));
        inquiries.open(BASE + 1, input("OTHER_INQUIRY", null), List.of(), SalesChannel.PC);
    }

    @Test
    @DisplayName("답변 자동 갱신: 새 답, 되묻기, 글 숨김, 종료 때 version이 바뀐다. 내부 메모와 그냥 여는 것으로는 바뀌지 않고, 확인만 해서는 읽은 것이 되지 않는다. 남의 문의는 404")
    void version() {
        String no = open(1);
        var v0 = queries.version(BASE + 1, no);
        admin.memo(id(no), "내부 메모", ROOT);
        queries.mineOne(BASE + 1, no);
        assertThat(queries.version(BASE + 1, no)).isEqualTo(v0);
        admin.answer(id(no), ver(no), "내일 도착합니다", false, null, ROOT);
        var v1 = queries.version(BASE + 1, no);
        assertThat(v1.version()).isGreaterThan(v0.version());
        assertThat(v1.status()).isEqualTo("ANSWERED");
        assertThat(((Number) queries.summary(BASE + 1).get("unread")).intValue()).isEqualTo(1);
        long message = (long) list(queries.mineOne(BASE + 1, no), "messages").getLast().get("messageId");
        admin.hideMessage(id(no), ver(no), message, "다른 고객의 정보", ROOT);
        assertThat(queries.version(BASE + 1, no).version()).isGreaterThan(v1.version());
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> queries.version(BASE + 2, no));
    }

    // ---------------------------------------------------------------- 배치

    @Test
    @DisplayName("저절로 닫기: 답변 뒤 7일과 되물은 뒤 7일만. 처리 중, 보류한 것, 끝나지 않은 환불이 걸린 것은 날짜가 지나도 그대로")
    void autoClose() {
        Item i = buy(3);
        String answered = open(1), waiting = open(1), working = open(1), held = open(1), refund = inquiries.open(i.memberId, input("PAYMENT_REFUND", i), List.of(), SalesChannel.PC);
        for (String no : List.of(answered, held, refund)) answer(no, false);
        answer(waiting, true);
        admin.assign(id(working), ver(working), ROOT);
        admin.hold(id(held), ver(held), "택배사와 다투는 중");
        clone("PAY_REFUND_REQUEST", "REFUND_REQUEST_ID = 1", Map.of("REFUND_REQUEST_ID", "" + (BASE + 3), "ORDER_ID", "" + i.orderItemId, "REFUND_REQUEST_KEY_VAL", "'NQ:" + BASE + "'",
                "REFUND_REQUEST_STATUS_CD", "'REQUESTED'", "NEXT_PROCESS_AT", "NOW(6)", "COMPLETED_AT", "NULL", "PAYMENT_REFUND_COMPLETED_AMT", "0", "POINT_RESTORE_COMPLETED_AMT", "0", "DEPOSIT_RESTORE_COMPLETED_AMT", "0"));
        clock.set(NOW.plusDays(7).minusHours(12));
        ran(jobs.autoClose());
        assertThat(state(answered)).isEqualTo("ANSWERED");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'CLM_INQUIRY_AUTO_CLOSE')");
        clock.set(NOW.plusDays(8));
        ran(jobs.autoClose());
        assertThat(state(answered)).isEqualTo("CLOSED/ANSWER_PERIOD_PASSED");
        assertThat(state(waiting)).isEqualTo("CLOSED/NO_CUSTOMER_RESPONSE");
        assertThat(state(working)).isEqualTo("IN_PROGRESS");
        assertThat(state(held)).isEqualTo("ANSWERED");
        assertThat(state(refund)).as("끝나지 않은 환불").isEqualTo("ANSWERED");
        assertThat(list(queries.mineOne(BASE + 1, answered), "messages").getLast()).containsEntry("event", "AUTO_CLOSED");
    }

    @Test
    @DisplayName("기한 알림: 담당자에게, 담당이 없으면 처리하는 모두에게 하루 한 통. 밤에는 보내지 않는다")
    void deadline() {
        String mine = open(1);
        admin.assign(id(mine), ver(mine), ROOT);
        clock.set(LocalDateTime.of(2026, 12, 7, 8, 5));
        ran(jobs.monitor());
        String sent = "SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_DEADLINE_ALERT' AND ADMIN_USER_ID = " + ROOT;   // 테스트 데이터의 문의는 다른 담당자에게 간다
        assertThat(jdbc.queryForObject(sent, Integer.class)).isZero();
        clock.set(LocalDateTime.of(2026, 12, 7, 9, 5));
        ran(jobs.monitor());
        assertThat(jdbc.queryForObject(sent, Integer.class)).isEqualTo(1);
        clock.set(LocalDateTime.of(2026, 12, 7, 13, 5));
        ran(jobs.monitor());
        assertThat(jdbc.queryForObject(sent, Integer.class)).as("같은 날은 한 통").isEqualTo(1);
        admin.close(id(mine), ver(mine), "AGENT_CLOSED");
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_DEADLINE_ALERT'");
        clock.set(NOW);
        open(2);
        clock.set(LocalDateTime.of(2026, 12, 7, 14, 5));
        ran(jobs.monitor());
        assertThat(jdbc.queryForObject(sent, Integer.class)).as("담당이 없는 것은 처리할 권한이 있는 모두에게").isEqualTo(1);
    }

    @Test
    @DisplayName("탈퇴와 파기: 내용은 암호화해 옮기고 운영 행에는 남지 않는다. 답을 기다리던 것은 닫힌다. 3년 뒤 파일, 가리키는 칸, 글이 차례로 없어지고 번호는 다시 쓰지 않는다")
    void withdrawAndPurge() {
        Item i = buy(1);
        String no = inquiries.open(BASE + 1, input("DELIVERY_STATUS", i), List.of(photo(40, 40)), SalesChannel.PC), child = inquiries.open(BASE + 1,
                new Input("DELIVERY_STATUS", "이어서", "이어서", null, null, null, null, null, no), List.of(), SalesChannel.PC);
        String path = jdbc.queryForObject("SELECT f.FILE_URL FROM CLM_INQUIRY_ATTACHMENT f JOIN CLM_INQUIRY_MESSAGE m ON m.INQUIRY_MESSAGE_ID = f.INQUIRY_MESSAGE_ID WHERE m.INQUIRY_ID = ?", String.class, id(no));
        long q = questions.ask(BASE + 1, SalesChannel.PC, styleNo, new QuestionService.Input("SIZE", "제 키는 170이에요", false, null, null));
        long inquiry = id(no);
        admin.memo(inquiry, "메모", ROOT);
        jdbc.update("UPDATE CLM_INQUIRY SET AUTO_CLOSE_HOLD_REASON_CN = '김민수 님 분쟁' WHERE INQUIRY_ID = ?", inquiry);
        jdbc.update("UPDATE CLM_INQUIRY_MESSAGE SET HIDDEN_AT = ?, HIDDEN_BY_ADMIN_USER_ID = 1, HIDDEN_REASON_CN = '김민수 님 전화번호' WHERE INQUIRY_ID = ? AND WRITER_TYPE_CD = 'CUSTOMER'", NOW.plusHours(1), inquiry);
        jdbc.update("UPDATE CLM_PRODUCT_QNA SET HIDDEN_AT = ?, HIDDEN_BY_ADMIN_USER_ID = 1, HIDDEN_REASON_CD = 'OTHER', HIDDEN_REASON_CN = '김민수 님 요청' WHERE PRODUCT_QNA_ID = ?", NOW.plusHours(1), q);
        inTx(() -> withdrawals.onWithdrawn(BASE + 1, NOW.plusHours(5)));
        for (String left : List.of("SELECT COUNT(*) FROM CLM_INQUIRY WHERE AUTO_CLOSE_HOLD_REASON_CN LIKE '%김민수%'", "SELECT COUNT(*) FROM CLM_INQUIRY_MESSAGE WHERE HIDDEN_REASON_CN LIKE '%김민수%'",
                "SELECT COUNT(*) FROM CLM_PRODUCT_QNA WHERE HIDDEN_REASON_CN LIKE '%김민수%'")) assertThat(jdbc.queryForObject(left, Integer.class)).as(left).isZero();
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", inquiry);
        assertThat(r).containsEntry("INQUIRY_STATUS_CD", "CLOSED").containsEntry("CLOSE_REASON_CD", "MEMBER_WITHDRAWN");
        assertThat(r.get("MEMBER_ID")).isNull();
        assertThat(r.get("INQUIRY_TITLE_NM")).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ? AND MESSAGE_BODY_CN IS NOT NULL", Integer.class, inquiry)).isZero();
        assertThat(jdbc.queryForMap("SELECT MEMBER_ID, QUESTION_BODY_CN FROM CLM_PRODUCT_QNA WHERE PRODUCT_QNA_ID = ?", q).values()).containsOnlyNulls();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ARCHIVE WHERE MEMBER_ID = ?", Integer.class, BASE + 1)).isEqualTo(3);
        assertThatThrownBy(() -> storage.read(path)).isInstanceOf(RuntimeException.class);
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> queries.detail(inquiry));
        assertThat(questions.list(SalesChannel.PC, styleNo, null, null).items()).noneMatch(x -> ((Number) x.get("questionId")).longValue() == q);

        jdbc.update("UPDATE CLM_INQUIRY SET PII_RETENTION_BASE_DT = '2030-01-01', PII_RETENTION_END_DT = '2033-01-01' WHERE INQUIRY_NO = ?", child);
        clock.set(LocalDateTime.of(2029, 12, 7, 3, 55));
        ran(jobs.purge());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", Integer.class, inquiry)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_PRODUCT_QNA WHERE PRODUCT_QNA_ID = ?", Integer.class, q)).isZero();
        assertThat(jdbc.queryForObject("SELECT PARENT_INQUIRY_ID FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Long.class, child)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'INQUIRY_NO' AND RETIRED_KEY_VAL = ?", Integer.class, no)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 만족도와 악성 표시 (CL-224 A, IM-1419 B)

    private void close(String no) {
        admin.close(id(no), ver(no), "AGENT_CLOSED");
    }

    private long customerMessage(String no) {
        return jdbc.queryForObject("SELECT MIN(INQUIRY_MESSAGE_ID) FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ? AND WRITER_TYPE_CD = 'CUSTOMER'", Long.class, id(no));
    }

    @Test
    @DisplayName("만족도: 상담원이 답하고 끝난 문의에 한 번, 7일 안에만. 답 없이 닫거나 철회한 문의에는 묻지 않는다. 남의 문의에는 남기지 못한다. 낮은 점수로 악성 표시가 생기지 않는다")
    @SuppressWarnings("unchecked")
    void satisfaction() {
        String no = open(1), silent = open(1), gone = open(1);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.submit(BASE + 1, no, 5, null));
        answer(no, false);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.submit(BASE + 1, no, 5, null));
        close(no);
        close(silent);
        inquiries.withdraw(BASE + 1, gone);
        for (String x : List.of(silent, gone)) {
            assertThat(queries.mineOne(BASE + 1, x)).containsEntry("satisfaction", null).containsEntry("canRate", false);
            refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.submit(BASE + 1, x, 5, null));
        }
        assertThat(queries.mineOne(BASE + 1, no)).containsEntry("canRate", true);
        for (Integer bad : Arrays.asList(null, 0, 6)) refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> evaluations.submit(BASE + 1, no, bad, null));
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> evaluations.submit(BASE + 2, no, 1, null));
        evaluations.submit(BASE + 1, no, 1, " 답이 늦었어요 ");
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.submit(BASE + 1, no, 5, null));
        assertThat((Map<String, Object>) queries.detail(id(no)).body().get("satisfaction")).containsEntry("score", 1).containsEntry("comment", "답이 늦었어요").containsEntry("until", NOW.plusDays(7));
        assertThat(queries.detail(id(no)).body()).containsEntry("abuse", null);

        String late = open(2);
        answer(late, false);
        close(late);
        clock.set(NOW.plusDays(7));
        assertThat(queries.mineOne(BASE + 2, late)).containsEntry("canRate", false);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.submit(BASE + 2, late, 5, null));
    }

    @Test
    @DisplayName("만족도의 달별 합계: 물은 문의만 분모에 넣고, 문의가 없는 달은 0이다. 응답이 적으면 표본이 적다고 알린다")
    void satisfactionMonthly() {
        var before = evaluations.monthly(1).getFirst();
        for (int n = 1; n <= 3; n++) {
            String no = open(n);
            answer(no, false);
            close(no);
            if (n < 3) evaluations.submit(BASE + n, no, n == 1 ? 5 : 2, null);
        }
        close(open(4));
        var after = evaluations.monthly(6);
        assertThat(after).hasSize(6);
        assertThat(after.getLast().month()).isEqualTo("2026-12");
        assertThat(after.getLast().closedCnt() - before.closedCnt()).isEqualTo(3);
        assertThat(after.getLast().ratedCnt() - before.ratedCnt()).isEqualTo(2);
        assertThat(after.getLast().smallSample()).isTrue();
        if (before.closedCnt() == 0) assertThat(after.getLast()).satisfies(m -> {
            assertThat(m.responsePercent()).isEqualTo(67);
            assertThat(m.averageScore()).isEqualByComparingTo("3.5");
        });
        assertThat(after.getFirst()).satisfies(m -> assertThat(m.closedCnt()).isZero()).satisfies(m -> assertThat(m.averageScore()).isNull());
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> evaluations.monthly(25));
    }

    @Test
    @DisplayName("악성 표시: 고객이 쓴 글 하나에만, 기타면 자세한 글을 꼭. 고객에게 보이지 않고 회원은 계속 문의한다. 거두면 비우고 무엇이었는지는 작업 로그에 남는다")
    @SuppressWarnings("unchecked")
    void abuse() {
        String no = open(1), other = open(2);
        answer(no, true);
        long id = id(no), mine = customerMessage(no), theirs = customerMessage(other);
        long agent = jdbc.queryForObject("SELECT MIN(INQUIRY_MESSAGE_ID) FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ? AND WRITER_TYPE_CD = 'AGENT'", Long.class, id);
        for (Long bad : Arrays.asList(null, theirs, agent)) refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> evaluations.mark(id, ver(no), bad, "INSULT", null, ROOT));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> evaluations.mark(id, ver(no), mine, "OTHER", " ", ROOT));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> evaluations.mark(id, ver(no), mine, "LOW_SCORE", null, ROOT));
        int seen = ver(no);
        evaluations.mark(id, seen, mine, "INSULT", "김민수 님이 욕설", ROOT);
        assertThatThrownBy(() -> evaluations.unmark(id, seen, "잘못 봄", ROOT)).isInstanceOf(com.shop.common.persistence.RowVersionConflictException.class);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.mark(id, ver(no), mine, "THREAT", null, ROOT));
        assertThat((Map<String, Object>) queries.detail(id).body().get("abuse")).containsEntry("messageId", mine).containsEntry("reason", "INSULT").containsEntry("markedAt", NOW);
        assertThat(queries.mineOne(BASE + 1, no)).doesNotContainKey("abuse");
        assertThat(queries.mineOne(BASE + 1, no).toString()).doesNotContain("INSULT").doesNotContain("김민수");
        assertThat(queries.search(null, null, null, false, false, false, true, no, null, null, null, null, null, null, null).items()).singleElement().satisfies(x -> assertThat(x).containsEntry("abuse", true));
        assertThat(open(1)).isNotBlank();

        evaluations.unmark(id, ver(no), "잘못 표시함", ROOT);
        assertThat(queries.detail(id).body()).containsEntry("abuse", null);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> evaluations.unmark(id, ver(no), "또", ROOT));
        List<Map<String, Object>> log = jdbc.queryForList("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'CLM_INQUIRY' AND TARGET_ROW_ID = ?", id);
        assertThat(log.toString()).contains("문의 악성 표시 거둠").contains("잘못 표시함").contains("INSULT").doesNotContain("김민수");

        // 표시만 있던 행에도 만족도를 이어서 묻고, 탈퇴하면 사람이 쓴 글만 빠진다
        evaluations.mark(id, ver(no), mine, "OTHER", "김민수 님 글", ROOT);
        close(no);
        evaluations.submit(BASE + 1, no, 2, "김민수입니다");
        inTx(() -> withdrawals.onWithdrawn(BASE + 1, NOW.plusHours(5)));
        assertThat(jdbc.queryForMap("SELECT * FROM CLM_INQUIRY_EVALUATION WHERE INQUIRY_ID = ?", id)).containsEntry("ABUSE_REASON_CD", "OTHER").satisfies(e -> {
            assertThat(((Number) e.get("SATISFACTION_SCORE_VAL")).intValue()).isEqualTo(2);
            assertThat(e.toString()).doesNotContain("김민수");
            assertThat(e.toString()).doesNotContain("" + (BASE + 1));
        });
        clock.set(LocalDateTime.of(2029, 12, 7, 3, 55));
        ran(jobs.purge());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY_EVALUATION WHERE INQUIRY_ID = ?", Integer.class, id)).isZero();
    }

    // ---------------------------------------------------------------- 상품 Q&A, 자주 묻는 질문

    @Test
    @DisplayName("상품 Q&A: 비밀글은 목록에 본문이 없고 본인에게는 있다. 답변이 달리면 고칠 수 없다. 숨기면 목록에서 빠지고, 작성자가 지운 것은 관리자가 되살리지 못한다")
    void questionsFlow() {
        long id = questions.ask(BASE + 1, SalesChannel.PC, styleNo, new QuestionService.Input("SIZE", "비밀이에요", true, null, null));
        Map<String, Object> pub = questions.list(SalesChannel.PC, styleNo, null, null).items().stream().filter(x -> ((Number) x.get("questionId")).longValue() == id).findFirst().orElseThrow();
        assertThat(pub).containsEntry("secret", true);
        assertThat(pub.toString()).doesNotContain("비밀이에요").doesNotContain("nq" + (BASE + 1));
        assertThat(questions.mine(BASE + 1, null).items().getFirst()).containsEntry("question", "비밀이에요");
        refused(ErrorCode.QUESTION_NOT_FOUND, () -> questions.edit(BASE + 2, id, new QuestionService.Input("SIZE", "남의 것", false, null, 0)));
        questions.edit(BASE + 1, id, new QuestionService.Input("SIZE", "고쳤어요", true, null, 0));
        questions.answer(id, 1, "M이 맞습니다", ROOT);
        refused(ErrorCode.QUESTION_ANSWERED, () -> questions.edit(BASE + 1, id, new QuestionService.Input("SIZE", "또 고침", true, null, 2)));
        assertThat(questions.list(SalesChannel.PC, styleNo, "SIZE", null).items().toString()).doesNotContain("M이 맞습니다");
        questions.hide(id, 2, "ABUSIVE", null, ROOT);
        assertThat(questions.list(SalesChannel.PC, styleNo, null, null).items()).noneMatch(x -> ((Number) x.get("questionId")).longValue() == id);
        questions.show(id, 3);
        questions.remove(BASE + 1, id);
        questions.remove(BASE + 1, id);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> questions.show(id, 5));
        assertThat(questions.search("HIDDEN", null, styleNo, null, null).items()).anySatisfy(x -> assertThat(x).containsEntry("hiddenReason", "WRITER_REQUEST"));
        assertThat(questions.detail(id).body()).containsEntry("question", "고쳤어요");
        refused(ErrorCode.PRODUCT_NOT_FOUND, () -> questions.list(SalesChannel.PC, "NONE000", null, null));
    }

    @Autowired com.shop.display.service.SearchDictionaryService dictionary;

    @Test
    @DisplayName("금칙어: 상품 Q&A의 질문과 답변은 저장하지 않고 걸린 말을 알려 준다. 1:1 문의는 받고 상담원에게만 표시하며 고객에게는 보이지 않는다 (IM-1422 A)")
    void bannedWords() {
        long max = jdbc.queryForObject("SELECT MAX(SEARCH_DICTIONARY_ID) FROM PRM_SEARCH_DICTIONARY", Long.class);
        try {
            com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(7), () -> {
                long w = dictionary.create(new com.shop.display.service.SearchDictionaryService.Input("BLOCKED", "멍텅구리", null, null, "PROFANITY", "CONTAINS", List.of(), List.of("QNA", "INQUIRY"), "시험", null, null, null, null, null), 7);
                com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(9), () -> {
                    dictionary.approve(w, jdbc.queryForObject("SELECT ROW_VER FROM PRM_SEARCH_DICTIONARY WHERE SEARCH_DICTIONARY_ID = ?", Integer.class, w), 9);
                    return null;
                });
                return null;
            });
            refused(ErrorCode.BANNED_WORD_FOUND, () -> questions.ask(BASE + 1, SalesChannel.PC, styleNo, new QuestionService.Input("SIZE", "멍텅구리 같은 옷", false, null, null)));
            long id = questions.ask(BASE + 1, SalesChannel.PC, styleNo, new QuestionService.Input("SIZE", "불량이 왔어요. 최악이에요", false, null, null));
            refused(ErrorCode.BANNED_WORD_FOUND, () -> questions.edit(BASE + 1, id, new QuestionService.Input("SIZE", "멍텅구리", false, null, 0)));
            refused(ErrorCode.BANNED_WORD_FOUND, () -> questions.answer(id, 0, "멍텅구리", ROOT));
            String no = inquiries.open(BASE + 1, input("OTHER_INQUIRY", null), List.of(), SalesChannel.PC);
            inquiries.reply(BASE + 1, no, "멍텅구리 환불해 주세요", List.of());
            assertThat(list(queries.detail(id(no)).body(), "messages")).last().satisfies(x -> assertThat((List<?>) x.get("roughWords")).hasSize(1));
            assertThat(list(queries.mineOne(BASE + 1, no), "messages")).allSatisfy(x -> assertThat(x).doesNotContainKey("roughWords"));
        } finally {
            jdbc.update("DELETE FROM PRM_SEARCH_DICTIONARY WHERE SEARCH_DICTIONARY_ID > ?", max);
            jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRM_SEARCH_DICTIONARY'");
        }
    }

    @Test
    @DisplayName("자주 묻는 질문: 끈 것과 지운 것은 고객에게 없고, 고친 뒤의 옛 화면은 거절")
    void faq() {
        long id = faqs.create(new FaqService.Input("DELIVERY", "시험: 언제 오나요?", "보통 이틀 걸립니다", true, 1, true, null), ROOT);
        assertThat(faqs.list()).anySatisfy(f -> assertThat(f).containsEntry("question", "시험: 언제 오나요?").containsEntry("top", true).doesNotContainKey("viewCount"));
        faqs.viewed(id);
        faqs.feedback(id, true);
        assertThat(faqs.all()).anySatisfy(f -> assertThat(f).containsEntry("viewCount", 1).containsEntry("helpfulCount", 1));
        faqs.update(id, new FaqService.Input("DELIVERY", "시험: 언제 오나요?", "하루 걸립니다", false, 1, false, 0), ROOT);
        assertThat(faqs.list()).noneMatch(f -> "시험: 언제 오나요?".equals(f.get("question")));
        refused(ErrorCode.FAQ_NOT_FOUND, () -> faqs.viewed(id));
        assertThatThrownBy(() -> faqs.delete(id, 0, ROOT)).isInstanceOf(com.shop.common.persistence.RowVersionConflictException.class);
        faqs.delete(id, 1, ROOT);
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> faqs.create(new FaqService.Input("DELIVERY_STATUS", "시험: 중분류", "안 됨", true, 1, false, null), ROOT));
    }

    // ---------------------------------------------------------------- 겹침

    @Test
    @DisplayName("겹침: 저절로 닫기와 고객의 글이 같은 순간이면 둘 중 하나만 된다. 닫힌 문의에 글이 붙지 않는다 (10번)")
    void closeWhileReply() throws Exception {
        for (int n = 0; n < 10; n++) {
            clock.set(NOW);
            String no = open(1);
            answer(no, true);   // 고객 답변 대기는 기한이 지나도 닫히기 전까지 쓸 수 있다
            clock.set(NOW.plusDays(8));
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'CLM_INQUIRY_AUTO_CLOSE')");
            List<Object> out = together(List.of(() -> jobs.autoClose().batchRunStatusCd, () -> {
                inquiries.reply(BASE + 1, no, "여기 있어요", List.of());
                return "ok";
            }));
            assertThat(out.getFirst()).isEqualTo("SUCCEEDED");
            if ("ok".equals(out.get(1))) assertThat(state(no)).isEqualTo("IN_PROGRESS");
            else {
                assertThat(out.get(1)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INQUIRY_CLOSED));
                assertThat(state(no)).isEqualTo("CLOSED/NO_CUSTOMER_RESPONSE");
            }
        }
    }

    @Test
    @DisplayName("겹침: 답변, 고객의 글, 새 문의, 탈퇴 확정이 한꺼번에 와도 교착이 없고, 탈퇴한 뒤에 글이 남지 않는다 (8번)")
    void withdrawWhileTalking() throws Exception {
        for (int n = 0; n < 8; n++) {
            clean();
            rows();
            String no = open(1);
            int v = ver(no);
            long id = id(no);
            List<Object> out = together(List.of(() -> { admin.answer(id, v, "답변", false, null, ROOT); return "ok"; }, () -> { inquiries.reply(BASE + 1, no, "저요", List.of()); return "ok"; },
                    () -> { open(1); return "ok"; }, () -> {
                        inTx(() -> {
                            jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", Long.class, BASE + 1);
                            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", BASE + 1);   // 탈퇴 상태의 CHECK를 피해 "정지"로 대신한다
                            withdrawals.onWithdrawn(BASE + 1, NOW);
                        });
                        return "ok";
                    }));
            assertThat(out.get(3)).isEqualTo("ok");
            assertThat(out).allMatch(x -> "ok".equals(x) || x instanceof BusinessException || x instanceof com.shop.common.persistence.RowVersionConflictException, out.toString());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY WHERE MEMBER_ID = ?", Integer.class, BASE + 1)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ? AND MESSAGE_BODY_CN IS NOT NULL", Integer.class, id)).isZero();
        }
    }

    @Test
    @DisplayName("겹침: 답이 끊겨 같은 문의와 같은 글을 여러 번 보내도 한 건이다. 사진 파일도 처음 것만 남는다")
    void resent() throws Exception {
        List<Callable<Object>> work = new ArrayList<>();
        for (int n = 0; n < 5; n++) work.add(() -> inquiries.open(BASE + 1, input("DELIVERY_STATUS", null), List.of(photo(30, 30)), SalesChannel.PC));
        List<Object> out = together(work);
        assertThat(new HashSet<>(out)).as(out.toString()).hasSize(1);
        String no = (String) out.getFirst();
        List<Callable<Object>> replies = new ArrayList<>();
        for (int n = 0; n < 5; n++) replies.add(() -> { inquiries.reply(BASE + 1, no, "아직도요", List.of()); return "ok"; });
        assertThat(together(replies)).containsOnly("ok");
        assertThat(list(queries.mineOne(BASE + 1, no), "messages")).hasSize(2);
        inquiries.reply(BASE + 1, no, "아직도요", List.of(photo(30, 30)));
        inquiries.reply(BASE + 1, no, "아직도요", List.of(photo(90, 60)));
        inquiries.reply(BASE + 1, no, "아직도요", List.of(photo(90, 60)));
        assertThat(list(queries.mineOne(BASE + 1, no), "messages")).as("사진만 다른 글은 따로 남는다").hasSize(4);
        Item a = buy(1);
        String first = inquiries.open(BASE + 1, input("DELIVERY_STATUS", a), List.of(photo(30, 30)), SalesChannel.PC);
        assertThat(first).as("주문만 다른 문의는 새 문의").isNotEqualTo(no);
        assertThat(inquiries.open(BASE + 1, input("DELIVERY_STATUS", a), List.of(photo(30, 30)), SalesChannel.PC)).isEqualTo(first);
        assertThat(inquiries.open(BASE + 1, input("DELIVERY_STATUS", a), List.of(photo(90, 60)), SalesChannel.PC)).as("사진만 다른 문의도 새 문의").isNotEqualTo(first);
        clock.set(NOW.plusMinutes(11));
        assertThat(inquiries.open(BASE + 1, input("DELIVERY_STATUS", null), List.of(), SalesChannel.PC)).as("10분 뒤는 새 문의").isNotEqualTo(no);
    }

    @Test
    @DisplayName("겹침: 질문 15개를 한꺼번에 보내도 하루 한도 10건만 남는다")
    void questionLimit() throws Exception {
        List<Callable<Object>> work = new ArrayList<>();
        for (int n = 0; n < 15; n++) work.add(() -> questions.ask(BASE + 1, SalesChannel.PC, styleNo, new QuestionService.Input("OTHER", "질문", false, null, null)));
        assertThat(together(work).stream().filter(Long.class::isInstance)).hasSize(10);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_PRODUCT_QNA WHERE MEMBER_ID = ?", Integer.class, BASE + 1)).isEqualTo(10);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 로그인 없이는 401, 큰 요청은 413, 관리자는 열람 사유가 있어야 하고 접속 기록이 남는다. MD는 볼 수 없다. FAQ 의견은 브라우저마다 한 번")
    void http() throws Exception {
        List<Map<String, Object>> saved = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, LAST_LOGIN_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 3)");
        try {
            String hash = passwords.encode("Shop!Pass2026");
            for (long id : new long[]{1, 3})
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt("0109000" + String.format("%04d", id)), id);
            String url = "/api/members/me/inquiries";
            MockMultipartFile body = new MockMultipartFile("inquiry", "", "application/json", "{\"type\": \"DELIVERY_STATUS\", \"title\": \"언제\", \"body\": \"언제 와요\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            MockMultipartFile jpg = (MockMultipartFile) photo(60, 60);
            mvc.perform(multipart(url).file(body)).andExpect(status().isUnauthorized());
            mvc.perform(multipart(url).file(body).file(jpg).header("X-Sales-Channel", "PC").header("Authorization", token(BASE + 1))).andExpect(status().isPayloadTooLarge());
            org.springframework.test.web.servlet.request.RequestPostProcessor sized = q -> {
                q.setContent(new byte[1000]);
                return q;
            };
            MvcResult w = mvc.perform(multipart(url).file(body).file(jpg).with(sized).header("X-Sales-Channel", "PC").header("Authorization", token(BASE + 1))).andExpect(status().isCreated()).andReturn();
            String no = com.jayway.jsonpath.JsonPath.read(w.getResponse().getContentAsString(), "$.inquiryNo");
            int photo = com.jayway.jsonpath.JsonPath.read(w.getResponse().getContentAsString(), "$.messages[0].photos[0].attachmentId");
            mvc.perform(get(url + "/summary").header("Authorization", token(BASE + 1))).andExpect(status().isOk()).andExpect(jsonPath("$.waiting").value(1));
            mvc.perform(get(url + "/options").header("Authorization", token(BASE + 1))).andExpect(status().isOk()).andExpect(jsonPath("$.photoMax").value(5));
            mvc.perform(get(url + "/" + no + "/attachments/" + photo).header("Authorization", token(BASE + 1))).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
            mvc.perform(get(url + "/" + no).header("Authorization", token(BASE + 2))).andExpect(status().isNotFound());

            Login md = login("plan.lee", 3), root = login("admin.root", 1);
            String admins = "/api/admin/inquiries", one = admins + "/" + id(no);
            for (String path : List.of(admins, admins + "/counts", one, "/api/admin/product-questions", "/api/admin/faqs"))
                mvc.perform(md.with(get(path)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isForbidden());
            mvc.perform(root.with(get(admins))).andExpect(status().isBadRequest());
            int seen = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = 1", Integer.class);
            mvc.perform(root.with(get(admins)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk());
            mvc.perform(root.with(get(one)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk()).andExpect(jsonPath("$.memberNo").exists());
            mvc.perform(root.with(get(one)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(jsonPath("$.actions[?(@.action == 'ANSWER')].allowed").value(true)).andExpect(jsonPath("$.messages[0].hideable").value(true));
            mvc.perform(root.with(get(admins + "/assignees"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").exists());
            mvc.perform(root.with(get(one + "/attachments/" + photo)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = 1", Integer.class)).isEqualTo(seen + 4);
            mvc.perform(root.with(post(one + "/answer")).header("X-Access-Reason", "CUSTOMER_INQUIRY").contentType(MediaType.APPLICATION_JSON).content("{\"body\": \"내일 갑니다\", \"rowVersion\": " + ver(no) + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANSWERED"));

            MvcResult f = mvc.perform(root.with(post("/api/admin/faqs")).contentType(MediaType.APPLICATION_JSON).content("{\"group\": \"ETC\", \"question\": \"시험: 쿠키\", \"answer\": \"답\"}"))
                    .andExpect(status().isCreated()).andReturn();
            int faq = com.jayway.jsonpath.JsonPath.read(f.getResponse().getContentAsString(), "$.faqId");
            MvcResult v = mvc.perform(post("/api/faqs/" + faq + "/feedback").contentType(MediaType.APPLICATION_JSON).content("{\"helpful\": true}")).andExpect(status().isNoContent()).andReturn();
            mvc.perform(post("/api/faqs/" + faq + "/feedback").cookie(v.getResponse().getCookie("SHOP_FAQ")).contentType(MediaType.APPLICATION_JSON).content("{\"helpful\": true}")).andExpect(status().isNoContent());
            assertThat(jdbc.queryForObject("SELECT HELPFUL_CNT FROM CLM_FAQ WHERE FAQ_ID = ?", Integer.class, faq)).isEqualTo(1);
            mvc.perform(get("/api/faqs")).andExpect(status().isOk());
            mvc.perform(get("/api/products/" + styleNo + "/questions").header("X-Sales-Channel", "PC")).andExpect(status().isOk());
        } finally {
            for (Map<String, Object> a : saved)
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, LAST_LOGIN_AT = ? WHERE ADMIN_USER_ID = ?", a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"),
                        a.get("LAST_LOGIN_AT"), a.get("ADMIN_USER_ID"));
        }
    }
}
