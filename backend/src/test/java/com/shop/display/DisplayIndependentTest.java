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

/** 23번의 독립 시험: 승인하지 않은 내용이 고객 API로 나가지 않는가. 저장할 때마다 다른 표식을 모든 글 칸에 넣고, 어떤 차례로 처리해도 응답에는 승인된 표식만 있는지 본다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DisplayIndependentTest.Clocks.class})
class DisplayIndependentTest {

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
        @Bean @Primary MovableClock independentDisplayClock() {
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
        for (String t : List.of("PRM_DISPLAY_PUBLISH_HIST", "PRM_DISPLAY_EXCEPTION", "PRM_EXHIBITION_SECTION", "PRM_EXHIBITION", "PRM_NOTICE")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'EXHIBITION_NO'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID IN (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'PRM_DISPLAY%')");
    }


    /** 저장한 내용 하나 @param secret 고객에게는 언제나 보이면 안 되는 표식 (관리 이름, 상품 메모) */
    record Saved(String open, String secret, LocalDateTime start, LocalDateTime end) {}

    /** 시험이 따로 세는 상태 */
    static class Model {
        long id; String no; Saved draft, shown; String state = "DRAFT"; final Set<Long> authors = new HashSet<>();
        boolean visible(LocalDateTime now) { return shown != null && (shown.end == null || now.isBefore(shown.end)); }
    }

    static final java.util.regex.Pattern MARK = java.util.regex.Pattern.compile("zq\\d+zq");
    static final List<Long> ADMINS = List.of(1L, 7L, 9L);
    int marks;
    final Map<String, Integer> did = new TreeMap<>();
    final StringBuilder log = new StringBuilder();

    private String mark() { return "zq" + (++marks) + "zq"; }

    private static <T> T as(long admin, Supplier<T> s) { return ActorContext.callAs(Actor.admin(admin), s::get); }

    private int ver(String table, String key, long id) { return jdbc.queryForObject("SELECT ROW_VER FROM " + table + " WHERE " + key + " = ?", Integer.class, id); }

    private int ver(boolean notice, long id) { return notice ? ver("PRM_NOTICE", "NOTICE_ID", id) : ver("PRM_EXHIBITION", "EXHIBITION_ID", id); }

    private Saved content(Random r, LocalDateTime start) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime s = start != null ? start : now.plusHours(r.nextInt(30) - 10).withMinute(0);
        LocalDateTime base = s.isAfter(now) ? s : now;
        return new Saved(mark(), mark(), s, r.nextInt(3) == 0 ? null : base.plusHours(2 + r.nextInt(40)).withMinute(0).withSecond(0).withNano(0));
    }

    private Input exhibition(Integer ver, Saved c, Random r) {
        ItemInput a = new ItemInput(1L, null, 1, null, null, null, c.secret), b = new ItemInput(2L, null, null, null, null, null, c.secret), x = new ItemInput(4L, null, null, null, null, null, c.secret);
        List<SectionInput> tabs = new ArrayList<>();
        tabs.add(new SectionInput(null, "탭 " + c.open, "설명 " + c.open, null, null, null, null, null, null, null, true, r.nextBoolean() ? List.of(a, b) : List.of(b)));
        tabs.add(new SectionInput(null, "숨긴 탭 " + c.secret, null, null, null, null, null, null, null, null, false, List.of(x)));   // 쓰지 않는 탭
        if (r.nextBoolean()) tabs.add(new SectionInput(null, "나중 탭 " + c.secret, null, null, null, null, null, NOW.plusDays(90), null, null, true, List.of(x)));   // 아직 시작하지 않은 탭
        return new Input(ver, "SALE", null, "관리 " + c.secret, "이름 " + c.open, "요약 " + c.open, "혜택 " + c.open, null, null, null, c.start, c.end, null, true, 1, tabs);
    }

    private static NoticeService.Input notice(Integer ver, Saved c) {
        return new NoticeService.Input(ver, "GENERAL", "제목 " + c.open, "본문 " + c.open, false, c.start, c.end, null);
    }

    @RepeatedTest(20)
    @DisplayName("[23] 무작위 흐름: 저장, 검수, 반려, 승인, 예약, 거두기, 긴급 숨김, 철회, 시간 흐름, 공개 작업을 섞어도 고객의 모든 주소에는 승인된 표식만 있고, 보여야 할 때는 보인다")
    void onlyApprovedMarks(RepetitionInfo info) throws Exception {
        Random r = new Random(23_018L * info.getCurrentRepetition());
        log.append("seed ").append(info.getCurrentRepetition());
        List<Model> es = new ArrayList<>(), ns = new ArrayList<>();
        for (int step = 0; step < 45; step++) {
            boolean notice = r.nextInt(3) == 0;
            List<Model> list = notice ? ns : es;
            int dice = r.nextInt(100);
            if (dice < 14) {
                clock.set(LocalDateTime.now(clock).plusMinutes(20 + r.nextInt(600)));
                note("시간 " + LocalDateTime.now(clock));
            } else if (dice < 26) {
                assertThat(jobs.publish().batchRunStatusCd).isEqualTo("SUCCEEDED");
                LocalDateTime now = LocalDateTime.now(clock);
                for (List<Model> l : List.of(es, ns)) for (Model m : l) {
                    if (m.state.equals("SCHEDULED") && !m.draft.start.isAfter(now)) {
                        boolean over = m.draft.end != null && !m.draft.end.isAfter(now);
                        m.state = over ? "ENDED" : "PUBLISHED";
                        if (!over) m.shown = m.draft;
                    }
                    if (m.shown != null && !m.visible(now)) { m.shown = null; if (m.state.equals("PUBLISHED")) m.state = "ENDED"; }
                }
                note("작업");
            } else if (list.size() < 3 && (list.isEmpty() || dice < 34)) {
                Model m = new Model();
                Saved c = content(r, null);
                long who = ADMINS.get(r.nextInt(3));
                m.id = as(who, () -> notice ? notices.create(notice(null, c), who) : exhibitions.create(exhibition(null, c, r), who));
                m.no = notice ? null : jdbc.queryForObject("SELECT EXHIBITION_NO FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, m.id);
                m.draft = c;
                list.add(m);
                note("만듦 " + c.open);
            } else act(notice, list.get(r.nextInt(list.size())), r);
            look(es, ns);
        }
        System.out.println("[23] seed " + info.getCurrentRepetition() + " " + did);
    }

    private void act(boolean notice, Model m, Random r) {
        long who = ADMINS.get(r.nextInt(3)), id = m.id;
        LocalDateTime now = LocalDateTime.now(clock);
        int v = ver(notice, id);
        String secret = mark();
        // 자주 쓰는 길로 기울인다: 작성이면 검수 요청, 검수 대기면 승인
        String what = switch (m.state) {
            case "DRAFT", "EMERGENCY_HIDDEN" -> r.nextInt(3) > 0 ? "요청" : r.nextBoolean() ? "저장" : "승인";
            case "IN_REVIEW" -> r.nextInt(3) > 0 ? "승인" : List.of("반려", "숨김", "철회", "저장").get(r.nextInt(4));
            case "SCHEDULED" -> List.of("거두기", "저장", "숨김", "승인").get(r.nextInt(4));
            default -> List.of("저장", "저장", "저장", "숨김", "철회", "승인").get(r.nextInt(6));
        };
        try {
            switch (what) {
                case "저장" -> {
                    Saved c = content(r, m.shown != null ? m.draft.start : null);
                    as(who, () -> { if (notice) notices.update(id, notice(v, c), who); else exhibitions.update(id, exhibition(v, c, r), who); return 0; });
                    m.draft = c;
                    if (m.state.equals("PUBLISHED")) m.state = "IN_REVIEW";
                }
                case "요청" -> { as(who, () -> { if (notice) notices.requestReview(id, v, who); else exhibitions.requestReview(id, v, who); return 0; }); m.state = "IN_REVIEW"; }
                case "승인" -> {
                    as(who, () -> { if (notice) notices.approve(id, v, "WORDING_CHANGE", null, who); else exhibitions.approve(id, v, "WORDING_CHANGE", null, who); return 0; });
                    assertThat(m.state).as(log + " | 검수를 거치지 않은 승인").isEqualTo("IN_REVIEW");
                    if (m.draft.start.isAfter(now)) m.state = "SCHEDULED"; else { m.state = "PUBLISHED"; m.shown = m.draft; }
                }
                case "반려" -> { as(who, () -> { if (notice) notices.reject(id, v, "까닭 " + secret); else exhibitions.reject(id, v, "까닭 " + secret); return 0; }); m.state = "DRAFT"; }
                case "숨김" -> { as(who, () -> { if (notice) notices.emergencyHide(id, v, "까닭 " + secret); else exhibitions.emergencyHide(id, v, "까닭 " + secret); return 0; }); m.state = "EMERGENCY_HIDDEN"; m.shown = null; }
                case "철회" -> { as(who, () -> { if (notice) notices.revoke(id, v, "까닭 " + secret); else exhibitions.revoke(id, v, "까닭 " + secret); return 0; }); m.state = "REVOKED"; m.shown = null; }
                default -> { as(who, () -> { if (notice) notices.unschedule(id, v); else exhibitions.unschedule(id, v); return 0; }); m.state = "DRAFT"; }
            }
            note(what);
        } catch (BusinessException e) {
            note(what + " 거절");
        }
        String real = jdbc.queryForObject(notice ? "SELECT DISPLAY_STATUS_CD FROM PRM_NOTICE WHERE NOTICE_ID = ?" : "SELECT DISPLAY_STATUS_CD FROM PRM_EXHIBITION WHERE EXHIBITION_ID = ?", String.class, id);
        assertThat(real).as(log + " | 상태").isEqualTo(m.state);
    }

    /** 고객이 부를 수 있는 모든 주소를 부른다 */
    private void look(List<Model> es, List<Model> ns) throws Exception {
        LocalDateTime now = LocalDateTime.now(clock);
        Set<String> may = new HashSet<>(), must = new TreeSet<>(), seen = new TreeSet<>();
        for (List<Model> l : List.of(es, ns)) for (Model m : l) if (m.visible(now)) { may.add(m.shown.open); must.add(m.shown.open); }
        for (String ch : List.of("PC", "MOBILE_WEB", "APP")) {
            seen.addAll(read("/api/exhibitions?size=100", ch, 200, may));
            for (String style : jdbc.queryForList("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID IN (1, 2, 4)", String.class)) read("/api/products/" + style + "/exhibitions", ch, 200, may);
        }
        for (Model m : es) {
            boolean on = m.visible(now);
            Set<String> own = read("/api/exhibitions/" + m.no, "PC", on ? 200 : 404, may);
            if (on) assertThat(own).as(log + " | 자기 표식만").containsExactly(m.shown.open);
        }
        for (Map<String, Object> t : jdbc.queryForList("SELECT e.EXHIBITION_NO n, s.EXHIBITION_SECTION_ID i FROM PRM_EXHIBITION_SECTION s JOIN PRM_EXHIBITION e ON e.EXHIBITION_ID = s.EXHIBITION_ID"))
            read("/api/exhibitions/" + t.get("n") + "/sections/" + t.get("i") + "/products", "PC", 0, may);
        seen.addAll(read("/api/notices?size=100", "PC", 200, may));
        read("/api/notices/important", "PC", 200, may);
        for (Model m : ns) read("/api/notices/" + m.id, "PC", m.visible(now) ? 200 : 404, may);
        assertThat(seen).as(log + " | 보여야 할 것 " + now).isEqualTo(must);
    }

    private Set<String> read(String url, String channel, int status, Set<String> may) throws Exception {
        var res = mvc.perform(get(url).header(SalesChannel.HEADER, channel)).andReturn().getResponse();
        if (status > 0) assertThat(res.getStatus()).as(log + " | " + url).isEqualTo(status);
        else assertThat(res.getStatus()).as(log + " | " + url).isIn(200, 404);
        Set<String> found = new TreeSet<>();
        var m = MARK.matcher(res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8) + res.getHeaderNames().stream().map(res::getHeader).toList());
        while (m.find()) found.add(m.group());
        assertThat(may).as(log + " | " + url + "에 승인되지 않은 표식").containsAll(found);
        return found;
    }

    private void note(String s) { log.append(" | ").append(s); did.merge(s.split(" (?=[0-9z])")[0], 1, Integer::sum); }

    @Test
    @DisplayName("[23] 내용을 쓴 사람은 다른 사람이 검수를 요청해도 승인하지 못한다")
    void authorCannotApprove() {
        Random r = new Random(1);
        long id = as(1L, () -> exhibitions.create(exhibition(null, new Saved(mark(), mark(), NOW.minusHours(1), null), r), 1L));
        as(7L, () -> { exhibitions.requestReview(id, ver(false, id), 7L); return 0; });
        assertThatThrownBy(() -> as(1L, () -> { exhibitions.approve(id, ver(false, id), null, null, 1L); return 0; })).as("1번이 쓴 내용을 1번이 승인").isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("[23] 예약한 뒤 할인이 끝나 할인율 문구가 거짓이 되면, 그 문구로 공개되지 않는다")
    void overstatedAtOpening() {
        BigDecimal real = as(1L, () -> {
            for (int rt = 90; rt > 0; rt--) {
                long id = make(rt);
                try { exhibitions.approve(id, ver(false, id), null, null, 7L); return BigDecimal.valueOf(rt); } catch (BusinessException e) { assertThat(e.code()).isEqualTo(ErrorCode.DISPLAY_DISCOUNT_OVERSTATED); }
            }
            return null;
        });
        assertThat(real).as("테스트 데이터에 할인 중인 상품이 있어야 한다").isNotNull();
        String no = jdbc.queryForObject("SELECT EXHIBITION_NO FROM PRM_EXHIBITION WHERE DISPLAY_STATUS_CD = 'SCHEDULED'", String.class);
        List<Map<String, Object>> saved = jdbc.queryForList("SELECT STYLE_ID, MAX_DISPLAY_DISCOUNT_RT FROM PRD_STYLE");
        List<Map<String, Object>> colors = jdbc.queryForList("SELECT STYLE_COLOR_ID, COMPARISON_BASE_PRICE_AMT p, COMPARISON_PERIOD_START_AT f FROM PRD_STYLE_COLOR");
        try {
            jdbc.update("UPDATE PRD_STYLE_COLOR SET COMPARISON_BASE_PRICE_AMT = NULL, COMPARISON_PERIOD_START_AT = NULL");
            jdbc.update("UPDATE PRD_STYLE SET MAX_DISPLAY_DISCOUNT_RT = 0 WHERE MAX_DISPLAY_DISCOUNT_RT IS NOT NULL");
            clock.set(NOW.plusHours(3));
            jobs.publish();
            Integer shown = jdbc.queryForObject("SELECT COUNT(*) FROM PRM_DISPLAY_PUBLISH_HIST WHERE OPEN_VERSION_KEY_VAL IS NOT NULL", Integer.class);
            System.out.println("[23] 할인율 " + real + "% 문구, 할인이 끝난 뒤 공개된 버전 " + shown + " (" + no + ")");
            assertThat(shown).as("할인이 없는데 최대 " + real + "% 문구로 공개됨").isZero();
            assertThat(jdbc.queryForObject("SELECT DISPLAY_STATUS_CD FROM PRM_EXHIBITION WHERE EXHIBITION_NO = ?", String.class, no)).as("담당자가 고칠 수 있는 상태").isEqualTo("DRAFT");
        } finally {
            for (Map<String, Object> c : colors) jdbc.update("UPDATE PRD_STYLE_COLOR SET COMPARISON_BASE_PRICE_AMT = ?, COMPARISON_PERIOD_START_AT = ? WHERE STYLE_COLOR_ID = ?", c.get("p"), c.get("f"), c.get("STYLE_COLOR_ID"));
            for (Map<String, Object> s : saved) jdbc.update("UPDATE PRD_STYLE SET MAX_DISPLAY_DISCOUNT_RT = ? WHERE STYLE_ID = ?", s.get("MAX_DISPLAY_DISCOUNT_RT"), s.get("STYLE_ID"));
        }
    }

    private long make(int rt) {
        List<ItemInput> all = jdbc.queryForList("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_STAGE_CD = 'SALES_REGISTRATION' AND SALE_STATUS_CD = 'ON_SALE'", Long.class).stream().map(s -> new ItemInput(s, null, null, null, null, null, null)).toList();
        long id = exhibitions.create(new Input(null, "SALE", null, "관리", "할인 " + rt, null, null, BigDecimal.valueOf(rt), null, null, NOW.plusHours(2), null, null, false, null,
                List.of(new SectionInput(null, "탭", null, null, null, null, null, null, null, null, true, all))), 1L);
        exhibitions.requestReview(id, ver(false, id), 1L);
        return id;
    }
}
