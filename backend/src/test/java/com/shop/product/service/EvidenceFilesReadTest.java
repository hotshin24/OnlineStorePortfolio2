package com.shop.product.service;

import com.shop.common.upload.EvidenceDocumentSanitizer;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvidenceFilesReadTest {
    @Test void storedDocumentReadPolicy() {
        var storage = mock(MediaStorage.class);
        var documents = mock(EvidenceDocumentSanitizer.class);
        byte[] source = {37, 80, 68, 70, 45, 1}, clean = {37, 80, 68, 70, 45, 2};
        when(storage.read("claims/1/file.pdf")).thenReturn(source);
        when(documents.sanitize(source)).thenReturn(clean);
        assertThat(new EvidenceFiles(storage, documents).read("claims/1/file.pdf")).isEqualTo(clean);
        verify(storage, never()).put(anyString(), any());
    }

    @Test void documentReadAvailability() {
        var storage = mock(MediaStorage.class);
        var documents = mock(EvidenceDocumentSanitizer.class);
        byte[] source = {37, 80, 68, 70, 45};
        when(storage.read("claims/1/file.pdf")).thenReturn(source);
        when(documents.sanitize(source)).thenThrow(new BusinessException(ErrorCode.INVALID_REQUEST, "처리 불가"));
        assertThatThrownBy(() -> new EvidenceFiles(storage, documents).read("claims/1/file.pdf"))
                .isInstanceOf(BusinessException.class);
        verify(storage, never()).put(anyString(), any());
    }
}
