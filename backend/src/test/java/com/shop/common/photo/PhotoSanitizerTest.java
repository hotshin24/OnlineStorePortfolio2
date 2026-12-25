package com.shop.common.photo;

import com.shop.common.photo.PhotoException;
import com.shop.common.photo.PhotoSanitizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 고객 사진 검사 (PM-412 A, PM-418 A의 조건). DB 없이 돈다. 사진 자료는 모두 여기서 그린다 */
public class PhotoSanitizerTest {

    private final PhotoSanitizer sut = new PhotoSanitizer();

    /** 왼쪽 위 네모만 빨간 가로 그림 */
    static BufferedImage marked(int w, int h) {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = i.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.RED);
        g.fillRect(0, 0, w / 4, h / 4);
        g.dispose();
        return i;
    }

    public static byte[] bytes(BufferedImage i, String format) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(i, format, o);
        return o.toByteArray();
    }

    /** SOI 다음에 방향 값과 위치 글이 든 EXIF를 끼운다 */
    static byte[] withExif(byte[] jpeg, int orientation, String secret) {
        byte[] text = secret.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer t = ByteBuffer.allocate(6 + 8 + 2 + 12 + 4 + text.length);
        t.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII)).put("MM".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8);
        t.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0).putInt(0).put(text);
        ByteBuffer o = ByteBuffer.allocate(jpeg.length + 4 + t.capacity());
        o.put(jpeg, 0, 2).put((byte) 0xFF).put((byte) 0xE1).putShort((short) (t.capacity() + 2)).put(t.array()).put(jpeg, 2, jpeg.length - 2);
        return o.array();
    }

    static byte[] chunk(String type, byte[] data) {
        byte[] ty = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 c = new CRC32();
        c.update(ty);
        c.update(data);
        return ByteBuffer.allocate(12 + data.length).putInt(data.length).put(ty).put(data).putInt((int) c.getValue()).array();
    }

    private PhotoException.Reason rejected(byte[] raw) {
        PhotoException e = catchThrowableOfType(PhotoException.class, () -> sut.sanitize(raw));
        assertThat(e).as("거절되어야 함").isNotNull();
        return e.reason;
    }

    private static boolean contains(byte[] all, String s) {
        return new String(all, StandardCharsets.ISO_8859_1).contains(s);
    }

    @ParameterizedTest(name = "방향 {0} → 빨간 네모가 가로 {1}, 세로 {2} 쪽")
    @DisplayName("옆으로 누운 사진은 바로 세운다 (EXIF 방향 1~8)")
    @CsvSource({"1,L,T,400,200", "2,R,T,400,200", "3,R,B,400,200", "4,L,B,400,200", "5,L,T,200,400", "6,R,T,200,400", "7,R,B,200,400", "8,L,B,200,400"})
    void orientation(int turn, String x, String y, int w, int h) throws Exception {
        PhotoSanitizer.Photo p = sut.sanitize(withExif(bytes(marked(400, 200), "jpeg"), turn, "x"));
        BufferedImage i = ImageIO.read(new ByteArrayInputStream(p.jpeg()));
        assertThat(new int[]{i.getWidth(), i.getHeight(), p.width(), p.height()}).containsExactly(w, h, w, h);
        for (String cx : new String[]{"L", "R"}) for (String cy : new String[]{"T", "B"}) {
            Color c = new Color(i.getRGB("L".equals(cx) ? 10 : w - 10, "T".equals(cy) ? 10 : h - 10));
            assertThat(c.getRed() > 150).as("%s%s %s", cx, cy, c).isEqualTo(cx.equals(x) && cy.equals(y));
        }
    }

    @Test
    @DisplayName("위치 글과 뒤에 붙은 스크립트가 다시 저장한 파일에 남지 않는다")
    void metadataGone() throws Exception {
        byte[] raw = withExif(bytes(marked(300, 300), "jpeg"), 1, "GPS37.5665N126.9780E");
        byte[] tail = "<script>alert(1)</script>".getBytes(StandardCharsets.US_ASCII);
        byte[] all = Arrays.copyOf(raw, raw.length + tail.length);
        System.arraycopy(tail, 0, all, raw.length, tail.length);
        assertThat(contains(all, "GPS37") && contains(all, "<script>")).isTrue();
        byte[] out = sut.sanitize(all).jpeg();
        assertThat(contains(out, "GPS37") || contains(out, "<script>") || contains(out, "Exif")).isFalse();
    }

    @Test
    @DisplayName("JPEG와 PNG가 아니면 이름과 상관없이 거절하고, 깨진 파일도 거절한다")
    void notImage() throws Exception {
        assertThat(rejected("<html><body>hi</body></html>".getBytes())).isEqualTo(PhotoException.Reason.TYPE);
        assertThat(rejected(bytes(marked(10, 10), "gif"))).isEqualTo(PhotoException.Reason.TYPE);
        assertThat(rejected(new byte[0])).isEqualTo(PhotoException.Reason.TYPE);
        assertThat(rejected(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0, 4, 1, 2})).isEqualTo(PhotoException.Reason.BROKEN);
        byte[] png = bytes(marked(50, 50), "png");
        assertThat(rejected(Arrays.copyOf(png, 40))).isEqualTo(PhotoException.Reason.BROKEN);
    }

    @Test
    @DisplayName("파일은 작고 픽셀이 아주 큰 PNG는 풀기 전에 거절한다")
    void pixelBomb() {
        byte[] head = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        byte[] ihdr = ByteBuffer.allocate(13).putInt(50_000).putInt(50_000).put(new byte[]{8, 2, 0, 0, 0}).array();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes(head);
        o.writeBytes(chunk("IHDR", ihdr));
        o.writeBytes(chunk("IDAT", new byte[]{1, 2, 3}));
        o.writeBytes(chunk("IEND", new byte[0]));
        assertThat(rejected(o.toByteArray())).isEqualTo(PhotoException.Reason.TOO_MANY_PIXELS);
        assertThat(rejected(new byte[PhotoSanitizer.MAX_BYTES + 1])).isEqualTo(PhotoException.Reason.TOO_LARGE);
    }

    @Test
    @DisplayName("PNG에 붙은 압축된 설명(풀면 200MB)을 풀지 않는다")
    void textBomb() throws Exception {
        Deflater d = new Deflater(9);
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        z.writeBytes("Comment\0\0".getBytes(StandardCharsets.US_ASCII));
        byte[] zero = new byte[1024 * 1024], buf = new byte[64 * 1024];
        for (int i = 0; i < 200; i++) {
            d.setInput(zero);
            while (!d.needsInput()) z.write(buf, 0, d.deflate(buf));
        }
        d.finish();
        while (!d.finished()) z.write(buf, 0, d.deflate(buf));
        byte[] png = bytes(marked(60, 40), "png");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(png, 0, 33);   // 머리 8 + IHDR 25
        o.writeBytes(chunk("zTXt", z.toByteArray()));
        o.write(png, 33, png.length - 33);
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long before = mx.getCurrentThreadAllocatedBytes();
        PhotoSanitizer.Photo p = sut.sanitize(o.toByteArray());
        assertThat(p.width()).isEqualTo(60);
        assertThat(mx.getCurrentThreadAllocatedBytes() - before).as("쓴 메모리").isLessThan(30L * 1024 * 1024);
    }

    @Test
    @DisplayName("큰 사진은 긴 쪽 2,000픽셀로 줄이고, 줄여 읽어 메모리를 적게 쓴다. 투명한 곳은 흰색이 된다")
    void shrink() throws Exception {
        byte[] raw = bytes(marked(7000, 5000), "jpeg");
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long before = mx.getCurrentThreadAllocatedBytes();
        PhotoSanitizer.Photo p = sut.sanitize(raw);
        assertThat(mx.getCurrentThreadAllocatedBytes() - before).as("그대로 풀면 105MB").isLessThan(70L * 1024 * 1024);
        assertThat(p.width()).isEqualTo(2000);
        assertThat(p.height()).isBetween(1427, 1430);
        assertThat(p.sha256()).hasSize(32);

        BufferedImage clear = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(sut.sanitize(bytes(clear, "png")).jpeg()));
        assertThat(new Color(out.getRGB(10, 10))).isEqualTo(Color.WHITE);
        assertThat(sut.sanitize(bytes(marked(6000, 300), "png")).width()).isLessThanOrEqualTo(2000);
    }

    @Test
    @DisplayName("픽셀 수가 한도 안이어도 한 변이 너무 길거나 아주 길쭉하면 풀지 않고 거절한다")
    void extremeShape() throws IOException {
        for (int[] size : new int[][]{{1, 200}, {4100, 200}, {200, 4100}, {12_001, 1000}})
            for (String f : new String[]{"png", "jpg"})
                assertThat(rejected(bytes(new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_RGB), f))).as(size[0] + "x" + size[1] + " " + f)
                        .isEqualTo(PhotoException.Reason.TOO_MANY_PIXELS);
    }
}
