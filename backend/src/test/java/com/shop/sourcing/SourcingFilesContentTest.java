package com.shop.sourcing;

import com.shop.common.web.BusinessException;
import com.shop.product.media.MediaStorage;
import com.shop.sourcing.service.SourcingFiles;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import static org.assertj.core.api.Assertions.*;


class SourcingFilesContentTest {
    static class CaptureStorage implements MediaStorage {
        String path;
        byte[] body;
        public Stored put(String path, byte[] bytes) { this.path = path; this.body = bytes; return new Stored(path, null); }
        public void delete(String path) { throw new AssertionError("예상하지 않은 삭제"); }
    }

    @Test void storedDocumentReadPolicy() {
        var storage = org.mockito.Mockito.mock(MediaStorage.class);
        var documents = org.mockito.Mockito.mock(com.shop.common.upload.EvidenceDocumentSanitizer.class);
        byte[] source = {37, 80, 68, 70, 45, 1}, clean = {37, 80, 68, 70, 45, 2};
        org.mockito.Mockito.when(storage.read("sourcing/test/file.pdf")).thenReturn(source);
        org.mockito.Mockito.when(documents.sanitize(source)).thenReturn(clean);
        var files = new SourcingFiles(storage, documents, new com.shop.common.photo.PhotoSanitizer());
        assertThat(files.read("sourcing/test/file.pdf")).isEqualTo(clean);
        org.mockito.Mockito.verify(storage, org.mockito.Mockito.never()).put(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test void photoContentPolicy() {
        CaptureStorage storage = new CaptureStorage();
        SourcingFiles files = new SourcingFiles(storage, null,
                new com.shop.common.photo.PhotoSanitizer());
        assertThatThrownBy(() -> files.putPhoto("sourcing/test", new byte[]{(byte)255, (byte)216, (byte)255, 0}))
                .isInstanceOf(BusinessException.class);
        assertThat(storage.body).isNull();
    }

    @Test void photoStoredContent() throws Exception {
        CaptureStorage storage = new CaptureStorage();
        SourcingFiles files = new SourcingFiles(storage, null,
                new com.shop.common.photo.PhotoSanitizer());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", out);
        byte[] source = Arrays.copyOf(out.toByteArray(), out.size() + 16);
        var stored = files.putPhoto("sourcing/test", source);
        assertThat(storage.path).isEqualTo(stored.path());
        assertThat(storage.body).isNotEqualTo(source);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(storage.body)).getWidth()).isEqualTo(4);
        assertThat(stored.sha256()).isEqualTo(java.security.MessageDigest.getInstance("SHA-256").digest(storage.body));
    }
}
