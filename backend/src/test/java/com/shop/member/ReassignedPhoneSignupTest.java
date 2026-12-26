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
@Import({TestcontainersConfiguration.class, ReassignedPhoneSignupTest.Clocks.class})
class ReassignedPhoneSignupTest {

    static final String CH = SalesChannel.HEADER;
    static final String PW = "Shop!2026pw", NEW_PW = "Wool#2026";
    static final String OLD_NAME = "박선희", NEW_NAME = "최도윤";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock reassignedPhoneClock() {
            return Clock.offset(Clock.system(KST), Duration.between(Instant.now(), LocalDateTime.of(2026, 12, 6, 12, 0).atZone(KST).toInstant()));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired Hasher hasher;
    @Autowired OrderCreateService orders;
    final JsonMapper json = JsonMapper.builder().build();

    // ---------------------------------------------------------------- 가입과 번호

    @Test
    @DisplayName("다른 사람이 앞 회원의 번호로 가입: 가입되고 번호를 갖는다. 앞 회원은 휴대폰 값 4개가 비고 재인증 필요 Y, 변경 기록의 행위자는 SYSTEM")
    void newOwnerTakesNumber() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Member now = join("new", newCi(), old.phone(), NEW_NAME);

        assertThat(holders(old.phone())).containsExactly(now.id());
        Map<String, Object> mine = phoneOf(now.id());
        assertThat(mine.get("ENC")).isNotNull();
        assertThat(mine.get("CARRIER")).isEqualTo("KT");
        assertThat(mine.get("LAST4")).isNotNull();
        assertThat(mine.get("REVERIFY")).isEqualTo("N");
        assertLostNumber(old.id());
        List<Map<String, Object>> logs = phoneLogs(old.id());
        assertThat(logs).hasSize(1);
        assertThat(logs.getFirst().get("CREATED_BY_TYPE_CD")).isEqualTo("SYSTEM");
        assertThat(logs.getFirst().get("CHANGED").toString()).contains("MOBILE_PHONE_NUMBER_ENC");
        assertThat(logs.getFirst().toString()).as("변경 기록에 번호가 남지 않는다").doesNotContain(old.phone(), old.phone().substring(3));
    }

    @Test
    @DisplayName("두 회원은 합쳐지지 않는다: 앞 회원의 상태, CI, 이름, 이메일, 비밀번호, 주문, 배송지가 그대로고 전의 비밀번호로 로그인된다")
    void accountsStaySeparate() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        address(old);
        String orderNo = order(old);
        Map<String, Object> before = account(old.id());

        Member now = join("new", newCi(), old.phone(), NEW_NAME);

        assertThat(now.id()).isNotEqualTo(old.id());
        assertThat(account(old.id())).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT MEMBER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo)).isEqualTo(old.id());
        Map<String, Object> mine = account(now.id());
        for (String c : List.of("MEMBER_NO", "CI_HASH", "MEMBER_NM", "EMAIL_HASH")) assertThat(mine.get(c)).as(c).isNotEqualTo(before.get(c));
        assertThat(mine).containsEntry("ORDERS", 0L).containsEntry("ADDRESSES", 0L);
        assertThat(login(old.email(), PW).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("새 회원의 토큰으로 앞 회원의 주문과 배송지를 보거나 바꿀 수 없다")
    void newOwnerCannotReachOldData() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        long addressId = address(old);
        String orderNo = order(old);
        Member now = join("new", newCi(), old.phone(), NEW_NAME);

        MvcResult orders = call(get("/api/members/orders"), now.access(), null);
        assertThat(orders.getResponse().getStatus()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(body(orders), "$")).isEmpty();
        MvcResult addresses = call(get("/api/members/me/addresses"), now.access(), null);
        assertThat(addresses.getResponse().getStatus()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(body(addresses), "$.items")).isEmpty();

        List<MvcResult> denied = List.of(call(get("/api/members/orders/" + orderNo), now.access(), null),
                call(post("/api/members/orders/" + orderNo + "/cancel"), now.access(), null),
                call(get("/api/members/me/addresses/" + addressId), now.access(), null),
                call(delete("/api/members/me/addresses/" + addressId), now.access(), null));
        for (MvcResult r : denied) {
            assertThat(r.getResponse().getStatus()).as(r.getRequest().getMethod() + " " + r.getRequest().getRequestURI()).isEqualTo(404);
            assertNoTrace(r, old);
        }
        assertNoTrace(orders, old);
        assertNoTrace(addresses, old);
        assertNoTrace(call(get("/api/members/me"), now.access(), null), old);
        assertThat(account(old.id())).containsEntry("ORDERS", 1L).containsEntry("ADDRESSES", 1L);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, orderNo)).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    @DisplayName("가입 전 확인, 가입, 가입 실패의 답 어디에도 앞 회원의 이메일이나 이름이 가린 모양으로도 없고, 이미 가입한 사람이라고 하지 않는다")
    void responsesDoNotRevealOldMember() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Cookie cookie = verify("JOIN", person(newCi(), old.phone(), NEW_NAME));

        MvcResult preview = mvc.perform(get("/api/members/signup/identity").cookie(cookie)).andReturn();
        assertThat(preview.getResponse().getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(body(preview), "$.alreadyMember")).isFalse();
        assertThat((String) JsonPath.read(body(preview), "$.maskedEmail")).isNull();
        assertNoTrace(preview, old);

        MvcResult failed = signup(cookie, "short" + old.email(), null, "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true}]");   // 필수 동의가 빠짐
        assertThat(failed.getResponse().getStatus()).isEqualTo(400);
        assertNoTrace(failed, old);

        MvcResult ok = signup(cookie, email("new"), null);
        assertThat(ok.getResponse().getStatus()).as(body(ok)).isEqualTo(201);
        assertNoTrace(ok, old);
    }

    @Test
    @DisplayName("새 회원의 본인인증으로는 자기 이메일만 찾고 자기 비밀번호만 바꾼다. 가입하기 전이면 찾는 계정이 없다")
    void recoveryStaysApart() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        String ci = newCi();
        IdentityResult newOwner = person(ci, old.phone(), NEW_NAME);
        Object oldPassword = account(old.id()).get("PASSWORD_HASH");

        MvcResult none = recover("find-email", null, verify("FIND_EMAIL", newOwner));
        assertThat((Boolean) JsonPath.read(body(none), "$.found")).isFalse();
        assertNoTrace(none, old);
        MvcResult noReset = recover("password-reset/identity", "{\"newPassword\":\"" + NEW_PW + "\"}", verify("RESET_PASSWORD", newOwner));
        assertThat(noReset.getResponse().getStatus()).isBetween(400, 499);
        assertNoTrace(noReset, old);
        assertThat(account(old.id()).get("PASSWORD_HASH")).isEqualTo(oldPassword);

        Member now = join("new", ci, old.phone(), NEW_NAME);
        MvcResult found = recover("find-email", null, verify("FIND_EMAIL", newOwner));
        assertThat((Boolean) JsonPath.read(body(found), "$.found")).isTrue();
        assertThat((String) JsonPath.read(body(found), "$.maskedEmail")).startsWith(now.email().substring(0, 2));
        assertNoTrace(found, old);
        assertThat(recover("password-reset/identity", "{\"newPassword\":\"" + NEW_PW + "\"}", verify("RESET_PASSWORD", newOwner)).getResponse().getStatus()).isEqualTo(204);
        assertThat(login(now.email(), NEW_PW).getResponse().getStatus()).isEqualTo(200);
        assertThat(account(old.id()).get("PASSWORD_HASH")).isEqualTo(oldPassword);
        assertThat(login(old.email(), NEW_PW).getResponse().getStatus()).isNotEqualTo(200);
        assertThat(login(old.email(), PW).getResponse().getStatus()).isEqualTo(200);
    }

    // ---------------------------------------------------------------- 바뀌지 않아야 할 때

    @Test
    @DisplayName("본인인증을 시작만 했거나 실패했으면 가입되지 않고 앞 회원의 번호도 그대로다")
    void unfinishedVerificationChangesNothing() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Map<String, Object> before = phoneOf(old.id());

        start("JOIN", person(newCi(), old.phone(), NEW_NAME));   // 완료하지 않음
        String failedTxn = start("JOIN", IdentityResult.fail("시험이 만든 인증 실패"));
        Cookie none = mvc.perform(post("/api/members/identity-verifications/" + failedTxn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
        assertThat(none == null || none.getValue() == null || none.getValue().isEmpty()).as("실패한 인증은 가입 쿠키를 주지 않는다").isTrue();

        String email = email("new");
        MvcResult r = signup(null, email, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) JsonPath.read(body(r), "$.code")).isEqualTo("IDENTITY_VERIFICATION_INVALID");
        assertUntouched(old, before, email);
    }

    @Test
    @DisplayName("이미 가입에 쓴 본인인증을 다시 내면 가입되지 않고, 그사이 그 번호를 갖게 된 회원의 값도 그대로다")
    void usedVerificationChangesNothing() throws Exception {
        String phone = newPhone();
        Cookie used = verify("JOIN", person(newCi(), phone, NEW_NAME));
        assertThat(signup(used, email("one"), null).getResponse().getStatus()).isEqualTo(201);
        // 그 번호가 다른 회원에게 갔다 (본인 정보 변경, 이미 있는 경로)
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Cookie update = verify("UPDATE_IDENTITY_INFO", person(old.ci(), phone, OLD_NAME), old.access());
        assertThat(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + old.access()).cookie(update))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(holders(phone)).containsExactly(old.id());
        Map<String, Object> before = phoneOf(old.id());

        String email = email("two");
        MvcResult again = signup(used, email, null);
        assertThat((String) JsonPath.read(body(again), "$.code")).isEqualTo("IDENTITY_VERIFICATION_INVALID");
        assertUntouched(old, before, email);
    }

    @Test
    @DisplayName("가입이 뒤에서 실패하면 (이메일 중복, 닉네임 중복) 앞 회원의 번호와 재인증 표시, 변경 기록도 되돌아온다")
    void failedSignupGivesNumberBack() throws Exception {
        String nickname = "n" + UUID.randomUUID().toString().substring(0, 8);
        String oldEmail = email("old"), phone = newPhone();
        MvcResult first = signup(verify("JOIN", person(newCi(), phone, OLD_NAME)), oldEmail, nickname);
        assertThat(first.getResponse().getStatus()).as(body(first)).isEqualTo(201);
        Member old = new Member(memberId(first), oldEmail, null, phone, null);
        Map<String, Object> before = phoneOf(old.id());
        long members = members();

        MvcResult sameEmail = signup(verify("JOIN", person(newCi(), phone, NEW_NAME)), oldEmail, null);
        assertThat((String) JsonPath.read(body(sameEmail), "$.code")).isEqualTo("EMAIL_IN_USE");
        assertNoTrace(sameEmail, old);
        assertThat(phoneOf(old.id())).isEqualTo(before);

        String email = email("new");
        MvcResult sameNickname = signup(verify("JOIN", person(newCi(), phone, NEW_NAME)), email, nickname);
        assertThat(sameNickname.getResponse().getStatus()).isBetween(400, 499);
        assertNoTrace(sameNickname, old);
        assertUntouched(old, before, email);
        assertThat(members()).isEqualTo(members);
    }

    @Test
    @DisplayName("CI가 같은 사람이면 번호가 같든 다른 회원의 번호든 새 회원을 만들지 않고, 누구의 번호도 바꾸지 않는다")
    void samePersonIsNotNewMember() throws Exception {
        Member me = join("me", newCi(), newPhone(), OLD_NAME);
        Member other = join("other", newCi(), newPhone(), NEW_NAME);
        Map<String, Object> mine = phoneOf(me.id()), others = phoneOf(other.id());
        long members = members();
        for (String phone : List.of(me.phone(), other.phone())) {
            String email = email("again");
            MvcResult r = signup(verify("JOIN", person(me.ci(), phone, OLD_NAME)), email, null);
            assertThat(r.getResponse().getStatus()).isEqualTo(409);
            assertThat((String) JsonPath.read(body(r), "$.code")).isEqualTo("ALREADY_MEMBER");
            assertUntouched(me, mine, email);
            assertUntouched(other, others, email);
        }
        assertThat(members()).isEqualTo(members);
    }

    // ---------------------------------------------------------------- 앞 회원의 다음 로그인

    @Test
    @DisplayName("앞 회원은 다음 로그인에서 재인증하라는 답을 받고, 재인증하기 전에는 주문하지 못한다. 자기 새 번호로 재인증하면 주문된다")
    void oldMemberReverifiesBeforeOrdering() throws Exception {
        Member old = join("old", newCi(), newPhone(), OLD_NAME);
        Member now = join("new", newCi(), old.phone(), NEW_NAME);

        MvcResult login = login(old.email(), PW);
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(body(login), "$.identityReverificationRequired")).isTrue();
        String access = JsonPath.read(body(login), "$.accessToken");
        MvcResult denied = orderCall(old.id(), access);
        assertThat(denied.getResponse().getStatus()).isEqualTo(403);
        assertThat((String) JsonPath.read(body(denied), "$.code")).isEqualTo("IDENTITY_REVERIFICATION_REQUIRED");
        assertThat(account(old.id())).containsEntry("ORDERS", 0L);

        String next = newPhone();
        Cookie again = verify("UPDATE_IDENTITY_INFO", person(old.ci(), next, OLD_NAME), access);
        assertThat(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + access).cookie(again))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(phoneOf(old.id())).containsEntry("REVERIFY", "N");
        assertThat(holders(next)).containsExactly(old.id());
        assertThat(holders(old.phone())).as("새 회원의 번호는 그대로").containsExactly(now.id());
        MvcResult ordered = orderCall(old.id(), access);
        assertThat(ordered.getResponse().getStatus()).as(body(ordered)).isEqualTo(201);
    }

    // ---------------------------------------------------------------- 동시성

    @ParameterizedTest(name = "앞 회원 있음: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("동시성: 두 사람이 같은 번호로 함께 가입하면 한 사람만 번호를 갖는다. 다른 사람은 가입되지 않았거나, 가입됐으면 번호가 비고 재인증이 필요하다")
    void onlyOneOfTwoGetsNumber(boolean hasOld) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int turn = 0; turn < 3; turn++) {
                String phone = newPhone();
                Member old = hasOld ? join("old", newCi(), phone, OLD_NAME) : null;
                List<String> emails = List.of(email("one"), email("two"));
                List<Cookie> cookies = List.of(verify("JOIN", person(newCi(), phone, NEW_NAME)), verify("JOIN", person(newCi(), phone, NEW_NAME)));
                CountDownLatch go = new CountDownLatch(1);
                List<Future<MvcResult>> running = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    Cookie cookie = cookies.get(i);
                    String email = emails.get(i);
                    running.add(pool.submit(() -> { go.await(); return signup(cookie, email, null); }));
                }
                go.countDown();
                List<Long> joined = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    MvcResult r = running.get(i).get(60, TimeUnit.SECONDS);
                    assertThat(r.getResponse().getStatus()).as(body(r)).isIn(201, 409);
                    if (r.getResponse().getStatus() == 201) joined.add(memberId(r));
                    else assertThat(membersWithEmail(emails.get(i))).as("거절된 가입은 회원을 남기지 않는다").isZero();
                    if (old != null) assertNoTrace(r, old);
                }
                assertThat(joined).as("적어도 한 사람은 가입된다").isNotEmpty();
                List<Long> holders = holders(phone);
                assertThat(holders).hasSize(1);
                assertThat(joined).contains(holders.getFirst());
                for (long id : joined) if (id != holders.getFirst()) assertLostNumber(id);
                if (old != null) assertLostNumber(old.id());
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
