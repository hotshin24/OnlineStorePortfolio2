package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.notification.service.NotificationDeadlineMonitorService;
import com.shop.notification.service.NotificationSender;
import com.shop.notification.service.NotificationSender.Claim;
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

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 내 동의 조회·변경과 광고 수신 처리 결과 통지 (구현 IM-534 A~IM-537 A, 회원 C-301 A, 알림 NT-62 A·NT-63 A, 배치 BT-69 A).
 * 회원은 테스트마다 새로 가입시킨다(이메일·CI 무작위). 감시 작업은 테스트 데이터 관리자(SYS_NOTIFICATION READ)에게 알린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class ConsentTest {

    static final String CH = "X-Sales-Channel";
    static final String PW = "Shop!2026pw";
    static final List<String> ADS = List.of("ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH", "NIGHT_ADVERTISING");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired NotificationSender sender;
    @Autowired NotificationDeadlineMonitorService monitor;

    record Member(long id, String access) {}

    private Cookie verify(String ci) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "한소율", LocalDate.of(1995, 3, 9), "FEMALE", false,
                "010-6666-" + (1000 + Math.floorMod(ci.hashCode(), 9000)), "SKT", ci));
        return mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
    }

    /** 가입 화면처럼 12항목을 모두 보냄: 필수 2 + 이메일 광고만 동의, 나머지 선택 N, 이용·제공 내역 통지 Y */
    private Member join() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String email = "c" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        StringBuilder c = new StringBuilder("[");
        Map<String, Boolean> items = new LinkedHashMap<>();
        items.put("TERMS_OF_SERVICE", true);
        items.put("PRIVACY_NOTICE", true);
        items.put("PRIVACY_USAGE_NOTICE", true);
        items.put("MARKETING_PRIVACY_COLLECTION", false);
        items.put("ADVERTISING_SMS", false);
        items.put("ADVERTISING_EMAIL", true);
        items.put("ADVERTISING_PUSH", false);
        items.put("NIGHT_ADVERTISING", false);
        items.put("BODY_INFORMATION", false);
        items.put("ADVERTISING_PLATFORM_SHARE", false);
        items.put("ANALYTICS_OVERSEAS_TRANSFER", false);
        items.put("REFUND_ACCOUNT_STORAGE", false);
        items.forEach((k, v) -> c.append(c.length() > 1 ? "," : "").append("{\"item\":\"").append(k).append("\",\"agreed\":").append(v).append("}"));
        c.append("]");
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(ci)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"consents\":" + c + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class,
                (String) JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo"));
        MvcResult l = mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"dev-consent\"}")).andReturn();
        assertThat(l.getResponse().getStatus()).as(l.getResponse().getContentAsString()).isEqualTo(200);
        return new Member(id, JsonPath.read(l.getResponse().getContentAsString(), "$.accessToken"));
    }

    private MvcResult change(Member m, String body) throws Exception {
        return mvc.perform(put("/api/members/me/consents").header(CH, "MOBILE_WEB").header("Authorization", "Bearer " + m.access())
                .contentType(MediaType.APPLICATION_JSON).content("{\"items\":" + body + "}")).andReturn();
    }

    private Map<String, String> current(long memberId) {
        Map<String, String> m = new HashMap<>();
        jdbc.queryForList("SELECT CONSENT_ITEM_CD, AGREED_YN FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CURRENT_YN = 'Y'", memberId)
                .forEach(r -> m.put((String) r.get("CONSENT_ITEM_CD"), (String) r.get("AGREED_YN")));
        return m;
    }

    private List<Map<String, Object>> notices(long memberId) {
        return jdbc.queryForList("SELECT NOTIFICATION_SEND_ID, SEND_KEY_VAL, TEMPLATE_VARIABLE_JSON, BUSINESS_REF_ID FROM SYS_NOTIFICATION_SEND"
                + " WHERE NOTIFICATION_TYPE_CD = 'MBR_AD_CONSENT_RESULT' AND SEND_ATTEMPT_SN = 1 AND MEMBER_ID = ? ORDER BY NOTIFICATION_SEND_ID", memberId);
    }

    /** 그 발송 키의 행을 보내고 결과까지 반영 (NotificationTestSupport와 같은 방식, 가입 회원은 실제 암호문이라 연락처를 바꾸지 않음) */
    private void deliver(String key) {
        for (int round = 0; round < 5; round++) {
            List<Claim> claims = sender.claim(100, key);
            if (claims.isEmpty()) break;
            for (Claim c : claims) sender.send(c);
            for (long id : jdbc.queryForList("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_STATUS_CD = 'ACCEPTED'"
                    + " AND RESULT_CONFIRMED_AT IS NULL AND SEND_KEY_VAL = ?", Long.class, key))
                sender.inquire(id);
        }
    }

    @Test
    @DisplayName("가입: 광고 4행에 통지 1건, 대표 행 키·동의·거부 문구, 결과 반영이 4행 모두에 같은 시각")
    void joinNotice() throws Exception {
        Member m = join();
        List<Long> ads = jdbc.queryForList("SELECT CONSENT_ID FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD IN ('ADVERTISING_SMS','ADVERTISING_EMAIL','ADVERTISING_PUSH','NIGHT_ADVERTISING') ORDER BY CONSENT_ID",
                Long.class, m.id());
        List<Map<String, Object>> n = notices(m.id());
        assertThat(n).hasSize(1);
        assertThat(n.get(0).get("SEND_KEY_VAL")).isEqualTo("MBR_AD_CONSENT_RESULT:" + ads.get(0));
        String vars = (String) n.get(0).get("TEMPLATE_VARIABLE_JSON");
        assertThat((String) JsonPath.read(vars, "$.처리내용")).isEqualTo("동의: 이메일 / 거부: 문자, 앱 푸시, 야간");
        assertThat(JsonPath.<List<Integer>>read(vars, "$.동의행ID")).containsExactlyElementsOf(ads.stream().map(Long::intValue).toList());

        deliver("MBR_AD_CONSENT_RESULT:" + ads.get(0));
        List<Object> at = jdbc.queryForList("SELECT RESULT_NOTICE_SENT_AT FROM MBR_CONSENT WHERE CONSENT_ID IN (" + ads.get(0) + "," + ads.get(1) + "," + ads.get(2) + "," + ads.get(3) + ")", Object.class);
        assertThat(at).doesNotContainNull();
        assertThat(new HashSet<>(at)).hasSize(1);
    }

    @Test
    @DisplayName("변경: 바뀐 항목만 새 현재 행, 광고 통지 1건(동의·철회), 안내 발송 일시는 새 현재 행으로, 바뀐 것 없으면 아무것도 안 함")
    void changeOnce() throws Exception {
        Member m = join();
        jdbc.update("UPDATE MBR_CONSENT SET LAST_NOTICE_SENT_AT = '2026-11-01 10:00:00' WHERE MEMBER_ID = ? AND CURRENT_YN = 'Y' AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL'", m.id());
        MvcResult g = mvc.perform(get("/api/members/me/consents").header(CH, "PC").header("Authorization", "Bearer " + m.access())).andReturn();
        assertThat(g.getResponse().getStatus()).isEqualTo(200);
        String body = g.getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.items[*].item")).hasSize(8).doesNotContain("TERMS_OF_SERVICE", "REFUND_ACCOUNT_STORAGE", "ANALYTICS_OVERSEAS_TRANSFER");
        String seenEmail = JsonPath.<List<String>>read(body, "$.items[?(@.item=='ADVERTISING_EMAIL')].changedAt").get(0);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ?", Integer.class, m.id());

        MvcResult r = change(m, "[{\"item\":\"ADVERTISING_SMS\",\"agreed\":true},{\"item\":\"ADVERTISING_EMAIL\",\"agreed\":false,\"seenChangedAt\":\"" + seenEmail + "\"},"
                + "{\"item\":\"ADVERTISING_PUSH\",\"agreed\":false}]");
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ?", Integer.class, m.id())).isEqualTo(before + 2);
        Map<String, String> cur = current(m.id());
        assertThat(cur.get("ADVERTISING_SMS")).isEqualTo("Y");
        assertThat(cur.get("ADVERTISING_EMAIL")).isEqualTo("N");
        Map<String, Object> email = jdbc.queryForMap("SELECT CONSENT_PATH_CD, SALES_CHANNEL_CD, LAST_NOTICE_SENT_AT FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CURRENT_YN = 'Y' AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL'", m.id());
        assertThat(email.get("CONSENT_PATH_CD")).isEqualTo("MY_PAGE");
        assertThat(email.get("SALES_CHANNEL_CD")).isEqualTo("MOBILE_WEB");
        assertThat(email.get("LAST_NOTICE_SENT_AT")).isNotNull();   // C-201 A: 새 현재 행으로 옮김
        List<Map<String, Object>> n = notices(m.id());
        assertThat(n).hasSize(2);
        assertThat((String) JsonPath.read((String) n.get(1).get("TEMPLATE_VARIABLE_JSON"), "$.처리내용")).isEqualTo("동의: 문자 / 철회: 이메일");
        assertThat(JsonPath.<List<Integer>>read((String) n.get(1).get("TEMPLATE_VARIABLE_JSON"), "$.동의행ID")).hasSize(2);

        // 바뀐 것 없음: 행도 통지도 늘지 않음
        assertThat(change(m, "[{\"item\":\"ADVERTISING_SMS\",\"agreed\":true}]").getResponse().getStatus()).isEqualTo(200);
        assertThat(notices(m.id())).hasSize(2);
        // 광고가 아닌 항목: 문서 버전, 통지 없음
        assertThat(change(m, "[{\"item\":\"BODY_INFORMATION\",\"agreed\":true}]").getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT TERMS_VER FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CURRENT_YN = 'Y' AND CONSENT_ITEM_CD = 'BODY_INFORMATION'", String.class, m.id())).isNotNull();
        assertThat(notices(m.id())).hasSize(2);
    }

    @Test
    @DisplayName("야간 광고: 문자·앱 푸시가 모두 꺼지면 같은 저장에서 야간도 철회 (IM-537 A)")
    void nightFollowsSmsAndPush() throws Exception {
        Member m = join();
        assertThat(change(m, "[{\"item\":\"ADVERTISING_SMS\",\"agreed\":true},{\"item\":\"NIGHT_ADVERTISING\",\"agreed\":true}]").getResponse().getStatus()).isEqualTo(200);
        assertThat(current(m.id()).get("NIGHT_ADVERTISING")).isEqualTo("Y");
        // 문자·앱 푸시 둘 다 N인데 야간만 켜려 해도 N
        Member m2 = join();
        assertThat(change(m2, "[{\"item\":\"NIGHT_ADVERTISING\",\"agreed\":true}]").getResponse().getStatus()).isEqualTo(200);
        assertThat(current(m2.id()).get("NIGHT_ADVERTISING")).isEqualTo("N");

        assertThat(change(m, "[{\"item\":\"ADVERTISING_SMS\",\"agreed\":false}]").getResponse().getStatus()).isEqualTo(200);
        assertThat(current(m.id()).get("NIGHT_ADVERTISING")).isEqualTo("N");
        List<Map<String, Object>> n = notices(m.id());
        assertThat((String) JsonPath.read((String) n.get(n.size() - 1).get("TEMPLATE_VARIABLE_JSON"), "$.처리내용")).isEqualTo("철회: 문자, 야간");
    }

    @Test
    @DisplayName("해외 분석 동의는 새로 받지 않는다 (결정 48번 B): 가입 때 보내도 행이 없고 마이페이지에 없으며 켤 수 없다. 이미 동의한 회원은 그대로 보이고 철회할 수 있다")
    void analyticsClosed() throws Exception {
        Member m = join();
        assertThat(current(m.id())).doesNotContainKey("ANALYTICS_OVERSEAS_TRANSFER");
        assertThat(change(m, "[{\"item\":\"ANALYTICS_OVERSEAS_TRANSFER\",\"agreed\":true}]").getResponse().getStatus()).isEqualTo(400);
        assertThat(current(m.id())).doesNotContainKey("ANALYTICS_OVERSEAS_TRANSFER");

        jdbc.update("INSERT INTO MBR_CONSENT (MEMBER_ID, CONSENT_ITEM_CD, CURRENT_YN, AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT, CONSENT_PATH_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'ANALYTICS_OVERSEAS_TRANSFER', 'Y', 'Y', '2026-12-01', '2026-12-01 10:00:00', 'JOIN', 'SYSTEM', 'test')", m.id());
        MvcResult off = change(m, "[{\"item\":\"ADVERTISING_PUSH\",\"agreed\":true}]");
        assertThat(JsonPath.<List<String>>read(off.getResponse().getContentAsString(), "$.items[*].item")).contains("ANALYTICS_OVERSEAS_TRANSFER");
        assertThat(current(m.id()).get("ANALYTICS_OVERSEAS_TRANSFER")).as("다른 항목을 저장해도 그대로").isEqualTo("Y");
        assertThat(change(m, "[{\"item\":\"ANALYTICS_OVERSEAS_TRANSFER\",\"agreed\":false}]").getResponse().getStatus()).isEqualTo(200);
        assertThat(current(m.id()).get("ANALYTICS_OVERSEAS_TRANSFER")).isEqualTo("N");
    }

    @Test
    @DisplayName("거부: 화면에서 본 뒤 바뀌면 409, 바꿀 수 없는 항목·중복 400, 판매 채널 헤더 없으면 400")
    void rejects() throws Exception {
        Member m = join();
        assertThat(change(m, "[{\"item\":\"ADVERTISING_SMS\",\"agreed\":true,\"seenChangedAt\":\"2020-01-01T00:00:00\"}]").getResponse().getStatus()).isEqualTo(409);
        assertThat(change(m, "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":false}]").getResponse().getStatus()).isEqualTo(400);
        assertThat(change(m, "[{\"item\":\"ADVERTISING_SMS\",\"agreed\":true},{\"item\":\"ADVERTISING_SMS\",\"agreed\":false}]").getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/members/me/consents").header("Authorization", "Bearer " + m.access())).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(current(m.id()).get("ADVERTISING_SMS")).isEqualTo("N");
    }

    @Test
    @DisplayName("동시성: 같은 회원이 동시에 두 번 저장하면 회원 행 잠금으로 차례로, 항목마다 현재 행 1개, 통지 2건")
    void concurrentSaves() throws Exception {
        Member m = join();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> fs = new ArrayList<>();
        for (String item : List.of("ADVERTISING_SMS", "ADVERTISING_PUSH")) {
            fs.add(ex.submit(() -> {
                go.await();
                return change(m, "[{\"item\":\"" + item + "\",\"agreed\":true}]").getResponse().getStatus();
            }));
        }
        go.countDown();
        for (Future<Integer> f : fs) assertThat(f.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        ex.shutdown();
        Map<String, String> cur = current(m.id());
        assertThat(cur.get("ADVERTISING_SMS")).isEqualTo("Y");
        assertThat(cur.get("ADVERTISING_PUSH")).isEqualTo("Y");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CURRENT_YN = 'Y'", Integer.class, m.id())).as("12항목을 보내도 해외 분석은 만들지 않는다").isEqualTo(11);
        assertThat(notices(m.id())).hasSize(3);   // 가입 1 + 저장 2
    }

    @Test
    @DisplayName("14일 감시: 10일 지난 통지 일시 빈 광고 행을 찾아 끝나지 않은 통지마다·요청 없는 행 하루 1건 관리자 알림 (BT-69 A)")
    void deadlineMonitor() throws Exception {
        Member a = join();   // 통지 요청은 있고 보내지 않음
        Member b = join();
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID = ? AND NOTIFICATION_TYPE_CD = 'MBR_AD_CONSENT_RESULT'", b.id());   // 요청이 빠진 상태
        jdbc.update("UPDATE MBR_CONSENT SET CONSENT_CHANGED_AT = DATE_SUB(CONSENT_CHANGED_AT, INTERVAL 11 DAY) WHERE MEMBER_ID IN (?, ?)", a.id(), b.id());
        long sendA = (Long) notices(a.id()).get(0).get("NOTIFICATION_SEND_ID");

        monitor.monitor();

        List<String> keys = jdbc.queryForList("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'SYS_NOTIFICATION_FINAL_FAILURE_ALERT'"
                + " AND (SEND_KEY_VAL LIKE ? OR SEND_KEY_VAL LIKE 'SYS_NOTIFICATION_FINAL_FAILURE_ALERT:NOT_REQUESTED:%')", String.class,
                "SYS_NOTIFICATION_FINAL_FAILURE_ALERT:" + sendA + ":%:DEADLINE");
        assertThat(keys).anyMatch(k -> k.startsWith("SYS_NOTIFICATION_FINAL_FAILURE_ALERT:" + sendA + ":") && k.endsWith(":DEADLINE"));
        assertThat(keys).anyMatch(k -> k.startsWith("SYS_NOTIFICATION_FINAL_FAILURE_ALERT:NOT_REQUESTED:"));
        assertThat(jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = ?) ORDER BY BATCH_RUN_ID DESC LIMIT 1",
                String.class, NotificationDeadlineMonitorService.JOB)).isEqualTo("SUCCEEDED");
    }
}
