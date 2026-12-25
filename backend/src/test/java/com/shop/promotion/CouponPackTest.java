package com.shop.promotion;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.domain.PackRows.Candidate;
import com.shop.promotion.domain.PackRows.Item;
import com.shop.promotion.service.CouponIssueService;
import com.shop.promotion.service.CouponPackBatchService;
import com.shop.promotion.service.CouponPackService;
import com.shop.promotion.service.CouponPackService.Detail;
import com.shop.promotion.service.CouponPackService.ItemInput;
import com.shop.promotion.service.CouponPackService.PackInput;
import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.service.DiscountPolicyService.PolicyInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 쿠폰팩 관리와 발급 배치 (확정설계 12장, 13장). 회원 1은 PLATINUM, 2·3 정상, 4 탈퇴 유예. 관리자 7 등록, 1 확인 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CouponPolicyTest.Config.class})
class CouponPackTest {

    static final long MD = 7, OTHER = 1;
    static final LocalDate DAY = LocalDate.of(2026, 12, 6);

    @Autowired JdbcTemplate jdbc;
    @Autowired CouponPolicyTest.MovableClock clock;
    @Autowired CouponPackService packs;
    @Autowired CouponPackBatchService batch;
    @Autowired CouponIssueService issue;
    @Autowired DiscountPolicyService policies;

    long maxPack, maxPolicy, maxCoupon, maxLog, maxChange;
    boolean jobAdded;
    List<Map<String, Object>> members, grades;

    @BeforeEach
    void save() {
        clock.set(DAY.atTime(0, 30));
        maxPack = max("COUPON_PACK_ID", "PRM_COUPON_PACK");
        maxPolicy = max("DISCOUNT_POLICY_ID", "PRM_DISCOUNT_POLICY");
        maxCoupon = max("MEMBER_COUPON_ID", "PRM_MEMBER_COUPON");
        maxLog = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        members = jdbc.queryForList("SELECT MEMBER_ID, JOINED_AT, GRADE_ID, NEW_MEMBER_BENEFIT_RESTRICTION_END_DT FROM MBR_MEMBER");
        grades = jdbc.queryForList("SELECT GRADE_ID, GRADE_COUPON_PACK_ID FROM MBR_GRADE");
        jdbc.update("UPDATE PRM_COUPON_PACK SET USE_YN = 'N', STOP_REASON_CD = 'OPERATION_ENDED', STOPPED_AT = '2026-12-06' WHERE COUPON_PACK_ID = 1");   // 테스트 데이터의 팩은 쉬게 한다
        jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = '2025-01-01' WHERE MEMBER_ID <= 5");
        jobAdded = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_JOB WHERE JOB_CD = 'PRM_COUPON_PACK_ISSUE'", Integer.class) == 0;
        if (jobAdded) jdbc.update("INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT,"
                + " NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (9001, 'PRM_COUPON_PACK_ISSUE', '쿠폰팩 발급', '시험', 'PRM', 'APPLICATION', 'Y', 60, 10, '매일 00:30', 1440, 'N', 0, 'N', 'SYSTEM', 'TEST')");
        else jdbc.update("UPDATE SYS_BATCH_JOB SET ONCE_PER_BASE_DATE_YN = 'N' WHERE JOB_CD = 'PRM_COUPON_PACK_ISSUE'");
    }

    @AfterEach
    void clean() {
        for (var g : grades) jdbc.update("UPDATE MBR_GRADE SET GRADE_COUPON_PACK_ID = ? WHERE GRADE_ID = ?", g.get("GRADE_COUPON_PACK_ID"), g.get("GRADE_ID"));
        for (var m : members) jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = ?, GRADE_ID = ?, NEW_MEMBER_BENEFIT_RESTRICTION_END_DT = ? WHERE MEMBER_ID = ?",
                m.get("JOINED_AT"), m.get("GRADE_ID"), m.get("NEW_MEMBER_BENEFIT_RESTRICTION_END_DT"), m.get("MEMBER_ID"));
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("DELETE FROM PRM_COUPON_PACK_ITEM WHERE COUPON_PACK_ID > ?", maxPack);
        jdbc.update("DELETE FROM PRM_COUPON_PACK WHERE COUPON_PACK_ID > ?", maxPack);
        for (String t : List.of("PRM_DISCOUNT_POLICY_APPROVAL_HIST", "PRM_DISCOUNT_POLICY_TARGET", "PRM_DISCOUNT_POLICY_RULE", "PRM_DISCOUNT_POLICY"))
            jdbc.update("DELETE FROM " + t + " WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        jdbc.update("UPDATE PRM_COUPON_PACK SET USE_YN = 'Y', STOP_REASON_CD = NULL, STOPPED_AT = NULL WHERE COUPON_PACK_ID = 1");
        jdbc.update("UPDATE SYS_BATCH_JOB SET CURRENT_BATCH_RUN_ID = NULL, ONCE_PER_BASE_DATE_YN = 'Y' WHERE JOB_CD = 'PRM_COUPON_PACK_ISSUE'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'PRM_COUPON_PACK_ISSUE')");
        if (jobAdded) jdbc.update("DELETE FROM SYS_BATCH_JOB WHERE JOB_CD = 'PRM_COUPON_PACK_ISSUE'");
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
    }

    @Test
    @DisplayName("팩: 만들면 사용 전이고, 다른 관리자가 확인한 구성이 있어야 켜진다. 등록자는 확인하지 못하고 옛 화면의 확인은 거절된다")
    void verifyAndStart() {
        String coupon = policy("PACKA", 1000);
        Detail d = pack("JOIN");
        assertThat(d.pack().couponPackNo + d.pack().useYn + d.pack().stopReasonCd).isEqualTo("CPK26120002NPREPARING");
        assertError(() -> start(d, null), ErrorCode.COUPON_PACK_STATE);
        Item i = add(d, item(coupon, DAY, null, 2, 3)).items().getFirst();
        assertError(() -> verify(MD, d, i), ErrorCode.COUPON_PACK_STATE);
        // 확인하려는 사이 등록자가 장수를 고쳤다
        as(MD, () -> packs.updateItem(MD, no(d), i.couponPackItemId, i.rowVer, item(coupon, DAY, null, 1, 3), "127.0.0.1"));
        assertThatThrownBy(() -> verify(OTHER, d, i)).isInstanceOf(RowVersionConflictException.class);
        Item now = verify(OTHER, d, packs.detail(no(d)).items().getFirst()).items().getFirst();
        assertThat(now.verifiedRowVer).isEqualTo(now.rowVer);
        assertThat(now.verifiedByAdminNm).isNotBlank();
        assertThat(start(d, null).pack().useYn).isEqualTo("Y");
        // 발급 전이면 고칠 수 있고, 고치면 확인이 풀리고 고친 사람이 등록자
        Item again = as(OTHER, () -> packs.updateItem(OTHER, no(d), now.couponPackItemId, now.rowVer, item(coupon, DAY, null, 2, 3), "127.0.0.1")).items().getFirst();
        assertThat(again.verifiedAt).isNull();
        assertThat(again.registeredByAdminUserId).isEqualTo(OTHER);
        assertError(() -> verify(OTHER, d, again), ErrorCode.COUPON_PACK_STATE);
        assertThat(verify(MD, d, again).items().getFirst().verifiedAt).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM LIKE 'PRM_COUPON_PACK%'", Integer.class, maxLog)).isEqualTo(7);
    }

    @Test
    @DisplayName("구성: 기간이 겹치거나, 쿠폰이 아니거나, 1인 한도보다 많거나, 등급 월 팩의 날짜가 1일·말일이 아니면 거절. 멈춘 구성은 같은 날짜로 다시 넣을 수 있다")
    void itemRules() {
        String coupon = policy("PACKB", 1000), one = policy("PACKC", 1000, 1);
        String instant = as(MD, () -> policies.create(MD, new PolicyInput("INSTANT_DISCOUNT", "즉시", "즉시", null, "FIXED_AMOUNT", 1_000L, null, null, 0, now().plusHours(1),
                now().plusDays(3), true, true, null, false, false, false, null, null, null, null, null, null, null, null, 100_000L,
                List.of(new DiscountPolicyService.TargetInput("STYLE", "INCLUDE", 1, null)), null), "127.0.0.1")).policy().discountPolicyNo;
        Detail join = pack("JOIN"), month = pack("GRADE_MONTHLY");
        add(join, item(coupon, DAY, DAY.plusDays(9), 1, 0));
        assertError(() -> add(join, item(coupon, DAY.plusDays(9), null, 1, 0)), ErrorCode.COUPON_PACK_INVALID);   // 하루 겹침
        add(join, item(coupon, DAY.plusDays(10), null, 1, 0));
        assertError(() -> add(join, item(instant, DAY, null, 1, 0)), ErrorCode.COUPON_PACK_INVALID);
        assertError(() -> add(join, item(one, DAY, null, 2, 0)), ErrorCode.COUPON_PACK_INVALID);
        assertError(() -> add(join, item(one, DAY, null, 1, 91)), ErrorCode.COUPON_PACK_INVALID);
        assertError(() -> add(join, item(one, DAY.minusDays(1), null, 1, 0)), ErrorCode.COUPON_PACK_INVALID);
        assertError(() -> add(join, item("PRM99990001", DAY, null, 1, 0)), ErrorCode.DISCOUNT_POLICY_NOT_FOUND);
        LocalDate jan = LocalDate.of(2027, 1, 1);
        assertError(() -> add(month, item(coupon, DAY, null, 1, 0)), ErrorCode.COUPON_PACK_INVALID);
        assertError(() -> add(month, item(coupon, jan, LocalDate.of(2027, 2, 27), 1, 0)), ErrorCode.COUPON_PACK_INVALID);
        assertError(() -> add(month, item(coupon, jan, null, 1, 1)), ErrorCode.COUPON_PACK_INVALID);
        Item i = add(month, item(coupon, jan, LocalDate.of(2027, 2, 28), 1, 0)).items().getFirst();
        verify(OTHER, month, i);
        Item seen = packs.detail(no(month)).items().getFirst();
        as(MD, () -> packs.stopItem(MD, no(month), i.couponPackItemId, seen.rowVer, "INPUT_ERROR", "127.0.0.1"));
        assertThat(add(month, item(coupon, jan, null, 1, 0)).items()).hasSize(2);
        assertError(() -> start(month, null), ErrorCode.COUPON_PACK_STATE);   // 확인한 구성은 멈췄고 새 구성은 확인 전
    }

    @Test
    @DisplayName("교체: 사용 중인 가입 팩이 있으면 그 번호를 확인해야 바뀌고, 옛 팩은 함께 멈춘다. 삭제는 멈춘 팩만, 등급이 가리키면 안 된다")
    void replaceAndDelete() {
        String coupon = policy("PACKD", 1000);
        Detail a = ready("JOIN", item(coupon, DAY, null, 1, 0)), b = ready("JOIN", item(coupon, DAY, null, 1, 0));
        start(a, null);
        assertError(() -> start(b, null), ErrorCode.COUPON_PACK_STATE);
        assertError(() -> start(b, "CPK26120099"), ErrorCode.COUPON_PACK_STATE);
        start(b, no(a));
        assertThat(packs.detail(no(a)).pack().useYn + packs.detail(no(a)).pack().stopReasonCd + packs.detail(no(b)).pack().useYn).isEqualTo("NREPLACEDY");
        assertError(() -> delete(b), ErrorCode.COUPON_PACK_STATE);
        delete(a);
        assertError(() -> packs.detail(no(a)), ErrorCode.COUPON_PACK_NOT_FOUND);
        Detail g = pack("GRADE_MONTHLY");
        jdbc.update("UPDATE MBR_GRADE SET GRADE_COUPON_PACK_ID = ? WHERE GRADE_ID = 1", g.pack().couponPackId);
        assertError(() -> delete(g), ErrorCode.COUPON_PACK_STATE);
    }

    @Test
    @DisplayName("가입 팩: 가입 3일 뒤에 주고, 배치가 멈췄어도 7일까지 채우고, 8일째는 주지 않는다. 다시 돌려도 더 나가지 않는다")
    void joinDelay() {
        String coupon = policy("PACKE", 1000);
        start(ready("JOIN", item(coupon, DAY, null, 2, 3)), null);
        joined(1, DAY.atTime(23, 59, 59));
        joined(2, DAY.plusDays(1).atStartOfDay());
        joined(3, DAY.minusDays(1).atTime(23, 59));   // 구성이 시작하기 전날 가입
        run(DAY.plusDays(2));
        assertThat(mine()).isEmpty();
        run(DAY.plusDays(3));
        assertThat(mine()).containsExactly("1:1", "1:2");
        run(DAY.plusDays(3));
        assertThat(mine()).hasSize(2);
        run(DAY.plusDays(12));   // 회원 2의 발급일(10일)에서 8일이 지났다
        assertThat(mine()).hasSize(2);
        run(DAY.plusDays(11));
        assertThat(mine()).containsExactly("1:1", "1:2", "2:1", "2:2");
        var c = jdbc.queryForMap("SELECT * FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID > ? AND MEMBER_ID = 2 LIMIT 1", maxCoupon);
        assertThat(c.get("ISSUE_ROUTE_CD")).isEqualTo("JOIN");
        assertThat(c.get("ISSUE_SOURCE_OCCURRED_AT")).isEqualTo(DAY.plusDays(1).atStartOfDay());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST h JOIN SYS_BATCH_RUN r ON r.BATCH_RUN_ID = h.BATCH_RUN_ID WHERE h.MEMBER_COUPON_ID > ?", Integer.class, maxCoupon)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT ISSUED_QTY FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID > ?", Integer.class, maxPolicy)).isEqualTo(4);
    }

    @Test
    @DisplayName("주지 않는 회원: 신규 혜택 제한, 탈퇴 유예, 다른 가입 팩에서 이미 받음. 발급한 구성은 종료일을 앞당기거나 멈추는 것만 된다")
    void notIssued() {
        String coupon = policy("PACKF", 1000);
        Detail a = ready("JOIN", item(coupon, DAY, null, 1, 0)), b = ready("JOIN", item(coupon, DAY, null, 1, 0));
        start(a, null);
        for (long m = 1; m <= 4; m++) joined(m, DAY.atTime(9, 0));
        jdbc.update("UPDATE MBR_MEMBER SET NEW_MEMBER_BENEFIT_RESTRICTION_END_DT = ? WHERE MEMBER_ID = 2", DAY.plusDays(30));
        var r = run(DAY);
        assertThat(mine()).containsExactly("1:1", "3:1");
        assertThat(r.resultSummaryJson).contains("not_issued_coupon_member_not_eligible");
        Item i = packs.detail(no(a)).items().getFirst();
        assertThat(i.firstIssuedAt).isNotNull();
        assertError(() -> as(MD, () -> packs.updateItem(MD, no(a), i.couponPackItemId, i.rowVer, item(coupon, DAY, null, 3, 0), "127.0.0.1")), ErrorCode.COUPON_PACK_STATE);
        Item shorter = as(MD, () -> packs.shortenItem(MD, no(a), i.couponPackItemId, i.rowVer, DAY.plusDays(5), "127.0.0.1")).items().getFirst();
        assertThat(shorter.verifiedAt).isNotNull();
        assertError(() -> as(MD, () -> packs.shortenItem(MD, no(a), i.couponPackItemId, shorter.rowVer, DAY.plusDays(6), "127.0.0.1")), ErrorCode.COUPON_PACK_INVALID);
        start(b, no(a));
        run(DAY.plusDays(1));
        assertThat(mine()).containsExactly("1:1", "3:1");   // 새 팩이어도 다시 받지 않는다
    }

    @Test
    @DisplayName("등급 월 팩: 그 달이 시작하기 전에 가입한 그 등급 회원만, 한 달에 한 번. 8일부터는 그 달 것을 주지 않는다")
    void gradeMonthly() {
        String coupon = policy("PACKG", 1000);
        LocalDate jan = LocalDate.of(2027, 1, 1);
        Detail g = ready("GRADE_MONTHLY", item(coupon, jan, null, 2, 0));
        start(g, null);
        jdbc.update("UPDATE MBR_GRADE SET GRADE_COUPON_PACK_ID = NULL");
        jdbc.update("UPDATE MBR_GRADE SET GRADE_COUPON_PACK_ID = ? WHERE GRADE_ID = 1", g.pack().couponPackId);
        jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = 1 WHERE MEMBER_ID IN (1, 2, 4)");
        jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = 2 WHERE MEMBER_ID = 3");
        joined(2, jan.atTime(0, 1));
        run(DAY);
        run(jan.minusDays(1));
        assertThat(mine()).isEmpty();
        run(jan);
        assertThat(mine()).containsExactly("1:1", "1:2");
        run(jan.plusDays(3));
        assertThat(mine()).hasSize(2);
        jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = 1 WHERE MEMBER_ID = 3");
        run(jan.plusDays(8));
        assertThat(mine()).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT MIN(ISSUE_KEY_VAL) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID > ?", String.class, maxCoupon))
                .isEqualTo("PACK:" + g.pack().couponPackId + ":" + (maxPolicy + 1) + ":1:202701:1");
    }

    @Test
    @DisplayName("동시성: 같은 회원의 발급이 네 번 겹쳐도 2장, 남은 1장을 세 회원이 함께 받으면 한 명만. 한 장이라도 모자라면 그 회원에게는 한 장도 주지 않는다")
    void concurrent() {
        Item two = issuable("PACKH", 1000, 2);
        assertThat(together(IntStream.range(0, 4).mapToObj(k -> (Callable<Integer>) () -> give(two, 1)).toList()).stream().mapToInt(x -> x).sum()).isEqualTo(2);
        assertThat(mine()).containsExactly("1:1", "1:2");

        Item last = issuable("PACKI", 1, 1);
        assertThat(together(List.<Callable<Integer>>of(() -> give(last, 1), () -> give(last, 2), () -> give(last, 3))).stream().mapToInt(x -> x).sum()).isEqualTo(1);

        Item short3 = issuable("PACKJ", 3, 2);
        assertThat(give(short3, 1)).isEqualTo(2);
        assertThat(give(short3, 2)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE DISCOUNT_POLICY_ID = ? AND MEMBER_ID = 2", Integer.class, short3.discountPolicyId)).isZero();
        assertThat(jdbc.queryForObject("SELECT ISSUED_QTY FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = ?", Integer.class, short3.discountPolicyId)).isEqualTo(2);
    }

    // ---------------------------------------------------------------- 도우미

    /** 등급 월 팩은 여러 개 켤 수 있어 동시성 시험에 쓴다 */
    private Item issuable(String code, int maxQty, int qty) {
        clock.set(DAY.atTime(0, 30));
        Detail d = ready("GRADE_MONTHLY", item(policy(code, maxQty), LocalDate.of(2027, 1, 1), null, qty, 0));
        start(d, null);
        return packs.detail(no(d)).items().getFirst();
    }

    /** 준 장수. 거절이면 0 */
    private int give(Item i, long memberId) {
        Candidate c = new Candidate();
        c.memberId = memberId;
        try {
            return ActorContext.callAs(Actor.batch("PRM_COUPON_PACK_ISSUE"), () -> issue.issuePack(i, c, "GRADE_COUPON_PACK", "PACK", "202701", 1));
        } catch (BusinessException e) {
            return 0;
        }
    }

    private com.shop.batch.BatchRunRow run(LocalDate day) {
        clock.set(day.atTime(0, 30));
        var r = batch.issue();
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        return r;
    }

    /** 이 시험이 만든 쿠폰 "회원:순번" */
    private List<String> mine() {
        return jdbc.queryForList("SELECT CONCAT(MEMBER_ID, ':', SUBSTRING_INDEX(ISSUE_KEY_VAL, ':', -1)) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID > ? ORDER BY 1", String.class, maxCoupon);
    }

    private void joined(long memberId, LocalDateTime at) { jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = ? WHERE MEMBER_ID = ?", at, memberId); }

    private LocalDateTime now() { return LocalDateTime.now(clock); }

    private String policy(String code, int maxQty) { return policy(code, maxQty, null); }

    private String policy(String code, int maxQty, Integer per) {
        LocalDateTime from = now().withHour(0).withMinute(0);
        String no = as(MD, () -> policies.create(MD, new PolicyInput("CART_COUPON", "시험 " + code, "5,000원 할인", null, "FIXED_AMOUNT", 5_000L, null, null, 50_000, now().plusMinutes(1),
                from.plusDays(60), true, true, null, false, false, false, "DAYS_AFTER_ISSUE", null, 7, "CODE_ENTRY", code, maxQty, per, per == null ? null : "ALL", null, List.of(), null), "127.0.0.1"))
                .policy().discountPolicyNo;
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET POLICY_START_AT = ? WHERE DISCOUNT_POLICY_NO = ?", from, no);
        return no;
    }

    private static ItemInput item(String policyNo, LocalDate from, LocalDate to, int qty, int delay) { return new ItemInput(policyNo, from, to, qty, delay, 1); }

    private Detail pack(String type) { return as(MD, () -> packs.create(MD, new PackInput(type, "시험 팩", "고객에게 보일 이름", null, true, MD), "127.0.0.1")); }

    private Detail add(Detail d, ItemInput in) { return as(MD, () -> packs.addItem(MD, no(d), in, "127.0.0.1")); }

    private Detail verify(long admin, Detail d, Item i) { return as(admin, () -> packs.verifyItem(admin, no(d), i.couponPackItemId, i.rowVer, "127.0.0.1")); }

    private Detail ready(String type, ItemInput in) {
        Detail d = pack(type);
        return verify(OTHER, d, add(d, in).items().getFirst());
    }

    private Detail start(Detail d, String replace) { return as(MD, () -> packs.start(MD, no(d), packs.detail(no(d)).pack().rowVer, replace, "127.0.0.1")); }

    private void delete(Detail d) {
        as(MD, () -> {
            packs.delete(MD, no(d), packs.detail(no(d)).pack().rowVer, "127.0.0.1");
            return null;
        });
    }

    private static String no(Detail d) { return d.pack().couponPackNo; }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private static <T> T as(long adminId, java.util.function.Supplier<T> work) { return ActorContext.callAs(Actor.admin(adminId), work); }

    private static <T> List<T> together(List<Callable<T>> work) {
        try (var ex = java.util.concurrent.Executors.newFixedThreadPool(work.size())) {
            List<java.util.concurrent.Future<T>> f = ex.invokeAll(work, 60, java.util.concurrent.TimeUnit.SECONDS);
            List<T> out = new java.util.ArrayList<>();
            for (var x : f) out.add(x.get());
            return out;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertError(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
