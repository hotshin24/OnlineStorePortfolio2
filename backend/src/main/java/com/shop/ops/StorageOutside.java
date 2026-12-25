package com.shop.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
 * 파일이 없거나 깨졌거나 오래됐으면 state로 알린다. 옛 값을 지금 값처럼 보이는 것이 가장 위험하므로, OK가 아니면 값을 비우고 마지막으로 잰 때만 남긴다.
 * 홈서버의 파일(통합인프라_관제_설계.md 2장)은 25번의 가져오기가 맥에 적어 둔 것이다. 서버는 홈서버에 닿지 않고 주소와 키를 모른다. 기본은 꺼짐.
 */
@Component
public class StorageOutside {

    private static final Logger log = LoggerFactory.getLogger(StorageOutside.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long MAX_BYTES = 1_000_000;
    private static final int VERSION = 1, MAX_ITEMS = 1000;   // 날마다 복사해도 몇 해치. 파일 크기 한도가 먼저 막는다
    /** 수집은 1시간마다. 세 번을 거르면 멈춘 것으로 본다 */
    static final Duration OLD = Duration.ofHours(3);
    /** 세션 폴더는 8시간마다 잰다. 세 번을 거르면 모름 */
    static final Duration SESSIONS_OLD = Duration.ofHours(24);

    /** OFF 파일을 정하지 않음, MISSING 파일이 없음, BROKEN 읽을 수 없거나 모르는 모양, OUTDATED 오래됨, DISCONNECTED 홈서버에 닿지 못함(가져오기는 돌고 있음), OK */
    public enum State { OFF, MISSING, BROKEN, OUTDATED, DISCONNECTED, OK }

    /** @param code INTERNAL, EXTERNAL, 홈서버는 HOME_C, HOME_D. available이 false면 디스크가 빠져 있어 잴 수 없었다. 크기는 null */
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

    /**
     * 가상 디스크. 디스크의 쓴 양에 이미 들어 있으므로 더하지 않는다
     * @param fileBytes 파일의 길이 (물리 크기). 재지 않으면 null @param usedBytes 그 안에서 쓴 양. 재지 않으면 null
     */
    public record VirtualDisk(String code, String disk, boolean available, Long fileBytes, Long usedBytes) {}

    /** 세션 작업 폴더의 크기. 매시가 아니라 8시간에 한 번 재므로 잰 때가 따로 있다 @param items null이면 모름(재지 않았거나 하루를 넘김) */
    public record Sessions(LocalDateTime measuredAt, List<SessionSize> items) {}

    /** @param bytes 재지 못했으면 null. 복제한 파일을 겹쳐 세므로 합계는 실제보다 클 수 있다 */
    public record SessionSize(int session, Long bytes) {}

    /** 홈서버 연결. @param failure 정한 코드만. 오류 글과 주소는 받지 않는다 */
    public record Connection(LocalDateTime triedAt, boolean ok, String failure, LocalDateTime failedSince, LocalDateTime lastOkAt) {}

    /** 값은 collectedAt의 것이다. disks, docker, files, places가 null이면 모르는 것이고 비었다는 뜻이 아니다 @param connection 홈서버만 */
    public record View(State state, LocalDateTime collectedAt, List<Disk> disks, List<Docker> docker, List<Files> files, List<Place> places, List<Copy> copies, List<Health> health,
                       List<VirtualDisk> virtualDisks, Connection connection, Sessions sessions) {
        static View none(State s) { return new View(s, null, null, null, null, null, null, null, null, null, null); }

        /** 지금 값이라고 할 수 없을 때: 값은 비우고 마지막으로 잰 때와 연결 상태만 남긴다 */
        View unknown(State s) { return new View(s, collectedAt, null, null, null, null, null, health, null, connection, sessions == null ? null : new Sessions(sessions.measuredAt(), null)); }
    }

    private final Path file, homeFile;
    private final Clock clock;

    @Autowired
    public StorageOutside(@Value("${SHOP_OPS_STORAGE_FILE:}") String file, @Value("${SHOP_OPS_STORAGE_HOME_FILE:}") String homeFile, Clock clock) {
        this.file = file.isBlank() ? null : Path.of(file);
        this.homeFile = homeFile.isBlank() ? null : Path.of(homeFile);
        this.clock = clock;
    }

    StorageOutside(String file, Clock clock) { this(file, "", clock); }

    public View read() { return read(file, false); }

    /** 홈서버. 파일을 정하지 않았으면 OFF */
    public View readHome() { return read(homeFile, true); }

    public boolean homeOn() { return homeFile != null; }

    private View read(Path file, boolean home) {
        if (file == null) return View.none(State.OFF);
        try {
            if (!java.nio.file.Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return View.none(State.MISSING);
            if (java.nio.file.Files.size(file) > MAX_BYTES) return View.none(State.BROKEN);
            return parse(java.nio.file.Files.readString(file), home);
        } catch (NoSuchFileException e) {
            return View.none(State.MISSING);
        } catch (IOException e) {
            log.warn("저장 공간 수집 파일을 읽지 못함: {}", e.getClass().getSimpleName());
            return View.none(State.BROKEN);
        }
    }

    View parse(String text) { return parse(text, false); }

    View parse(String text, boolean home) {
        try {
            JsonNode n = JSON.readTree(text);
            LocalDateTime at = time(n, "collectedAt"), now = LocalDateTime.now(clock);
            Connection link = home ? connection(n.path("connection")) : null;   // 한 번도 닿지 못했으면 잰 때가 없다
            if (n.path("version").asInt(0) != VERSION || at == null && (link == null || link.ok()) || at != null && at.isAfter(now.plusMinutes(5)) || link != null && link.triedAt().isAfter(now.plusMinutes(5))) return View.none(State.BROKEN);
            String diskCode = home ? "HOME_C|HOME_D" : "INTERNAL|EXTERNAL";
            List<Disk> disks = list(n, "disks", d -> new Disk(code(d, "code", diskCode), bool(d, "available"), bool(d, "available") ? size(d, "totalBytes") : null, bool(d, "available") ? size(d, "freeBytes") : null));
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
            List<VirtualDisk> virtual = list(n, "virtualDisks", v -> new VirtualDisk(code(v, "code", home ? "DOCKER|WSL_UBUNTU|WSL_SWAP" : "DOCKER"), code(v, "disk", diskCode), bool(v, "available"), maybe(v, "fileBytes"), maybe(v, "usedBytes")));
            View v = new View(State.OK, at, disks, docker, files, places, copies, list(n, "health", h -> new Health(code(h, "kind", "DISK|DOCKER|FILES|PLACE"), name(h, "name"), time(h, "lastOkAt"), time(h, "failedSince"))), virtual, link, home ? null : sessions(n.path("sessions"), now));
            // 가져오기 자체가 멈춘 것(triedAt이 오래됨)과 홈서버에 닿지 못한 것을 나눈다
            if (link != null && link.triedAt().plus(OLD).isBefore(now)) return v.unknown(State.OUTDATED);
            if (link != null && !link.ok()) return v.unknown(State.DISCONNECTED);
            return at.plus(OLD).isBefore(now) ? v.unknown(State.OUTDATED) : v;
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

    private static Sessions sessions(JsonNode n, LocalDateTime now) {
        if (n.isMissingNode() || n.isNull()) return null;
        LocalDateTime at = must(time(n, "measuredAt"));
        List<SessionSize> l = must(list(n, "items", x -> {
            long no = size(x, "session");
            if (no < 1 || no > 999) throw new IllegalArgumentException("session");
            return new SessionSize((int) no, maybe(x, "bytes"));
        }));
        return new Sessions(at, at.plus(SESSIONS_OLD).isBefore(now) ? null : l);
    }

    private static Connection connection(JsonNode n) {
        boolean ok = bool(n, "ok");
        return new Connection(must(time(n, "triedAt")), ok, ok ? null : code(n, "failure", "NETWORK_OFF|UNREACHABLE|AUTH|TIMEOUT|COMMAND|BAD_OUTPUT"), ok ? null : time(n, "failedSince"), time(n, "lastOkAt"));
    }

    /** 재지 못한 크기는 null. 0으로 바꾸지 않는다 */
    private static Long maybe(JsonNode n, String key) { return n.path(key).isMissingNode() || n.path(key).isNull() ? null : size(n, key); }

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
