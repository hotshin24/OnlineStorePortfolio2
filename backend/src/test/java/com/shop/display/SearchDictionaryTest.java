package com.shop.display;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.service.BannedWordChecker;
import com.shop.display.service.BannedWordChecker.Use;
import com.shop.display.service.SearchDictionaryService;
import com.shop.display.service.SearchDictionaryService.Input;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 금칙어: 넣기 → 다른 관리자의 승인 → 쓰기 → 그만 쓰기 → 되돌리기 (IM-1421 A, 조건 8). 실제 MySQL */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SearchDictionaryTest {

    static final long WRITER = 7, APPROVER = 9, OTHER = 1;
    static final Set<String> ALL = Set.of("PRM_SEARCH_DICTIONARY:READ", "PRM_SEARCH_DICTIONARY:WRITE", "PRM_SEARCH_DICTIONARY:APPROVE");

    @Autowired JdbcTemplate jdbc;
    @Autowired SearchDictionaryService service;
    @Autowired BannedWordChecker checker;
    @Autowired MockMvc mvc;
    long max;

    @BeforeEach
    void start() {
        max = jdbc.queryForObject("SELECT MAX(SEARCH_DICTIONARY_ID) FROM PRM_SEARCH_DICTIONARY", Long.class);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM PRM_SEARCH_DICTIONARY WHERE SEARCH_DICTIONARY_ID > ? ORDER BY SEARCH_DICTIONARY_ID DESC", max);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRM_SEARCH_DICTIONARY' AND TARGET_ROW_ID > ?", max);
    }

    private static <T> T as(long who, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(who), s::get);
    }

    private static void run(long who, Runnable r) {
        as(who, () -> { r.run(); return null; });
    }

    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    private static Input blocked(String word, String method, List<String> except, List<String> uses, Long prev, Integer ver) {
        return new Input("BLOCKED", word, null, null, "PROFANITY", method, except, uses, "시험", null, null, null, prev, ver);
    }

    private long add(String word, String method, List<String> except, List<String> uses) {
        return as(WRITER, () -> service.create(blocked(word, method, except, uses, null, null), WRITER));
    }

    private int ver(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRM_SEARCH_DICTIONARY WHERE SEARCH_DICTIONARY_ID = ?", Integer.class, id);
    }

    private String state(long id) {
        return jdbc.queryForObject("SELECT DICTIONARY_STATUS_CD FROM PRM_SEARCH_DICTIONARY WHERE SEARCH_DICTIONARY_ID = ?", String.class, id);
    }

    @Test
    @DisplayName("승인 전에는 막지 않고, 넣은 사람은 승인하지 못하고, 승인하면 바로 막는다. 쓰는 곳으로 고른 곳에서만")
    void approval() {
        long id = add("멍텅구리", "CONTAINS", List.of("멍텅구리배"), List.of("REVIEW", "INQUIRY"));
        checker.requireClean(Use.REVIEW, "만든 사람이 멍텅구리");
        fails(ErrorCode.DISPLAY_SAME_ADMIN, () -> service.approve(id, ver(id), WRITER));
        run(APPROVER, () -> service.approve(id, ver(id), APPROVER));
        assertThatThrownBy(() -> checker.requireClean(Use.REVIEW, "만든 사람이 멍텅구리야")).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.BANNED_WORD_FOUND);
            assertThat(e.getMessage()).contains("멍텅구리야");
        });
        checker.requireClean(Use.REVIEW, "멍텅구리배 모양 무늬가 예뻐요");
        checker.requireClean(Use.QNA, "멍텅구리");
        assertThat(checker.find(Use.INQUIRY, "멍텅구리 환불해 주세요")).as("1:1 문의는 표시만").hasSize(1);
        assertThatThrownBy(() -> checker.requireClean(Use.INQUIRY, "멍텅구리")).isInstanceOf(IllegalArgumentException.class);
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> service.approve(id, ver(id), OTHER));
    }

    @Test
    @DisplayName("고치면 새 판이 승인될 때까지 앞 판이 쓰이고, 되돌리면 승인 없이 앞 판이 다시 쓰인다. 그만 쓰는 것은 바로 된다")
    void versions() {
        long v1 = add("멍텅구리", "EXACT_WORD", List.of(), List.of("REVIEW"));
        run(APPROVER, () -> service.approve(v1, ver(v1), APPROVER));
        long v2 = as(WRITER, () -> service.create(blocked("멍텅구리", "CONTAINS", List.of(), List.of("REVIEW"), v1, ver(v1)), WRITER));
        assertThat(state(v1)).isEqualTo("ACTIVE");
        checker.requireClean(Use.REVIEW, "멍텅구리야");
        run(APPROVER, () -> service.approve(v2, ver(v2), APPROVER));
        assertThat(List.of(state(v1), state(v2))).containsExactly("ENDED", "ACTIVE");
        fails(ErrorCode.BANNED_WORD_FOUND, () -> checker.requireClean(Use.REVIEW, "멍텅구리야"));
        assertThat((List<?>) service.detail(v2, WRITER, ALL).get("history")).hasSize(1);

        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> service.restore(v2, ver(v2), 3, "앞 판이 아님", WRITER));
        run(WRITER, () -> service.restore(v2, ver(v2), v1, "정당한 글이 막힘", WRITER));
        assertThat(List.of(state(v1), state(v2))).containsExactly("ACTIVE", "ENDED");
        checker.requireClean(Use.REVIEW, "멍텅구리야");

        run(WRITER, () -> service.end(v1, ver(v1), "더 쓰지 않음", WRITER));
        checker.requireClean(Use.REVIEW, "멍텅구리");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'PRM_SEARCH_DICTIONARY' AND TARGET_ROW_ID IN (?, ?)", Integer.class, v1, v2)).as("한 일마다 기록").isEqualTo(6);
    }

    @Test
    @DisplayName("앞 판을 그만 쓴 뒤에는 기다리던 새 판을 승인할 수 없다")
    void approveAfterPreviousEnded() {
        long v1 = add("멍텅구리", "EXACT_WORD", List.of(), List.of("REVIEW"));
        run(APPROVER, () -> service.approve(v1, ver(v1), APPROVER));
        long v2 = as(WRITER, () -> service.create(blocked("멍텅구리", "CONTAINS", List.of(), List.of("REVIEW"), v1, ver(v1)), WRITER));
        run(WRITER, () -> service.end(v1, ver(v1), "정당한 글이 막힘", WRITER));
        fails(ErrorCode.DISPLAY_STATE_CONFLICT, () -> as(APPROVER, () -> { service.approve(v2, ver(v2), APPROVER); return null; }));
        run(APPROVER, () -> service.reject(v2, ver(v2), "앞 판이 끝남", APPROVER));
        assertThat(state(v2)).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("한 글자, 까닭 없음, 쓰는 곳 없음, 금칙어와 같은 예외, 이미 있는 말은 받지 않는다")
    void refusals() {
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> add("놈", "CONTAINS", List.of(), List.of("REVIEW")));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> add("멍텅구리", "CONTAINS", List.of(), List.of()));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> add("멍텅구리", "CONTAINS", List.of("멍텅구리"), List.of("REVIEW")));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> add("멍텅구리", "CONTAINS", List.of("바보"), List.of("REVIEW")));
        fails(ErrorCode.DISPLAY_INPUT_INVALID, () -> as(WRITER, () -> service.create(new Input("BLOCKED", "멍텅구리", null, null, "PROFANITY", "CONTAINS", null, List.of("REVIEW"), " ", null, null, null, null, null), WRITER)));
        add("멍텅구리", "CONTAINS", List.of(), List.of("REVIEW"));
        fails(ErrorCode.DICTIONARY_DUPLICATE, () -> add("멍텅 구리", "EXACT_WORD", List.of(), List.of("QNA")));
    }

    @Test
    @DisplayName("미리 보기: 걸리는 글의 수와 예문. 전화번호가 든 글은 예문으로 주지 않는다")
    void preview() {
        Long review = jdbc.queryForObject("SELECT MIN(REVIEW_ID) FROM PRM_REVIEW WHERE REVIEW_BODY_CN IS NOT NULL", Long.class);
        String before = jdbc.queryForObject("SELECT REVIEW_BODY_CN FROM PRM_REVIEW WHERE REVIEW_ID = ?", String.class, review);
        try {
            jdbc.update("UPDATE PRM_REVIEW SET REVIEW_BODY_CN = '멍텅구리 같은 바느질' WHERE REVIEW_ID = ?", review);
            var i = service.preview(blocked("멍텅구리", "CONTAINS", null, List.of("REVIEW"), null, null));
            assertThat(i.matchedCnt()).isEqualTo(1);
            assertThat(i.checkedCnt()).isGreaterThanOrEqualTo(1);
            assertThat(i.samples()).containsExactly("멍텅구리 같은 바느질");
            jdbc.update("UPDATE PRM_REVIEW SET REVIEW_BODY_CN = '멍텅구리 전화 주세요 010-1234-5678' WHERE REVIEW_ID = ?", review);
            assertThat(service.preview(blocked("멍텅구리", "CONTAINS", null, List.of("REVIEW"), null, null)).samples()).isEmpty();
        } finally {
            jdbc.update("UPDATE PRM_REVIEW SET REVIEW_BODY_CN = ? WHERE REVIEW_ID = ?", before, review);
        }
        service.preview(blocked("멍텅구리", "CONTAINS", null, List.of("QNA"), null, null));
    }

    private List<String> together(Runnable a, Runnable b) throws Exception {
        CyclicBarrier go = new CyclicBarrier(2);
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            List<Future<String>> fs = new ArrayList<>();
            for (Runnable r : List.of(a, b)) fs.add(ex.submit(() -> {
                go.await();
                try {
                    r.run();
                    return "OK";
                } catch (BusinessException e) {
                    return e.code().name();
                }
            }));
            List<String> out = new ArrayList<>();
            for (Future<String> f : fs) out.add(f.get(30, TimeUnit.SECONDS));
            Collections.sort(out);
            return out;
        }
    }

    @RepeatedTest(5)
    @DisplayName("동시에: 같은 말을 두 사람이 넣으면 하나만, 두 사람이 승인하면 하나만, 승인과 되돌리기가 겹쳐도 쓰는 판은 하나")
    void concurrent() throws Exception {
        assertThat(together(() -> add("멍텅구리", "CONTAINS", List.of(), List.of("REVIEW")), () -> run(OTHER, () -> service.create(blocked("멍텅구리", "EXACT_WORD", List.of(), List.of("REVIEW"), null, null), OTHER))))
                .containsExactly("DICTIONARY_DUPLICATE", "OK");
        long v1 = jdbc.queryForObject("SELECT MAX(SEARCH_DICTIONARY_ID) FROM PRM_SEARCH_DICTIONARY", Long.class);
        assertThat(together(() -> run(APPROVER, () -> service.approve(v1, 0, APPROVER)), () -> run(3, () -> service.approve(v1, 0, 3)))).containsExactly("DISPLAY_STATE_CONFLICT", "OK");
        long v2 = as(WRITER, () -> service.create(blocked("멍텅구리", "CONTAINS", List.of(), List.of("REVIEW"), v1, ver(v1)), WRITER));
        run(APPROVER, () -> service.approve(v2, 0, APPROVER));
        long v3 = as(WRITER, () -> service.create(blocked("멍텅구리", "CONTAINS", List.of("멍텅구리배"), List.of("REVIEW"), v2, ver(v2)), WRITER));
        together(() -> run(APPROVER, () -> service.approve(v3, 0, APPROVER)), () -> run(WRITER, () -> service.restore(v2, 1, v1, "되돌림", WRITER)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRM_SEARCH_DICTIONARY WHERE NORMALIZED_KEYWORD_VAL = '멍텅구리' AND DICTIONARY_STATUS_CD = 'ACTIVE'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("동의어와 추천 검색어는 승인 없이 바로 쓰이고, 로그인하지 않으면 볼 수 없다")
    void others() throws Exception {
        long s = as(WRITER, () -> service.create(new Input("SYNONYM", "맨투맨티", List.of("스웨트셔츠"), true, null, null, null, null, null, null, null, null, null, null), WRITER));
        long r = as(WRITER, () -> service.create(new Input("RECOMMEND", "겨울 코트", null, null, null, null, null, null, null, 3, null, null, null, null), WRITER));
        assertThat(List.of(state(s), state(r))).containsOnly("ACTIVE");
        assertThat(service.search("SYNONYM", null, "ACTIVE", "맨투맨", 0, 10).totalCnt()).isEqualTo(1);
        mvc.perform(get("/api/admin/search-dictionary")).andExpect(status().isUnauthorized());
    }
}
