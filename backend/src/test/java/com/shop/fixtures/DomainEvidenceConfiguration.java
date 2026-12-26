package com.shop.fixtures;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.photo.PhotoSanitizer;
import com.shop.common.upload.EvidenceDocumentSanitizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/** 근거: C34-041 — 업무 경합에서는 외부 처리기만 고정하고 실제 문서·사진 정제와 저장 지문 검사는 유지한다. */
@TestConfiguration(proxyBeanMethods = false)
public class DomainEvidenceConfiguration {
    private static final Object PROCESSOR = new Object();
    private static final byte[] PAGE = page();
    private static final byte[] INPUT = com.shop.EvidencePdfTestConfiguration.document();
    private static final byte[] DOCUMENT = sanitizer(new PhotoSanitizer()).sanitize(INPUT);
    static {
        // 입력 자체를 정제된 고정점으로 만들어 기존 업로드 → 재조회 바이트 동일성 기대를 유지한다.
        if (!Arrays.equals(DOCUMENT, sanitizer(new PhotoSanitizer()).sanitize(DOCUMENT)))
            throw new IllegalStateException("문서 시험 자료가 정제 고정점이 아님");
    }

    @Bean @Primary
    EvidenceDocumentSanitizer domainDocuments(PhotoSanitizer photos) { return sanitizer(photos); }

    private static EvidenceDocumentSanitizer sanitizer(PhotoSanitizer photos) {
        var renderer = new PdfRenderer("") {
            @Override public boolean enabled() { return true; }
            @Override public List<byte[]> render(byte[] body) throws PdfException {
                // 알 수 없는 문서·깨진 문서를 성공으로 바꾸지 않는다.
                if (!Arrays.equals(body, INPUT) && !Arrays.equals(body, DOCUMENT))
                    throw new PdfException(PdfRenderer.Reason.BROKEN);
                return List.of(PAGE.clone());
            }
        };
        return new EvidenceDocumentSanitizer(renderer, photos) {
            @Override public byte[] sanitize(byte[] body) {
                // 업무 DB 경합과 처리기 자리 경합을 분리한다. BUSY 자체는 문서 처리기 시험의 대상이다.
                synchronized (PROCESSOR) { return super.sanitize(body); }
            }
        };
    }
    public static byte[] document() { return DOCUMENT.clone(); }
    // 근거: PhotoSanitizer 계약(PM-412 A·PM-418 A) — 저장 후 비교할 자료도 메타데이터 없는 정제 JPEG다.
    public static byte[] photo() {
        try {
            var photos = new PhotoSanitizer();
            byte[] clean = photos.sanitize(PAGE).jpeg();
            if (!Arrays.equals(clean, photos.sanitize(clean).jpeg()))
                throw new IllegalStateException("사진 시험 자료가 정제 고정점이 아님");
            return clean;
        }
        catch (com.shop.common.photo.PhotoException e) { throw new IllegalStateException(e); }
    }
    private static byte[] page() {
        try {
            var out = new ByteArrayOutputStream();
            if (!ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "jpeg", out))
                throw new IllegalStateException("JPEG writer 없음");
            return out.toByteArray();
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }
}
