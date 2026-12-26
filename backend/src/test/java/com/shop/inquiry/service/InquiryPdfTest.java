package com.shop.inquiry.service;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.photo.PhotoSanitizer;
import com.shop.common.web.BusinessException;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.InquiryRows.Attachment;
import com.shop.product.media.MediaStorage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 문의의 PDF를 격리 컨테이너로 바꾸기 (CL-225 B). 바깥 길이 없는 망에는 리눅스에서만 닿으므로 GitHub에서 돈다 */
@EnabledOnOs(OS.LINUX)
class InquiryPdfTest {

    static Network net;
    static GenericContainer<?> box;
    static String url;

    final Map<String, byte[]> stored = new LinkedHashMap<>();
    InquiryFiles files;

    @BeforeAll
    static void start() {
        net = Network.builder().createNetworkCmdModifier(c -> c.withInternal(true)).build();
        // 저장소 루트와 backend 어느 자리에서 실행해도 같은 이미지 자료를 쓴다.
        Path context = Path.of("infra/pdf-render");
        if (!java.nio.file.Files.isRegularFile(context.resolve("Dockerfile"))) context = Path.of("../infra/pdf-render");
        assertThat(context.resolve("Dockerfile")).isRegularFile();
        box = new GenericContainer<>(new ImageFromDockerfile("shop-pdf-render-test", false).withFileFromPath(".", context)).withNetwork(net)
                .withCreateContainerCmdModifier(c -> c.getHostConfig().withReadonlyRootfs(true).withCapDrop(com.github.dockerjava.api.model.Capability.ALL)
                        .withSecurityOpts(List.of("no-new-privileges:true")).withMemory(900L << 20).withMemorySwap(900L << 20).withPidsLimit(40L))
                .waitingFor(Wait.forLogMessage("ready\\n", 1));
        box.start();
        url = "http://" + box.getContainerInfo().getNetworkSettings().getNetworks().values().iterator().next().getIpAddress() + ":8080";
    }

    @AfterAll
    static void stop() {
        if (box != null) box.stop();
        if (net != null) net.close();
    }

    @BeforeEach
    void files() {
        files = files(url);
    }

    InquiryPolicy policy;

    private InquiryFiles files(String at) {
        MediaStorage storage = mock(MediaStorage.class);
        when(storage.put(anyString(), any(byte[].class))).thenAnswer(i -> {
            stored.put(i.getArgument(0), i.getArgument(1));
            return new MediaStorage.Stored(i.getArgument(0), "/media/" + i.getArgument(0));
        });
        doAnswer(i -> stored.remove(i.<String>getArgument(0))).when(storage).delete(anyString());
        policy = mock(InquiryPolicy.class);
        when(policy.photoMax()).thenReturn(5);
        when(policy.pdfEnabled()).thenReturn(true);
        when(policy.pdfPageMax()).thenReturn(20);
        when(policy.photoMaxBytes()).thenReturn(10 * 1024 * 1024);
        return new InquiryFiles(new PhotoSanitizer(), new PdfRenderer(at), storage, policy);
    }

    /** 쪽마다 검은 네모 하나. @param extra 문서 첫머리(카탈로그)에 더 넣을 것 */
    static byte[] pdf(int pages, int side, String extra, String trailer) {
        StringBuilder b = new StringBuilder("%PDF-1.4\n");
        List<Integer> at = new ArrayList<>();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages; i++) kids.append(3 + i).append(" 0 R ");
        obj(b, at, "<< /Type /Catalog /Pages 2 0 R " + extra + " >>");
        obj(b, at, "<< /Type /Pages /Count " + pages + " /Kids [" + kids + "] >>");
        for (int i = 0; i < pages; i++) obj(b, at, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + side + " " + side + "] /Contents " + (3 + pages) + " 0 R >>");
        String draw = "0 0 0 rg 0 0 " + side / 2 + " " + side / 2 + " re f";
        obj(b, at, "<< /Length " + draw.length() + " >>\nstream\n" + draw + "\nendstream");
        int xref = b.length();
        b.append("xref\n0 ").append(at.size() + 1).append("\n0000000000 65535 f \n");
        for (int o : at) b.append(String.format("%010d 00000 n \n", o));
        b.append("trailer\n<< /Size ").append(at.size() + 1).append(" /Root 1 0 R ").append(trailer).append(" >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        return b.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void obj(StringBuilder b, List<Integer> at, String body) {
        at.add(b.length());
        b.append(at.size()).append(" 0 obj\n").append(body).append("\nendobj\n");
    }

    private static MultipartFile file(String name, byte[] body) {
        return new MockMultipartFile("photos", name, "image/jpeg", body);   // 형식을 거짓으로 말해도 첫 바이트로 가린다
    }

    private void refused(String reason, MultipartFile... f) {
        assertThatThrownBy(() -> files.save(List.of(f))).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.properties()).containsEntry("reason", reason));
        assertThat(stored).as("거절하면 앞서 만든 그림도 남지 않는다").isEmpty();
    }

    @Test
    @DisplayName("PDF는 쪽마다 새 JPEG 한 장이 되고 원본은 저장하지 않는다. 이름에 몇 쪽인지 붙고, 함께 올린 사진과 순서가 이어진다")
    void pages() throws Exception {
        List<Attachment> a = files.save(List.of(file("C:\\김민수\\진단서.pdf", pdf(3, 300, "", ""))));
        assertThat(a).extracting(x -> x.originalFileNm).containsExactly("진단서.pdf (1/3)", "진단서.pdf (2/3)", "진단서.pdf (3/3)");
        assertThat(a).extracting(x -> x.sortSn).containsExactly(0, 1, 2);
        assertThat(a).allSatisfy(x -> assertThat(x.fileFormatCd).isEqualTo("JPG"));
        assertThat(stored).hasSize(3);
        for (byte[] j : stored.values()) {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(j));
            assertThat(Math.max(img.getWidth(), img.getHeight())).isEqualTo(2000);
            assertThat(img.getRGB(300, 1700) & 0xff).as("왼쪽 아래의 검은 네모").isLessThan(60);
            assertThat(img.getRGB(1700, 300) & 0xff).as("빈 곳").isGreaterThan(200);
        }
        stored.clear();
        var out = new java.io.ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), "jpg", out);
        assertThat(files.save(List.of(file("a.jpg", out.toByteArray()), file("b.pdf", pdf(2, 300, "", "")), file("c.jpg", out.toByteArray())))).extracting(x -> x.sortSn).containsExactly(0, 1, 2, 3);
        String longName = "가".repeat(200) + ".pdf";
        stored.clear();
        assertThat(files.save(List.of(file(longName, pdf(1, 300, "", "")))).getFirst().originalFileNm).endsWith(" (1/1)").hasSizeLessThanOrEqualTo(85);
    }

    @Test
    @DisplayName("거절: 21쪽, 두 개, 암호, 깨진 것, 이름만 PDF. 아주 큰 쪽은 정한 크기로 줄어든다")
    void limits() {
        refused("PDF_TOO_MANY_PAGES", file("a.pdf", pdf(21, 300, "", "")));
        refused("PDF_TOO_MANY", file("a.pdf", pdf(1, 300, "", "")), file("b.pdf", pdf(1, 300, "", "")));
        String key = "<" + "28".repeat(32) + ">";
        refused("PDF_ENCRYPTED", file("a.pdf", pdf(1, 300, "", "/Encrypt << /Filter /Standard /V 1 /R 2 /O " + key + " /U " + key + " /P -4 >> /ID [<00> <00>]")));
        refused("PDF_BROKEN", file("a.pdf", "%PDF-1.4\n아무 글".getBytes(StandardCharsets.UTF_8)));
        for (String lie : List.of("1", "3"))   // 두 쪽인데 다르게 적음 (D23-49)
            refused("PDF_BROKEN", file("a.pdf", new String(pdf(2, 300, "", ""), StandardCharsets.ISO_8859_1).replace("/Count 2", "/Count " + lie).getBytes(StandardCharsets.ISO_8859_1)));
        refused("TYPE", file("a.pdf", "그냥 글".getBytes(StandardCharsets.UTF_8)));
        assertThat(files.save(List.of(file("huge.pdf", pdf(1, 14_000, "", ""))))).hasSize(1);
        stored.clear();   // 위에서 받아들인 것
        when(policy.pdfPageMax()).thenReturn(2);
        refused("PDF_TOO_MANY_PAGES", file("a.pdf", pdf(3, 300, "", "")));
        when(policy.pdfPageMax()).thenReturn(20);
        assertThat(files.save(List.of(file("20.pdf", pdf(20, 300, "", ""))))).hasSize(20);
    }

    @Test
    @DisplayName("너무 복잡한 PDF는 시간 한도에서 멈추고, 그 뒤의 보통 PDF는 다시 된다")
    void tooComplex() {
        byte[] bomb = nested();
        long t = System.nanoTime();
        assertThatThrownBy(() -> files.save(List.of(file("bomb.pdf", bomb)))).isInstanceOf(BusinessException.class);
        assertThat((System.nanoTime() - t) / 1_000_000_000L).isLessThan(50);
        assertThat(stored).isEmpty();
        assertThat(files.save(List.of(file("a.pdf", pdf(1, 300, "", ""))))).hasSize(1);
    }

    /** 그림 안의 그림을 10번씩 9겹 부른다: 작은 파일이지만 다 그리면 10억 번 */
    private static byte[] nested() {
        StringBuilder b = new StringBuilder("%PDF-1.4\n");
        List<Integer> at = new ArrayList<>();
        obj(b, at, "<< /Type /Catalog /Pages 2 0 R >>");
        obj(b, at, "<< /Type /Pages /Count 1 /Kids [3 0 R] >>");
        obj(b, at, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] /Contents 4 0 R /Resources << /XObject << /X 5 0 R >> >> >>");
        obj(b, at, "<< /Length 5 >>\nstream\n/X Do\nendstream");
        String many = "/X Do ".repeat(10);
        for (int i = 0; i < 9; i++)
            obj(b, at, "<< /Type /XObject /Subtype /Form /BBox [0 0 300 300] /Length " + many.length() + " /Resources << /XObject << /X " + (6 + i) + " 0 R >> >> >>\nstream\n" + many + "\nendstream");
        String draw = "0 0 300 300 re f";
        obj(b, at, "<< /Type /XObject /Subtype /Form /BBox [0 0 300 300] /Length " + draw.length() + " >>\nstream\n" + draw + "\nendstream");
        int xref = b.length();
        b.append("xref\n0 ").append(at.size() + 1).append("\n0000000000 65535 f \n");
        for (int o : at) b.append(String.format("%010d 00000 n \n", o));
        b.append("trailer\n<< /Size ").append(at.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        return b.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    @DisplayName("격리: 바깥과 통신하지 못하고, 파일을 쓰지 못하고, 관리자 권한이 없다")
    void isolated() throws Exception {
        assertThat(box.execInContainer("python3", "-c", "import socket; socket.create_connection(('1.1.1.1', 443), 3)").getExitCode()).isNotZero();
        for (String dir : List.of("/tmp", "/srv", "/var/tmp"))
            assertThat(box.execInContainer("sh", "-c", "echo x > " + dir + "/x").getExitCode()).as(dir).isNotZero();
        assertThat(box.execInContainer("id", "-u").getStdout().strip()).isEqualTo("65534");
        assertThat(box.execInContainer("sh", "-c", "grep CapEff /proc/self/status").getStdout()).contains("0000000000000000");
    }

    @Test
    @DisplayName("답의 머리만 오고 본문이 멈추거나, 받기로 한 것보다 큰 답이 오면 정한 시간 안에 끝난다 (D23-48)")
    void stalled() throws Exception {
        for (String head : List.of("Content-Length: 1000\r\n\r\nabc", "Content-Length: 2000000000\r\n\r\n")) {
            try (var server = new java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())) {
                Thread.ofVirtual().start(() -> {
                    try {
                        var s = server.accept();
                        s.getOutputStream().write(("HTTP/1.1 200 OK\r\n" + head).getBytes(StandardCharsets.US_ASCII));
                        s.getOutputStream().flush();
                        Thread.sleep(20_000);
                    } catch (Exception ignored) {
                    }
                });
                PdfRenderer r = new PdfRenderer("http://127.0.0.1:" + server.getLocalPort(), java.time.Duration.ofSeconds(2));
                long t = System.nanoTime();
                assertThatThrownBy(() -> r.render(pdf(1, 300, "", ""))).isInstanceOfSatisfying(PdfRenderer.PdfException.class, e -> assertThat(e.reason).isEqualTo(PdfRenderer.Reason.BUSY));
                assertThat((System.nanoTime() - t) / 1_000_000).isLessThan(5_000);
            }
        }
    }

    @Test
    @DisplayName("변환 컨테이너를 켜지 않았으면 PDF를 받지 않는다. 켰는데 답이 없으면 고객의 파일 탓으로 돌리지 않고 다시 해 달라고 한다")
    void offOrDown() {
        when(policy.pdfEnabled()).thenReturn(false);   // 변환기가 있어도 스위치가 꺼져 있으면 받지 않는다
        assertThat(files.pdfAllowed()).isFalse();
        refused("TYPE", file("a.pdf", pdf(1, 300, "", "")));
        files = files("");
        assertThat(files.pdfAllowed()).isFalse();
        refused("TYPE", file("a.pdf", pdf(1, 300, "", "")));
        files = files("http://127.0.0.1:1");
        assertThatThrownBy(() -> files.save(List.of(file("a.pdf", pdf(1, 300, "", ""))))).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo("INQUIRY_PHOTO_BUSY"));
    }
}
