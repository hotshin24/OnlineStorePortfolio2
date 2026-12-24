package com.shop.ai.model;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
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

    /** 형식은 이름이 아니라 내용으로 본다. 쓸 수 없는 사진이면 IllegalArgumentException */
    public static AiImage of(String base64) {
        if (base64.length() > MAX_BYTES / 3 * 4 + 4) throw new IllegalArgumentException("사진이 너무 큽니다");
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64)))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IllegalArgumentException("사진 형식이 아닙니다");
            ImageReader r = readers.next();
            try {
                if (!FORMATS.contains(r.getFormatName().toLowerCase(java.util.Locale.ROOT))) throw new IllegalArgumentException("쓸 수 없는 사진 형식입니다");
                r.setInput(in, true, true);
                int w = r.getWidth(0), h = r.getHeight(0);
                if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS) throw new IllegalArgumentException("사진의 가로·세로가 너무 큽니다");
                return draw(r.read(0));
            } finally {
                r.dispose();
            }
        } catch (IOException | IndexOutOfBoundsException e) {
            throw new IllegalArgumentException("읽을 수 없는 사진입니다");
        }
    }

    private static AiImage draw(BufferedImage from) throws IOException {
        double k = Math.min(1, (double) SIDE / Math.max(from.getWidth(), from.getHeight()));
        int w = Math.max(1, (int) Math.round(from.getWidth() * k)), h = Math.max(1, (int) Math.round(from.getHeight() * k));
        BufferedImage to = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = to.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(from, 0, 0, w, h, Color.WHITE, null);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(to, "jpg", out);
        return new AiImage(out.toByteArray(), w, h);
    }

    /** 입력 토큰의 상한: 28×28픽셀이 하나 (공식 문서 2026-12-24 확인). 조각을 올림하고 앞뒤 몫을 더한다 */
    public long tokensUpper() { return (long) ((width + 27) / 28) * ((height + 27) / 28) + 100; }

    /** 사진 내용이 기록에 나오지 않게 */
    @Override public String toString() { return "AiImage[" + width + "x" + height + "]"; }
}
