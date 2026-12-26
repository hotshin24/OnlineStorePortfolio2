package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.media.MediaStorage;
import com.shop.product.service.*;
import com.shop.product.service.Compositions.Part;
import com.shop.product.service.FabricService.*;
import com.shop.product.service.FunctionalClaimService.Checks;
import com.shop.product.service.FunctionalClaimService.Input;
import com.shop.product.service.StyleFabricService.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 원단과 기능성 표시 (PC-401 A, PC-407 A, 원단 확정표 7·8장). 실제 MySQL. 코트 1은 원단 1을 쓰고 그 원단을 시험한 보온 표시가 게시 중이다. A가 적고 B가 확인한다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, FabricClaimTest.Clocks.class})
class FabricClaimTest {

    static final long A = 7, B = 9, COAT = 1, WOOL70 = 1, COTTON = 3, POSTED = 1;
    static final String COAT_NO = "MW26FWCT001";
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final byte[] PAGE = evidencePage();
    static final byte[] PDF = evidencePdf();

    private static byte[] evidencePage() {
        try {
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }

    private static byte[] evidencePdf() {
        var renderer = new com.shop.common.pdf.PdfRenderer("") {
            @Override public boolean enabled() { return true; }
            @Override public List<byte[]> render(byte[] body) { return List.of(PAGE); }
        };
        // 근거: C34-050 — 정상 증빙 준비는 머리글뿐인 가짜 대신 쪽·본문·교차 참조가 있는 공용 PDF를 쓴다.
        return new com.shop.common.upload.EvidenceDocumentSanitizer(renderer, new com.shop.common.photo.PhotoSanitizer())
                .sanitize(com.shop.EvidencePdfTestConfiguration.document());
    }
    static final Checks ALL = new Checks(true, true, true, true);
    static final Slot SHELL = new Slot(null, 1, "SHELL"), LINING = new Slot(null, 1, "LINING");

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary Clock fabricClock() {
            // 읽을 때마다 1ms씩 간다: 표시 버전은 앞 버전보다 늦은 시각에만 바뀐다 (실제 시계처럼)
            var ticks = new java.util.concurrent.atomic.AtomicLong();
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
                @Override public Clock withZone(ZoneId zone) { return this; }
                @Override public Instant instant() { return NOW.atZone(getZone()).toInstant().plusMillis(ticks.incrementAndGet()); }
            };
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired FabricService fabrics;
    @Autowired StyleFabricService styleFabrics;
    @Autowired FunctionalClaimService claims;
    @Autowired FunctionalClaimJobs jobs;
    @Autowired MediaStorage storage;
    @Autowired MockMvc mvc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.shop.common.pdf.PdfRenderer evidenceRenderer;

    Map<String, List<Map<String, Object>>> kept = new LinkedHashMap<>();
    List<Long> openHist;
    long maxHist, maxStatus, maxLog, maxFabric, maxRun, maxSend;

    @BeforeEach
    void start() throws Exception {
        org.mockito.Mockito.when(evidenceRenderer.enabled()).thenReturn(true);
        org.mockito.Mockito.when(evidenceRenderer.render(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(PAGE));
        for (String t : List.of("PRD_FABRIC", "PRD_STYLE_FABRIC", "PRD_STYLE_FUNCTIONAL_CLAIM")) kept.put(t, jdbc.queryForList("SELECT * FROM " + t));
        openHist = jdbc.queryForList("SELECT STYLE_DISPLAY_CONTENT_HIST_ID FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE DISPLAY_END_AT IS NULL", Long.class);
        maxHist = max("PRD_STYLE_DISPLAY_CONTENT_HIST", "STYLE_DISPLAY_CONTENT_HIST_ID");
        maxStatus = max("SYS_STATUS_HIST", "STATUS_HIST_ID");
        maxLog = max("SYS_ADMIN_ACTION_LOG", "ADMIN_ACTION_LOG_ID");
        maxFabric = max("PRD_FABRIC", "FABRIC_ID");
        maxRun = max("SYS_BATCH_RUN", "BATCH_RUN_ID");
        maxSend = max("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID");
        storage.delete("claims/1/report.pdf");   // 앞 시험이 두고 간 파일
        storage.put("claims/1/report.pdf", PDF);
        jdbc.update("UPDATE PRD_STYLE_FUNCTIONAL_CLAIM SET TEST_REPORT_FILE_SHA256_HASH = ? WHERE STYLE_FUNCTIONAL_CLAIM_ID = 1", java.security.MessageDigest.getInstance("SHA-256").digest(PDF));
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM PRD_STYLE_FUNCTIONAL_CLAIM");
        jdbc.update("DELETE FROM PRD_STYLE_FABRIC");
        jdbc.update("DELETE FROM PRD_FABRIC WHERE FABRIC_ID > ?", maxFabric);
        for (Map<String, Object> f : kept.get("PRD_FABRIC")) {
            List<Object> v = new ArrayList<>(f.values());
            v.add(f.get("FABRIC_ID"));
            jdbc.update("UPDATE PRD_FABRIC SET " + String.join(" = ?, ", f.keySet()) + " = ? WHERE FABRIC_ID = ?", v.toArray());
        }
        for (String t : List.of("PRD_STYLE_FABRIC", "PRD_STYLE_FUNCTIONAL_CLAIM"))
            for (Map<String, Object> r : kept.get(t))
                jdbc.update("INSERT INTO " + t + " (" + String.join(", ", r.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(r.size(), "?")) + ")", r.values().toArray());
        // 새 버전을 가리키는 것을 먼저 떼고(까닭과 함께만 바꿀 수 있다), 새 버전을 앞에서부터 지운 뒤, 옛 버전을 다시 연다
        jdbc.update("UPDATE PRD_STYLE_DISPLAY_CONTENT_HIST SET DISPLAY_END_REASON_CD = 'UNPUBLISHED', REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID = NULL WHERE REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_DISPLAY_CONTENT_HIST_ID > ?", maxHist);
        for (long id : openHist) jdbc.update("UPDATE PRD_STYLE_DISPLAY_CONTENT_HIST SET DISPLAY_END_AT = NULL, DISPLAY_END_REASON_CD = NULL, RETAIN_UNTIL_AT = NULL WHERE STYLE_DISPLAY_CONTENT_HIST_ID = ?", id);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ?", maxStatus);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
    }

    private long max(String table, String id) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + id + "), 0) FROM " + table, Long.class);
    }

    private static <T> T as(long who, Supplier<T> s) {
        return ActorContext.callAs(Actor.admin(who), s::get);
    }

    private static void run(long who, Runnable r) {
        as(who, () -> { r.run(); return null; });
    }

    private static void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private static MockMultipartFile pdf() {
        return new MockMultipartFile("file", "report.pdf", "application/pdf", PDF);
    }

    private int ver(long fabric) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRD_FABRIC WHERE FABRIC_ID = ?", Integer.class, fabric);
    }

    private int claimVer(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_FUNCTIONAL_CLAIM WHERE STYLE_FUNCTIONAL_CLAIM_ID = ?", Integer.class, id);
    }

    private String state(long id) {
        return jdbc.queryForObject("SELECT CONCAT(FUNCTIONAL_CLAIM_STATUS_CD, '/', COALESCE(FUNCTIONAL_CLAIM_STOP_REASON_CD, '-')) FROM PRD_STYLE_FUNCTIONAL_CLAIM WHERE STYLE_FUNCTIONAL_CLAIM_ID = ?", String.class, id);
    }

    /** 지금 고객에게 보인 것으로 남은 표시 내용. 없으면 null */
    private String shown(String type) {
        return jdbc.queryForList("SELECT CAST(CONTENT_JSON AS CHAR) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 1 AND STYLE_COLOR_ID IS NULL AND STYLE_DISPLAY_CONTENT_TYPE_CD = ? AND DISPLAY_END_AT IS NULL", String.class, type)
                .stream().findFirst().orElse(null);
    }

    private List<Seen> seen(Slot s, boolean waiting) {
        return jdbc.query("SELECT STYLE_FABRIC_ID, ROW_VER FROM PRD_STYLE_FABRIC WHERE STYLE_ID = 1 AND PIECE_SN = ? AND FABRIC_PART_CD = ? AND APPLIED_END_AT IS NULL AND VERIFIED_AT IS " + (waiting ? "" : "NOT ") + "NULL",
                (r, i) -> new Seen(r.getLong(1), r.getInt(2)), s.piece(), s.part());
    }

    private void write(Slot s, long fabric) {
        run(A, () -> styleFabrics.save(COAT, new SaveInput(s, seen(s, true), List.of(new RowInput(fabric, null, null, null, null, null, null))), A));
    }

    private List<Long> verify(Slot s) {
        return as(B, () -> styleFabrics.verify(COAT, new VerifyInput(s, seen(s, true)), B));
    }

    private Input claim(Integer ver, String type, Long fabric, String report, LocalDate until) {
        String text = Map.of("HEAT_RETENTION", "보온성 우수", "COOLING", "접촉 냉감", "WINDPROOF", "방풍", "ANTIBACTERIAL", "항균", "UV_PROTECTION", "자외선 차단").getOrDefault(type, "생활 발수");
        return new Input(ver, type, text, 2, fabric == null ? "FINISHED_GOODS" : "FABRIC", fabric, report, "예시시험원", "T-1", LocalDate.of(2026, 11, 1), "KS K 0590", "발수도 4급", until, null);
    }

    private long draft(String type, Long fabric, LocalDate until) {
        return as(A, () -> claims.create(COAT, claim(null, type, fabric, claims.upload(COAT, pdf()), until), A));
    }

    private void post(long id) {
        run(A, () -> claims.requestReview(COAT, id, claimVer(id), A));
        approve(id);
    }

    private void approve(long id) {
        run(B, () -> claims.report(COAT, id, B));
        run(B, () -> claims.approve(COAT, id, claimVer(id), ALL, B));
    }

    // ---------------------------------------------------------------- 원단

    @Test
    @DisplayName("원단은 성적서를 올리고 적은 사람이 아닌 관리자가 확인해야 한다. 성적서를 바꾸면 다시 확인한다")
    void fabricVerify() {
        FabricInput in = new FabricInput(null, "TEST-01", "시험 원단", "WOVEN", List.of(new Part("WOOL", 100)), 300, "THICK", null, null, List.of(), null, null, null);
        long id = as(A, () -> fabrics.create(in, A));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> as(A, () -> fabrics.create(in, A)));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> run(B, () -> fabrics.verify(id, 0, B)));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> fabrics.upload(id, new MockMultipartFile("file", "a.pdf", "application/pdf", "<html>".getBytes())));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(A, () -> fabrics.attachEvidence(id, 0, "claims/1/report.pdf", A)));
        run(A, () -> fabrics.attachEvidence(id, 0, fabrics.upload(id, pdf()), A));
        assertThat(fabrics.evidence(id)).isEqualTo(PDF);
        fails(ErrorCode.STYLE_SELF_APPROVAL, () -> run(A, () -> fabrics.verify(id, 1, A)));
        run(B, () -> fabrics.verify(id, 1, B));
        assertThat((LocalDateTime) fabrics.detail(id).get("verifiedAt")).isAfter(NOW);
        run(A, () -> fabrics.attachEvidence(id, 2, fabrics.upload(id, pdf()), A));
        assertThat(fabrics.detail(id).get("verifiedAt")).isNull();
    }

    @Test
    @DisplayName("혼용률을 고치면 버전이 오르고 확인과 성적서가 비며, 그 원단을 시험한 기능성 표시가 함께 내려간다. 상품의 소재 글은 다시 확인할 때까지 그대로다")
    void compositionChange() {
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(A, () -> fabrics.changeComposition(WOOL70, new CompositionInput(ver(WOOL70), List.of(new Part("NYLON", 30), new Part("WOOL", 70)), "순서만"), A)));
        assertThat(fabrics.outdated(null, null).totalCnt()).isZero();
        run(A, () -> fabrics.changeComposition(WOOL70, new CompositionInput(ver(WOOL70), List.of(new Part("WOOL", 60), new Part("NYLON", 40)), "새 성적서"), A));
        Map<String, Object> f = fabrics.detail(WOOL70);
        assertThat(f.get("version")).isEqualTo(2);
        assertThat(f.get("verifiedAt")).isNull();
        assertThat(f.get("hasEvidence")).isEqualTo(false);
        assertThat(state(POSTED)).isEqualTo("STOPPED/FABRIC_CHANGED");
        assertThat(claims.posted(COAT)).isEmpty();
        assertThat(shown("FUNCTIONAL_CLAIM")).isNull();
        assertThat(shown("ITEM_NOTICE")).contains("울 70%").doesNotContain("60%");
        assertThat(fabrics.outdated(null, null).items()).extracting(x -> x.get("styleId")).containsExactly(COAT);
        assertThat(styleFabrics.list(COAT).get("outdated")).isEqualTo(true);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND REFERENCE_JSON LIKE '%앞 혼용률%'", Integer.class, maxLog)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 상품의 원단

    @Test
    @DisplayName("상품의 원단은 확인하는 순간 고객이 보는 소재가 되고 앞의 줄은 물러난다. 이제 쓰지 않는 원단을 시험한 표시도 내려간다")
    void styleFabricReplace() {
        String before = shown("ITEM_NOTICE");
        write(SHELL, COTTON);
        assertThat(shown("ITEM_NOTICE")).isEqualTo(before);
        assertThat((String) styleFabrics.list(COAT).get("textAfter")).isEqualTo("겉감 면 100%");
        fails(ErrorCode.STYLE_SELF_APPROVAL, () -> run(A, () -> styleFabrics.verify(COAT, new VerifyInput(SHELL, seen(SHELL, true)), A)));
        assertThatThrownBy(() -> as(B, () -> styleFabrics.verify(COAT, new VerifyInput(SHELL, List.of()), B))).isInstanceOf(RowVersionConflictException.class);
        long finished = draft("WATER_REPELLENT", null, null);
        post(finished);
        assertThat(styleFabrics.list(COAT).get("waiting")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).singleElement()
                .satisfies(w -> assertThat((List<?>) ((Map<?, ?>) w).get("claimsToStop")).hasSize(2));
        assertThat(verify(SHELL)).containsExactlyInAnyOrder(POSTED, finished);   // 완제품을 시험한 표시도 원단이 바뀌면 근거가 사라진다
        assertThat(shown("ITEM_NOTICE")).contains("\"소재\": \"겉감 면 100%\"");
        assertThat(state(POSTED)).isEqualTo("STOPPED/FABRIC_CHANGED");
        assertThat(state(finished)).isEqualTo("STOPPED/FABRIC_CHANGED");
        assertThat(claims.posted(COAT)).isEmpty();
        // 같은 성적서로 다시 적어 승인받을 수 있다
        long again = as(A, () -> claims.create(COAT, new Input(null, "WATER_REPELLENT", "생활 발수", 1, "FINISHED_GOODS", null, null, "예시시험원", "T-1", LocalDate.of(2026, 11, 1), "KS K 0590", "발수도 4급", null, finished), A));
        post(again);
        assertThat(claims.posted(COAT)).extracting(c -> c.claimId()).containsExactly(again);
        // 같은 원단을 이름만 바꿔 다시 확인하면 내리지 않는다
        run(A, () -> styleFabrics.save(COAT, new SaveInput(SHELL, List.of(), List.of(new RowInput(COTTON, "몸판", null, null, null, null, null))), A));
        assertThat(verify(SHELL)).isEmpty();
        assertThat(fabrics.detail(COTTON).get("claimsToStop")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(1);
        run(A, () -> fabrics.changeComposition(COTTON, new CompositionInput(ver(COTTON), List.of(new Part("COTTON", 90), new Part("NYLON", 10)), "바뀜"), A));
        assertThat(state(again)).isEqualTo("STOPPED/FABRIC_CHANGED");
        // 상품의 원단을 다시 확인하기 전에는 완제품 표시를 승인하지 못한다
        long early = draft("WATER_REPELLENT", null, null);
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> post(early));
        run(A, () -> fabrics.attachEvidence(COTTON, ver(COTTON), fabrics.upload(COTTON, pdf()), A));
        run(B, () -> fabrics.verify(COTTON, ver(COTTON), B));
        write(SHELL, COTTON);
        verify(SHELL);
        assertThat(state(early)).isEqualTo("DRAFT/-");   // 기다리던 것은 작성으로 돌아간다
        post(early);
        assertThat(state(early)).isEqualTo("POSTED/-");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_FABRIC WHERE STYLE_FABRIC_ID = 1 AND APPLIED_END_AT > ?", Integer.class, NOW)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_DISPLAY_CONTENT_HIST WHERE STYLE_ID = 1 AND STYLE_DISPLAY_CONTENT_TYPE_CD = 'ITEM_NOTICE' AND CONTENT_JSON LIKE '%울 70%'", Integer.class)).isGreaterThanOrEqualTo(1);   // 앞서 보인 글은 남는다
    }

    @Test
    @DisplayName("원단과 다른 혼용률은 완제품 성적서가 있어야 한다. 겉감은 끝낼 수 없고 안감은 다른 관리자가 끝낸다. 그사이 바뀐 원단은 확인할 수 없다")
    void styleFabricRules() {
        List<Part> other = List.of(new Part("COTTON", 98), new Part("POLYURETHANE", 2));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(A, () -> styleFabrics.save(COAT, new SaveInput(LINING, List.of(), List.of(new RowInput(COTTON, null, null, other, null, null, null))), A)));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(A, () -> styleFabrics.save(COAT, new SaveInput(new Slot(null, 2, "SHELL"), List.of(), List.of(new RowInput(COTTON, null, null, null, null, null, null))), A)));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(A, () -> styleFabrics.save(COAT, new SaveInput(new Slot(3L, 1, "SHELL"), List.of(), List.of(new RowInput(COTTON, null, null, null, null, null, null))), A)));
        String file = styleFabrics.upload(COAT, pdf());
        run(A, () -> styleFabrics.save(COAT, new SaveInput(LINING, List.of(), List.of(new RowInput(COTTON, null, null, other, file, null, null))), A));
        verify(LINING);
        assertThat(shown("ITEM_NOTICE")).contains("겉감 울 70%, 나일론 30% / 안감 면 98%, 폴리우레탄");
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(B, () -> styleFabrics.end(COAT, new VerifyInput(SHELL, seen(SHELL, false)), B)));
        fails(ErrorCode.STYLE_SELF_APPROVAL, () -> run(A, () -> styleFabrics.end(COAT, new VerifyInput(LINING, seen(LINING, false)), A)));
        run(B, () -> styleFabrics.end(COAT, new VerifyInput(LINING, seen(LINING, false)), B));
        assertThat(shown("ITEM_NOTICE")).contains("\"겉감 울 70%, 나일론 30%\"");
        write(LINING, COTTON);
        run(A, () -> fabrics.changeComposition(COTTON, new CompositionInput(ver(COTTON), other, "바뀜"), A));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> verify(LINING));
    }

    // ---------------------------------------------------------------- 기능성 표시

    @Test
    @DisplayName("작성 → 검수 → 다른 관리자의 승인. 같은 기능의 앞 표시는 승인하는 순간 내려가고 이력에 남는다. 성적서는 게시 중에만 고객이 연다")
    void claimLifecycle() {
        long id = draft("HEAT_RETENTION", WOOL70, LocalDate.of(2027, 1, 5));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> draft("HEAT_RETENTION", null, null));
        fails(ErrorCode.STYLE_NOT_FOUND, () -> claims.publicReport(SalesChannel.PC, COAT_NO, id));
        run(A, () -> claims.requestReview(COAT, id, 0, A));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> run(A, () -> claims.update(COAT, id, claim(1, "HEAT_RETENTION", WOOL70, null, null), A)));
        fails(ErrorCode.STYLE_SELF_APPROVAL, () -> run(A, () -> claims.approve(COAT, id, 1, ALL, A)));
        run(B, () -> claims.reject(COAT, id, 1, "문구가 셉니다", B));
        run(A, () -> claims.update(COAT, id, claim(2, "HEAT_RETENTION", WOOL70, null, LocalDate.of(2027, 1, 5)), A));
        post(id);
        assertThat(state(POSTED)).isEqualTo("STOPPED/REPLACED");
        assertThat(claims.posted(COAT)).extracting(c -> c.claimId()).containsExactly(id);
        assertThat(claims.publicReport(SalesChannel.PC, COAT_NO, id)).isEqualTo(PDF);
        fails(ErrorCode.STYLE_NOT_FOUND, () -> claims.publicReport(SalesChannel.PC, COAT_NO, POSTED));
        fails(ErrorCode.STYLE_NOT_FOUND, () -> claims.publicReport(SalesChannel.PC, "MW26FWKN002", id));
        assertThat(shown("FUNCTIONAL_CLAIM")).contains("보온성 우수").contains("발수도 4급");
        run(A, () -> claims.stopByAdmin(COAT, id, claimVer(id), "TEXT_ERROR", "문구 잘못", A));
        assertThat(claims.posted(COAT)).isEmpty();
        assertThat(shown("FUNCTIONAL_CLAIM")).isNull();
        assertThat(jdbc.queryForList("SELECT AFTER_STATUS_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE_FUNCTIONAL_CLAIM' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, id))
                .containsExactly("DRAFT", "IN_REVIEW", "DRAFT", "IN_REVIEW", "POSTED", "STOPPED");
    }

    @Test
    @DisplayName("근거가 맞지 않으면 승인하지 못한다: 상품이 쓰지 않는 원단, 지난 기한, 올린 뒤 바뀐 파일, 다른 상품의 파일")
    void claimEvidence() {
        long wrongFabric = draft("COOLING", COTTON, null);
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> post(wrongFabric));
        long expired = draft("WINDPROOF", null, LocalDate.of(2026, 12, 5));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> post(expired));
        long changed = draft("ANTIBACTERIAL", null, null);
        String report = jdbc.queryForObject("SELECT TEST_REPORT_FILE_URL FROM PRD_STYLE_FUNCTIONAL_CLAIM WHERE STYLE_FUNCTIONAL_CLAIM_ID = ?", String.class, changed);
        storage.delete(report);
        storage.put(report, "%PDF-1.4 바꿔치기".getBytes(StandardCharsets.UTF_8));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> post(changed));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> as(A, () -> claims.create(COAT, claim(null, "UV_PROTECTION", null, "claims/2/0b0e6f3e-7a3c-4b5e-9d5a-2f4f0a1b2c3d.pdf", null), A)));
        assertThat(claims.posted(COAT)).hasSize(1);
    }

    @Test
    @DisplayName("승인: 검수를 요청한 뒤에 성적서를 열어 봐야 하고, 네 가지를 모두 확인해야 한다. 열람과 확인이 이력에 남는다")
    void approvalChecks() {
        long id = draft("WATER_REPELLENT", null, null);
        run(B, () -> claims.report(COAT, id, B));
        jdbc.update("UPDATE SYS_ADMIN_ACTION_LOG SET LOGGED_AT = ? WHERE ADMIN_ACTION_LOG_ID > ? AND REFERENCE_JSON LIKE '%시험성적서 열기%'", NOW.minusHours(1), maxLog);   // 요청하기 전에 연 것
        run(A, () -> claims.requestReview(COAT, id, 0, A));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> run(B, () -> claims.approve(COAT, id, 1, ALL, B)));
        run(A, () -> claims.report(COAT, id, A));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> run(B, () -> claims.approve(COAT, id, 1, ALL, B)));   // 다른 사람이 연 것
        run(B, () -> claims.report(COAT, id, B));
        run(B, () -> claims.reject(COAT, id, 1, "파일이 흐립니다", B));
        run(A, () -> claims.update(COAT, id, claim(2, "WATER_REPELLENT", null, claims.upload(COAT, pdf()), null), A));
        run(A, () -> claims.requestReview(COAT, id, 3, A));
        fails(ErrorCode.STYLE_STATE_CONFLICT, () -> run(B, () -> claims.approve(COAT, id, 4, ALL, B)));   // 연 뒤에 파일이 바뀜
        run(B, () -> claims.report(COAT, id, B));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(B, () -> claims.approve(COAT, id, 4, null, B)));
        fails(ErrorCode.STYLE_INPUT_INVALID, () -> run(B, () -> claims.approve(COAT, id, 4, new Checks(true, true, true, false), B)));
        run(B, () -> claims.approve(COAT, id, 4, ALL, B));
        assertThat(jdbc.queryForObject("SELECT REFERENCE_JSON FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND REFERENCE_JSON LIKE '%기능성 표시 승인%'", String.class, maxLog)).contains("WL70PA30 v1").contains("발수도 4급");
    }

    @Test
    @DisplayName("방수와 발수: 고른 기능과 다른 기능의 말을 문구에 쓰거나, 발수 시험으로 방수를 말하지 못한다")
    void wording() {
        String file = claims.upload(COAT, pdf());
        for (Input bad : List.of(
                new Input(null, "WATER_REPELLENT", "완벽한 방수", 1, "FINISHED_GOODS", null, file, "예시시험원", null, LocalDate.of(2026, 11, 1), "KS K 0590", "발수도 4급", null, null),
                new Input(null, "OTHER", "항균 처리", 1, "FINISHED_GOODS", null, file, "예시시험원", null, LocalDate.of(2026, 11, 1), "KS K 0693", "99%", null, null),
                new Input(null, "WATERPROOF", "생활 방수", 1, "FINISHED_GOODS", null, file, "예시시험원", null, LocalDate.of(2026, 11, 1), "KS K 0590", "발수도 4급", null, null),
                new Input(null, "WATER_REPELLENT", "발수", 1, "FINISHED_GOODS", null, file, "예시시험원", null, LocalDate.of(2026, 11, 1), "KS K ISO 811", "내수압 10,000mm", null, null)))
            fails(ErrorCode.STYLE_INPUT_INVALID, () -> as(A, () -> claims.create(COAT, bad, A)));
        assertThat(as(A, () -> claims.create(COAT, new Input(null, "WATERPROOF", "생활 방수", 1, "FINISHED_GOODS", null, file, "예시시험원", null, LocalDate.of(2026, 11, 1), "KS K ISO 811", "내수압 10,000mm", null, null), A))).isPositive();
    }

    @Test
    @DisplayName("설명에 있는데 게시 중인 표시가 없는 기능의 말을 알려 준다")
    void unbackedWords() {
        String was = jdbc.queryForObject("SELECT SUMMARY_DESC FROM PRD_STYLE_CONTENT WHERE STYLE_ID = 1", String.class);
        jdbc.update("UPDATE PRD_STYLE_CONTENT SET SUMMARY_DESC = '보온과 방수가 되는 Windproof 코트' WHERE STYLE_ID = 1");
        try {
            @SuppressWarnings("unchecked") var words = (List<Map<String, Object>>) claims.list(COAT, A).get("unbackedWords");
            assertThat(words).extracting(w -> w.get("type")).containsExactly("WATERPROOF", "WINDPROOF");   // 보온은 게시 중
        } finally {
            jdbc.update("UPDATE PRD_STYLE_CONTENT SET SUMMARY_DESC = ? WHERE STYLE_ID = 1", was);
        }
    }

    @Test
    @DisplayName("기한이 지난 표시는 작업 전에도 고객에게 보이지 않고, 매일 작업이 내린다. 곧 끝나는 것은 한 번만 알린다")
    void expiry() {
        jdbc.update("UPDATE PRD_STYLE_FUNCTIONAL_CLAIM SET REPORT_VALID_UNTIL_DT = '2026-12-05' WHERE STYLE_FUNCTIONAL_CLAIM_ID = 1");
        assertThat(claims.posted(COAT)).isEmpty();
        long soon = draft("WATER_REPELLENT", null, LocalDate.of(2026, 12, 20));
        post(soon);
        jobs.run();
        assertThat(state(POSTED)).isEqualTo("STOPPED/REPORT_EXPIRED");
        assertThat(state(soon)).isEqualTo("POSTED/-");
        int sent = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", Integer.class, maxSend);
        assertThat(sent).isGreaterThanOrEqualTo(2);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jobs.run();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", Integer.class, maxSend)).isEqualTo(sent);
    }

    // ---------------------------------------------------------------- 동시

    /** 둘을 함께 시작한다. @return 실패한 것 */
    private List<Throwable> both(Runnable x, Runnable y) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(2);
        List<Throwable> failed = Collections.synchronizedList(new ArrayList<>());
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (Runnable r : List.of(x, y)) pool.submit(() -> {
                try {
                    gate.await();
                    r.run();
                } catch (Throwable t) {
                    failed.add(t);
                }
            });
        }
        assertThat(failed).allMatch(t -> t instanceof BusinessException || t instanceof RowVersionConflictException, "교착이 아님: " + failed);
        return failed;
    }

    /** 게시 중인 원단 시험의 버전은 언제나 그 원단의 지금 버전이다 */
    private void noStaleClaim() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE_FUNCTIONAL_CLAIM c JOIN PRD_FABRIC f ON f.FABRIC_ID = c.FABRIC_ID WHERE c.FUNCTIONAL_CLAIM_STATUS_CD = 'POSTED' AND c.FABRIC_COMPOSITION_VER <> f.COMPOSITION_VER", Integer.class)).isZero();
    }

    @Test
    @DisplayName("동시: 기능성 표시의 승인과 원단 혼용률 변경이 겹쳐도 옛 원단의 표시가 남지 않는다")
    void approveWhileFabricChanges() throws Exception {
        long id = draft("WATER_REPELLENT", WOOL70, null);
        run(A, () -> claims.requestReview(COAT, id, 0, A));
        run(B, () -> claims.report(COAT, id, B));
        int v = ver(WOOL70);
        both(() -> run(B, () -> claims.approve(COAT, id, 1, ALL, B)), () -> run(A, () -> fabrics.changeComposition(WOOL70, new CompositionInput(v, List.of(new Part("WOOL", 60), new Part("NYLON", 40)), "바뀜"), A)));
        assertThat(ver(WOOL70)).isEqualTo(v + 1);
        noStaleClaim();
    }

    @Test
    @DisplayName("동시: 상품의 원단 확인과 그 원단의 혼용률 변경이 겹치면 확인이 거절되거나 다시 볼 상품이 된다")
    void verifyWhileFabricChanges() throws Exception {
        write(SHELL, COTTON);
        List<Seen> s = seen(SHELL, true);
        int v = ver(COTTON);
        List<Throwable> failed = both(() -> run(B, () -> styleFabrics.verify(COAT, new VerifyInput(SHELL, s), B)),
                () -> run(A, () -> fabrics.changeComposition(COTTON, new CompositionInput(v, List.of(new Part("COTTON", 90), new Part("POLYURETHANE", 10)), "바뀜"), A)));
        if (failed.isEmpty()) assertThat(fabrics.outdated(null, null).items()).extracting(x -> x.get("fabricId")).contains(COTTON);
        else assertThat(seen(SHELL, true)).hasSize(1);
        noStaleClaim();
    }

    @Test
    @DisplayName("동시: 완제품 표시의 승인과 상품의 원단 확인이 겹치면 게시된 채 남지 않는다")
    void approveWhileStyleFabricChanges() throws Exception {
        write(SHELL, COTTON);
        long id = draft("WATER_REPELLENT", null, null);
        run(A, () -> claims.requestReview(COAT, id, 0, A));
        List<Seen> s = seen(SHELL, true);
        run(B, () -> claims.report(COAT, id, B));
        List<Throwable> failed = both(() -> run(B, () -> claims.approve(COAT, id, 1, ALL, B)), () -> run(B, () -> styleFabrics.verify(COAT, new VerifyInput(SHELL, s), B)));
        assertThat(state(id)).isEqualTo(failed.isEmpty() ? "STOPPED/FABRIC_CHANGED" : "DRAFT/-");   // 승인이 나중이면 거절
        assertThat(claims.posted(COAT)).isEmpty();
    }

    @Test
    @DisplayName("동시: 같은 표시를 두 번 승인하거나 같은 원단을 두 번 고치면 하나만 된다")
    void twice() throws Exception {
        long id = draft("WATER_REPELLENT", null, null);
        run(A, () -> claims.requestReview(COAT, id, 0, A));
        run(B, () -> claims.report(COAT, id, B));
        assertThat(both(() -> run(B, () -> claims.approve(COAT, id, 1, ALL, B)), () -> run(B, () -> claims.approve(COAT, id, 1, ALL, B)))).hasSize(1);
        assertThat(claims.posted(COAT)).hasSize(2);
        int v = ver(COTTON);
        assertThat(both(() -> run(A, () -> fabrics.changeComposition(COTTON, new CompositionInput(v, List.of(new Part("COTTON", 90), new Part("NYLON", 10)), "가"), A)),
                () -> run(B, () -> fabrics.changeComposition(COTTON, new CompositionInput(v, List.of(new Part("COTTON", 80), new Part("NYLON", 20)), "나"), B)))).hasSize(1);
        assertThat(fabrics.detail(COTTON).get("version")).isEqualTo(2);
    }

    @Test
    @DisplayName("HTTP: 상품 상세의 기능성 표시와 성적서 내려받기, 관리자 API는 로그인해야 하고 성적서는 공개 주소로 열리지 않는다")
    void http() throws Exception {
        mvc.perform(get("/api/products/" + COAT_NO).header(SalesChannel.HEADER, "PC")).andExpect(status().isOk())
                .andExpect(jsonPath("$.functionalClaims[0].claimId").value((int) POSTED)).andExpect(jsonPath("$.functionalClaims[0].result").value("보온율 45%"));
        mvc.perform(get("/api/products/" + COAT_NO + "/claims/1/report").header(SalesChannel.HEADER, "PC")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"test-report-1.pdf\"")).andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get("/api/products/" + COAT_NO + "/claims/999999/report").header(SalesChannel.HEADER, "PC")).andExpect(status().isNotFound());
        mvc.perform(get("/media/claims/1/report.pdf")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/admin/fabrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/styles/1/claims")).andExpect(status().isUnauthorized());
    }
}
