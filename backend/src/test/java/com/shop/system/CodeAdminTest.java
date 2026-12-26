package com.shop.system;

import com.shop.TestcontainersConfiguration;
import com.shop.common.code.CodeCache;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.OrderPolicy;
import com.shop.system.service.CodeAdminService;
import com.shop.system.service.CodeDailyCheckService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 공통코드·정책값 (공통코드 CM-19 A~CM-25 A·CM-56 A, 시스템 SY-78 A, 구현 IM-566 A~IM-573 A).
 * 시드는 V18~V25. 고친 공통코드 행은 끝나면 되돌리고, 더한 값·로그 행은 지운 뒤 캐시를 다시 읽는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@org.springframework.context.annotation.Import(TestcontainersConfiguration.class)
class CodeAdminTest {

    static final long ROOT = 1, ICH = 21;
    static final String PW = "Shop!Pass2026";

    @Autowired JdbcTemplate jdbc;
    @Autowired CodeAdminService codes;
    @Autowired CodeCache cache;
    @Autowired PolicyValues policy;
    @Autowired OrderPolicy orderPolicy;
    @Autowired CodeDailyCheckService dailyCheck;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;

    long maxCode, maxChange, maxAction, maxRun, maxSession, maxVerif, maxSend;
    List<Map<String, Object>> savedCodes, savedGroups, savedAdmins;

    @BeforeEach
    void save() {
        maxCode = max("CODE_ID", "SYS_CODE");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxVerif = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        savedCodes = jdbc.queryForList("SELECT * FROM SYS_CODE");
        savedGroups = jdbc.queryForList("SELECT * FROM SYS_CODE_GROUP");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH, HASH_KEY_VER, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT,"
                + " LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 21)");
        String hash = passwords.encode(PW), ver = hasher.currentVersion();
        for (long id : new long[]{ROOT, ICH})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, HASH_KEY_VER = ?,"
                    + " CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), hasher.hmac(ver, phone(id)), ver, id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxVerif);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_CODE WHERE CODE_ID > ?", maxCode);
        for (Map<String, Object> r : savedCodes) restoreRow("SYS_CODE", "CODE_ID", r);
        for (Map<String, Object> r : savedGroups) restoreRow("SYS_CODE_GROUP", "CODE_GROUP_ID", r);
        for (Map<String, Object> r : savedAdmins) restoreRow("SYS_ADMIN_USER", "ADMIN_USER_ID", r);
        cache.reload();
    }

    // ---------------------------------------------------------------- 정책값 (IM-568 A, IM-570 A, IM-571 B, CM-56 A)

    @Test
    @DisplayName("정책값 수정: 기본 배송비를 4,000원으로 바꾸면 커밋 직후 주문 정책값이 4,000원이고 데이터 변경 로그에 이전·이후 값이 남는다")
    void policyChangeReachesOrderPolicy() {
        assertThat(orderPolicy.baseDeliveryFee()).isEqualTo(3000);
        Map<String, Object> v = code("ORDER_POLICY", "BASE_DELIVERY_FEE");
        codes.updatePolicy(id(v), Map.of("value", "4000", "reason", "시험", "rowVer", v.get("ROW_VER")));
        assertThat(orderPolicy.baseDeliveryFee()).isEqualTo(4000);
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ? ORDER BY DATA_CHANGE_LOG_ID DESC LIMIT 1", maxChange);
        assertThat(log.get("TARGET_TABLE_NM")).isEqualTo("SYS_CODE");
        assertThat(log.get("BEFORE_VALUE_JSON").toString()).contains("3000");
        assertThat(log.get("AFTER_VALUE_JSON").toString()).contains("4000");
        assertThat(log.get("CHANGE_REASON_CN")).isEqualTo("시험");
        assertThat(log.get("LOGGED_AT")).isNotNull();
        assertThat(log.get("CREATED_BY")).isNotNull();
    }

    // 근거 없음: 기존 CM-59 A 표기는 util/policy_range.py:68에 있으나 독립 정책 원문과 개별 구분은 미확인; 1번/31번 판정 전 기대값 유지.
    @Test
    @DisplayName("정책값마다 언제부터 적용되는지가 응답에 있다: DB의 모든 정책값에 구분이 있고, 정책값이 아닌 코드에는 칸이 없다 (CM-59 A)")
    void applyScope() {
        List<String> none = new java.util.ArrayList<>();
        java.util.Set<Object> kinds = new java.util.TreeSet<>();
        for (String g : jdbc.queryForList("SELECT CODE_GROUP_CD FROM SYS_CODE_GROUP WHERE CODE_GROUP_CD LIKE '%\\_POLICY'", String.class))
            for (Object o : (List<?>) codes.group(g).get("values")) {
                Map<?, ?> v = (Map<?, ?>) o;
                if (v.get("applyScopeCd") == null) none.add(g + "." + v.get("codeCd")); else kinds.add(v.get("applyScopeCd"));
            }
        assertThat(none).as("util/policy_range.py SCOPE에 더하고 다시 만든다").isEmpty();
        assertThat(kinds).containsExactly("EXISTING_RECORD", "NEW_TRANSACTION", "NEXT_DECISION");
        assertThat(((Map<?, ?>) ((List<?>) codes.group("POLICY_UNIT").get("values")).getFirst()).containsKey("applyScopeCd")).isFalse();
    }

    @Test
    @DisplayName("승인 기준은 어느 길로도 못 바꾸고(DB의 수정 허용을 Y로 돌려도), 정책값은 까닭이 없거나 501자면 거절하고 아무것도 남기지 않는다 (CM-61 A)")
    void approvalCriterionAndReason() {
        assertLocked("STOCK_POLICY", "STOCKTAKE_APPROVAL_QTY");
        jdbc.update("UPDATE SYS_CODE SET ADMIN_VALUE_EDIT_YN = 'Y' WHERE CODE_GROUP_CD = 'STOCK_POLICY' AND CODE_CD = 'STOCKTAKE_APPROVAL_QTY'");
        try {
            Map<String, Object> a = code("STOCK_POLICY", "STOCKTAKE_APPROVAL_QTY");
            assertError(() -> codes.updatePolicy(id(a), Map.of("value", "1000", "reason", "시험", "rowVer", a.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
            assertError(() -> codes.updateValue(id(a), Map.of("attr1Val", "1000", "rowVer", a.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
            Map<String, Object> d = code("PRODUCT_POLICY", "MAX_DISCOUNT_RATE_DEFAULT");
            assertError(() -> codes.updatePolicy(id(d), Map.of("value", "90", "reason", "시험", "rowVer", d.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
        } finally {
            jdbc.update("UPDATE SYS_CODE SET ADMIN_VALUE_EDIT_YN = 'N' WHERE CODE_GROUP_CD = 'STOCK_POLICY' AND CODE_CD = 'STOCKTAKE_APPROVAL_QTY'");
        }
        Map<String, Object> f = code("ORDER_POLICY", "BASE_DELIVERY_FEE");
        assertError(() -> codes.updatePolicy(id(f), Map.of("value", "4000", "rowVer", f.get("ROW_VER"))), ErrorCode.CODE_INPUT_INVALID);
        assertError(() -> codes.updatePolicy(id(f), Map.of("value", "4000", "reason", "  ", "rowVer", f.get("ROW_VER"))), ErrorCode.CODE_INPUT_INVALID);
        assertError(() -> codes.updatePolicy(id(f), Map.of("value", "4000", "reason", "가".repeat(501), "rowVer", f.get("ROW_VER"))), ErrorCode.CODE_INPUT_INVALID);
        assertThat(code("ORDER_POLICY", "BASE_DELIVERY_FEE")).isEqualTo(f);
        assertThat(max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG")).isEqualTo(maxChange);
    }

    @Test
    @DisplayName("정책값 거부: 범위 밖(결제 기한 0분)·형식(abc)은 400, 삭제에 쓰는 보관 기간은 409, 일반 값 수정으로 정책값을 바꾸면 409")
    void policyValidation() {
        Map<String, Object> due = code("ORDER_POLICY", "PAYMENT_DUE_DEFAULT");
        assertError(() -> codes.updatePolicy(id(due), Map.of("value", "0", "reason", "시험", "rowVer", due.get("ROW_VER"))), ErrorCode.POLICY_VALUE_INVALID);
        assertError(() -> codes.updatePolicy(id(due), Map.of("value", "abc", "reason", "시험", "rowVer", due.get("ROW_VER"))), ErrorCode.POLICY_VALUE_INVALID);
        Map<String, Object> keep = code("ORDER_POLICY", "EXPIRED_ORDER_RETENTION_PERIOD");
        assertThat(keep.get("ADMIN_VALUE_EDIT_YN")).isEqualTo("N");
        assertError(() -> codes.updatePolicy(id(keep), Map.of("value", "60", "reason", "시험", "rowVer", keep.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
        assertError(() -> codes.updateValue(id(due), Map.of("attr1Val", "60", "rowVer", due.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
        assertThat(orderPolicy.paymentDueDefault()).hasMinutes(30);
    }

    @Test
    @DisplayName("아직 읽는 곳이 없는 정책값 6개는 화면에서 바꿀 수 없다 (IM-965)")
    void unusedPolicyLocked() {
        assertLocked("PAYMENT_POLICY", "CASH_RECEIPT_WAIT_DAYS");
        assertLocked("STOCK_POLICY", "RESTOCK_NOTIFY_MIN_QTY", "DAILY_CLOSING_TIME", "RESTOCK_DEMAND_COUNT", "INBOUND_WAIT_DUE_DAYS");
        assertLocked("PRODUCT_POLICY", "NOTICE_REGULATION_REVISION_DT");
    }

    @Test
    @DisplayName("1차에 쓰지 않는 정책값 9개도 화면에서 바꿀 수 없다: 허용 범위 안의 다른 값이어도 409 (IM-992)")
    void laterPhasePolicyLocked() {
        assertLocked("ORDER_POLICY", "PAYMENT_DUE_ONE_CLICK", "PAYMENT_DUE_VIRTUAL_ACCOUNT", "PAYMENT_DUE_ACCOUNT_TRANSFER", "PAYMENT_DUE_MOBILE_PHONE");
        assertLocked("PAYMENT_POLICY", "PAYMENT_RESTRICTION_PERIOD", "ESCROW_REGISTRATION_RETRY_MAX", "ESCROW_REGISTRATION_RETRY_INTERVAL");
        assertLocked("STOCK_POLICY", "REORDER_LEAD_DAYS_SALE", "INSPECTION_BACKLOG_DAYS");
    }

    /** 정책값 수정과 일반 값 수정(값·사용 여부) 모두 409이고, 행과 데이터 변경 로그가 그대로다. 보내는 값은 허용 범위 안의 다른 값 */
    private void assertLocked(String group, String... keys) {
        for (String k : keys) {
            Map<String, Object> v = code(group, k);
            assertThat(v.get("ADMIN_VALUE_EDIT_YN")).as(k).isEqualTo("N");
            Object now = v.get("ATTR1_VAL"), min = v.get("ATTR4_VAL"), max = v.get("ATTR5_VAL");
            String other = min != null && !min.equals(now) ? min.toString() : max != null ? max.toString() : String.valueOf(now);
            assertError(() -> codes.updatePolicy(id(v), Map.of("value", other, "reason", "시험", "rowVer", v.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
            assertError(() -> codes.updateValue(id(v), Map.of("attr1Val", other, "rowVer", v.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
            assertError(() -> codes.updateValue(id(v), Map.of("useYn", "N", "rowVer", v.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
            assertThat(code(group, k)).as(k).isEqualTo(v);
        }
        assertThat(max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG")).isEqualTo(maxChange);
    }

    @Test
    @DisplayName("SQL로 틀린 값을 넣으면 캐시는 마지막 정상 값을 쓰고, 매일 검증이 정책값·사용 컬럼·CHECK 목록·저장 값을 대조한다")
    void dailyCheckAndLastGoodValue() {
        for (String r : CodeDailyCheckService.RULES) assertThat(dailyCheck.count(r)).as(r + " " + dailyCheck.sample(r, 5)).isZero();
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'abc' WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'FREE_DELIVERY_THRESHOLD'");
        cache.reload();
        assertThat(orderPolicy.freeShippingThreshold()).isEqualTo(50000L);   // 마지막 정상 값 (IM-569 A)
        assertThat(dailyCheck.sample(CodeDailyCheckService.POLICY_VALUE_INVALID, 5)).anyMatch(s -> s.startsWith("ORDER_POLICY.FREE_DELIVERY_THRESHOLD"));
        jdbc.update("UPDATE SYS_CODE SET USE_YN = USE_YN WHERE 1 = 0");
        dailyCheck.dailyCheck();
        assertThat(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID DESC LIMIT 1", String.class, maxRun))
                .contains("POLICY_VALUE_INVALID");
    }

    @Test
    @DisplayName("CHECK 대조 (STB-87): CHECK 칸의 값 목록을 하나도 빠짐없이 읽고, 한쪽에만 있는 값을 양쪽 방향 모두 찾는다")
    void checkListsAreRead() {
        List<Map<String, Object>> cols = jdbc.queryForList("SELECT u.TABLE_NM, u.COLUMN_NM FROM SYS_CODE_GROUP_COLUMN u WHERE u.CHECK_CONSTRAINT_YN = 'Y'");
        Map<String, java.util.Set<String>> lists = dailyCheck.checkLists();
        assertThat(cols).hasSizeGreaterThan(500).allSatisfy(c -> assertThat(lists.get(c.get("TABLE_NM") + "." + c.get("COLUMN_NM"))).as(c.toString()).isNotEmpty());
        assertThat(lists.get("MBR_MEMBER.MEMBER_STATUS_CD")).contains("ACTIVE", "WITHDRAWN").allMatch(v -> v.matches("[A-Z0-9_]+"));

        jdbc.update("UPDATE SYS_CODE SET CODE_CD = 'ACTIVE_X' WHERE CODE_GROUP_CD = 'MEMBER_STATUS' AND CODE_CD = 'ACTIVE'");
        assertThat(dailyCheck.sample(CodeDailyCheckService.CHECK_VALUE_NOT_IN_CODE, 20))
                .contains("MBR_MEMBER.MEMBER_STATUS_CD=ACTIVE", "MEMBER_STATUS.ACTIVE_X: 받는 CHECK가 없음");
        jdbc.update("UPDATE SYS_CODE SET CODE_CD = 'ACTIVE' WHERE CODE_GROUP_CD = 'MEMBER_STATUS' AND CODE_CD = 'ACTIVE_X'");
        assertThat(dailyCheck.count(CodeDailyCheckService.CHECK_VALUE_NOT_IN_CODE)).isZero();

        // CHECK 없는 칸을 CHECK가 있다고 적으면 조용히 통과하지 않는다
        long id = jdbc.queryForObject("SELECT MIN(CODE_GROUP_COLUMN_ID) FROM SYS_CODE_GROUP_COLUMN WHERE CHECK_CONSTRAINT_YN = 'N' AND TABLE_NM = 'MBR_MEMBER'"
                + " AND COLUMN_NM = 'WITHDRAWAL_REASON_CD'", Long.class);
        try {
            jdbc.update("UPDATE SYS_CODE_GROUP_COLUMN SET CHECK_CONSTRAINT_YN = 'Y' WHERE CODE_GROUP_COLUMN_ID = ?", id);
            assertThat(dailyCheck.count(CodeDailyCheckService.CHECK_VALUE_NOT_IN_CODE)).isPositive();
        } finally {
            jdbc.update("UPDATE SYS_CODE_GROUP_COLUMN SET CHECK_CONSTRAINT_YN = 'N' WHERE CODE_GROUP_COLUMN_ID = ?", id);
        }
    }

    @Test
    @DisplayName("매일 검증: DB에 없는 칸을 가리키는 사용 컬럼 행과, CHECK 없는 칸에 든 모르는 코드 값을 찾는다")
    void columnAndUnknownValue() {
        Long id = jdbc.queryForObject("SELECT CODE_GROUP_COLUMN_ID FROM SYS_CODE_GROUP_COLUMN WHERE TABLE_NM = 'MBR_MEMBER' AND COLUMN_NM = 'PII_RETENTION_REASON_CD'", Long.class);
        long missing = dailyCheck.count(CodeDailyCheckService.USAGE_COLUMN_MISSING), unknown = dailyCheck.count(CodeDailyCheckService.UNKNOWN_CODE_VALUE);
        Map<String, Object> old = jdbc.queryForMap("SELECT MEMBER_ID, PII_RETENTION_REASON_CD FROM MBR_MEMBER ORDER BY MEMBER_ID LIMIT 1");
        try {
            jdbc.update("UPDATE SYS_CODE_GROUP_COLUMN SET COLUMN_NM = 'NO_SUCH_CD' WHERE CODE_GROUP_COLUMN_ID = ?", id);
            assertThat(dailyCheck.count(CodeDailyCheckService.USAGE_COLUMN_MISSING)).isEqualTo(missing + 1);
            assertThat(dailyCheck.sample(CodeDailyCheckService.USAGE_COLUMN_MISSING, 20)).contains("MBR_MEMBER.NO_SUCH_CD");
            jdbc.update("UPDATE SYS_CODE_GROUP_COLUMN SET COLUMN_NM = 'PII_RETENTION_REASON_CD' WHERE CODE_GROUP_COLUMN_ID = ?", id);

            jdbc.update("UPDATE MBR_MEMBER SET PII_RETENTION_REASON_CD = 'NO_SUCH_REASON' WHERE MEMBER_ID = ?", old.get("MEMBER_ID"));
            assertThat(dailyCheck.count(CodeDailyCheckService.UNKNOWN_CODE_VALUE)).isEqualTo(unknown + 1);
            assertThat(dailyCheck.sample(CodeDailyCheckService.UNKNOWN_CODE_VALUE, 20)).contains("MBR_MEMBER.PII_RETENTION_REASON_CD=NO_SUCH_REASON");
        } finally {
            jdbc.update("UPDATE SYS_CODE_GROUP_COLUMN SET COLUMN_NM = 'PII_RETENTION_REASON_CD' WHERE CODE_GROUP_COLUMN_ID = ?", id);
            jdbc.update("UPDATE MBR_MEMBER SET PII_RETENTION_REASON_CD = ? WHERE MEMBER_ID = ?", old.get("PII_RETENTION_REASON_CD"), old.get("MEMBER_ID"));
        }
    }

    @Test
    @DisplayName("그룹 설명은 1,000자까지 저장되고 1,001자는 거절된다")
    void groupDescLength() {
        Map<String, Object> g = jdbc.queryForMap("SELECT ROW_VER FROM SYS_CODE_GROUP WHERE CODE_GROUP_CD = 'MEMBER_STATUS'");
        assertError(() -> codes.updateGroup("MEMBER_STATUS", Map.of("codeGroupDesc", "가".repeat(1001), "rowVer", g.get("ROW_VER"))), ErrorCode.CODE_INPUT_INVALID);
        assertThat(codes.updateGroup("MEMBER_STATUS", Map.of("codeGroupDesc", "가".repeat(1000), "rowVer", g.get("ROW_VER")))).containsExactly("CODE_GROUP_DESC");
    }

    // ---------------------------------------------------------------- 그룹·값 (CM-19 A, SY-78 A)

    @Test
    @DisplayName("값: CHECK 그룹에는 값을 더할 수 없고, CHECK 없는 그룹에 더한 값은 고를 수 있으며, 이름·사용 여부 변경은 데이터 변경 로그에 남는다")
    void groupsAndValues() {
        assertError(() -> codes.addValue("MEMBER_STATUS", Map.of("codeCd", "NEW_ONE", "codeNm", "새 상태", "codeEnglishNm", "New")), ErrorCode.CODE_LOCKED);
        String g = jdbc.queryForObject("SELECT g.CODE_GROUP_CD FROM SYS_CODE_GROUP g WHERE g.CODE_GROUP_CD NOT LIKE '%\\_POLICY' AND g.ATTR1_NM IS NULL"
                + " AND NOT EXISTS (SELECT 1 FROM SYS_CODE_GROUP_COLUMN u WHERE u.CODE_GROUP_ID = g.CODE_GROUP_ID AND u.CHECK_CONSTRAINT_YN = 'Y')"
                + " ORDER BY g.CODE_GROUP_ID LIMIT 1", String.class);
        assertError(() -> codes.addValue(g, Map.of("codeCd", "bad-code", "codeNm", "틀림", "codeEnglishNm", "Bad")), ErrorCode.CODE_INPUT_INVALID);
        long id = codes.addValue(g, Map.of("codeCd", "TEST_ADDED", "codeNm", "시험 값", "codeEnglishNm", "Test Value"));
        assertThat(cache.selectable(g, "TEST_ADDED")).isTrue();
        int ver = jdbc.queryForObject("SELECT ROW_VER FROM SYS_CODE WHERE CODE_ID = ?", Integer.class, id);
        assertThat(codes.updateValue(id, Map.of("codeNm", "시험 값 2", "useYn", "N", "rowVer", ver))).containsExactly("CODE_NM", "USE_YN");
        assertThat(cache.selectable(g, "TEST_ADDED")).isFalse();
        assertError(() -> codes.updateValue(id, Map.of("codeNm", "늦은 저장", "rowVer", ver)), ErrorCode.ROW_VERSION_CONFLICT);
        Map<String, Object> grp = jdbc.queryForMap("SELECT CODE_GROUP_ID, ROW_VER FROM SYS_CODE_GROUP WHERE CODE_GROUP_CD = 'MEMBER_STATUS'");
        assertError(() -> codes.updateGroup("MEMBER_STATUS", Map.of("useYn", "N", "rowVer", grp.get("ROW_VER"))), ErrorCode.CODE_LOCKED);
        assertThat(codes.updateGroup("MEMBER_STATUS", Map.of("codeGroupDesc", "회원 계정 상태 (시험)", "rowVer", grp.get("ROW_VER")))).containsExactly("CODE_GROUP_DESC");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ? AND TARGET_TABLE_NM = 'SYS_CODE_GROUP'", Integer.class, maxChange))
                .isEqualTo(1);
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 같은 행 버전으로 두 관리자가 같은 정책값을 저장하면 하나만 되고 하나는 409")
    void concurrentPolicyEdit() throws Exception {
        Map<String, Object> v = code("ORDER_POLICY", "RETURN_DELIVERY_FEE");
        List<String> out = race(() -> codes.updatePolicy(id(v), Map.of("value", "3500", "reason", "시험", "rowVer", v.get("ROW_VER"))),
                () -> codes.updatePolicy(id(v), Map.of("value", "4500", "reason", "시험", "rowVer", v.get("ROW_VER"))));
        assertThat(out).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        assertThat(orderPolicy.returnDeliveryFee()).isIn(3500L, 4500L);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 최고 관리자가 그룹 목록·상세를 보고 정책값을 고치면 작업 로그 UPDATE, 범위 밖은 400, 물류 관리자는 403")
    void http() throws Exception {
        Login root = login("admin.root", ROOT);
        mvc.perform(root.with(get("/api/admin/codes/groups").param("keyword", "POLICY"))).andExpect(status().isOk());
        MvcResult r = mvc.perform(root.with(get("/api/admin/codes/groups/STOCK_POLICY"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.policyGroupYn").value("Y")).andReturn();
        Map<String, Object> v = code("STOCK_POLICY", "LOW_REMAINING_DISPLAY_QTY");
        mvc.perform(root.with(put("/api/admin/codes/policies/" + id(v))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\": \"7\", \"reason\": \"화면 시험\", \"rowVer\": " + v.get("ROW_VER") + "}")).andExpect(status().isOk());
        assertThat(policy.number(PolicyKey.STOCK_LOW_REMAINING_DISPLAY_QTY)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT ACTION_TYPE_CD FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND SCREEN_FUNCTION_CD = 'SYS_CODE'"
                + " ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1", String.class, maxAction)).isEqualTo("UPDATE");
        Map<String, Object> v2 = code("STOCK_POLICY", "LOW_REMAINING_DISPLAY_QTY");
        mvc.perform(root.with(put("/api/admin/codes/policies/" + id(v2))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\": \"21\", \"reason\": \"화면 시험\", \"rowVer\": " + v2.get("ROW_VER") + "}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("POLICY_VALUE_INVALID")).andExpect(jsonPath("$.max").value("20"));
        assertThat(r.getResponse().getContentAsString()).contains("TRANSFER_ARRIVAL_DUE_HOURS");
        Login ich = login("wh.ich", ICH);
        mvc.perform(ich.with(get("/api/admin/codes/groups"))).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- 도우미

    private Map<String, Object> code(String group, String cd) {
        return jdbc.queryForMap("SELECT * FROM SYS_CODE WHERE CODE_GROUP_CD = ? AND CODE_CD = ?", group, cd);
    }

    private static long id(Map<String, Object> r) {
        return ((Number) r.get("CODE_ID")).longValue();
    }

    private long max(String col, String table) {
        Long v = jdbc.queryForObject("SELECT MAX(" + col + ") FROM " + table, Long.class);
        return v == null ? 0 : v;
    }

    private void restoreRow(String table, String key, Map<String, Object> r) {
        List<String> cols = r.keySet().stream().filter(c -> !c.equals(key)).toList();
        List<Object> args = new ArrayList<>(cols.stream().map(r::get).toList());
        args.add(r.get(key));
        jdbc.update("UPDATE " + table + " SET " + String.join(", ", cols.stream().map(c -> c + " = ?").toList()) + " WHERE " + key + " = ?", args.toArray());
    }

    private static List<String> race(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> fs = new ArrayList<>();
        for (Callable<?> c : List.of(a, b))
            fs.add(ex.submit(() -> {
                go.await();
                try {
                    c.call();
                    return "OK";
                } catch (BusinessException e) {
                    return e.code().name();
                } catch (com.shop.common.persistence.RowVersionConflictException e) {
                    return "ROW_VERSION_CONFLICT";   // 잠금 뒤 행 버전 조건 UPDATE가 0행 (응답은 같은 409)
                }
            }));
        go.countDown();
        List<String> out = new ArrayList<>();
        for (Future<String> f : fs) out.add(f.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        return out;
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private static void assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
            fail("오류가 나야 합니다: " + code);
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(code);
        }
    }
}
