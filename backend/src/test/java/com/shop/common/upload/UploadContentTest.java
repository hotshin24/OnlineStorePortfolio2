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
    @Test void imageFormats() throws Exception {
        for (String format : java.util.List.of("jpeg", "gif")) {
            var out = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB), format, out);
            var image = new UploadContent().image(out.toByteArray(), "image/" + format);
            assertThat(image.width()).isEqualTo(4);
            assertThat(ImageIO.read(new java.io.ByteArrayInputStream(image.bytes())).getHeight()).isEqualTo(3);
        }
    }
    @Test void imageDimensions() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(12001, 1, BufferedImage.TYPE_INT_RGB), "png", out);
        assertThatThrownBy(() -> new UploadContent().image(out.toByteArray(), "image/png"))
                .isInstanceOf(BusinessException.class);
    }
    @Test void imageStoredContent() throws Exception {
        byte[] original = image();
        byte[] source = java.util.Arrays.copyOf(original, original.length + 16);
        var clean = new UploadContent().image(source, "image/png");
        assertThat(clean.bytes()).isNotEqualTo(source);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(clean.bytes())).getHeight()).isEqualTo(2);
    }
    @Test void videoContainerPolicy() {
        var content = new UploadContent();
        assertThatThrownBy(() -> content.video(new byte[16], "video/mp4")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> content.video(new byte[16], "video/webm")).isInstanceOf(BusinessException.class);
    }
    @Test void videoProcessingAvailability() throws Exception {
        acceptedVideo("sample.mp4", "video/mp4");
        acceptedVideo("sample.mov", "video/quicktime");
        acceptedVideo("sample.webm", "video/webm");
    }
    @Test void mp4VideoAccepted() throws Exception {
        acceptedVideo("sample.mp4", "video/mp4");
    }
    @Test void movVideoAccepted() throws Exception {
        acceptedVideo("sample.mov", "video/quicktime");
    }
    @Test void webmVideoAccepted() throws Exception {
        acceptedVideo("sample.webm", "video/webm");
    }
    private static void acceptedVideo(String name, String mime) throws Exception {
        try (var input = UploadContentTest.class.getResourceAsStream("/upload-video/" + name)) {
            assertThat(input).isNotNull();
            byte[] bytes = input.readAllBytes();
            assertThatCode(() -> new UploadContent().video(bytes, mime)).doesNotThrowAnyException();
        }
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
