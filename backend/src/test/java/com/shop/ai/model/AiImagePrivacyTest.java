package com.shop.ai.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 사진 부품의 보안 시험 (S23, 2번 세션 검토) */
class AiImagePrivacyTest {

    /** 왼쪽 위만 빨강, 나머지 파랑 */
    private static byte[] photo(int w, int h, String format) throws Exception {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = i.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.RED);
        g.fillRect(0, 0, w / 2, h / 2);
        g.dispose();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(i, format, o);
        return o.toByteArray();
    }

    /** EXIF: 방향, 그리고 위치 대신 알아볼 수 있는 글 */
    private static byte[] withExif(byte[] jpeg, int orientation) {
        byte[] gps = "GPS-37.5665-126.9780".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer t = ByteBuffer.allocate(6 + 8 + 2 + 12 + 4 + gps.length).put("Exif\0\0MM".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8)
                .putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0).putInt(0).put(gps);
        ByteBuffer out = ByteBuffer.allocate(jpeg.length + 4 + t.capacity()).put(jpeg, 0, 2).put((byte) 0xFF).put((byte) 0xE1).putShort((short) (t.capacity() + 2)).put(t.array());
        return out.put(jpeg, 2, jpeg.length - 2).array();
    }

    private static AiImage of(byte[] b) { return AiImage.of(Base64.getEncoder().encodeToString(b)); }

    @Test
    @DisplayName("EXIF의 위치 정보가 결과에 없다")
    void gps() throws Exception {
        byte[] raw = withExif(photo(400, 200, "jpeg"), 1);
        assertThat(new String(raw, StandardCharsets.ISO_8859_1)).contains("GPS-37.5665");
        assertThat(new String(of(raw).jpeg(), StandardCharsets.ISO_8859_1)).doesNotContain("GPS-37.5665").doesNotContain("Exif");
    }

    /** ImageIO의 기본 스트림은 원본을 임시 폴더에 쓴다. 임시 폴더를 없애 두면 쓰려는 순간 실패한다 */
    @Test
    @DisplayName("원본 사진을 디스크에 잠시라도 쓰지 않는다")
    void noDisk(@TempDir Path dir) throws Exception {
        byte[] raw = withExif(photo(400, 200, "jpeg"), 1);
        File before = ImageIO.getCacheDirectory();
        Path gone = Files.createDirectory(dir.resolve("gone"));
        ImageIO.setCacheDirectory(gone.toFile());
        Files.delete(gone);
        try {
            assertThat(of(raw).width()).isEqualTo(400);
        } finally {
            ImageIO.setCacheDirectory(before);
        }
    }

    /** 휴대폰은 세로 사진을 눕혀 저장하고 "돌려서 보라"는 표시만 붙인다. 표시를 지우므로 미리 돌려야 한다 */
    @ParameterizedTest(name = "방향 {0}")
    @CsvSource({"1,400,200,0,0", "3,400,200,1,1", "6,200,400,1,0", "8,200,400,0,1"})
    @DisplayName("세로로 찍은 사진이 눕지 않는다")
    void upright(int o, int w, int h, int x, int y) throws Exception {
        AiImage r = of(withExif(photo(400, 200, "jpeg"), o));
        assertThat(r.width() + "x" + r.height()).isEqualTo(w + "x" + h);
        BufferedImage i = ImageIO.read(new ByteArrayInputStream(r.jpeg()));
        Color c = new Color(i.getRGB((int) (w * (.25 + x * .5)), (int) (h * (.25 + y * .5))));
        assertThat(c.getRed()).isGreaterThan(180);
        assertThat(c.getBlue()).isLessThan(90);
    }

    @Test
    @DisplayName("작은 파일이 풀면 아주 커지는 그림은 머리글만 보고 거절한다")
    void bomb() {
        for (int[] s : new int[][]{{60_000, 60_000}, {8_001, 40}, {7_000, 7_000}}) assertThatThrownBy(() -> of(pngHeader(s[0], s[1]))).as(s[0] + "x" + s[1]).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("너무 큽니다");
    }

    /** 가로세로만 적고 그림 자료가 없는 PNG. 풀려고 했다면 "읽을 수 없는"이 된다 */
    private static byte[] pngHeader(int w, int h) {
        byte[] ihdr = ByteBuffer.allocate(17).put("IHDR".getBytes(StandardCharsets.US_ASCII)).putInt(w).putInt(h).put(new byte[]{8, 2, 0, 0, 0}).array();
        CRC32 crc = new CRC32();
        crc.update(ihdr);
        return ByteBuffer.allocate(45).put(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'}).putInt(13).put(ihdr).putInt((int) crc.getValue()).putInt(0).put("IDAT".getBytes(StandardCharsets.US_ASCII)).putInt(0x35AF061E).array();
    }

    @Test
    @DisplayName("다른 형식과 깨진 파일 3,000개: 정해진 거절만 나온다")
    void broken() throws Exception {
        for (String s : new String[]{"<html><script>", "%PDF-1.7 aaaaaa", "RIFF0000WEBPVP8 ", "PK\3\4aaaaaaa"}) assertThatThrownBy(() -> of(s.getBytes(StandardCharsets.ISO_8859_1))).as(s).isInstanceOf(IllegalArgumentException.class);
        Random r = new Random(7);
        byte[][] src = {withExif(photo(120, 90, "jpeg"), 6), photo(120, 90, "png"), photo(120, 90, "gif")};
        for (int i = 0; i < 3_000; i++) {
            byte[] b = src[i % 3].clone();
            for (int j = 0; j < 4; j++) b[r.nextInt(Math.min(b.length, 200))] = (byte) r.nextInt(256);
            if (i % 5 == 0) b = Arrays.copyOf(b, 1 + r.nextInt(b.length));
            try {
                of(b);
            } catch (IllegalArgumentException e) {
                assertThat(e.getStackTrace()[0].getClassName()).as("AiImage가 정한 거절이어야 함").isEqualTo(AiImage.class.getName());
            }
        }
    }
}
