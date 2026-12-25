package com.shop.common.pdf;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * PDF를 쪽 그림으로 바꾸는 격리 컨테이너를 부른다 (CL-225 B, infra/pdf-render). 이 서버는 PDF를 열지 않는다.
 * 돌아온 그림도 믿지 않는다. 부르는 쪽이 사진과 같은 검사로 다시 그려야 한다. 주소를 주지 않으면 PDF를 받지 않는다.
 */
@Component
public class PdfRenderer {

    /** 구현 상수. 컨테이너의 값과 같다 */
    public static final int MAX_BYTES = 10 * 1024 * 1024, MAX_PAGES = 20;
    private static final int MAX_PAGE_BYTES = 10 * 1024 * 1024, MAX_RESPONSE = 100 * 1024 * 1024;

    public enum Reason { ENCRYPTED, TOO_MANY_PAGES, TOO_COMPLEX, BROKEN, BUSY }

    public static class PdfException extends Exception {
        public final Reason reason;

        public PdfException(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    private final URI uri;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();

    private final Duration limit;

    @Autowired
    public PdfRenderer(@Value("${shop.inquiry.pdf-renderer-url:}") String url) {
        this(url, Duration.ofSeconds(55));
    }

    /** @param limit 보내기 시작한 때부터 답의 본문을 다 받을 때까지 */
    public PdfRenderer(String url, Duration limit) {
        this.limit = limit;
        this.uri = url.isBlank() ? null : URI.create(url.strip()).resolve("/render");
    }

    public boolean enabled() {
        return uri != null;
    }

    public static boolean isPdf(byte[] head) {
        return head.length >= 5 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F' && head[4] == '-';
    }

    /** 쪽 순서대로 JPEG. 한 쪽이라도 바꾸지 못하면 전체를 거절한다: 빠진 쪽을 모르고 상담하지 않게 */
    public List<byte[]> render(byte[] pdf) throws PdfException {
        // HttpRequest.timeout은 답의 머리가 올 때까지만 잰다. 본문까지 한 번에 재려고 받는 일 전체를 기다리고, 넘으면 끊는다 (D23-48)
        CompletableFuture<HttpResponse<byte[]>> call = http.sendAsync(HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.ofByteArray(pdf)).build(),
                HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), MAX_RESPONSE));
        try {
            HttpResponse<byte[]> r = call.get(limit.toMillis(), TimeUnit.MILLISECONDS);
            byte[] body = r.body();
            if (r.statusCode() == 200) return pages(body);
            if (r.statusCode() == 503) throw new PdfException(Reason.BUSY);
            if (r.statusCode() != 422) throw new PdfException(Reason.BROKEN);
            throw new PdfException(switch (new String(body, 0, Math.min(body.length, 32), java.nio.charset.StandardCharsets.US_ASCII)) {
                case "ENCRYPTED" -> Reason.ENCRYPTED;
                case "TOO_MANY_PAGES" -> Reason.TOO_MANY_PAGES;
                case "TOO_COMPLEX" -> Reason.TOO_COMPLEX;
                default -> Reason.BROKEN;
            });
        } catch (ExecutionException | TimeoutException | IOException e) {   // 컨테이너가 꺼졌거나 답이 없다: 고객의 파일 탓으로 돌리지 않는다
            call.cancel(true);
            throw new PdfException(Reason.BUSY);
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new PdfException(Reason.BUSY);
        }
    }

    private static List<byte[]> pages(byte[] body) throws PdfException, IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        List<byte[]> pages = new ArrayList<>();
        try {
            int n = in.readInt();
            if (n < 1 || n > MAX_PAGES) throw new PdfException(Reason.BROKEN);
            for (int i = 0; i < n; i++) {
                int size = in.readInt();
                if (size < 1 || size > MAX_PAGE_BYTES || size > in.available()) throw new PdfException(Reason.BROKEN);
                pages.add(in.readNBytes(size));
            }
        } catch (java.io.EOFException e) {
            throw new PdfException(Reason.BROKEN);
        }
        if (in.available() > 0) throw new PdfException(Reason.BROKEN);
        return pages;
    }
}
