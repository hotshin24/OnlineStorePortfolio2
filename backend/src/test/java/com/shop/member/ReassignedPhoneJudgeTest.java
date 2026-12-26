package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.SalesChannel;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 통신사가 다시 준 번호로 가입 (회원 C-15·C-27: tools/pdfgen/policy/content.py 62줄, db/migration/V6__mbr.sql 105·106·121줄).
 * 새 번호를 다른 회원이 갖고 있으면 본인인증한 사람이 우선한다. 앞 회원은 휴대폰 값 4개를 잃고 다음 로그인 때 다시 본인인증한다. 계정, 주문, 주소는 앞 회원의 것이다.
 * 회원은 시험마다 새로 가입시킨다. 주문은 시험 자료의 코트 블랙 M(SKU 1)이고, 시계는 시험 자료에 맞춰 2026-12-06 12:00부터 간다.
 * 쿠폰은 1차에 표도 조회 경로도 없어 볼 것이 없다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ReassignedPhoneJudgeTest.Clocks.class})
class ReassignedPhoneJudgeTest {

    static final String CH = SalesChannel.HEADER;
    static final String PW = "Shop!2026pw", NEW_PW = "Wool#2026";
    static final String OLD_NAME = "박선희", NEW_NAME = "최도윤";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock judgePhoneClock() {
            return Clock.offset(Clock.system(KST), Duration.between(Instant.now(), LocalDateTime.of(2026, 12, 6, 12, 0).atZone(KST).toInstant()));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired Hasher hasher;
    @Autowired OrderCreateService orders;
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired com.shop.member.social.DemoSocialProviderClient demo;

    @Test
    @DisplayName("[판정] 앞 회원이 가입 전에 받아 둔 토큰도 바로 막힌다: 주문, 배송지, 주문 목록 403. 새 회원은 자기 토큰으로 쓴다")
    void oldTokenIsBlocked() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        address(old);
        Member now = join("new", newCi(), old.phone(), NEW_NAME);
        for (String path : List.of("/api/members/orders", "/api/members/me/addresses", "/api/members/me/consents")) {
            MvcResult r = call(get(path), old.access(), null);
            assertThat(r.getResponse().getStatus()).as(path).isEqualTo(403);
            assertThat((String) JsonPath.read(body(r), "$.code")).isEqualTo("IDENTITY_REVERIFICATION_REQUIRED");
            assertThat(call(get(path), now.access(), null).getResponse().getStatus()).as(path).isEqualTo(200);
        }
        assertThat(orderCall(old.id(), old.access()).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("[판정] 앞 회원이 탈퇴 유예 중이어도 가입되고, 앞 회원의 상태는 그대로다. 탈퇴를 철회해도 재인증 전에는 주문하지 못한다")
    void oldMemberPendingWithdrawal() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        MvcResult w = call(post("/api/members/me/withdrawal"), old.access(), "{\"reasonCd\":\"OTHER\",\"reasonDesc\":\"판정\",\"password\":\"" + PW + "\"}");
        assertThat(w.getResponse().getStatus()).as(body(w)).isEqualTo(200);
        Member now = join("new", newCi(), old.phone(), NEW_NAME);
        assertLostNumber(old.id());
        assertThat(account(old.id())).containsEntry("MEMBER_STATUS_CD", "WITHDRAWAL_PENDING");
        assertThat(account(now.id())).containsEntry("MEMBER_STATUS_CD", "ACTIVE");
        String access = JsonPath.read(body(login(old.email(), PW)), "$.accessToken");
        assertThat(call(post("/api/members/me/withdrawal/revoke"), access, null).getResponse().getStatus()).isBetween(200, 204);
        MvcResult denied = orderCall(old.id(), access);
        assertThat(denied.getResponse().getStatus()).isEqualTo(403);
        assertThat((String) JsonPath.read(body(denied), "$.code")).isEqualTo("IDENTITY_REVERIFICATION_REQUIRED");
    }

    @Test
    @DisplayName("[판정] 소셜로 가입해도 같다: 앞 회원에 연결되지 않고 새 회원이 생기며, 앞 회원은 번호만 잃는다")
    void socialSignup() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Map<String, Object> before = account(old.id());
        MvcResult st = mvc.perform(post("/api/members/social/KAKAO/start").header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content("{\"next\":\"/bag\"}")).andReturn();
        String url = JsonPath.read(body(st), "$.authorizeUrl");
        String state = java.net.URLDecoder.decode(url.replaceAll(".*[?&]state=([^&]+).*", "$1"), java.nio.charset.StandardCharsets.UTF_8);
        String sub = "j" + UUID.randomUUID();
        MvcResult cb = mvc.perform(post("/api/members/social/kakao/callback").header(CH, "PC").cookie(st.getResponse().getCookie("SHOP_SOCIAL")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + demo.issueCode("KAKAO", sub) + "\",\"state\":\"" + state + "\",\"deviceIdentifier\":\"dev-" + UUID.randomUUID() + "\"}")).andReturn();
        MvcResult r = mvc.perform(post("/api/members/signup/social").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .cookie(cb.getResponse().getCookie("SHOP_SOCIAL_JOIN"), verify("JOIN", person(newCi(), old.phone(), NEW_NAME)))
                .content("{\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}],\"deviceIdentifier\":\"dev-" + UUID.randomUUID() + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(body(r)).isEqualTo(200);
        assertNoTrace(r, old);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_LOGIN_ACCOUNT WHERE LOGIN_TYPE_CD = 'KAKAO' AND EXTERNAL_ACCOUNT_IDENTIFIER_VAL = ?", Long.class, "kakao-" + sub);
        assertThat(id).isNotEqualTo(old.id());
        assertThat(holders(old.phone())).containsExactly(id);
        assertLostNumber(old.id());
        assertThat(account(old.id())).isEqualTo(before);
    }

    @Test
    @DisplayName("[판정] 알림 발송기가 앞 회원의 수신처로 읽는 번호가 비어 새 회원의 번호로 갈 수 없고, 이메일은 남는다")
    void queuedNotificationDoesNotReachNewOwner() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Member now = join("new", newCi(), old.phone(), NEW_NAME);
        Map<String, Object> contact = jdbc.queryForMap("SELECT MOBILE_PHONE_NUMBER_ENC, EMAIL_ENC FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", old.id());
        assertThat(contact.get("MOBILE_PHONE_NUMBER_ENC")).as("발송기가 보내는 때 읽는 값 (NotificationMapper.findMemberContact)").isNull();
        assertThat(contact.get("EMAIL_ENC")).as("이메일은 남아 법정 통지를 이메일로 받는다").isNotNull();
        assertThat(now.id()).isNotEqualTo(old.id());
    }

    @Test
    @DisplayName("[조사] 먼저 인증만 해 둔 사람이 나중에 인증해 가입한 사람의 번호를 가져가나 (결과를 적기만 한다)")
    void staleVerification() throws Exception {
        String phone = newPhone();
        Cookie early = verify("JOIN", person(newCi(), phone, OLD_NAME));
        Thread.sleep(1100);
        Member later = join("later", newCi(), phone, NEW_NAME);
        MvcResult r = signup(early, email("early"), null);
        System.out.println("[조사] 먼저 인증한 사람의 가입 " + r.getResponse().getStatus() + ", 번호를 가진 회원이 나중에 인증한 사람인가 " + holders(phone).contains(later.id()));
    }

    @Test
    @DisplayName("[판정] 동시성: 같은 번호로 한 사람은 가입, 다른 회원은 본인 정보 변경을 함께 하면 한 사람만 번호를 갖고 500이 없다 (8번)")
    void signupAndIdentityUpdateTogether() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int turn = 0; turn < 8; turn++) {
                Member old = join("old", newCi(), newPhone(), OLD_NAME);
                Member other = join("other", newCi(), newPhone(), "정하늘");
                Cookie joinCookie = verify("JOIN", person(newCi(), old.phone(), NEW_NAME));
                Cookie updateCookie = verify("UPDATE_IDENTITY_INFO", person(other.ci(), old.phone(), "정하늘"), other.access());
                String email = email("both");
                CountDownLatch go = new CountDownLatch(1);
                Future<MvcResult> a = pool.submit(() -> { go.await(); return signup(joinCookie, email, null); });
                Future<MvcResult> b = pool.submit(() -> { go.await(); return mvc.perform(post("/api/members/me/identity-update").header(CH, "PC")
                        .header("Authorization", "Bearer " + other.access()).cookie(updateCookie)).andReturn(); });
                go.countDown();
                MvcResult ra = a.get(60, TimeUnit.SECONDS), rb = b.get(60, TimeUnit.SECONDS);
                System.out.println("[판정] 가입 " + ra.getResponse().getStatus() + ", 변경 " + rb.getResponse().getStatus());
                assertThat(ra.getResponse().getStatus()).as(body(ra)).isIn(201, 409);
                assertThat(rb.getResponse().getStatus()).as(body(rb)).isIn(204, 409);
                List<Long> holders = holders(old.phone());
                assertThat(holders).hasSize(1);
                assertThat(holders.getFirst()).isNotEqualTo(old.id());
                assertLostNumber(old.id());
                if (ra.getResponse().getStatus() == 201 && holders.getFirst() == other.id()) assertLostNumber(memberId(ra));
                if (rb.getResponse().getStatus() == 204 && holders.getFirst() != other.id()) assertLostNumber(other.id());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 확인

    /** 휴대폰 값 4개가 비고 다음 로그인 때 재인증 (C-15, C-27) */
    private void assertLostNumber(long memberId) {
        Map<String, Object> p = phoneOf(memberId);
        for (String c : List.of("ENC", "HASH", "CARRIER", "LAST4")) assertThat(p.get(c)).as("앞 회원의 " + c).isNull();
        assertThat(p.get("REVERIFY")).isEqualTo("Y");
    }

    private void assertUntouched(Member m, Map<String, Object> before, String rejectedEmail) {
        assertThat(phoneOf(m.id())).as("번호를 가진 회원의 값").isEqualTo(before);
        assertThat(before).containsEntry("REVERIFY", "N");
        assertThat(systemLogs(m.id())).as("SYSTEM 변경 기록").isZero();
        assertThat(membersWithEmail(rejectedEmail)).as("만들어지지 않은 회원").isZero();
    }

    /** 앞 회원의 이메일이나 이름이 그대로도, 가린 모양으로도 없다 */
    private static void assertNoTrace(MvcResult r, Member old) throws Exception {
        String local = old.email().substring(0, old.email().indexOf('@'));
        assertThat(body(r)).doesNotContain(old.email(), local, local.substring(0, 2) + "***", OLD_NAME, "박*희");
    }

    private Map<String, Object> phoneOf(long id) {
        return jdbc.queryForMap("SELECT HEX(MOBILE_PHONE_NUMBER_ENC) AS ENC, HEX(MOBILE_PHONE_NUMBER_HASH) AS HASH, MOBILE_CARRIER_CD AS CARRIER,"
                + " HEX(MEMBER_NAME_MOBILE_PHONE_NUMBER_LAST_FOUR_DIGITS_HASH) AS LAST4, IDENTITY_REVERIFICATION_REQUIRED_YN AS REVERIFY FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", id);
    }

    /** 번호를 뺀 계정의 값과 주문·배송지 수 */
    private Map<String, Object> account(long id) {
        return jdbc.queryForMap("SELECT m.MEMBER_NO, m.MEMBER_STATUS_CD, HEX(m.CI_HASH) AS CI_HASH, m.MEMBER_NM, m.BIRTH_DT, HEX(d.EMAIL_ENC) AS EMAIL_ENC, HEX(d.EMAIL_HASH) AS EMAIL_HASH,"
                + " a.PASSWORD_HASH, (SELECT COUNT(*) FROM ORD_ORDER o WHERE o.MEMBER_ID = m.MEMBER_ID) AS ORDERS,"
                + " (SELECT COUNT(*) FROM MBR_DELIVERY_ADDRESS x WHERE x.MEMBER_ID = m.MEMBER_ID) AS ADDRESSES"
                + " FROM MBR_MEMBER m JOIN MBR_MEMBER_DETAIL d ON d.MEMBER_ID = m.MEMBER_ID JOIN MBR_LOGIN_ACCOUNT a ON a.MEMBER_ID = m.MEMBER_ID AND a.LOGIN_TYPE_CD = 'EMAIL'"
                + " WHERE m.MEMBER_ID = ?", id);
    }

    private List<Long> holders(String phone) {
        return jdbc.queryForList("SELECT MEMBER_ID FROM MBR_MEMBER_DETAIL WHERE MOBILE_PHONE_NUMBER_HASH = ?", Long.class, (Object) hasher.hmac(hasher.currentVersion(), phone));
    }

    private int membersWithEmail(String email) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_DETAIL WHERE EMAIL_HASH = ?", Integer.class, (Object) hasher.hmac(hasher.currentVersion(), email));
    }

    private long members() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER", Long.class);
    }

    private List<Map<String, Object>> phoneLogs(long id) {
        return jdbc.queryForList("SELECT CREATED_BY_TYPE_CD, CAST(CHANGED_COLUMN_JSON AS CHAR) AS CHANGED, CAST(BEFORE_VALUE_JSON AS CHAR) AS BEFORE_VALUE, CAST(AFTER_VALUE_JSON AS CHAR) AS AFTER_VALUE,"
                + " CHANGE_REASON_CN FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_DETAIL' AND TARGET_ROW_ID = ?", id);
    }

    private int systemLogs(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_DETAIL' AND TARGET_ROW_ID = ? AND CREATED_BY_TYPE_CD = 'SYSTEM'",
                Integer.class, id);
    }

    // ---------------------------------------------------------------- 준비

    record Member(long id, String email, String ci, String phone, String access) {}

    private static String newCi() { return "CI-" + UUID.randomUUID(); }

    private static String newPhone() {
        return "0107" + String.format("%07d", Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 10_000_000L));
    }

    private static String email(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private static IdentityResult person(String ci, String phone, String name) {
        return new IdentityResult(true, null, name, LocalDate.of(1994, 5, 20), "FEMALE", false, phone, "KT", ci);
    }

    /** 본인인증을 시작하고 업체의 답을 정해 둔다. 거래번호 */
    private String start(String purpose, IdentityResult r) throws Exception {
        return start(purpose, r, null);
    }

    private String start(String purpose, IdentityResult r, String access) throws Exception {
        MockHttpServletRequestBuilder b = post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"MOBILE_PHONE\",\"purpose\":\"" + purpose + "\"}");
        if (access != null) b.header("Authorization", "Bearer " + access);
        MvcResult s = mvc.perform(b).andReturn();
        assertThat(s.getResponse().getStatus()).as(body(s)).isEqualTo(200);
        String txn = JsonPath.read(body(s), "$.transactionNo");
        idv.prepare(txn, r);
        return txn;
    }

    private Cookie verify(String purpose, IdentityResult r) throws Exception {
        return verify(purpose, r, null);
    }

    private Cookie verify(String purpose, IdentityResult r, String access) throws Exception {
        MvcResult c = mvc.perform(post("/api/members/identity-verifications/" + start(purpose, r, access) + "/complete")).andReturn();
        assertThat(c.getResponse().getStatus()).isEqualTo(204);
        return c.getResponse().getCookie("JOIN".equals(purpose) ? "SHOP_JOIN" : "SHOP_IDV");
    }

    private MvcResult signup(Cookie join, String email, String nickname) throws Exception {
        return signup(join, email, nickname, "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]");
    }

    private MvcResult signup(Cookie join, String email, String nickname, String consents) throws Exception {
        MockHttpServletRequestBuilder b = post("/api/members/signup").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\"" + (nickname == null ? "" : ",\"nickname\":\"" + nickname + "\"") + ",\"consents\":" + consents + "}");
        if (join != null) b.cookie(join);
        return mvc.perform(b).andReturn();
    }

    /** 본인인증, 가입, 로그인까지 */
    private Member join(String prefix, String ci, String phone, String name) throws Exception {
        String email = email(prefix);
        MvcResult r = signup(verify("JOIN", person(ci, phone, name)), email, null);
        assertThat(r.getResponse().getStatus()).as("가입: " + body(r)).isEqualTo(201);
        return new Member(memberId(r), email, ci, phone, JsonPath.read(body(login(email, PW)), "$.accessToken"));
    }

    private long memberId(MvcResult signup) throws Exception {
        return jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class, (String) JsonPath.read(body(signup), "$.memberNo"));
    }

    private MvcResult login(String email, String password) throws Exception {
        return mvc.perform(post("/api/members/login").header(CH, "APP").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"deviceIdentifier\":\"dev-" + UUID.randomUUID() + "\"}")).andReturn();
    }

    private MvcResult recover(String path, String body, Cookie cookie) throws Exception {
        return mvc.perform(post("/api/members/account/" + path).header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content(body == null ? "{}" : body).cookie(cookie)).andReturn();
    }

    private MvcResult call(MockHttpServletRequestBuilder b, String access, String body) throws Exception {
        b.header(CH, "PC").header("Authorization", "Bearer " + access);
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(b).andReturn();
    }

    private long address(Member m) throws Exception {
        MvcResult r = call(post("/api/members/me/addresses"), m.access(), "{\"aliasNm\":\"Home\",\"recipientNm\":\"" + OLD_NAME + "\",\"recipientPhone\":\"" + m.phone()
                + "\",\"postalCode\":\"06236\",\"roadAddr\":\"서울특별시 강남구 테헤란로 152\",\"detailAddress\":\"801호\",\"legalDongCd\":\"1168010100\",\"deliveryPlaceCd\":\"DOOR\",\"makeDefault\":true}");
        assertThat(r.getResponse().getStatus()).as(body(r)).isEqualTo(201);
        return ((Number) JsonPath.read(body(r), "$.deliveryAddressId")).longValue();
    }

    private String order(Member m) throws Exception {
        MvcResult r = orderCall(m.id(), m.access());
        assertThat(r.getResponse().getStatus()).as(body(r)).isEqualTo(201);
        return JsonPath.read(body(r), "$.orderNo");
    }

    /** 코트 블랙 M 1벌 주문 요청 (금액은 서버 미리 보기) */
    private MvcResult orderCall(long memberId, String access) throws Exception {
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1));
        long amount = orders.quote(memberId, SalesChannel.PC, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address(OLD_NAME, "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, "1168010100");
        return call(post("/api/members/orders").header("Idempotency-Key", UUID.randomUUID().toString()), access,
                json.writeValueAsString(new OrderCreateRequest("BUY_NOW", "OTHER", lines, amount, ad, "TERMS-2026-11")));
    }

    private static String body(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }
}
