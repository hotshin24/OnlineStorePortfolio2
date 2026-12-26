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
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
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
                        IIOMetadata sourceMetadata = reader.getImageMetadata(i);
                        String name = sourceMetadata.getNativeMetadataFormatName();
                        Node tree = sourceMetadata.getAsTree(name);
                        metadata = writer.getDefaultImageMetadata(
                                ImageTypeSpecifier.createFromRenderedImage(decoded), null);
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
        if (body == null || body.length < 16) throw invalid();
        if ("video/webm".equals(mime)) {
            webm(body);
            return;
        }
        boolean brand = false, movie = false, data = false;
        int offset = 0, boxes = 0;
        while (offset < body.length) {
            if (++boxes > 4096 || body.length - offset < 8) throw invalid();
            ByteBuffer b = ByteBuffer.wrap(body, offset, body.length - offset);
            long size = Integer.toUnsignedLong(b.getInt());
            String type = new String(body, offset + 4, 4, StandardCharsets.US_ASCII);
            int head = 8;
            if (size == 1) { if (b.remaining() < 12) throw invalid(); b.getInt(); size = b.getLong(); head = 16; }
            if (size == 0) size = body.length - offset;
            if (size < head || size > body.length - offset) throw invalid();
            if ("ftyp".equals(type)) {
                if (size < head + 8 || (size - head) % 4 != 0) throw invalid();
                for (int p = offset + head; p + 4 <= offset + size; p += 4) {
                    if (p == offset + head + 4) continue;
                    String value = new String(body, p, 4, StandardCharsets.US_ASCII);
                    if ("video/quicktime".equals(mime) ? "qt  ".equals(value)
                            : Set.of("isom", "iso2", "iso3", "iso4", "iso5", "iso6", "mp41", "mp42", "avc1", "M4V ").contains(value)) brand = true;
                }
            }
            movie |= "moov".equals(type) && size > head;
            data |= "mdat".equals(type) && size > head;
            offset += (int) size;
        }
        if (!brand || !movie || !data) throw invalid();
    }

    private static void webm(byte[] b) {
        if (b[0] != 0x1a || b[1] != 0x45 || b[2] != (byte) 0xdf || b[3] != (byte) 0xa3) throw invalid();
        int[] pos = {4};
        long length = vint(b, pos, false);
        if (length > 4096 || length < 1 || length > b.length - pos[0]) throw invalid();
        int end = pos[0] + (int) length;
        boolean type = false;
        while (pos[0] < end) {
            long id = vint(b, pos, true), size = vint(b, pos, false);
            if (size > end - pos[0]) throw invalid();
            if (id == 0x4282) type = size == 4 && "webm".equals(new String(b, pos[0], 4, StandardCharsets.US_ASCII));
            pos[0] += (int) size;
        }
        if (!type || pos[0] != end || vint(b, pos, true) != 0x18538067L) throw invalid();
        long segment = vint(b, pos, false);
        if (pos[0] >= b.length || segment == 0) throw invalid();
        boolean unknown = segment == (1L << 56) - 1;
        if (!unknown && segment > b.length - pos[0]) throw invalid();
        int segmentEnd = unknown ? b.length : pos[0] + (int) segment;
        boolean info = false, tracks = false, cluster = false;
        int elements = 0;
        while (pos[0] < segmentEnd) {
            if (++elements > 100_000) throw invalid();
            long id = vint(b, pos, true), size = vint(b, pos, false);
            info |= id == 0x1549a966L;
            tracks |= id == 0x1654ae6bL;
            cluster |= id == 0x1f43b675L;
            if (id == 0x1f43b675L && size == (1L << 56) - 1) { pos[0] = segmentEnd; break; }
            if (size > segmentEnd - pos[0]) throw invalid();
            pos[0] += (int) size;
        }
        if (!info || !tracks || !cluster || pos[0] != segmentEnd || segmentEnd != b.length) throw invalid();
    }

    private static long vint(byte[] b, int[] pos, boolean id) {
        if (pos[0] >= b.length) throw invalid();
        int first = b[pos[0]++] & 255, mask = 128, n = 1;
        while (mask > 0 && (first & mask) == 0) { mask >>= 1; n++; }
        if (mask == 0 || n > (id ? 4 : 8) || b.length - pos[0] < n - 1) throw invalid();
        long value = id ? first : first & (mask - 1);
        for (int i = 1; i < n; i++) value = (value << 8) | (b[pos[0]++] & 255);
        if (!id && value == (1L << (7 * n)) - 1) return (1L << 56) - 1;
        return value;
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
