package com.shop.inquiry.service;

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

    private final PhotoSanitizer sanitizer;
    private final MediaStorage storage;
    private final InquiryPolicy policy;

    public InquiryFiles(PhotoSanitizer sanitizer, MediaStorage storage, InquiryPolicy policy) {
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.policy = policy;
    }

    List<Attachment> save(List<MultipartFile> files) {
        if (files.size() > policy.photoMax()) throw new BusinessException(ErrorCode.INQUIRY_PHOTO_INVALID, "사진은 " + policy.photoMax() + "장까지입니다.", Map.of("reason", "TOO_MANY"));
        int max = Math.min(policy.photoMaxBytes(), PhotoSanitizer.MAX_BYTES);
        for (int i = 0; i < files.size(); i++) if (files.get(i).getSize() > max) throw invalid(PhotoException.Reason.TOO_LARGE, i);
        List<Attachment> saved = new ArrayList<>();
        try {
            for (int i = 0; i < files.size(); i++) saved.add(one(files.get(i), i));
            return saved;
        } catch (RuntimeException e) {
            discard(saved);
            throw e;
        }
    }

    private Attachment one(MultipartFile f, int index) {
        try {
            byte[] jpeg = sanitizer.sanitize(f.getBytes()).jpeg();
            String name = UUID.randomUUID().toString().replace("-", "");
            Attachment a = new Attachment();
            a.sortSn = index;
            a.fileUrl = storage.put("inquiries/" + name.substring(0, 2) + "/" + name + ".jpg", jpeg).path();
            a.originalFileNm = name(f.getOriginalFilename());
            a.fileSizeByteVal = jpeg.length;
            a.fileFormatCd = "JPG";   // 받은 형식과 상관없이 새로 만든 파일은 JPEG다
            return a;
        } catch (PhotoException e) {
            throw invalid(e.reason, index);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 폴더 이름과 제어 문자를 뺀 이름. 화면에 보일 뿐 저장 경로에는 쓰지 않는다 */
    static String name(String raw) {
        if (raw == null) return null;
        String n = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1).replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        if (n.codePointCount(0, n.length()) > 85) n = n.substring(0, n.offsetByCodePoints(0, 85));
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

    private static BusinessException invalid(PhotoException.Reason reason, int index) {
        if (reason == PhotoException.Reason.BUSY) return new BusinessException(ErrorCode.INQUIRY_PHOTO_BUSY, "사진을 처리하는 요청이 많습니다. 잠시 뒤 다시 올려 주세요.");
        String why = switch (reason) {
            case TYPE -> "JPG와 PNG 사진만 올릴 수 있습니다.";
            case TOO_LARGE -> "사진 한 장의 크기가 한도를 넘습니다.";
            case TOO_MANY_PIXELS -> "사진이 너무 크거나 너무 길쭉합니다.";
            case BROKEN, BUSY -> "열 수 없는 사진입니다.";
        };
        return new BusinessException(ErrorCode.INQUIRY_PHOTO_INVALID, why, Map.of("reason", reason.name(), "photoIndex", index));
    }
}
