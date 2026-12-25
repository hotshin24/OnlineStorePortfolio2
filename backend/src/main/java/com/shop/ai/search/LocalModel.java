package com.shop.ai.search;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 서버 안에서 도는 무료 모델 하나 (STB-131). 고객의 글이 서버 밖으로 나가지 않는다.
 * 파일은 ai/local-models.tsv의 지문과 같을 때만 연다. 다른 모델(재정렬)도 표에 줄을 더하고 이름만 바꾸면 된다. 여러 스레드가 함께 불러도 된다.
 */
final class LocalModel implements AutoCloseable {

    static {
        // 토크나이저 라이브러리(DJL)는 열릴 때 만든 곳으로 사용 기록을 보내고, 없는 부품을 인터넷에서 받는다. 둘 다 끈다. 라이브러리를 부르기 전이어야 한다
        System.setProperty("OPT_OUT_TRACKING", "true");
        System.setProperty("ai.djl.offline", "true");
    }

    private final String name;
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;

    private LocalModel(String name, OrtSession session, HuggingFaceTokenizer tokenizer) {
        this.name = name;
        this.session = session;
        this.tokenizer = tokenizer;
    }

    /** @param threads 글 하나를 셈할 때 쓰는 스레드 수. 주문과 결제의 몫을 빼앗지 않게 작게 둔다 */
    static LocalModel open(Path root, String name, int maxTokens, int threads) {
        Path dir = root.resolve(name);
        List<String[]> files = files(name);
        for (String[] f : files) check(dir.resolve(f[1]), f[5], Long.parseLong(f[6]));
        HuggingFaceTokenizer t = null;
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            t = HuggingFaceTokenizer.newInstance(dir.resolve("tokenizer.json"), Map.of("truncation", "true", "maxLength", String.valueOf(maxTokens), "padding", "false"));
            o.setIntraOpNumThreads(threads);
            o.setInterOpNumThreads(1);
            o.addConfigEntry("session.intra_op.allow_spinning", "0");   // 쉬는 동안 CPU를 태우지 않는다
            return new LocalModel(name, OrtEnvironment.getEnvironment().createSession(dir.resolve("model.onnx").toString(), o), t);
        } catch (OrtException | IOException e) {
            if (t != null) t.close();
            throw new IllegalStateException("모델을 열지 못함: " + name, e);
        }
    }

    String name() { return name; }

    /**
     * 글 하나(재정렬이면 글과 짝)를 셈한다. 여러 글을 묶지 않는다: 묶으면 8비트 모델의 점수가 함께 넣은 글에 따라 조금씩 달라진다.
     *
     * @param pair 없으면 null
     * @return 출력이 [1, 토큰, 칸]이면 토큰마다 한 줄, [1, 칸]이면 한 줄
     */
    float[][] run(String text, String pair, String output) {
        Encoding e = pair == null ? tokenizer.encode(text) : tokenizer.encode(text, pair);
        long[] shape = {1, e.getIds().length};
        Map<String, OnnxTensor> in = new HashMap<>();
        try {
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            for (String n : session.getInputNames()) in.put(n, OnnxTensor.createTensor(env, LongBuffer.wrap(switch (n) {
                case "input_ids" -> e.getIds();
                case "attention_mask" -> e.getAttentionMask();
                case "token_type_ids" -> e.getTypeIds();
                default -> throw new IllegalStateException("모르는 입력 " + n);
            }), shape));
            try (OrtSession.Result r = session.run(in, java.util.Set.of(output))) {
                Object v = r.get(0).getValue();
                return v instanceof float[][][] x ? x[0] : (float[][]) v;
            }
        } catch (OrtException x) {
            throw new IllegalStateException("모델 셈 실패: " + name, x);
        } finally {
            in.values().forEach(OnnxTensor::close);
        }
    }

    @Override
    public void close() {
        tokenizer.close();
        try {
            session.close();
        } catch (OrtException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String[]> files(String name) {
        try (InputStream in = LocalModel.class.getResourceAsStream("/ai/local-models.tsv")) {
            List<String[]> f = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.startsWith("#")).map(l -> l.split("\t")).filter(r -> r[0].equals(name)).toList();
            if (f.isEmpty()) throw new IllegalStateException("목록에 없는 모델: " + name);
            return f;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void check(Path file, String sha256, long bytes) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) != bytes) throw new IllegalStateException("모델 파일이 없거나 크기가 다름: " + file.getFileName());
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] b = new byte[1 << 20];
                for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
            }
            if (!HexFormat.of().formatHex(d.digest()).equals(sha256)) throw new IllegalStateException("모델 파일의 지문이 다름: " + file.getFileName());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
