package com.shop;

import com.shop.common.pdf.PdfRenderer;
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
    @Bean @Primary
    PdfRenderer evidencePdfRenderer() {
        // 문서를 쓰는 시험에서만 컨테이너를 준비하며 같은 시험 JVM에서는 재사용한다.
        return new PdfRenderer("") {
            @Override public boolean enabled() { return true; }
            @Override public List<byte[]> render(byte[] body) throws PdfException {
                return RendererHolder.CLIENT.render(body);
            }
        };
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
                    .withFileFromPath(".", context)).withNetwork(NETWORK)
                    .withCreateContainerCmdModifier(c -> c.getHostConfig().withReadonlyRootfs(true)
                            .withCapDrop(com.github.dockerjava.api.model.Capability.ALL)
                            .withSecurityOpts(List.of("no-new-privileges:true"))
                            .withMemory(900L << 20).withMemorySwap(900L << 20).withPidsLimit(40L))
                    .waitingFor(Wait.forLogMessage("ready\\n", 1));
            box.start();
            return box;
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
