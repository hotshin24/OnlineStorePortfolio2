package com.shop.product.api;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** 시험성적서 PDF: 브라우저가 화면 안에서 열지 않고 내려받게 한다 */
public final class PdfDownload {

    private PdfDownload() {}

    public static ResponseEntity<byte[]> of(byte[] body, String name) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header("Content-Disposition", "attachment; filename=\"" + name + "\"").header("X-Content-Type-Options", "nosniff").body(body);
    }
}
