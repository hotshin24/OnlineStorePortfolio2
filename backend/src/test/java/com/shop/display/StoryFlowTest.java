package com.shop.display;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.service.*;
import com.shop.display.service.ContentService.*;
import com.shop.display.service.StoryQueryService.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 코디·룩북·매거진 (PM-404 B, 전시상담2 확정표 2장). 실제 MySQL */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DisplayFlowTest.Clocks.class})
class StoryFlowTest {

    static final long WRITER = 1, APPROVER = 7;
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final SalesChannel PC = SalesChannel.PC;
    static final String IMG = "contents/ab/0123456789abcdef0123456789abcdef-1200x800.jpg", COAT = "MW26FWCT001";

    @Autowired JdbcTemplate jdbc;
    @Autowired DisplayFlowTest.MovableClock clock;
    @Autowired ContentService contents;
    @Autowired StoryQueryService stories;
    @Autowired DisplayJobs jobs;
    @Autowired com.shop.display.mapper.DisplayMapper mapper;
    @Autowired MockMvc mvc;
    long style, color, sku, otherSku;

    @BeforeEach
    void start() {
        clock.set(NOW);
        clean();
        style = jdbc.queryForObject("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?", Long.class, COAT);
        color = jdbc.queryForObject("SELECT MIN(STYLE_COLOR_ID) FROM PRD_STYLE_COLOR WHERE STYLE_ID = ? AND DISPLAY_YN = 'Y'", Long.class, style);
        sku = jdbc.queryForObject("SELECT MIN(SKU_ID) FROM PRD_SKU WHERE STYLE_COLOR_ID = ?", Long.class, color);
        otherSku = jdbc.queryForObject("SELECT MIN(SKU_ID) FROM PRD_SKU WHERE STYLE_COLOR_ID != ?", Long.class, color);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_DISPLAY_CONTENT'");
        jdbc.update("DELETE FROM PRM_DISPLAY_PUBLISH_HIST WHERE DISPLAY_CONTENT_ID IS NOT NULL");
        jdbc.update("DELETE FROM ORD_CART WHERE DISPLAY_CONTENT_ID IS NOT NULL");
        jdbc.update("DELETE FROM PRM_DISPLAY_SECTION_ITEM WHERE DISPLAY_CONTENT_ID IS NOT NULL");
        jdbc.update("DELETE FROM PRM_DISPLAY_CONTENT_PRODUCT");
        jdbc.update("DELETE FROM PRM_DISPLAY_CONTENT");
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRM_DISPLAY_CONTENT'");
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'DISPLAY_CONTENT_NO'");
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%USAGE_EXPIRED%' OR SEND_KEY_VAL LIKE '%OPENING_REFUSED%'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'PRM_DISPLAY%')");
    }

    // ---- 도우미

    private static <T> T as(long admin, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(admin), s::get);
    }

    private static void run(long admin, Runnable r) {
        as(admin, () -> { r.run(); return null; });
    }

    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private ProductInput tag(String x, String y) {
        return new ProductInput(style, color, sku, new BigDecimal(x), new BigDecimal(y));
    }

    private static BlockInput text(String heading, String body) {
        return new BlockInput("TEXT", "t1", heading, body, null, null, null, null);
    }

    private static BlockInput photo(String alt, ProductInput... p) {
        return new BlockInput("PHOTO", "p1", null, null, IMG, alt, "설명", List.of(p));
    }

    private Input magazine(Integer ver, String title, LocalDateTime start, LocalDateTime end, LocalDate usage, BlockInput... blocks) {
        return new Input(ver, "MAGAZINE", null, title, "요약", IMG, "코트를 입은 사람", start, end, null, usage, null, false, null, List.of(blocks));
    }

    private Input full(Integer ver, String title, LocalDateTime start, LocalDateTime end, LocalDate usage) {
        return magazine(ver, title, start, end, usage, text("겨울", "<b>글자 그대로</b>"), photo("눈 오는 거리", tag("42.5", "31.25")));
    }

    private static Input blank(Integer ver, String title) {
        return new Input(ver, "MAGAZINE", null, title, null, null, null, null, null, null, null, null, null, null, null);
    }

    private int ver(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_DISPLAY_CONTENT WHERE DISPLAY_CONTENT_ID = ?", Integer.class, id);
    }

    private String state(long id) {
        return jdbc.queryForObject("SELECT DISPLAY_STATUS_CD FROM PRM_DISPLAY_CONTENT WHERE DISPLAY_CONTENT_ID = ?", String.class, id);
    }

    private String no(long id) {
        return jdbc.queryForObject("SELECT CONTENT_NO FROM PRM_DISPLAY_CONTENT WHERE DISPLAY_CONTENT_ID = ?", String.class, id);
    }

    private long create(Input in) {
        return as(WRITER, () -> contents.create(in, WRITER));
    }

    private void review(long id) {
        run(WRITER, () -> contents.requestReview(id, ver(id), WRITER));
    }

    private void approve(long id, String reason) {
        run(APPROVER, () -> contents.approve(id, ver(id), reason, null, APPROVER));
    }

    private long live(Input in) {
        long id = create(in);
        review(id);
        approve(id, null);
        return id;
    }

    private void unseen(long id) {
        String no = no(id);
        for (SalesChannel c : SalesChannel.values()) {
            assertThat(stories.list(c, null, null, null).items()).extracting(StoryView::contentNo).doesNotContain(no);
            fails(ErrorCode.STORY_NOT_FOUND, () -> stories.story(c, no));
            assertThat(stories.ofProduct(c, COAT)).extracting(StoryLink::contentNo).doesNotContain(no);
        }
    }

    // ---- 시험

    @Test
    @DisplayName("임시 저장: 제목과 종류만으로 저장하고, 검수를 요청할 때 모자란 칸을 모두 알려 준다. 채운 뒤에도 승인 전에는 고객에게 없다. 쓴 사람은 승인하지 못한다")
    void draftThenReview() {
        long id = create(blank(null, "빈 글"));
        assertThatThrownBy(() -> review(id)).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.DISPLAY_INCOMPLETE);
            assertThat(e.properties().get("missing")).isEqualTo(List.of("thumbnail", "thumbnailAlt", "startAt", "blocks"));
        });
        run(WRITER, () -> contents.update(id, magazine(ver(id), "빈 글", NOW, null, null, text(null, null), photo(null)), WRITER));
        assertThat(contents.detail(id, WRITER, List.of()).get("missing")).isEqualTo(List.of("blocks.t1.body", "blocks.p1.alt"));
        run(WRITER, () -> contents.update(id, full(ver(id), "겨울 이야기", NOW, null, null), WRITER));
        unseen(id);
        review(id);
        unseen(id);
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> run(WRITER, () -> contents.approve(id, ver(id), null, null, WRITER)));
        approve(id, null);
        assertThat(state(id)).isEqualTo("PUBLISHED");
        assertThat(mapper.countCheck("CONTENT_VERSION")).isZero();
    }

    @Test
    @DisplayName("고객 화면: 블록이 적은 차례대로 나오고, 사진의 크기와 점의 자리, 입은 사이즈, 상품 카드가 함께 온다. 종류 탭은 글이 있는 것만")
    void customerView() {
        long id = live(full(null, "겨울 이야기", NOW.minusHours(1), null, null));
        StoryDetail s = stories.story(PC, no(id));
        assertThat(s.blocks()).extracting(Block::kind).containsExactly("HEADING", "TEXT", "IMAGE");
        assertThat(s.blocks().get(1).text()).isEqualTo("<b>글자 그대로</b>");
        assertThat(s.blocks().get(2).images().getFirst()).satisfies(i -> {
            assertThat(i.width()).isEqualTo(1200);
            assertThat(i.height()).isEqualTo(800);
            assertThat(i.url()).isEqualTo("/media/" + IMG);
            assertThat(i.tags()).singleElement().satisfies(t -> { assertThat(t.x()).isEqualByComparingTo("42.5"); assertThat(t.y()).isEqualByComparingTo("31.25"); assertThat(t.wornSize()).isNotNull(); });
        });
        assertThat(s.products()).singleElement().satisfies(p -> { assertThat(p.card().styleNo).isEqualTo(COAT); assertThat(p.featuredStyleColorId()).isEqualTo(color); });
        assertThat(stories.list(PC, null, null, null).types()).containsExactly("MAGAZINE");
        assertThat(stories.list(PC, "LOOK", null, null).items()).isEmpty();
        assertThat(stories.ofProduct(PC, COAT)).extracting(StoryLink::contentNo).containsExactly(no(id));
    }

    @Test
    @DisplayName("상품이 내려가면 사진의 점과 상품 목록에서 함께 빠지고 글은 남는다. 다시 올라오면 돌아온다")
    void hiddenProduct() {
        long id = live(full(null, "겨울 이야기", NOW.minusHours(1), null, null));
        try {
            jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'N' WHERE STYLE_COLOR_ID = ?", color);
            StoryDetail s = stories.story(PC, no(id));
            assertThat(s.products()).isEmpty();
            assertThat(s.blocks().get(2).images().getFirst().tags()).isEmpty();
        } finally {
            jdbc.update("UPDATE PRD_STYLE_COLOR SET DISPLAY_YN = 'Y' WHERE STYLE_COLOR_ID = ?", color);
        }
        assertThat(stories.story(PC, no(id)).products()).hasSize(1);
    }

    @Test
    @DisplayName("공개 중에 고쳐 저장하면 작성이 되고 고객은 앞 판을 본다. 필수 칸을 비워 둔 채로도 바로 숨길 수 있고, 숨긴 것은 승인 없이 돌아오지 않는다")
    void editWhileLiveAndHide() {
        long id = live(full(null, "처음 제목", NOW.minusHours(1), null, null));
        run(WRITER, () -> contents.update(id, new Input(ver(id), "MAGAZINE", null, "고치는 중", null, null, null, NOW.minusHours(1), null, null, null, null, null, null, null), WRITER));
        assertThat(state(id)).isEqualTo("DRAFT");
        assertThat(stories.story(PC, no(id)).head().title()).isEqualTo("처음 제목");
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> run(WRITER, () -> contents.update(id, full(ver(id), "시작을 바꿈", NOW.plusDays(1), null, null), WRITER)));
        run(APPROVER, () -> contents.emergencyHide(id, ver(id), "사진 항의"));
        assertThat(state(id)).isEqualTo("EMERGENCY_HIDDEN");
        unseen(id);
        run(WRITER, () -> contents.update(id, full(ver(id), "고친 제목", NOW.minusHours(1), null, null), WRITER));
        unseen(id);
        review(id);
        approve(id, null);
        assertThat(stories.story(PC, no(id)).head().title()).isEqualTo("고친 제목");
        assertThat(contents.versions(id)).hasSize(2);
    }

    @Test
    @DisplayName("사진 사용 기한: 지난 것은 승인하지 못하고, 노출 종료보다 먼저 오면 그날 끝까지만 보이고 배치가 끝내며 담당자에게 알린다")
    void usagePeriod() {
        long late = create(full(null, "지난 사진", NOW, null, LocalDate.of(2026, 12, 5)));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> review(late));
        long id = live(full(null, "오늘까지", NOW.minusHours(1), NOW.plusDays(30), LocalDate.of(2026, 12, 6)));
        assertThat(contents.detail(id, WRITER, List.of())).containsEntry("usageState", "ENDS_BEFORE_POST").containsEntry("usageUntil", LocalDate.of(2026, 12, 6));
        clock.set(LocalDateTime.of(2026, 12, 6, 23, 59, 59));
        assertThat(stories.story(PC, no(id))).isNotNull();
        clock.set(LocalDateTime.of(2026, 12, 7, 0, 0));
        unseen(id);   // 배치가 돌기 전에도
        jobs.publish();
        assertThat(state(id)).isEqualTo("ENDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%USAGE_EXPIRED%'", Integer.class)).isPositive();
    }

    @Test
    @DisplayName("예약: 때가 되면 공개하고, 그사이 사용 기한이 지났으면 공개하지 않고 작성으로 돌려 알린다")
    void scheduled() {
        long ok = live(full(null, "내일", NOW.plusDays(1), null, null)), late = live(full(null, "모레", NOW.plusDays(2), null, LocalDate.of(2026, 12, 7)));
        assertThat(state(ok)).isEqualTo("SCHEDULED");
        clock.set(NOW.plusDays(2));
        jobs.publish();
        assertThat(state(ok)).isEqualTo("PUBLISHED");
        assertThat(stories.story(PC, no(ok))).isNotNull();
        assertThat(state(late)).isEqualTo("DRAFT");
        unseen(late);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%OPENING_REFUSED%'", Integer.class)).isPositive();
    }

    @Test
    @DisplayName("거절: 사진 밖 자리, 한쪽만 적은 자리, 소수 셋째 자리, 남의 사이즈, 같은 컬러 두 번, 겹친 이름, 표시 문구 없는 협찬, 사진이 둘인 코디, 밖에서 온 사진 주소")
    void refuses() {
        for (ProductInput p : List.of(tag("100.01", "1"), tag("-0.01", "1"), tag("1.001", "1"), new ProductInput(style, color, null, BigDecimal.ONE, null), new ProductInput(style, color, otherSku, null, null)))
            fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(magazine(null, "x", NOW, null, null, photo("a", p))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(magazine(null, "x", NOW, null, null, photo("a", tag("1", "1"), tag("2", "2")))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(magazine(null, "x", NOW, null, null, text("a", "b"), text("c", "d"))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(magazine(null, "x", NOW, null, null, new BlockInput("PHOTO", "p", null, null, "https://evil.example/a.jpg", "a", null, null))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(new Input(null, "MAGAZINE", null, "x", null, null, null, null, null, null, null, null, true, " ", null)));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(new Input(null, "LOOK", null, "x", null, null, null, null, null, null, null, null, null, null, List.of(photo("a"), new BlockInput("PHOTO", "p2", null, null, IMG, "b", null, null)))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> create(new Input(null, "VIDEO", null, "x", null, null, null, null, null, null, null, null, null, null, null)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_CONTENT", Integer.class)).isZero();
        create(magazine(null, "경계", NOW, null, null, photo("a", tag("0", "100"))));
    }

    @Test
    @DisplayName("지우기와 정리: 공개한 적 없는 것만 지운다. 여섯 달 뒤 정리하면 번호를 다시 쓰지 않는다. 공개한 적 없는 빈 글은 철회 대신 지우라고 알린다")
    void deleteAndPurge() {
        long blank = create(blank(null, "빈 글")), shown = live(full(null, "공개", NOW.minusHours(1), null, null));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> contents.revoke(blank, ver(blank), "그만둠")));
        run(WRITER, () -> contents.delete(blank, ver(blank), WRITER));
        run(WRITER, () -> contents.revoke(shown, ver(shown), "그만둠"));
        String used = no(shown);
        clock.set(NOW.plusMonths(6).plusDays(1));
        jobs.purge();   // 게시 버전이 먼저 없어지고
        jobs.purge();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_CONTENT", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'DISPLAY_CONTENT_NO'", Integer.class)).isEqualTo(2);
        clock.set(NOW);
        assertThat(no(create(blank(null, "새 글")))).isGreaterThan(used);
    }

    @Test
    @DisplayName("동시에: 같은 화면에서 승인과 긴급 숨김이 겹치면 하나만 되고, 여럿이 만들어도 번호가 겹치지 않는다")
    void concurrent() throws Exception {
        long id = live(full(null, "처음", NOW.minusHours(1), null, null));
        run(WRITER, () -> contents.update(id, full(ver(id), "둘째", NOW.minusHours(1), null, null), WRITER));
        review(id);
        int v = ver(id);
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            CountDownLatch go = new CountDownLatch(1);
            Future<Boolean> a = pool.submit(() -> { go.await(); try { run(APPROVER, () -> contents.approve(id, v, "WORDING_CHANGE", null, APPROVER)); return true; } catch (RuntimeException e) { return false; } });
            Future<Boolean> b = pool.submit(() -> { go.await(); try { run(WRITER, () -> contents.emergencyHide(id, v, "항의")); return true; } catch (RuntimeException e) { return false; } });
            go.countDown();
            assertThat(a.get() ^ b.get()).isTrue();
            if (b.get()) unseen(id); else assertThat(stories.story(PC, no(id)).head().title()).isEqualTo("둘째");
            List<Future<Long>> made = new ArrayList<>();
            for (int i = 0; i < 8; i++) made.add(pool.submit(() -> create(blank(null, "동시"))));
            Set<String> nos = new HashSet<>();
            for (Future<Long> f : made) nos.add(no(f.get()));
            assertThat(nos).hasSize(8);
        }
    }

    @Test
    @DisplayName("HTTP: 없는 번호와 승인 전 번호는 같은 404다. 관리자 주소는 로그인이 필요하다")
    void http() throws Exception {
        long draft = create(full(null, "SECRET", NOW, null, null)), shown = live(full(null, "Shown", NOW.minusHours(1), null, null));
        mvc.perform(get("/api/stories/" + no(draft)).header("X-Sales-Channel", "PC")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("STORY_NOT_FOUND"));
        mvc.perform(get("/api/stories/CNT2612-9999").header("X-Sales-Channel", "PC")).andExpect(status().isNotFound());
        mvc.perform(get("/api/stories/" + no(shown)).header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Shown")).andExpect(jsonPath("$.products[0].styleNo").value(COAT))
                .andExpect(jsonPath("$.products[0].featuredStyleColorId").value(color));
        assertThat(mvc.perform(get("/api/stories").header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).contains("Shown").doesNotContain("SECRET");
        mvc.perform(get("/api/products/" + COAT + "/stories").header("X-Sales-Channel", "PC")).andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("Shown"));
        mvc.perform(get("/api/admin/display-contents")).andExpect(status().isUnauthorized());
    }
}
