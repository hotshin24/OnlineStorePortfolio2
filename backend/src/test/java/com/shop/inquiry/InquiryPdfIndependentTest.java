package com.shop.inquiry;

import com.shop.TestcontainersConfiguration;
import com.shop.common.pdf.PdfRenderer;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.ByteArrayOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번 독립 시험 (CL-225 B): compose.yaml로 띄운 변환 컨테이너와 실제 HTTP. GitHub에서만 돈다. 합치지 않는 가지 */
@EnabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class InquiryPdfIndependentTest {

    static final Path MEDIA = Path.of("build/media-s23pdf").toAbsolutePath();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("shop.inquiry.pdf-renderer-url", () -> "http://172.31.225.10:8080");
        r.add("shop.product.media.root", MEDIA::toString);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtProperties jwt;
    @Autowired Clock clock;
    final HttpClient http = HttpClient.newHttpClient();

    private static void compose(String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("docker", "compose", "-f", "../infra/pdf-render/compose.yaml"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException(out);
    }

    @BeforeAll
    static void up() throws Exception {
        compose("up", "-d", "--build");
        for (int i = 0; ; i++) {
            try (Socket s = new Socket()) { s.connect(new java.net.InetSocketAddress("172.31.225.10", 8080), 1000); return; }
            catch (java.io.IOException e) { if (i > 60) throw e; Thread.sleep(500); }
        }
    }

    @AfterAll
    static void down() throws Exception { compose("down"); }

    // ---------------------------------------------------------------- PDF 만들기

    /** @param count 쪽 목록에 적는 쪽 수 (실제와 다르게 적을 수 있다) @param draw 쪽마다 그릴 것 */
    static byte[] pdf(int pages, int count, String draw) {
        StringBuilder b = new StringBuilder("%PDF-1.4\n"), kids = new StringBuilder();
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < pages; i++) kids.append(3 + i).append(" 0 R ");
        obj(b, at, "<< /Type /Catalog /Pages 2 0 R >>");
        obj(b, at, "<< /Type /Pages /Count " + count + " /Kids [" + kids + "] >>");
        for (int i = 0; i < pages; i++) obj(b, at, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] /Contents " + (3 + pages) + " 0 R >>");
        obj(b, at, "<< /Length " + draw.length() + " >>\nstream\n" + draw + "\nendstream");
        int x = b.length();
        b.append("xref\n0 ").append(at.size() + 1).append("\n0000000000 65535 f \n");
        for (int o : at) b.append(String.format("%010d 00000 n \n", o));
        b.append("trailer\n<< /Size ").append(at.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(x).append("\n%%EOF\n");
        return b.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void obj(StringBuilder b, List<Integer> at, String body) {
        at.add(b.length());
        b.append(at.size()).append(" 0 obj\n").append(body).append("\nendobj\n");
    }

    /** 압축이 잘 되지 않는 그림: 작은 네모를 아무 색으로 */
    static String noise(int n) {
        Random r = new Random(23);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) s.append(String.format(Locale.ROOT, "%.2f %.2f %.2f rg %.1f %.1f 2 2 re f\n", r.nextDouble(), r.nextDouble(), r.nextDouble(), r.nextDouble() * 298, r.nextDouble() * 298));
        return s.toString();
    }

    static final String BOX = "0 0 0 rg 0 0 100 100 re f";

    // ---------------------------------------------------------------- 올리기

    static final String EDGE = "s23edge";

    private static byte[] body(String title, byte[] pdf) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        String json = "{\"type\":\"OTHER_INQUIRY\",\"title\":\"" + title + "\",\"body\":\"내용\"}";
        o.writeBytes(("--" + EDGE + "\r\nContent-Disposition: form-data; name=\"inquiry\"\r\nContent-Type: application/json\r\n\r\n" + json + "\r\n--" + EDGE
                + "\r\nContent-Disposition: form-data; name=\"photos\"; filename=\"a.pdf\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        o.writeBytes(pdf);
        o.writeBytes(("\r\n--" + EDGE + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return o.toByteArray();
    }

    private String token(long member) { return "Bearer " + new JwtService(jwt, clock).issue(TokenAudience.MEMBER, member).value(); }

    private CompletableFuture<HttpResponse<String>> send(long member, String title, byte[] pdf) {
        return http.sendAsync(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/members/me/inquiries")).timeout(Duration.ofSeconds(120)).header("Authorization", token(member))
                .header("X-Sales-Channel", "PC").header("Content-Type", "multipart/form-data; boundary=" + EDGE).POST(HttpRequest.BodyPublishers.ofByteArray(body(title, pdf))).build(), HttpResponse.BodyHandlers.ofString());
    }

    private List<String> urls(String title) {
        return jdbc.queryForList("SELECT a.FILE_URL FROM CLM_INQUIRY_ATTACHMENT a JOIN CLM_INQUIRY_MESSAGE m ON m.INQUIRY_MESSAGE_ID = a.INQUIRY_MESSAGE_ID JOIN CLM_INQUIRY q ON q.INQUIRY_ID = m.INQUIRY_ID"
                + " WHERE q.INQUIRY_TITLE_NM LIKE ? ORDER BY a.SORT_SN", String.class, title);
    }

    private static Set<String> disk() throws Exception {
        Path at = MEDIA.resolve("inquiries");
        if (!Files.exists(at)) return new TreeSet<>();
        try (var s = Files.walk(at)) {
            Set<String> out = new TreeSet<>();
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                byte[] b = Files.readAllBytes(p);
                assertThat(b[0] == '%' && b[1] == 'P').as("원본 PDF가 디스크에 남음 " + p).isFalse();
                out.add(MEDIA.relativize(p).toString());
            }
            return out;
        }
    }

    private void diskMatchesRows() throws Exception {
        assertThat(disk()).isEqualTo(new TreeSet<>(jdbc.queryForList("SELECT FILE_URL FROM CLM_INQUIRY_ATTACHMENT WHERE CREATED_BY_TYPE_CD = 'MEMBER' AND FILE_URL LIKE 'inquiries/%.jpg' AND INQUIRY_MESSAGE_ID IN"
                + " (SELECT m.INQUIRY_MESSAGE_ID FROM CLM_INQUIRY_MESSAGE m JOIN CLM_INQUIRY q ON q.INQUIRY_ID = m.INQUIRY_ID WHERE q.INQUIRY_TITLE_NM LIKE 's23%')", String.class)));
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("[23] HTTP로 3쪽을 올리면 그림 3장이 되고, 원본은 디스크에 없고, 본인은 그림으로 보고 남은 못 본다")
    void upload() throws Exception {
        var r = send(1, "s23올리기", pdf(3, 3, BOX)).get();
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        assertThat(urls("s23올리기")).hasSize(3);
        diskMatchesRows();
        var a = jdbc.queryForMap("SELECT q.INQUIRY_NO n, a.INQUIRY_ATTACHMENT_ID i FROM CLM_INQUIRY_ATTACHMENT a JOIN CLM_INQUIRY_MESSAGE m ON m.INQUIRY_MESSAGE_ID = a.INQUIRY_MESSAGE_ID JOIN CLM_INQUIRY q ON q.INQUIRY_ID = m.INQUIRY_ID WHERE q.INQUIRY_TITLE_NM = 's23올리기' LIMIT 1");
        for (long who : new long[]{1, 3}) {
            var g = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/members/me/inquiries/" + a.get("n") + "/attachments/" + a.get("i"))).header("Authorization", token(who)).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(g.statusCode()).isEqualTo(who == 1 ? 200 : 404);
            if (who == 1) assertThat(g.headers().firstValue("Content-Type")).contains("image/jpeg");
        }
    }

    @Test
    @DisplayName("[23] 여덟 명 몫을 한꺼번에: 받거나(201) 잠시 뒤 다시(503)만 있고, 받은 것은 쪽이 모두 있고, 거절한 것은 행도 파일도 없다. 그 뒤 하나는 바로 된다")
    void together() throws Exception {
        byte[] heavy = pdf(20, 20, noise(12_000));
        long t = System.nanoTime();
        List<CompletableFuture<HttpResponse<String>>> all = new ArrayList<>();
        for (int i = 0; i < 8; i++) all.add(send(i % 2 == 0 ? 1 : 3, "s23겹침" + i, heavy));
        Map<Integer, Integer> seen = new TreeMap<>();
        for (int i = 0; i < 8; i++) {
            var r = all.get(i).get();
            seen.merge(r.statusCode(), 1, Integer::sum);
            assertThat(r.statusCode()).as(r.body()).isIn(201, 503);
            assertThat(urls("s23겹침" + i)).as("s23겹침" + i + " " + r.statusCode()).hasSize(r.statusCode() == 201 ? 20 : 0);
        }
        Runtime rt = Runtime.getRuntime();
        System.out.println("[23] PDF 겹침 " + seen + ", " + (System.nanoTime() - t) / 1_000_000_000L + "초, 힙 " + (rt.totalMemory() - rt.freeMemory() >> 20) + "/" + (rt.maxMemory() >> 20) + "MB, 원본 " + heavy.length / 1024 + "KB");
        assertThat(seen).containsKey(201);
        assertThat(send(1, "s23겹침뒤", pdf(1, 1, BOX)).get().statusCode()).isEqualTo(201);
        diskMatchesRows();
    }

    @Test
    @DisplayName("[23] 올리다 끊기거나, 다 보내고 답을 기다리지 않고 끊어도: 행과 파일이 맞고 다음 고객은 된다")
    void cut() throws Exception {
        byte[] b = body("s23끊김", pdf(10, 10, noise(3_000)));
        for (int part : new int[]{b.length / 2, b.length}) {
            try (Socket s = new Socket("127.0.0.1", port)) {
                s.getOutputStream().write(("POST /api/members/me/inquiries HTTP/1.1\r\nHost: x\r\nAuthorization: " + token(1) + "\r\nX-Sales-Channel: PC\r\nContent-Type: multipart/form-data; boundary=" + EDGE + "\r\nContent-Length: " + b.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                s.getOutputStream().write(b, 0, part);
                s.getOutputStream().flush();
                Thread.sleep(300);
            }
        }
        int status = 0;
        for (int i = 0; i < 12 && status != 201; i++) { status = send(3, "s23끊긴뒤", pdf(1, 1, BOX)).get().statusCode(); if (status != 201) Thread.sleep(3000); }
        assertThat(status).isEqualTo(201);
        Thread.sleep(5000);
        System.out.println("[23] 끊긴 요청이 남긴 그림 " + urls("s23끊김").size());
        assertThat(urls("s23끊김").size()).as("다 저장되거나 하나도 없거나").isIn(0, 10);
        diskMatchesRows();
    }

    @Test
    @DisplayName("[23] 두 쪽인데 쪽 수를 1로 적은 PDF: 한 쪽만 받아 놓고 다 받은 것으로 하지 않는다")
    void hiddenPage() throws Exception {
        var r = send(1, "s23쪽수", pdf(2, 1, BOX)).get();
        System.out.println("[23] 쪽 수 1로 적은 두 쪽: " + r.statusCode() + ", 그림 " + urls("s23쪽수").size());
        if (r.statusCode() == 201) assertThat(urls("s23쪽수")).hasSize(2);
    }

    @Test
    @DisplayName("[23] 변환 컨테이너가 답을 시작하고 멈춰도 요청은 끝난다 (75초 안)")
    void stalled() throws Exception {
        try (ServerSocket fake = new ServerSocket(0)) {
            Thread.ofVirtual().start(() -> {
                try (Socket s = fake.accept()) {
                    s.getInputStream().read(new byte[4096]);
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n\0\0\0\1".getBytes(StandardCharsets.ISO_8859_1));
                    s.getOutputStream().flush();
                    Thread.sleep(200_000);
                } catch (Exception ignored) { }
            });
            var done = CompletableFuture.supplyAsync(() -> {
                try { new PdfRenderer("http://127.0.0.1:" + fake.getLocalPort()).render(pdf(1, 1, BOX)); return "그림"; } catch (PdfRenderer.PdfException e) { return e.reason.name(); }
            });
            String got;
            try { got = done.get(75, java.util.concurrent.TimeUnit.SECONDS); } catch (java.util.concurrent.TimeoutException e) { got = "75초가 지나도 끝나지 않음"; }
            assertThat(got).isEqualTo("BUSY");
        }
    }
}
