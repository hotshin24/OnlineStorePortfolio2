package com.shop.common.upload;

import com.shop.common.web.BusinessException;
import com.shop.common.pdf.PdfRenderer;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UploadContentTest {
    static byte[] image() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
    @Test void imagePolicy() throws Exception {
        var content = new UploadContent();
        var clean = content.image(image(), "image/png");
        assertThat(clean.width()).isEqualTo(3);
        assertThat(clean.height()).isEqualTo(2);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(clean.bytes()))).isNotNull();
        assertThatThrownBy(() -> content.image(image(), "image/jpeg")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> content.image(new byte[12], "image/png")).isInstanceOf(BusinessException.class);
    }
    @Test void documentAvailability() throws Exception {
        var renderer = mock(PdfRenderer.class);
        var documents = new EvidenceDocumentSanitizer(renderer, new com.shop.common.photo.PhotoSanitizer());
        assertThatThrownBy(() -> documents.sanitize(new byte[]{37,80,68,70,45})).isInstanceOf(BusinessException.class);
        verify(renderer, never()).render(any());
    }
    @Test void documentPages() throws Exception {
        var renderer = mock(PdfRenderer.class);
        when(renderer.enabled()).thenReturn(true);
        when(renderer.render(any())).thenReturn(java.util.List.of(image()));
        var documents = new EvidenceDocumentSanitizer(renderer, new com.shop.common.photo.PhotoSanitizer());
        byte[] pdf = documents.sanitize(new byte[]{37,80,68,70,45});
        assertThat(new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1)).startsWith("%PDF-").contains("/Subtype /Image").endsWith("%%EOF\n");
    }
}
