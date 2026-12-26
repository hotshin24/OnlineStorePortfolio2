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
import static org.mockito.Mockito.*;

class SourcingFilesContentTest {
    @Test void photoContentPolicy() {
        MediaStorage storage = mock(MediaStorage.class);
        SourcingFiles files = new SourcingFiles(storage);
        assertThatThrownBy(() -> files.putPhoto("sourcing/test", new byte[]{(byte)255, (byte)216, (byte)255, 0}))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(storage);
    }

    @Test void photoStoredContent() throws Exception {
        MediaStorage storage = mock(MediaStorage.class);
        SourcingFiles files = new SourcingFiles(storage);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", out);
        byte[] source = Arrays.copyOf(out.toByteArray(), out.size() + 16);
        var stored = files.putPhoto("sourcing/test", source);
        var bytes = org.mockito.ArgumentCaptor.forClass(byte[].class);
        verify(storage).put(eq(stored.path()), bytes.capture());
        assertThat(bytes.getValue()).isNotEqualTo(source);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(bytes.getValue())).getWidth()).isEqualTo(4);
        assertThat(stored.sha256()).isEqualTo(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.getValue()));
    }
}
