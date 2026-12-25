package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.web.SalesChannel;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.AuthService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderCreateService.QuoteRequest;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentBatchService;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 로그아웃하면 그 로그인의 토큰을 서버가 바로 거절한다 (STB-118, 2026-12-25 사용자 결정 "로그아웃토큰 A") */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, LogoutTokenTest.Clocks.class})
class LogoutTokenTest {

    static final String CH = "X-Sales-Channel", PW = "Shop!2026pw";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final AtomicInteger SEQ = new AtomicInteger(7000);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(KST).toInstant());

        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock logoutClock() { return new MovableClock(); }
    }

    record Session(String access, Cookie refresh) {}

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired FakePgClient pg;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired PaymentBatchService batch;
    @Autowired AuthService auth;
    @Autowired com.shop.member.service.MemberAccountService accounts;

    private String join() throws Exception {
        int n = SEQ.incrementAndGet();
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "김민지", LocalDate.of(1995, 3, 14), "FEMALE", false, "010-5555-" + n, "SKT", "CI-" + UUID.randomUUID()));
        Cookie join = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
        String email = "logout" + n + UUID.randomUUID().toString().substring(0, 6) + "@example.com";
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(join).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\",\"password\":\"" + PW
                + "\",\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true,\"termsVer\":\"2026.12\"},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true,\"termsVer\":\"2026.12\"}]}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return email;
    }

    private Session login(String email, String device) throws Exception {
        return session(mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"" + device + "\"}")).andReturn());
    }

    private static Session session(MvcResult r) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return new Session(JsonPath.read(r.getResponse().getContentAsString(), "$.accessToken"), r.getResponse().getCookie("SHOP_RT"));
    }

    private MvcResult refresh(Cookie c) throws Exception {
        return mvc.perform(post("/api/members/token/refresh").header(CH, "PC").cookie(c)).andReturn();
    }

    private void logout(Cookie c) throws Exception {
        assertThat(mvc.perform(post("/api/members/token/logout").header(CH, "PC").cookie(c)).andReturn().getResponse().getStatus()).isEqualTo(204);
    }

    private int me(Session s) throws Exception {
        return mvc.perform(get("/api/members/me").header(CH, "PC").header("Authorization", "Bearer " + s.access())).andReturn().getResponse().getStatus();
    }

    private int orderList(Session s) throws Exception {
        return mvc.perform(get("/api/members/orders").header(CH, "PC").header("Authorization", "Bearer " + s.access())).andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("로그아웃하면 그 로그인에서 나온 액세스 토큰이 모두(다른 탭이 재발급으로 받은 것도) 바로 401이고 재발급도 안 된다. 다른 기기는 그대로 쓴다. 두 번 로그아웃해도 된다")
    void thisSessionOnly() throws Exception {
        String email = join();
        Session tab1 = login(email, "pc-1"), phone = login(email, "phone-1");
        Session tab2 = session(refresh(tab1.refresh()));
        assertThat(List.of(me(tab1), me(tab2), me(phone))).containsOnly(200);
        logout(tab2.refresh());
        assertThat(List.of(me(tab1), me(tab2), orderList(tab1), orderList(tab2))).containsOnly(401);
        assertThat(refresh(tab2.refresh()).getResponse().getStatus()).isEqualTo(401);
        assertThat(me(phone)).isEqualTo(200);
        assertThat(refresh(phone.refresh()).getResponse().getStatus()).isEqualTo(200);
        logout(tab2.refresh());
    }

    @Test
    @DisplayName("같은 기기에서 다시 로그인하거나 다른 회원으로 로그인해도, 로그아웃한 앞 토큰은 살아나지 않고 새 토큰만 된다")
    void loginAgainAndSwitch() throws Exception {
        String a = join(), b = join();
        Session first = login(a, "shared-pc");
        logout(first.refresh());
        Session again = login(a, "shared-pc");
        assertThat(List.of(me(first), me(again))).containsExactly(401, 200);
        logout(again.refresh());
        Session other = login(b, "shared-pc");
        assertThat(List.of(me(first), me(again), me(other))).containsExactly(401, 401, 200);
    }

    @Test
    @DisplayName("재발급과 로그아웃이 겹쳐도 로그아웃 뒤에 살아 있는 토큰이 없다 (10번)")
    void refreshVersusLogout() throws Exception {
        String email = join();
        for (int i = 0; i < 10; i++) {
            Session s = login(email, "race-" + i);
            var ex = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var go = new java.util.concurrent.CountDownLatch(1);
                var r = ex.submit(() -> { go.await(); return refresh(s.refresh()); });
                var o = ex.submit(() -> { go.await(); logout(s.refresh()); return null; });
                go.countDown();
                MvcResult got = r.get(30, java.util.concurrent.TimeUnit.SECONDS);
                o.get(30, java.util.concurrent.TimeUnit.SECONDS);
                assertThat(me(s)).isEqualTo(401);
                if (got.getResponse().getStatus() == 200) {
                    Session late = session(got);
                    assertThat(me(late)).as("겹친 재발급이 준 토큰").isEqualTo(401);
                    assertThat(refresh(late.refresh()).getResponse().getStatus()).isEqualTo(401);
                }
            } finally {
                ex.shutdownNow();
            }
        }
    }

    private MvcResult changePassword(Session s, String current, String next) throws Exception {
        return mvc.perform(post("/api/members/me/password").header(CH, "PC").header("Authorization", "Bearer " + s.access()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}")).andReturn();
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 모든 기기의 액세스·리프레시 토큰이 바로 막힌다. 지금 비밀번호를 맞게 적은 이 기기만 새 토큰을 받고, 틀리면 아무것도 끊기거나 새로 나가지 않는다")
    void passwordChange() throws Exception {
        String email = join();
        Session pc = login(email, "pc-1"), phone = login(email, "phone-1");
        MvcResult wrong = changePassword(pc, "Wrong!2026pw", "Next!2026pw");
        assertThat(wrong.getResponse().getStatus()).isNotEqualTo(200);
        assertThat(wrong.getResponse().getCookie("SHOP_RT")).isNull();
        assertThat(List.of(me(pc), me(phone))).containsOnly(200);
        Session fresh = session(changePassword(pc, PW, "Next!2026pw"));
        assertThat(List.of(me(pc), me(phone), me(fresh))).containsExactly(401, 401, 200);
        assertThat(List.of(refresh(pc.refresh()).getResponse().getStatus(), refresh(phone.refresh()).getResponse().getStatus())).containsOnly(401);
        assertThat(me(session(refresh(fresh.refresh())))).isEqualTo(200);
    }

    @Test
    @DisplayName("비밀번호 변경에서 틀린 횟수는 로그인과 합쳐 세고, 5번째에 잠긴다. 잠긴 뒤에는 맞는 비밀번호로도 바꿀 수 없고 새 토큰도 없다. 맞게 적으면 횟수가 0이 된다")
    void passwordChangeLocks() throws Exception {
        String email = join(), other = join();
        Session pc = login(email, "pc-1"), ok = login(other, "pc-1");
        String wrongLogin = "{\"email\":\"" + email + "\",\"password\":\"Wrong!2026pw\",\"deviceIdentifier\":\"pc-1\"}";
        for (int i = 0; i < 2; i++) mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content(wrongLogin)).andReturn();
        for (int i = 0; i < 2; i++) assertThat(code(changePassword(pc, "Wrong!2026pw", "Next!2026pw"))).isEqualTo("PASSWORD_MISMATCH");
        assertThat(code(changePassword(pc, "Wrong!2026pw", "Next!2026pw"))).as("로그인 2번 + 변경 3번").isEqualTo("LOGIN_LOCKED");
        MvcResult right = changePassword(pc, PW, "Next!2026pw");
        assertThat(code(right)).isEqualTo("LOGIN_LOCKED");
        assertThat(right.getResponse().getCookie("SHOP_RT")).isNull();
        assertThat(me(pc)).as("잠금은 이미 로그인한 기기를 끊지 않는다").isEqualTo(200);

        for (int i = 0; i < 4; i++) changePassword(ok, "Wrong!2026pw", "Next!2026pw");
        Session fresh = session(changePassword(ok, PW, "Next!2026pw"));
        for (int i = 0; i < 4; i++) assertThat(code(changePassword(fresh, "Wrong!2026pw", "Other!2026pw"))).as("다시 0부터").isEqualTo("PASSWORD_MISMATCH");
    }

    private static String code(MvcResult r) throws Exception { return JsonPath.read(r.getResponse().getContentAsString(), "$.code"); }

    @Test
    @DisplayName("비밀번호 변경이 저장되기 바로 전에 같은 기기가 로그아웃했으면 바꾸지 않고 새 로그인도 만들지 않는다")
    void logoutBeforePasswordChangeSaves() throws Exception {
        String email = join();
        Session pc = login(email, "pc-1");
        long member = jdbc.queryForObject("SELECT MAX(MEMBER_ID) FROM MBR_MEMBER", Long.class);
        String sid = jdbc.queryForObject("SELECT REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN'", String.class, member);
        long device = jdbc.queryForObject("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN'", Long.class, member);
        auth.logout(pc.refresh().getValue());   // 요청은 이미 문을 지난 뒤
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> accounts.changePassword(member, device, sid, PW, "Next!2026pw", "127.0.0.1")).isInstanceOf(com.shop.common.web.BusinessException.class).hasMessageContaining("로그아웃된 기기");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN' AND REFRESH_TOKEN_REVOKED_AT IS NULL", Integer.class, member)).isZero();
        assertThat(me(login(email, "pc-1"))).as("비밀번호는 그대로").isEqualTo(200);
    }

    @Test
    @DisplayName("다른 기기의 재발급과 비밀번호 변경이 겹쳐도, 변경 뒤에 살아 있는 것은 바꾼 기기의 새 로그인 하나뿐이다 (10번)")
    void refreshVersusPasswordChange() throws Exception {
        String email = join();
        Session pc = login(email, "pc-1");
        long member = jdbc.queryForObject("SELECT MAX(MEMBER_ID) FROM MBR_MEMBER", Long.class);
        String[] pw = {PW, null};
        for (int i = 0; i < 10; i++) {
            pw[1] = "Next!2026pw" + i;
            Session now = pc;
            String current = pw[0], next = pw[1];
            Session phone = session(mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"" + current + "\",\"deviceIdentifier\":\"phone-" + i + "\"}")).andReturn());
            var ex = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var go = new java.util.concurrent.CountDownLatch(1);
                var r = ex.submit(() -> { go.await(); return refresh(phone.refresh()); });
                var c = ex.submit(() -> { go.await(); return changePassword(now, current, next); });
                go.countDown();
                pc = session(c.get(30, java.util.concurrent.TimeUnit.SECONDS));
                MvcResult got = r.get(30, java.util.concurrent.TimeUnit.SECONDS);
                if (got.getResponse().getStatus() == 200) assertThat(me(session(got))).as("겹친 재발급이 준 토큰").isEqualTo(401);
                assertThat(List.of(me(now), me(phone), me(pc))).containsExactly(401, 401, 200);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN' AND REFRESH_TOKEN_REVOKED_AT IS NULL AND REFRESH_TOKEN_ROTATED_AT IS NULL", Integer.class, member)).isEqualTo(1);
            } finally {
                ex.shutdownNow();
            }
            pw[0] = next;
        }
    }

    // ---- 결제 중 로그아웃 ----

    private record Paying(long memberId, Session session, String orderNo, String paymentNo, String paymentKey, long amount) {}

    private Paying paying() throws Exception {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 10, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID = 7 AND WAREHOUSE_ID = 1", LocalDateTime.now(clock));
        Session s = login(join(), "pay-pc");
        long member = jdbc.queryForObject("SELECT MAX(MEMBER_ID) FROM MBR_MEMBER", Long.class);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(7L, 1));
        long amount = orders.quote(member, SalesChannel.PC, new QuoteRequest("CART", lines, null)).paymentAmt();
        var ad = new OrderCreateRequest.Address("김민지", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "호수 " + UUID.randomUUID().toString().substring(0, 8), "DOOR", null, null, null, null);
        String orderNo = orders.create(member, SalesChannel.PC, UUID.randomUUID().toString(), "127.0.0.1", new OrderCreateRequest("CART", "MACOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String no = payments.start(member, orderNo, SalesChannel.PC, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        return new Paying(member, s, orderNo, no, "pk-" + UUID.randomUUID(), amount);
    }

    private int confirm(Paying p) throws Exception {
        return mvc.perform(post("/api/members/payments/" + p.paymentNo() + "/confirm").header(CH, "PC").header("Authorization", "Bearer " + p.session().access())
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentKey\":\"" + p.paymentKey() + "\",\"amount\":" + p.amount() + "}")).andReturn().getResponse().getStatus();
    }

    private String status(Paying p) {
        return jdbc.queryForObject("SELECT CONCAT(p.PAYMENT_STATUS_CD, '/', o.ORDER_STATUS_CD, '/', (SELECT COUNT(*) FROM PAY_PAYMENT x WHERE x.ORDER_ID = o.ORDER_ID AND x.PAYMENT_STATUS_CD = 'APPROVED'))"
                + " FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID = p.ORDER_ID WHERE p.PAYMENT_NO = ?", String.class, p.paymentNo());
    }

    @Test
    @DisplayName("결제사가 승인하는 사이 로그아웃해도 결제와 주문은 끝까지 저장되고 한 번만 승인된다. 로그아웃한 토큰의 다시 승인은 401이고 결제사에 가지 않는다")
    void logoutDuringApproval() throws Exception {
        Paying p = paying();
        pg.prepare(p.paymentKey(), r -> {
            auth.logout(p.session().refresh().getValue());
            return FakePgClient.cardApproval(r, OffsetDateTime.now(clock));
        });
        confirm(p);
        assertThat(status(p)).startsWith("APPROVED/").endsWith("/1").doesNotContain("PAYMENT_PENDING");
        assertThat(confirm(p)).isEqualTo(401);
        assertThat(pg.calls(p.paymentKey())).isEqualTo(1);
    }

    @Test
    @DisplayName("결제사 답을 못 받은 채 로그아웃하면 조회 배치가 승인을 찾아 주문까지 끝낸다. 승인 요청은 한 번이고 승인된 결제도 하나다")
    void logoutWithUnknownResult() throws Exception {
        Paying p = paying();
        AtomicReference<FakePgClient.Request> asked = new AtomicReference<>();
        pg.prepare(p.paymentKey(), r -> {
            asked.set(r);
            auth.logout(p.session().refresh().getValue());
            throw new PgUnknownResultException("응답 없음");
        });
        confirm(p);
        assertThat(status(p)).startsWith("UNKNOWN/").endsWith("/0");
        assertThat(confirm(p)).isEqualTo(401);
        pg.prepareInquiry(p.paymentKey(), r -> FakePgClient.cardApproval(asked.get(), OffsetDateTime.now(clock)));
        batch.inquireUnknownApprovals();
        assertThat(status(p)).startsWith("APPROVED/").endsWith("/1");
        assertThat(pg.calls(p.paymentKey())).isEqualTo(1);
    }
}
