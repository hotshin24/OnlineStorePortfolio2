package com.shop.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 서버 바깥에서 잰 디스크, Docker, 백업 상태 (저장 용량 관제). tools/ops_storage/collect.py가 적은 정해진 파일 하나만 읽는다. 서버에 Docker나 파일 시스템 권한을 주지 않으려는 것이다.
 * 파일 안의 글은 그대로 내보내지 않는다: 아는 칸만, 정한 모양일 때만 옮긴다. 경로와 볼륨 이름은 읽지 않는다.
 * 파일이 없거나 깨졌거나 오래됐으면 state로 알린다. 옛 값을 지금 값처럼 보이는 것이 가장 위험하다.
 */
@Component
public class StorageOutside {

    private static final Logger log = LoggerFactory.getLogger(StorageOutside.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long MAX_BYTES = 1_000_000;
    private static final int VERSION = 1, MAX_ITEMS = 1000;   // 날마다 복사해도 몇 해치. 파일 크기 한도가 먼저 막는다
    /** 수집은 1시간마다. 세 번을 거르면 멈춘 것으로 본다 */
    static final Duration OLD = Duration.ofHours(3);

    /** OFF 파일을 정하지 않음, MISSING 파일이 없음, BROKEN 읽을 수 없거나 모르는 모양, OUTDATED 오래됨, OK */
    public enum State { OFF, MISSING, BROKEN, OUTDATED, OK }

    /** @param code INTERNAL, EXTERNAL. available이 false면 디스크가 빠져 있어 잴 수 없었다. 크기는 null */
    public record Disk(String code, boolean available, Long totalBytes, Long freeBytes) {}

    /** 이름은 받지 않는다. type은 IMAGES, CONTAINERS, VOLUMES, BUILD_CACHE. reclaimable은 안 쓰는 것의 크기이고 지워도 된다는 뜻이 아니다 */
    public record Docker(String type, long count, long bytes, long reclaimableBytes) {}

    /** @param available false면 "백업 없음"이 아니라 "확인할 수 없음" */
    public record Place(String name, boolean available, int unfinishedCnt) {}

    /**
     * @param db 어느 DB의 복사본인가. 백업의 나이와 없음은 DB마다 따로 본다
     * @param kind VOLUME_COPY, DUMP. 방법이 달라 크기를 서로 견주지 않는다
     * @param restoreResult PASSED, FAILED, NOT_VERIFIED(복원해 보지 않음), UNREADABLE. PASSED는 켜지고 표가 읽히고 외래 키가 맞았다는 뜻이다
     * @param ledgerMismatchRows 그 자료의 재고와 원장이 다른 행. 복원의 성패가 아니다. 재지 않았으면 null
     */
    public record Copy(String name, String db, String place, String kind, LocalDateTime copiedAt, long bytes, boolean checksumSaved, String restoreResult, LocalDateTime restoreTestedAt, Long ledgerMismatchRows) {}

    /** DB 폴더의 파일 크기 합 (바이트). 표의 논리 크기와 다르다. available이 false면 DB 컨테이너가 꺼져 있거나 읽지 못한 것이고 크기는 null. system은 어느 갈래에도 들지 않는 나머지까지 모두 */
    public record Files(String db, boolean available, Long tables, Long binlog, Long redo, Long undo, Long temp, Long system) {}

    /**
     * 항목마다 마지막으로 잰 때와 재지 못하기 시작한 때. 수집기가 앞의 파일에서 이어받아 적는다
     * @param lastOkAt 한 번도 재지 못했으면 null @param failedSince 지금 재고 있으면 null
     */
    public record Health(String kind, String name, LocalDateTime lastOkAt, LocalDateTime failedSince) {}

    /** 값은 collectedAt의 것이다. disks, docker, files, places가 null이면 이번에 재지 못한 것이고 비었다는 뜻이 아니다 */
    public record View(State state, LocalDateTime collectedAt, List<Disk> disks, List<Docker> docker, List<Files> files, List<Place> places, List<Copy> copies, List<Health> health) {
        static View none(State s) { return new View(s, null, null, null, null, null, null, null); }
    }

    private final Path file;
    private final Clock clock;

    public StorageOutside(@Value("${SHOP_OPS_STORAGE_FILE:}") String file, Clock clock) {
        this.file = file.isBlank() ? null : Path.of(file);
        this.clock = clock;
    }

    public View read() {
        if (file == null) return View.none(State.OFF);
        try {
            if (!java.nio.file.Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return View.none(State.MISSING);
            if (java.nio.file.Files.size(file) > MAX_BYTES) return View.none(State.BROKEN);
            return parse(java.nio.file.Files.readString(file));
        } catch (NoSuchFileException e) {
            return View.none(State.MISSING);
        } catch (IOException e) {
            log.warn("저장 공간 수집 파일을 읽지 못함: {}", e.getClass().getSimpleName());
            return View.none(State.BROKEN);
        }
    }

    View parse(String text) {
        try {
            JsonNode n = JSON.readTree(text);
            LocalDateTime at = time(n, "collectedAt"), now = LocalDateTime.now(clock);
            if (n.path("version").asInt(0) != VERSION || at == null || at.isAfter(now.plusMinutes(5))) return View.none(State.BROKEN);
            List<Disk> disks = list(n, "disks", d -> new Disk(code(d, "code", "INTERNAL|EXTERNAL"), bool(d, "available"), bool(d, "available") ? size(d, "totalBytes") : null, bool(d, "available") ? size(d, "freeBytes") : null));
            List<Docker> docker = list(n, "docker", d -> new Docker(code(d, "type", "IMAGES|CONTAINERS|VOLUMES|BUILD_CACHE"), size(d, "count"), size(d, "bytes"), size(d, "reclaimableBytes")));
            List<Files> files = list(n, "files", f -> {
                boolean on = bool(f, "available");
                return new Files(name(f, "db"), on, on ? size(f, "tables") : null, on ? size(f, "binlog") : null, on ? size(f, "redo") : null, on ? size(f, "undo") : null, on ? size(f, "temp") : null, on ? size(f, "system") : null);
            });
            JsonNode b = n.path("backup");
            boolean known = b.path("version").asInt(0) == VERSION;
            List<Place> places = known ? list(b, "places", p -> new Place(name(p, "name"), bool(p, "available"), (int) size(p, "unfinishedCnt"))) : null;
            List<Copy> copies = known ? list(b, "copies", c -> {
                JsonNode r = c.path("restore");
                return new Copy(name(c, "name"), name(c, "db"), name(c, "place"), code(c, "kind", "VOLUME_COPY|DUMP"), must(time(c, "copiedAt")), size(c, "bytes"), bool(c, "checksumSaved"),
                        code(r, "result", "PASSED|FAILED|NOT_VERIFIED|UNREADABLE"), time(r, "testedAt"), r.path("ledgerMismatchRows").isIntegralNumber() ? r.path("ledgerMismatchRows").asLong() : null);
            }) : null;
            return new View(at.plus(OLD).isBefore(now) ? State.OUTDATED : State.OK, at, disks, docker, files, places, copies,
                    list(n, "health", h -> new Health(code(h, "kind", "DISK|DOCKER|FILES|PLACE"), name(h, "name"), time(h, "lastOkAt"), time(h, "failedSince"))));
        } catch (JacksonException | IllegalArgumentException e) {
            return View.none(State.BROKEN);
        }
    }

    /** 칸이 없거나 null이면 "재지 못함"이라 null. 빈 목록과 다르다 */
    private static <T> List<T> list(JsonNode n, String key, java.util.function.Function<JsonNode, T> f) {
        JsonNode a = n.path(key);
        if (a.isMissingNode() || a.isNull()) return null;
        if (!a.isArray() || a.size() > MAX_ITEMS) throw new IllegalArgumentException(key);
        List<T> out = new ArrayList<>();
        for (JsonNode x : a) out.add(f.apply(x));
        return out;
    }

    private static <T> T must(T v) {
        if (v == null) throw new IllegalArgumentException();
        return v;
    }

    private static long size(JsonNode n, String key) {
        JsonNode v = n.path(key);
        if (!v.isIntegralNumber() || v.asLong() < 0) throw new IllegalArgumentException(key);
        return v.asLong();
    }

    private static boolean bool(JsonNode n, String key) {
        if (!n.path(key).isBoolean()) throw new IllegalArgumentException(key);
        return n.path(key).asBoolean();
    }

    private static String code(JsonNode n, String key, String allowed) {
        String s = n.path(key).isString() ? n.path(key).asString() : "";
        if (!s.matches(allowed)) throw new IllegalArgumentException(key);
        return s;
    }

    /** 폴더와 복사본의 이름. 경로가 섞여 들어오지 못하게 빗금을 받지 않는다 */
    private static String name(JsonNode n, String key) {
        String s = n.path(key).isString() ? n.path(key).asString() : "";
        if (!s.matches("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} _.-]{0,79}")) throw new IllegalArgumentException(key);
        return s;
    }

    private static LocalDateTime time(JsonNode n, String key) {
        JsonNode v = n.path(key);
        if (v.isMissingNode() || v.isNull()) return null;
        try {
            return OffsetDateTime.parse(v.asString()).atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDateTime().withNano(0);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(key);
        }
    }
}
