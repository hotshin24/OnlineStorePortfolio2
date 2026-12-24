package com.shop.ai.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiImageTest {

    private static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    private static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    @Test
    @DisplayName("줄여서 다시 그린다: 긴 쪽 1,024, JPEG, 파일 뒤에 붙인 글은 남지 않고, 내용은 toString에 나오지 않는다")
    void redraw() throws Exception {
        byte[] p = png(3000, 1500), extra = "GPS 37.5665 secret".getBytes(StandardCharsets.UTF_8), all = Arrays.copyOf(p, p.length + extra.length);
        System.arraycopy(extra, 0, all, p.length, extra.length);
        AiImage i = AiImage.of(b64(all));
        assertThat(i.width() + "x" + i.height()).isEqualTo("1024x512");
        assertThat(ImageIO.read(new ByteArrayInputStream(i.jpeg())).getWidth()).isEqualTo(1024);
        assertThat(new String(i.jpeg(), StandardCharsets.ISO_8859_1)).doesNotContain("secret").startsWith("\u00ff\u00d8");
        assertThat(i.tokensUpper()).isEqualTo(37 * 19 + 100);
        assertThat(i.toString()).isEqualTo("AiImage[1024x512]");
        assertThat(AiImage.of(b64(png(10, 20))).width()).as("작은 것은 키우지 않는다").isEqualTo(10);
    }

    @Test
    @DisplayName("받지 않는 것: 사진이 아닌 글, 형식만 흉내 낸 것, 깨진 파일, 너무 긴 쪽, 너무 큰 파일, Base64가 아닌 글")
    void refuse() throws Exception {
        byte[] p = png(50, 50);
        for (String bad : new String[]{b64("<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8)), b64(Arrays.copyOf(p, 20)), b64(png(8001, 1)), "x".repeat(8_000_000), "not base64!"})
            assertThatThrownBy(() -> AiImage.of(bad)).isInstanceOf(IllegalArgumentException.class);
    }
}
