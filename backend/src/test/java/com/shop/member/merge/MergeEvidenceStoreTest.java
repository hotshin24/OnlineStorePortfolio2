package com.shop.member.merge;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.KeyProvider;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 병합 증빙 저장소 (C-338 A). 모두 가짜 파일이다 */
class MergeEvidenceStoreTest {

    @TempDir Path dir;
    FieldCipher cipher;
    MergeEvidenceStore store;

    @BeforeEach
    void setUp() {
        KeyProvider keys = Mockito.mock(KeyProvider.class);
        Mockito.when(keys.currentEncryptionVersion()).thenReturn(1);
        Mockito.when(keys.encryptionKey(1)).thenReturn(new SecretKeySpec(new byte[32], "AES"));
        cipher = new FieldCipher(keys);
        store = new MergeEvidenceStore(dir.resolve("private").toString(), media(dir.resolve("media")), cipher);
    }

    private static MediaProperties media(Path root) {
        return new MediaProperties("local", root.toString(), 1, 1);
    }

    private static byte[] pdf(String text) { return ("%PDF-1.7\n" + text).getBytes(StandardCharsets.UTF_8); }
    private List<Path> files() throws Exception {
        if (!Files.exists(dir.resolve("private"))) return List.of();
        try (Stream<Path> s = Files.list(dir.resolve("private"))) { return s.toList(); }
    }

    @Test
    @DisplayName("암호화해 두고 같은 내용으로 읽는다. 파일에는 원문이 보이지 않는다. 지운 뒤에는 열리지 않고 다시 지워도 된다")
    void roundTrip() throws Exception {
        // 근거: C-338 A, C34-050 — 정상 PDF도 저장 후 원문·지문·형식을 그대로 읽는다.
        byte[] doc = com.shop.EvidencePdfTestConfiguration.document();
        MergeEvidenceStore.Saved saved = store.save(doc, true);
        assertThat(new String(Files.readAllBytes(files().getFirst()), StandardCharsets.ISO_8859_1)).doesNotContain("%PDF");
        MergeEvidenceStore.Document read = store.read(saved.name()).orElseThrow();
        assertThat(read.bytes()).isEqualTo(doc);
        assertThat(read.sha256()).isEqualTo(saved.sha256());
        assertThat(read.type()).isEqualTo(MergeEvidenceStore.Type.PDF);
        store.delete(saved.name());
        store.delete(saved.name());
        assertThat(store.read(saved.name())).isEmpty();
        assertThat(files()).isEmpty();
    }

    @Test
    @DisplayName("가리지 않은 서류, 다른 종류, 빈 파일과 큰 파일은 저장하지 않는다")
    void refuses() throws Exception {
        refused(pdf("가짜"), false);
        refused(pdf("번호 900101-1234567"), true);
        refused(pdf("번호 9001012234567"), true);
        refused("<html></html>".getBytes(StandardCharsets.UTF_8), true);
        refused(new byte[0], true);
        refused(java.util.Arrays.copyOf(pdf("x"), MergeEvidenceStore.MAX_BYTES + 1), true);
        assertThat(files()).isEmpty();
    }

    private void refused(byte[] b, boolean masked) {
        assertThatThrownBy(() -> store.save(b, masked)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MERGE_EVIDENCE_INVALID));
    }

    @Test
    @DisplayName("경로를 바꿔 넣어도 다른 파일을 열거나 지우지 못한다. 한 글자라도 고친 파일은 열리지 않는다")
    void paths() throws Exception {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "x");
        for (String n : new String[] {"../secret.txt", secret.toString(), "..", "", null, "a.enc", "00000000-0000-0000-0000-000000000000.enc/../../secret.txt"}) {
            assertThatThrownBy(() -> store.read(n)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> store.delete(n)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(secret).exists();
        String name = store.save(com.shop.EvidencePdfTestConfiguration.document(), true).name();
        byte[] b = Files.readAllBytes(files().getFirst());
        b[b.length - 1] ^= 1;
        Files.write(files().getFirst(), b);
        assertThatThrownBy(() -> store.read(name)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("공개 사진 폴더와 겹치는 자리로는 서버가 켜지지 않는다")
    void neverPublic() {
        Path open = dir.resolve("media");
        for (Path p : List.of(open, open.resolve("merge"), dir))
            assertThatThrownBy(() -> new MergeEvidenceStore(p.toString(), media(open), cipher)).isInstanceOf(IllegalStateException.class);
    }
}
