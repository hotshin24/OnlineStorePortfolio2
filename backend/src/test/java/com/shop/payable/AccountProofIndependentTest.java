package com.shop.payable;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번의 독립 시험 (WC-457 A, 결함 D23-58). 칸을 골라 바꾸지 않고 표의 모든 칸을 하나씩 바꿔 보고, 서버가 쓰는 DB 계정과 소유 계정으로 나눠 위조해 본다 */
class AccountProofIndependentTest extends PayableTestSupport {

    static final String A = "00000000101234", B = "00000000202345", LOG = "SYS_ADMIN_ACTION_LOG", ACC = "SCM_SUPPLIER_BANK_ACCOUNT", PAY = "SCM_SUPPLIER_PAYMENT";
    static final Set<String> SYSTEM = Set.of("CREATED_BY_TYPE_CD", "CREATED_BY", "CREATED_AT", "UPDATED_BY_TYPE_CD", "UPDATED_BY", "UPDATED_AT", "ROW_VER");

    @Autowired MySQLContainer mysql;

    @Override
    boolean tampers() { return true; }

    @Test
    @DisplayName("승인된 계좌의 모든 칸을 하나씩 바꾼다: 돈이 가는 곳과 사람이 보는 번호를 정하는 칸은 하나도 빠짐없이 찾는다")
    void everyAccountColumn() {
        long sp = supplier("SME"), a = theirs(sp);
        long other = supplier("SME");
        Map<String, Object> to = Map.of("SUPPLIER_VENDOR_ID", other, "BANK_CD", "088", "CURRENCY_CD", "USD", "ACCOUNT_NUMBER_ENC", cipher.encrypt(sp + ":1:1|" + B), "ACCOUNT_NUMBER_HASH", hasher.hmac(hasher.currentVersion(), B),
                "MASKED_ACCOUNT_NO", "**********2345", "SUPPLIER_BANK_ACCOUNT_STATUS_CD", "SUSPENDED", "APPROVED_AT", NOW.plusSeconds(1));
        Set<String> missed = sweep(ACC, "SUPPLIER_BANK_ACCOUNT_ID", a, to, () -> daily.sample("ACCOUNT_PROOF", 1000).contains(ACC + ":" + a));
        // 돈이 가는 곳과 무관한 기록 칸만 남을 수 있다
        missed.removeAll(Set.of("SUPPLIER_BANK_ACCOUNT_STATUS_CD", "ACCOUNT_HOLDER_DIFFERENCE_REASON_CN", "APPLY_START_AT", "APPLY_END_AT", "CHANGE_REQUESTED_AT", "CHANGE_REASON_CN", "REGISTERED_BY_ADMIN_USER_ID", "VERIFICATION_METHOD_CD",
                "VERIFICATION_CONTACT_SOURCE_CD", "VERIFICATION_CONTACT_CONFIRMED_AT", "MASKED_VERIFICATION_CONTACT_NO", "VERIFIED_AT", "VERIFICATION_RESULT_CN", "STATUS_CHANGE_REASON_CN", "PII_RETENTION_REASON_CD", "PII_RETENTION_BASE_DT", "PII_RETENTION_END_DT", "PII_PURGED_AT"));
        assertThat(missed).as("바뀌어도 모르는 칸").isEmpty();
    }

    @Test
    @DisplayName("승인된 지급과 송금 중인 지급의 모든 칸을 하나씩 바꾼다: 받는 곳, 금액, 사람, 이체 번호는 빠짐없이 찾는다")
    void everyPaymentColumn() {
        long sp = supplier("SME");
        long second = account(sp, null, "KRW", B), other = supplier("SME");
        String p = ready(sp);
        confirm(p, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), theirs(sp)); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        Map<String, Object> to = Map.of("SUPPLIER_VENDOR_ID", other, "SUPPLIER_BANK_ACCOUNT_ID", second, "SUPPLIER_PAYMENT_NO", "SP2612-9998", "CURRENCY_CD", "USD", "TRANSFER_REFERENCE_NO", p + "-7", "SUPPLIER_PAYMENT_STATUS_CD", "REQUESTED");
        Set<String> money = Set.of("SUPPLIER_VENDOR_ID", "SUPPLIER_BANK_ACCOUNT_ID", "SUPPLIER_PAYMENT_NO", "SUPPLIER_PAYMENT_STATUS_CD", "CURRENCY_CD", "PAYMENT_FOREIGN_AMT", "PAYMENT_KRW_AMT", "REQUESTED_BY_ADMIN_USER_ID", "REQUESTED_AT", "APPROVED_BY_ADMIN_USER_ID", "APPROVED_AT", "TRANSFER_REFERENCE_NO");
        long id = pid(p);   // 지급 번호를 바꾸는 동안에도 찾게
        for (String st : List.of("APPROVED", "SENDING")) {
            if ("SENDING".equals(st)) as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
            Set<String> missed = sweep(PAY, "SUPPLIER_PAYMENT_ID", id, to, () -> daily.sample("PAYMENT_PROOF", 1000).contains(PAY + ":" + id));
            missed.retainAll(money);
            assertThat(missed).as(st + "에서 바뀌어도 모르는 칸").isEmpty();
        }
    }

    @Test
    @DisplayName("DB 규칙에 맞게 여러 칸을 함께 바꾼다: 금액 전부를 열 배로, 받는 협력사와 계좌를 함께. 송금 전이면 막고, 송금 중이면 매일 확인이 찾는다")
    void consistentForgery() {
        long sp = supplier("SME"), other = supplier("SME"), mine = theirs(sp), yours = theirs(other);
        String p = approved(sp);
        long id = pid(p);
        Map<String, Object> was = jdbc.queryForMap("SELECT LEDGER_TOTAL_KRW_AMT, SUPPLY_AMT, VAT_AMT, PAYMENT_FOREIGN_AMT, PAYMENT_KRW_AMT, SUPPLIER_VENDOR_ID, SUPPLIER_BANK_ACCOUNT_ID FROM " + PAY + " WHERE SUPPLIER_PAYMENT_ID = ?", id);
        assertThat(((Number) was.get("SUPPLIER_BANK_ACCOUNT_ID")).longValue()).isEqualTo(mine);
        Map<String, String> forge = Map.of(
                "금액 열 배", "LEDGER_TOTAL_KRW_AMT = LEDGER_TOTAL_KRW_AMT * 10, SUPPLY_AMT = SUPPLY_AMT * 10, VAT_AMT = VAT_AMT * 10, PAYMENT_FOREIGN_AMT = PAYMENT_FOREIGN_AMT * 10, PAYMENT_KRW_AMT = PAYMENT_KRW_AMT * 10",
                "협력사와 계좌", "SUPPLIER_VENDOR_ID = " + other + ", SUPPLIER_BANK_ACCOUNT_ID = " + yours);
        String back = "UPDATE " + PAY + " SET " + String.join(" = ?, ", was.keySet()) + " = ? WHERE SUPPLIER_PAYMENT_ID = " + id;
        for (String st : List.of("APPROVED", "SENDING")) {
            if ("SENDING".equals(st)) as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
            assertThat(daily.sample("PAYMENT_PROOF", 1000)).as(st + " 바꾸기 전").doesNotContain(PAY + ":" + id);
            forge.forEach((what, set) -> {
                assertThat(jdbc.update("UPDATE " + PAY + " SET " + set + " WHERE SUPPLIER_PAYMENT_ID = ?", id)).isEqualTo(1);
                assertThat(daily.sample("PAYMENT_PROOF", 1000)).as(st + " " + what).contains(PAY + ":" + id);
                if ("APPROVED".equals(st)) blocked(p, what);
                jdbc.update(back, was.values().toArray());
            });
        }
    }

    @Test
    @DisplayName("화면에 보이는 끝 네 자리만 바꾼다: 사람은 이 값을 보고 은행에서 계좌를 고르므로 송금을 시작하지 못해야 한다")
    void maskedNumberOnly() {
        long sp = supplier("SME"), a = theirs(sp);
        String p = approved(sp);
        jdbc.update("UPDATE " + ACC + " SET MASKED_ACCOUNT_NO = '**********2345' WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", a);
        System.out.println("[23] 가린 번호만 바꿈: 화면 " + detail(p, BOSS).get("maskedAccountNo") + ", accountProofFailed=" + detail(p, BOSS).get("accountProofFailed"));
        blocked(p, "가린 번호");
    }

    @Test
    @DisplayName("서버의 DB 계정만 가진 사람: 계좌와 지급은 바꿀 수 있지만 승인 기록은 고치거나 지우지 못하고, 지어낸 기록을 더해도 송금은 막힌 채다")
    void serverAccount() {
        String user = "app_proof_23", pw = "App-proof-23!";
        JdbcTemplate root = new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(), "root", mysql.getPassword()));
        root.execute("CREATE USER '" + user + "'@'%' IDENTIFIED BY '" + pw + "'");
        try {
            Flyway.configure().dataSource(mysql.getJdbcUrl(), "root", mysql.getPassword()).locations("classpath:db/migration", "classpath:db/callback").placeholders(Map.of("appUser", user)).load().migrate();
            JdbcTemplate app = new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(), user, pw));
            long sp = supplier("SME"), a = theirs(sp);
            String p = approved(sp), sent = approved(supplier("SME"));
            as(BOSS, () -> { payments.startTransfer(BOSS, sent, ver(sent)); return null; });
            long ap = log(ACC, a, "ACCOUNT_APPROVED"), started = log(PAY, pid(sent), "PAYMENT_STARTED");

            // 1. 번호를 바꾸고 승인 기록도 맞추려 한다
            app.update("UPDATE " + ACC + " SET ACCOUNT_NUMBER_ENC = ?, ACCOUNT_NUMBER_HASH = ?, MASKED_ACCOUNT_NO = '**********2345' WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", cipher.encrypt(sp + ":1:1|" + B), hasher.hmac(hasher.currentVersion(), B), a);
            denied(app, "UPDATE " + LOG + " SET REFERENCE_JSON = JSON_SET(REFERENCE_JSON, '$.proof.mac', REPEAT('0', 64)) WHERE ADMIN_ACTION_LOG_ID = " + ap);
            denied(app, "DELETE FROM " + LOG + " WHERE ADMIN_ACTION_LOG_ID = " + ap);
            blocked(p, "서버 계정이 번호를 바꿈");
            for (String mac : List.of("REPEAT('0', 64)", "JSON_VALUE(REFERENCE_JSON, '$.proof.mac')", "NULL")) {
                app.update("INSERT INTO " + LOG + " (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " SELECT LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, REQUEST_IP, RESULT_CD, JSON_SET(REFERENCE_JSON, '$.proof.seq', 2, '$.proof.prev', JSON_VALUE(REFERENCE_JSON, '$.proof.mac'), '$.proof.mac', " + mac + "), CREATED_BY_TYPE_CD, CREATED_BY FROM " + LOG + " WHERE ADMIN_ACTION_LOG_ID = ?", ap);
                blocked(p, "지어낸 승인 기록 " + mac);
            }

            // 2. 이미 보낸 지급을 다시 승인 상태로 돌려 두 번 보내려 한다. 송금 시작 기록은 지우지 못한다
            app.update("UPDATE " + PAY + " SET SUPPLIER_PAYMENT_STATUS_CD = 'APPROVED', TRANSFER_REFERENCE_NO = NULL WHERE SUPPLIER_PAYMENT_NO = ?", sent);
            denied(app, "DELETE FROM " + LOG + " WHERE ADMIN_ACTION_LOG_ID = " + started);
            blocked(sent, "보낸 지급을 되돌림");
            assertThat(daily.sample("PAYMENT_PROOF", 1000)).contains(PAY + ":" + pid(sent));
        } finally {
            root.execute("DROP USER '" + user + "'@'%'");
        }
    }

    @Test
    @DisplayName("승인받지 않은 계좌를 DB에서 승인된 것으로 만들어도 지급을 요청하지 못한다")
    void neverApproved() {
        long sp = supplier("SME");
        long a = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, null, "KRW", B)));
        as(BUYER, () -> accounts.verify(BUYER, a, aver(a), heard(B), null));
        jdbc.update("UPDATE " + ACC + " SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED', APPROVED_BY_ADMIN_USER_ID = 1, APPROVED_AT = ?, APPLY_START_AT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW, NOW, a);
        String p = ready(sp);
        confirm(p, 3_800_000);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), a); return null; }, ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);
        assertThat(state(p)).isEqualTo("SUPPLIER_CONFIRMED");
        assertThat(daily.sample("ACCOUNT_PROOF", 1000)).contains(ACC + ":" + a);
    }

    @Test
    @DisplayName("소유 계정이 새 버전의 승인 칸을 비우고 옛 버전을 되살리며 옛 버전의 종료 기록까지 지워도, 새 버전의 승인 기록이 남아 막힌다")
    void newVersionHidden() {
        long sp = supplier("SME"), v1 = theirs(sp);
        jdbc.update("UPDATE " + ACC + " SET APPLY_START_AT = ? WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", NOW.minusDays(3), v1);   // 시계가 멈춰 있어 같은 시각에 시작하고 끝날 수 없다
        long v2 = account(sp, 1, "KRW", B);
        jdbc.update("UPDATE " + ACC + " SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'VERIFIED', APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, APPLY_START_AT = NULL WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", v2);
        jdbc.update("UPDATE " + ACC + " SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED', APPLY_END_AT = NULL, PII_RETENTION_END_DT = NULL WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", v1);
        jdbc.update("DELETE FROM " + LOG + " WHERE ADMIN_ACTION_LOG_ID = ?", log(ACC, v1, "ACCOUNT_ENDED"));
        String p = ready(sp);
        confirm(p, 3_800_000);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), v1); return null; }, ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);
        assertThat(daily.sample("ACCOUNT_PROOF", 1000)).contains(ACC + ":" + v1);
    }

    @Test
    @DisplayName("송금이 실패해 다시 보내거나, 나간 뒤 은행이 돌려보내 다시 보내는 정상 흐름은 거짓으로 걸리지 않고, 기록의 차례도 27번의 규칙과 맞는다. 응답과 기록에 계좌번호가 없다")
    void resend() {
        long sp = supplier("SME");
        String p = approved(sp);
        for (int i = 0; i < 3; i++) {
            as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
            assertThat(daily.sample("PAYMENT_PROOF", 1000)).doesNotContain(PAY + ":" + pid(p));
            if (i == 1) as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; });
            if (i == 2) break;
            as(BOSS, () -> { payments.fail(BOSS, p, ver(p), "은행이 돌려보냄", true); return null; });
            as(CLERK, () -> { payments.retryFromConfirmed(p, ver(p)); return null; });
            as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
            as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        }
        List<String> kinds = jdbc.queryForList("SELECT JSON_VALUE(REFERENCE_JSON, '$.proof.kind') FROM " + LOG + " WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? AND RESULT_CD = 'SUCCESS' AND JSON_CONTAINS_PATH(REFERENCE_JSON, 'one', '$.proof') ORDER BY ADMIN_ACTION_LOG_ID", String.class, PAY, pid(p));
        List<String> once = List.of("PAYMENT_REQUESTED", "PAYMENT_APPROVED", "PAYMENT_STARTED"), want = new ArrayList<>(once);
        for (int i = 0; i < 2; i++) { want.add("PAYMENT_CLEARED"); want.addAll(once); }
        assertThat(kinds).isEqualTo(want);
        String all = json.writeValueAsString(detail(p, BOSS)) + json.writeValueAsString(as(BOSS, () -> accounts.detail(theirs(sp))))
                + jdbc.queryForList("SELECT CAST(REFERENCE_JSON AS CHAR) FROM " + LOG + " WHERE TARGET_ROW_ID IN (?, ?) AND TARGET_TABLE_NM IN (?, ?)", String.class, pid(p), theirs(sp), PAY, ACC);
        assertThat(all).doesNotContain(A).doesNotContain(A.replaceFirst("^0+", ""));
        assertThat(json.writeValueAsString(detail(p, BOSS))).doesNotContain("mac", "keyVer");
    }

    @Test
    @DisplayName("같은 협력사의 다른 지급에서 맞는 승인 기록을 통째로 옮겨 와도 막힌다")
    void recordsOfAnotherPayment() {
        long sp = supplier("SME");
        String good = approved(sp), no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 100);
        String p = as(CLERK, () -> payments.create(form(sp, 3_800_000, jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL", Long.class, sp))));
        confirm(p, 3_800_000);
        jdbc.update("UPDATE " + PAY + " p JOIN " + PAY + " g ON g.SUPPLIER_PAYMENT_NO = ? SET p.SUPPLIER_PAYMENT_STATUS_CD = 'APPROVED', p.SUPPLIER_BANK_ACCOUNT_ID = g.SUPPLIER_BANK_ACCOUNT_ID, p.REQUESTED_BY_ADMIN_USER_ID = g.REQUESTED_BY_ADMIN_USER_ID,"
                + " p.REQUESTED_AT = g.REQUESTED_AT, p.APPROVED_BY_ADMIN_USER_ID = g.APPROVED_BY_ADMIN_USER_ID, p.APPROVED_AT = g.APPROVED_AT WHERE p.SUPPLIER_PAYMENT_NO = ?", good, p);
        jdbc.update("INSERT INTO " + LOG + " (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, ?, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY FROM " + LOG + " WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? ORDER BY ADMIN_ACTION_LOG_ID", pid(p), PAY, pid(good));
        blocked(p, "다른 지급의 기록");
        goesOut(good);
    }

    // ---------------------------------------------------------------- 도우미

    /** 칸마다 한 번 바꾸고, 찾는지 보고, 되돌린다. DB의 규칙이 막은 칸과 찾은 칸을 빼고 모르는 칸을 돌려준다 */
    private Set<String> sweep(String table, String key, long id, Map<String, Object> to, java.util.function.BooleanSupplier found) {
        assertThat(found.getAsBoolean()).as("바꾸기 전").isFalse();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM " + table + " WHERE " + key + " = ?", id);
        Set<String> db = new TreeSet<>(), seen = new TreeSet<>(), missed = new TreeSet<>();
        for (Map.Entry<String, Object> e : row.entrySet()) {
            String c = e.getKey();
            if (c.equals(key) || SYSTEM.contains(c)) continue;
            Object was = e.getValue(), now = to.containsKey(c) ? to.get(c) : other(c, was);
            try {
                if (jdbc.update("UPDATE " + table + " SET " + c + " = ? WHERE " + key + " = ?", now, id) != 1) throw new AssertionError(c);
            } catch (DataAccessException x) {
                db.add(c);
                continue;
            }
            (found.getAsBoolean() ? seen : missed).add(c);
            jdbc.update("UPDATE " + table + " SET " + c + " = ? WHERE " + key + " = ?", was, id);
            assertThat(found.getAsBoolean()).as(c + "를 되돌린 뒤").isFalse();
        }
        System.out.println("[23] " + table + " 찾음 " + seen + " / DB 규칙이 막음 " + db + " / 모름 " + missed);
        return missed;
    }

    private static Object other(String c, Object v) {
        return switch (v) {
            case null -> c.endsWith("_AT") ? NOW : c.endsWith("_DT") ? NOW.toLocalDate() : c.endsWith("_ID") || c.endsWith("_CNT") || c.endsWith("_AMT") || c.endsWith("_RT") ? 1 : c.endsWith("_JSON") ? "[]" : "X";
            case LocalDateTime t -> t.minusSeconds(1);
            case java.sql.Timestamp t -> java.sql.Timestamp.valueOf(t.toLocalDateTime().minusSeconds(1));
            case java.sql.Date d -> java.sql.Date.valueOf(d.toLocalDate().minusDays(1));
            case LocalDate d -> d.minusDays(1);
            case BigDecimal d -> d.add(BigDecimal.ONE);
            case Number n -> c.endsWith("ADMIN_USER_ID") ? (n.longValue() == 22 ? 9 : 22) : n.longValue() + 1;
            case String s -> "Y".equals(s) ? "N" : "N".equals(s) ? "Y" : s.substring(0, s.length() - 1) + (s.endsWith("X") ? "Z" : "X");
            default -> throw new IllegalStateException(c + " " + v.getClass());
        };
    }

    private void blocked(String p, String what) {
        try {
            as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
        } catch (BusinessException e) {
            assertThat(e.code()).as(what).isEqualTo(ErrorCode.SUPPLIER_ACCOUNT_PROOF_MISMATCH);
            assertThat(jdbc.queryForMap("SELECT SUPPLIER_PAYMENT_STATUS_CD AS s, TRANSFER_REFERENCE_NO AS r FROM " + PAY + " WHERE SUPPLIER_PAYMENT_NO = ?", p)).as(what).containsEntry("s", "APPROVED").containsEntry("r", null);
            return;
        }
        throw new AssertionError("막히지 않음: " + what);
    }

    /** 건드리지 않은 지급은 그대로 나간다 */
    private void goesOut(String good) {
        as(BOSS, () -> { payments.startTransfer(BOSS, good, ver(good)); return null; });
        assertThat(state(good)).isEqualTo("SENDING");
    }

    private static void denied(JdbcTemplate app, String sql) {
        try {
            app.execute(sql);
        } catch (DataAccessException e) {
            assertThat(((SQLException) e.getMostSpecificCause()).getErrorCode()).as(sql).isEqualTo(1142);
            return;
        }
        throw new AssertionError("서버 계정이 할 수 있음: " + sql);
    }

    private long theirs(long sp) { return jdbc.queryForObject("SELECT MIN(SUPPLIER_BANK_ACCOUNT_ID) FROM " + ACC + " WHERE SUPPLIER_VENDOR_ID = ?", Long.class, sp); }

    private long pid(String p) { return jdbc.queryForObject("SELECT SUPPLIER_PAYMENT_ID FROM " + PAY + " WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p); }

    private long log(String table, long id, String kind) {
        return jdbc.queryForObject("SELECT MAX(ADMIN_ACTION_LOG_ID) FROM " + LOG + " WHERE TARGET_TABLE_NM = ? AND TARGET_ROW_ID = ? AND JSON_VALUE(REFERENCE_JSON, '$.proof.kind') = ?", Long.class, table, id, kind);
    }
}
