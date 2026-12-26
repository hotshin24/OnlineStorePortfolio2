package com.shop.inquiry;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inquiry.service.*;
import com.shop.inquiry.service.GuestCodeService.Access;
import com.shop.inquiry.service.GuestCodeService.Issued;
import com.shop.inquiry.service.LegalRequestService.Received;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.IdentityTicket;
import com.shop.member.service.IdentityVerificationService;
import com.shop.notification.service.NotificationSender;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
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

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 비회원 문의와 개인정보·권리 요청 (고객센터2 확정표 8장의 1~23). 실제 MySQL */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, GuestInquiryTest.Clocks.class})
class GuestInquiryTest {

    static final long MEMBER = 9_310_001, ROOT = 1;
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 10, 0);   // 월요일
    /** MockMvc는 multipart의 길이를 주지 않아, 길이를 모르는 요청으로 거절된다 */
    static final byte[] SMALL = new byte[100];
    static final String VER = "2026-12-25", NAME = "김서연";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(ZoneId.of("Asia/Seoul")).toInstant()); }
        void plus(Duration d) { at.updateAndGet(i -> i.plus(d)); }
        LocalDateTime now() { return LocalDateTime.ofInstant(at.get(), ZoneId.of("Asia/Seoul")); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock guestInquiryClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired GuestCodeService codes;
    @Autowired GuestInquiryService guests;
    @Autowired GuestAttempts attempts;
    @Autowired GuestTickets tickets;
    @Autowired LegalRequestService legals;
    @Autowired InquiryService inquiries;
    @Autowired InquiryQueryService queries;
    @Autowired InquiryAdminService admin;
    @Autowired InquiryJobs jobs;
    @Autowired InquiryWithdrawalService withdrawals;
    @Autowired IdentityVerificationService identities;
    @Autowired FakeIdentityVerificationClient identityVendor;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired NotificationSender sender;
    @Autowired MockMvc mvc;
    @Autowired com.shop.common.security.JwtProperties jwtProps;
    @Autowired com.shop.common.crypto.FieldCipher cipher;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    int n;

    @BeforeEach
    void rows() {
        clock.set(NOW);
        clean();
        attempts.clear();
        base.clear();
        sms.calls().forEach(c -> base.merge(c.recipient(), 1, Integer::sum));
        clone("MBR_MEMBER", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + MEMBER, "MEMBER_NO", "'M9000310001'", "ANALYTICS_IDENTIFIER_VAL", "'" + UUID.randomUUID() + "'", "CI_HASH", "UNHEX(SHA2('gq-ci', 256))"));
        clone("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", Map.of("MEMBER_ID", "" + MEMBER, "EMAIL_HASH", "UNHEX(SHA2('gq-em', 256))", "MOBILE_PHONE_NUMBER_HASH", "UNHEX(SHA2('gq-ph', 256))",
                "NICKNAME_NM", "'gq1'", "DEFAULT_DELIVERY_ADDRESS_ID", "NULL"));
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC = ? WHERE MEMBER_ID = ?", cipher.encrypt("01066660001"), MEMBER);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE RECIPIENT_TYPE_CD = 'GUEST_INQUIRER' OR NOTIFICATION_TYPE_CD LIKE 'CLM\\_%'");
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_PURPOSE_CD LIKE 'GUEST_INQUIRY%'");
        jdbc.update("DELETE FROM MBR_EXTERNAL_IDENTITY_LOG WHERE VERIFICATION_PURPOSE_CD IN ('GUEST_INQUIRY_RECOVERY', 'PRIVACY_REQUEST')");
        List<Long> mine = jdbc.queryForList("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE INQUIRY_NO >= 'Q20261228'", Long.class);
        for (long id : mine) {
            for (String t : List.of("CLM_INQUIRY_LEGAL_REQUEST", "CLM_INQUIRY_APPLICANT", "CLM_INQUIRY_MESSAGE")) jdbc.update("DELETE FROM " + t + " WHERE INQUIRY_ID = ?", id);
            jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'CLM_INQUIRY' AND TARGET_ROW_ID = ?", id);
            jdbc.update("DELETE FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", id);
        }
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_VAL >= 'Q20261228' AND RETIRED_KEY_TYPE_CD = 'INQUIRY_NO'");
        jdbc.update("DELETE FROM SYS_PII_ARCHIVE WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'CLM_INQUIRY%')");
        jdbc.update("DELETE FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE FROM MBR_MEMBER WHERE MEMBER_ID = ?", MEMBER);
    }

    // ---------------------------------------------------------------- 접수와 다시 보기

    @Test
    @DisplayName("HTTP: 번호를 확인해 접수하고, 새 번호로 그 문의를 다시 열어 이어 묻고, 답변 문자는 신청인의 번호로 간다. 끝내면 다시 열리지 않는다")
    void httpFlow() throws Exception {
        String phone = "01077770001";
        mvc.perform(get("/api/inquiries/guest/options")).andExpect(status().isOk()).andExpect(jsonPath("$.agreementVersion").value(VER))
                .andExpect(jsonPath("$.types[?(@.code == 'PRODUCT_INFO')]").isNotEmpty()).andExpect(jsonPath("$.types[?(@.code == 'DELIVERY_SHORTAGE_DAMAGE')]").isEmpty())
                .andExpect(jsonPath("$.types[?(@.code == 'PRIVACY_REQUEST')]").isEmpty());
        MvcResult r = mvc.perform(post("/api/inquiries/guest/codes").contentType(MediaType.APPLICATION_JSON).content("{\"purpose\":\"SUBMIT\",\"mobile\":\"010-7777-0001\"}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.expiresInSec").value(180)).andExpect(jsonPath("$.resendInSec").value(60)).andReturn();
        Cookie code = r.getResponse().getCookie("SHOP_GQ_CODE");
        assertThat(code.isHttpOnly()).isTrue();
        assertThat(code.getAttribute("SameSite")).isEqualTo("Strict");
        String body = "{\"type\":\"PRODUCT_INFO\",\"title\":\"코트 길이\",\"body\":\"긴가요?\",\"name\":\"김서연\",\"mobile\":\"" + phone + "\",\"agreementVersion\":\"" + VER + "\",\"codeId\":\"" + field(r, "codeId")
                + "\",\"code\":\"" + sent(phone, 1) + "\"}";
        MvcResult made = mvc.perform(multipart("/api/inquiries/guest").content(SMALL).file(part("inquiry", body)).cookie(code).header("X-Sales-Channel", "PC")).andExpect(status().isCreated()).andReturn();
        String no = field(made, "inquiryNo");
        assertThat(no).matches("Q20261228-\\d{6}");
        assertThat(jdbc.queryForMap("SELECT APPLICANT_NM, APPLICANT_TYPE_CD, PRIVACY_NOTICE_VER, CREATED_BY_TYPE_CD FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = ?", id(no)).values())
                .containsExactly(NAME, "GUEST", VER, "GUEST");
        mvc.perform(multipart("/api/inquiries/guest").content(SMALL).file(part("inquiry", body)).cookie(code).header("X-Sales-Channel", "PC")).andExpect(status().isCreated()).andExpect(jsonPath("$.inquiryNo").value(no));

        tick();
        MvcResult v = mvc.perform(post("/api/inquiries/guest/codes").contentType(MediaType.APPLICATION_JSON).content("{\"purpose\":\"VIEW\",\"mobile\":\"" + phone + "\",\"inquiryNo\":\"" + no.toLowerCase() + "\"}"))
                .andExpect(status().isAccepted()).andReturn();
        MvcResult o = mvc.perform(post("/api/inquiries/guest/access").contentType(MediaType.APPLICATION_JSON).cookie(v.getResponse().getCookie("SHOP_GQ_CODE"))
                .content("{\"inquiryNo\":\"" + no + "\",\"codeId\":\"" + field(v, "codeId") + "\",\"code\":\"" + sent(phone, 2) + "\"}")).andExpect(status().isNoContent()).andReturn();
        Cookie access = o.getResponse().getCookie("SHOP_GQ");
        assertThat(access.getPath()).isEqualTo("/api/inquiries/guest");
        assertThat(access.getMaxAge()).isEqualTo(1800);
        mvc.perform(get("/api/inquiries/guest/current").cookie(access)).andExpect(status().isOk()).andExpect(jsonPath("$.inquiryNo").value(no)).andExpect(jsonPath("$.canReply").value(true))
                .andExpect(jsonPath("$.messages.length()").value(1)).andExpect(jsonPath("$.rights").isEmpty()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/inquiries/guest/current")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GUEST_ACCESS_EXPIRED"));

        admin.answer(id(no), ver(no), "무릎까지 옵니다", false, null, ROOT);
        String key = jdbc.queryForObject("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_ANSWERED' AND RECIPIENT_TYPE_CD = 'GUEST_INQUIRER'", String.class);
        for (NotificationSender.Claim c : sender.claim(10, key)) sender.send(c);
        assertThat(sms.calls().getLast().recipient()).isEqualTo(phone);
        mvc.perform(multipart("/api/inquiries/guest/current/messages").content(SMALL).file(part("message", "{\"body\":\"고맙습니다\"}")).cookie(access)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.messages.length()").value(3));
        assertThat(jdbc.queryForObject("SELECT CREATED_BY FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ? ORDER BY INQUIRY_MESSAGE_ID DESC LIMIT 1", String.class, id(no))).isEqualTo(no);
        mvc.perform(get("/api/inquiries/guest/current/version").cookie(access)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        MvcResult closed = mvc.perform(delete("/api/inquiries/guest/access").cookie(access)).andExpect(status().isNoContent()).andReturn();
        assertThat(closed.getResponse().getCookie("SHOP_GQ").getMaxAge()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY WHERE INQUIRY_NO >= 'Q20261228'", Integer.class)).as("다시 보낸 접수는 한 건").isEqualTo(1);
    }

    @Test
    @DisplayName("1, 12: 휴대폰이 다르거나 회원의 문의면 답과 쿠키의 길이까지 같고 문자는 가지 않으며 실패로 세지 않는다. 계속 틀리면 실제처럼 잠겼다고 답한다")
    void nothingRevealed() {
        String a = submit("01077770002"), member = memberInquiry();
        tick();
        int before = texts("01077770003");
        Issued real = codes.sendForView("01077770002", a, ip()), wrongPhone = codes.sendForView("01077770003", a, ip());
        tick();
        Issued ofMember = codes.sendForView("01066660001", member, ip()), noSuch = codes.sendForView("01077770004", "Q20261228-000000", ip());
        assertThat(List.of(wrongPhone, ofMember, noSuch)).allSatisfy(x -> {
            assertThat(x.cookie()).hasSameSizeAs(real.cookie());
            assertThat(x.expiresInSec()).isEqualTo(real.expiresInSec());
        });
        sent("01077770002", 2);
        assertThat(texts("01077770003")).isEqualTo(before);
        assertThat(texts("01066660001")).isZero();
        refused(ErrorCode.VERIFICATION_TOO_SOON, () -> codes.sendForView("01077770004", "Q20261228-000000", ip()));
        for (int i = 0; i < 4; i++) refused(ErrorCode.CODE_INVALID, () -> codes.open(noSuch.cookie(), "Q20261228-000000", noSuch.codeId(), "000000", ip()));
        refused(ErrorCode.GUEST_CODE_LOCKED, () -> codes.open(noSuch.cookie(), "Q20261228-000000", noSuch.codeId(), "000000", ip()));
        tick();
        refused(ErrorCode.GUEST_CODE_LOCKED, () -> codes.sendForView("01077770004", "Q20261228-000000", ip()));
        assertThat(failures(a)).isZero();
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> queries.guestOne(id(member)));
        assertThat(queries.mineOne(MEMBER, member)).as("대상을 고르지 않은 문의도 열린다").containsEntry("orderNo", null);
        assertThat(queries.detail(id(member)).memberId()).isEqualTo(MEMBER);
        assertThat(queries.detail(id(a)).memberId()).isNull();
    }

    @Test
    @DisplayName("2: 다른 브라우저에서 틀린 번호를 넣어도 세지 않는다. 3, 4, 10: 다른 문의, 접수 때의 확인, 고친 쿠키로는 열리지 않는다")
    void onlyThisBrowserAndThisInquiry() {
        String phone = "01077770005", a = submit(phone);
        tick();
        String b = submit(phone);
        tick();
        Issued first = codes.sendForSubmit(phone, ip());
        String submitCode = sent(phone, 3);
        refused(ErrorCode.CODE_EXPIRED, () -> codes.open(first.cookie(), a, first.codeId(), submitCode, ip()));
        tick();
        Issued i = codes.sendForView(phone, a, ip());
        String code = sent(phone, 4);
        for (int k = 0; k < 5; k++) refused(ErrorCode.CODE_EXPIRED, () -> codes.open(null, a, i.codeId(), "000000", ip()));
        assertThat(failures(a)).isZero();
        refused(ErrorCode.CODE_EXPIRED, () -> codes.open(i.cookie(), b, i.codeId(), code, ip()));
        refused(ErrorCode.CODE_EXPIRED, () -> codes.open(i.cookie(), a, "다른이름", code, ip()));
        Access ok = codes.open(i.cookie(), a, i.codeId(), code, ip());
        assertThat(codes.opened(ok.cookie()).inquiryId()).isEqualTo(id(a));
        refused(ErrorCode.CODE_EXPIRED, () -> codes.open(i.cookie(), a, i.codeId(), code, ip()));
        refused(ErrorCode.GUEST_ACCESS_EXPIRED, () -> codes.opened(i.cookie()));
        char[] broken = ok.cookie().toCharArray();
        broken[broken.length - 5] = broken[broken.length - 5] == 'A' ? 'B' : 'A';
        refused(ErrorCode.GUEST_ACCESS_EXPIRED, () -> codes.opened(new String(broken)));
        clock.plus(Duration.ofMinutes(31));
        refused(ErrorCode.GUEST_ACCESS_EXPIRED, () -> codes.opened(ok.cookie()));
    }

    @Test
    @DisplayName("5: 같은 번호를 두 탭에서 동시에 넣으면 한 번만 열린다. 접수를 동시에 두 번 보내도 문의는 한 건이고 답은 같다")
    void sameCodeAtOnce() throws Exception {
        String phone = "01077770006";
        Issued s = codes.sendForSubmit(phone, ip());
        GuestInquiryService.Input in = input(phone, s, sent(phone, 1));
        List<Object> made = atOnce(() -> guests.submit(in, List.of(), SalesChannel.PC, s.cookie(), ip()), () -> guests.submit(in, List.of(), SalesChannel.PC, s.cookie(), ip()));
        assertThat(made).as(made.toString()).allSatisfy(x -> assertThat(x).isEqualTo(made.getFirst())).first().isInstanceOf(String.class);
        String no = (String) made.getFirst();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY WHERE INQUIRY_NO >= 'Q20261228'", Integer.class)).isEqualTo(1);
        tick();
        Issued v = codes.sendForView(phone, no, ip());
        String code = sent(phone, 2);
        List<Object> opened = atOnce(() -> codes.open(v.cookie(), no, v.codeId(), code, ip()), () -> codes.open(v.cookie(), no, v.codeId(), code, ip()));
        assertThat(opened.stream().filter(Access.class::isInstance)).as(opened.toString()).hasSize(1);
        assertThat(opened).contains(ErrorCode.CODE_EXPIRED);
    }

    @Test
    @DisplayName("6, 7, 8, 9: 다시 받으면 앞 번호는 끝나고 실패는 이어 센다. 잠겨도 이미 연 화면은 보이고, 30분 뒤 풀린다")
    void failuresCarryOver() {
        String phone = "01077770007", no = submit(phone);
        tick();
        Issued a = codes.sendForView(phone, no, ip());
        Access screen = codes.open(a.cookie(), no, a.codeId(), sent(phone, 2), ip());
        tick();
        Issued b = codes.sendForView(phone, no, ip());
        String old = sent(phone, 3);
        for (int i = 0; i < 3; i++) refused(ErrorCode.CODE_INVALID, () -> codes.open(b.cookie(), no, b.codeId(), "abc", ip()));
        tick();
        Issued c = codes.sendForView(phone, no, ip());
        String code = sent(phone, 4);
        refused(ErrorCode.CODE_EXPIRED, () -> codes.open(b.cookie(), no, b.codeId(), old, ip()));
        refused(ErrorCode.CODE_INVALID, () -> codes.open(c.cookie(), no, c.codeId(), "abc", ip()));
        refused(ErrorCode.GUEST_CODE_LOCKED, () -> codes.open(c.cookie(), no, c.codeId(), "abc", ip()));
        refused(ErrorCode.GUEST_CODE_LOCKED, () -> codes.open(c.cookie(), no, c.codeId(), code, ip()));
        int texts = texts(phone);
        tick();
        refused(ErrorCode.GUEST_CODE_LOCKED, () -> codes.sendForView(phone, no, ip()));
        assertThat(texts(phone)).as("잠긴 동안은 문자를 보내지 않는다").isEqualTo(texts);
        assertThat(queries.guestOne(codes.opened(screen.cookie()).inquiryId())).containsEntry("inquiryNo", no);
        clock.plus(Duration.ofMinutes(30));
        Issued d = codes.sendForView(phone, no, ip());
        assertThat(codes.open(d.cookie(), no, d.codeId(), sent(phone, 5), ip())).isNotNull();
        assertThat(failures(no)).isZero();
    }

    @Test
    @DisplayName("16, 17: 접속 주소를 바꾸며, 번호를 새로 받으며 한 번씩 틀려도 다섯 번째에 잠긴다. 한 주소에서는 30분에 10번까지만 시도한다")
    void changingAddressAndCode() {
        String phone = "01077770008", no = submit(phone);
        for (int i = 1; i <= 5; i++) {
            tick();
            Issued c = codes.sendForView(phone, no, ip());
            sent(phone, i + 1);
            refused(i < 5 ? ErrorCode.CODE_INVALID : ErrorCode.GUEST_CODE_LOCKED, () -> codes.open(c.cookie(), no, c.codeId(), "abc", ip()));
        }
        String one = ip();
        for (int i = 0; i < 10; i++) refused(ErrorCode.CODE_EXPIRED, () -> codes.open(null, no, "x", "000000", one));
        refused(ErrorCode.GUEST_TRY_LIMIT_EXCEEDED, () -> codes.open(null, no, "x", "000000", one));
        refused(ErrorCode.GUEST_TRY_LIMIT_EXCEEDED, () -> codes.sendForSubmit("01077770009", one));
    }

    @Test
    @DisplayName("18: 같은 휴대폰의 문의 둘에서 3번과 2번 틀리면 둘 다 잠긴다. 동시에 넣어도 한도를 넘겨 넣어 볼 수 없다")
    void phoneTotal() throws Exception {
        String phone = "01077770010", a = submit(phone);
        tick();
        String b = submit(phone);
        tick();
        Issued x = codes.sendForView(phone, a, ip());
        for (int i = 0; i < 3; i++) refused(ErrorCode.CODE_INVALID, () -> codes.open(x.cookie(), a, x.codeId(), "abc", ip()));
        tick();
        Issued y = codes.sendForView(phone, b, ip());
        List<Callable<Object>> tries = new ArrayList<>();
        for (int i = 0; i < 6; i++) tries.add(() -> codes.open(y.cookie(), b, y.codeId(), "abc", ip()));
        List<Object> out = atOnce(tries.toArray(Callable[]::new));
        assertThat(out.stream().filter(ErrorCode.CODE_INVALID::equals)).as(out.toString()).hasSize(1);
        assertThat(out.stream().filter(ErrorCode.GUEST_CODE_LOCKED::equals)).hasSize(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY_APPLICANT WHERE LOOKUP_LOCKED_AT IS NOT NULL AND INQUIRY_ID IN (?, ?)", Integer.class, id(a), id(b))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(FAILED_ATTEMPT_CNT) FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_PURPOSE_CD = 'GUEST_INQUIRY_LOOKUP'", Integer.class)).isEqualTo(5);
    }

    @Test
    @DisplayName("19~22: 잠긴 문의를 주인은 본인인증으로 바로 열고, 이름이 다르면 까닭 없이 거절한다. 상담원은 잠금만 푼다")
    void recovery() {
        String phone = "01077770011", no = submit(phone);
        lock(phone, no);
        refused(ErrorCode.RECOVERY_MISMATCH, () -> codes.recover(identity("다른이름", phone), no, ip()));
        refused(ErrorCode.RECOVERY_MISMATCH, () -> codes.recover(identity(NAME, "01099998888"), no, ip()));
        refused(ErrorCode.RECOVERY_MISMATCH, () -> codes.recover(identity(NAME, phone), "Q20261228-000000", ip()));
        assertThat(locked(no)).isTrue();
        IdentityTicket mine = identity(NAME, phone);
        Access a = codes.recover(mine, no, ip());
        assertThat(codes.opened(a.cookie()).inquiryId()).isEqualTo(id(no));
        assertThat(locked(no)).isFalse();
        refused(ErrorCode.IDENTITY_VERIFICATION_INVALID, () -> codes.recover(mine, no, ip()));
        assertThat(jdbc.queryForObject("SELECT APPLICANT_NM FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = ?", String.class, id(no))).isEqualTo(NAME);
        codes.recover(identity(NAME, phone), no, ip());
        codes.recover(identity(NAME, phone), no, ip());
        refused(ErrorCode.CODE_DAILY_LIMIT, () -> codes.recover(identity(NAME, phone), no, ip()));

        String other = "01077770012", second = submit(other);
        lock(other, second);
        legals.unlockLookup(id(second));
        assertThat(locked(second)).isFalse();
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> legals.unlockLookup(id(second)));
    }

    @Test
    @DisplayName("11, 21: 하루 여섯 번째 접수는 거절한다. 문자 20건을 다 쓴 날에도 본인인증으로는 연다")
    void dailyLimits() {
        String phone = "01077770013", first = submit(phone);
        for (int i = 0; i < 4; i++) {
            tick();
            submit(phone);
        }
        tick();
        refused(ErrorCode.CODE_DAILY_LIMIT, () -> submit(phone));
        for (int i = texts(phone); i < 20; i++) {
            tick();
            codes.sendForView(phone, first, ip());
            sent(phone, i + 1);
        }
        tick();
        refused(ErrorCode.CODE_DAILY_LIMIT, () -> codes.sendForView(phone, first, ip()));
        assertThat(codes.recover(identity(NAME, phone), first, ip())).isNotNull();
        clock.plus(Duration.ofHours(24));
        assertThat(submit(phone)).isNotNull();
    }

    // ---------------------------------------------------------------- 개인정보와 권리 요청

    @Test
    @DisplayName("13, 23: 휴대폰 확인이나 문의를 여는 본인인증만으로는 열람 요구를 들어줄 수 없다. 연기하고, 거절하면 까닭과 함께 알린다")
    void guestPrivacyRequest() {
        String phone = "01077770014";
        Received r = request(null, phone, "VIEW", "SELF", null);
        long id = id(r.inquiryNo());
        assertThat(r.dueDate()).isEqualTo(NOW.toLocalDate().plusDays(10));
        assertThat(jdbc.queryForObject("SELECT DUE_AT FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", LocalDateTime.class, id))
                .isEqualTo(NOW.plusDays(10));
        codes.recover(identity(NAME, phone), r.inquiryNo(), ip());
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id, 0, "ACCEPTED", null, null, ROOT));
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id, 0, "PARTIALLY_LIMITED", "일부", null, ROOT));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> legals.verifyRepresentative(id, 0, "가족관계 확인", ROOT));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> legals.decide(id, 0, "REFUSED", " ", null, ROOT));
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> legals.decide(id, 0, "DEFERRED", "확인 중", NOW.toLocalDate(), ROOT));
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> admin.answer(id, ver(r.inquiryNo()), "답변", false, null, ROOT));
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> admin.close(id, ver(r.inquiryNo()), "AGENT_CLOSED"));
        LocalDate later = NOW.toLocalDate().plusDays(20);
        legals.decide(id, 0, "DEFERRED", "자료를 모으는 중", later, ROOT);
        assertThat(rights(id)).containsEntry("result", "DEFERRED").containsEntry("dueDate", later).containsEntry("request", "VIEW");
        assertThat(jdbc.queryForObject("SELECT DUE_AT FROM CLM_INQUIRY WHERE INQUIRY_ID = ?", LocalDateTime.class, id))
                .isEqualTo(later.atStartOfDay());
        assertThat(state(r.inquiryNo())).isEqualTo("RECEIVED");
        deliver(id, 1);
        assertThat(jdbc.queryForObject("SELECT DEFERRAL_NOTIFIED_AT IS NOT NULL FROM CLM_INQUIRY_LEGAL_REQUEST WHERE INQUIRY_ID = ?", Boolean.class, id)).isTrue();
        legals.decide(id, 1, "REFUSED", "본인인지 확인하지 못함", null, ROOT);
        assertThat(rights(id)).containsEntry("result", "REFUSED").containsEntry("resultReason", "본인인지 확인하지 못함");
        assertThat(state(r.inquiryNo())).isEqualTo("ANSWERED");
        assertThat(jdbc.queryForMap("SELECT DEFERRAL_REASON_CN, RESULT_NOTIFIED_AT FROM CLM_INQUIRY_LEGAL_REQUEST WHERE INQUIRY_ID = ?", id)).containsEntry("DEFERRAL_REASON_CN", "자료를 모으는 중").containsEntry("RESULT_NOTIFIED_AT", null);
        deliver(id, 2);
        assertThat(jdbc.queryForObject("SELECT RESULT_NOTIFIED_AT IS NOT NULL FROM CLM_INQUIRY_LEGAL_REQUEST WHERE INQUIRY_ID = ?", Boolean.class, id)).isTrue();
        assertThat(sms.calls().getLast().recipient()).isEqualTo(phone);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> legals.decide(id, 2, "REFUSED", "다시", null, ROOT));
    }

    @Test
    @DisplayName("비회원 본인의 요구: 따로 받은 본인인증의 이름과 휴대폰이 같아야 들어줄 수 있다. 문의를 연 인증과 다른 요구에는 쓰지 못한다")
    void guestIdentity() {
        String phone = "01077770018";
        Received r = request(null, phone, "VIEW", "SELF", null);
        long id = id(r.inquiryNo());
        assertThat(rights(id)).containsEntry("identityRequired", true);
        GuestTickets.Ticket mine = codes.opened(codes.recover(identity(NAME, phone), r.inquiryNo(), ip()).cookie());
        refused(ErrorCode.IDENTITY_VERIFICATION_INVALID, () -> legals.verifyIdentity(mine, identity(NAME, phone)));
        refused(ErrorCode.IDENTITY_VERIFICATION_INVALID, () -> legals.verifyIdentity(mine, null));
        refused(ErrorCode.RECOVERY_MISMATCH, () -> legals.verifyIdentity(mine, identity(NAME, "01099998888", "PRIVACY_REQUEST")));
        refused(ErrorCode.RECOVERY_MISMATCH, () -> legals.verifyIdentity(mine, identity("다른이름", phone, "PRIVACY_REQUEST")));
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id, 0, "ACCEPTED", null, null, ROOT));
        IdentityTicket checked = identity(NAME, phone, "PRIVACY_REQUEST");
        legals.verifyIdentity(mine, checked);
        assertThat(rights(id)).containsEntry("identityRequired", false);
        assertThat(jdbc.queryForMap("SELECT IDENTITY_VERIFICATION_METHOD_CD, IDENTITY_VERIFIED_BY_ADMIN_USER_ID FROM CLM_INQUIRY_LEGAL_REQUEST WHERE INQUIRY_ID = ?", id))
                .containsEntry("IDENTITY_VERIFICATION_METHOD_CD", "IDENTITY_VERIFICATION").containsEntry("IDENTITY_VERIFIED_BY_ADMIN_USER_ID", null);

        tick();
        Received again = request(null, phone, "DELETION", "SELF", null);
        GuestTickets.Ticket second = codes.opened(codes.recover(identity(NAME, phone), again.inquiryNo(), ip()).cookie());
        refused(ErrorCode.IDENTITY_VERIFICATION_INVALID, () -> legals.verifyIdentity(second, checked));
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id(again.inquiryNo()), 0, "ACCEPTED", null, null, ROOT));
        inquiries.withdrawAsGuest(second.inquiryId(), second.inquiryNo());
        assertThat(rights(second.inquiryId())).containsEntry("identityRequired", false);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> legals.verifyIdentity(second, identity(NAME, phone, "PRIVACY_REQUEST")));
        legals.decide(id, 1, "ACCEPTED", null, null, ROOT);
        refused(ErrorCode.INQUIRY_STATE_CONFLICT, () -> legals.verifyIdentity(mine, identity(NAME, phone, "PRIVACY_REQUEST")));

        String other = "01077770019";
        Received agent = request(null, other, "VIEW", "DELEGATE", "김민준");
        GuestTickets.Ticket theirs = codes.opened(codes.recover(identity(NAME, other), agent.inquiryNo(), ip()).cookie());
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> legals.verifyIdentity(theirs, identity(NAME, other, "PRIVACY_REQUEST")));
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id(agent.inquiryNo()), 0, "ACCEPTED", null, null, ROOT));
    }

    @Test
    @DisplayName("대리인은 대리권을 확인한 뒤에만 들어준다. 14: 두 관리자가 동시에 결과를 정하면 하나만 남는다")
    void representative() throws Exception {
        String phone = "01077770015";
        Received r = request(null, phone, "DELETION", "LEGAL_REPRESENTATIVE", "김민준");
        long id = id(r.inquiryNo());
        assertThat(jdbc.queryForObject("SELECT MESSAGE_BODY_CN FROM CLM_INQUIRY_MESSAGE WHERE INQUIRY_ID = ?", String.class, id)).contains("For: 김민준");
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id, 0, "ACCEPTED", null, null, ROOT));
        legals.verifyRepresentative(id, 0, "가족관계증명서를 영상통화로 봄", ROOT);
        List<Object> out = atOnce(() -> done(() -> legals.decide(id, 1, "ACCEPTED", null, null, ROOT)), () -> done(() -> legals.decide(id, 1, "REFUSED", "범위 밖", null, ROOT)));
        assertThat(out.stream().filter("ok"::equals)).as(out.toString()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT ROW_VER FROM CLM_INQUIRY_LEGAL_REQUEST WHERE INQUIRY_ID = ?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_PRIVACY_REQUEST_RESULT' AND BUSINESS_REF_ID = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    @DisplayName("회원: 로그인으로 본인 확인이 되고, 남을 대신하면 대리권을 따로 확인한다. 권리침해는 본인 확인 없이 임시조치한다. 일반 문의로는 받지 않는다")
    void member() throws Exception {
        String token = "Bearer " + new com.shop.common.security.JwtService(jwtProps, clock).issue(com.shop.common.security.TokenAudience.MEMBER, MEMBER).value();
        String body = "{\"request\":\"VIEW\",\"requester\":\"SELF\",\"body\":\"내 정보를 보여 주세요\"}";
        MvcResult a = mvc.perform(post("/api/privacy-requests").header("Authorization", token).header("X-Sales-Channel", "PC").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.dueDate").value("2027-01-07")).andReturn();
        String no = field(a, "inquiryNo");
        mvc.perform(post("/api/privacy-requests").header("Authorization", token).header("X-Sales-Channel", "PC").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(jsonPath("$.inquiryNo").value(no));
        mvc.perform(post("/api/privacy-requests").header("X-Sales-Channel", "PC").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        legals.decide(id(no), 0, "ACCEPTED", null, null, ROOT);
        assertThat(rights(MEMBER, no)).containsEntry("result", "ACCEPTED");
        assertThat(queries.detail(id(no)).body()).containsEntry("applicant", null);

        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = NOW(6), WITHDRAWAL_SCHEDULED_AT = NOW(6) + INTERVAL 7 DAY WHERE MEMBER_ID = ?", MEMBER);
        mvc.perform(post("/api/privacy-requests").header("Authorization", token).header("X-Sales-Channel", "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"request\":\"DELETION\",\"requester\":\"SELF\",\"body\":\"탈퇴 중에도 받는다\"}")).andExpect(status().isCreated());
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE', WITHDRAWAL_TYPE_CD = NULL, WITHDRAWAL_REQUESTED_AT = NULL, WITHDRAWAL_SCHEDULED_AT = NULL WHERE MEMBER_ID = ?", MEMBER);

        Received child = request(MEMBER, null, "CORRECTION", "DELEGATE", "박하늘");
        refused(ErrorCode.LEGAL_IDENTITY_REQUIRED, () -> legals.decide(id(child.inquiryNo()), 0, "ACCEPTED", null, null, ROOT));
        assertThat(legals.contact(id(child.inquiryNo())).mobile()).isEqualTo("01066660001");

        Received rights = legals.submit(MEMBER, new LegalRequestService.Input("RIGHTS_INFRINGEMENT", "SELF", null, "https://shop.example/products/X", "내 사진입니다", null, null, null, null, null), SalesChannel.PC, null, ip());
        assertThat(rights.dueDate()).isEqualTo(NOW.toLocalDate().plusDays(1));
        legals.decide(id(rights.inquiryNo()), 0, "TEMP_MEASURE", null, null, ROOT);
        assertThat(rights(MEMBER, rights.inquiryNo())).containsEntry("request", "RIGHTS_INFRINGEMENT").containsEntry("result", "ACCEPTED");
        refused(ErrorCode.INQUIRY_INPUT_INVALID, () -> inquiries.open(MEMBER, new InquiryService.Input("PRIVACY_REQUEST", "제목", "내용", null, null, null, null, null, null), List.of(), SalesChannel.PC));
        assertThat(queries.options().types()).extracting(InquiryQueryService.TypeView::code).contains("DELIVERY_STATUS").doesNotContain("PRIVACY_REQUEST", "RIGHTS_INFRINGEMENT");
    }

    // ---------------------------------------------------------------- 보관과 파기

    @Test
    @DisplayName("결과를 정하지 않은 요구는 저절로 닫히지 않고 기한 알림에 든다. 3년이 지나면 신청인과 요구까지 지운다")
    void purge() {
        String no = submit("01077770016");
        Received r = request(null, "01077770017", "VIEW", "SELF", null);
        long legal = id(r.inquiryNo());
        admin.answer(id(no), ver(no), "답변", false, null, ROOT);
        admin.answer(legal, ver(r.inquiryNo()), "어느 정보인가요", true, null, ROOT);
        jdbc.update("UPDATE CLM_INQUIRY SET DUE_AT = NULL WHERE INQUIRY_ID = ?", legal);   // 되물은 문의는 답변 목표가 없다. 남는 것은 법정 기한뿐
        clock.set(NOW.plusDays(8).withHour(11));
        int others = jdbc.queryForObject("SELECT COUNT(*) FROM CLM_INQUIRY WHERE INQUIRY_STATUS_CD IN ('RECEIVED', 'IN_PROGRESS') AND DUE_AT <= '2027-01-06'", Integer.class);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_DEADLINE_ALERT'");
        assertThat(jobs.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForList("SELECT TEMPLATE_VARIABLE_JSON FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_DEADLINE_ALERT'", String.class)).isNotEmpty()
                .allSatisfy(v -> assertThat(v).contains("\"경과건수\": \"" + others + "\""))
                .filteredOn(v -> v.contains("\"임박건수\": \"1\"")).as("법정 기한은 답한 담당자 한 사람에게만").hasSize(1);
        clock.set(NOW.plusDays(40));
        assertThat(jobs.autoClose().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(state(no)).isEqualTo("CLOSED/ANSWER_PERIOD_PASSED");
        assertThat(state(r.inquiryNo())).isEqualTo("WAITING_CUSTOMER");
        assertThat(jdbc.queryForObject("SELECT PII_RETENTION_END_DT FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = ?", LocalDate.class, id(no))).isEqualTo(NOW.toLocalDate().plusDays(40).plusYears(3));
        legals.decide(legal, 0, "REFUSED", "답이 없음", null, ROOT);
        admin.close(legal, ver(r.inquiryNo()), "AGENT_CLOSED");
        long general = id(no);
        clock.set(NOW.plusYears(4));
        assertThat(jobs.purge().batchRunStatusCd).isEqualTo("SUCCEEDED");
        for (String t : List.of("CLM_INQUIRY", "CLM_INQUIRY_APPLICANT", "CLM_INQUIRY_LEGAL_REQUEST"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t + " WHERE INQUIRY_ID IN (?, ?)", Integer.class, general, legal)).as(t).isZero();
    }

    @Test
    @DisplayName("회원이 탈퇴하면 대리로 낸 요청의 이름과 번호, 요청 범위와 까닭이 운영 행에 남지 않는다")
    void withdrawal() {
        long id = id(request(MEMBER, null, "DELETION", "DELEGATE", "박하늘").inquiryNo());
        legals.decide(id, 0, "REFUSED", "박하늘 님이 원하지 않음", null, ROOT);
        new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(s -> withdrawals.onWithdrawn(MEMBER, clock.now()));
        assertThat(jdbc.queryForMap("SELECT APPLICANT_NM, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = ?", id).values()).containsOnlyNulls();
        Map<String, Object> l = jdbc.queryForMap("SELECT REQUEST_SCOPE_CN, RESULT_REASON_CN, CREATED_BY FROM CLM_INQUIRY_LEGAL_REQUEST WHERE INQUIRY_ID = ?", id);
        assertThat(l.toString()).doesNotContain("박하늘").doesNotContain("" + MEMBER);
        refused(ErrorCode.INQUIRY_NOT_FOUND, () -> legals.contact(id));
    }

    // ---------------------------------------------------------------- 도우미

    private String ip() { return "10.1." + (++n / 250) + "." + (n % 250 + 1); }

    private void tick() { clock.plus(Duration.ofSeconds(61)); }

    /** 이 번호로 간 문자의 수 */
    private int texts(String phone) {
        return (int) sms.calls().stream().filter(c -> phone.equals(c.recipient())).count() - base.getOrDefault(phone, 0);
    }

    private final Map<String, Integer> base = new HashMap<>();

    /** 문자는 답한 뒤에 가므로 count번째가 올 때까지 기다린다 */
    private String sent(String phone, int count) {
        long until = System.currentTimeMillis() + 10_000;
        while (texts(phone) < count) {
            if (System.currentTimeMillis() > until) fail(phone + "로 " + count + "번째 문자가 오지 않음: " + texts(phone));
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
        return sms.lastCode(phone);
    }

    private GuestInquiryService.Input input(String phone, Issued i, String code) {
        return new GuestInquiryService.Input("PRODUCT_INFO", "길이가 궁금해요 " + ++n, "무릎까지 오나요", NAME, phone, VER, i.codeId(), code);
    }

    private String submit(String phone) {
        int before = texts(phone);
        String ip = ip();
        Issued i = codes.sendForSubmit(phone, ip);
        return guests.submit(input(phone, i, sent(phone, before + 1)), List.of(), SalesChannel.PC, i.cookie(), ip);
    }

    private Received request(Long memberId, String phone, String request, String requester, String subject) {
        if (memberId != null) return legals.submit(memberId, new LegalRequestService.Input(request, requester, subject, null, "부탁드립니다 " + ++n, null, null, null, null, null), SalesChannel.PC, null, ip());
        int before = texts(phone);
        Issued i = codes.sendForSubmit(phone, ip());
        return legals.submit(null, new LegalRequestService.Input(request, requester, subject, null, "부탁드립니다 " + ++n, NAME, phone, VER, i.codeId(), sent(phone, before + 1)), SalesChannel.PC, i.cookie(), ip());
    }

    private String memberInquiry() {
        return inquiries.open(MEMBER, new InquiryService.Input("OTHER_INQUIRY", "회원의 문의", "내용", null, null, null, null, null, null), List.of(), SalesChannel.PC);
    }

    private void lock(String phone, String no) {
        tick();
        Issued c = codes.sendForView(phone, no, ip());
        for (int i = 0; i < 4; i++) refused(ErrorCode.CODE_INVALID, () -> codes.open(c.cookie(), no, c.codeId(), "abc", ip()));
        refused(ErrorCode.GUEST_CODE_LOCKED, () -> codes.open(c.cookie(), no, c.codeId(), "abc", ip()));
        assertThat(locked(no)).isTrue();
    }

    private IdentityTicket identity(String name, String phone) { return identity(name, phone, IdentityVerificationService.GUEST_INQUIRY_RECOVERY); }

    private IdentityTicket identity(String name, String phone, String purpose) {
        String t = identities.start("MOBILE_PHONE", purpose, null, "10.9.9.9");
        identityVendor.prepare(t, new IdentityResult(true, null, name, LocalDate.of(1995, 3, 2), "FEMALE", false, phone, "SKT", "GQ-CI-" + name + phone));
        return identities.complete(t);
    }

    private void deliver(long id, int rowVersion) {
        String key = "CLM_PRIVACY_REQUEST_RESULT:" + id + ":" + rowVersion;
        for (NotificationSender.Claim c : sender.claim(10, key)) sender.send(c);
        clock.plus(Duration.ofMinutes(10));
        for (long s : jdbc.queryForList("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Long.class, key)) sender.inquire(s);
        assertThat(jdbc.queryForObject("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", String.class, key)).isEqualTo("DELIVERED");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> rights(long id) { return (Map<String, Object>) queries.guestOne(id).get("rights"); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> rights(long memberId, String no) { return (Map<String, Object>) queries.mineOne(memberId, no).get("rights"); }

    private long id(String no) { return jdbc.queryForObject("SELECT INQUIRY_ID FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Long.class, no); }
    private int ver(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", Integer.class, no); }
    private String state(String no) { return jdbc.queryForObject("SELECT CONCAT_WS('/', INQUIRY_STATUS_CD, CLOSE_REASON_CD) FROM CLM_INQUIRY WHERE INQUIRY_NO = ?", String.class, no); }
    private int failures(String no) { return jdbc.queryForObject("SELECT LOOKUP_FAILURE_CNT FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = ?", Integer.class, id(no)); }
    private boolean locked(String no) { return jdbc.queryForObject("SELECT LOOKUP_LOCKED_AT IS NOT NULL FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = ?", Boolean.class, id(no)); }

    private static Object done(Runnable r) {
        r.run();
        return "ok";
    }

    /** 함께 시작해 결과나 오류 코드를 모은다 */
    @SafeVarargs
    private static List<Object> atOnce(Callable<Object>... work) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(work.length)) {
            List<Future<Object>> all = new ArrayList<>();
            for (Callable<Object> w : work) all.add(pool.submit(() -> {
                go.await();
                try {
                    return w.call();
                } catch (BusinessException e) {
                    return e.code();
                } catch (RuntimeException e) {
                    return e.getClass().getSimpleName();
                }
            }));
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : all) out.add(f.get(30, TimeUnit.SECONDS));
            return out;
        }
    }

    private static void refused(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private static MockMultipartFile part(String name, String json) {
        return new MockMultipartFile(name, "", "application/json", json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String field(MvcResult r, String name) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), "$." + name);
    }

    private void clone(String table, String where, Map<String, String> over) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION = '' ORDER BY ORDINAL_POSITION",
                String.class, table);
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") SELECT " + cols.stream().map(c -> over.getOrDefault(c, c)).collect(Collectors.joining(", ")) + " FROM " + table + " WHERE " + where);
    }
}
