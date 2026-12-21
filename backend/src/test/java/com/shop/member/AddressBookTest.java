package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.MemberAddressService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * 내 배송지 주소록 (회원 배송지 1차 C-311 A, 구현 IM-955 A~IM-957 A, 회원결정 21, C-47, C-57~C-64).
 * 회원은 테스트마다 새로 가입시킨다(이메일·CI 무작위).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AddressBookTest.InsertPause.class})
class AddressBookTest {

    static final String CH = "X-Sales-Channel";

    /** 배송지 INSERT 직전에 멈추는 훅 (잠금 순서 시험, 구현 IM-972 A) */
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class InsertPause {
        static volatile java.util.concurrent.CountDownLatch reached, release;

        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanPostProcessor pauseAddressInsert() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof com.shop.member.mapper.DeliveryAddressMapper target)) return bean;
                    return java.lang.reflect.Proxy.newProxyInstance(target.getClass().getClassLoader(), new Class<?>[]{com.shop.member.mapper.DeliveryAddressMapper.class}, (px, m, args) -> {
                        java.util.concurrent.CountDownLatch in = reached, rel = release;
                        if (in != null && "insert".equals(m.getName())) {
                            reached = null;
                            in.countDown();
                            rel.await(15, java.util.concurrent.TimeUnit.SECONDS);
                        }
                        try {
                            return m.invoke(target, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
                }
            };
        }
    }
    static final String PW = "Shop!2026pw";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired MemberAddressService addresses;
    @Autowired PlatformTransactionManager tm;
    @Autowired com.shop.member.service.MemberOrderSupport memberOrders;

    record Member(long id, String access) {}

    private Cookie verify(String ci) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "주소록", LocalDate.of(1990, 5, 1), "FEMALE", false,
                "010-7777-" + (1000 + Math.floorMod(ci.hashCode(), 9000)), "SKT", ci));
        return mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
    }

    private Member join() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String email = "a" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String consents = "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]";
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(ci)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"consents\":" + consents + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class,
                (String) JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo"));
        MvcResult l = mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"dev-addr\"}")).andReturn();
        assertThat(l.getResponse().getStatus()).as(l.getResponse().getContentAsString()).isEqualTo(200);
        return new Member(id, JsonPath.read(l.getResponse().getContentAsString(), "$.accessToken"));
    }

    private MvcResult call(MockHttpServletRequestBuilder b, String access, String json) throws Exception {
        b.header(CH, "PC").header("Authorization", "Bearer " + access);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b).andReturn();
    }

    static String body(String alias, String place, String request, boolean makeDefault) {
        return "{\"aliasNm\":\"" + alias + "\",\"recipientNm\":\"김주소\",\"recipientPhone\":\"010-1234-5678\",\"postalCode\":\"06236\","
                + "\"roadAddr\":\"서울특별시 강남구 테헤란로 152\",\"detailAddress\":\"801호\",\"legalDongCd\":\"1168010100\","
                + "\"deliveryPlaceCd\":\"" + place + "\",\"entranceAccessMethodCd\":\"PASSWORD\",\"entranceAccess\":\"#1234\""
                + (request == null ? "" : ",\"deliveryRequest\":\"" + request + "\"") + ",\"makeDefault\":" + makeDefault + "}";
    }

    private long add(Member m, String alias, boolean makeDefault) throws Exception {
        MvcResult r = call(post("/api/members/me/addresses"), m.access(), body(alias, "DOOR", null, makeDefault));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return ((Number) JsonPath.read(r.getResponse().getContentAsString(), "$.deliveryAddressId")).longValue();
    }

    private Long defaultId(long memberId) {
        return jdbc.queryForObject("SELECT DEFAULT_DELIVERY_ADDRESS_ID FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", Long.class, memberId);
    }

    @Test
    @DisplayName("등록·목록·원문·수정·기본 바꾸기·삭제: 첫 배송지는 기본, 기본을 지우면 최근 사용 순으로 다음 기본 (C-47, C-57 A, C-58 A)")
    void crud() throws Exception {
        Member m = join();
        long home = add(m, "Home", false);
        assertThat(defaultId(m.id())).isEqualTo(home);   // 첫 배송지는 자동으로 기본 (C-47)
        long office = add(m, "Office", false);
        long cabin = add(m, "Cabin", false);
        assertThat(defaultId(m.id())).isEqualTo(home);
        // 최근 사용: Office가 가장 최근, Cabin은 쓴 적 없음
        jdbc.update("UPDATE MBR_DELIVERY_ADDRESS SET LAST_USED_AT = ? WHERE DELIVERY_ADDRESS_ID = ?", LocalDateTime.of(2026, 12, 1, 10, 0), office);

        MvcResult list = call(get("/api/members/me/addresses"), m.access(), null);
        String json = list.getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(json, "$.maxCount")).isEqualTo(20);
        List<Integer> ids = JsonPath.read(json, "$.items[*].deliveryAddressId");
        assertThat(ids).containsExactly((int) home, (int) office, (int) cabin);   // 기본 먼저, 그다음 최근 사용, 쓴 적 없음은 뒤
        assertThat((String) JsonPath.read(json, "$.items[0].maskedPhone")).isEqualTo("010-****-5678");
        assertThat((Boolean) JsonPath.read(json, "$.items[0].defaultYn")).isTrue();

        MvcResult one = call(get("/api/members/me/addresses/" + office), m.access(), null);
        assertThat((String) JsonPath.read(one.getResponse().getContentAsString(), "$.recipientPhone")).isEqualTo("01012345678");
        assertThat((String) JsonPath.read(one.getResponse().getContentAsString(), "$.entranceAccess")).isEqualTo("#1234");

        // 수정 + 기본으로
        assertThat(call(put("/api/members/me/addresses/" + cabin), m.access(), body("Cabin 2", "OTHER", "창고 앞에 두세요", true)).getResponse().getStatus()).isEqualTo(204);
        assertThat(defaultId(m.id())).isEqualTo(cabin);
        assertThat(jdbc.queryForObject("SELECT ADDRESS_ALIAS_NM FROM MBR_DELIVERY_ADDRESS WHERE DELIVERY_ADDRESS_ID = ?", String.class, cabin)).isEqualTo("Cabin 2");

        // 기본을 지우면: 남은 것 중 최근 사용이 가장 늦은 Office가 기본 (C-58 A)
        assertThat(call(delete("/api/members/me/addresses/" + cabin), m.access(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(defaultId(m.id())).isEqualTo(office);
        // 기본 바꾸기
        assertThat(call(put("/api/members/me/addresses/" + home + "/default"), m.access(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(defaultId(m.id())).isEqualTo(home);
        // 다 지우면 기본도 NULL
        call(delete("/api/members/me/addresses/" + office), m.access(), null);
        call(delete("/api/members/me/addresses/" + home), m.access(), null);
        assertThat(defaultId(m.id())).isNull();
    }

    @Test
    @DisplayName("검사: 기타 수령 장소는 요청 필수 400, 다른 회원의 배송지는 404, 판매 채널 헤더 필수")
    void validation() throws Exception {
        Member a = join();
        Member b = join();
        MvcResult bad = call(post("/api/members/me/addresses"), a.access(), body("Home", "OTHER", null, false));
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        long id = add(a, "Home", false);
        MvcResult other = call(get("/api/members/me/addresses/" + id), b.access(), null);
        assertThat(other.getResponse().getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(other.getResponse().getContentAsString(), "$.code")).isEqualTo("DELIVERY_ADDRESS_NOT_FOUND");
        assertThat(call(delete("/api/members/me/addresses/" + id), b.access(), null).getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/members/me/addresses").header("Authorization", "Bearer " + a.access())).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/members/me/addresses").header(CH, "PC")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("동시성: 19개인 회원이 두 곳을 동시에 등록하면 하나만 저장, 다른 하나는 409 DELIVERY_ADDRESS_LIMIT_EXCEEDED (C-64)")
    void limitConcurrency() throws Exception {
        Member m = join();
        for (int i = 0; i < 19; i++) add(m, "A" + i, false);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<MvcResult>> fs = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final String alias = "Last" + i;
            fs.add(pool.submit(() -> { go.await(); return call(post("/api/members/me/addresses"), m.access(), body(alias, "DOOR", null, false)); }));
        }
        go.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<MvcResult> f : fs) codes.add(f.get(30, TimeUnit.SECONDS).getResponse().getStatus());
        pool.shutdown();
        assertThat(codes).containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DELIVERY_ADDRESS WHERE MEMBER_ID = ?", Integer.class, m.id())).isEqualTo(20);
    }

    @Test
    @DisplayName("주문에서 쓰기 (구현 IM-956 A): 고른 배송지는 최근 사용 일시만, 새 주소 저장, 한도면 저장만 건너뜀, 다른 회원 ID는 무시")
    void useForOrder() throws Exception {
        Member m = join();
        Member other = join();
        long otherId = add(other, "Other", false);
        long home = add(m, "Home", false);
        LocalDateTime at = LocalDateTime.of(2026, 12, 20, 9, 0);
        MemberAddressService.Input in = new MemberAddressService.Input(null, "새수령인", "010-2222-3333", "04524", "서울특별시 중구 세종대로 110",
                null, "12층", "1114010300", "DOOR", null, null, null, false);
        TransactionTemplate tx = new TransactionTemplate(tm);
        tx.executeWithoutResult(s -> addresses.useForOrder(m.id(), home, false, in, at));
        assertThat(jdbc.queryForObject("SELECT LAST_USED_AT FROM MBR_DELIVERY_ADDRESS WHERE DELIVERY_ADDRESS_ID = ?", LocalDateTime.class, home)).isEqualTo(at);
        Long saved = tx.execute(s -> addresses.useForOrder(m.id(), null, true, in, at));
        assertThat(saved).isNotNull();
        assertThat(defaultId(m.id())).isEqualTo(home);   // 이미 기본이 있으면 그대로
        tx.executeWithoutResult(s -> addresses.useForOrder(m.id(), otherId, false, in, at));
        assertThat(jdbc.queryForObject("SELECT LAST_USED_AT FROM MBR_DELIVERY_ADDRESS WHERE DELIVERY_ADDRESS_ID = ?", LocalDateTime.class, otherId)).isNull();
        for (int i = 0; i < 18; i++) add(m, "F" + i, false);
        Long skipped = tx.execute(s -> addresses.useForOrder(m.id(), null, true, in, at));
        assertThat(skipped).isNull();   // 20개라 저장만 건너뜀
    }

    @Test
    @DisplayName("잠금 순서 (구현 IM-972 A): 배송지 등록이 INSERT 직전에 있을 때 같은 회원의 주문(회원 행 → 저장 배송지 사용)이 와도 교착 없이 둘 다 성공")
    void addOrderWhileAddressCreate() throws Exception {
        Member m = join();
        long home = add(m, "Home", false);
        MemberAddressService.Input in = new MemberAddressService.Input("Office", "새수령인", "010-2222-3333", "04524", "서울특별시 중구 세종대로 110",
                null, "12층", "1114010300", "DOOR", null, null, null, false);
        TransactionTemplate tx = new TransactionTemplate(tm);
        java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
        InsertPause.release = release;
        InsertPause.reached = reached;
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<Long> create = ex.submit(() -> addresses.create(m.id(), in));
            assertThat(reached.await(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            // 주문 생성과 같은 순서: 회원 행 배타 잠금 → 저장 배송지 사용(회원 상세 잠금)
            java.util.concurrent.Future<?> order = ex.submit(() -> tx.executeWithoutResult(st -> {
                memberOrders.lockForOrder(m.id(), LocalDate.of(2026, 12, 20));
                addresses.useForOrder(m.id(), home, false, in, LocalDateTime.of(2026, 12, 20, 9, 0));
            }));
            Thread.sleep(1500);
            release.countDown();
            assertThat(create.get(30, java.util.concurrent.TimeUnit.SECONDS)).isNotNull();
            order.get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            release.countDown();
            InsertPause.reached = null;
            ex.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DELIVERY_ADDRESS WHERE MEMBER_ID = ?", Integer.class, m.id())).isEqualTo(2);
    }
}
