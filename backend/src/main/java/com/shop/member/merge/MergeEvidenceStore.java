package com.shop.member.merge;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 계정 병합 증빙 서류의 비공개 저장소 (C-338 A). 서버가 지은 이름으로 암호화해 두고, DB에는 그 이름만 적는다.
 * 상품 사진 폴더(/media)와 겹치면 서버가 켜지지 않는다. 폴더를 통째로 가져가도 키가 없으면 읽을 수 없다.
 * <p>주민등록번호를 가렸는지는 사람이 본다. 여기서는 글자로 남아 있는 번호만 막을 수 있고, 사진이나 압축된 PDF 속의 번호는 찾지 못한다.</p>
 */
@Component
public class MergeEvidenceStore {

    public enum Type {
        PDF("application/pdf"), JPEG("image/jpeg"), PNG("image/png");
        public final String contentType;
        Type(String contentType) { this.contentType = contentType; }
    }

    /** @param sha256 암호화하기 전 내용의 해시. 요청할 때와 승인할 때 같은 파일인지 견준다 */
    public record Saved(String name, byte[] sha256) {}
    public record Document(Type type, byte[] bytes, byte[] sha256) {}

    static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final Pattern NAME = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.enc");
    private static final Pattern RESIDENT_NO = Pattern.compile("(?<![0-9])[0-9]{2}(0[1-9]|1[0-2])(0[1-9]|[12][0-9]|3[01])[ -]?[1-8][0-9]{6}(?![0-9])");

    private final Path root;
    private final FieldCipher cipher;

    public MergeEvidenceStore(@Value("${shop.member.merge.evidence-root:./build/private/merge-evidence}") String root, MediaProperties media, FieldCipher cipher) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.cipher = cipher;
        Path open = Path.of(media.root()).toAbsolutePath().normalize();
        if (this.root.startsWith(open) || open.startsWith(this.root)) throw new IllegalStateException("병합 증빙 폴더가 공개 사진 폴더와 겹칩니다. shop.member.merge.evidence-root를 바꿔 주세요.");
    }

    /** @param masked 올린 관리자가 주민등록번호 뒷자리가 가려진 것을 눈으로 확인했다 */
    public Saved save(byte[] plain, boolean masked) {
        if (!masked) throw invalid("주민등록번호 뒷자리를 가린 서류만 받을 수 있습니다. 가린 서류를 다시 받아 주세요.");
        if (plain == null || plain.length == 0 || plain.length > MAX_BYTES) throw invalid("10MB까지의 파일을 올려 주세요.");
        if (typeOf(plain) == null) throw invalid("PDF, JPG, PNG 파일만 올릴 수 있습니다.");
        if (RESIDENT_NO.matcher(new String(plain, StandardCharsets.ISO_8859_1)).find()) throw invalid("가리지 않은 주민등록번호가 있습니다. 가린 서류를 다시 받아 주세요.");
        String name = UUID.randomUUID() + ".enc";
        try {
            Files.createDirectories(root);
            Path file = root.resolve(name);
            Files.write(file, cipher.encrypt(plain), StandardOpenOption.CREATE_NEW);
            if (Files.getFileStore(file).supportsFileAttributeView("posix")) Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (IOException e) {
            throw new UncheckedIOException("증빙 파일을 저장하지 못함", e);
        }
        return new Saved(name, sha256(plain));
    }

    /** 이미 지웠으면 비어 있다. 부르는 쪽이 권한을 확인하고 연 기록을 먼저 남긴다 */
    public Optional<Document> read(String name) {
        try {
            byte[] plain = cipher.decrypt(Files.readAllBytes(file(name)));
            return Optional.of(new Document(typeOf(plain), plain, sha256(plain)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("증빙 파일을 읽지 못함", e);
        }
    }

    /** 여러 번 불러도 된다. 지우지 못하면 예외라 부르는 쪽이 "지움"으로 적지 않는다 */
    public void delete(String name) {
        try {
            Files.deleteIfExists(file(name));
        } catch (IOException e) {
            throw new UncheckedIOException("증빙 파일을 지우지 못함", e);
        }
    }

    /** 저장한 지 한 시간이 지난 파일 이름. 신청을 적기 전에 서버가 꺼져 주인이 없어진 파일을 찾는다 */
    public List<String> oldNames() {
        if (!Files.isDirectory(root)) return List.of();
        FileTime before = FileTime.from(Instant.now().minus(Duration.ofHours(1)));
        try (Stream<Path> files = Files.list(root)) {
            List<String> out = new ArrayList<>();
            for (Path f : (Iterable<Path>) files::iterator)
                if (NAME.matcher(f.getFileName().toString()).matches() && Files.getLastModifiedTime(f).compareTo(before) < 0) out.add(f.getFileName().toString());
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException("증빙 폴더를 읽지 못함", e);
        }
    }

    /** 서버가 지은 이름만 받는다. "../"나 다른 폴더를 가리키는 값은 파일을 찾아보지도 않는다 */
    private Path file(String name) {
        if (name == null || !NAME.matcher(name).matches()) throw new IllegalArgumentException("증빙 파일 이름이 아님");
        return root.resolve(name);
    }

    /** 이름이나 브라우저가 말한 종류가 아니라 내용의 첫 글자로 본다 */
    private static Type typeOf(byte[] b) {
        if (starts(b, '%', 'P', 'D', 'F', '-')) return Type.PDF;
        if (starts(b, 0xFF, 0xD8, 0xFF)) return Type.JPEG;
        if (starts(b, 0x89, 'P', 'N', 'G', 13, 10, 26, 10)) return Type.PNG;
        return null;
    }

    private static boolean starts(byte[] b, int... head) {
        if (b.length < head.length) return false;
        for (int i = 0; i < head.length; i++) if ((b[i] & 0xFF) != head[i]) return false;
        return true;
    }

    private static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BusinessException invalid(String why) { return new BusinessException(ErrorCode.MERGE_EVIDENCE_INVALID, why); }
}
