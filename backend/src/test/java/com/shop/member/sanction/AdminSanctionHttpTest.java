package com.shop.member.sanction;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 제재 API의 권한 (AD-58 고친 A): 고객 응대는 걸고 요청만, 승인은 최고 관리자만, 최고 관리자도 자기 요청은 승인하지 못한다.
 * 관리자 1 최고 관리자, 3 기획(제재 권한 없음), 7 MD·고객 응대.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AdminSanctionHttpTest {

    static final String ADMIN_PW = "Shop!Pass2026";
    static final long MEMBER = 1;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    List<Map<String, Object>> savedAdmins;
    long maxLogId;

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()).contentType(MediaType.APPLICATION_JSON);
        }
    }

    @BeforeEach
    void save() {
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 3, 7)");
        for (long id : List.of(1L, 3L, 7L))
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    passwords.encode(ADMIN_PW), cipher.encrypt(phone(id)), id);
        jdbc.update("UPDATE SYS_VERIFICATION_CODE SET CREATED_AT = CREATED_AT - INTERVAL 2 MINUTE");
        maxLogId = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_ACTION_LOG_ID), 0) FROM SYS_ADMIN_ACTION_LOG", Long.class);
    }

    @AfterEach
    void restore() {
        jdbc.update("UPDATE SYS_VERIFICATION_CODE SET CREATED_AT = CREATED_AT - INTERVAL 2 MINUTE");   // 뒤 시험이 같은 관리자로 바로 로그인할 수 있게
        jdbc.update("DELETE h FROM SYS_STATUS_HIST h JOIN MBR_SANCTION s ON s.SANCTION_ID = h.TARGET_ROW_ID WHERE h.TARGET_TABLE_NM = 'MBR_SANCTION' AND s.MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE FROM MBR_SANCTION WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE' WHERE MEMBER_ID = ?", MEMBER);
        for (Map<String, Object> a : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ? WHERE ADMIN_USER_ID = ?",
                    a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"), a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("ADMIN_USER_ID"));
    }

    @Test
    @DisplayName("고객 응대는 걸고 요청만 하고 승인은 403, 권한이 없으면 조회도 403. 승인은 최고 관리자이고 자기 요청은 승인하지 못한다. 거절과 승인이 작업 로그에 남고 목록에는 이름이 없다")
    void permissions() throws Exception {
        Login root = login("admin.root", 1), cs = login("md.kim", 7), plan = login("plan.lee", 3);
        String memberNo = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, MEMBER);
        String memberNm = jdbc.queryForObject("SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, MEMBER);
        String url = "/api/admin/members/" + memberNo + "/sanctions";
        String suspend = "{\"type\": \"ACCOUNT_SUSPENSION\", \"reasonCd\": \"RETURN_ABUSE\", \"customerNotice\": \"운영 정책 위반\"}";

        mvc.perform(get("/api/admin/sanctions")).andExpect(status().isUnauthorized());
        mvc.perform(plan.with(get("/api/admin/sanctions"))).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(plan.with(post(url)).content(suspend)).andExpect(status().isForbidden());
        mvc.perform(post(url).cookie(cs.session(), cs.csrf()).contentType(MediaType.APPLICATION_JSON).content(suspend)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_SANCTION WHERE MEMBER_ID = ?", Integer.class, MEMBER)).isZero();

        assertThat(SanctionGuard.CONNECTED).containsExactlyInAnyOrder(SanctionRules.Type.values());   // 여섯 제한 모두 막는 서버가 있다
        for (String type : List.of("UNKNOWN", "order"))   // 목록에 없는 제한
            mvc.perform(cs.with(post(url)).content(suspend.replace("ACCOUNT_SUSPENSION", type))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SANCTION_INPUT_INVALID"));
        long id = created(cs, url, suspend);
        String act = "/api/admin/sanctions/" + id;
        for (String path : List.of("/approve", "/reject", "/release-approve", "/release-reject"))
            mvc.perform(cs.with(post(act + path)).content("{\"rowVersion\": 0, \"reason\": \"x\"}")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(root.with(post(act + "/approve")).content("{\"rowVersion\": 0}")).andExpect(status().isOk()).andExpect(jsonPath("$.statusCd").value("ACTIVE"));

        // 푸는 것도 요청과 승인이 나뉜다
        String why = "\"reasonCd\": \"APPEAL_ACCEPTED\", \"reasonDesc\": \"이의를 받아들임\"";
        mvc.perform(cs.with(post(act + "/release")).content("{" + why + ", \"rowVersion\": 1}")).andExpect(status().isConflict());
        mvc.perform(cs.with(post(act + "/release-request")).content("{" + why + ", \"rowVersion\": 1}")).andExpect(status().isOk());
        String list = mvc.perform(root.with(get("/api/admin/sanctions?releaseRequested=true"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(list).contains(memberNo).doesNotContain(memberNm);
        mvc.perform(root.with(post(act + "/release-approve")).content("{\"rowVersion\": 2}")).andExpect(status().isOk()).andExpect(jsonPath("$.statusCd").value("RELEASED"));

        // 최고 관리자가 요청한 것은 그 사람이 승인하지 못한다
        long own = created(root, url, suspend);
        mvc.perform(root.with(post("/api/admin/sanctions/" + own + "/approve")).content("{\"rowVersion\": 0}")).andExpect(jsonPath("$.code").value("SANCTION_SELF_APPROVAL"));
        assertThat(jdbc.queryForObject("SELECT SANCTION_STATUS_CD FROM MBR_SANCTION WHERE SANCTION_ID = ?", String.class, own)).isEqualTo("PENDING");
        assertThat(jdbc.queryForList("SELECT CONCAT(ADMIN_USER_ID, ':', REFERENCE_JSON ->> '$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'MBR_SANCTION'"
                + " ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxLogId)).containsExactly("7:제재 걸기", "1:제재 승인", "7:제재 해제 요청", "1:제재 해제 승인", "1:제재 걸기");
    }

    private long created(Login l, String url, String body) throws Exception {
        MvcResult r = mvc.perform(l.with(post(url)).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.statusCd").value("PENDING")).andReturn();
        return ((Number) JsonPath.read(r.getResponse().getContentAsString(), "$.sanctionId")).longValue();
    }

    private static String phone(long id) { return String.format("0109000%04d", id); }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + ADMIN_PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }
}
