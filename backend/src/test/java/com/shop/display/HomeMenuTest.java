package com.shop.display;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.service.*;
import com.shop.display.service.HomePageService.*;
import com.shop.display.service.MenuAdminService.*;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 메인 화면 편성(PM-199 A)과 고객 메뉴(PM-401 A). 실제 MySQL. 처음 메뉴는 이관 파일이 넣은 것을 그대로 본다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DisplayFlowTest.Clocks.class})
class HomeMenuTest {

    static final long WRITER = 1, APPROVER = 7;
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final SalesChannel PC = SalesChannel.PC;
    static final String IMG = "contents/ab/0123456789abcdef0123456789abcdef-1200x800.jpg", COAT = "MW26FWCT001";

    @Autowired JdbcTemplate jdbc;
    @Autowired DisplayFlowTest.MovableClock clock;
    @Autowired HomePageService pages;
    @Autowired HomeQueryService homes;
    @Autowired MenuService menus;
    @Autowired MenuAdminService admin;
    @Autowired ProductQueryService products;
    @Autowired DisplayJobs jobs;
    @Autowired com.shop.display.mapper.DisplayMapper mapper;
    @Autowired MockMvc mvc;
    long coat, menu;

    @BeforeEach
    void start() {
        clock.set(NOW);
        clean();
        coat = jdbc.queryForObject("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?", Long.class, COAT);
        menu = as(WRITER, () -> admin.create(new MenuInput(null, null, "test-new", "신상품", "New", 1, null, null), WRITER));
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_DISPLAY_PAGE'");
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM IN ('PRM_DISPLAY_PAGE', 'PRM_DISPLAY_CATEGORY')");
        jdbc.update("DELETE FROM PRM_DISPLAY_TARGET WHERE DISPLAY_SECTION_ITEM_ID IS NOT NULL");   // 예시 자료의 노출 대상
        jdbc.update("DELETE FROM PRM_DISPLAY_SECTION_ITEM");
        jdbc.update("DELETE FROM PRM_DISPLAY_SECTION");
        jdbc.update("UPDATE PRM_DISPLAY_PAGE SET PREVIOUS_DISPLAY_PAGE_ID = NULL");
        jdbc.update("DELETE FROM PRM_DISPLAY_PAGE");
        String mine = "(SELECT DISPLAY_CATEGORY_ID FROM PRM_DISPLAY_CATEGORY WHERE DEPTH1_CD LIKE 'test-%')";
        jdbc.update("DELETE FROM PRM_DISPLAY_RULE WHERE DISPLAY_CATEGORY_ID IN " + mine);
        jdbc.update("DELETE FROM PRM_DISPLAY_EXCEPTION WHERE DISPLAY_CATEGORY_ID IN " + mine);
        jdbc.update("UPDATE PRM_DISPLAY_CATEGORY SET USE_YN = 'Y', STOP_REASON_CD = NULL, STOP_REASON_CN = NULL, SUCCESSOR_DISPLAY_CATEGORY_ID = NULL WHERE DEPTH1_CD LIKE 'test-%'");
        jdbc.update("DELETE FROM PRM_DISPLAY_CATEGORY WHERE DEPTH1_CD LIKE 'test-%' AND DEPTH2_CD IS NOT NULL");
        jdbc.update("DELETE FROM PRM_DISPLAY_CATEGORY WHERE DEPTH1_CD LIKE 'test-%'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'PRM_DISPLAY%')");
    }

    // ---- 도우미

    private static <T> T as(long who, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(who), s::get);
    }

    private static void run(long who, Runnable r) {
        as(who, () -> { r.run(); return null; });
    }

    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private int menuVer(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_DISPLAY_CATEGORY WHERE DISPLAY_CATEGORY_ID = ?", Integer.class, id);
    }

    private void rules(long id, RuleInput... r) {
        run(WRITER, () -> admin.rules(id, new RulesInput(menuVer(id), List.of(r)), WRITER));
    }

    private void items(long id, MenuAdminService.ItemInput... i) {
        run(WRITER, () -> admin.items(id, new ItemsInput(menuVer(id), List.of(i)), WRITER));
    }

    private static RuleInput rule(String type, String inclusion, Long target, LocalDateTime start, LocalDateTime end) {
        return new RuleInput(type, inclusion, target, null, start, end, true, "EXCLUDE".equals(inclusion) ? "시험" : null);
    }

    private List<String> in(String path) {
        return menus.products(PC, path, null, null, null, 100).items().stream().map(c -> c.styleNo).toList();
    }

    private Set<String> where(String condition) {
        Set<String> visible = new HashSet<>(products.list(PC, null, null, ProductQueryService.Sort.NEW, null, 100).items().stream().map(c -> c.styleNo).toList());
        visible.retainAll(jdbc.queryForList("SELECT s.STYLE_NO FROM PRD_STYLE s WHERE " + condition, String.class));
        return visible;
    }

    private int ver(long page) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_DISPLAY_PAGE WHERE DISPLAY_PAGE_ID = ?", Integer.class, page);
    }

    private String state(long page) {
        return jdbc.queryForObject("SELECT DISPLAY_STATUS_CD FROM PRM_DISPLAY_PAGE WHERE DISPLAY_PAGE_ID = ?", String.class, page);
    }

    private static HomePageService.ItemInput open(Long style, Long menuId, String url) {
        return new HomePageService.ItemInput(style, null, null, null, menuId, url, null, null, null, IMG, IMG, "사진", null, null);
    }

    private static SectionInput banner(HomePageService.ItemInput... i) {
        return new SectionInput("BANNER", "HERO", null, null, null, null, null, null, null, null, null, List.of(i));
    }

    private static SectionInput list(Long... styles) {
        return new SectionInput("PRODUCT_LIST", null, "Picks", null, "/category", null, null, null, null, null, null,
                Arrays.stream(styles).map(s -> new HomePageService.ItemInput(s, null, null, null, null, null, null, null, null, null, null, null, null, null)).toList());
    }

    private static SectionInput text(String t) {
        return new SectionInput("TEXT", null, null, t, null, null, null, null, null, null, null, null);
    }

    private static SectionInput newIn(Long menuId, String gender, int limit) {
        return new SectionInput("AUTO", null, "New In", null, null, menuId, gender, limit, null, null, null, null);
    }

    private void save(long id, LocalDateTime start, LocalDateTime end, SectionInput... s) {
        run(WRITER, () -> pages.update(id, new HomePageService.Input(ver(id), "메인", "바꿈", null, null, null, start, end, List.of(s)), WRITER));
    }

    private long draft(LocalDateTime start, LocalDateTime end, SectionInput... s) {
        long id = as(WRITER, () -> pages.create(null, WRITER));
        save(id, start, end, s);
        return id;
    }

    private long approved(LocalDateTime start, LocalDateTime end, SectionInput... s) {
        long id = draft(start, end, s);
        run(WRITER, () -> pages.requestReview(id, ver(id)));
        run(APPROVER, () -> pages.approve(id, ver(id), APPROVER));
        return id;
    }

    private Integer shown() {
        return homes.home(PC).version();
    }

    private int version(long id) {
        return jdbc.queryForObject("SELECT PAGE_VER FROM PRM_DISPLAY_PAGE WHERE DISPLAY_PAGE_ID = ?", Integer.class, id);
    }

    private List<String> violations() {
        return java.util.stream.Stream.of("HOME_CHANGED_AFTER_APPROVAL", "MENU_BROKEN").flatMap(r -> mapper.check(r, 10).stream().map(i -> r + ":" + i)).toList();
    }

    // ---------------------------------------------------------------- 메뉴

    @Test
    @DisplayName("처음 메뉴: 모든 관리 분류에서 옛 목록과 상품, 순서, 개수가 같고 상품 상세의 경로도 같다")
    void sameAsCategories() {
        List<String> paths = jdbc.queryForList("SELECT CATEGORY_PATH_KEY_VAL FROM PRD_CATEGORY WHERE USE_YN = 'Y' AND DELETED_AT IS NULL AND CATEGORY_ID <= 88", String.class);
        assertThat(paths).hasSizeGreaterThan(80);
        Map<String, Long> counts = new HashMap<>();
        flat(menus.tree(PC), counts);
        for (String old : paths) {
            String path = old.toLowerCase().replace('_', '-');
            for (ProductQueryService.Gender g : new ProductQueryService.Gender[]{null, ProductQueryService.Gender.FEMALE}) {
                ProductQueryService.Page before = products.list(PC, old, g, ProductQueryService.Sort.PRICE_ASC, null, 100), after = menus.products(PC, path, g, ProductQueryService.Sort.PRICE_ASC, null, 100);
                assertThat(after.items()).as(old).extracting(c -> c.styleNo).containsExactlyElementsOf(before.items().stream().map(c -> c.styleNo).toList());
                assertThat(after.totalCnt()).as(old).isEqualTo(before.totalCnt());
            }
            assertThat(counts).as(old).containsKey(path);
            assertThat(menus.redirect(old).path()).isEqualTo(path);
        }
        for (ProductCard c : products.list(PC, null, null, ProductQueryService.Sort.NEW, null, 100).items()) {
            String category = jdbc.queryForObject("SELECT c.CATEGORY_PATH_KEY_VAL FROM PRD_STYLE s JOIN PRD_CATEGORY c ON c.CATEGORY_ID = s.CATEGORY_ID WHERE s.STYLE_NO = ?", String.class, c.styleNo);
            assertThat(menus.pathOf(PC, c.styleNo, null)).isEqualTo(category.toLowerCase().replace('_', '-'));
        }
        assertThat(violations()).isEmpty();
    }

    private static void flat(List<MenuService.MenuNode> nodes, Map<String, Long> out) {
        for (MenuService.MenuNode n : nodes) {
            out.put(n.pathKey(), n.styleCnt());
            flat(n.children(), out);
        }
    }

    @Test
    @DisplayName("조건: 없거나 모두 꺼지면 빈 메뉴, 같은 종류는 또는, 다른 종류는 그리고, 빼기가 앞선다. 시즌은 정한 시각에 바뀐다")
    void conditions() {
        assertThat(in("test-new")).isEmpty();
        long season = jdbc.queryForObject("SELECT SEASON_ID FROM PRD_STYLE WHERE STYLE_ID = ?", Long.class, coat), other = jdbc.queryForObject("SELECT MIN(SEASON_ID) FROM PRD_SEASON WHERE SEASON_ID <> ?", Long.class, season);
        LocalDateTime turn = NOW.plusDays(1);
        rules(menu, rule("SEASON", "INCLUDE", season, null, turn), rule("SEASON", "INCLUDE", other, turn, null));
        assertThat(in("test-new")).containsExactlyInAnyOrderElementsOf(where("SEASON_ID = " + season)).contains(COAT);
        clock.set(turn.minusSeconds(1));
        assertThat(in("test-new")).contains(COAT);
        clock.set(turn);
        assertThat(in("test-new")).doesNotContain(COAT).containsExactlyInAnyOrderElementsOf(where("SEASON_ID = " + other));
        clock.set(NOW);

        long category = jdbc.queryForObject("SELECT CATEGORY_ID FROM PRD_STYLE WHERE STYLE_ID = ?", Long.class, coat), brand = jdbc.queryForObject("SELECT BRAND_ID FROM PRD_STYLE WHERE STYLE_ID = ?", Long.class, coat);
        rules(menu, rule("SEASON", "INCLUDE", season, null, null), rule("SEASON", "INCLUDE", other, null, null), rule("CATEGORY", "INCLUDE", category, null, null));
        assertThat(in("test-new")).containsExactlyInAnyOrderElementsOf(where("CATEGORY_ID = " + category));
        rules(menu, rule("CATEGORY", "INCLUDE", category, null, null), rule("BRAND", "EXCLUDE", brand, null, null));
        assertThat(in("test-new")).as("빼기가 앞선다").doesNotContain(COAT);
        items(menu, new MenuAdminService.ItemInput(coat, "INCLUDE", null, null, null, null, null));
        assertThat(in("test-new")).as("직접 넣은 것은 조건보다 앞선다").contains(COAT);
        rules(menu, new RuleInput("CATEGORY", "INCLUDE", category, null, null, null, false, null));
        assertThat(in("test-new")).as("조건을 끄면 직접 넣은 것만").containsExactly(COAT);
        assertThat(admin.preview(menu, List.of(rule("CATEGORY", "INCLUDE", category, null, null))).get("productCnt")).isEqualTo((long) where("CATEGORY_ID = " + category).size());
        assertThat(in("test-new")).as("미리 보기는 저장하지 않는다").containsExactly(COAT);
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> rules(menu, new RuleInput("BRAND", "EXCLUDE", brand, null, null, null, true, " ")));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> rules(menu, rule("SEASON", "INCLUDE", season, null, null), rule("SEASON", "EXCLUDE", season, null, null)));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> rules(menu, rule("SEASON", "INCLUDE", 987654L, null, null)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRM_DISPLAY_CATEGORY' AND TARGET_ROW_ID = ?", Integer.class, menu)).as("거절한 것은 남지 않는다").isEqualTo(6);
    }

    @Test
    @DisplayName("고정: 맨 앞에 오고 쪽을 넘겨도 다시 나오지 않는다. 고객이 정렬을 고르면 고정은 없다")
    void pins() {
        List<String> all = products.list(PC, null, null, ProductQueryService.Sort.NEW, null, 100).items().stream().map(c -> c.styleNo).toList();
        long last = jdbc.queryForObject("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?", Long.class, all.getLast());
        rules(menu, jdbc.queryForList("SELECT CATEGORY_ID FROM PRD_CATEGORY WHERE CATEGORY_LEVEL_VAL = 1 AND USE_YN = 'Y'", Long.class).stream().map(c -> rule("CATEGORY", "INCLUDE", c, null, null)).toArray(RuleInput[]::new));
        assertThat(in("test-new")).containsExactlyElementsOf(all);
        items(menu, new MenuAdminService.ItemInput(last, "INCLUDE", 1, null, NOW.plusDays(1), null, null));
        List<String> seen = new ArrayList<>();
        String cursor = null;
        do {
            ProductQueryService.Page p = menus.products(PC, "test-new", null, null, cursor, 2);
            if (cursor == null) assertThat(p.totalCnt()).isEqualTo(all.size());
            p.items().forEach(c -> seen.add(c.styleNo));
            cursor = p.nextCursor();
        } while (cursor != null);
        assertThat(seen).hasSameElementsAs(all).doesNotHaveDuplicates().startsWith(all.getLast());
        assertThat(menus.products(PC, "test-new", null, ProductQueryService.Sort.NEW, null, 100).items().getLast().styleNo).isEqualTo(all.getLast());
        clock.set(NOW.plusDays(1));
        assertThat(in("test-new")).containsExactlyElementsOf(all);
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> items(menu, new MenuAdminService.ItemInput(last, "INCLUDE", 1, null, null, null, null), new MenuAdminService.ItemInput(coat, "INCLUDE", 1, null, null, null, null)));
    }

    @Test
    @DisplayName("중지: 아래부터 중지하고, 중지한 메뉴는 사라지며 그 주소는 후속 메뉴로 간다. 상품 상세는 눌러 온 메뉴를 지킨다")
    void stop() {
        long child = as(WRITER, () -> admin.create(new MenuInput(null, "test-new", "sub", "하위", "Sub", 1, null, null), WRITER));
        long next = as(WRITER, () -> admin.create(new MenuInput(null, null, "test-next", "다음", "Next", 1, null, null), WRITER));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> admin.create(new MenuInput(null, "test-new", "sub", "또", "Again", 1, null, null), WRITER)));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> run(WRITER, () -> admin.create(new MenuInput(null, null, "Test_Bad", "x", "x", 1, null, null), WRITER)));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> admin.stop(menu, new StopInput(menuVer(menu), "MERGED", null, next), WRITER)));
        items(next, new MenuAdminService.ItemInput(coat, "INCLUDE", null, null, null, null, null));
        String usual = menus.pathOf(PC, COAT, null);
        assertThat(menus.pathOf(PC, COAT, "test-next")).isEqualTo("test-next");
        assertThat(menus.pathOf(PC, COAT, "test-new")).as("그 메뉴에 없는 상품").isEqualTo(usual);

        run(WRITER, () -> admin.stop(child, new StopInput(menuVer(child), "RESTRUCTURED", null, menu), WRITER));
        run(WRITER, () -> admin.stop(menu, new StopInput(menuVer(menu), "MERGED", null, next), WRITER));
        assertThat(menus.redirect("TEST-NEW/SUB").path()).as("후속의 후속").isEqualTo("test-next");
        assertThat(menus.redirect("/nothing").path()).isNull();
        assertThat(menus.tree(PC)).extracting(MenuService.MenuNode::pathKey).contains("test-next").doesNotContain("test-new");
        assertThat(in("test-new")).isEmpty();
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(WRITER, () -> admin.resume(child, menuVer(child), WRITER)));
        run(WRITER, () -> admin.stop(next, new StopInput(menuVer(next), "SEASON_END", null, null), WRITER));
        assertThat(menus.redirect("test-new").path()).isNull();
        assertThat(violations()).isEmpty();
        assertThatThrownBy(() -> run(WRITER, () -> admin.resume(menu, 0, WRITER))).isInstanceOf(RowVersionConflictException.class);
        run(WRITER, () -> admin.resume(menu, menuVer(menu), WRITER));
        assertThat(menus.redirect("test-new").path()).isEqualTo("test-new");
        assertThat(admin.detail(menu).get("used")).isEqualTo(true);
    }

    // ---------------------------------------------------------------- 메인

    @Test
    @DisplayName("승인과 시각: 쓴 사람은 승인하지 못하고, 작업이 멈춰도 정한 시각에 바뀌며, 끝나면 앞 판이 다시 보인다")
    void schedule() {
        assertThat(shown()).as("판이 없으면 앱의 설정값").isNull();
        long first = draft(NOW.minusDays(1), null, text("1판"));
        run(WRITER, () -> pages.requestReview(first, ver(first)));
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> run(WRITER, () -> pages.approve(first, ver(first), WRITER)));
        assertThat(shown()).isNull();
        run(APPROVER, () -> pages.approve(first, ver(first), APPROVER));
        assertThat(shown()).isEqualTo(version(first));
        long event = approved(NOW.plusHours(1), NOW.plusHours(3), text("행사"));
        assertThat(state(event)).isEqualTo("SCHEDULED");
        clock.set(NOW.plusHours(1).minusSeconds(1));
        assertThat(shown()).isEqualTo(version(first));
        clock.set(NOW.plusHours(1));
        assertThat(shown()).as("작업 없이").isEqualTo(version(event));
        assertThat(jobs.publish().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(state(event)).isEqualTo("PUBLISHED");
        clock.set(NOW.plusHours(3));
        assertThat(shown()).isEqualTo(version(first));
        jobs.publish();
        assertThat(state(event)).isEqualTo("ENDED");
        assertThat(state(first)).isEqualTo("PUBLISHED");
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> save(first, NOW, null, text("몰래 고침")));
        assertThat(violations()).isEmpty();
    }

    @Test
    @DisplayName("긴급 숨김: 바로 앞 판이 보이고, 새 승인 없이는 돌아오지 않는다. 뒤 판 둘에 가려진 판만 끝난다. 되돌리기는 베낀 새 판이다")
    void hideAndRollback() {
        long a = approved(NOW.minusHours(3), null, text("가"));
        long b = approved(NOW.minusHours(2), null, text("나"));
        long c = approved(NOW.minusHours(1), null, text("다"));
        jobs.publish();
        assertThat(List.of(state(a), state(b), state(c))).containsExactly("ENDED", "PUBLISHED", "PUBLISHED");
        run(WRITER, () -> pages.emergencyHide(c, ver(c), "사진이 잘못됨"));
        assertThat(shown()).isEqualTo(version(b));
        jobs.publish();
        assertThat(shown()).isEqualTo(version(b));
        run(WRITER, () -> pages.requestReview(c, ver(c)));
        assertThat(shown()).isEqualTo(version(b));
        run(APPROVER, () -> pages.approve(c, ver(c), APPROVER));
        assertThat(shown()).isEqualTo(version(c));
        long back = as(WRITER, () -> pages.create(a, WRITER));
        assertThat(homes.preview(back, PC, null).sections()).extracting(HomeQueryService.Section::text).containsExactly("가");
        fails(ErrorCode.DISPLAY_INCOMPLETE, () -> run(WRITER, () -> pages.requestReview(back, ver(back))));
        save(back, NOW.minusHours(2), null, text("가"));
        run(WRITER, () -> pages.requestReview(back, ver(back)));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> run(APPROVER, () -> pages.approve(back, ver(back), APPROVER)));
        run(APPROVER, () -> pages.reject(back, ver(back), "시작 시각이 지난 판보다 앞섬"));
        run(WRITER, () -> pages.delete(back, ver(back), WRITER));
        run(WRITER, () -> pages.revoke(c, ver(c), "그만 씀"));
        assertThat(shown()).isEqualTo(version(b));
        clock.set(NOW.plusMonths(7));
        jobs.purge();
        assertThat(jdbc.queryForList("SELECT DISPLAY_PAGE_ID FROM PRM_DISPLAY_PAGE", Long.class)).containsExactly(b);
    }

    @Test
    @DisplayName("읽을 때 다시 봄: 숨긴 상품과 중지한 메뉴를 여는 칸은 빠지고, 빈 구역은 그리지 않는다. 신상품 줄은 메뉴와 성별로 고른다")
    void live() {
        items(menu, new MenuAdminService.ItemInput(coat, "INCLUDE", null, null, null, null, null));
        String gender = jdbc.queryForObject("SELECT TARGET_GENDER_CD FROM PRD_STYLE WHERE STYLE_ID = ?", String.class, coat);
        approved(NOW.minusHours(1), null, banner(open(coat, null, null), open(null, menu, null), open(null, null, "/category?gender=FEMALE")), list(coat), newIn(menu, gender, 8), newIn(null, null, 3), text("안내"));
        HomeQueryService.Home h = homes.home(PC);
        assertThat(h.sections()).extracting(HomeQueryService.Section::kind).containsExactly("BANNER", "PRODUCTS", "NEW_IN", "NEW_IN", "TEXT");
        assertThat(h.sections().getFirst().banners()).extracting(HomeQueryService.Banner::href).containsExactly("/products/" + COAT, "/category/test-new", "/category?gender=FEMALE");
        assertThat(h.sections().get(2).products()).extracting(c -> c.card().styleNo).containsExactly(COAT);
        assertThat(h.sections().get(3).products()).hasSize(3);
        jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN = 'N' WHERE STYLE_ID = ?", coat);
        try {
            run(WRITER, () -> admin.stop(menu, new StopInput(menuVer(menu), "SEASON_END", null, null), WRITER));
            h = homes.home(PC);
            assertThat(h.sections()).extracting(HomeQueryService.Section::kind).containsExactly("BANNER", "NEW_IN", "TEXT");
            assertThat(h.sections().getFirst().banners()).extracting(HomeQueryService.Banner::href).containsExactly("/category?gender=FEMALE");
            assertThat(homes.home(SalesChannel.APP).sections()).extracting(HomeQueryService.Section::kind).as("앱에서는 보이는 상품").contains("PRODUCTS");
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN = 'Y' WHERE STYLE_ID = ?", coat);
        }
    }

    @Test
    @DisplayName("기획전 칸: 끝난 기획전(501)과 아직 열지 않은 기획전(502)은 배너에서도 목록에서도 빠지고, 다른 칸은 그대로 보인다")
    void endedExhibition() {
        List<HomePageService.ItemInput> two = java.util.stream.Stream.of(501L, 502L).map(e -> new HomePageService.ItemInput(null, null, e, null, null, null, null, null, null, IMG, IMG, "사진", null, null)).toList();
        List<HomePageService.ItemInput> bare = java.util.stream.Stream.of(501L, 502L).map(e -> new HomePageService.ItemInput(null, null, e, null, null, null, null, null, null, null, null, null, null, null)).toList();
        approved(NOW.minusHours(1), null, banner(two.get(0), two.get(1), open(null, null, "/category")),
                new SectionInput("EXHIBITION_LIST", null, "기획전", null, null, null, null, null, null, null, null, bare), text("안내"));
        HomeQueryService.Home h = homes.home(PC);
        assertThat(h.sections()).extracting(HomeQueryService.Section::kind).containsExactly("BANNER", "TEXT");
        assertThat(h.sections().getFirst().banners()).extracting(HomeQueryService.Banner::href).containsExactly("/category");
    }

    @Test
    @DisplayName("거절: 바깥으로 나가는 주소, 사진 없는 배너, 여는 곳이 둘, 없는 상품, 개수 없는 신상품 줄")
    void refused() {
        long id = as(WRITER, () -> pages.create(null, WRITER));
        for (String bad : List.of("//evil.example", "javascript:alert(1)", "http://plain.example", "/\\evil.example", "/ evil"))
            fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, null, banner(open(null, null, bad))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, null, banner(open(coat, null, "/category"))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, null, list(987654L)));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, null, newIn(null, null, 41)));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, null, new SectionInput("BANNER", null, null, null, null, null, null, null, null, null, null, List.of())));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, null, banner(new HomePageService.ItemInput(coat, null, null, null, null, null, null, null, null, IMG, null, "사진", null, null))));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> save(id, NOW, NOW, text("끝이 시작과 같음")));
        assertThat(ver(id)).isZero();
        save(id, NOW, null, banner(open(null, null, "https://www.example.com/a")));
    }

    @Test
    @DisplayName("함께: 같은 시각에 시작하는 두 판은 하나만 승인되고, 같은 판을 둘이 저장하면 하나는 거절되고, 둘이 새 판을 만들면 번호가 다르다")
    void together() throws Exception {
        LocalDateTime start = NOW.plusDays(1);
        long a = draft(start, null, text("가")), b = draft(start, null, text("나"));
        for (long id : List.of(a, b)) run(WRITER, () -> pages.requestReview(id, ver(id)));
        assertThat(both(() -> run(APPROVER, () -> pages.approve(a, ver(a), APPROVER)), () -> run(APPROVER, () -> pages.approve(b, ver(b), APPROVER)))).isEqualTo(1);
        assertThat(List.of(state(a), state(b))).containsExactlyInAnyOrder("SCHEDULED", "IN_REVIEW");

        long c = as(WRITER, () -> pages.create(null, WRITER));
        int v = ver(c);
        Runnable save = () -> run(WRITER, () -> pages.update(c, new HomePageService.Input(v, "메인", null, null, null, null, null, null, List.of(text("하나"))), WRITER));
        assertThat(both(save, save)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_SECTION WHERE DISPLAY_PAGE_ID = ?", Integer.class, c)).isEqualTo(1);
        assertThat(both(() -> run(WRITER, () -> pages.create(null, WRITER)), () -> run(APPROVER, () -> pages.create(null, APPROVER)))).isEqualTo(2);
        int mv = menuVer(menu);
        Runnable rules = () -> run(WRITER, () -> admin.rules(menu, new RulesInput(mv, List.of(new RuleInput("GENDER", "INCLUDE", null, "FEMALE", null, null, true, null))), WRITER));
        assertThat(both(rules, rules)).isEqualTo(1);
    }

    /** @return 성공한 수 */
    private static int both(Runnable a, Runnable b) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CyclicBarrier gate = new CyclicBarrier(2);
            List<Future<Boolean>> done = java.util.stream.Stream.of(a, b).map(r -> pool.submit(() -> {
                gate.await();
                try {
                    r.run();
                    return true;
                } catch (BusinessException | RowVersionConflictException e) {
                    return false;
                }
            })).toList();
            int n = 0;
            for (Future<Boolean> f : done) if (f.get(60, TimeUnit.SECONDS)) n++;
            return n;
        }
    }

    @Test
    @DisplayName("HTTP: 로그인 없이 메인과 메뉴를 읽고, 관리자 주소는 로그인이 필요하다")
    void http() throws Exception {
        String ch = SalesChannel.HEADER;
        mvc.perform(get("/api/home").header(ch, "PC")).andExpect(status().isOk()).andExpect(jsonPath("$.sections").isEmpty());
        mvc.perform(get("/api/menus").header(ch, "PC")).andExpect(status().isOk()).andExpect(jsonPath("$[0].pathKey").exists());
        String path = menus.pathOf(PC, COAT, null);
        mvc.perform(get("/api/products?menu=" + path).header(ch, "PC")).andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.styleNo == '" + COAT + "')]").exists());
        mvc.perform(get("/api/products/" + COAT).header(ch, "PC")).andExpect(status().isOk()).andExpect(jsonPath("$.menuPathKey").value(path));
        mvc.perform(get("/api/menus/redirect?path=OUTER")).andExpect(status().isOk()).andExpect(jsonPath("$.path").value("outer"));
        mvc.perform(get("/api/admin/home-pages")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/display-menus")).andExpect(status().isUnauthorized());
    }
}
