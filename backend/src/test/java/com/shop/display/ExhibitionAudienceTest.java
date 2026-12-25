package com.shop.display;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.display.audience.Audience;
import com.shop.display.audience.Audience.Target;
import com.shop.display.audience.Audience.Viewer;
import com.shop.display.audience.AudienceService.TargetInput;
import com.shop.display.service.DisplayQueryService;
import com.shop.display.service.DisplayQueryService.ExhibitionView;
import com.shop.display.service.DisplayQueryService.Link;
import com.shop.display.service.ExhibitionService;
import com.shop.display.service.ExhibitionService.Input;
import com.shop.display.service.ExhibitionService.ItemInput;
import com.shop.display.service.ExhibitionService.SectionInput;
import com.shop.member.service.ConsentService;
import com.shop.member.service.ConsentService.Change;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 기획전의 노출 대상 (PM-77 A, C-401 A, 2026-12-25 15:13 답). 중심은 두 가지다:
 * 대상이 아닌 사람에게 어느 길로도 보이지 않는가, 맞춤 기획전에 동의하지 않은 회원의 태그가 쓰이지 않는가.
 */
@SpringBootTest(properties = {"shop.member.terms-versions.PERSONALIZED_EXHIBITION=2026-12-25", "shop.batch.scheduling.enabled=false"})
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class ExhibitionAudienceTest {

    static final long WRITER = 1, APPROVER = 7, ME = 1;
    static final long PURCHASE_TAG = 1, SERVICE_TAG = 2;
    static final SalesChannel PC = SalesChannel.PC;
    static final String COAT = "MW26FWCT001";

    @Autowired JdbcTemplate jdbc;
    @Autowired ExhibitionService exhibitions;
    @Autowired DisplayQueryService customer;
    @Autowired ConsentService consents;

    long id;

    @BeforeEach
    void draft() {
        jdbc.update("DELETE FROM MBR_MEMBER_TAG");
        jdbc.update("DELETE FROM MBR_CONSENT WHERE CONSENT_ITEM_CD = 'PERSONALIZED_EXHIBITION'");
        jdbc.update("UPDATE MBR_TAG SET USE_YN = 'Y', STOP_REASON_CN = NULL WHERE TAG_ID = 1");
        id = as(WRITER, () -> exhibitions.create(new Input(null, "COLLECTION", null, "대상 시험", "For You", "요약", null, null, null, null, LocalDateTime.now().minusHours(1), null, null, true, 0,
                List.of(new SectionInput(null, "코트", null, null, null, null, null, null, null, null, true, List.of(new ItemInput(1L, null, null, null, null, null, null))))), WRITER));
    }

    @AfterEach
    void close() {
        String state = jdbc.queryForObject("SELECT DISPLAY_STATUS_CD FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id);
        boolean opened = jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_PUBLISH_HIST WHERE EXHIBITION_ID = ?", Integer.class, id) > 0;
        if (opened && ("PUBLISHED".equals(state) || "IN_REVIEW".equals(state))) run(APPROVER, () -> exhibitions.emergencyHide(id, ver(), "시험 끝"));
    }

    // ---------------------------------------------------------------- 판단

    @Test
    @DisplayName("빼는 줄이 이기고, 넣는 줄이 있으면 하나에 맞아야 하고, 줄이 없거나 적용 전이면 모두에게 보인다")
    void rule() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 25, 12, 0);
        Viewer vip = new Viewer(1L, 4L, now.minusDays(10), false, Set.of(9L)), staff = new Viewer(2L, 4L, now.minusYears(1), true, Set.of());
        Target grade = t(true, "MEMBER_GRADE", 4L, null, null), noStaff = t(false, "EMPLOYEE", null, null, null);
        assertThat(see(List.of(), Viewer.GUEST, now)).isTrue();
        assertThat(see(List.of(grade, noStaff), vip, now)).isTrue();
        assertThat(see(List.of(grade, noStaff), staff, now)).isFalse();
        assertThat(see(List.of(grade), Viewer.GUEST, now)).isFalse();
        assertThat(see(List.of(noStaff), Viewer.GUEST, now)).as("빼는 줄만 있으면 나머지는 모두").isTrue();
        assertThat(see(List.of(t(true, "GUEST", null, null, null)), vip, now)).isFalse();
        assertThat(see(List.of(t(true, "NEW_MEMBER", null, null, null)), vip, now)).as("정책값 30일").isTrue();
        assertThat(see(List.of(t(true, "NEW_MEMBER", null, null, 7)), vip, now)).as("이 행사만 7일").isFalse();
        assertThat(see(List.of(t(true, "MEMBER_TAG", null, 9L, null)), vip, now)).isTrue();
        assertThat(see(List.of(t(true, "MEMBER_TAG", null, 9L, null)), staff, now)).isFalse();
        Target first = new Target(true, "MEMBER_GRADE", 5L, null, null, null, now), later = new Target(true, "MEMBER_GRADE", 5L, null, null, null, now.plusSeconds(1));
        assertThat(see(List.of(first), vip, now)).as("먼저 보기가 끝났다").isTrue();
        assertThat(see(List.of(later), vip, now)).isFalse();
    }

    // ---------------------------------------------------------------- 고객

    @Test
    @DisplayName("태그 대상: 동의하고 태그가 붙은 회원만 네 길로 본다. 비회원과 다른 회원은 주소로 들어와도 대상 회원 전용이라고 듣는다")
    void tagAudience() {
        publish(tag(PURCHASE_TAG));
        attach(PURCHASE_TAG);
        hidden(ME);   // 동의가 없다
        agree(true);
        shown(ME);
        hidden(null);
        hidden(2L);

        agree(false);
        hidden(ME);
        agree(true);
        hidden(ME);   // 다시 켜도 뗀 태그는 밤 작업이 새로 볼 때까지 없다
    }

    @Test
    @DisplayName("손으로 붙인 태그도 동의를 우회하지 못한다. 기한이 지난 것, 멈춘 태그도 쓰이지 않는다")
    void manualTagNeedsConsent() {
        long tag = campaignTag();
        publish(tag(tag));
        manual(tag);
        hidden(ME);
        agree(true);
        shown(ME);
        jdbc.update("UPDATE MBR_MEMBER_TAG SET ASSIGNED_AT = NOW(6) - INTERVAL 5 DAY, VALID_UNTIL_AT = NOW(6) - INTERVAL 1 MINUTE WHERE TAG_ID = ?", tag);
        hidden(ME);
        jdbc.update("UPDATE MBR_MEMBER_TAG SET VALID_UNTIL_AT = NOW(6) + INTERVAL 1 DAY WHERE TAG_ID = ?", tag);
        shown(ME);
        jdbc.update("UPDATE MBR_TAG SET USE_YN = 'N', STOP_REASON_CN = '행사를 접음' WHERE TAG_ID = ?", tag);
        hidden(ME);
    }

    @Test
    @DisplayName("동의하지 않은 회원도 모두에게 여는 기획전은 그대로 본다")
    void openToAllNeedsNoConsent() {
        publish();
        shown(ME);
        shown(null);
    }

    @Test
    @DisplayName("공개 중에 대상을 고치면 승인할 때까지 앞서 승인한 대상이 쓰인다")
    void targetChangeNeedsApproval() {
        publish();
        run(WRITER, () -> exhibitions.targets(id, List.of(grade(false)), ver(), WRITER));
        assertThat(jdbc.queryForObject("SELECT DISPLAY_STATUS_CD FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id)).isEqualTo("IN_REVIEW");
        shown(null);
        shown(ME);
    }

    // ---------------------------------------------------------------- 관리자

    @Test
    @DisplayName("응대 태그, 같은 대상 두 번, 까닭 없는 빼기, 짝이 맞지 않는 값은 거절하고 앞의 대상을 지우지 않는다")
    void refusals() {
        run(WRITER, () -> exhibitions.targets(id, List.of(tag(PURCHASE_TAG)), ver(), WRITER));
        for (List<TargetInput> bad : List.of(List.of(tag(SERVICE_TAG)), List.of(tag(PURCHASE_TAG), tag(PURCHASE_TAG)),
                List.of(new TargetInput(false, "EMPLOYEE", null, null, null, null, null, " ")), List.of(new TargetInput(true, "MEMBER_TAG", null, null, null, null, null, null)),
                List.of(new TargetInput(true, "MEMBER", 4L, null, null, null, null, null))))
            code(() -> run(WRITER, () -> exhibitions.targets(id, bad, ver(), WRITER)), "INVALID_REQUEST");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_TARGET WHERE EXHIBITION_ID = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    @DisplayName("할인 정책이 걸린 기획전에는 태그 대상을 붙일 수 없다. 등급 대상과 끝난 정책은 괜찮고, 그 뒤에 정책이 걸리면 승인에서 막는다")
    void noTagPricing() {
        policy(id, 30);
        try {
            code(() -> run(WRITER, () -> exhibitions.targets(id, List.of(tag(PURCHASE_TAG)), ver(), WRITER)), "EXHIBITION_TAG_DISCOUNT");
            run(WRITER, () -> exhibitions.targets(id, List.of(grade(false)), ver(), WRITER));
            policy(id, -1);
            run(WRITER, () -> exhibitions.targets(id, List.of(tag(PURCHASE_TAG)), ver(), WRITER));
            policy(id, 30);
            run(WRITER, () -> exhibitions.requestReview(id, ver(), WRITER));
            code(() -> run(APPROVER, () -> exhibitions.approve(id, ver(), null, null, APPROVER)), "EXHIBITION_TAG_DISCOUNT");
        } finally {
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET EXHIBITION_ID = NULL WHERE DISCOUNT_POLICY_ID = 101");
        }
    }

    // ---------------------------------------------------------------- 도우미

    private static boolean see(List<Target> ts, Viewer v, LocalDateTime now) { return Audience.visible(ts, v, 30, now); }

    private static Target t(boolean include, String type, Long grade, Long tag, Integer days) { return new Target(include, type, grade, tag, days, null, null); }

    private static TargetInput tag(long tagId) { return new TargetInput(true, "MEMBER_TAG", null, tagId, null, null, null, null); }

    private static TargetInput grade(boolean include) { return new TargetInput(include, "MEMBER_GRADE", 4L, null, null, null, null, "이 등급은 따로 연다"); }

    private void publish(TargetInput... ts) {
        if (ts.length > 0) run(WRITER, () -> exhibitions.targets(id, List.of(ts), ver(), WRITER));
        run(WRITER, () -> exhibitions.requestReview(id, ver(), WRITER));
        run(APPROVER, () -> exhibitions.approve(id, ver(), null, null, APPROVER));
    }

    private void shown(Long member) {
        String no = no();
        assertThat(customer.exhibitions(PC, null, 100, member).items()).extracting(ExhibitionView::exhibitionNo).contains(no);
        long tab = customer.exhibition(PC, no, member).sections().getFirst().sectionId();
        assertThat(customer.products(PC, no, tab, null, null, null, member).items()).isNotEmpty();
        assertThat(customer.ofProduct(PC, COAT, member)).extracting(Link::exhibitionNo).contains(no);
    }

    private void hidden(Long member) {
        String no = no();
        long tab = jdbc.queryForObject("SELECT EXHIBITION_SECTION_ID FROM PRM_EXHIBITION_SECTION WHERE EXHIBITION_ID = ?", Long.class, id);
        assertThat(customer.exhibitions(PC, null, 100, member).items()).extracting(ExhibitionView::exhibitionNo).doesNotContain(no);
        code(() -> customer.exhibition(PC, no, member), "EXHIBITION_AUDIENCE_ONLY");
        code(() -> customer.products(PC, no, tab, null, null, null, member), "EXHIBITION_AUDIENCE_ONLY");
        assertThat(customer.ofProduct(PC, COAT, member)).extracting(Link::exhibitionNo).doesNotContain(no);
    }

    private void agree(boolean yes) { consents.change(ME, List.of(new Change("PERSONALIZED_EXHIBITION", yes, null, "2026-12-25")), "PC", null); }

    private void attach(long tag) {
        jdbc.update("INSERT INTO MBR_MEMBER_TAG (MEMBER_ID, TAG_ID, TAG_ASSIGNMENT_METHOD_CD, ASSIGNED_AT, ASSIGNMENT_RULE_VER, ASSIGNMENT_BASIS_JSON, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'RULE', NOW(6), 1, '{\"orderCnt\":1}', 'BATCH', 'MBR_TAG_APPLY')",
                ME, tag);
    }

    private long campaignTag() {
        String cd = "EV" + System.nanoTime();
        jdbc.update("INSERT INTO MBR_TAG (TAG_CD, TAG_NM, TAG_TYPE_CD, TAG_DESC, DEFAULT_VALID_DAY_CNT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, '행사 참여', 'CAMPAIGN', '시험용', 30, 'ADMIN', '7')", cd);
        return jdbc.queryForObject("SELECT TAG_ID FROM MBR_TAG WHERE TAG_CD = ?", Long.class, cd);
    }

    private void manual(long tag) {
        jdbc.update("INSERT INTO MBR_MEMBER_TAG (MEMBER_ID, TAG_ID, TAG_ASSIGNMENT_METHOD_CD, ASSIGNED_AT, ASSIGNED_BY_ADMIN_USER_ID, ASSIGNMENT_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'MANUAL', NOW(6), 7, '행사 신청', 'ADMIN', '7')",
                ME, tag);
    }

    /** 20번이 할인 정책에 기획전을 고르는 길을 열기 전이라 SQL로 건다 */
    private void policy(long exhibition, int endInDays) {
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET EXHIBITION_ID = ?, USE_YN = 'Y', POLICY_END_AT = NOW(6) + INTERVAL ? DAY WHERE DISCOUNT_POLICY_ID = 101", exhibition, endInDays);
    }

    private String no() { return jdbc.queryForObject("SELECT EXHIBITION_NO FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id); }

    private int ver() { return jdbc.queryForObject("SELECT ROW_VER FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", Integer.class, id); }

    private static <T> T as(long admin, java.util.function.Supplier<T> s) { return ActorContext.callAs(Actor.admin(admin), s::get); }

    private static void run(long admin, Runnable r) {
        as(admin, () -> {
            r.run();
            return null;
        });
    }

    private static void code(org.assertj.core.api.ThrowableAssert.ThrowingCallable c, String code) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo(code));
    }
}
