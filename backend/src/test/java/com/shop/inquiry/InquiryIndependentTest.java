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

/** 23번의 독립 시험: 남의 글이 보이지 않는가, 탈퇴 뒤 DB 어디에도 고객의 글이 남지 않는가. 글마다 다른 표식을 넣고 찾는다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, InquiryIndependentTest.Clocks.class})
class InquiryIndependentTest {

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
        @Bean @Primary MovableClock independentInquiryClock() {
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
        List<Long> mine = jdbc.queryForList("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE CREATED_AT >= '2026-12-06' AND INQUIRY_NO LIKE 'Q202612%'", Long.class);
        for (long id : mine) {
            jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'CLM_INQUIRY' AND TARGET_ROW_ID = ?", id);
            jdbc.update("DELETE f FROM CLM_INQUIRY_ATTACHMENT f JOIN CLM_INQUIRY_MESSAGE m ON m.INQUIRY_MESSAGE_ID = f.INQUIRY_MESSAGE_ID WHERE m.INQUIRY_ID = ?", id);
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
    private String token(long memberId) {
        return "Bearer " + new com.shop.common.security.JwtService(jwtProps, clock).issue(com.shop.common.security.TokenAudience.MEMBER, memberId).value();
    }


    static final java.util.regex.Pattern MARK = java.util.regex.Pattern.compile("zq\\d+zq");
    int marks;
    final StringBuilder log = new StringBuilder();
    final Map<String, Integer> did = new TreeMap<>();

    static class Q { long member, id; String no, status = "RECEIVED"; boolean firstAnswered, held; LocalDateTime answeredAt, askedAt; final Set<String> visible = new TreeSet<>(); final List<Object[]> own = new ArrayList<>();
        boolean ended() { return status.equals("CLOSED") || status.equals("WITHDRAWN"); } }

    private String mark() { return "zq" + (++marks) + "zq"; }
    private void inTx(Runnable r) { new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(s -> r.run()); }
    private int ver(Q q) { return jdbc.queryForObject("SELECT ROW_VER FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", Integer.class, q.id); }
    private long lastMessage(Q q) { return jdbc.queryForObject("SELECT MAX(INQUIRY_MESSAGE_ID) FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ?", Long.class, q.id); }
    private static void admin(Runnable r) { com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(ROOT), () -> { r.run(); return null; }); }

    private static MultipartFile named(String name) {
        try {
            return new MockMultipartFile("photos", name, "image/jpeg", com.shop.common.photo.PhotoSanitizerTest.bytes(new BufferedImage(30, 30, BufferedImage.TYPE_INT_RGB), "jpeg"));
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }

    private void say(String s) { log.append(" | ").append(s); did.merge(s.replaceAll(" .*", ""), 1, Integer::sum); }

    /** 시험이 허락한 것만 되고 나머지는 거절되는지 */
    private boolean expect(boolean allowed, String what, Runnable r) {
        try { r.run(); } catch (BusinessException e) {
            assertThat(allowed).as(log + " | " + what + " 이 거절됨: " + e.getMessage()).isFalse();
            say("거절:" + what);
            return false;
        }
        assertThat(allowed).as(log + " | " + what + " 이 받아들여짐").isTrue();
        say(what);
        return true;
    }

    @RepeatedTest(12)
    @DisplayName("[23] 무작위 흐름: 회원 셋이 묻고, 상담원이 답하고 메모하고 숨기고 보류하고 닫아도, 회원에게는 자기 글 가운데 보여도 되는 것만 정확히 보인다")
    void onlyMine(RepetitionInfo info) throws Exception {
        Random r = new Random(23_118L * info.getCurrentRepetition());
        log.append("seed ").append(info.getCurrentRepetition());
        List<Q> all = new ArrayList<>();
        Set<LocalDate> closedOn = new HashSet<>();
        for (int step = 0; step < 40; step++) {
            LocalDateTime now = LocalDateTime.now(clock);
            int dice = r.nextInt(100);
            Q q = all.isEmpty() ? null : all.get(r.nextInt(all.size()));
            if (q == null || (dice < 14 && all.size() < 7)) {
                Q n = new Q();
                n.member = BASE + 1 + r.nextInt(3);
                String t = mark(), b = mark();
                n.no = inquiries.open(n.member, new Input("DELIVERY_STATUS", "제목 " + t, "글 " + b, null, null, null, null, null, null), List.of(), SalesChannel.PC);
                n.id = jdbc.queryForObject("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Long.class, n.no);
                n.visible.addAll(List.of(t, b));
                n.own.add(new Object[]{lastMessage(n), b});
                all.add(n);
                say("접수");
            } else if (dice < 30) {
                String b = mark();
                boolean stranger = r.nextInt(4) == 0;
                long who = stranger ? BASE + 1 + (q.member - BASE) % 3 : q.member;
                boolean ok = !stranger && !q.ended() && !(q.status.equals("ANSWERED") && !now.isBefore(q.answeredAt.plusDays(7)));
                if (expect(ok, stranger ? "남의이어쓰기" : "이어쓰기", () -> inquiries.reply(who, q.no, "글 " + b, List.of()))) {
                    q.visible.add(b); q.own.add(new Object[]{lastMessage(q), b});
                    if (!q.status.equals("RECEIVED")) q.status = "IN_PROGRESS";
                }
            } else if (dice < 48) {
                String b = mark();
                boolean ask = r.nextInt(3) == 0;
                if (expect(!q.ended(), ask ? "되묻기" : "답변", () -> admin(() -> admin.answer(q.id, ver(q), "답 " + b, ask, null, ROOT)))) {
                    q.visible.add(b); q.own.add(new Object[]{lastMessage(q), b}); q.firstAnswered = true;
                    q.status = ask ? "WAITING_CUSTOMER" : "ANSWERED";
                    if (ask) q.askedAt = now; else q.answeredAt = now;
                }
            } else if (dice < 56) expect(true, "메모", () -> admin(() -> admin.memo(q.id, "메모 " + mark(), ROOT)));
            else if (dice < 64) {
                if (q.own.isEmpty()) continue;
                Object[] m = q.own.remove(r.nextInt(q.own.size()));
                if (expect(true, "숨김", () -> admin(() -> admin.hideMessage(q.id, ver(q), (Long) m[0], "까닭 " + mark(), ROOT)))) q.visible.remove((String) m[1]);
            } else if (dice < 70) {
                boolean on = !q.held;
                if (expect(!q.ended(), "보류", () -> admin(() -> admin.hold(q.id, ver(q), on ? "보류 " + mark() : null)))) q.held = on;
            } else if (dice < 74) {
                if (expect(!q.ended(), "종료", () -> admin(() -> admin.close(q.id, ver(q), "AGENT_CLOSED")))) q.status = "CLOSED";
            } else if (dice < 80) {
                boolean stranger = r.nextInt(3) == 0;
                long who = stranger ? BASE + 1 + (q.member - BASE) % 3 : q.member;
                boolean same = q.status.equals("WITHDRAWN");
                if (expect(!stranger && (same || (!q.ended() && !q.firstAnswered)), "철회", () -> inquiries.withdraw(who, q.no))) q.status = "WITHDRAWN";
            } else if (dice < 90) {
                clock.set(now.plusHours(1 + r.nextInt(100)));
                say("시간");
            } else {
                boolean first = closedOn.add(now.toLocalDate());   // 하루 한 번 작업: 같은 날 다시 부르면 아무 일도 하지 않는다
                assertThat(jobs.autoClose().batchRunStatusCd).as(log + " | 자동 종료").isEqualTo(first ? "SUCCEEDED" : "SKIPPED");
                if (!first) continue;
                for (Q x : all) if (!x.held && ((x.status.equals("ANSWERED") && !x.answeredAt.plusDays(7).isAfter(now)) || (x.status.equals("WAITING_CUSTOMER") && !x.askedAt.plusDays(7).isAfter(now)))) x.status = "CLOSED";
                say("자동종료");
            }
            look(all);
        }
        System.out.println("[23] seed " + info.getCurrentRepetition() + " " + did);
    }

    private void look(List<Q> all) throws Exception {
        for (long m = BASE + 1; m <= BASE + 3; m++) {
            long member = m;
            Set<String> mine = all.stream().filter(q -> q.member == member).flatMap(q -> q.visible.stream()).collect(Collectors.toSet());
            assertThat(mine).as(log + " | 회원 목록").containsAll(read(m, "", 200));
            for (Q q : all) {
                Set<String> got = read(m, "/" + q.no, q.member == m ? 200 : 404);
                if (q.member == m) assertThat(got).as(log + " | " + q.no).isEqualTo(q.visible);
                else assertThat(got).isEmpty();
            }
        }
        for (Q q : all) assertThat(jdbc.queryForObject("SELECT INQUIRY_STATUS_CD FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", String.class, q.id)).as(log + " | 상태 " + q.no).isEqualTo(q.status);
    }

    private Set<String> read(long member, String path, int status) throws Exception {
        var res = mvc.perform(get("/api/members/me/inquiries" + path).header("Authorization", token(member))).andReturn().getResponse();
        assertThat(res.getStatus()).as(log + " | " + path).isEqualTo(status);
        return found(res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static Set<String> found(String s) {
        Set<String> out = new TreeSet<>();
        var m = MARK.matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    /** 표식이 든 글자 칸을 모든 표에서 찾는다: 표식 → 표.칸 */
    private Map<String, Set<String>> scan() {
        Map<String, Set<String>> out = new TreeMap<>();
        for (Map<String, Object> c : jdbc.queryForList("SELECT c.TABLE_NAME t, c.COLUMN_NAME c FROM information_schema.COLUMNS c JOIN information_schema.TABLES b ON b.TABLE_SCHEMA = c.TABLE_SCHEMA AND b.TABLE_NAME = c.TABLE_NAME"
                + " WHERE c.TABLE_SCHEMA = DATABASE() AND b.TABLE_TYPE = 'BASE TABLE' AND c.DATA_TYPE IN ('char', 'varchar', 'text', 'mediumtext', 'longtext', 'json') AND (c.CHARACTER_MAXIMUM_LENGTH IS NULL OR c.CHARACTER_MAXIMUM_LENGTH >= 5)"))
            for (String v : jdbc.queryForList("SELECT CAST(`" + c.get("c") + "` AS CHAR) FROM `" + c.get("t") + "` WHERE CAST(`" + c.get("c") + "` AS CHAR) LIKE '%zq%'", String.class))
                for (String m : found(v)) out.computeIfAbsent(m, k -> new TreeSet<>()).add(c.get("t") + "." + c.get("c"));
        return out;
    }

    @Test
    @DisplayName("[23] 탈퇴 확정 뒤 DB의 모든 글자 칸을 뒤져도 그 회원의 글, 답변, 메모, 상담원이 적은 까닭이 없다. 다른 회원의 것은 그대로다")
    void nothingLeftAfterWithdrawal() {
        Map<String, String> what = new LinkedHashMap<>();
        for (int n = 1; n <= 2; n++) {
            String w = n == 1 ? "탈퇴할 회원의 " : "다른 회원의 ";
            long member = BASE + n;
            String title = mark(), text = mark(), file = mark(), reply = mark(), answer = mark(), memo = mark(), hide = mark(), hold = mark(), ask = mark(), said = mark(), hidden = mark();
            what.put(title, w + "제목"); what.put(text, w + "글"); what.put(file, w + "사진 이름"); what.put(reply, w + "이어 쓴 글"); what.put(answer, w + "답변"); what.put(memo, w + "메모");
            what.put(hide, w + "글을 숨긴 까닭"); what.put(hold, w + "보류 까닭"); what.put(ask, w + "상품 질문"); what.put(said, w + "상품 답변"); what.put(hidden, w + "질문을 숨긴 까닭");
            Q q = new Q();
            q.no = inquiries.open(member, new Input("DELIVERY_STATUS", "제목 " + title, "글 " + text, null, null, null, null, null, null), List.of(named(file + ".jpg")), SalesChannel.PC);
            q.id = jdbc.queryForObject("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Long.class, q.no);
            inquiries.reply(member, q.no, "글 " + reply, List.of());
            long mine = lastMessage(q);
            admin(() -> admin.hideMessage(q.id, ver(q), mine, "전화번호가 든 글 " + hide, ROOT));
            admin(() -> admin.memo(q.id, "메모 " + memo, ROOT));
            admin(() -> admin.answer(q.id, ver(q), "답 " + answer, false, null, ROOT));
            admin(() -> admin.hold(q.id, ver(q), "분쟁 " + hold));
            long p = questions.ask(member, SalesChannel.PC, styleNo, new QuestionService.Input("SIZE", "질문 " + ask, true, null, null));
            admin(() -> questions.answer(p, jdbc.queryForObject("SELECT ROW_VER FROM CLM_PRODUCT_QNA WHERE PRODUCT_QNA_ID = ?", Integer.class, p), "답 " + said, ROOT));
            admin(() -> questions.hide(p, jdbc.queryForObject("SELECT ROW_VER FROM CLM_PRODUCT_QNA WHERE PRODUCT_QNA_ID = ?", Integer.class, p), "PERSONAL_INFO_EXPOSED", "번호가 적힘 " + hidden, ROOT));
        }
        assertThat(scan().keySet()).as("찾는 방법이 맞는지: 탈퇴 전에는 모두 찾는다").isEqualTo(what.keySet());
        inTx(() -> withdrawals.onWithdrawn(BASE + 1, NOW.plusHours(5)));
        Map<String, Set<String>> left = scan();
        List<String> bad = left.entrySet().stream().filter(e -> what.get(e.getKey()).startsWith("탈퇴할")).map(e -> what.get(e.getKey()) + " → " + e.getValue()).toList();
        System.out.println("[23] 탈퇴 뒤 남은 것: " + bad);
        assertThat(left.keySet().stream().filter(m -> what.get(m).startsWith("다른")).count()).as("다른 회원의 글").isEqualTo(11);
        assertThat(bad).isEmpty();
    }
}
