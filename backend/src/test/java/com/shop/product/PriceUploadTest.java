package com.shop.product;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.excel.ExcelForm.RowError;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Created;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.PriceUploadService;
import com.shop.product.service.PriceUploadService.Check;
import com.shop.product.service.PriceUploadService.Parsed;
import com.shop.product.service.PriceUploadService.Saved;
import jakarta.servlet.http.Cookie;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 가격 변경 엑셀 일괄 업로드 (구현 IM-773 A~IM-781 A). 시각·테스트 데이터·되돌리기는 PriceChangeTest와 같다:
 * 파자마 스타일 3 MW26FWPJ001(69,000원, 컬러 NV, SKU MW26FWPJ001-NV-M) · 4 MW26FWTS003(39,000원) · 5 MW26FWPT004(29,000원, SKU MW26FWPT004-NV-M), 한도 30%.
 * 저장한 원본 파일(./build/media/price-uploads/...)도 끝나면 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PriceUploadTest.Clocks.class})
class PriceUploadTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String D8 = "2026-12-08 00:00", D10 = "2026-12-10 00:00", D12 = "2026-12-12 00:00";
    static final long MD = 7;
    static final String PW = "Shop!Pass2026";
    static final long[] ADMINS = {7, 9, 12, 21};
    static final Path MEDIA = Path.of("build/media").toAbsolutePath();

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired PriceChangeService prices;
    @Autowired PriceUploadService uploads;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    static final Map<String, String> RESTORE = new LinkedHashMap<>();

    static {
        RESTORE.put("PRD_PRICE_HIST:PRICE_HIST_ID", "APPLIED_AT, ENDED_AT, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD,"
                + " PRICE_REVOCATION_REASON_CN, SUPERSEDED_BY_PRICE_HIST_ID");
        RESTORE.put("PRD_PRICE_CHANGE_REQUEST:PRICE_CHANGE_REQUEST_ID", "PRICE_CHANGE_APPROVAL_STATUS_CD, APPROVAL_DECIDED_BY_ADMIN_USER_ID, APPROVAL_DECIDED_AT,"
                + " APPROVAL_COMMENT_CN, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID, PRICE_REVOCATION_REASON_CD, PRICE_REVOCATION_REASON_CN");
        RESTORE.put("PRD_STYLE:STYLE_ID", "LIST_PRICE_AMT, CURRENT_SALE_PRICE_AMT, CURRENT_DISCOUNT_RT, CURRENT_PRICE_HIST_ID, CURRENT_PRICE_APPLY_END_AT,"
                + " LOWEST_SALE_PRICE_AMT, MAX_DISPLAY_DISCOUNT_RT, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_STYLE_COLOR:STYLE_COLOR_ID", "CURRENT_SALE_PRICE_AMT, CURRENT_PRICE_HIST_ID, NEXT_SALE_PRICE_AMT, NEXT_PRICE_APPLY_START_AT,"
                + " COMPARISON_BASE_PRICE_AMT, COMPARISON_PERIOD_START_AT, PRICE_CACHE_UPDATED_AT");
        RESTORE.put("PRD_SKU:SKU_ID", "EXTRA_PRICE_AMT, CURRENT_EXTRA_PRICE_HIST_ID, NEXT_EXTRA_PRICE_AMT, NEXT_EXTRA_PRICE_APPLY_START_AT, EXTRA_PRICE_CACHE_UPDATED_AT");
        RESTORE.put("SYS_BATCH_JOB:BATCH_JOB_ID", "LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT");
    }

    final Map<String, List<Map<String, Object>>> saved = new HashMap<>();
    final String updCols = ", UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
    long maxHist, maxReq, maxRun, maxSession, maxCode, maxLog, maxAction;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        LimitSeed.raise(jdbc, 3, 4, 5);   // 기준 30%, 한도 99% (STB-123)
        clock.set(NOW);
        maxHist = max("PRICE_HIST_ID", "PRD_PRICE_HIST");
        maxReq = max("PRICE_CHANGE_REQUEST_ID", "PRD_PRICE_CHANGE_REQUEST");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        RESTORE.forEach((k, cols) -> {
            String[] t = k.split(":");
            saved.put(k, jdbc.queryForList("SELECT " + t[1] + ", " + cols + updCols + " FROM " + t[0]));
        });
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (7, 9, 12, 21)");
    }

    @AfterEach
    void restore() {
        LimitSeed.restore(jdbc);
        saved.forEach((k, rows) -> {
            String[] t = k.split(":");
            List<String> names = Arrays.stream((RESTORE.get(k) + updCols).split(",")).map(String::trim).toList();
            String set = String.join(", ", names.stream().map(n -> n + " = ?").toList());
            for (Map<String, Object> r : rows) {
                List<Object> args = new ArrayList<>(names.stream().map(r::get).toList());
                args.add(r.get(t[1]));
                jdbc.update("UPDATE " + t[0] + " SET " + set + " WHERE " + t[1] + " = ?", args.toArray());
            }
        });
        jdbc.update("UPDATE PRD_PRICE_HIST SET SUPERSEDED_BY_PRICE_HIST_ID = NULL, REVOKED_AT = NULL, REVOKED_BY_ADMIN_USER_ID = NULL,"
                + " PRICE_REVOCATION_REASON_CD = NULL, PRICE_REVOCATION_REASON_CN = NULL WHERE PRICE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID > ?", maxReq);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, LAST_AUTHENTICATION_FAILED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"), r.get("LAST_AUTHENTICATION_FAILED_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
    }

    @AfterEach
    void removeFiles() throws Exception {
        Path dir = MEDIA.resolve("price-uploads/2026");
        if (Files.isDirectory(dir))
            try (var s = Files.list(dir)) {
                for (Path f : s.toList()) Files.deleteIfExists(f);
            }
    }

    // ---------------------------------------------------------------- 서비스 사례

    @Test
    @DisplayName("틀린 줄은 줄 번호마다 오류, 파일 전체 거부, 요청·파일이 남지 않음 (IM-776 A)")
    void rowErrors() {
        byte[] f = xlsx(
                row("SALE_PRICE", "MW26FWPJ001", null, null, "55200", D8, D10, "MARKDOWN"),       // 2 맞음
                row("SALE_PRICE", "NO_SUCH", null, null, "55200", D8, null, "MARKDOWN"),          // 3 없는 품번
                row("SALE_PRICE", "MW26FWPJ001", "BK", null, "55200", D12, null, "MARKDOWN"),     // 4 품번에 없는 컬러
                row("SKU_EXTRA_PRICE", "MW26FWPJ001", null, "MW26FWPT004-NV-M", "1000", D8, null, "EXTRA_PRICE_CHANGE"),   // 5 다른 품번의 SKU
                row("SALE_PRICE", "MW26FWTS003", null, null, "-10", D8, null, "MARKDOWN"),        // 6 음수
                row("SALE_PRICE", "MW26FWTS003", null, null, "30000", "12/08", null, "MARKDOWN"),   // 7 일시 형식
                row("SALE_PRICE", "MW26FWTS003", null, null, "30000", "2026-12-01 00:00", null, "MARKDOWN"),   // 8 지난 시각
                row("SALE_PRICE", "MW26FWPJ001", null, null, "50000", D8, null, "MARKDOWN"));    // 9 같은 대상·시작
        long reqs = count();
        Parsed p = uploads.parse(f);
        Check c = as(MD, () -> uploads.check(MD, p, null, null));
        assertThat(c.errors()).extracting(RowError::rowNo).containsExactly(3, 4, 5, 6, 7, 8, 9);
        assertThat(c.errors().get(0).message()).contains("없는 품번");
        assertThat(c.errors().get(1).message()).contains("컬러 BK");
        assertThat(c.errors().get(2).message()).contains("SKU가 아닙니다");
        assertThat(c.approvalRequired()).isNull();
        assertError(() -> as(MD, () -> uploads.save(MD, f, p, "틀린 파일", null, null)), ErrorCode.EXCEL_ROWS_INVALID);
        assertThat(count()).isEqualTo(reqs);
        assertThat(Files.exists(MEDIA.resolve("price-uploads/2026"))
                && Objects.requireNonNull(MEDIA.resolve("price-uploads/2026").toFile().list()).length > 0).isFalse();
    }

    @Test
    @DisplayName("검사는 판정만 보이고 되돌림, 저장은 요청 1건 + 원본 경로·SHA-256, 화면 요청과 같은 결과 (IM-777 A, IM-779 A)")
    void checkThenSave() throws Exception {
        byte[] f = xlsx(
                row("SALE_PRICE", "MW26FWPJ001", null, null, "55,200", D8, D10, "MARKDOWN"),
                row("SALE_PRICE", "MW26FWTS003", "NV", null, "35100", D8, null, "MARKDOWN"),
                row("SKU_EXTRA_PRICE", "MW26FWPT004", null, "MW26FWPT004-NV-M", "1000", "2026-12-08 00:00:00", null, "EXTRA_PRICE_CHANGE"));
        long reqs = count();
        Parsed p = uploads.parse(f);
        assertThat(p.errors()).isEmpty();
        Check c = as(MD, () -> uploads.check(MD, p, "니트 시즌오프", null));
        assertThat(c.lineCnt()).isEqualTo(3);
        assertThat(c.styleCnt()).isEqualTo(3);
        assertThat(c.approvalRequired()).isFalse();
        assertThat(c.maxRequestedDiscountRt()).isEqualTo(20);
        assertThat(c.styles()).extracting(PriceUploadService.StylePreview::styleNo).contains("MW26FWPJ001", "MW26FWTS003");
        assertThat(count()).isEqualTo(reqs);   // 되돌림

        Saved s = as(MD, () -> uploads.save(MD, f, p, "니트 시즌오프", "엑셀", null));
        assertThat(s.created().requestNo()).isEqualTo("PCR-20261206-001");   // 검사로 쓴 번호도 되돌아감
        assertThat(s.uploadFileUrl()).isEqualTo("price-uploads/2026/PCR-20261206-001.xlsx");
        assertThat(s.created().priceHistIds()).hasSize(4);   // 3줄 + 스타일 전체 특가 복귀 행
        Map<String, Object> req = jdbc.queryForMap("SELECT * FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", s.created().requestNo());
        assertThat(req.get("UPLOAD_FILE_URL")).isEqualTo(s.uploadFileUrl());
        assertThat((byte[]) req.get("UPLOAD_FILE_HASH")).isEqualTo(MessageDigest.getInstance("SHA-256").digest(f));
        assertThat(Files.readAllBytes(MEDIA.resolve(s.uploadFileUrl()))).isEqualTo(f);
        assertThat((byte[]) uploads.uploadFile(s.created().requestNo()).get("bytes")).isEqualTo(f);
        assertThat(prices.detail(s.created().requestNo()).get("uploadFile")).isEqualTo(true);   // 상세가 원본 있음을 알림 (IM-785 A)
        Long skuHist = jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_HIST WHERE PRICE_CHANGE_REQUEST_ID = ? AND SKU_ID = 8 AND EXTRA_PRICE_AMT = 1000",
                Long.class, req.get("PRICE_CHANGE_REQUEST_ID"));
        assertThat(skuHist).isEqualTo(1);
    }

    @Test
    @DisplayName("한도 초과는 검사에서 결재 필요·초과 품번, 겹침은 검사에서 품번 목록 → 저장 409 → 선택 저장 (IM-777 A, IM-778 A)")
    void approvalAndOverlap() {
        Check big = as(MD, () -> uploads.check(MD, uploads.parse(xlsx(row("SALE_PRICE", "MW26FWTS003", null, null, "23000", D8, null, "MARKDOWN"))), null, null));
        assertThat(big.approvalRequired()).isTrue();
        assertThat(big.overLimitStyleNos()).containsExactly("MW26FWTS003");

        Created old = as(MD, () -> prices.create(MD, new CreateInput("파자마 4 특가", null,
                List.of(new Line("SALE_PRICE", 4L, null, null, BigDecimal.valueOf(35_100), LocalDateTime.of(2026, 12, 7, 0, 0), LocalDateTime.of(2026, 12, 9, 0, 0), "MARKDOWN")), null)));
        byte[] f = xlsx(row("SALE_PRICE", "MW26FWTS003", null, null, "33000", D8, D10, "MARKDOWN"),
                row("SALE_PRICE", "MW26FWPJ001", null, null, "62100", D8, null, "MARKDOWN"));
        Parsed p = uploads.parse(f);
        Check c = as(MD, () -> uploads.check(MD, p, null, null));
        assertThat(c.overlaps()).extracting(PriceUploadService.Overlap::styleNo).containsExactly("MW26FWTS003");
        assertThat(c.approvalRequired()).isNull();
        BusinessException e = assertError(() -> as(MD, () -> uploads.save(MD, f, p, "겹침", null, null)), ErrorCode.PRICE_SCHEDULE_OVERLAP);
        assertThat(e.properties().get("overlaps").toString()).contains("MW26FWTS003");
        assertThat(as(MD, () -> uploads.check(MD, p, null, Map.of("MW26FWTS003", "EXCLUDE"))).styleCnt()).isEqualTo(2);
        Saved s = as(MD, () -> uploads.save(MD, f, p, "겹침 철회", null, Map.of("MW26FWTS003", "WITHDRAW_EXISTING")));
        assertThat(s.created().supersededPriceHistIds()).contains(old.priceHistIds().getFirst());
        assertError(() -> as(MD, () -> uploads.check(MD, p, null, Map.of("NO_SUCH", "EXCLUDE"))), ErrorCode.PRICE_REQUEST_INVALID);
    }

    @Test
    @DisplayName("동시성: 같은 스타일을 겹치게 담은 두 파일을 동시에 저장하면 하나만 저장되고 원본 파일도 하나만 남음")
    void concurrentSave() throws Exception {
        byte[] a = xlsx(row("SALE_PRICE", "MW26FWPJ001", null, null, "55200", D8, D10, "MARKDOWN"));
        byte[] b = xlsx(row("SALE_PRICE", "MW26FWPJ001", null, null, "58650", D8, D12, "MARKDOWN"));
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<Object> fa = ex.submit(() -> { go.await(); return trySave(a, "A"); });
            Future<Object> fb = ex.submit(() -> { go.await(); return trySave(b, "B"); });
            go.countDown();
            List<Object> out = List.of(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
            assertThat(out.stream().filter(o -> o instanceof Saved).count()).isEqualTo(1);
            assertThat(out.stream().filter(o -> o == ErrorCode.PRICE_SCHEDULE_OVERLAP).count()).isEqualTo(1);
        } finally {
            ex.shutdownNow();
        }
        assertThat(MEDIA.resolve("price-uploads/2026").toFile().list()).hasSize(1);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 양식 내려받기, 권한 없음·담당 밖 403, 검사 200, 저장 201, 원본 내려받기, 공개 미디어 경로로는 404")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        byte[] f = xlsx(row("SALE_PRICE", "MW26FWTS003", null, null, "35100", D8, D10, "MARKDOWN"));
        MockMultipartFile file = new MockMultipartFile("file", "markdown.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", f);
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(get("/api/admin/price-change-requests/excel-template"))).andExpect(status().isOk());
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(multipart("/api/admin/price-change-requests/excel/check").file(file)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login choi = login("md.choi", 12);
        mvc.perform(choi.with(multipart("/api/admin/price-change-requests/excel/check").file(file)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(kim.with(multipart("/api/admin/price-change-requests/excel/check").file(file)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvalRequired").value(false)).andExpect(jsonPath("$.lineCnt").value(1));
        MvcResult r = mvc.perform(kim.with(multipart("/api/admin/price-change-requests/excel").file(file).param("title", "파자마 4 엑셀")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.uploadFileUrl").exists()).andReturn();
        String no = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.created.requestNo");
        byte[] down = mvc.perform(kim.with(get("/api/admin/price-change-requests/" + no + "/upload-file")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(down).isEqualTo(f);
        mvc.perform(get("/media/price-uploads/2026/" + no + ".xlsx")).andExpect(status().isNotFound());
        mvc.perform(kim.with(multipart("/api/admin/price-change-requests/excel").file(file).param("title", "다시").param("overlapChoices", "not json")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PRICE_REQUEST_INVALID"));
        // 된 작업만 1행씩, 거절된 요청은 남지 않음 (STB-85)
        assertThat(actionLogs()).containsExactly("BULK_UPLOAD PRD_PRICE_CHANGE_REQUEST 가격 변경 엑셀 요청");
    }

    /** 이 시험이 남긴 관리자 작업 로그: 유형, 대상 테이블, 작업 (STB-85) */
    private List<String> actionLogs() {
        return jdbc.queryForList("SELECT CONCAT(ACTION_TYPE_CD, ' ', TARGET_TABLE_NM, ' ', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID",
                String.class, maxAction);
    }

    // ---------------------------------------------------------------- 도우미

    private Object trySave(byte[] f, String title) {
        try {
            return as(MD, () -> uploads.save(MD, f, uploads.parse(f), title, null, null));
        } catch (BusinessException e) {
            return e.code();
        }
    }

    private static String[] row(String... cells) {
        return cells;
    }

    private static byte[] xlsx(String[]... rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("가격 변경");
            Row h = sh.createRow(0);
            for (int i = 0; i < PriceUploadService.HEADERS.size(); i++) h.createCell(i).setCellValue(PriceUploadService.HEADERS.get(i));
            for (int n = 0; n < rows.length; n++) {
                Row r = sh.createRow(n + 1);
                for (int i = 0; i < rows[n].length; i++) if (rows[n][i] != null) r.createCell(i).setCellValue(rows[n][i]);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_CHANGE_REQUEST", Long.class);
    }

    record Login(Cookie session, Cookie csrf) {
        <B extends AbstractMockHttpServletRequestBuilder<B>> B with(B b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private static <T> T as(long admin, Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(admin), work);
    }

    private static BusinessException assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
