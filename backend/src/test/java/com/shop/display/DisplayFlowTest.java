package com.shop.display;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.service.*;
import com.shop.display.service.DisplayQueryService.*;
import com.shop.display.service.ExhibitionService.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 기획전과 공지 (기획전공지 확정표 3장). 승인하지 않은 내용이 고객에게 나가지 않는지가 중심이다. 실제 MySQL */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DisplayFlowTest.Clocks.class})
class DisplayFlowTest {

    static final long WRITER = 1, APPROVER = 7;
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final SalesChannel PC = SalesChannel.PC;
    static final String COAT = "MW26FWCT001";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(ZoneId.of("Asia/Seoul")).toInstant()); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary MovableClock displayClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired ExhibitionService exhibitions;
    @Autowired NoticeService notices;
    @Autowired DisplayQueryService customer;
    @Autowired DisplayJobs jobs;
    @Autowired MockMvc mvc;
    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    @BeforeEach
    void start() {
        clock.set(NOW);
        clean();
    }

    @AfterEach
    void clean() {
        for (String t : List.of("PRM_EXHIBITION", "PRM_NOTICE")) jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = ?", t);
        jdbc.update("DELETE FROM PRM_DISPLAY_TARGET");
        jdbc.update("DELETE FROM PRM_DISPLAY_RULE WHERE EXHIBITION_SECTION_ID IS NOT NULL");
        for (String t : List.of("PRM_DISPLAY_SECTION_ITEM", "ORD_CART", "PRM_DISPLAY_PUBLISH_HIST", "PRM_DISPLAY_CONTENT_PRODUCT", "PRM_DISPLAY_CONTENT", "PRM_DISPLAY_EXCEPTION", "PRM_EXHIBITION_SECTION", "PRM_EXHIBITION", "PRM_NOTICE")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE REQUEST_IP = '192.0.2.18' OR TARGET_TABLE_NM IN ('PRM_EXHIBITION', 'PRM_NOTICE')");
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'EXHIBITION_NO'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'PRM_DISPLAY%')");
    }

    // ---------------------------------------------------------------- 도우미

    private static <T> T as(long admin, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(admin), s::get);
    }

    private static void run(long admin, Runnable r) {
        as(admin, () -> {
            r.run();
            return null;
        });
    }

    private static ItemInput item(long style) {
        return new ItemInput(style, null, null, null, null, null, null);
    }

    private static SectionInput tab(Long id, String name, ItemInput... items) {
        return new SectionInput(id, name, null, null, null, null, null, null, null, null, true, List.of(items));
    }

    private static Input input(Integer ver, String display, LocalDateTime start, LocalDateTime end, SectionInput... tabs) {
        return new Input(ver, "SALE", null, "관리 이름", display, "요약", null, null, null, null, start, end, null, true, 1, List.of(tabs));
    }

    private long create(String display, LocalDateTime start, LocalDateTime end) {
        return as(WRITER, () -> exhibitions.create(input(null, display, start, end, tab(null, "코트", item(1), item(2)), tab(null, "파자마", item(4), item(5))), WRITER));
    }

    private int ver(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", Integer.class, id);
    }

    private int nver(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_NOTICE WHERE NOTICE_ID = ?", Integer.class, id);
    }

    private String state(long id) {
        return jdbc.queryForObject("SELECT DISPLAY_STATUS_CD FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id);
    }

    private String no(long id) {
        return jdbc.queryForObject("SELECT EXHIBITION_NO FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id);
    }

    private void review(long id) {
        run(WRITER, () -> exhibitions.requestReview(id, ver(id), WRITER));
    }

    private void approve(long id, String reason, String detail) {
        run(APPROVER, () -> exhibitions.approve(id, ver(id), reason, detail, APPROVER));
    }

    private long live(String display, LocalDateTime end) {
        long id = create(display, NOW.minusHours(1), end);
        review(id);
        approve(id, null, null);
        return id;
    }

    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    /** 고객이 닿을 수 있는 네 길 모두에서 보이지 않는다 */
    private void unseen(long id) {
        String no = no(id);
        List<Long> tabs = jdbc.queryForList("SELECT EXHIBITION_SECTION_ID FROM PRM_EXHIBITION_SECTION WHERE EXHIBITION_ID = ?", Long.class, id);
        for (SalesChannel c : SalesChannel.values()) {
            assertThat(customer.exhibitions(c, null, null).items()).extracting(ExhibitionView::exhibitionNo).doesNotContain(no);
            fails(ErrorCode.EXHIBITION_NOT_FOUND, () -> customer.exhibition(c, no));
            for (long t : tabs) fails(ErrorCode.EXHIBITION_NOT_FOUND, () -> customer.products(c, no, t, null, null, null));
            assertThat(customer.ofProduct(c, COAT)).extracting(Link::exhibitionNo).doesNotContain(no);
        }
    }

    private String name(long id) {
        return customer.exhibition(PC, no(id)).head().name();
    }

    // ---------------------------------------------------------------- 승인 전 정보가 새지 않는가

    @Test
    @DisplayName("승인 전: 작성, 검수 대기, 반려, 예약(시작 1초 전까지)인 기획전은 번호를 알아도 목록·상세·탭 상품·상품 상세 링크 어디에도 없다. 시작 시각이 지나도 공개 작업이 돌기 전에는 없다")
    void nothingBeforeApproval() {
        long id = create("Black Friday", NOW.plusHours(2), NOW.plusDays(3));
        unseen(id);
        review(id);
        unseen(id);
        run(APPROVER, () -> exhibitions.reject(id, ver(id), "문구를 고쳐 주세요"));
        assertThat(state(id)).isEqualTo("DRAFT");
        unseen(id);
        review(id);
        approve(id, null, null);
        assertThat(state(id)).isEqualTo("SCHEDULED");
        unseen(id);
        clock.set(NOW.plusHours(2).minusSeconds(1));
        jobs.publish();
        assertThat(state(id)).isEqualTo("SCHEDULED");
        unseen(id);
        clock.set(NOW.plusHours(2));
        unseen(id);
        jobs.publish();
        assertThat(state(id)).isEqualTo("PUBLISHED");
        assertThat(name(id)).isEqualTo("Black Friday");
        assertThat(customer.ofProduct(PC, COAT)).extracting(Link::exhibitionNo).containsExactly(no(id));

        // 끝나는 시각이 되면 작업이 돌기 전에도 보이지 않는다
        clock.set(NOW.plusDays(3).minusSeconds(1));
        assertThat(name(id)).isEqualTo("Black Friday");
        clock.set(NOW.plusDays(3));
        unseen(id);
        jobs.publish();
        assertThat(state(id)).isEqualTo("ENDED");
        assertThat(jdbc.queryForObject("SELECT PUBLISH_END_REASON_CD FROM PRM_DISPLAY_PUBLISH_HIST WHERE EXHIBITION_ID = ?", String.class, id)).isEqualTo("PERIOD_ENDED");
    }

    @Test
    @DisplayName("공개 중에 고치면 승인할 때까지 고객은 앞 이름, 앞 탭, 앞 상품을 본다. 승인하면 새 버전으로 한 번에 바뀌고 바뀐 칸이 남는다")
    void editsStayHiddenUntilApproved() {
        long id = live("Black Friday", NOW.plusDays(3));
        List<SectionView> before = customer.exhibition(PC, no(id)).sections();
        assertThat(before).extracting(SectionView::name).containsExactly("코트", "파자마");

        run(WRITER, () -> exhibitions.update(id, input(ver(id), "SECRET PRICE", NOW.minusHours(1), NOW.plusDays(5), tab(null, "비밀 탭", item(3))), WRITER));
        assertThat(state(id)).isEqualTo("IN_REVIEW");
        assertThat(name(id)).isEqualTo("Black Friday");
        assertThat(customer.exhibition(PC, no(id)).sections()).isEqualTo(before);
        assertThat(customer.exhibitions(PC, null, null).items()).extracting(ExhibitionView::name).containsExactly("Black Friday");
        assertThat(customer.products(PC, no(id), before.getFirst().sectionId(), null, null, null).items()).extracting(c -> c.card().styleNo).contains(COAT);
        assertThat(customer.ofProduct(PC, "MW26FWPJ001")).isEmpty();
        assertThat(exhibitions.detail(id, APPROVER, List.of()).get("changedItems")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).containsExactly("endAt", "name", "sections");

        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> approve(id, null, null));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> approve(id, "ERROR_CORRECTION", null));
        approve(id, "BENEFIT_CHANGE", null);
        assertThat(name(id)).isEqualTo("SECRET PRICE");
        assertThat(customer.ofProduct(PC, "MW26FWPJ001")).hasSize(1);
        assertThat(customer.ofProduct(PC, COAT)).isEmpty();
        List<Map<String, Object>> v = exhibitions.versions(id);
        assertThat(v).extracting(x -> x.get("version")).containsExactly(2, 1);
        assertThat(v.getFirst().get("changeReason")).isEqualTo("BENEFIT_CHANGE");
        assertThat(v.getLast()).containsEntry("endReason", "NEW_VERSION").containsEntry("changeReason", "INITIAL");
    }

    @Test
    @DisplayName("고치는 중에 앞 버전의 기간이 끝나면 고객에게 사라지고, 작업이 앞 버전을 닫는다. 고친 것은 계속 검수를 기다린다")
    void oldVersionEndsWhileEditing() {
        long id = live("Black Friday", NOW.plusHours(1));
        run(WRITER, () -> exhibitions.update(id, input(ver(id), "더 길게", NOW.minusHours(1), NOW.plusDays(5), tab(null, "코트", item(1))), WRITER));
        clock.set(NOW.plusHours(1));
        unseen(id);
        jobs.publish();
        assertThat(state(id)).isEqualTo("IN_REVIEW");
        approve(id, null, null);
        assertThat(name(id)).isEqualTo("더 길게");
        assertThat(exhibitions.versions(id).getFirst().get("changeReason")).isEqualTo("REPUBLISHED");
    }

    @Test
    @DisplayName("내용이 같으면 새 버전을 만들지 않는다. 앞 버전이 그대로 보인다")
    void sameContentKeepsVersion() {
        long id = live("Black Friday", null);
        List<Long> tabs = jdbc.queryForList("SELECT EXHIBITION_SECTION_ID FROM PRM_EXHIBITION_SECTION WHERE EXHIBITION_ID = ? ORDER BY SORT_SN", Long.class, id);
        run(WRITER, () -> exhibitions.update(id, input(ver(id), "Black Friday", NOW.minusHours(1), null, tab(tabs.get(0), "코트", item(1), item(2)), tab(tabs.get(1), "파자마", item(4), item(5))), WRITER));
        approve(id, "WORDING_CHANGE", null);
        assertThat(state(id)).isEqualTo("PUBLISHED");
        assertThat(exhibitions.versions(id)).hasSize(1);
    }

    // ---------------------------------------------------------------- 처리

    @Test
    @DisplayName("긴급 숨김은 승인 없이 바로 사라지고, 다시 보이려면 다른 관리자의 승인이 필요하다. 철회는 되돌릴 수 없다")
    void hideAndRevoke() {
        long id = live("Black Friday", null);
        run(WRITER, () -> exhibitions.emergencyHide(id, ver(id), "가격 오류"));
        assertThat(state(id)).isEqualTo("EMERGENCY_HIDDEN");
        unseen(id);
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> exhibitions.emergencyHide(id, ver(id), "또")));
        review(id);
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> run(WRITER, () -> exhibitions.approve(id, ver(id), null, null, WRITER)));
        unseen(id);
        approve(id, null, null);
        assertThat(name(id)).isEqualTo("Black Friday");
        assertThat(exhibitions.versions(id)).extracting(x -> x.get("changeReason")).containsExactly("REPUBLISHED", "INITIAL");

        run(WRITER, () -> exhibitions.revoke(id, ver(id), "행사 취소"));
        unseen(id);
        for (Runnable r : List.<Runnable>of(() -> exhibitions.requestReview(id, ver(id), WRITER), () -> exhibitions.revoke(id, ver(id), "또"),
                () -> exhibitions.update(id, input(ver(id), "되살리기", NOW, null), WRITER))) fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, r));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_EXHIBITION' AND TARGET_ROW_ID = ?", Integer.class, id)).isEqualTo(6);
    }

    @Test
    @DisplayName("예약은 거둔 뒤에만 고친다. 거두면 승인이 사라지고 시작 시각이 되어도 공개되지 않는다. 한 번도 공개하지 않은 것만 지운다")
    void unscheduleAndDelete() {
        long id = create("Black Friday", NOW.plusHours(1), null);
        review(id);
        approve(id, null, null);
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> exhibitions.update(id, input(ver(id), "몰래", NOW.plusHours(1), null), WRITER)));
        run(WRITER, () -> exhibitions.unschedule(id, ver(id)));
        clock.set(NOW.plusHours(2));
        jobs.publish();
        unseen(id);
        assertThat(state(id)).isEqualTo("DRAFT");
        run(WRITER, () -> exhibitions.delete(id, ver(id), WRITER));
        fails(ErrorCode.EXHIBITION_NOT_FOUND, () -> exhibitions.detail(id, WRITER, List.of()));
        clock.set(NOW);
        long shown = live("공개한 것", null);
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> exhibitions.delete(shown, ver(shown), WRITER)));
    }

    @Test
    @DisplayName("할인율 문구가 지금의 최대 할인율보다 크면 승인하지 않고 실제 값을 알려 준다. 나중에 할인이 끝나면 매일 검증이 찾는다")
    void discountCheck() {
        int actual = customer.products(PC, no(live("견본", null)), tabOf("코트"), null, null, null).items().stream().filter(c -> !c.card().soldOut).mapToInt(c -> c.card().discountRt == null ? 0 : c.card().discountRt).max().orElse(0);
        clean();
        long id = as(WRITER, () -> exhibitions.create(new Input(null, "SALE", null, "관리", "Up to", null, null, new BigDecimal(actual + 1), null, null, NOW.minusHours(1), null, null, false, null,
                List.of(tab(null, "코트", item(1), item(2)))), WRITER));
        review(id);
        assertThatThrownBy(() -> approve(id, null, null)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.DISPLAY_DISCOUNT_OVERSTATED));
        unseen(id);
        jdbc.update("UPDATE PRM_EXHIBITION SET BENEFIT_MAX_DISCOUNT_RT = NULL WHERE EXHIBITION_ID = ?", id);
        approve(id, null, null);
        jdbc.update("UPDATE PRM_EXHIBITION SET BENEFIT_MAX_DISCOUNT_RT = 99 WHERE EXHIBITION_ID = ?", id);
        assertThat(jobs.overstated()).as("고치는 중인 행은 보지 않는다").isEmpty();
        jdbc.update("UPDATE PRM_DISPLAY_PUBLISH_HIST SET CONTENT_JSON = JSON_SET(CONTENT_JSON, '$.maxDiscountRt', 99) WHERE EXHIBITION_ID = ?", id);
        jdbc.update("UPDATE PRM_EXHIBITION SET BENEFIT_MAX_DISCOUNT_RT = NULL WHERE EXHIBITION_ID = ?", id);
        jobs.dailyCheck();
        assertThat(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PRM_DISPLAY_DAILY_CHECK'", String.class))
                .contains("DISCOUNT_OVERSTATED").contains(no(id));
    }

    @Test
    @DisplayName("쓴 사람은 다른 사람이 고치고 검수를 요청해 주어도 승인하지 못한다. 검수를 요청했던 사람도 못 한다. 다음 승인 뒤에는 새로 센다")
    void partakersCannotApprove() {
        long other = 9L, id = create("1번이 씀", NOW.minusHours(1), null);
        run(other, () -> exhibitions.requestReview(id, ver(id), other));
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> run(WRITER, () -> exhibitions.approve(id, ver(id), null, null, WRITER)));
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> run(other, () -> exhibitions.approve(id, ver(id), null, null, other)));
        approve(id, null, null);
        clock.set(NOW.plusMinutes(1));
        run(APPROVER, () -> exhibitions.update(id, input(ver(id), "7번이 고침", NOW.minusHours(1), null, tab(null, "코트", item(1))), APPROVER));
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> approve(id, "WORDING_CHANGE", null));
        run(WRITER, () -> exhibitions.reject(id, ver(id), "한 줄 더"));
        run(other, () -> exhibitions.update(id, input(ver(id), "9번이 이어서 고침", NOW.minusHours(1), null, tab(null, "코트", item(1))), other));
        run(other, () -> exhibitions.requestReview(id, ver(id), other));
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> approve(id, "WORDING_CHANGE", null));   // 7번은 앞에서 고쳤다
        run(WRITER, () -> exhibitions.approve(id, ver(id), "WORDING_CHANGE", null, WRITER));   // 1번이 쓴 것은 지난번 승인으로 끝났다
        assertThat(name(id)).isEqualTo("9번이 이어서 고침");
    }

    @Test
    @DisplayName("예약한 뒤 할인율 문구가 거짓이 되면 10분을 기다린 뒤 공개하지 않고 작성으로 돌려 까닭을 적고 담당자에게 알린다")
    void refusesFalseDiscountAtOpening() {
        long id = create("Up to", NOW.plusHours(1), null);
        review(id);
        approve(id, null, null);
        jdbc.update("UPDATE PRM_EXHIBITION SET BENEFIT_MAX_DISCOUNT_RT = 99.5 WHERE EXHIBITION_ID = ?", id);
        clock.set(NOW.plusHours(1).plusMinutes(9));
        jobs.publish();
        assertThat(state(id)).isEqualTo("SCHEDULED");
        unseen(id);
        clock.set(NOW.plusHours(1).plusMinutes(10));
        jobs.publish();
        assertThat(state(id)).isEqualTo("DRAFT");
        unseen(id);
        assertThat(jdbc.queryForObject("SELECT REJECTION_REASON_CN FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id)).contains("99.5%");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%OPENING_REFUSED%'", Integer.class)).isPositive();
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%OPENING_REFUSED%'");
    }

    private void incident(String no, String step) {
        jdbc.update("INSERT INTO SYS_ADMIN_ACTION_LOG (ADMIN_USER_ID, LOGGED_AT, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, REQUEST_IP, REFERENCE_JSON, RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, ?, 'PII_BREACH_RESPONSE', 'SYS_PII_BREACH', '192.0.2.18', JSON_OBJECT('incidentNo', ?, 'step', ?, 'detectedAt', ?), 'SUCCESS', 'ADMIN', '1')", NOW.minusHours(1), no, step, NOW.minusHours(1).toString());
    }

    private long tabOf(String name) {
        return jdbc.queryForObject("SELECT MAX(EXHIBITION_SECTION_ID) FROM PRM_EXHIBITION_SECTION WHERE SECTION_NM = ?", Long.class, name);
    }

    @Test
    @DisplayName("탭 상품: 고정한 것이 먼저, 그다음 정한 순서. 고른 정렬에서는 고정하지 않고, 더 보기는 빠짐과 겹침이 없다. 채널과 기간 밖의 탭은 없다")
    void productsOrder() {
        long id = as(WRITER, () -> exhibitions.create(input(null, "Edit", NOW.minusHours(1), null,
                tab(null, "모두", item(2), item(4), new ItemInput(1L, 2L, 1, null, NOW.plusHours(1), null, null), item(5)),
                new SectionInput(null, "앱만", null, null, null, null, null, null, null, List.of("APP"), true, List.of(item(1))),
                new SectionInput(null, "내일부터", null, null, null, null, null, NOW.plusDays(1), null, null, true, List.of(item(1))),
                new SectionInput(null, "안 씀", null, null, null, null, null, null, null, null, false, List.of(item(1)))), WRITER));
        review(id);
        approve(id, null, null);
        assertThat(customer.exhibition(PC, no(id)).sections()).extracting(SectionView::name).containsExactly("모두");
        assertThat(customer.exhibition(SalesChannel.APP, no(id)).sections()).extracting(SectionView::name).containsExactly("모두", "앱만");
        long tab = tabOf("모두");
        List<Card> all = customer.products(PC, no(id), tab, null, null, null).items();
        List<Card> open = all.stream().filter(c -> !c.card().soldOut).toList();
        assertThat(all.subList(0, open.size())).isEqualTo(open);   // 품절은 맨 뒤
        if (!all.stream().filter(c -> c.card().styleNo.equals(COAT)).findFirst().orElseThrow().card().soldOut) assertThat(all.getFirst().featuredStyleColorId()).isEqualTo(2L);

        List<String> paged = new ArrayList<>();
        String cursor = null;
        do {
            CardPage p = customer.products(PC, no(id), tab, null, cursor, 1);
            p.items().forEach(c -> paged.add(c.card().styleNo));
            cursor = p.nextCursor();
        } while (cursor != null);
        assertThat(paged).isEqualTo(all.stream().map(c -> c.card().styleNo).toList()).doesNotHaveDuplicates();

        List<Long> prices = customer.products(PC, no(id), tab, Sort.PRICE_ASC, null, null).items().stream().filter(c -> !c.card().soldOut).map(c -> ((Number) c.card().salePriceAmt).longValue()).toList();
        assertThat(prices).isSorted();
        for (long other : List.of(tabOf("앱만"), tabOf("내일부터"), tabOf("안 씀"))) fails(ErrorCode.EXHIBITION_NOT_FOUND, () -> customer.products(PC, no(id), other, null, null, null));
        fails(ErrorCode.INVALID_CURSOR, () -> customer.products(PC, no(id), tab, null, "아무거나", null));
    }

    @Test
    @DisplayName("잘못된 저장은 거절한다: 같은 상품 두 번, 고정 기간 겹침, 다른 상품의 컬러, 이미지 한쪽만, 다른 기획전의 탭, 옛 행 버전")
    void invalidSaves() {
        ItemInput pin = new ItemInput(1L, null, 1, null, NOW.plusDays(2), null, null);
        List<SectionInput> bad = List.of(tab(null, "가", item(1), item(1)), tab(null, "가", pin, new ItemInput(2L, null, 1, NOW.plusDays(1), null, null, null)),
                tab(null, "가", new ItemInput(1L, 3L, null, null, null, null, null)), tab(null, "가", item(999_999)), tab(999_999L, "가", item(1)),
                new SectionInput(null, "가", null, "https://evil.example/a.jpg", "https://evil.example/a.jpg", "글", null, null, null, null, true, List.of()));
        for (SectionInput s : bad) fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> run(WRITER, () -> exhibitions.create(input(null, "잘못", NOW, null, s), WRITER)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_EXHIBITION", Integer.class)).isZero();
        run(WRITER, () -> exhibitions.create(input(null, "이어지는 고정", NOW, null, tab(null, "가", pin, new ItemInput(2L, null, 1, NOW.plusDays(2), null, null, null))), WRITER));
        long id = create("a", NOW, null);
        assertThatThrownBy(() -> exhibitions.update(id, input(5, "b", NOW, null), WRITER)).isInstanceOf(com.shop.common.persistence.RowVersionConflictException.class);
        long empty = as(WRITER, () -> exhibitions.create(input(null, "빈 것", NOW, null), WRITER));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> review(empty));
        Lookup l = exhibitions.lookup(List.of(COAT.toLowerCase(), "NOPE", COAT));
        assertThat(l.items()).hasSize(1);
        assertThat(l.missing()).containsExactly("NOPE");
    }

    // ---------------------------------------------------------------- 공지

    private NoticeService.Input notice(Integer ver, String type, String title, LocalDateTime start, LocalDateTime end, String incident) {
        return new NoticeService.Input(ver, type, title, "본문 <b>글자</b>", incident != null, start, end, incident);
    }

    private long notice(String type, String title, LocalDateTime start, LocalDateTime end, String incident) {
        long id = as(WRITER, () -> notices.create(notice(null, type, title, start, end, incident), WRITER));
        run(WRITER, () -> notices.requestReview(id, nver(id), WRITER));
        return id;
    }

    @Test
    @DisplayName("공지: 승인 전에는 목록·상세·중요 알림에 없다. 유출 공지는 맨 위와 중요 알림에 보이고 30일 동안 숨기거나 철회할 수 없지만 고칠 수는 있다")
    void noticeFlow() {
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> notices.create(notice(null, "PII_BREACH", "없는 사고", NOW, NOW.plusDays(40), "PIB20261205-01"), WRITER));
        incident("PIB20261205-01", "DETECTED");
        incident("PIB20261205-02", "DETECTED");
        incident("PIB20261205-02", "CLOSED");
        long own = as(9L, () -> notices.create(notice(null, "PII_BREACH", "1번이 등록한 사고", NOW, NOW.plusDays(40), "PIB20261205-01"), 9L));
        run(9L, () -> notices.requestReview(own, nver(own), 9L));
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> run(WRITER, () -> notices.approve(own, nver(own), null, null, WRITER)));
        long closed = as(WRITER, () -> notices.create(notice(null, "PII_BREACH", "끝난 사고", NOW, NOW.plusDays(40), "PIB20261205-02"), WRITER));
        run(WRITER, () -> notices.requestReview(closed, nver(closed), WRITER));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(APPROVER, () -> notices.approve(closed, nver(closed), null, null, APPROVER)));
        long a = notice("GENERAL", "연말 배송 안내", NOW.minusMinutes(1), null, null), b = notice("PII_BREACH", "개인정보 유출 안내", NOW.minusMinutes(5), NOW.plusDays(40), "PIB20261205-01");
        assertThat(customer.notices(null, null).items()).isEmpty();
        assertThat(customer.important()).isEmpty();
        fails(ErrorCode.NOTICE_NOT_FOUND, () -> customer.notice(b));
        for (long id : List.of(a, b)) run(APPROVER, () -> notices.approve(id, nver(id), null, null, APPROVER));
        assertThat(customer.notices(null, null).items()).extracting(NoticeView::noticeId).containsExactly(b, a);
        assertThat(customer.important()).extracting(NoticeLink::title).containsExactly("개인정보 유출 안내");
        assertThat(customer.notice(a).body()).isEqualTo("본문 <b>글자</b>");

        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> notices.emergencyHide(b, nver(b), "숨기기")));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> notices.revoke(b, nver(b), "철회")));
        run(WRITER, () -> notices.update(b, notice(nver(b), null, "개인정보 유출 안내 (고침)", NOW.minusMinutes(5), NOW.plusDays(40), "PIB20261205-01"), WRITER));
        assertThat(customer.important()).extracting(NoticeLink::title).containsExactly("개인정보 유출 안내");
        clock.set(NOW.plusHours(1));
        run(APPROVER, () -> notices.approve(b, nver(b), "ERROR_CORRECTION", "항목을 바로잡음", APPROVER));
        NoticeDetail d = customer.notice(b);
        assertThat(d.head().title()).endsWith("(고침)");
        assertThat(d.version()).isEqualTo(2);
        assertThat(d.head().postedAt()).isEqualTo(NOW);
        assertThat(d.updatedAt()).isEqualTo(NOW.plusHours(1));
        for (String bad : List.of("x", "PIB2026-1")) fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> notices.create(notice(null, "PII_BREACH", "t", NOW, NOW.plusDays(40), bad), WRITER));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> notices.create(notice(null, "PII_BREACH", "t", NOW, NOW.plusDays(29), "PIB20261205-01"), WRITER));
    }

    // ---------------------------------------------------------------- 정리와 검증, 겹침

    @Test
    @DisplayName("보관 정리: 끝난 버전은 6개월 뒤에만 지우고, 버전이 모두 없어진 끝난 기획전을 탭·상품·이력과 함께 지운다. 번호는 다시 쓰지 않는다. 매일 검증은 위반 0건")
    void purge() {
        long id = live("Black Friday", NOW.plusDays(1));
        String no = no(id);
        clock.set(NOW.plusDays(1));
        jobs.publish();
        jobs.dailyCheck();
        assertThat(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PRM_DISPLAY_DAILY_CHECK'", String.class))
                .doesNotContain("VIOLATED");
        clock.set(NOW.plusDays(1).plusMonths(6));
        jobs.purge();
        assertThat(exhibitions.versions(id)).hasSize(1);
        clock.set(NOW.plusDays(2).plusMonths(6));
        jobs.purge();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", Integer.class, id)).isZero();
        clock.set(NOW);
        assertThat(no(create("다음", NOW, null))).isNotEqualTo(no).startsWith("EXH2612-");
    }

    @Test
    @DisplayName("겹침: 같은 승인 두 번, 승인과 저장, 승인과 반려가 함께 와도 하나만 되고 버전은 하나다. 함께 만든 기획전의 번호는 겹치지 않는다")
    void races() throws Exception {
        for (int round = 0; round < 5; round++) {
            clean();
            long id = create("Black Friday", NOW.minusHours(1), null);
            review(id);
            int v = ver(id);
            List<Object> r = together(List.of(() -> as(APPROVER, () -> { exhibitions.approve(id, v, null, null, APPROVER); return "승인"; }),
                    () -> as(APPROVER, () -> { exhibitions.approve(id, v, null, null, APPROVER); return "승인"; }), () -> as(APPROVER, () -> { exhibitions.reject(id, v, "반려"); return "반려"; }),
                    () -> as(WRITER, () -> { exhibitions.revoke(id, v, "철회"); return "철회"; })));
            assertThat(r.stream().filter(String.class::isInstance)).as(r.toString()).hasSize(1);
            assertThat(r).allMatch(x -> x instanceof String || x instanceof BusinessException || x instanceof com.shop.common.persistence.RowVersionConflictException);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_PUBLISH_HIST WHERE EXHIBITION_ID = ?", Integer.class, id)).isEqualTo(r.contains("승인") ? 1 : 0);
        }
        List<Object> ids = together(Collections.nCopies(6, () -> create("함께", NOW, null)));
        assertThat(ids).allMatch(Long.class::isInstance);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT EXHIBITION_NO) - COUNT(*) FROM PRM_EXHIBITION", Integer.class)).isZero();
    }

    @Test
    @DisplayName("겹침: 예약 공개 작업과 예약 거두기가 함께 와도, 거둔 것이 이기면 고객에게 보이지 않고 작업이 이기면 버전 하나로 보인다")
    void publishVersusUnschedule() throws Exception {
        for (int round = 0; round < 5; round++) {
            clean();
            clock.set(NOW);
            long id = create("Black Friday", NOW.plusHours(1), null);
            review(id);
            approve(id, null, null);
            clock.set(NOW.plusHours(1));
            int v = ver(id);
            together(List.of(() -> jobs.publish(), () -> as(WRITER, () -> { exhibitions.unschedule(id, v); return "거둠"; })));
            if ("DRAFT".equals(state(id))) unseen(id);
            else {
                assertThat(state(id)).isEqualTo("PUBLISHED");
                assertThat(name(id)).isEqualTo("Black Friday");
            }
        }
    }

    private static List<Object> together(List<Callable<Object>> work) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(work.size())) {
            List<Future<Object>> fs = work.stream().map(j -> pool.submit(() -> {
                start.await();
                try {
                    return j.call();
                } catch (Exception e) {
                    return e;
                }
            })).toList();
            start.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        }
    }

    // ---------------------------------------------------------------- HTTP

    record Login(jakarta.servlet.http.Cookie session, jakarta.servlet.http.Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"" + loginId + "\", \"password\": \"Shop!Pass2026\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"" + sms.lastCode("0109000" + String.format("%04d", adminId)) + "\"}"))
                .andExpect(status().isNoContent());
        return l;
    }

    interface Work { void run() throws Exception; }

    private void withAdmins(Work work) throws Exception {
        List<Map<String, Object>> saved = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, LAST_LOGIN_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 3)");
        try {
            String hash = passwords.encode("Shop!Pass2026");
            for (long id : new long[]{1, 3})
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt("0109000" + String.format("%04d", id)), id);
            work.run();
        } finally {
            for (Map<String, Object> a : saved)
                jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, LAST_LOGIN_AT = ? WHERE ADMIN_USER_ID = ?", a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"),
                        a.get("LAST_LOGIN_AT"), a.get("ADMIN_USER_ID"));
        }
    }

    @Test
    @DisplayName("HTTP: 고객은 로그인 없이 보고, 없는 번호와 승인 전 번호의 404가 똑같다. 관리자 API는 고객과 권한 없는 관리자를 막고, 이미지는 다시 만들어 저장한다")
    void http() throws Exception {
        withAdmins(() -> {
            long draft = create("SECRET", NOW.minusHours(1), null), shown = live("Shown", null);
            String a = mvc.perform(get("/api/exhibitions/" + no(draft)).header("X-Sales-Channel", "PC")).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
            String b = mvc.perform(get("/api/exhibitions/EXH2612-9999").header("X-Sales-Channel", "PC")).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
            String trace = "\"traceId\":\"[^\"]*\"";   // 요청마다 다른 번호
            assertThat(a.replace(no(draft), "#").replaceAll(trace, "")).isEqualTo(b.replace("EXH2612-9999", "#").replaceAll(trace, ""));
            assertThat(mvc.perform(get("/api/exhibitions").header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).contains("Shown").doesNotContain("SECRET");
            mvc.perform(get("/api/exhibitions/" + no(shown)).header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Shown")).andExpect(jsonPath("$.sections[0].alt").isEmpty());
            mvc.perform(get("/api/exhibitions/" + no(shown) + "/sections/" + tabOf("코트") + "/products").header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].styleNo").exists());
            mvc.perform(get("/api/products/" + COAT + "/exhibitions").header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Shown"));
            mvc.perform(get("/api/notices")).andExpect(status().isOk());
            mvc.perform(get("/api/notices/important")).andExpect(status().isOk());

            String url = "/api/admin/exhibitions";
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            Login md = login("plan.lee", 3), root = login("admin.root", 1);
            for (String u : List.of(url, url + "/" + draft, url + "/campaigns", "/api/admin/notices")) mvc.perform(md.with(get(u))).andExpect(status().isForbidden());
            mvc.perform(root.with(get(url))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(2)).andExpect(jsonPath("$.items[0].visible").value(true)).andExpect(jsonPath("$.items[1].visible").value(false));
            mvc.perform(root.with(get(url + "/" + draft))).andExpect(status().isOk()).andExpect(jsonPath("$.actions[?(@.action == 'REQUEST_REVIEW')].allowed").value(true)).andExpect(jsonPath("$.changedItems").isEmpty());
            MockMultipartFile img = new MockMultipartFile("image", "a.png", "image/png", com.shop.common.photo.PhotoSanitizerTest.bytes(new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png"));
            MvcResult up = mvc.perform(multipart(url + "/images").file(img).cookie(root.session, root.csrf).header("X-CSRF-Token", root.csrf.getValue())).andExpect(status().isCreated()).andReturn();
            mvc.perform(get(com.jayway.jsonpath.JsonPath.<String>read(up.getResponse().getContentAsString(), "$.url"))).andExpect(status().isOk());
            mvc.perform(root.with(post(url + "/" + draft + "/request-review")).contentType(MediaType.APPLICATION_JSON).content("{\"rowVersion\": " + ver(draft) + "}")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.actions[?(@.action == 'APPROVE')].reason").value("SAME_ADMIN"));
            mvc.perform(root.with(post(url + "/" + draft + "/approve")).contentType(MediaType.APPLICATION_JSON).content("{\"rowVersion\": " + ver(draft) + "}")).andExpect(status().isConflict());
        });
    }
}
