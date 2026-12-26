package com.shop.common.upload;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;
import javax.imageio.*;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.w3c.dom.Node;

@Component
public class UploadContent {
    private static final long MAX_PIXELS = 40_000_000L;
    private static final int MAX_SIDE = 12_000, MAX_FRAMES = 100, MAX_OUTPUT = 32 * 1024 * 1024;
    private static final Semaphore TURNS = new Semaphore(1);
    public record Image(byte[] bytes, int width, int height) {}

    public Image image(byte[] body, String mime) {
        if (body == null || body.length == 0 || body.length > MAX_OUTPUT) throw invalid();
        if (!TURNS.tryAcquire()) throw invalid();
        ImageReader reader = null;
        ImageWriter writer = null;
        try (var in = new MemoryCacheImageInputStream(new ByteArrayInputStream(body))) {
            var readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw invalid();
            reader = readers.next();
            String format = reader.getFormatName().toLowerCase(Locale.ROOT);
            String actual = switch (format) {
                case "jpeg", "jpg" -> "image/jpeg";
                case "png" -> "image/png";
                case "gif" -> "image/gif";
                case "webp" -> "image/webp";
                default -> throw invalid();
            };
            if (!actual.equals(mime)) throw invalid();
            reader.setInput(in, false, !"gif".equals(format));
            // 프레임 수를 구하려고 전체 파일을 먼저 훑지 않는다.
            int count = 0, width = 0, height = 0;
            long pixels = 0;
            for (; count <= MAX_FRAMES; count++) {
                int w, h;
                try { w = reader.getWidth(count); h = reader.getHeight(count); }
                catch (IndexOutOfBoundsException end) { break; }
                if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) throw invalid();
                pixels += (long) w * h;
                if (pixels > MAX_PIXELS || count == MAX_FRAMES) throw invalid();
                if (count == 0) { width = w; height = h; }
            }
            if (count == 0) throw invalid();
            var writers = ImageIO.getImageWritersByFormatName(format);
            if (!writers.hasNext()) throw invalid();
            writer = writers.next();
            LimitedBytes bytes = new LimitedBytes();
            try (var out = new MemoryCacheImageOutputStream(bytes)) {
                writer.setOutput(out);
                if (count > 1) writer.prepareWriteSequence(null);
                for (int i = 0; i < count; i++) {
                    BufferedImage decoded = reader.read(i);
                    if (decoded == null) throw invalid();
                    IIOMetadata metadata = null;
                    if ("gif".equals(format)) {
                        metadata = reader.getImageMetadata(i);
                        String name = metadata.getNativeMetadataFormatName();
                        Node tree = metadata.getAsTree(name);
                        for (Node n = tree.getFirstChild(); n != null;) {
                            Node next = n.getNextSibling();
                            if ("ApplicationExtensions".equals(n.getNodeName())) {
                                for (Node app = n.getFirstChild(); app != null;) {
                                    Node nextApp = app.getNextSibling();
                                    boolean keep = app instanceof javax.imageio.metadata.IIOMetadataNode m
                                            && "NETSCAPE".equals(m.getAttribute("applicationID"))
                                            && "2.0".equals(m.getAttribute("authenticationCode"))
                                            && m.getUserObject() instanceof byte[] data && data.length == 3 && data[0] == 1;
                                    if (!keep) n.removeChild(app);
                                    app = nextApp;
                                }
                            } else if (!Set.of("ImageDescriptor", "GraphicControlExtension", "LocalColorTable").contains(n.getNodeName())) tree.removeChild(n);
                            n = next;
                        }
                        metadata.setFromTree(name, tree);
                    }
                    IIOImage image = new IIOImage(decoded, null, metadata);
                    if (count > 1) writer.writeToSequence(image, null);
                    else writer.write(null, image, null);
                    decoded.flush();
                }
                if (count > 1) writer.endWriteSequence();
            }
            return new Image(bytes.toByteArray(), width, height);
        } catch (IOException | RuntimeException e) {
            throw invalid();
        } finally {
            if (reader != null) reader.dispose();
            if (writer != null) writer.dispose();
            TURNS.release();
        }
    }

    public void video(byte[] body, String mime) {
        // 격리된 영상 정규화 처리가 준비될 때까지 저장하지 않는다.
        throw new BusinessException(ErrorCode.MEDIA_INPUT_INVALID,
                "영상 안전 처리 서비스를 사용할 수 없어 업로드할 수 없습니다.");
    }

    private static class LimitedBytes extends ByteArrayOutputStream {
        @Override public synchronized void write(byte[] b, int off, int len) {
            if (len > MAX_OUTPUT - count) throw invalid();
            super.write(b, off, len);
        }
        @Override public synchronized void write(int b) {
            if (count == MAX_OUTPUT) throw invalid();
            super.write(b);
        }
    }
    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.MEDIA_INPUT_INVALID, "파일 형식 또는 처리 한도를 확인해 주세요.");
    }
}
