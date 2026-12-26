package com.shop;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.upload.EvidenceDocumentSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.DockerClientFactory;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 증빙 업무 시험도 실제 격리 렌더러와 사진 재검사를 거친다. 로컬 실행은 하지 않는다. */
@TestConfiguration(proxyBeanMethods = false)
public class EvidencePdfTestConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(EvidencePdfTestConfiguration.class);
    private static final AtomicLong CALLS = new AtomicLong();
    // 진단이 지연 초기화나 컨테이너 재시작을 일으키지 않도록 별도로 보관한다.
    private static volatile GenericContainer<?> observedBox;

    /** C34-053: 상태만 관찰한다. TURNS를 얻거나 되돌리지 않으며 제품 기대값은 바꾸지 않는다. */
    private static int permits() {
        try {
            var field = EvidenceDocumentSanitizer.class.getDeclaredField("TURNS");
            field.setAccessible(true);
            return ((Semaphore) field.get(null)).availablePermits();
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("PDF_DIAG permits_unavailable type={}", e.getClass().getSimpleName());
            return -1;
        }
    }

    /** 업로드 실패 뒤에만 호출. 파일 본문·로그인·환경 변수·컨테이너 전체 설정은 출력하지 않는다. */
    public static void diagnoseFailure(EvidenceDocumentSanitizer sanitizer) {
        try {
            var field = EvidenceDocumentSanitizer.class.getDeclaredField("renderer");
            field.setAccessible(true);
            var renderer = (PdfRenderer) field.get(sanitizer);
            LOG.warn("PDF_DIAG actual_sanitizer={} actual_renderer={} enabled={}",
                    sanitizer.getClass().getName(), renderer.getClass().getName(), renderer.enabled());
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("PDF_DIAG actual_renderer_unavailable type={}", e.getClass().getSimpleName());
        }
        LOG.warn("PDF_DIAG upload_failed permits_snapshot={} render_calls={}", permits(), CALLS.get());
        var box = observedBox;
        if (box == null) {
            LOG.warn("PDF_DIAG container_not_created_or_start_failed");
        } else {
            try {
                var info = DockerClientFactory.instance().client().inspectContainerCmd(box.getContainerId()).exec();
                var state = info.getState();
                LOG.warn("PDF_DIAG container running={} status={} oom={} exit={} readonly={}",
                        state.getRunning(), state.getStatus(), state.getOOMKilled(), state.getExitCodeLong(),
                        info.getHostConfig().getReadonlyRootfs());
            } catch (RuntimeException e) {
                LOG.warn("PDF_DIAG container_inspect_failed type={}", e.getClass().getSimpleName());
            }
        }
        Path probe = null;
        try {
            probe = Files.createTempFile("evidence-pdf-diagnostic-", ".tmp");
            Files.write(probe, new byte[] {1});
            LOG.warn("PDF_DIAG java_tmp_create_write=ok usable_bytes={}", Files.getFileStore(probe).getUsableSpace());
        } catch (java.io.IOException | RuntimeException e) {
            LOG.warn("PDF_DIAG java_tmp_create_write=failed type={}", e.getClass().getSimpleName());
        } finally {
            if (probe != null) try { Files.deleteIfExists(probe); }
            catch (java.io.IOException | RuntimeException e) {
                LOG.warn("PDF_DIAG java_tmp_cleanup_failed type={}", e.getClass().getSimpleName());
            }
        }
    }
    @Bean @Primary
    PdfRenderer evidencePdfRenderer() {
        // 문서를 쓰는 시험에서만 컨테이너를 준비하며 같은 시험 JVM에서는 재사용한다.
        return new PdfRenderer("") {
            @Override public boolean enabled() {
                LOG.warn("PDF_DIAG enabled=true thread={} permits_snapshot={}",
                        Thread.currentThread().getName(), permits());
                return true;
            }
            @Override public List<byte[]> render(byte[] body) throws PdfException {
                long call = CALLS.incrementAndGet();
                long start = System.nanoTime();
                String result = "initialization_or_runtime_failure";
                LOG.warn("PDF_DIAG render_enter call={} thread={} bytes={} sha256={}", call,
                        Thread.currentThread().getName(), body.length, fingerprint(body));
                try {
                    var pages = RendererHolder.CLIENT.render(body);
                    result = "ok_pages_" + pages.size();
                    return pages;
                } catch (PdfException e) {
                    result = e.reason.name();
                    throw e;
                } finally {
                    LOG.warn("PDF_DIAG render_exit call={} elapsed_ms={} result={} client_limit_ms=55000",
                            call, (System.nanoTime() - start) / 1_000_000, result);
                }
            }
        };
    }

    public static String fingerprint(byte[] body) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(body));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** C34-053: 시험 이미지에만 관측기를 넣고 원래 처리·한도·응답을 그대로 호출한다. */
    private static String diagnosticServer(Path context) {
        try {
            String source = Files.readString(context.resolve("server.py"));
            String main = "if __name__ == \"__main__\":";
            if (!source.contains(main)) throw new IllegalStateException("renderer entry point changed");
            String observer = """
                    _original_run = run
                    def run(args, pdf, until, fds=()):
                        started = time.monotonic()
                        outcome = "exception"
                        try:
                            result = _original_run(args, pdf, until, fds)
                            outcome = "exit_%d" % result.returncode
                            return result
                        except Refused as error:
                            outcome = str(error)
                            raise
                        except OSError as error:
                            outcome = "os_error_%s" % error.errno
                            raise
                        finally:
                            print("PDF_DIAG tool=%s elapsed_ms=%d result=%s" %
                                  (args[0], (time.monotonic() - started) * 1000, outcome), flush=True)
                    _original_reply = Handler.reply
                    def _diagnostic_reply(self, status, body):
                        reason = body.decode("ascii") if body in (b"BROKEN", b"BUSY", b"ENCRYPTED", b"TOO_MANY_PAGES", b"TOO_COMPLEX") else "-"
                        print("PDF_DIAG reply_status=%d reason=%s" % (status, reason), flush=True)
                        return _original_reply(self, status, body)
                    Handler.reply = _diagnostic_reply

                    """;
            return source.replace(main, observer + main);
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }

    private static final class RendererHolder {
        static final Network NETWORK = Network.builder().createNetworkCmdModifier(c -> c.withInternal(true)).build();
        static final GenericContainer<?> BOX = start();
        static final PdfRenderer CLIENT = new PdfRenderer("http://" + BOX.getContainerInfo().getNetworkSettings()
                .getNetworks().values().iterator().next().getIpAddress() + ":8080");

        static GenericContainer<?> start() {
            Path context = Path.of("infra/pdf-render");
            if (!Files.isRegularFile(context.resolve("Dockerfile"))) context = Path.of("../infra/pdf-render");
            var box = new GenericContainer<>(new ImageFromDockerfile("shop-evidence-pdf-test", false)
                    .withFileFromPath("Dockerfile", context.resolve("Dockerfile"))
                    .withFileFromString("server.py", diagnosticServer(context)))
                    .withLogConsumer(frame -> LOG.warn("PDF_CONTAINER {}", frame.getUtf8String().strip()))
                    .withNetwork(NETWORK)
                    .withCreateContainerCmdModifier(c -> c.getHostConfig().withReadonlyRootfs(true)
                            .withCapDrop(com.github.dockerjava.api.model.Capability.ALL)
                            .withSecurityOpts(List.of("no-new-privileges:true"))
                            .withMemory(900L << 20).withMemorySwap(900L << 20).withPidsLimit(40L))
                    .waitingFor(Wait.forLogMessage("ready\\n", 1));
            observedBox = box;
            long start = System.nanoTime();
            try {
                box.start();
                LOG.warn("PDF_DIAG container_started elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
                return box;
            } catch (RuntimeException | Error e) {
                LOG.warn("PDF_DIAG container_start_failed elapsed_ms={} type={}",
                        (System.nanoTime() - start) / 1_000_000, e.getClass().getSimpleName());
                throw e;
            }
        }
    }

    /** 한 쪽짜리 정상 PDF. 머리글만 있는 가짜 문서 대신 쪽·내용·교차 참조를 모두 넣는다. */
    public static byte[] document() {
        var b = new StringBuilder("%PDF-1.4\n");
        var offsets = new ArrayList<Integer>();
        List<String> objects = List.of("<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] /Contents 4 0 R >>",
                "<< /Length 24 >>\nstream\n0 0 0 rg 0 0 36 36 re f\n\nendstream");
        for (String object : objects) {
            offsets.add(b.length());
            b.append(offsets.size()).append(" 0 obj\n").append(object).append("\nendobj\n");
        }
        int xref = b.length();
        b.append("xref\n0 5\n0000000000 65535 f \n");
        for (int offset : offsets) b.append(String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        b.append("trailer\n<< /Size 5 /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        return b.toString().getBytes(StandardCharsets.US_ASCII);
    }
}
