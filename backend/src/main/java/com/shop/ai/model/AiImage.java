package com.shop.ai.model;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;
import java.util.Set;

/**
 * 질문에 붙인 사진 한 장. 받은 파일을 그대로 쓰지 않고 줄여서 JPEG로 다시 그린 것이라 위치 같은 부가 정보와 숨긴 내용이 남지 않는다.
 * 메모리에만 있고 저장하거나 기록하지 않는다. 서버가 꺼지면 사라진다.
 */
public record AiImage(byte[] jpeg, int width, int height) {

    /** 받을 파일의 최대 크기와 가로·세로. 풀기 전에 머리글에서 크기를 먼저 본다 */
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SIDE = 8_000, MAX_PIXELS = 40_000_000, SIDE = 1_024;
    private static final Set<String> FORMATS = Set.of("jpeg", "png", "gif");

    /** 한 서버에서 함께 푸는 사진 수. 큰 사진은 푸는 동안 메모리를 많이 쓴다 */
    private static final java.util.concurrent.Semaphore DECODING = new java.util.concurrent.Semaphore(2);

    /** 자리가 없으면 잠깐 기다리고, 그래도 없으면 거절한다 */
    public static AiImage of(String base64) {
        try {
            if (!DECODING.tryAcquire(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalArgumentException("지금은 사진을 받을 수 없습니다");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("지금은 사진을 받을 수 없습니다");
        }
        try {
            return read(base64);
        } finally {
            DECODING.release();
        }
    }

    /** 형식은 이름이 아니라 내용으로 본다. 쓸 수 없는 사진이면 IllegalArgumentException */
    private static AiImage read(String base64) {
        if (base64.length() > MAX_BYTES / 3 * 4 + 4) throw new IllegalArgumentException("사진이 너무 큽니다");
        byte[] file;
        try {
            file = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("읽을 수 없는 사진입니다");
        }
        // ImageIO의 기본 스트림은 원본을 임시 파일에 쓴다. 메모리 스트림만 쓴다 (AI-101 A)
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new Refused("사진 형식이 아닙니다");
            ImageReader r = readers.next();
            try {
                String format = r.getFormatName().toLowerCase(java.util.Locale.ROOT);
                if (!FORMATS.contains(format)) throw new Refused("쓸 수 없는 사진 형식입니다");
                r.setInput(in, true, true);
                int w = r.getWidth(0), h = r.getHeight(0);
                if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS) throw new Refused("사진의 가로·세로가 너무 큽니다");
                ImageReadParam p = r.getDefaultReadParam();
                int skip = Math.max(1, Math.max(w, h) / (SIDE * 2));   // 보낼 크기의 두 배까지는 건너뛰며 푼다
                p.setSourceSubsampling(skip, skip, 0, 0);
                return draw(r.read(0, p), w, h, format.equals("jpeg") ? orientation(file) : 1);
            } finally {
                r.dispose();
            }
        } catch (Refused e) {
            throw new IllegalArgumentException(e.getMessage());
        } catch (IOException | RuntimeException e) {   // 읽는 쪽이 던지는 말에는 파일 내용이 들어 있을 수 있어 옮기지 않는다
            throw new IllegalArgumentException("읽을 수 없는 사진입니다");
        }
    }

    private static final class Refused extends RuntimeException {
        Refused(String message) { super(message, null, false, false); }
    }

    private static AiImage draw(BufferedImage from, int width, int height, int turn) throws IOException {
        double k = Math.min(1, (double) SIDE / Math.max(width, height));
        int w = Math.max(1, (int) Math.round(width * k)), h = Math.max(1, (int) Math.round(height * k));
        BufferedImage to = new BufferedImage(turn > 4 ? h : w, turn > 4 ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = to.createGraphics();
        g.setColor(Color.WHITE);   // 투명한 곳
        g.fillRect(0, 0, to.getWidth(), to.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.transform(upright(turn, w, h));
        g.drawImage(from, 0, 0, w, h, null);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.write(to);
        } finally {
            writer.dispose();
        }
        return new AiImage(out.toByteArray(), to.getWidth(), to.getHeight());
    }

    /** 부가 정보를 지우면 "돌려서 보라"는 표시도 사라지므로 미리 돌려 그린다 (EXIF 방향 1~8) */
    private static AffineTransform upright(int o, int w, int h) {
        return switch (o) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
    }

    /** JPEG의 EXIF에서 방향 하나만 읽는다. 없거나 이상하면 1 */
    private static int orientation(byte[] b) {
        for (int at = 2; at + 4 <= b.length && (b[at] & 0xFF) == 0xFF; ) {
            int marker = b[at + 1] & 0xFF, length = u16(b, at + 2, true);
            if (marker == 0xDA || length < 2 || at + 2 + length > b.length) return 1;
            if (marker == 0xE1 && length >= 16 && b[at + 4] == 'E' && b[at + 5] == 'x' && b[at + 6] == 'i' && b[at + 7] == 'f') {
                int tiff = at + 10, end = at + 2 + length;
                boolean big = b[tiff] == 'M';
                long first = (long) u16(b, tiff + (big ? 4 : 6), big) << 16 | u16(b, tiff + (big ? 6 : 4), big);
                if (first > length - 10) return 1;
                int dir = tiff + (int) first;
                if (dir + 2 > end) return 1;
                for (int i = 0, n = u16(b, dir, big); i < n && dir + 14 + i * 12 <= end; i++) {
                    int entry = dir + 2 + i * 12;
                    if (u16(b, entry, big) == 0x0112) {
                        int v = u16(b, entry + 8, big);
                        return v >= 1 && v <= 8 ? v : 1;
                    }
                }
                return 1;
            }
            at += 2 + length;
        }
        return 1;
    }

    private static int u16(byte[] b, int at, boolean big) { return big ? (b[at] & 0xFF) << 8 | b[at + 1] & 0xFF : (b[at + 1] & 0xFF) << 8 | b[at] & 0xFF; }

    /** 입력 토큰의 상한: 28×28픽셀이 하나 (공식 문서 2026-12-24 확인). 조각을 올림하고 앞뒤 몫을 더한다 */
    public long tokensUpper() { return (long) ((width + 27) / 28) * ((height + 27) / 28) + 100; }

    /** 사진 내용이 기록에 나오지 않게 */
    @Override public String toString() { return "AiImage[" + width + "x" + height + "]"; }
}
