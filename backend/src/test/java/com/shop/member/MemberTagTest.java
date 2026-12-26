package com.shop.member;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.member.service.ConsentService;
import com.shop.member.service.ConsentService.Change;
import com.shop.member.service.MemberWithdrawalListener;
import com.shop.member.tag.MemberTagJob;
import com.shop.common.web.BusinessException;
import com.shop.member.tag.TagAdminService;
import com.shop.member.tag.TagAdminService.AssignInput;
import com.shop.member.tag.TagAdminService.Input;
import com.shop.member.tag.TagAdminService.StopInput;
import com.shop.member.tag.TagRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 회원 태그: 맞춤 기획전 동의, 동의를 거두거나 탈퇴할 때 떼기, 밤 작업 MBR_TAG_APPLY (회원 C-401 A, C-408 A).
 * 회원 1은 구매를 확정한 아우터 주문이 1건 있다(테스트 데이터 주문 1). 태그 1은 아우터 관심, 태그 2는 손으로 붙이는 응대 태그.
 */
@SpringBootTest(properties = {"shop.member.terms-versions.PERSONALIZED_EXHIBITION=2026-12-25", "shop.batch.scheduling.enabled=false"})
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class MemberTagTest {

    static final String ITEM = "PERSONALIZED_EXHIBITION";

    @Autowired JdbcTemplate jdbc;
    @Autowired ConsentService consents;
    @Autowired MemberTagJob job;
    @Autowired com.shop.member.tag.MemberTagCleaner cleaner;
    @Autowired TagAdminService admin;
    @Autowired ObjectProvider<MemberWithdrawalListener> withdrawals;
    @Autowired PlatformTransactionManager tm;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM MBR_MEMBER_TAG");
        jdbc.update("DELETE FROM MBR_CONSENT WHERE CONSENT_ITEM_CD = ?", ITEM);
        jdbc.update("UPDATE SYS_BATCH_JOB SET ONCE_PER_BASE_DATE_YN = 'N' WHERE JOB_CD = 'MBR_TAG_APPLY'");
        jdbc.update("UPDATE MBR_TAG SET USE_YN = 'Y', STOP_REASON_CN = NULL, DEFAULT_VALID_DAY_CNT = 180, ASSIGNMENT_RULE_VER = 1 WHERE TAG_ID = 1");
        rule("{\"days\":365,\"categoryPath\":\"OUTER\",\"orderCnt\":1}");
    }

    // ---------------------------------------------------------------- 동의

    @Test
    @DisplayName("동의는 처음에 꺼져 있고, 켜면 글의 버전과 때가 남는다. 개인화나 광고 수신을 건드리지 않는다")
    void consentIsSeparate() {
        assertThat(consents.list(1).stream().filter(v -> v.item().equals(ITEM)).findFirst().orElseThrow().agreed()).isFalse();
        List<Map<String, Object>> others = others();
        for (String seen : new String[]{null, "2026-12-01"})
            code(() -> consents.change(1, List.of(new Change(ITEM, true, null, seen)), "PC", null), "CONSENT_TERMS_CHANGED");
        agree(true);
        Map<String, Object> row = jdbc.queryForMap("SELECT AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT FROM MBR_CONSENT WHERE MEMBER_ID = 1 AND CONSENT_ITEM_CD = ? AND CURRENT_YN = 'Y'", ITEM);
        assertThat(row).containsEntry("AGREED_YN", "Y").containsEntry("TERMS_VER", "2026-12-25");
        assertThat(row.get("CONSENT_CHANGED_AT")).isNotNull();
        agree(false);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = 1 AND CONSENT_ITEM_CD = ?", Integer.class, ITEM)).as("켠 것과 거둔 것이 모두 남는다").isEqualTo(2);
        assertThat(others()).isEqualTo(others);
    }

    // ---------------------------------------------------------------- 붙이기와 떼기

    @Test
    @DisplayName("동의한 회원에게만 붙고, 근거에 조건 버전과 주문 수가 남는다. 다시 돌려도 하나뿐이다")
    void assignsOnlyWithConsent() {
        ok(job.apply());
        assertThat(open()).as("동의하지 않은 회원").isZero();

        agree(true);
        ok(job.apply());
        Map<String, Object> t = jdbc.queryForMap("SELECT * FROM MBR_MEMBER_TAG WHERE MEMBER_ID = 1 AND RELEASED_AT IS NULL");
        assertThat(t).containsEntry("TAG_ASSIGNMENT_METHOD_CD", "RULE").containsEntry("ASSIGNMENT_RULE_VER", 1);
        assertThat(t.get("ASSIGNMENT_BASIS_JSON").toString()).contains("\"orderCnt\": 1").contains("\"from\"").doesNotContain("20261110-K7Q2MA");
        assertThat(t.get("ASSIGNMENT_BATCH_RUN_ID")).isNotNull();
        assertThat(t.get("VALID_UNTIL_AT")).isNotNull();

        ok(job.apply());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG WHERE MEMBER_ID = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("동의를 거두면 그 자리에서 떨어진다. 손으로 붙인 태그는 남고, 다른 동의를 바꾸는 것으로는 떨어지지 않는다")
    void revokingReleasesAtOnce() {
        agree(true);
        ok(job.apply());
        manual();
        consents.change(1, List.of(new Change("ADVERTISING_EMAIL", !agreed("ADVERTISING_EMAIL"), null)), "PC", null);
        assertThat(open()).isEqualTo(1);

        agree(false);
        assertThat(jdbc.queryForObject("SELECT TAG_RELEASE_REASON_CD FROM MBR_MEMBER_TAG WHERE MEMBER_ID = 1 AND TAG_ID = 1", String.class)).isEqualTo("PERSONALIZATION_OFF");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG WHERE MEMBER_ID = 1 AND TAG_ID = 2 AND RELEASED_AT IS NULL", Integer.class)).isEqualTo(1);
        ok(job.apply());
        assertThat(open()).as("밤 작업이 다시 붙이지 않는다").isZero();
    }

    @Test
    @DisplayName("조건에서 벗어남, 조건 바뀜, 태그 멈춤, 기한 지남을 까닭과 함께 뗀다")
    void releaseReasons() {
        agree(true);
        ok(job.apply());
        rule("{\"days\":365,\"categoryPath\":\"OUTER\",\"orderCnt\":5}");
        ok(job.apply());
        assertThat(lastReason()).isEqualTo("CONDITION_UNMET");

        rule("{\"days\":365,\"categoryPath\":\"OUTER\",\"orderCnt\":1}");
        ok(job.apply());
        rule("{\"days\":365,\"categoryPath\":\"SHOES\",\"orderCnt\":1}");
        jdbc.update("UPDATE MBR_TAG SET ASSIGNMENT_RULE_VER = 2 WHERE TAG_ID = 1");
        ok(job.apply());
        assertThat(lastReason()).isEqualTo("RULE_CHANGED");

        rule("{\"days\":365,\"categoryPath\":\"OUTER\",\"orderCnt\":1}");
        ok(job.apply());
        jdbc.update("UPDATE MBR_TAG SET USE_YN = 'N', STOP_REASON_CN = '기준을 다시 정함' WHERE TAG_ID = 1");
        ok(job.apply());
        assertThat(lastReason()).isEqualTo("TAG_STOPPED");
        assertThat(open()).isZero();

        jdbc.update("UPDATE MBR_TAG SET USE_YN = 'Y', STOP_REASON_CN = NULL WHERE TAG_ID = 1");
        ok(job.apply());
        jdbc.update("UPDATE MBR_MEMBER_TAG SET ASSIGNED_AT = NOW(6) - INTERVAL 10 DAY, VALID_UNTIL_AT = NOW(6) - INTERVAL 1 DAY WHERE RELEASED_AT IS NULL");
        rule("{\"days\":365,\"categoryPath\":\"OUTER\",\"orderCnt\":5}");
        ok(job.apply());
        assertThat(lastReason()).isEqualTo("EXPIRED");
    }

    @Test
    @DisplayName("조건이 보는 기간은 정책값을 넘지 못하고, 확정하지 않은 주문은 세지 않는다. 분류 이름이 앞부분만 같은 것은 다른 분류다")
    void onlyConfirmedAndWithinLimit() {
        agree(true);
        rule("{\"days\":365,\"categoryPath\":\"OUTE\",\"orderCnt\":1}");
        ok(job.apply());
        assertThat(open()).isZero();
        rule("{\"days\":36500,\"categoryPath\":\"OUTER\",\"orderCnt\":1}");
        LocalDateTime at = jdbc.queryForObject("SELECT PURCHASE_CONFIRMED_AT FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = 1", LocalDateTime.class);
        try {
            jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET PURCHASE_CONFIRMED_AT = ? WHERE ORDER_ITEM_ID = 1", LocalDateTime.now().minusDays(400));
            ok(job.apply());
            assertThat(open()).as("400일 전 확정은 최대 365일 밖").isZero();
        } finally {
            jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET PURCHASE_CONFIRMED_AT = ? WHERE ORDER_ITEM_ID = 1", at);
        }
    }

    @Test
    @DisplayName("쓸 수 없는 재료가 든 조건은 실패로 남고, 붙이지도 떼지도 않는다")
    void forbiddenMaterials() {
        for (String bad : List.of("{\"days\":30,\"orderCnt\":1,\"amount\":500000}", "{\"days\":30,\"orderCnt\":1,\"gender\":\"FEMALE\"}", "{\"days\":30,\"orderCnt\":1,\"returnCnt\":3}",
                "{\"days\":30}", "{\"days\":\"30\",\"orderCnt\":1}", "{\"days\":0,\"orderCnt\":1}", "[]", "x"))
            assertThatThrownBy(() -> TagRule.parse(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        agree(true);
        ok(job.apply());
        rule("{\"days\":365,\"orderCnt\":1,\"amount\":500000}");
        BatchRunRow r = job.apply();
        assertThat(jdbc.queryForObject("SELECT FAILURE_CNT FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", Integer.class, r.batchRunId)).isEqualTo(1);
        assertThat(open()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 탈퇴와 보관

    @Test
    @DisplayName("탈퇴가 확정되면 손으로 붙인 것과 뗀 기록까지 모두 지운다")
    void withdrawalDeletesAll() {
        agree(true);
        ok(job.apply());
        manual();
        agree(false);
        new TransactionTemplate(tm).executeWithoutResult(s -> {
            withdrawals.orderedStream().filter(l -> l.getClass().getName().contains("MemberTagCleaner")).forEach(l -> l.onWithdrawn(1, LocalDateTime.now()));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG WHERE MEMBER_ID = 1", Integer.class)).isZero();
            s.setRollbackOnly();
        });
    }

    @Test
    @DisplayName("계정을 합치면 손으로 붙인 것은 기록까지 옮기고 겹치면 하나만 남긴다. 조건으로 붙은 것은 옮기지 않고, 남는 계정의 동의가 꺼졌으면 거기서도 뗀다")
    void merge() {
        long source = 2, target = 1;
        for (long m : new long[]{source, target}) {
            jdbc.update("INSERT INTO MBR_MEMBER_TAG (MEMBER_ID, TAG_ID, TAG_ASSIGNMENT_METHOD_CD, ASSIGNED_AT, ASSIGNMENT_RULE_VER, ASSIGNMENT_BASIS_JSON, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 1, 'RULE', NOW(6), 1, '{}', 'BATCH', 'MBR_TAG_APPLY')", m);
            jdbc.update("INSERT INTO MBR_MEMBER_TAG (MEMBER_ID, TAG_ID, TAG_ASSIGNMENT_METHOD_CD, ASSIGNED_AT, ASSIGNED_BY_ADMIN_USER_ID, ASSIGNMENT_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 2, 'MANUAL', NOW(6) - INTERVAL 1 DAY, 7, '전담 상담', 'ADMIN', '7')", m);
        }
        agree(true);
        assertThat(merge(source, target)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG WHERE MEMBER_ID = ?", Integer.class, source)).isZero();
        assertThat(jdbc.queryForList("SELECT CONCAT(TAG_ID, '/', COALESCE(TAG_RELEASE_REASON_CD, 'OPEN')) FROM MBR_MEMBER_TAG WHERE MEMBER_ID = ?", String.class, target))
                .containsExactlyInAnyOrder("1/OPEN", "2/OPEN", "2/ACCOUNT_MERGED");

        jdbc.update("UPDATE MBR_CONSENT SET AGREED_YN = 'N', TERMS_VER = NULL WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = ? AND CURRENT_YN = 'Y'", target, ITEM);   // 한쪽만 켰으면 병합이 끈다
        merge(source, target);
        assertThat(jdbc.queryForObject("SELECT TAG_RELEASE_REASON_CD FROM MBR_MEMBER_TAG WHERE MEMBER_ID = ? AND TAG_ID = 1", String.class, target)).isEqualTo("PERSONALIZATION_OFF");
    }

    private int merge(long source, long target) { return new TransactionTemplate(tm).execute(s -> cleaner.merge(source, target, LocalDateTime.now())); }

    @Test
    @DisplayName("뗀 지 1년이 지난 행만 지운다")
    void purge() {
        manual();
        manual();
        List<Long> ids = jdbc.queryForList("SELECT MEMBER_TAG_ID FROM MBR_MEMBER_TAG ORDER BY 1", Long.class);
        old(ids.get(0), 366);
        ok(job.apply());
        assertThat(jdbc.queryForList("SELECT MEMBER_TAG_ID FROM MBR_MEMBER_TAG", Long.class)).containsExactly(ids.get(1));
    }

    // ---------------------------------------------------------------- 겹칠 때

    @Test
    @DisplayName("동의를 거두는 중에 밤 작업이 그 회원에 닿으면 기다렸다가 붙이지 않는다")
    void revokeWhileJobRuns() throws Exception {
        agree(true);
        CompletableFuture<BatchRunRow>[] run = new CompletableFuture[1];
        new TransactionTemplate(tm).executeWithoutResult(s -> {
            agree(false);
            run[0] = CompletableFuture.supplyAsync(job::apply);
            sleep(1500);
            assertThat(run[0]).as("회원 행에서 기다린다").isNotDone();
        });
        ok(run[0].get(60, TimeUnit.SECONDS));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG", Integer.class)).isZero();
    }

    @Test
    @DisplayName("밤 작업과 거두기가 어느 차례로 겹쳐도 끝나면 열린 태그가 없다")
    void revokeAndJobTogether() throws Exception {
        for (int i = 0; i < 10; i++) {
            agree(true);
            CompletableFuture<BatchRunRow> run = CompletableFuture.supplyAsync(job::apply);
            sleep(i * 7L);
            agree(false);
            ok(run.get(60, TimeUnit.SECONDS));
            assertThat(open()).as("%d번째", i).isZero();
        }
    }

    // ---------------------------------------------------------------- 관리자

    @Test
    @DisplayName("구매 관심은 조건이 있어야 만들고 손으로 붙이지 못한다. 조건을 고치면 버전이 오르고 앞의 조건이 변경 기록에 남는다")
    void purchaseInterestOnlyByRule() {
        String cd = "T" + System.nanoTime();
        code(() -> admin.create(new Input(cd, "니트 관심", "PURCHASE_INTEREST", "니트를 자주 산 회원", null, null, null, null), 7), "INVALID_REQUEST");
        code(() -> admin.create(new Input(cd, "니트 관심", "PURCHASE_INTEREST", "니트를 자주 산 회원", json("{\"days\":366,\"orderCnt\":1}"), null, null, null), 7), "INVALID_REQUEST");
        code(() -> admin.create(new Input(cd, "니트 관심", "PURCHASE_INTEREST", "니트를 자주 산 회원", json("{\"days\":30,\"orderCnt\":1,\"amount\":1}"), null, null, null), 7), "INVALID_REQUEST");
        code(() -> admin.create(new Input(cd, "니트 관심", "PURCHASE_INTEREST", "니트를 자주 산 회원", json("{\"days\":30,\"orderCnt\":1,\"categoryPath\":\"NOWHERE\"}"), null, null, null), 7), "INVALID_REQUEST");
        long id = admin.create(new Input(cd, "니트 관심", "PURCHASE_INTEREST", "니트를 자주 산 회원", json("{\"days\":30,\"orderCnt\":1}"), null, 7L, null), 7);
        code(() -> admin.create(new Input(cd, "또", "SERVICE", "같은 코드", null, null, null, null), 7), "MEMBER_TAG_CODE_DUPLICATE");
        code(() -> admin.assign(memberNo(), new AssignInput(id, "붙여 봄"), 7), "MEMBER_TAG_NOT_ASSIGNABLE");

        admin.update(id, new Input(null, "니트 관심", null, "니트를 자주 산 회원", json("{\"orderCnt\":1,\"days\":30}"), 90, 7L, 0L), 7);
        assertThat(admin.tag(id).assignmentRuleVer).as("이름의 차례만 바뀐 것은 같은 조건").isEqualTo(1);
        admin.update(id, new Input(null, "니트 관심", null, "니트를 자주 산 회원", json("{\"days\":60,\"orderCnt\":2}"), 90, 7L, 1L), 7);
        assertThat(admin.tag(id).assignmentRuleVer).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT BEFORE_VALUE_JSON FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_TAG' AND TARGET_ROW_ID = ?", String.class, id)).contains("30");
        code(() -> admin.update(id, new Input(null, "늦은 저장", null, "앞의 화면", json("{\"days\":60,\"orderCnt\":2}"), null, null, 1L), 7), "MASTER_CHANGED");
        code(() -> admin.update(id, new Input(null, "니트 관심", "CAMPAIGN", "유형 바꾸기", json("{\"days\":60,\"orderCnt\":2}"), 90, null, 2L), 7), "INVALID_REQUEST");
    }

    @Test
    @DisplayName("손으로 붙이기와 떼기: 사유와 관리자가 남고, 두 번 붙지 않고, 멈춘 태그와 조건 태그는 거절한다")
    void manualAssign() {
        code(() -> admin.assign(memberNo(), new AssignInput(2L, " "), 7), "INVALID_REQUEST");
        long id = admin.assign(memberNo(), new AssignInput(2L, "수선 문의를 이어서 받기로 함"), 7);
        code(() -> admin.assign(memberNo(), new AssignInput(2L, "한 번 더"), 7), "MEMBER_TAG_ALREADY_ASSIGNED");
        admin.release(memberNo(), id, 7);
        code(() -> admin.release(memberNo(), id, 7), "MASTER_CHANGED");
        assertThat(admin.assignments(memberNo())).singleElement().satisfies(a -> {
            assertThat(a.tagReleaseReasonCd).isEqualTo("ADMIN");
            assertThat(a.assignmentReasonCn).isEqualTo("수선 문의를 이어서 받기로 함");
            assertThat(a.releasedByAdminUserNm).isNotBlank();
        });
        admin.stop(2, new StopInput("쓰지 않음", admin.tag(2).rowVer), 7);
        try {
            code(() -> admin.assign(memberNo(), new AssignInput(2L, "멈춘 태그"), 7), "MEMBER_TAG_NOT_ASSIGNABLE");
        } finally {
            admin.resume(2, admin.tag(2).rowVer, 7);
        }
        agree(true);
        ok(job.apply());
        long rule = jdbc.queryForObject("SELECT MEMBER_TAG_ID FROM MBR_MEMBER_TAG WHERE TAG_ID = 1", Long.class);
        code(() -> admin.release(memberNo(), rule, 7), "MEMBER_TAG_NOT_ASSIGNABLE");
    }

    @Test
    @DisplayName("두 관리자가 함께 붙이면 하나만 붙고, 다른 하나는 이미 붙어 있다고 듣는다")
    void assignTogether() {
        List<CompletableFuture<String>> two = List.of(attempt(), attempt());
        assertThat(two.stream().map(CompletableFuture::join)).containsExactlyInAnyOrder("ok", "MEMBER_TAG_ALREADY_ASSIGNED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG WHERE TAG_ID = 2", Integer.class)).isEqualTo(1);
    }

    private CompletableFuture<String> attempt() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                admin.assign(memberNo(), new AssignInput(2L, "함께 누름"), 7);
                return "ok";
            } catch (BusinessException e) {
                return e.code().name();
            }
        });
    }

    // ---------------------------------------------------------------- 도우미

    private String memberNo() { return jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = 1", String.class); }

    private static JsonNode json(String s) { return JsonMapper.builder().build().readTree(s); }

    private static void code(org.assertj.core.api.ThrowableAssert.ThrowingCallable c, String code) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo(code));
    }

    private void agree(boolean yes) { consents.change(1, List.of(new Change(ITEM, yes, null, "2026-12-25")), "PC", null); }

    private boolean agreed(String item) { return consents.list(1).stream().anyMatch(v -> v.item().equals(item) && v.agreed()); }

    private List<Map<String, Object>> others() {
        return jdbc.queryForList("SELECT CONSENT_ID, CONSENT_ITEM_CD, AGREED_YN FROM MBR_CONSENT WHERE MEMBER_ID = 1 AND CONSENT_ITEM_CD <> ? AND CURRENT_YN = 'Y' ORDER BY CONSENT_ID", ITEM);
    }

    private void rule(String json) { jdbc.update("UPDATE MBR_TAG SET ASSIGNMENT_RULE_JSON = ? WHERE TAG_ID = 1", json); }

    private int open() { return jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_TAG WHERE MEMBER_ID = 1 AND TAG_ID = 1 AND RELEASED_AT IS NULL", Integer.class); }

    private String lastReason() { return jdbc.queryForObject("SELECT TAG_RELEASE_REASON_CD FROM MBR_MEMBER_TAG ORDER BY MEMBER_TAG_ID DESC LIMIT 1", String.class); }

    /** 손으로 붙인 응대 태그. 앞의 것이 열려 있으면 먼저 뗀다 */
    private void manual() {
        jdbc.update("UPDATE MBR_MEMBER_TAG SET RELEASED_AT = NOW(6), TAG_RELEASE_REASON_CD = 'ADMIN', RELEASED_BY_ADMIN_USER_ID = 7 WHERE TAG_ID = 2 AND RELEASED_AT IS NULL");
        jdbc.update("INSERT INTO MBR_MEMBER_TAG (MEMBER_ID, TAG_ID, TAG_ASSIGNMENT_METHOD_CD, ASSIGNED_AT, ASSIGNED_BY_ADMIN_USER_ID, ASSIGNMENT_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, 2, 'MANUAL', NOW(6), 7, '수선 문의를 이어서 받기로 함', 'ADMIN', '7')");
    }

    private void old(long id, int days) {
        jdbc.update("UPDATE MBR_MEMBER_TAG SET ASSIGNED_AT = NOW(6) - INTERVAL ? DAY, RELEASED_AT = NOW(6) - INTERVAL ? DAY WHERE MEMBER_TAG_ID = ?", days + 1, days, id);
    }

    private static void ok(BatchRunRow r) { assertThat(r.batchRunStatusCd).as("%s", r.errorSummaryCn).isEqualTo("SUCCEEDED"); }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); }
    }
}
