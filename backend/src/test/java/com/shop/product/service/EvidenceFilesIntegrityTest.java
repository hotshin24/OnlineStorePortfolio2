package com.shop.product.service;

import com.shop.common.upload.EvidenceDocumentSanitizer;
import com.shop.product.media.MediaStorage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 화면용 재처리 결과가 같아도 저장 파일의 지문은 저장 바이트로 구분한다. */
class EvidenceFilesIntegrityTest {
    @Test
    void fingerprintUsesStoredBytes() throws Exception {
        var storage = mock(MediaStorage.class);
        var documents = mock(EvidenceDocumentSanitizer.class);
        byte[] first = "%PDF-1.4 first".getBytes(StandardCharsets.US_ASCII);
        byte[] second = "%PDF-1.4 second".getBytes(StandardCharsets.US_ASCII);
        when(storage.read("report")).thenReturn(first, second);
        when(documents.sanitize(any())).thenReturn(new byte[] {1});
        var files = new EvidenceFiles(storage, documents);
        byte[] before = files.fingerprint("report"), after = files.fingerprint("report");
        assertThat(before).isEqualTo(MessageDigest.getInstance("SHA-256").digest(first));
        assertThat(after).isEqualTo(MessageDigest.getInstance("SHA-256").digest(second)).isNotEqualTo(before);
        verify(documents).sanitize(first);
        verify(documents).sanitize(second);
    }
}
