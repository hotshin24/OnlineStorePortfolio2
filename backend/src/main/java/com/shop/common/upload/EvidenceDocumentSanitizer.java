package com.shop.common.upload;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.photo.PhotoSanitizer;
import com.shop.common.photo.PhotoException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;

/** 격리된 렌더러의 쪽 그림을 다시 검사한 뒤 그림만 있는 증빙 문서로 저장한다. */
@Component
public class EvidenceDocumentSanitizer {
    private static final Semaphore TURNS = new Semaphore(1);
    private final PdfRenderer renderer;
    private final PhotoSanitizer photos;

    public EvidenceDocumentSanitizer(PdfRenderer renderer, PhotoSanitizer photos) {
        this.renderer = renderer;
        this.photos = photos;
    }

    public byte[] sanitize(byte[] body) {
        if (body == null || body.length > PdfRenderer.MAX_BYTES || !PdfRenderer.isPdf(body) || !renderer.enabled()) throw invalid();
        if (!TURNS.tryAcquire()) throw invalid();
        try {
            List<byte[]> rendered = renderer.render(body);
            if (rendered.isEmpty() || rendered.size() > PdfRenderer.MAX_PAGES) throw invalid();
            List<PhotoSanitizer.Photo> pages = new ArrayList<>();
            long size = 0;
            for (byte[] page : rendered) {
                var clean = photos.sanitize(page);
                size += clean.jpeg().length;
                if (size > PdfRenderer.MAX_BYTES - 65536) throw invalid();
                pages.add(clean);
            }
            byte[] pdf = document(pages);
            if (pdf.length > PdfRenderer.MAX_BYTES) throw invalid();
            return pdf;
        } catch (PdfRenderer.PdfException | PhotoException e) {
            throw invalid();
        } finally {
            TURNS.release();
        }
    }

    private static byte[] document(List<PhotoSanitizer.Photo> pages) {
        var out = new ByteArrayOutputStream();
        var offsets = new ArrayList<Integer>();
        text(out, "%PDF-1.4\n");
        object(out, offsets, 1, "<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) kids.append(3 + i * 3).append(" 0 R ");
        object(out, offsets, 2, "<< /Type /Pages /Count " + pages.size() + " /Kids [" + kids + "] >>");
        for (int i = 0; i < pages.size(); i++) {
            var p = pages.get(i);
            int id = 3 + i * 3;
            double scale = Math.min(1, 842.0 / Math.max(p.width(), p.height()));
            int width = Math.max(1, (int) Math.round(p.width() * scale));
            int height = Math.max(1, (int) Math.round(p.height() * scale));
            object(out, offsets, id, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + width + " " + height
                    + "] /Resources << /XObject << /Im " + (id + 1) + " 0 R >> >> /Contents " + (id + 2) + " 0 R >>");
            stream(out, offsets, id + 1, "/Type /XObject /Subtype /Image /Width " + p.width() + " /Height " + p.height()
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode", p.jpeg());
            stream(out, offsets, id + 2, "", ("q " + width + " 0 0 " + height + " 0 0 cm /Im Do Q\n").getBytes(StandardCharsets.US_ASCII));
        }
        int xref = out.size();
        text(out, "xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
        for (int offset : offsets) text(out, String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        text(out, "trailer\n<< /Size " + (offsets.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        return out.toByteArray();
    }
    private static void object(ByteArrayOutputStream out, List<Integer> offsets, int id, String value) {
        offsets.add(out.size());
        text(out, id + " 0 obj\n" + value + "\nendobj\n");
    }
    private static void stream(ByteArrayOutputStream out, List<Integer> offsets, int id, String dictionary, byte[] data) {
        offsets.add(out.size());
        text(out, id + " 0 obj\n<< " + dictionary + " /Length " + data.length + " >>\nstream\n");
        out.writeBytes(data);
        text(out, "\nendstream\nendobj\n");
    }
    private static void text(ByteArrayOutputStream out, String value) { out.writeBytes(value.getBytes(StandardCharsets.US_ASCII)); }
    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST, "증빙 문서를 안전하게 처리할 수 없습니다. 파일과 처리 서비스 상태를 확인해 주세요.");
    }
}
