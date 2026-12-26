package com.shop.inquiry.service;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.photo.PhotoException;
import com.shop.common.photo.PhotoSanitizer;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.InquiryRows.Attachment;
import com.shop.product.media.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 문의에 붙이는 사진 (고객-임시 A). 상품평과 같은 검사를 거쳐 새로 만든 그림만 저장한다. 트랜잭션 밖에서 부른다.
 * 파일은 inquiries/ 아래에 두고 공개 주소로 열지 않는다. 본인과 담당자만 API로 본다.
 */
@Component
public class InquiryFiles {

    private static final Logger log = LoggerFactory.getLogger(InquiryFiles.class);

    private static final int NAME_MAX = 85;

    private final PhotoSanitizer sanitizer;
    private final PdfRenderer pdfs;
    private final MediaStorage storage;
    private final InquiryPolicy policy;

    public InquiryFiles(PhotoSanitizer sanitizer, PdfRenderer pdfs, MediaStorage storage, InquiryPolicy policy) {
        this.sanitizer = sanitizer;
        this.pdfs = pdfs;
        this.storage = storage;
        this.policy = policy;
    }

    boolean pdfAllowed() {
        return pdfs.enabled() && policy.pdfEnabled();
    }

    /** 정책값이 변환기의 한도보다 크더라도 변환기를 넘지 않는다 */
    int pageMax() {
        return Math.min(policy.pdfPageMax(), PdfRenderer.MAX_PAGES);
    }

    List<Attachment> save(List<MultipartFile> files) {
        if (files.size() > policy.photoMax()) throw new BusinessException(ErrorCode.INQUIRY_PHOTO_INVALID, "사진은 " + policy.photoMax() + "장까지입니다.", Map.of("reason", "TOO_MANY"));
        int max = Math.min(policy.photoMaxBytes(), PhotoSanitizer.MAX_BYTES);
        for (int i = 0; i < files.size(); i++) if (files.get(i).getSize() > max) throw invalid(PhotoException.Reason.TOO_LARGE, i);
        List<Attachment> saved = new ArrayList<>();
        try {
            boolean pdf = false;
            for (int i = 0; i < files.size(); i++) {
                if (!isPdf(files.get(i))) {
                    String given = files.get(i).getOriginalFilename();   // PDF의 쪽과 헷갈리지 않게
                    if (given != null && given.strip().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) throw invalid(PhotoException.Reason.TYPE, i);
                    saved.add(one(files.get(i), i, saved.size()));
                    continue;
                }
                if (!pdfAllowed()) throw invalid(PhotoException.Reason.TYPE, i);
                if (pdf) throw refused("PDF는 하나만 올릴 수 있습니다.", "PDF_TOO_MANY", i);
                pdf = true;
                pdf(files.get(i), i, saved);
            }
            return saved;
        } catch (RuntimeException e) {
            discard(saved);
            throw e;
        }
    }

    /** 이름과 브라우저가 말한 형식은 보지 않고 첫 바이트로 가린다 */
    private static boolean isPdf(MultipartFile f) {
        try (var in = f.getInputStream()) {
            return PdfRenderer.isPdf(in.readNBytes(5));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * 쪽마다 새로 그린 JPEG 한 장 = 1행. 원본은 저장하지 않는다 (CL-225 B). 모든 쪽이 바뀐 것을 확인한 뒤에만 받으므로 빠진 쪽이 있는 채로 원본이 없어지지 않는다.
     */
    private void pdf(MultipartFile f, int index, List<Attachment> saved) {
        try {
            List<byte[]> pages = pdfs.render(f.getBytes());
            if (pages.size() > pageMax()) throw new PdfRenderer.PdfException(PdfRenderer.Reason.TOO_MANY_PAGES);
            String name = name(f.getOriginalFilename());
            if (name == null) name = "PDF";
            for (int i = 0; i < pages.size(); i++) {
                String tail = " (" + (i + 1) + "/" + pages.size() + ")";
                int keep = Math.min(name.codePointCount(0, name.length()), NAME_MAX - tail.length());
                saved.add(store(pages.get(i), name.substring(0, name.offsetByCodePoints(0, keep)) + tail, saved.size()));
            }
        } catch (PdfRenderer.PdfException e) {
            switch (e.reason) {
                case BUSY -> throw busy();
                case ENCRYPTED -> throw refused("암호가 걸린 PDF는 올릴 수 없습니다. 암호를 풀거나 사진으로 올려 주세요.", "PDF_ENCRYPTED", index);
                case TOO_MANY_PAGES -> throw refused("PDF는 " + pageMax() + "쪽까지입니다.", "PDF_TOO_MANY_PAGES", index);
                default -> throw refused("열 수 없는 PDF입니다. 사진으로 올려 주세요.", "PDF_BROKEN", index);
            }
        } catch (PhotoException e) {
            throw e.reason == PhotoException.Reason.BUSY ? busy() : refused("열 수 없는 PDF입니다. 사진으로 올려 주세요.", "PDF_BROKEN", index);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Attachment one(MultipartFile f, int index, int sort) {
        try {
            return store(f.getBytes(), name(f.getOriginalFilename()), sort);
        } catch (PhotoException e) {
            throw invalid(e.reason, index);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Attachment store(byte[] raw, String original, int sort) throws PhotoException {
        byte[] jpeg = sanitizer.sanitize(raw).jpeg();
        String name = UUID.randomUUID().toString().replace("-", "");
        Attachment a = new Attachment();
        a.sortSn = sort;
        a.fileUrl = storage.put("inquiries/" + name.substring(0, 2) + "/" + name + ".jpg", jpeg).path();
        a.originalFileNm = original;
        a.fileSizeByteVal = jpeg.length;
        a.fileFormatCd = "JPG";   // 받은 형식과 상관없이 새로 만든 파일은 JPEG다
        return a;
    }

    /** 폴더 이름과 제어 문자를 뺀 이름. 화면에 보일 뿐 저장 경로에는 쓰지 않는다 */
    static String name(String raw) {
        if (raw == null) return null;
        String n = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1).replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        if (n.codePointCount(0, n.length()) > NAME_MAX) n = n.substring(0, n.offsetByCodePoints(0, NAME_MAX));
        return n.isEmpty() ? null : n;
    }

    void discard(List<Attachment> files) {
        for (Attachment a : files) {
            try {
                storage.delete(a.fileUrl);
            } catch (RuntimeException e) {
                log.warn("되돌린 문의 사진 파일을 지우지 못함: {}", a.fileUrl, e);
            }
        }
    }

    /** 없는 파일을 지워도 오류가 아니다 */
    void delete(Attachment a) {
        storage.delete(a.fileUrl);
    }

    public byte[] read(Attachment a) {
        return storage.read(a.fileUrl);
    }

    private static BusinessException busy() {
        return new BusinessException(ErrorCode.INQUIRY_PHOTO_BUSY, "파일을 처리하는 요청이 많습니다. 잠시 뒤 다시 올려 주세요.");
    }

    private static BusinessException refused(String message, String reason, int index) {
        return new BusinessException(ErrorCode.INQUIRY_PHOTO_INVALID, message, Map.of("reason", reason, "photoIndex", index));
    }

    private static BusinessException invalid(PhotoException.Reason reason, int index) {
        if (reason == PhotoException.Reason.BUSY) return busy();
        String why = switch (reason) {
            case TYPE -> "JPG와 PNG 사진만 올릴 수 있습니다.";
            case TOO_LARGE -> "사진 한 장의 크기가 한도를 넘습니다.";
            case TOO_MANY_PIXELS -> "사진이 너무 크거나 너무 길쭉합니다.";
            case BROKEN, BUSY -> "열 수 없는 사진입니다.";
        };
        return new BusinessException(ErrorCode.INQUIRY_PHOTO_INVALID, why, Map.of("reason", reason.name(), "photoIndex", index));
    }
}
