package com.shop.sourcing.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** 발주서, 수령증명서, 검사 통지서 PDF와 불량 사진. 공개 폴더가 아니라 /media로 열리지 않고 관리자 API로만 내려받는다. 저장이 되돌려지면 파일도 지운다 */
@Component
public class SourcingFiles {

    public record Stored(String path, byte[] sha256) {}

    static final int MAX = 10 * 1024 * 1024;

    private final MediaStorage storage;
    private final com.shop.common.upload.EvidenceDocumentSanitizer documents;
    private final com.shop.common.photo.PhotoSanitizer photos;

    public SourcingFiles(MediaStorage storage, com.shop.common.upload.EvidenceDocumentSanitizer documents,
                         com.shop.common.photo.PhotoSanitizer photos) {
        this.storage = storage;
        this.documents = documents;
        this.photos = photos;
    }

    public Stored putPdf(String folder, byte[] body) {
        if (body == null || body.length < 5 || body.length > MAX || !starts(body, 0x25, 0x50, 0x44, 0x46, 0x2D))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "10MB 이하의 PDF 파일만 올릴 수 있습니다.");
        return put(folder, documents.sanitize(body), "pdf");
    }

    /** 불량 사진: JPEG, PNG */
    public Stored putPhoto(String folder, byte[] body) {
        boolean jpg = body != null && starts(body, 0xFF, 0xD8, 0xFF), png = body != null && starts(body, 0x89, 0x50, 0x4E, 0x47);
        if (!jpg && !png || body.length > MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "10MB 이하의 JPEG나 PNG 사진만 올릴 수 있습니다.");
        try {
            return put(folder, photos.sanitize(body).jpeg(), "jpg");
        } catch (com.shop.common.photo.PhotoException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "사진을 안전하게 처리할 수 없습니다.");
        }
    }

    private Stored put(String folder, byte[] body, String ext) {
        String path = folder + "/" + UUID.randomUUID() + "." + ext;
        storage.put(path, body);
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) storage.delete(path);
                }
            });
        try {
            return new Stored(path, MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean starts(byte[] body, int... magic) {
        if (body.length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) if ((body[i] & 0xFF) != magic[i]) return false;
        return true;
    }

    public byte[] read(String path) {
        byte[] body = storage.read(path);
        if (body == null || body.length == 0 || body.length > MAX)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "증빙 파일을 안전하게 처리할 수 없습니다.");
        if (body != null && com.shop.common.pdf.PdfRenderer.isPdf(body)) return documents.sanitize(body);
        try {
            return photos.sanitize(body).jpeg();
        } catch (com.shop.common.photo.PhotoException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "증빙 파일을 안전하게 처리할 수 없습니다.");
        }
    }
}
