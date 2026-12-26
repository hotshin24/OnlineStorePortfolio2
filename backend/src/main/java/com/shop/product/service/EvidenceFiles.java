package com.shop.product.service;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 시험성적서 PDF. 공개 주소로 열리지 않는 폴더에 두고 API로만 내보낸다. 트랜잭션 밖에서 저장한다.
 * 저장할 때 보내는 경로는 이 상품(원단)의 폴더 안에서 서버가 만든 이름이어야 한다.
 */
@Component
public class EvidenceFiles {

    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final Pattern NAME = Pattern.compile("[0-9a-f-]{36}\\.pdf");

    private final MediaStorage storage;
    private final com.shop.common.upload.EvidenceDocumentSanitizer documents;

    public EvidenceFiles(MediaStorage storage, com.shop.common.upload.EvidenceDocumentSanitizer documents) {
        this.storage = storage;
        this.documents = documents;
    }

    static String fabric(long fabricId) { return "fabrics/" + fabricId + "/"; }
    static String finished(long styleId) { return "style-fabrics/" + styleId + "/"; }
    static String claim(long styleId) { return "claims/" + styleId + "/"; }

    String save(String folder, MultipartFile file) {
        if (file == null || file.isEmpty()) throw bad("파일을 골라 주세요.");
        if (file.getSize() > MAX_BYTES) throw bad("파일은 10MB까지입니다.");
        try {
            byte[] bytes;
            try (var in = file.getInputStream()) { bytes = in.readNBytes(MAX_BYTES + 1); }
            if (bytes.length > MAX_BYTES || !PdfRenderer.isPdf(bytes)) throw bad("10MB 이하의 PDF 파일만 올릴 수 있습니다.");
            bytes = documents.sanitize(bytes);
            return storage.put(folder + UUID.randomUUID() + ".pdf", bytes).path();
        } catch (IOException e) {
            throw bad("파일을 읽지 못했습니다. 다시 올려 주세요.");
        }
    }

    /** 다른 상품의 파일이나 아무 경로나 적지 못하게 한다 */
    static String require(String folder, String path) {
        if (path == null || !path.startsWith(folder) || !NAME.matcher(path.substring(folder.length())).matches()) throw bad("올린 파일을 골라 주세요.");
        return path;
    }

    byte[] read(String path) {
        try {
            return documents.sanitize(storage.read(path));
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "파일을 찾을 수 없습니다.");
        }
    }

    /** 저장된 바이트의 지문. 화면에 내보내기 위한 재처리 결과와 구분한다. */
    byte[] fingerprint(String path) {
        try {
            byte[] stored = storage.read(path);
            documents.sanitize(stored);
            return java.security.MessageDigest.getInstance("SHA-256").digest(stored);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "파일을 찾을 수 없습니다.");
        }
    }

    private static BusinessException bad(String message) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, message);
    }
}
