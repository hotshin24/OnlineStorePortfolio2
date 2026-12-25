package com.shop.common.photo;

import com.shop.common.photo.PhotoException.Reason;
import org.springframework.stereotype.Component;

import javax.imageio.*;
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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Iterator;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 고객이 올리는 사진의 검사와 다시 저장. 상품평과 고객센터가 함께 쓴다 (PM-412 A, PM-418 A, PM-423). 새 그림으로 다시 그려 촬영 위치, 기기 이름, 뒤에 붙은 숨은 내용이 함께 사라진다.
 * <ol>
 *   <li>첫 바이트로 JPEG와 PNG만 받는다. 파일 이름과 브라우저가 말한 형식은 보지 않는다.</li>
 *   <li>그림을 풀기 전에 머리 부분의 가로·세로만 읽어 픽셀 수, 한 변의 길이, 비율을 본다. 작은 파일이 아주 큰 그림으로 풀리는 것을 막는다.</li>
 *   <li>풀 때 건너뛰며 읽어 필요한 크기만큼만 메모리를 쓴다. 붙은 설명은 읽지 않는다(PNG의 압축된 설명도 풀지 않음).</li>
 *   <li>방향을 바로잡고 긴 쪽 2,000픽셀 이하의 JPEG로 저장한다.</li>
 * </ol>
 * 한 서버에서 동시에 푸는 수를 제한한다. 그림을 푸는 라이브러리 자체의 결함은 막지 못한다.
 */
@Component
public class PhotoSanitizer {

    public static final int MAX_BYTES = 10 * 1024 * 1024, MAX_LONG_SIDE = 2000;
    public static final long MAX_PIXELS = 40_000_000L;
    static final int MAX_SIDE = 12_000, MAX_RATIO = 20;   // 구현 상수: 픽셀 수만으로는 풀 때의 메모리를 막지 못한다
    private static final long WAIT_SECONDS = 10;
    private static final float QUALITY = 0.85f;

    public record Photo(byte[] jpeg, int width, int height, byte[] sha256) {}

    private final Semaphore turns = new Semaphore(2, true);   // 구현 상수: 동시에 푸는 그림 수

    public Photo sanitize(byte[] raw) throws PhotoException {
        if (raw.length > MAX_BYTES) throw new PhotoException(Reason.TOO_LARGE);
        String format = format(raw);
        try {
            if (!turns.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) throw new PhotoException(Reason.BUSY);   // 요청 스레드를 끝없이 묶어 두지 않는다
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PhotoException(Reason.BUSY);
        }
        try {
            BufferedImage out = draw(raw, format);
            byte[] jpeg = encode(out);
            return new Photo(jpeg, out.getWidth(), out.getHeight(), MessageDigest.getInstance("SHA-256").digest(jpeg));
        } catch (IOException | RuntimeException e) {   // 깨진 그림은 라이브러리가 여러 실행 오류로 알린다
            throw new PhotoException(Reason.BROKEN);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            turns.release();
        }
    }

    private static String format(byte[] b) throws PhotoException {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpeg";
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        if (b.length > 8 && java.util.Arrays.equals(b, 0, 8, png, 0, 8)) return "png";
        throw new PhotoException(Reason.TYPE);
    }

    private static BufferedImage draw(byte[] raw, String format) throws IOException, PhotoException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
        ImageReader reader = readers.next();
        BufferedImage src;
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(raw))) {
            reader.setInput(in, true, true);
            long w = reader.getWidth(0), h = reader.getHeight(0);
            if (w < 1 || h < 1) throw new PhotoException(Reason.BROKEN);
            if (w * h > MAX_PIXELS || Math.max(w, h) > MAX_SIDE || Math.max(w, h) > MAX_RATIO * Math.min(w, h)) throw new PhotoException(Reason.TOO_MANY_PIXELS);
            ImageReadParam param = reader.getDefaultReadParam();
            int step = (int) Math.max(1, Math.max(w, h) / MAX_LONG_SIDE);
            step = (int) Math.min(step, Math.min(w, h));   // 아주 길쭉한 그림도 한 줄은 남긴다
            param.setSourceSubsampling(step, step, 0, 0);
            src = reader.read(0, param);
        } finally {
            reader.dispose();
        }
        int turn = "jpeg".equals(format) ? JpegOrientation.read(raw) : 1;
        double scale = Math.min(1.0, (double) MAX_LONG_SIDE / Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale)), h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        boolean swap = turn >= 5;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);   // 투명한 PNG가 검게 나오지 않게
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setTransform(upright(turn, w, h));
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** EXIF 방향 값대로 바로 세우는 변환. w·h는 세우기 전의 크기 */
    static AffineTransform upright(int turn, int w, int h) {
        return switch (turn) {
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

    private static byte[] encode(BufferedImage img) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(256 * 1024);
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam p = writer.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(QUALITY);
            writer.write(null, new IIOImage(img, null, null), p);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
