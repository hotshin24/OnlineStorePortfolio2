package com.shop.member.taste;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.RowCopy;
import com.shop.member.taste.TasteService.Taste;
import com.shop.member.taste.TasteService.TasteItem;
import com.shop.system.service.CodeAdminService;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 회원 취향 점수 (3차, C-404 B, C-407 A). 켤 때 보일 글의 버전은 시험용이다. 끝나면 DB를 버린다 */
@SpringBootTest(properties = "shop.member.terms-versions.PURCHASE_PERSONALIZATION=" + TasteServiceTest.VER)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, TasteServiceTest.Derived.class})
@DirtiesContext
class TasteServiceTest {

    /** 구매 기록으로 만든 것을 가진 다른 모듈 */
    @org.springframework.boot.test.context.TestConfiguration
    static class Derived implements PersonalizationListener {
        final List<Long> cleared = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile boolean broken;
        @Override public void onDerivedDataCleared(long memberId, LocalDateTime now) {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            if (broken) throw new IllegalStateException("태그를 떼지 못함");
            cleared.add(memberId);
        }
    }

    @Autowired Derived derived;

    static final String VER = "2026-01-01";
    static final int COAT = 1, KNIT = 2;   // 본뜰 주문 상품: 코트 블랙, 니트 네이비
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);

    @Autowired JdbcTemplate jdbc;
    @Autowired TasteService taste;
    @Autowired TasteBatchService batch;
    @Autowired CodeAdminService codes;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    long m;

    @BeforeEach
    void member() { m = newMember(); }

    // ---------------------------------------------------------------- 준비

    private long newMember() {
        long id = RowCopy.copy(jdbc, SEQ, "MBR_MEMBER", "MEMBER_ID = 1", Map.of());
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }

    private long order(long memberId) {
        long k = SEQ.incrementAndGet();
        StringBuilder no = new StringBuilder("20261201-");
        for (int i = 0; i < 6; i++, k /= 8) no.append((char) ('2' + k % 8));
        return RowCopy.copy(jdbc, SEQ, "ORD_ORDER", "ORDER_ID = 1", Map.of("MEMBER_ID", memberId, "ORDER_NO", no.toString()));
    }

    /** @param returned 모두 돌려보냈는가. fault가 null이면 반품 신청 기록이 없는 옛 반품이다 */
    private long buy(long orderId, int like, int daysAgo, boolean returned, String fault) {
        LocalDateTime at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).minusDays(daysAgo).minusMinutes(1);
        int sn = jdbc.queryForObject("SELECT COUNT(*) + 1 FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Integer.class, orderId);
        String no = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId);
        long id = RowCopy.copy(jdbc, SEQ, "ORD_ORDER_ITEM", "ORDER_ITEM_ID = " + like, Map.of("ORDER_ID", orderId, "ORDER_ITEM_SN", sn, "ORDER_ITEM_NO", no + "-0" + sn, "ORDER_QTY", 1,
                "SKU_ID", like == COAT ? 1 : 4));
        Map<String, Object> d = new HashMap<>(Map.of("ORDER_ITEM_ID", id, "ORDER_QTY", 1, "CANCELED_QTY", 0, "RETURNED_QTY", returned ? 1 : 0, "DELIVERED_AT", at,
                "ORDER_ITEM_STATUS_CD", returned ? "RETURNED" : "PURCHASE_CONFIRMED"));
        d.put("PURCHASE_CONFIRMED_AT", returned ? null : at);
        d.put("PURCHASE_CONFIRMATION_METHOD_CD", returned ? null : "CUSTOMER");
        RowCopy.copy(jdbc, SEQ, "ORD_ORDER_ITEM_DETAIL", "ORDER_ITEM_ID = " + like, d);
        if (fault != null) {
            String c = "C20261118-" + String.format("%06d", SEQ.incrementAndGet() % 1_000_000);
            long claim = RowCopy.copy(jdbc, SEQ, "CLM_CLAIM", "CLAIM_ID = 1", Map.of("CLAIM_NO", c, "REQUEST_GROUP_NO", c, "ORDER_ID", orderId, "FAULT_PARTY_CD", fault));
            RowCopy.copy(jdbc, SEQ, "CLM_CLAIM_ITEM", "CLAIM_ITEM_ID = 1", Map.of("CLAIM_ID", claim, "ORDER_ITEM_ID", id));
        }
        return id;
    }

    /** 하루 한 번 작업이라 앞 시험의 실행을 지우고 돌린다 */
    private com.shop.batch.BatchRunRow calculate() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'MBR_PREFERENCE_CALCULATE')");
        return batch.calculate();
    }
    private void bought(int like, int... daysAgo) { for (int d : daysAgo) buy(order(m), like, d, false, null); }
    private Taste on() { return taste.personalize(m, true, VER, "PC", "127.0.0.1"); }
    private Taste off() { return taste.personalize(m, false, null, "PC", "127.0.0.1"); }
    private int rows(long memberId, String source) { return jdbc.queryForObject("SELECT COUNT(*) FROM MBR_PREFERENCE WHERE MEMBER_ID = ? AND PREFERENCE_SOURCE_CD = ?", Integer.class, memberId, source); }
    private static TasteItem item(Taste t, String key) {
        return t.items().stream().filter(i -> i.source().equals("INFERRED") && (key.equals(i.target().get("pathKey")) || key.equals(i.target().get("code")))).findFirst().orElse(null);
    }
    private static void score(TasteItem i, String expected) { assertThat(i.score()).isEqualByComparingTo(new BigDecimal(expected)); }
    private String path(int style) {
        return jdbc.queryForObject("SELECT k.PARENT_CATEGORY_PATH_KEY_VAL FROM PRD_STYLE s JOIN PRD_CATEGORY k ON k.CATEGORY_ID = s.CATEGORY_ID WHERE s.STYLE_ID = ?", String.class, style);
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("처음에는 꺼져 있다: 많이 산 회원도 켜기 전에는 점수가 없고 밤 작업도 건너뛴다. 가입 동의에 이 항목의 줄이 없다")
    void offByDefault() {
        bought(COAT, 1, 2, 3);
        calculate();
        assertThat(rows(m, "INFERRED")).isZero();
        assertThat(taste.forRanking(m)).satisfies(t -> { assertThat(t.enabledAt()).isNull(); assertThat(t.items()).isEmpty(); });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'PURCHASE_PERSONALIZATION'", Integer.class, m)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_SETTING WHERE MEMBER_ID IN (1, 2, 3) AND PERSONALIZATION_ENABLED_AT IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    @DisplayName("회원의 네 경우 (C-352 답의 시험 조건): 한 번도 켜지 않음, 켬, 거둠, 탈퇴. 켠 회원만 점수가 있고 밤 작업이 센다. 모두 오류 없이 읽힌다. 탈퇴한 회원은 켤 수 없고 새 줄도 생기지 않는다")
    void fourKinds() {
        long never = m, on = newMember(), revoked = newMember();
        for (long x : new long[] {never, on, revoked}) buy(order(x), COAT, 0, false, null);
        taste.personalize(on, true, VER, "PC", null);
        taste.personalize(revoked, true, VER, "PC", null);
        taste.personalize(revoked, false, null, "PC", null);
        long gone = RowCopy.copy(jdbc, SEQ, "MBR_MEMBER", "MEMBER_STATUS_CD = 'WITHDRAWN'", Map.of());   // 탈퇴가 끝나면 개인 설정 행이 없다
        calculate();

        for (long x : new long[] {never, revoked, gone}) {
            assertThat(taste.isOn(x)).isFalse();
            assertThat(taste.mine(x).enabledAt()).isNull();
            assertThat(taste.forRanking(x).items()).isEmpty();
            assertThat(tx.<Boolean>execute(s -> taste.lockIfOn(x))).isFalse();
            assertThat(taste.findOn(x - 1, 1)).doesNotContain(x);
            assertThat(rows(x, "INFERRED")).isZero();
        }
        assertThat(taste.isOn(on)).isTrue();
        assertThat(tx.<Boolean>execute(s -> taste.lockIfOn(on))).isTrue();
        assertThat(taste.forRanking(on).items()).isNotEmpty();
        assertThat(agreed(never)).isEmpty();
        assertThat(agreed(on)).containsExactly("Y");
        assertThat(agreed(revoked)).containsExactly("Y", "N");

        taste.personalize(never, false, null, "PC", null);   // 켜지 않은 것을 꺼도 거둠 기록이 생기지 않는다
        assertThat(agreed(never)).isEmpty();
        assertThatThrownBy(() -> taste.personalize(gone, true, VER, "PC", null)).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code().name()).isEqualTo("MEMBER_NOT_ACTIVE"));
        assertThat(agreed(gone)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_SETTING WHERE MEMBER_ID = ?", Integer.class, gone)).isZero();

        long never2 = newMember();
        tx.executeWithoutResult(s -> taste.onMerged(never, never2, LocalDateTime.now(clock)));   // 둘 다 켠 적이 없음
        assertThat(agreed(never2)).isEmpty();
        tx.executeWithoutResult(s -> taste.onMerged(revoked, on, LocalDateTime.now(clock)));   // 거둔 계정이 섞이면 꺼진다
        assertThat(taste.isOn(on)).isFalse();
        assertThat(agreed(on)).containsExactly("Y", "N");
    }

    private List<String> agreed(long x) {
        return jdbc.queryForList("SELECT AGREED_YN FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'PURCHASE_PERSONALIZATION' ORDER BY CONSENT_ID", String.class, x);
    }

    @Test
    @DisplayName("계산: 방금 4건은 66.67점, 7일 전 1건은 32.74점, 180일 전은 절반. 한 주문은 한 번만 세고 365일이 지난 것은 세지 않는다")
    void scores() {
        bought(COAT, 0, 0, 0, 0);
        bought(KNIT, 7, 400);
        Taste t = on();
        score(item(t, path(1)), "66.67");
        assertThat(item(t, path(1)).orderCnt()).isEqualTo(4);
        score(item(t, "BLACK"), "66.67");
        score(item(t, path(2)), "32.74");
        assertThat(item(t, path(2)).orderCnt()).as("400일 전 주문은 빠짐").isEqualTo(1);
        assertThat(t.ruleVer()).isNotNull();

        m = newMember();
        bought(COAT, 180, 180, 180, 180);
        score(item(on(), path(1)), "50.00");
    }

    @Test
    @DisplayName("반품: 마음이 바뀐 반품은 없던 일로 치고, 불량이나 오배송은 산 것으로 센다. 어느 쪽도 점수를 깎지 않는다")
    void returns() {
        bought(COAT, 0);
        buy(order(m), COAT, 0, true, "CUSTOMER");
        buy(order(m), COAT, 0, true, null);
        TasteItem i = item(on(), path(1));
        score(i, "33.33");
        assertThat(i.orderCnt()).isEqualTo(1);
        assertThat(i.returnExcludedOrderCnt()).isEqualTo(2);

        m = newMember();
        buy(order(m), KNIT, 0, true, "SELLER");
        buy(order(m), KNIT, 0, true, "CARRIER");
        score(item(on(), path(2)), "50.00");

        m = newMember();
        buy(order(m), KNIT, 0, true, "CUSTOMER");
        assertThat(on().items()).as("돌려보낸 것뿐이면 줄이 없다").isEmpty();
    }

    @Test
    @DisplayName("이력: 켬, 거둠, 다시 켬이 동의 기록에 한 줄씩 남고 지금 줄은 하나다. 두 번 켜도 한 번이다. 글의 버전이 다르면 켜지지 않는다")
    void history() {
        bought(COAT, 0);
        assertThatThrownBy(() -> taste.personalize(m, true, "2025-01-01", "PC", null)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.TASTE_TERMS_CHANGED));
        on();
        on();
        assertThat(off().enabledAt()).isNull();
        assertThat(rows(m, "INFERRED")).as("거두면 바로 지움").isZero();
        on();
        assertThat(jdbc.queryForList("SELECT CONCAT(AGREED_YN, ':', COALESCE(TERMS_VER, '-'), ':', CURRENT_YN) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'PURCHASE_PERSONALIZATION' ORDER BY CONSENT_ID", String.class, m))
                .containsExactly("Y:" + VER + ":N", "N:-:N", "Y:" + VER + ":Y");
    }

    @Test
    @DisplayName("처음부터 다시: 앞선 구매는 다시 켜도 세지 않고 직접 고른 관심은 남는다. 누를 때마다 변경 기록이 남는다")
    void reset() {
        bought(COAT, 1);
        on();
        taste.pick(m, List.of(), List.of("RED"));
        taste.reset(m);
        assertThat(rows(m, "INFERRED")).isZero();
        calculate();
        off();
        assertThat(on().items()).extracting(TasteItem::source).containsExactly("EXPLICIT");
        taste.reset(m);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_SETTING' AND TARGET_ROW_ID = ?", Integer.class, m)).isEqualTo(2);
    }

    @Test
    @DisplayName("고르기: 분류와 컬러를 통째로 바꾼다. 소분류나 멀티 컬러는 고를 수 없다. 상품 찾기에는 켠 때만, 같은 대상은 높은 것 하나만 준다")
    void picks() {
        long coat = jdbc.queryForObject("SELECT CATEGORY_ID FROM PRD_CATEGORY WHERE CATEGORY_PATH_KEY_VAL = ?", Long.class, path(1));
        bought(COAT, 0);
        taste.pick(m, List.of(coat), List.of("RED", "NAVY"));
        assertThat(taste.pick(m, List.of(coat), List.of("RED")).items()).hasSize(2);
        assertThat(taste.forRanking(m).items()).as("꺼져 있으면 고른 것도 쓰지 않음").isEmpty();
        assertThat(on().items()).hasSize(4);
        List<TasteItem> r = taste.forRanking(m).items();
        assertThat(r).hasSize(3);
        assertThat(r.stream().filter(i -> path(1).equals(i.target().get("pathKey"))).toList()).singleElement().satisfies(i -> score(i, "80"));
        long small = jdbc.queryForObject("SELECT CATEGORY_ID FROM PRD_STYLE WHERE STYLE_ID = 1", Long.class);
        for (Runnable bad : List.<Runnable>of(() -> taste.pick(m, List.of(small), List.of()), () -> taste.pick(m, List.of(), List.of("MULTI")), () -> taste.pick(m, List.of(), List.of("GOLD"))))
            assertThatThrownBy(bad::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
        assertThat(rows(m, "EXPLICIT")).as("거절되면 고른 것이 그대로").isEqualTo(2);
    }

    @Test
    @DisplayName("동시성: 거두기와 밤 계산이 겹쳐도 거둔 뒤에는 점수가 한 줄도 없다. 두 번 동시에 켜도 동의는 한 줄이다")
    void offWhileCalculating() {
        bought(COAT, 1, 2);
        for (int i = 0; i < 15; i++) {
            CompletableFuture.allOf(CompletableFuture.runAsync(this::on), CompletableFuture.runAsync(this::on)).join();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'PURCHASE_PERSONALIZATION' AND AGREED_YN = 'Y'", Integer.class, m)).isEqualTo(i + 1);
            CompletableFuture<Boolean> night = CompletableFuture.supplyAsync(() -> taste.recalculate(m));
            CompletableFuture<Void> off = CompletableFuture.runAsync(this::off);
            CompletableFuture<Boolean> again = CompletableFuture.supplyAsync(() -> taste.recalculate(m));
            CompletableFuture.allOf(night, off, again).join();
            assertThat(rows(m, "INFERRED")).as("%d번째", i).isZero();
        }
        on();
        for (int i = 0; i < 10; i++) {
            CompletableFuture.allOf(CompletableFuture.runAsync(() -> taste.reset(m)), CompletableFuture.supplyAsync(() -> taste.recalculate(m))).join();
            assertThat(rows(m, "INFERRED")).as("초기화 %d번째", i).isZero();
        }
    }

    @Test
    @DisplayName("밤 작업: 켠 회원을 다시 계산하고, 탈퇴하면 줄이 남지 않는다. 기준을 바꾸면 규칙 버전이 오른다")
    // 근거: C34-004 5항·33번 C33-026(변경 사유 필수 계약) — 정책 변경 요청에 변경 사유를 남긴다.
    void nightly() {
        on();
        assertThat(rows(m, "INFERRED")).isZero();
        bought(COAT, 0);
        String before = taste.mine(m).ruleVer();
        assertThat(before).isNull();
        assertThat(calculate().batchRunStatusCd).isEqualTo("SUCCEEDED");
        int v1 = Integer.parseInt(taste.mine(m).ruleVer());

        Map<String, Object> p = jdbc.queryForMap("SELECT CODE_ID, ROW_VER FROM SYS_CODE WHERE CODE_GROUP_CD = 'MEMBER_POLICY' AND CODE_CD = 'PREFERENCE_HALF_SCORE_ORDER_COUNT'");
        codes.updatePolicy(((Number) p.get("CODE_ID")).longValue(), Map.of("value", "1", "rowVer", p.get("ROW_VER"), "reason", "취향 반감 주문 수 시험 기준 적용"));
        taste.recalculate(m);
        assertThat(Integer.parseInt(taste.mine(m).ruleVer())).isEqualTo(v1 + 1);
        score(item(taste.mine(m), path(1)), "50.00");
        codes.updatePolicy(((Number) p.get("CODE_ID")).longValue(), Map.of("value", "2", "rowVer", ((Number) p.get("ROW_VER")).intValue() + 1, "reason", "취향 반감 주문 수 시험 기준 복원"));

        tx.executeWithoutResult(s -> taste.onWithdrawn(m, LocalDateTime.now(clock)));
        assertThat(rows(m, "INFERRED")).isZero();
    }

    @Test
    @DisplayName("함께 지우기: 끄거나 초기화하면 다른 모듈의 것도 지운다. 지우지 못하면 끄기도 되지 않는다. 만드는 중이면 끄기가 기다린다. 탈퇴를 기다리는 회원의 점수는 쓰지 않는다")
    void clearsDerived() throws Exception {
        buy(order(m), COAT, 1, false, null);
        taste.personalize(m, true, VER, "PC", null);
        assertThat(taste.findOn(m - 1, 1)).containsExactly(m);
        assertThat(taste.isOn(m)).isTrue();
        derived.broken = true;
        assertThatThrownBy(() -> taste.personalize(m, false, null, "PC", null)).hasMessage("태그를 떼지 못함");
        derived.broken = false;
        assertThat(taste.forRanking(m).items()).as("끄지 못했으니 그대로").isNotEmpty();
        CompletableFuture<Void> off = tx.execute(s -> {
            assertThat(taste.lockIfOn(m)).isTrue();
            CompletableFuture<Void> f = CompletableFuture.runAsync(() -> taste.personalize(m, false, null, "PC", null));
            assertThatThrownBy(() -> f.get(1, java.util.concurrent.TimeUnit.SECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
            return f;
        });
        off.get(20, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(derived.cleared).contains(m);
        assertThat(tx.<Boolean>execute(s -> taste.lockIfOn(m))).isFalse();
        assertThatThrownBy(() -> taste.lockIfOn(m)).isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);

        taste.personalize(m, true, VER, "PC", null);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_REQUESTED_AT = NOW(6), WITHDRAWAL_SCHEDULED_AT = NOW(6) + INTERVAL 7 DAY, WITHDRAWAL_TYPE_CD = 'SELF' WHERE MEMBER_ID = ?", m);
        assertThat(taste.forRanking(m).items()).isEmpty();
        assertThat(taste.findOn(m - 1, 1)).doesNotContain(m);
        assertThat(taste.isOn(m)).isFalse();
    }

    @Test
    @DisplayName("병합: 두 계정이 모두 켠 때만 켜진 채로 합친 구매로 계산한다. 한쪽이 켜지 않았으면 꺼지고 거둠이 남는다. 고른 관심은 옮긴다")
    void merged() {
        long s = m, t = newMember();
        bought(COAT, 0);
        on();
        taste.pick(s, List.of(), List.of("RED", "BLUE"));
        taste.personalize(t, true, VER, "PC", null);
        taste.pick(t, List.of(), List.of("RED"));
        jdbc.update("UPDATE ORD_ORDER SET MEMBER_ID = ? WHERE MEMBER_ID = ?", t, s);
        tx.executeWithoutResult(x -> taste.onMerged(s, t, LocalDateTime.now(clock)));
        assertThat(rows(s, "EXPLICIT") + rows(s, "INFERRED")).isZero();
        assertThat(rows(t, "EXPLICIT")).isEqualTo(2);
        score(item(taste.mine(t), path(1)), "33.33");

        long never = newMember();
        tx.executeWithoutResult(x -> taste.onMerged(never, t, LocalDateTime.now(clock)));
        assertThat(taste.mine(t).enabledAt()).isNull();
        assertThat(rows(t, "INFERRED")).isZero();
        assertThat(jdbc.queryForObject("SELECT CONCAT(AGREED_YN, CONSENT_PATH_CD) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'PURCHASE_PERSONALIZATION' AND CURRENT_YN = 'Y'", String.class, t)).isEqualTo("NMERGE");
    }

    @Test
    @DisplayName("쓰임: 가격, 할인, 쿠폰, 주문, 결제를 정하는 코드는 취향 표를 읽지 않는다")
    void onlyForOrder() throws Exception {
        try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
            List<String> users = files.filter(f -> f.toString().endsWith(".java") || f.toString().endsWith(".xml")).filter(f -> {
                try {
                    String s = Files.readString(f);
                    return s.contains("MBR_PREFERENCE") || s.contains("member.taste");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }).map(f -> f.toString().replace('\\', '/')).filter(f -> !f.contains("/member/taste/") && !f.contains("/com/shop/ai/")).map(f -> f.substring(f.lastIndexOf('/') + 1)).sorted().toList();
            assertThat(users).containsExactly("MeTasteController.java", "MergeMapper.xml", "TasteMapper.xml");
        }
    }
}
