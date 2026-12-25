package com.shop.ai.search;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 메모리에서 모두 견주고 파일에 남긴다. 파일은 다시 만들 수 있는 캐시라, 읽지 못하면 비우고 시작한다.
 * ponytail: 저장할 때마다 파일 전체를 쓴다. 스타일 2만 개(31MB)까지는 괜찮고, 그보다 크거나 서버가 여럿이면 VectorStore를 바꾼다
 */
final class FileVectorStore implements VectorStore {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FileVectorStore.class);
    private static final int MAGIC = 0x56454331;   // VEC1

    private final Path file;
    private volatile Map<String, Item> items;

    /** @param file 없으면(null) 메모리에만 */
    FileVectorStore(Path file) {
        this.file = file;
        this.items = read(file);
    }

    @Override
    public Map<String, String> stamps(Collection<String> ids) {
        Map<String, Item> now = items;
        Map<String, String> out = new HashMap<>();
        for (String id : ids) if (now.get(id) instanceof Item i) out.put(id, i.stamp());
        return out;
    }

    @Override
    public synchronized void save(List<Item> more) {
        Map<String, Item> next = new HashMap<>(items);
        more.forEach(i -> next.put(i.id(), i));
        items = next;   // 셈하는 쪽은 바뀌기 전이나 뒤의 전체를 본다
        if (file != null) write(next);
    }

    @Override
    public double[] scores(float[] q, List<String> ids) {
        Map<String, Item> now = items;
        double[] out = new double[ids.size()];
        for (int i = 0; i < out.length; i++) {
            Item it = now.get(ids.get(i));
            if (it == null || it.vector().length != q.length) throw new IllegalStateException("벡터가 없음");
            float s = 0;
            for (int k = 0; k < q.length; k++) s += q[k] * it.vector()[k];
            out[i] = s;
        }
        return out;
    }

    private static Map<String, Item> read(Path file) {
        if (file == null || !Files.isRegularFile(file)) return Map.of();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != MAGIC) throw new IOException("모양이 다름");
            Map<String, Item> out = new HashMap<>();
            for (int n = in.readInt(); n > 0; n--) {
                String id = in.readUTF(), stamp = in.readUTF();
                int dim = in.readInt();
                if (dim < 1 || dim > 4096) throw new IOException("칸 수");
                float[] v = new float[dim];
                for (int i = 0; i < dim; i++) v[i] = in.readFloat();
                out.put(id, new Item(id, stamp, v));
            }
            return out;
        } catch (IOException e) {
            log.warn("벡터 파일을 읽지 못해 다시 만듦: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    private void write(Map<String, Item> all) {
        try {
            Path dir = file.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "vec", ".tmp");
            try {
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                    out.writeInt(MAGIC);
                    out.writeInt(all.size());
                    for (Item i : all.values()) {
                        out.writeUTF(i.id());
                        out.writeUTF(i.stamp());
                        out.writeInt(i.vector().length);
                        for (float f : i.vector()) out.writeFloat(f);
                    }
                }
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);   // 쓰다 멈춰도 앞의 파일이 남는다
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
