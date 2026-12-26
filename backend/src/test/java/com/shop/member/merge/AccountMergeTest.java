package com.shop.member.merge;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.merge.AccountMergeService.Preview;
import com.shop.member.merge.AccountMergeService.Request;
import com.shop.member.sanction.SanctionService;
import com.shop.payment.point.PointLedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 계정 병합의 안쪽 처리 (C-318 A, C-327 A, C-337 B). 시험마다 회원 둘을 새로 만들고 지우지 않으므로 끝나면 DB를 버린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class AccountMergeTest {

    static final long ASKER = 7, APPROVER = 1;
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);

    /** 가짜 서류. 실제 서류나 번호는 시험에 쓰지 않는다 */
    // 근거: C34-050 — 정상 증빙 준비는 머리글뿐인 가짜 대신 쪽·본문·교차 참조가 있는 공용 PDF를 쓴다.
    static final byte[] PAPER = com.shop.EvidencePdfTestConfiguration.document();

    @org.junit.jupiter.api.io.TempDir static java.nio.file.Path papers;

    @org.springframework.test.context.DynamicPropertySource
    static void evidenceRoot(org.springframework.test.context.DynamicPropertyRegistry r) { r.add("shop.member.merge.evidence-root", papers::toString); }

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountMergeService merges;
    @Autowired MergeView view;
    @Autowired SanctionService sanctions;
    @Autowired PointLedgerService points;
    @Autowired EvidenceExtensions extensions;
    @Autowired com.shop.member.eligibility.EmployeeMapper employees;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    /** s = 없어지는 회원, t = 남는 회원 */
    long s, t;

    @BeforeEach
    void members() {
        s = member();
        t = member();
    }

    // ---------------------------------------------------------------- 준비

    private long copy(String table, String where, Map<String, Object> change) { return com.shop.member.RowCopy.copy(jdbc, SEQ, table, where, change); }

    private long member() {
        long id = copy("MBR_MEMBER", "MEMBER_ID = 1", Map.of());
        copy("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", with("MEMBER_ID", id, "DEFAULT_DELIVERY_ADDRESS_ID", null, "NICKNAME_NM", null));
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }

    private long order(long memberId) {
        long k = SEQ.incrementAndGet();
        StringBuilder no = new StringBuilder("20261201-");
        for (int i = 0; i < 6; i++, k /= 8) no.append((char) ('2' + k % 8));   // 주문번호에는 0과 1을 쓰지 않는다
        long id = copy("ORD_ORDER", "MEMBER_ID IS NOT NULL AND ORDER_STATUS_CD NOT IN ('PAYMENT_PENDING', 'PAYMENT_EXPIRED') ORDER BY ORDER_ID", with("MEMBER_ID", memberId, "ORDER_NO", no.toString()));
        copy("PAY_PAYMENT", "PAYMENT_STATUS_CD = 'APPROVED' AND PAYMENT_PURPOSE_CD = 'ORDER' ORDER BY PAYMENT_ID", with("MEMBER_ID", memberId, "ORDER_ID", id, "PAYMENT_NO", no + "001"));
        return id;
    }

    private long coupon(long memberId, long policyId) {
        return copy("PRM_MEMBER_COUPON", "MEMBER_COUPON_ID = 8802", with("MEMBER_ID", memberId, "DISCOUNT_POLICY_ID", policyId));
    }

    private long sanction(long memberId, String type, String status, LocalDateTime end) {
        LocalDateTime now = LocalDateTime.now(clock);
        jdbc.update("INSERT INTO MBR_SANCTION (MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT,"
                + " REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'ADMIN', 'REVIEW_ABUSE', ?, ?, ?, ?, ?, ?, ?, 'ADMIN', '7')",
                memberId, type, status, now, now.minusDays(1), end, ASKER, status.equals("ACTIVE") ? APPROVER : null, status.equals("ACTIVE") ? now : null);
        return jdbc.queryForObject("SELECT MAX(SANCTION_ID) FROM MBR_SANCTION", Long.class);
    }

    private static Map<String, Object> with(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private long ask() {
        return merges.request(new Request(s, t, "test-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", LocalDateTime.now(clock).minusMinutes(5), LocalDateTime.now(clock).minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람의 두 계정", "BASIC_CERTIFICATE", PAPER, true), ASKER);
    }

    /** 서류를 열어 본 관리자가 아는 값 */
    private String opened(long id) { return jdbc.queryForObject("SELECT LOWER(HEX(EVIDENCE_FILE_HASH)) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }
    private static long files() {
        try (java.util.stream.Stream<java.nio.file.Path> f = java.nio.file.Files.list(papers)) {
            return f.count();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
    private Map<String, Object> paper(long id) {
        return jdbc.queryForMap("SELECT EVIDENCE_FILE_URL, EVIDENCE_FILE_DELETED_AT, EVIDENCE_FILE_HASH FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", id);
    }

    private MergeMapper.Hist merge() {
        long id = ask();
        return merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id));
    }

    private int count(String table, long memberId) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE MEMBER_ID = ?", Integer.class, memberId); }
    private String status(long memberId) { return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, memberId); }
    private static void fails(ErrorCode code, String reason, org.assertj.core.api.ThrowableAssert.ThrowingCallable r) {
        assertThatThrownBy(r).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            if (reason != null) assertThat(e.properties()).containsEntry("reason", reason);
        });
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("옮기기: 주문, 결제, 예치금, 적립금, 쿠폰, 목록이 남는 회원에게 가고 합계가 같다. 없어진 회원은 개인정보가 비고 같은 승인을 다시 불러도 처음 결과 그대로다")
    void moves() {
        long o = order(s);
        order(t);
        copy("PAY_DEPOSIT_LEDGER", "DEPOSIT_LEDGER_ID = 1", with("MEMBER_ID", s));
        copy("PAY_POINT_LEDGER", "POINT_LEDGER_ID = 1", with("MEMBER_ID", s));
        copy("PAY_POINT_LEDGER", "POINT_LEDGER_ID = 7", with("MEMBER_ID", s));
        long c = coupon(s, 102);
        copy("MBR_DELIVERY_ADDRESS", "MEMBER_ID IS NOT NULL", with("MEMBER_ID", s));
        jdbc.update("INSERT INTO ORD_CART (MEMBER_ID, SKU_ID, ITEM_QTY, ADDED_SALE_PRICE_AMT, ADDED_DISPLAY_PRICE_AMT, LAST_CART_ACTIVITY_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 1, 60, 1000, 1000, NOW(6), 'SYSTEM', 'test'), (?, 1, 60, 1000, 1000, NOW(6), 'SYSTEM', 'test'), (?, 2, 1, 1000, 1000, NOW(6), 'SYSTEM', 'test')", s, t, s);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET TOTAL_PURCHASE_CONFIRMED_AMT = 300, FIRST_PURCHASE_DT = '2026-01-02', LAST_PURCHASE_DT = '2026-03-04' WHERE MEMBER_ID = ?", s);

        long id = ask();
        Preview p = merges.preview(id);
        assertThat(p.blockedReason()).isNull();
        assertThat(((Number) p.counts().get("orders")).intValue()).isEqualTo(1);
        MergeMapper.Hist h = merges.approve(id, APPROVER, p.fingerprint(), opened(id));

        assertThat(h.mergeStatusCd).isEqualTo("COMPLETED");
        assertThat(h.movedOrderCnt).isEqualTo(1);
        assertThat(h.movedDepositAmt).isEqualTo(7000);
        assertThat(h.movedPointAmt).isEqualTo(5000);
        assertThat(h.movedCouponCnt).isEqualTo(1);
        assertThat(points.balance(t)).isEqualTo(5000);
        assertThat(jdbc.queryForObject("SELECT MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o)).isEqualTo(t);
        assertThat(count("ORD_ORDER", t)).isEqualTo(2);
        assertThat(count("PAY_PAYMENT", t)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(REMAINING_AMT) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ?", BigDecimal.class, t)).isEqualByComparingTo("7000");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'SCHEDULED'", Integer.class, t)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT MEMBER_ID FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", Long.class, c)).isEqualTo(t);
        assertThat(jdbc.queryForObject("SELECT BEFORE_MEMBER_ID FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND COUPON_EVENT_TYPE_CD = 'MEMBER_MERGED'", Long.class, c)).isEqualTo(s);
        assertThat(jdbc.queryForList("SELECT ITEM_QTY FROM ORD_CART WHERE MEMBER_ID = ? ORDER BY SKU_ID", Integer.class, t)).as("같은 상품은 더하되 99개까지").containsExactly(99, 1);
        assertThat(count("MBR_DELIVERY_ADDRESS", t)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT TOTAL_PURCHASE_CONFIRMED_AMT FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", BigDecimal.class, t)).isEqualByComparingTo("300");

        assertThat(jdbc.queryForMap("SELECT MEMBER_STATUS_CD, CI_HASH, MEMBER_NM, BIRTH_DT FROM MBR_MEMBER WHERE MEMBER_ID = ?", s))
                .containsEntry("MEMBER_STATUS_CD", "MERGED").containsEntry("CI_HASH", null).containsEntry("MEMBER_NM", null).containsEntry("BIRTH_DT", null);
        for (String table : List.of("MBR_MEMBER_DETAIL", "MBR_MEMBER_SETTING", "MBR_DEVICE_SESSION", "MBR_LOGIN_ACCOUNT", "ORD_CART")) assertThat(count(table, s)).as(table).isZero();
        assertThat(status(t)).isEqualTo("ACTIVE");
        assertThat(view.survivorOf(s)).isEqualTo(t);
        assertThat(view.absorbedBy(t)).containsExactly(s);

        assertThat(merges.approve(id, APPROVER, "다른 값", opened(id)).accountMergeHistId).as("두 번째 승인은 아무것도 하지 않음").isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ?", Integer.class, t)).isEqualTo(1);
    }

    @Test
    @DisplayName("제재: 합쳐도 풀리거나 짧아지지 않는다. 없어지는 계정의 제한이 기간 그대로 남는 계정을 막는다")
    void sanctionsSurvive() {
        LocalDateTime end = LocalDateTime.of(2027, 6, 1, 0, 0), longer = end.plusMonths(3);
        long a = sanction(s, "ORDER", "ACTIVE", longer), b = sanction(t, "ORDER", "ACTIVE", end), forever = sanction(s, "REVIEW", "ACTIVE", null);
        Map<String, Object> before = jdbc.queryForMap("SELECT SANCTION_START_AT, SANCTION_END_AT FROM MBR_SANCTION WHERE SANCTION_ID = ?", a);
        long id = ask();
        assertThat(merges.preview(id).sanctions()).as("남는 제한을 미리 보인다").hasSize(3);
        merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id));
        assertThat(jdbc.queryForList("SELECT SANCTION_ID FROM MBR_SANCTION WHERE MEMBER_ID = ? AND SANCTION_STATUS_CD = 'ACTIVE' ORDER BY SANCTION_ID", Long.class, t)).containsExactly(a, b, forever);
        assertThat(jdbc.queryForMap("SELECT SANCTION_START_AT, SANCTION_END_AT FROM MBR_SANCTION WHERE SANCTION_ID = ?", a)).isEqualTo(before);
        assertThat(jdbc.queryForMap("SELECT ORDER_RESTRICTED_YN, REVIEW_RESTRICTED_YN, PAYMENT_RESTRICTED_YN FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", t))
                .containsEntry("ORDER_RESTRICTED_YN", "Y").containsEntry("REVIEW_RESTRICTED_YN", "Y").containsEntry("PAYMENT_RESTRICTED_YN", "N");
    }

    @Test
    @DisplayName("보류: 끝나지 않은 결제나 제재 심사가 있으면 신청과 서류를 그대로 두고 아무것도 옮기지 않는다. 전체 정지는 실패로 남긴다")
    void blocked() {
        long o = order(s), waiting = ask();
        Map<String, Object> paid = jdbc.queryForMap("SELECT ORDER_STATUS_CD, PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", o);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = 'PAYMENT_PENDING', PAYMENT_COMPLETED_AT = NULL WHERE ORDER_ID = ?", o);
        waits(waiting, "PAYMENT_IN_PROGRESS");
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = ?, PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = ?", paid.get("ORDER_STATUS_CD"), paid.get("PAYMENT_COMPLETED_AT"), o);

        long k = sanction(t, "ORDER", "PENDING", LocalDateTime.of(2027, 6, 1, 0, 0));
        waits(waiting, "SANCTION_REVIEW_PENDING");
        jdbc.update("DELETE FROM MBR_SANCTION WHERE SANCTION_ID = ?", k);

        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = ?", s);
        fails(ErrorCode.MERGE_NOT_ALLOWED, "ACCOUNT_SUSPENDED", () -> merges.approve(waiting, APPROVER, "x", opened(waiting)));
        assertThat(jdbc.queryForObject("SELECT CONCAT(MERGE_STATUS_CD, ':', FAILURE_REASON_CD) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, waiting)).isEqualTo("FAILED:ACCOUNT_SUSPENDED");
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE' WHERE MEMBER_ID = ?", s);
        assertThat(count("ORD_ORDER", s)).isEqualTo(1);
        assertThat(merge().mergeStatusCd).as("정지가 풀리면 새로 신청해 합칠 수 있다").isEqualTo("COMPLETED");
    }

    private void waits(long id, String reason) {
        assertThat(merges.preview(id).blockedReason()).isEqualTo(reason);
        fails(ErrorCode.MERGE_NOT_ALLOWED, reason, () -> merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id)));
        assertThat(jdbc.queryForMap("SELECT MERGE_STATUS_CD, FAILURE_REASON_CD FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", id))
                .containsEntry("MERGE_STATUS_CD", "REQUESTED").containsEntry("FAILURE_REASON_CD", null);
        assertThat(papers.resolve((String) paper(id).get("EVIDENCE_FILE_URL"))).exists();
        assertThat(status(s)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("승인: 요청한 사람은 승인할 수 없고, 미리 본 뒤 제한이나 쿠폰이 바뀌면 409. 로그인만으로는 신청할 수 없고 같은 키는 같은 신청이다")
    void approval() {
        fails(ErrorCode.INVALID_REQUEST, null, () -> merges.request(new Request(s, t, "test-login-1", "LOGIN", LocalDateTime.now(clock).minusMinutes(1), LocalDateTime.now(clock).minusMinutes(1), "DUPLICATE_SIGNUP", "로그인만", "BASIC_CERTIFICATE", PAPER, true), ASKER));
        Request in = new Request(s, t, "test-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", LocalDateTime.now(clock).minusMinutes(5), LocalDateTime.now(clock).minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람", "BASIC_CERTIFICATE", PAPER, true);
        long id = merges.request(in, ASKER);
        assertThat(merges.request(in, ASKER)).isEqualTo(id);
        fails(ErrorCode.MERGE_NOT_ALLOWED, null, this::ask);
        String seen = merges.preview(id).fingerprint();
        fails(ErrorCode.MERGE_NOT_ALLOWED, "SAME_ADMIN", () -> merges.approve(id, ASKER, seen, opened(id)));
        sanction(s, "INQUIRY", "ACTIVE", LocalDateTime.of(2027, 6, 1, 0, 0));
        fails(ErrorCode.MERGE_PREVIEW_CHANGED, null, () -> merges.approve(id, APPROVER, seen, opened(id)));
        assertThat(status(s)).isEqualTo("ACTIVE");
        assertThat(merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id)).mergeStatusCd).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("서류: 열기 전에 기록이 남고, 기록하지 못하면 내주지 않는다. 열어 보지 않은 관리자는 승인하지 못한다. 처리가 끝나면 파일이 사라지고 지운 때만 남는다")
    void evidence() {
        long before = files(), id = ask();
        assertThat(files()).isEqualTo(before + 1);
        assertThatThrownBy(() -> merges.openEvidence(id, APPROVER, true, m -> { throw new IllegalStateException("기록 실패"); })).hasMessage("기록 실패");
        List<Long> logged = new java.util.ArrayList<>();
        fails(ErrorCode.ADMIN_PERMISSION_DENIED, null, () -> merges.openEvidence(id, 21, false, logged::add));
        assertThat(logged).isEmpty();
        assertThat(merges.openEvidence(id, ASKER, false, m -> {}).bytes()).as("올린 본인").isEqualTo(PAPER);
        AccountMergeService.Evidence e = merges.openEvidence(id, APPROVER, true, logged::add);
        assertThat(logged).containsExactly(s);
        assertThat(e.bytes()).isEqualTo(PAPER);
        assertThat(e.contentType()).isEqualTo("application/pdf");
        String seen = merges.preview(id).fingerprint();
        fails(ErrorCode.MERGE_NOT_ALLOWED, "EVIDENCE_NOT_SEEN", () -> merges.approve(id, APPROVER, seen, null));
        assertThat(files()).as("승인되지 않았으니 서류는 그대로").isEqualTo(before + 1);
        merges.approve(id, APPROVER, seen, e.hash());
        assertThat(files()).isEqualTo(before);
        assertThat(paper(id)).containsEntry("EVIDENCE_FILE_URL", null).doesNotContainEntry("EVIDENCE_FILE_DELETED_AT", null).doesNotContainEntry("EVIDENCE_FILE_HASH", null);
        fails(ErrorCode.MERGE_NOT_ALLOWED, "EVIDENCE_CLOSED", () -> merges.openEvidence(id, APPROVER, true, logged::add));
    }

    @Test
    @DisplayName("서류 지우기: 취소, 거절된 신청, 같은 키로 다시 온 신청의 파일이 남지 않는다. 서류가 사라졌으면 승인하지 못하고, 지우다 실패한 것과 주인 없는 파일은 정리가 지운다")
    void evidenceLeftovers() throws Exception {
        long before = files();
        long id = ask();
        fails(ErrorCode.MERGE_NOT_ALLOWED, null, this::ask);
        assertThat(files()).as("거절된 신청의 파일").isEqualTo(before + 1);
        merges.cancel(id, ASKER);
        assertThat(files()).isEqualTo(before);

        long lost = ask();
        java.nio.file.Files.delete(papers.resolve((String) paper(lost).get("EVIDENCE_FILE_URL")));
        String seen = merges.preview(lost).fingerprint();
        fails(ErrorCode.MERGE_NOT_ALLOWED, "EVIDENCE_MISSING", () -> merges.approve(lost, APPROVER, seen, opened(lost)));
        merges.cancel(lost, ASKER);

        long stuck = ask();   // 취소는 적혔는데 파일을 지우기 전에 서버가 꺼진 경우
        jdbc.update("UPDATE MBR_ACCOUNT_MERGE_HIST SET MERGE_STATUS_CD = 'CANCELED' WHERE ACCOUNT_MERGE_HIST_ID = ?", stuck);
        java.nio.file.Path orphan = java.nio.file.Files.write(papers.resolve(java.util.UUID.randomUUID() + ".enc"), new byte[] {1});
        java.nio.file.Path fresh = java.nio.file.Files.write(papers.resolve(java.util.UUID.randomUUID() + ".enc"), new byte[] {1});
        java.nio.file.Files.setLastModifiedTime(orphan, java.nio.file.attribute.FileTime.from(java.time.Instant.now().minusSeconds(7200)));
        purge();
        assertThat(paper(stuck)).containsEntry("EVIDENCE_FILE_URL", null);
        assertThat(orphan).doesNotExist();
        assertThat(fresh).as("방금 올린 파일은 신청을 적는 중일 수 있어 두고 본다").exists();
        java.nio.file.Files.delete(fresh);
        assertThat(files()).isEqualTo(before);

        long left = ask();
        tx.executeWithoutResult(x -> merges.onWithdrawn(s, LocalDateTime.now(clock)));
        purge();
        assertThat(paper(left)).as("회원이 탈퇴한 신청").containsEntry("EVIDENCE_FILE_URL", null);
        assertThat(files()).isEqualTo(before);
    }

    @Test
    @DisplayName("서류 보관 연장 (C-343 A, C-350 A): 승인된 연장만 지키고, 요청한 사람은 승인하지 못하며, 날짜가 되면 지운다. 두 번까지이고 앞의 연장이 끝나야 다시 요청한다")
    void evidenceExtension() {
        java.time.LocalDate today = java.time.LocalDate.now(clock);
        long id = ask();
        fails(ErrorCode.INVALID_REQUEST, null, () -> extensions.request(id, "OBJECTION", "이의 심사", "결과를 알린 때", today.plusDays(31), ASKER, ASKER));
        fails(ErrorCode.INVALID_REQUEST, null, () -> extensions.request(id, "OBJECTION", " ", "결과를 알린 때", today.plusDays(30), ASKER, ASKER));
        long first = extend(id, today.plusDays(30));
        fails(ErrorCode.EVIDENCE_EXTENSION_CONFLICT, null, () -> extend(id, today.plusDays(10)));
        fails(ErrorCode.EVIDENCE_EXTENSION_CONFLICT, null, () -> extensions.approve(first, 0L, ASKER));
        fails(ErrorCode.EVIDENCE_EXTENSION_CONFLICT, null, () -> extensions.approve(first, 5L, APPROVER));
        extensions.approve(first, 0L, APPROVER);
        merges.cancel(id, ASKER);
        purge();
        assertThat(paper(id)).as("승인된 연장이 지킨다").doesNotContainEntry("EVIDENCE_FILE_URL", null);

        extensions.end(first, "심사가 더 필요해 다시 요청", 1L, APPROVER);
        long second = extend(id, today.plusDays(30));
        extensions.approve(second, 0L, APPROVER);
        assertThat(extensions.find(second).previousEvidenceRetentionExtensionId).isEqualTo(first);
        extensions.end(second, "심사가 끝남", 1L, ASKER);
        fails(ErrorCode.EVIDENCE_EXTENSION_CONFLICT, null, () -> extend(id, today.plusDays(1)));

        purge();
        assertThat(paper(id)).containsEntry("EVIDENCE_FILE_URL", null).doesNotContainEntry("EVIDENCE_FILE_DELETED_AT", null);
        assertThat(extensions.list(id)).allSatisfy(r -> assertThat(r.evidencePurgedAt).isNotNull());
        fails(ErrorCode.EVIDENCE_EXTENSION_CONFLICT, null, () -> extend(id, today.plusDays(1)));
    }

    @Test
    @DisplayName("서류 보관 연장: 승인을 기다리는 요청과 날짜가 지난 연장은 지우는 날을 미루지 않고, 지우면서 저절로 끝난다")
    void evidenceExtensionDoesNotHold() {
        java.time.LocalDate today = java.time.LocalDate.now(clock);
        long waiting = ask();
        long x = extend(waiting, today.plusDays(5));
        merges.cancel(waiting, ASKER);
        assertThat(paper(waiting)).containsEntry("EVIDENCE_FILE_URL", null);
        assertThat(extensions.find(x)).satisfies(r -> { assertThat(r.approvedAt).isNull(); assertThat(r.endedAt).isNotNull(); assertThat(r.endedByAdminUserId).isNull(); });

        long past = ask();
        long y = extend(past, today.plusDays(5));
        extensions.approve(y, 0L, APPROVER);
        merges.cancel(past, ASKER);
        assertThat(paper(past)).doesNotContainEntry("EVIDENCE_FILE_URL", null);
        jdbc.update("UPDATE SYS_EVIDENCE_RETENTION_EXTENSION SET REQUESTED_AT = REQUESTED_AT - INTERVAL 10 DAY, APPROVED_AT = APPROVED_AT - INTERVAL 10 DAY, PURGE_DUE_DT = ? WHERE EVIDENCE_RETENTION_EXTENSION_ID = ?", today.minusDays(1), y);
        purge();
        assertThat(paper(past)).containsEntry("EVIDENCE_FILE_URL", null);
        assertThat(extensions.find(y)).satisfies(r -> { assertThat(r.endedAt).isNotNull(); assertThat(r.evidencePurgedAt).isNotNull(); });
    }

    @Test
    @DisplayName("서류 보관 연장: 같은 서류에 요청 두 건이 함께 오면 한 건만 받는다. 승인과 파기가 함께 와도 지운 서류를 승인하지 않고 승인한 서류를 지우지 않는다")
    void evidenceExtensionRace() throws Exception {
        java.time.LocalDate today = java.time.LocalDate.now(clock);
        for (int round = 0; round < 5; round++) {
            long id = ask();
            assertThat(together(() -> extend(id, today.plusDays(5)), () -> extend(id, today.plusDays(6)))).containsExactlyInAnyOrder("OK", "EVIDENCE_EXTENSION_CONFLICT");
            long x = extensions.list(id).getFirst().evidenceRetentionExtensionId;
            jdbc.update("UPDATE MBR_ACCOUNT_MERGE_HIST SET MERGE_STATUS_CD = 'CANCELED' WHERE ACCOUNT_MERGE_HIST_ID = ?", id);
            java.util.List<String> r = together(() -> extensions.approve(x, 0L, APPROVER), () -> merges.purgeEvidence(id));
            boolean kept = paper(id).get("EVIDENCE_FILE_URL") != null;
            assertThat(r.getFirst()).isEqualTo(kept ? "OK" : "EVIDENCE_EXTENSION_CONFLICT");
            assertThat(extensions.find(x).endedAt == null).isEqualTo(kept);
            if (kept) {
                extensions.end(x, "시험 정리", 1L, APPROVER);
                merges.purgeEvidence(id);
            }
        }
    }

    private long extend(long id, java.time.LocalDate due) { return extensions.request(id, "OBJECTION", "병합 거절에 이의를 냄", "심사 결과를 알린 때", due, ASKER, ASKER); }

    /** 하루 한 번 작업이라 같은 날 다시 돌리려면 앞의 실행을 지운다 */
    private void purge() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = ?)", AccountMergeService.PURGE_JOB);
        merges.deleteLeftEvidence();
        assertThat(jdbc.queryForObject("SELECT MAX(BATCH_RUN_STATUS_CD) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD = ?", String.class, AccountMergeService.PURGE_JOB)).isEqualTo("SUCCEEDED");
    }

    private static java.util.List<String> together(Runnable a, Runnable b) throws Exception {
        java.util.concurrent.CyclicBarrier gate = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.List<java.util.concurrent.Future<String>> f = java.util.stream.Stream.of(a, b).map(r -> pool.submit(() -> {
                gate.await();
                try { r.run(); return "OK"; } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            return java.util.List.of(f.get(0).get(30, java.util.concurrent.TimeUnit.SECONDS), f.get(1).get(30, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    @DisplayName("태그: 병합이 태그 정리를 부른다. 맞춤 기획전 동의가 한쪽에만 있었으면 남는 계정의 구매 태그도 떨어지고, 둘 다 있었으면 그대로다. 없어지는 계정에는 남지 않는다")
    void tags() {
        for (boolean both : new boolean[] {false, true}) {
            members();
            for (long m : both ? new long[] {s, t} : new long[] {t})
                jdbc.update("INSERT INTO MBR_CONSENT (MEMBER_ID, CONSENT_ITEM_CD, AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT, CONSENT_PATH_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'PERSONALIZED_EXHIBITION', 'Y', '2026-01-01', NOW(6), 'MY_PAGE', 'MEMBER', ?)", m, m);
            for (long m : new long[] {s, t}) copy("MBR_MEMBER_TAG", "MEMBER_TAG_ID = 1", with("MEMBER_ID", m));
            merge();
            assertThat(count("MBR_MEMBER_TAG", s)).isZero();
            assertThat(jdbc.queryForObject("SELECT COALESCE(TAG_RELEASE_REASON_CD, 'OPEN') FROM MBR_MEMBER_TAG WHERE MEMBER_ID = ?", String.class, t)).isEqualTo(both ? "OPEN" : "PERSONALIZATION_OFF");
        }
    }

    @Test
    @DisplayName("쿠폰 1인 한도: 두 계정이 받은 수가 한도를 넘으면 없어지는 계정의 쓰지 않은 쿠폰부터 회수한다")
    void couponLimit() {
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET PER_MEMBER_ISSUE_LIMIT_QTY = 2, PER_MEMBER_LIMIT_PERIOD_CD = 'ALL' WHERE DISCOUNT_POLICY_ID = 102");
        long s1 = coupon(s, 102), s2 = coupon(s, 102), t1 = coupon(t, 102);
        MergeMapper.Hist h = merge();
        assertThat(h.revokedCouponCnt).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT COUPON_STATUS_CD FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID IN (?, ?, ?) ORDER BY MEMBER_COUPON_ID", String.class, s1, s2, t1))
                .containsExactly("AVAILABLE", "REVOKED", "AVAILABLE");
        assertThat(jdbc.queryForObject("SELECT REVOCATION_REASON_CD FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", String.class, s2)).isEqualTo("MERGE_LIMIT");
    }

    @Test
    @DisplayName("임직원: 같은 해에 쓴 금액을 더해 한도를 새로 얻지 못한다. 자격은 남는 계정에 없을 때만 옮긴다")
    void employee() {
        for (long m : new long[] {s, t})
            jdbc.update("INSERT INTO MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT (MEMBER_ID, DISCOUNT_YEAR_VAL, LIMIT_STATUS_CD, STATUS_CHANGED_AT, BASE_DISCOUNT_LIMIT_AMT, ANNUAL_DISCOUNT_LIMIT_AMT, USED_DISCOUNT_AMT,"
                    + " LIMIT_GRANTED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 2026, 'AVAILABLE', NOW(6), 1000000, 1000000, 700000, NOW(6), 'SYSTEM', 'test')", m);
        byte[] hash = new byte[32];
        java.util.concurrent.ThreadLocalRandom.current().nextBytes(hash);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = 'Y', EMPLOYEE_VERIFIED_AT = NOW(6), EMPLOYEE_REVERIFICATION_DUE_DT = '2027-12-01', EMPLOYEE_COMPANY_EMAIL_HASH = ? WHERE MEMBER_ID = ?", hash, s);
        MergeMapper.Hist h = merge();
        assertThat(h.mergedEmployeeDiscountAmt).isEqualTo(700000);
        assertThat(jdbc.queryForMap("SELECT USED_DISCOUNT_AMT, MERGED_USED_DISCOUNT_AMT, LIMIT_STATUS_CD FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ?", t))
                .containsEntry("USED_DISCOUNT_AMT", new BigDecimal(700000)).containsEntry("MERGED_USED_DISCOUNT_AMT", new BigDecimal(700000)).containsEntry("LIMIT_STATUS_CD", "AVAILABLE");
        assertThat(jdbc.queryForObject("SELECT EMPLOYEE_COMPANY_EMAIL_HASH FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", byte[].class, t)).isEqualTo(hash);
        assertThat(jdbc.queryForObject("SELECT EMPLOYEE_YN FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", String.class, s)).isEqualTo("N");
    }

    /** 끝난 임직원 자격의 기록. 만료는 사람이 정하지 않는다 */
    private void ended(long m, String why) {
        // 근거: C34-004 5항·33번 C33-026, V330 DECIDER — 퇴사와 만료는 타 관리자 결정 대상이 아니다.
        boolean requested = !why.equals("EXPIRED");
        boolean decided = List.of("FALSE_VERIFICATION", "ADMIN_REVOKED").contains(why);
        jdbc.update("INSERT INTO MBR_EMPLOYEE_ELIGIBILITY_TERMINATION (MEMBER_ID, TERMINATION_REASON_CD, TERMINATION_STATUS_CD, EMPLOYEE_VERIFIED_AT, EMPLOYEE_REVERIFICATION_DUE_DT, TERMINATION_REASON_CN, EVIDENCE_CN,"
                + " DISCOUNT_BLOCKED_AT, REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT, DECIDED_BY_ADMIN_USER_ID, DECIDED_AT, TERMINATED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, 'TERMINATED', '2026-01-01', '2027-01-01', '시험', '확인 기록', '2026-02-01', ?, ?, ?, ?, '2026-02-02', 'SYSTEM', 'test')",
                m, why, requested ? ASKER : null, requested ? "2026-02-01" : null, decided ? APPROVER : null, decided ? "2026-02-02" : null);
    }

    /** 자격이 살아 있는 s를, 자격이 why로 끝난 t에 합친 뒤 t의 자격 */
    private Map<String, Object> mergedInto(String why) {
        s = member();
        t = member();
        ended(t, why);
        byte[] hash = new byte[32];
        java.util.concurrent.ThreadLocalRandom.current().nextBytes(hash);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = 'Y', EMPLOYEE_VERIFIED_AT = NOW(6), EMPLOYEE_REVERIFICATION_DUE_DT = '2027-12-01', EMPLOYEE_COMPANY_EMAIL_HASH = ? WHERE MEMBER_ID = ?", hash, s);
        jdbc.update("INSERT INTO MBR_CONSENT (MEMBER_ID, CONSENT_ITEM_CD, AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT, CONSENT_PATH_CD, CURRENT_YN, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'EMPLOYEE_RESALE_RESTRICTION', 'Y', 'TEST-1', NOW(6), 'MY_PAGE', 'Y', 'SYSTEM', 'test')", s);
        for (long m : new long[] {s, t})
            jdbc.update("INSERT INTO MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT (MEMBER_ID, DISCOUNT_YEAR_VAL, LIMIT_STATUS_CD, STATUS_CHANGED_AT, BASE_DISCOUNT_LIMIT_AMT, ANNUAL_DISCOUNT_LIMIT_AMT, USED_DISCOUNT_AMT,"
                    + " LIMIT_GRANTED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, NOW(6), 1000000, 1000000, 300000, NOW(6), 'SYSTEM', 'test')", m, java.time.LocalDate.now(clock).getYear(), m == s ? "AVAILABLE" : "ELIGIBILITY_ENDED");
        merge();
        return jdbc.queryForMap("SELECT e.EMPLOYEE_YN, e.EMPLOYEE_COMPANY_EMAIL_HASH IS NOT NULL AS HAS_EMAIL, l.LIMIT_STATUS_CD, l.USED_DISCOUNT_AMT, l.MERGED_USED_DISCOUNT_AMT,"
                + " (SELECT COUNT(*) FROM MBR_CONSENT c WHERE c.MEMBER_ID = e.MEMBER_ID AND c.CONSENT_ITEM_CD = 'EMPLOYEE_RESALE_RESTRICTION' AND c.AGREED_YN = 'Y' AND c.CURRENT_YN = 'Y') AS AGREED,"
                + " (SELECT COUNT(*) FROM MBR_EMPLOYEE_ELIGIBILITY_TERMINATION x WHERE x.MEMBER_ID = e.MEMBER_ID AND x.TERMINATION_REASON_CD = ?) AS ENDED"
                + " FROM MBR_MEMBER_ELIGIBILITY e JOIN MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT l ON l.MEMBER_ID = e.MEMBER_ID WHERE e.MEMBER_ID = ?", why, t);
    }

    @Test
    @DisplayName("거짓 인증이나 강제 취소로 끝난 계정은 병합으로도 임직원 자격을 얻지 못한다. 한도는 닫힌 채이고 쓴 금액과 취소 기록은 남는다 (C-352 A)")
    // 근거: 인계 원본 C-352 A. 현 정책명세에 해당 결정 본문이 없어 근거 없음으로 1번·31번 확인 요청(기대값 유지).
    void revokedCannotRegainByMerge() {
        for (String why : List.of("FALSE_VERIFICATION", "ADMIN_REVOKED")) {
            Map<String, Object> r = mergedInto(why);
            assertThat(r).as(why).containsEntry("EMPLOYEE_YN", "N").containsEntry("LIMIT_STATUS_CD", "ELIGIBILITY_ENDED")
                    .containsEntry("USED_DISCOUNT_AMT", new BigDecimal(300000)).containsEntry("MERGED_USED_DISCOUNT_AMT", new BigDecimal(300000));
            assertThat(((Number) r.get("HAS_EMAIL")).intValue()).as(why).isZero();
            assertThat(((Number) r.get("AGREED")).intValue()).as(why).isZero();
            assertThat(((Number) r.get("ENDED")).intValue()).as(why).isOne();
            assertThat(employees.isUsable(t, java.time.LocalDate.now(clock))).as(why).isFalse();
        }
    }

    @Test
    @DisplayName("기한이 지났거나 퇴사로 끝난 계정에는 살아 있는 임직원 자격이 전처럼 옮겨진다. 강제 취소와 구분한다 (C-352 A)")
    // 근거: 인계 원본 C-352 A. 현 정책명세에 해당 결정 본문이 없어 근거 없음으로 1번·31번 확인 요청(기대값 유지).
    void normallyEndedStillReceives() {
        for (String why : List.of("EXPIRED", "RESIGNED")) {
            Map<String, Object> r = mergedInto(why);
            assertThat(r).as(why).containsEntry("EMPLOYEE_YN", "Y").containsEntry("LIMIT_STATUS_CD", "AVAILABLE")
                    .containsEntry("USED_DISCOUNT_AMT", new BigDecimal(300000)).containsEntry("MERGED_USED_DISCOUNT_AMT", new BigDecimal(300000));
            assertThat(((Number) r.get("AGREED")).intValue()).as(why).isOne();
            assertThat(employees.isUsable(t, java.time.LocalDate.now(clock))).as(why).isTrue();
        }
    }

    @Test
    @DisplayName("동시성: 두 관리자가 함께 승인해도 한 번만 옮긴다")
    void approvedTwice() {
        copy("PAY_DEPOSIT_LEDGER", "DEPOSIT_LEDGER_ID = 1", with("MEMBER_ID", s));
        order(s);
        long id = ask();
        String seen = merges.preview(id).fingerprint();
        CountDownLatch go = new CountDownLatch(1);
        List<CompletableFuture<String>> all = new ArrayList<>();
        for (long admin : new long[] {APPROVER, 15}) all.add(CompletableFuture.supplyAsync(() -> {
            try {
                go.await();
                return merges.approve(id, admin, seen, opened(id)).mergeStatusCd;
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }));
        go.countDown();
        assertThat(all.stream().map(CompletableFuture::join)).containsExactly("COMPLETED", "COMPLETED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ? AND DEPOSIT_TRANSACTION_TYPE_CD = 'MOVE_IN'", Integer.class, t)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = ? AND AFTER_STATUS_CD = 'MERGED'", Integer.class, s)).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 병합이 도는 사이에 없어지는 계정으로 주문이 들어오면 병합이 물러난다. 주문이 옛 회원에게 남는 일이 없다")
    void orderDuringMerge() throws Exception {
        long id = ask();
        String seen = merges.preview(id).fingerprint();
        CountDownLatch inserted = new CountDownLatch(1), finish = new CountDownLatch(1);
        // 주문 생성처럼 회원 행을 먼저 잠그고 주문을 넣는다
        CompletableFuture<Void> ordering = CompletableFuture.runAsync(() -> tx.executeWithoutResult(x -> {
            jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", Long.class, s);
            order(s);
            inserted.countDown();
            try {
                finish.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }));
        assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Object> merging = CompletableFuture.supplyAsync(() -> {
            try {
                return merges.approve(id, APPROVER, seen, opened(id)).mergeStatusCd;
            } catch (BusinessException e) {
                return e.code();
            }
        });
        Thread.sleep(500);
        finish.countDown();
        ordering.join();
        assertThat(merging.join()).isIn(ErrorCode.MERGE_NOT_ALLOWED, ErrorCode.MERGE_PREVIEW_CHANGED);
        assertThat(status(s)).isEqualTo("ACTIVE");
        assertThat(count("ORD_ORDER", s)).isEqualTo(1);
        merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id));
        assertThat(count("ORD_ORDER", s)).isZero();
        assertThat(count("ORD_ORDER", t)).isEqualTo(1);
    }

    @Test
    @DisplayName("등급과 동의: 높은 등급을 따르고 수동 등급이면 기간과 까닭도 옮긴다. 선택 동의는 두 계정이 모두 동의한 것만 남는다")
    void gradeAndConsents() {
        List<Long> grades = jdbc.queryForList("SELECT GRADE_ID FROM MBR_GRADE ORDER BY GRADE_ORDER_SN", Long.class);
        long low = grades.getFirst(), high = grades.getLast();
        for (long m : new long[] {s, t}) {
            jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = ?, MANUAL_GRADE_YN = 'N', MANUAL_GRADE_END_DT = NULL, MANUAL_GRADE_REASON_CN = NULL WHERE MEMBER_ID = ?", low, m);
            jdbc.update("INSERT INTO MBR_MEMBER_GRADE_CHANGE_HIST (MEMBER_ID, AFTER_GRADE_ID, CHANGE_REASON_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'JOIN', NOW(6), 'SYSTEM', 'test')", m, low);
        }
        jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = ?, MANUAL_GRADE_YN = 'Y', MANUAL_GRADE_END_DT = '2027-06-30', MANUAL_GRADE_REASON_CN = '우수 고객' WHERE MEMBER_ID = ?", high, s);
        consent(s, "ADVERTISING_EMAIL", "Y");
        consent(t, "ADVERTISING_EMAIL", "Y");
        consent(s, "ADVERTISING_SMS", "N");
        consent(t, "ADVERTISING_SMS", "Y");
        merge();
        assertThat(jdbc.queryForMap("SELECT GRADE_ID, MANUAL_GRADE_YN, MANUAL_GRADE_REASON_CN FROM MBR_MEMBER WHERE MEMBER_ID = ?", t))
                .containsEntry("GRADE_ID", high).containsEntry("MANUAL_GRADE_YN", "Y").containsEntry("MANUAL_GRADE_REASON_CN", "우수 고객");
        assertThat(jdbc.queryForList("SELECT CHANGE_REASON_CD FROM MBR_MEMBER_GRADE_CHANGE_HIST WHERE MEMBER_ID = ? ORDER BY MEMBER_GRADE_CHANGE_HIST_ID", String.class, t)).containsExactly("JOIN", "MERGE", "MANUAL");
        assertThat(agreed(t, "ADVERTISING_EMAIL")).isEqualTo("Y");
        assertThat(agreed(t, "ADVERTISING_SMS")).isEqualTo("N");
    }

    private void consent(long memberId, String item, String yn) {
        copy("MBR_CONSENT", "CONSENT_ITEM_CD = '" + item + "' AND CURRENT_YN = 'Y'", with("MEMBER_ID", memberId, "AGREED_YN", yn, "RESULT_NOTICE_SENT_AT", null, "LAST_NOTICE_SENT_AT", null));
    }
    private String agreed(long memberId, String item) {
        return jdbc.queryForObject("SELECT AGREED_YN FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = ? AND CURRENT_YN = 'Y'", String.class, memberId, item);
    }

    @Test
    @DisplayName("로그인 수단: 없던 소셜은 옮기고, 같은 소셜이 둘이면 최근에 로그인한 쪽이 남는다. 이메일은 남는 계정의 것이다. 두 계정의 로그인이 모두 끊긴다")
    void logins() {
        login(s, "EMAIL", null);
        long own = login(t, "EMAIL", null);
        long moved = login(s, "NAVER", LocalDateTime.of(2026, 1, 1, 0, 0));
        login(s, "KAKAO", LocalDateTime.of(2026, 12, 1, 0, 0));
        login(t, "KAKAO", LocalDateTime.of(2026, 6, 1, 0, 0));
        String recent = jdbc.queryForObject("SELECT EXTERNAL_ACCOUNT_IDENTIFIER_VAL FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'KAKAO'", String.class, s);
        merge();
        assertThat(jdbc.queryForList("SELECT LOGIN_TYPE_CD FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? ORDER BY LOGIN_TYPE_CD", String.class, t)).containsExactly("EMAIL", "KAKAO", "NAVER");
        assertThat(jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_LOGIN_ACCOUNT WHERE LOGIN_ACCOUNT_ID = ?", Long.class, own)).isEqualTo(t);
        assertThat(jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_LOGIN_ACCOUNT WHERE LOGIN_ACCOUNT_ID = ?", Long.class, moved)).isEqualTo(t);
        assertThat(jdbc.queryForObject("SELECT EXTERNAL_ACCOUNT_IDENTIFIER_VAL FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'KAKAO'", String.class, t)).isEqualTo(recent);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD IN ('EMAIL', 'NAVER')", Integer.class, s)).isZero();
    }

    private long login(long memberId, String type, LocalDateTime at) {
        String like = type.equals("EMAIL") ? "LOGIN_TYPE_CD = 'EMAIL'" : "LOGIN_TYPE_CD <> 'EMAIL'";
        return copy("MBR_LOGIN_ACCOUNT", like, with("MEMBER_ID", memberId, "LOGIN_TYPE_CD", type, "LAST_LOGIN_AT", at));
    }

    @Test
    @DisplayName("상품평: 작성한 것은 옮기고, 자기 글이 되는 도움돼요와 신고는 지우며, 두 계정이 함께 누른 것은 하나로 센다")
    void reviews() {
        long other = jdbc.queryForObject("SELECT REVIEW_ID FROM PRM_REVIEW WHERE MEMBER_ID IS NOT NULL ORDER BY REVIEW_ID LIMIT 1", Long.class);
        jdbc.update("DELETE FROM PRM_REVIEW_HELPFUL WHERE REVIEW_ID = ?", other);
        for (long m : new long[] {s, t})
            jdbc.update("INSERT INTO PRM_REVIEW_HELPFUL (REVIEW_ID, MEMBER_ID, REVIEW_GROUP_STYLE_ID, SALES_CHANNEL_CD, LAST_REACTED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " SELECT REVIEW_ID, ?, REVIEW_GROUP_STYLE_ID, 'PC', NOW(6), 'MEMBER', ? FROM PRM_REVIEW WHERE REVIEW_ID = ?", m, m, other);
        jdbc.update("UPDATE PRM_REVIEW SET HELPFUL_CNT = 2 WHERE REVIEW_ID = ?", other);
        merge();
        assertThat(jdbc.queryForList("SELECT MEMBER_ID FROM PRM_REVIEW_HELPFUL WHERE REVIEW_ID = ?", Long.class, other)).containsExactly(t);
        assertThat(jdbc.queryForObject("SELECT HELPFUL_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", Integer.class, other)).isEqualTo(1);
        // 이어서 그 글을 쓴 회원을 합치면 자기 글에 누른 것이 되어 사라진다
        long writer = jdbc.queryForObject("SELECT MEMBER_ID FROM PRM_REVIEW WHERE REVIEW_ID = ?", Long.class, other);
        long mine = member();
        jdbc.update("UPDATE PRM_REVIEW SET MEMBER_ID = ? WHERE REVIEW_ID = ?", mine, other);
        s = mine;
        assertThat(merge().movedReviewCnt).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_REVIEW_HELPFUL WHERE REVIEW_ID = ?", Integer.class, other)).isZero();
        assertThat(jdbc.queryForMap("SELECT MEMBER_ID, HELPFUL_CNT FROM PRM_REVIEW WHERE REVIEW_ID = ?", other)).containsEntry("MEMBER_ID", t).containsEntry("HELPFUL_CNT", 0);
        jdbc.update("UPDATE PRM_REVIEW SET MEMBER_ID = ? WHERE REVIEW_ID = ?", writer, other);
    }

    @Test
    @DisplayName("빠진 표: 회원 번호를 가진 표가 새로 생기면 실패한다. 병합에서 옮길지, 둘지, 막을지를 정하고 여기에 적는다")
    void everyTableIsDecided() {
        Set<String> decided = Set.of(
                "CLM_CLAIM", "CLM_INQUIRY", "CLM_PRODUCT_QNA", "DLV_SHIPMENT_REQUEST", "MBR_DELIVERY_ADDRESS", "MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT", "MBR_LOGIN_ACCOUNT",
                "MBR_PRODUCT_NOTIFICATION_REQUEST", "MBR_SANCTION", "MBR_WISHLIST_ITEM", "MBR_MEMBER_TAG", "ORD_CART", "ORD_ORDER", "PAY_DEPOSIT_LEDGER", "PAY_DEPOSIT_PAYOUT_REQUEST", "PAY_PAYMENT",
                "PAY_POINT_LEDGER", "PRM_MEMBER_COUPON", "PRM_REVIEW", "PRM_REVIEW_HELPFUL", "PRM_REVIEW_REPORT", "SYS_NOTIFICATION_SEND",      // 옮김
                "MBR_CONSENT", "MBR_DEVICE_SESSION", "MBR_MEMBER", "MBR_MEMBER_DETAIL", "MBR_MEMBER_ELIGIBILITY", "MBR_MEMBER_SETTING", "MBR_PREFERENCE", "SYS_AI_CONVERSATION", "SYS_AI_RUN",   // 합치거나 비움
                "MBR_ACCOUNT_MERGE_HIST", "MBR_EXTERNAL_IDENTITY_LOG", "MBR_JOIN_ATTRIBUTION", "MBR_MEMBER_GRADE_CHANGE_HIST", "PAY_RECONCILIATION_MISMATCH",
                "PRM_MEMBER_COUPON_HIST", "PRM_REVIEW_REWARD", "MBR_EMPLOYEE_ELIGIBILITY_TERMINATION", "SYS_PII_ARCHIVE",                                                                                    // 그때의 기록이라 옛 회원에 둠
                "MBR_LEGAL_GUARDIAN_CONSENT", "MBR_PROFILE_IMAGE", "MBR_SAVED_PAYMENT_METHOD");                                                 // 있으면 막음
        assertThat(jdbc.queryForList("SELECT DISTINCT TABLE_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME LIKE '%MEMBER\\_ID'", String.class))
                .allSatisfy(x -> assertThat(decided).contains(x));
    }

    @Test
    @DisplayName("이어진 병합: 가를 나에, 나를 다에 합치면 가의 적립금 일도 다에게 간다. 가에서 거짓 인증으로 끝난 임직원 자격은 다로 돌아가도 스스로 얻지 못한다")
    void chained() {
        jdbc.update("INSERT INTO MBR_EMPLOYEE_ELIGIBILITY_TERMINATION (MEMBER_ID, TERMINATION_REASON_CD, TERMINATION_STATUS_CD, EMPLOYEE_VERIFIED_AT, EMPLOYEE_REVERIFICATION_DUE_DT, TERMINATION_REASON_CN, EVIDENCE_CN,"
                + " DISCOUNT_BLOCKED_AT, REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT, DECIDED_BY_ADMIN_USER_ID, DECIDED_AT, TERMINATED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'FALSE_VERIFICATION', 'TERMINATED', '2026-01-01', '2027-01-01', '신고', '확인 기록', '2026-02-01', ?, '2026-02-01', ?, '2026-02-02', '2026-02-02', 'ADMIN', '7')", s, ASKER, APPROVER);
        merge();
        long first = s, middle = t;
        s = middle;
        t = member();
        merge();
        assertThat(view.survivorOf(first)).isEqualTo(t);
        assertThat(view.absorbedBy(t)).containsExactlyInAnyOrder(middle, first);
        assertThat(employees.wasRevoked(t)).isTrue();
        assertThat(employees.wasRevoked(member())).isFalse();
    }

    @Test
    @DisplayName("탈퇴와 제재가 자격 행을 고친다: 제재가 끝나면 제한 칸도 풀린다")
    void restrictionCache() {
        long id = sanction(s, "ORDER", "ACTIVE", LocalDateTime.now(clock).plusHours(1));
        sanctions.sync(s);
        assertThat(jdbc.queryForObject("SELECT ORDER_RESTRICTED_YN FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", String.class, s)).isEqualTo("Y");
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_END_AT = SANCTION_START_AT + INTERVAL 1 MINUTE WHERE SANCTION_ID = ?", id);
        assertThat(sanctions.membersToSync(0, 1000)).contains(s);
        sanctions.sync(s);
        assertThat(jdbc.queryForMap("SELECT ORDER_RESTRICTED_YN, NEXT_RESTRICTION_CHANGE_AT FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ?", s))
                .containsEntry("ORDER_RESTRICTED_YN", "N").containsEntry("NEXT_RESTRICTION_CHANGE_AT", null);
    }
}
