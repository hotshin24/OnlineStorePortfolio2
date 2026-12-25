package com.shop.ops;

import com.shop.ops.StorageAlarm.Alarm;
import com.shop.ops.StorageAlarm.Day;
import com.shop.ops.StorageAlarm.Guess;
import com.shop.ops.StorageAlarm.Kind;
import com.shop.ops.StorageAlarm.Level;
import com.shop.ops.StorageAlarm.Limits;
import com.shop.ops.StorageOutside.State;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 저장 용량 관제: 경보 판정, 바깥 수집 파일, 도메인 합계 (DB와 Docker 없이). 기준값은 시험용이고 정해진 값이 아니다 */
class StorageTest {

    private static final Limits L = new Limits(20.0, 10.0, 30, 7, Duration.ofDays(2), Map.of());
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 25, 2, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul"));
    private static final String FILE = """
            {"version":1,"collectedAt":"2026-12-25T01:30:00+09:00",
             "disks":[{"code":"INTERNAL","available":true,"totalBytes":1000,"freeBytes":500},{"code":"EXTERNAL","available":true,"totalBytes":1000,"freeBytes":50}],
             "files":[{"db":"shop-mysql","available":true,"tables":55,"binlog":14,"redo":104,"undo":33,"temp":12,"system":72},{"db":"off","available":false}],
             "docker":[{"type":"VOLUMES","count":25,"bytes":40800,"reclaimableBytes":2800}],
             "backup":{"version":1,"places":[{"name":"db_archive","available":true,"unfinishedCnt":0}],
              "copies":[{"name":"shop-scale_2026-12-24","db":"shop-scale","place":"db_archive","kind":"VOLUME_COPY","copiedAt":"2026-12-24T20:00:00+09:00","bytes":44300,"checksumSaved":true,"restore":{"result":"PASSED","testedAt":"2026-12-24T22:00:00+09:00","ledgerMismatchRows":0}},
                        {"name":"perf5","db":"perf5-work","place":"db_archive","kind":"DUMP","copiedAt":"2026-12-24T21:00:00+09:00","bytes":300,"checksumSaved":false,"restore":{"result":"NOT_VERIFIED"}}]}}""";

    /** days(…)의 마지막 날(12-08)과 같은 날 */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

    @TempDir Path dir;

    private static List<Day> days(long... used) { return IntStream.range(0, used.length).filter(i -> used[i] >= 0).mapToObj(i -> new Day(LocalDate.of(2026, 12, 1).plusDays(i), used[i])).toList(); }

    private static StorageOutside.View parse(String s) { return new StorageOutside("", CLOCK).parse(s); }

    private static List<Alarm> alarms(String s) { return StorageAlarm.outside(parse(s), Map.of(), List.of(), NOW, L); }

    @Test
    @DisplayName("S1 남은 비율: 기준보다 많으면 없음, 같거나 적으면 경보. 기준을 정하지 않았으면 판정하지 않는다")
    void freePct() {
        assertThat(StorageAlarm.disk("INTERNAL", 1000L, 201L, null, L)).isEmpty();
        assertThat(StorageAlarm.disk("INTERNAL", 1000L, 200L, null, L)).containsExactly(new Alarm(Kind.DISK_FREE, Level.WARN, "INTERNAL", 20.0));
        assertThat(StorageAlarm.disk("INTERNAL", 1000L, 100L, null, L)).containsExactly(new Alarm(Kind.DISK_FREE, Level.DANGER, "INTERNAL", 10.0));
        assertThat(StorageAlarm.disk("INTERNAL", 1000L, 1L, null, Limits.UNDECIDED)).isEmpty();
        assertThat(StorageAlarm.disk("INTERNAL", null, null, null, L)).extracting(Alarm::level).containsExactly(Level.UNKNOWN);
    }

    private static final long GIB = 1L << 30;

    @Test
    @DisplayName("S1-1~5 절대 여유 공간: 비율과 따로 보고 하나라도 걸리면 가장 심한 쪽. 내장만 20GiB, 외장은 기준이 없어 비율만")
    void freeBytes() {
        Limits d = Limits.DECIDED;
        // 100GiB 가운데 20GiB: 비율(20%)은 주의, 절대 기준은 위험. 딱 같아도 걸리고 1바이트 많으면 비율만
        var both = StorageAlarm.disk("INTERNAL", 100 * GIB, 20 * GIB, null, d);
        assertThat(both).containsExactly(new Alarm(Kind.DISK_FREE, Level.WARN, "INTERNAL", 20.0), new Alarm(Kind.DISK_FREE_BYTES, Level.DANGER, "INTERNAL", (double) (20 * GIB)));
        assertThat(StorageAlarm.worst(both)).isEqualTo(Level.DANGER);
        assertThat(StorageAlarm.disk("INTERNAL", 100 * GIB, 20 * GIB + 1, null, d)).extracting(Alarm::kind).containsExactly(Kind.DISK_FREE);
        // 작은 디스크: 비율은 정상(25%)인데 절대 기준만
        assertThat(StorageAlarm.disk("INTERNAL", 80 * GIB, 20 * GIB, null, d)).extracting(Alarm::kind, Alarm::level).containsExactly(org.assertj.core.groups.Tuple.tuple(Kind.DISK_FREE_BYTES, Level.DANGER));
        // 큰 디스크: 45GiB가 남아도 비율로는 위험
        assertThat(StorageAlarm.disk("INTERNAL", 494 * GIB, 45 * GIB, null, d)).extracting(Alarm::kind, Alarm::level).containsExactly(org.assertj.core.groups.Tuple.tuple(Kind.DISK_FREE, Level.DANGER));
        assertThat(StorageAlarm.disk("EXTERNAL", 80 * GIB, 20 * GIB, null, d)).as("외장은 절대 기준 없음").isEmpty();
        assertThat(StorageAlarm.disk("EXTERNAL", 100 * GIB, 30 * GIB, new StorageAlarm.Forecast(Guess.DAYS, 7L, 1L, 8), d)).extracting(Alarm::kind, Alarm::level).containsExactly(org.assertj.core.groups.Tuple.tuple(Kind.DISK_DAYS, Level.DANGER));
        assertThat(StorageAlarm.worst(List.of())).isNull();
        assertThat(StorageAlert.text(both.get(1))).isEqualTo("위험: 내장 디스크 남은 공간 20.0GiB");
    }

    @Test
    @DisplayName("파일 크기: DB마다 갈래 여섯. 꺼진 DB는 0이 아니라 null, 옛 수집기 파일이라 칸이 없으면 재지 못함")
    void files() {
        assertThat(parse(FILE).files()).containsExactly(new StorageOutside.Files("shop-mysql", true, 55L, 14L, 104L, 33L, 12L, 72L), new StorageOutside.Files("off", false, null, null, null, null, null, null));
        assertThat(parse(FILE.replaceFirst("(?s)\"files\":\\[.*?],", "")).files()).isNull();
        assertThat(parse(FILE.replace("\"redo\":104", "\"redo\":-1")).state()).isEqualTo(State.BROKEN);
    }

    @Test
    @DisplayName("수집 상태: 항목마다 마지막으로 잰 때와 언제부터 못 쟀는지. 칸이 없는 옛 파일은 null")
    void health() {
        assertThat(parse(FILE).health()).isNull();
        String h = FILE.replaceFirst("\\{\"version\":1,", "{\"version\":1,\"health\":[{\"kind\":\"DISK\",\"name\":\"INTERNAL\",\"lastOkAt\":\"2026-12-25T01:30:00+09:00\",\"failedSince\":null},{\"kind\":\"PLACE\",\"name\":\"시연DB\",\"lastOkAt\":null,\"failedSince\":\"2026-12-24T22:05:00+09:00\"}],");
        assertThat(parse(h).health()).containsExactly(new StorageOutside.Health("DISK", "INTERNAL", LocalDateTime.of(2026, 12, 25, 1, 30), null), new StorageOutside.Health("PLACE", "시연DB", null, LocalDateTime.of(2026, 12, 24, 22, 5)));
        assertThat(parse(h.replace("시연DB", "/Users/kim")).state()).isEqualTo(State.BROKEN);
    }

    private static Map<String, Object> record(String date, String domains, String disks) {
        Map<String, Object> m = new java.util.HashMap<>(Map.of("baseDt", java.sql.Date.valueOf(date)));
        m.put("domains", domains);
        m.put("disks", disks);
        return m;
    }

    @Test
    @DisplayName("하루 기록: 빠진 날은 줄이 없고, 재실행은 앞의 값을 잃지 않고, 최근 31일 앞은 달마다 마지막 기록만, 디스크의 기록이 예측으로 이어진다")
    void history() {
        String dom = "[{\"domain\":\"ORDER\",\"bytes\":%d},{\"domain\":\"AI\",\"bytes\":5}]", disk = "[{\"code\":\"INTERNAL\",\"usedBytes\":%d}]";
        List<Map<String, Object>> rows = new java.util.ArrayList<>(List.of(record("2026-10-30", dom.formatted(1), null), record("2026-10-31", dom.formatted(2), null), record("2026-11-05", dom.formatted(3), null)));
        for (int d = 1; d <= 8; d++) if (d != 4) rows.add(record("2026-12-0" + d, dom.formatted(100 + d), disk.formatted(100 + d * 10)));
        rows.add(record("2026-12-08", null, disk.formatted(180)));   // 다시 돌렸는데 DB를 읽지 못함
        rows.add(record("2026-12-07", "깨진 글", null));
        var all = StorageHistory.read(rows);
        assertThat(all).hasSize(10);
        assertThat(all.getLast().totalBytes()).isEqualTo(113);
        var shown = StorageHistory.shown(all, TODAY);
        assertThat(shown).extracting(m -> m.get("date").toString()).startsWith("2026-10-31", "2026-11-05", "2026-12-01").doesNotContain("2026-10-30", "2026-12-04").hasSize(9);
        assertThat(shown.getFirst()).containsEntry("daily", false).containsEntry("totalBytes", 7L);
        assertThat(StorageAlarm.forecast(StorageHistory.used(all, "INTERNAL"), 100, TODAY)).isEqualTo(new StorageAlarm.Forecast(Guess.DAYS, 10L, 10L, 7));
        assertThat(StorageHistory.used(all, "EXTERNAL")).isEmpty();
        // 앞 실행은 내장과 외장, 다시 돌린 것은 외장이 빠짐: 외장의 앞 값이 남는다
        var twice = StorageHistory.read(List.of(record("2026-12-08", null, "[{\"code\":\"INTERNAL\",\"usedBytes\":1},{\"code\":\"EXTERNAL\",\"usedBytes\":7}]"), record("2026-12-08", null, disk.formatted(2))));
        assertThat(twice.getFirst().diskUsed()).isEqualTo(Map.of("INTERNAL", 2L, "EXTERNAL", 7L));
        assertThat(StorageAlert.key(52, new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, "가".repeat(80), null), Level.UNKNOWN, NOW, Long.MAX_VALUE).length()).as("발송 키 칸 200자").isLessThanOrEqualTo(200);
        assertThat(StorageAlarm.outside(parse(FILE), Map.of("EXTERNAL", new StorageAlarm.Forecast(Guess.DAYS, 5L, 1L, 8)), List.of(), NOW, L)).contains(new Alarm(Kind.DISK_DAYS, Level.DANGER, "EXTERNAL", 5.0));
    }

    @Test
    @DisplayName("S2 외장만 모자라면 외장의 이름만 나온다. 빠진 디스크는 모자람이 아니라 확인할 수 없음")
    void oneDisk() {
        assertThat(alarms(FILE)).filteredOn(a -> a.kind() == Kind.DISK_FREE).containsExactly(new Alarm(Kind.DISK_FREE, Level.DANGER, "EXTERNAL", 5.0));
        String gone = FILE.replace("\"EXTERNAL\",\"available\":true,\"totalBytes\":1000,\"freeBytes\":50", "\"EXTERNAL\",\"available\":false");
        assertThat(alarms(gone)).filteredOn(a -> "EXTERNAL".equals(a.target())).containsExactly(new Alarm(Kind.DISK_UNREADABLE, Level.UNKNOWN, "EXTERNAL", null));
        assertThat(alarms(FILE.replaceFirst("(?s)\"disks\":\\[.*?],", "\"disks\":null,"))).extracting(Alarm::kind).contains(Kind.DISK_UNREADABLE);
    }

    @Test
    @DisplayName("S4~S8 예측: 고르게 늘면 날수, 하루에 몰리면 급증, 며칠치뿐이면 자료 부족, 줄거나 그대로면 늘지 않음, 빠진 날은 0이 아니다")
    void forecast() {
        var even = StorageAlarm.forecast(days(100, 110, 120, 130, 140, 150, 160, 170), 100, TODAY);
        assertThat(even).isEqualTo(new StorageAlarm.Forecast(Guess.DAYS, 10L, 10L, 8));
        assertThat(StorageAlarm.disk("INTERNAL", 1000L, 500L, even, L)).containsExactly(new Alarm(Kind.DISK_DAYS, Level.WARN, "INTERNAL", 10.0));
        assertThat(StorageAlarm.forecast(days(100, 100, 100, 500, 500, 500, 500, 500), 100, TODAY).guess()).isEqualTo(Guess.JUMP);
        assertThat(StorageAlarm.forecast(days(100), 100, TODAY).guess()).isEqualTo(Guess.NO_DATA);
        assertThat(StorageAlarm.forecast(days(100, 200), 100, TODAY).guess()).isEqualTo(Guess.NO_DATA);
        assertThat(StorageAlarm.forecast(List.of(), 100, TODAY).guess()).isEqualTo(Guess.NO_DATA);
        assertThat(StorageAlarm.forecast(days(100, 100, 100, 100, 100, 100, 100, 100), 100, TODAY).guess()).isEqualTo(Guess.NOT_GROWING);
        assertThat(StorageAlarm.forecast(days(200, 190, 180, 170, 160, 150, 140, 130), 100, TODAY)).isEqualTo(new StorageAlarm.Forecast(Guess.NOT_GROWING, null, null, 8));
        assertThat(StorageAlarm.forecast(days(100, 110, -1, -1, 140, 150, 160, 170), 100, TODAY)).isEqualTo(new StorageAlarm.Forecast(Guess.DAYS, 10L, 10L, 6));
    }

    @Test
    @DisplayName("S8-1 기록이 빠진 사이에 크게 늘었으면 날짜를 말하지 않는다. 고르게 늘며 빠진 것이 절반 아래면 날수를 말한다")
    void forecastGap() {
        assertThat(StorageAlarm.forecast(days(100, 100, 100, 100, 500, 500, 500, 500), 100, TODAY).guess()).isEqualTo(Guess.JUMP);
        assertThat(StorageAlarm.forecast(days(100, 100, -1, -1, 500, 500, 500, 500), 100, TODAY)).isEqualTo(new StorageAlarm.Forecast(Guess.GAP, null, null, 6));
        assertThat(StorageAlarm.forecast(days(100, 100, 100, -1, -1, -1, 500, 500), 100, TODAY)).isEqualTo(new StorageAlarm.Forecast(Guess.GAP, null, null, 5));
        assertThat(StorageAlarm.forecast(days(100, 100, 100, -1, 500, 500, 500, 500), 100, TODAY).guess()).as("하루만 빠져도").isNotEqualTo(Guess.DAYS);
        assertThat(StorageAlarm.forecast(days(100, 110, 120, -1, 140, 150, 160, 170), 100, TODAY)).isEqualTo(new StorageAlarm.Forecast(Guess.DAYS, 10L, 10L, 7));
        assertThat(StorageAlarm.disk("INTERNAL", 1000L, 500L, StorageAlarm.forecast(days(100, 100, -1, -1, 500, 500, 500, 500), 100, TODAY), L)).as("날짜 경보도 없음").isEmpty();
    }

    @Test
    @DisplayName("S9~S13 백업: 오래됨, 복원해 보지 않음, 복원 실패는 다른 복사본의 통과가 가리지 않음, 폴더를 볼 수 없으면 '없음'이 아님, 모두 보았는데 없으면 '없음'")
    void backup() {
        assertThat(alarms(FILE)).extracting(Alarm::kind).contains(Kind.RESTORE_NOT_VERIFIED).doesNotContain(Kind.BACKUP_OLD, Kind.BACKUP_NONE, Kind.RESTORE_FAILED);
        String old = FILE.replace("2026-12-24T20", "2026-12-20T20").replace("2026-12-24T21", "2026-12-20T21");
        assertThat(alarms(old)).filteredOn(a -> a.kind() == Kind.BACKUP_OLD).extracting(Alarm::target).containsExactly("perf5-work", "shop-scale");
        for (String bad : List.of("FAILED", "UNREADABLE"))
            assertThat(alarms(FILE.replace("NOT_VERIFIED", bad))).contains(new Alarm(Kind.RESTORE_FAILED, Level.DANGER, "perf5", null));
        String away = old.replace("\"db_archive\",\"available\":true", "\"db_archive\",\"available\":false");
        assertThat(alarms(away)).extracting(Alarm::kind).contains(Kind.BACKUP_PLACE_UNREADABLE).doesNotContain(Kind.BACKUP_OLD);
        String none = FILE.replaceFirst("(?s)\"copies\":\\[.*]}}$", "\"copies\":[]}}");
        assertThat(alarms(none)).extracting(Alarm::kind).contains(Kind.BACKUP_NONE);
        assertThat(alarms(none.replace("\"db_archive\",\"available\":true", "\"db_archive\",\"available\":false"))).extracting(Alarm::kind).contains(Kind.BACKUP_PLACE_UNREADABLE).doesNotContain(Kind.BACKUP_NONE);
    }

    @Test
    @DisplayName("S7-1 요즘 빨라졌으면 긴 평균이 아니라 요즘 속도로, S7-2 기록이 끊겼으면 날짜를 말하지 않는다")
    void recentSpeed() {
        List<Day> d = new java.util.ArrayList<>();
        LocalDate end = LocalDate.of(2026, 12, 24);
        for (int i = 60; i >= 0; i--) d.add(new Day(end.minusDays(i), i >= 7 ? 1000 - i : 993 + (7 - i) * 10L));
        assertThat(StorageAlarm.forecast(d, 100, end)).extracting(StorageAlarm.Forecast::guess, StorageAlarm.Forecast::days, StorageAlarm.Forecast::bytesPerDay).containsExactly(Guess.DAYS, 10L, 10L);
        // 크게 지운 뒤 하루만 늘어난 것: 전체로는 줄었어도 급증이고, 날마다 는다고 말하지 않는다
        assertThat(StorageAlarm.forecast(days(1000, 1000, 1000, 500, 500, 500, 500, 700, 700, 700, 700), 100, LocalDate.of(2026, 12, 11)).guess()).isEqualTo(Guess.JUMP);
        assertThat(StorageAlarm.forecast(d, 100, end.plusDays(3)).guess()).isEqualTo(Guess.DAYS);
        assertThat(StorageAlarm.forecast(d, 100, end.plusDays(4)).guess()).isEqualTo(Guess.NO_DATA);
        assertThat(StorageAlarm.forecast(d, 100, end.plusDays(10)).guess()).isEqualTo(Guess.NO_DATA);
    }

    private static StorageOutside.Copy copy(String db, int daysAgo, String restore) { return new StorageOutside.Copy(db + "_" + daysAgo, db, "p", "DUMP", NOW.minusDays(daysAgo), 1, true, restore, null, null); }

    @Test
    @DisplayName("S13-1~3 백업은 DB마다: 다른 DB의 새 복사본이 가리지 않고, 있어야 할 DB의 것이 없으면 알리고, 복원 안 해 본 것은 가장 새것만, 멈춘 복사도 알린다")
    void backupByDb() {
        var here = List.of(new StorageOutside.Place("p", true, 0));
        var old = List.of(copy("a", 9, "PASSED"), copy("b", 0, "PASSED"));
        assertThat(StorageAlarm.backup(here, old, List.of("a", "b"), NOW, L)).containsExactly(new Alarm(Kind.BACKUP_OLD, Level.WARN, "a", 9.0));
        assertThat(StorageAlarm.backup(here, old, List.of("b", "c"), NOW, L)).contains(new Alarm(Kind.BACKUP_NONE, Level.DANGER, "c", null));
        assertThat(StorageAlarm.backup(List.of(new StorageOutside.Place("p", false, 0)), old, List.of("c"), NOW, L)).extracting(Alarm::kind).containsExactly(Kind.BACKUP_PLACE_UNREADABLE);
        assertThat(StorageAlarm.backup(here, List.of(copy("a", 0, "NOT_VERIFIED"), copy("a", 1, "NOT_VERIFIED"), copy("a", 2, "PASSED")), List.of(), NOW, L)).containsExactly(new Alarm(Kind.RESTORE_NOT_VERIFIED, Level.WARN, "a_0", null));
        assertThat(StorageAlarm.backup(here, List.of(copy("a", 0, "PASSED"), copy("a", 5, "FAILED")), List.of(), NOW, L)).containsExactly(new Alarm(Kind.RESTORE_FAILED, Level.DANGER, "a_5", null));
        assertThat(StorageAlarm.backup(List.of(new StorageOutside.Place("p", true, 2)), List.of(copy("a", 0, "PASSED")), List.of(), NOW, L)).containsExactly(new Alarm(Kind.BACKUP_UNFINISHED, Level.WARN, "p", 2.0));
    }

    @Test
    @DisplayName("S14 수집이 멈추면(오래됨, 없음, 깨짐, 모르는 판, 앞선 시각) 그 안의 값으로 아무것도 판정하지 않고 멈춤만 알린다")
    void stopped() throws Exception {
        String old = FILE.replace("2026-12-25T01:30", "2026-12-24T22:59");
        assertThat(parse(old).state()).isEqualTo(State.OUTDATED);
        assertThat(alarms(old)).extracting(Alarm::kind).containsExactly(Kind.COLLECT_STOPPED);
        for (String bad : List.of("", "{", "[]", FILE.substring(0, 200), FILE.replaceFirst("\"version\":1", "\"version\":2"), FILE.replace("2026-12-25T01:30", "2027-01-01T00:00"), FILE.replace("\"freeBytes\":500", "\"freeBytes\":-1"), FILE.replace("VOLUMES", "my-volume"))) {
            assertThat(parse(bad)).as(bad).isEqualTo(StorageOutside.View.none(State.BROKEN));
            assertThat(alarms(bad)).extracting(Alarm::kind).containsExactly(Kind.COLLECT_STOPPED);
        }
        assertThat(new StorageOutside(dir.resolve("none.json").toString(), CLOCK).read().state()).isEqualTo(State.MISSING);
        assertThat(new StorageOutside("", CLOCK).read().state()).isEqualTo(State.OFF);
        Path f = Files.writeString(dir.resolve("s.json"), FILE), link = Files.createSymbolicLink(dir.resolve("link.json"), f);
        assertThat(new StorageOutside(f.toString(), CLOCK).read().state()).isEqualTo(State.OK);
        assertThat(new StorageOutside(link.toString(), CLOCK).read().state()).isEqualTo(State.MISSING);
    }

    @Test
    @DisplayName("이름에 경로가 섞이면 받지 않는다. 시각은 한국 시각으로 읽는다")
    void names() {
        assertThat(parse(FILE.replace("\"name\":\"perf5\"", "\"name\":\"/Users/kim/perf5\"")).state()).isEqualTo(State.BROKEN);
        assertThat(parse(FILE.replace("\"name\":\"perf5\"", "\"name\":\"시연DB\"")).copies().get(1).name()).isEqualTo("시연DB");
        assertThat(parse(FILE.replace("2026-12-25T01:30:00+09:00", "2026-12-24T16:30:00Z")).collectedAt()).isEqualTo(LocalDateTime.of(2026, 12, 25, 1, 30));
    }

    @Test
    @DisplayName("도메인: 운영 기반은 안의 갈래까지 나누고, 모르는 접두어도 버리지 않아 합계가 표의 합과 같다")
    void domains() {
        assertThat(Map.of("ORD_ORDER", StorageDomain.ORDER, "SYS_AI_RUN", StorageDomain.AI, "SYS_CODE_GROUP", StorageDomain.CODE, "SYS_ADMIN_USER", StorageDomain.ADMIN, "SYS_ADMIN_ACTION_LOG", StorageDomain.SYSTEM,
                "SYS_BATCH_RUN", StorageDomain.BATCH, "SYS_STAT_DAILY_SALES", StorageDomain.STATISTICS, "flyway_schema_history", StorageDomain.OTHER, "ABC_NEW", StorageDomain.OTHER, "TEMP", StorageDomain.OTHER))
                .allSatisfy((t, d) -> assertThat(StorageDomain.of(t)).isEqualTo(d));
    }

    private static Map<String, Object> row(String name, long data, long index, Long rows) {
        Map<String, Object> m = new java.util.HashMap<>(Map.of("name", name, "dataBytes", data, "indexBytes", index, "freeBytes", 4L));
        m.put("estimatedRows", rows);
        return m;
    }

    @Test
    @DisplayName("화면이 몇 번 물어도 DB는 1시간에 한 번만 읽는다. 읽지 못하면 앞의 값과 그때를 남기고, 꺼져 있으면 읽지 않는다")
    @SuppressWarnings("unchecked")
    void service() {
        OpsMapper mapper = mock(OpsMapper.class);
        when(mapper.findTableSizes()).thenReturn(List.of(row("ORD_ORDER", 10, 20, 5L), row("ORD_ORDER_ITEM", 100, 0, null), row("SYS_AI_RUN", 1, 1, 1L)));
        when(mapper.findRetentionJobs(anyList())).thenReturn(List.of(Map.of("jobCd", "ORD_TEN_YEAR_PURGE", "lastStatus", "SUCCEEDED")));
        when(mapper.findPolicies(anyList())).thenReturn(List.of(Map.of("groupCd", "ORDER_POLICY", "codeCd", "EXPIRED_ORDER_RETENTION_PERIOD", "val", "30", "unit", "DAY")));
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        Instant[] at = {CLOCK.instant()};
        Clock moving = new Clock() {
            @Override public ZoneId getZone() { return CLOCK.getZone(); }
            @Override public Clock withZone(ZoneId z) { return this; }
            @Override public Instant instant() { return at[0]; }
        };
        StorageAlert alert = mock(StorageAlert.class);
        StorageService s = new StorageService(mapper, new OpsReader(tm, moving), new StorageOutside("", moving), alert, moving, false, List.of("shop-mysql", " "));
        s.ready();
        assertThat((Map<String, Object>) s.view().get("database")).containsEntry("readAt", null).doesNotContainKey("total");
        verify(mapper, times(0)).findTableSizes();

        assertThat(s.refresh()).isTrue();
        for (int i = 0; i < 20; i++) s.view();
        verify(mapper, times(1)).findTableSizes();
        Map<String, Object> db = (Map<String, Object>) s.view().get("database");
        assertThat((StorageService.Size) db.get("total")).isEqualTo(new StorageService.Size(null, null, 3, 111, 21, 132, 12, 6));
        assertThat((List<StorageService.Size>) db.get("domains")).extracting(StorageService.Size::domain, StorageService.Size::tableCnt, StorageService.Size::totalBytes)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(StorageDomain.ORDER, 2, 130L), org.assertj.core.groups.Tuple.tuple(StorageDomain.AI, 1, 2L));
        List<Map<String, Object>> rules = (List<Map<String, Object>>) s.view().get("retention");
        assertThat(rules.get(0)).containsEntry("table", "ORD_ORDER").containsEntry("periodValue", "30").containsEntry("periodUnit", "DAY").containsEntry("job", null);
        assertThat(rules.get(1).get("job")).isNotNull();
        assertThat(rules).filteredOn(r -> r.get("jobCd") == null).extracting(r -> r.get("table")).containsExactly("INV_STOCK_LEDGER");

        when(mapper.findTableSizes()).thenThrow(new org.springframework.dao.QueryTimeoutException("x"));
        at[0] = at[0].plus(Duration.ofHours(4));
        assertThat(s.refresh()).isFalse();
        Map<String, Object> after = (Map<String, Object>) s.view().get("database");
        assertThat(after).containsEntry("outdated", true).containsEntry("readAt", db.get("readAt")).containsEntry("failedAt", NOW.plusHours(4));
        assertThat(after.get("total")).isEqualTo(db.get("total"));

        // DB 오류가 아닌 예외에도 멈추지 않고, 다음에 다시 읽는다
        org.mockito.Mockito.doThrow(new IllegalStateException("x")).when(mapper).findTableSizes();
        assertThat(s.refresh()).isFalse();
        org.mockito.Mockito.doReturn(List.of(row("ORD_ORDER", 1, 1, 1L))).when(mapper).findTableSizes();
        assertThat(s.refresh()).isTrue();
        assertThat((Map<String, Object>) s.view().get("database")).containsEntry("failedAt", null).containsEntry("outdated", false);
        assertThat(s.tick()).isEqualTo(StorageService.EVERY);
        when(alert.send(anyList())).thenThrow(new IllegalStateException("x"));
        assertThat(s.tick()).as("알림이 실패해도 스레드는 이어지고 곧 다시 본다").isEqualTo(StorageService.RETRY);
    }

    // ---- 홈서버 (통합인프라_관제_설계.md)

    private static final String HOME = """
            {"version":1,"collectedAt":"2026-12-25T01:30:00+09:00",
             "connection":{"triedAt":"2026-12-25T01:30:05+09:00","ok":true,"failure":null,"failedSince":null,"lastOkAt":"2026-12-25T01:30:05+09:00"},
             "disks":[{"code":"HOME_C","available":true,"totalBytes":237000000000,"freeBytes":100000000000},{"code":"HOME_D","available":true,"totalBytes":1000,"freeBytes":800}],
             "virtualDisks":[{"code":"DOCKER","disk":"HOME_C","available":true,"fileBytes":10205790208},{"code":"WSL_SWAP","disk":"HOME_C","available":false,"fileBytes":null}],
             "docker":[{"type":"IMAGES","count":5,"bytes":2064,"reclaimableBytes":2064}],"backup":null}""";

    private static StorageOutside.View home(String s) { return new StorageOutside("", CLOCK).parse(s, true); }

    private static List<Alarm> homeAlarms(String s) { return StorageAlarm.home(home(s), Map.of(), NOW, Limits.DECIDED); }

    private static String free(long bytes) { return HOME.replace("\"freeBytes\":100000000000", "\"freeBytes\":" + bytes); }

    @Test
    @DisplayName("홈서버 파일: 맥북 파일과 서로 바꿔 읽지 않고, 모르는 코드와 주소가 섞인 이름은 깨짐, 아직 없는 저장소는 백업을 판정하지 않는다")
    void homeFile() {
        var v = home(HOME);
        assertThat(v.state()).isEqualTo(State.OK);
        assertThat(v.disks()).extracting(StorageOutside.Disk::code).containsExactly("HOME_C", "HOME_D");
        assertThat(v.virtualDisks()).containsExactly(new StorageOutside.VirtualDisk("DOCKER", "HOME_C", true, 10205790208L, null), new StorageOutside.VirtualDisk("WSL_SWAP", "HOME_C", false, null, null));
        assertThat(v.places()).isNull();
        assertThat(homeAlarms(HOME)).isEmpty();
        assertThat(parse(HOME).state()).isEqualTo(State.BROKEN);
        assertThat(home(FILE).state()).isEqualTo(State.BROKEN);
        for (String bad : List.of(HOME.replace("HOME_D", "HOME_E"), HOME.replace("\"triedAt\":\"2026-12-25T01:30:05+09:00\",", ""), HOME.replace("\"collectedAt\":\"2026-12-25T01:30:00+09:00\",", ""),
                HOME.replace("\"fileBytes\":10205790208", "\"fileBytes\":-1"), HOME.replace("\"ok\":true,\"failure\":null", "\"ok\":false,\"failure\":\"some error text\"")))
            assertThat(home(bad)).as(bad).isEqualTo(StorageOutside.View.none(State.BROKEN));
        assertThat(new StorageOutside("", CLOCK).readHome().state()).isEqualTo(State.OFF);
        assertThat(StorageAlarm.home(StorageOutside.View.none(State.OFF), Map.of(), NOW, L)).isEmpty();
    }

    @Test
    @DisplayName("끊김: 값은 비우고 마지막으로 잰 때만 남긴다. 잠깐이면 화면만, 3시간을 넘기면 알린다. 가져오기가 멈춘 것과 나눈다")
    void homeDisconnected() {
        String cut = HOME.replace("\"ok\":true,\"failure\":null,\"failedSince\":null", "\"ok\":false,\"failure\":\"NETWORK_OFF\",\"failedSince\":\"2026-12-25T01:35:00+09:00\"");
        var v = home(cut);
        assertThat(v.state()).isEqualTo(State.DISCONNECTED);
        assertThat(v.connection()).isEqualTo(new StorageOutside.Connection(LocalDateTime.of(2026, 12, 25, 1, 30, 5), false, "NETWORK_OFF", LocalDateTime.of(2026, 12, 25, 1, 35), LocalDateTime.of(2026, 12, 25, 1, 30, 5)));
        assertThat(v.collectedAt()).isEqualTo(LocalDateTime.of(2026, 12, 25, 1, 30));
        assertThat(v).extracting("disks", "virtualDisks", "docker", "files", "places", "copies").containsOnlyNulls();
        assertThat(homeAlarms(cut)).isEmpty();
        String longer = cut.replace("\"collectedAt\":\"2026-12-25T01:30", "\"collectedAt\":\"2026-12-24T22:30");
        assertThat(homeAlarms(longer)).containsExactly(new Alarm(Kind.COLLECT_STOPPED, Level.UNKNOWN, "HOME", 0.0));
        String never = cut.replace("\"collectedAt\":\"2026-12-25T01:30:00+09:00\",", "").replace("\"lastOkAt\":\"2026-12-25T01:30:05+09:00\"", "\"lastOkAt\":null");
        assertThat(home(never)).extracting("state", "collectedAt").containsExactly(State.DISCONNECTED, null);
        assertThat(homeAlarms(never)).extracting(Alarm::kind).containsExactly(Kind.COLLECT_STOPPED);
        String stopped = HOME.replace("\"triedAt\":\"2026-12-25T01", "\"triedAt\":\"2026-12-24T01").replace("\"collectedAt\":\"2026-12-25T01", "\"collectedAt\":\"2026-12-24T01");
        assertThat(home(stopped).state()).isEqualTo(State.OUTDATED);
        assertThat(home(stopped).disks()).isNull();
        // 닿기는 했으나 그 안에서 잰 값이 오래된 것도 지금 값이 아니다
        assertThat(home(HOME.replace("\"collectedAt\":\"2026-12-25T01", "\"collectedAt\":\"2026-12-24T01")).state()).isEqualTo(State.OUTDATED);
        assertThat(StorageAlert.text(homeAlarms(stopped).getFirst())).startsWith("확인할 수 없음: 홈서버 ");
    }

    @Test
    @DisplayName("홈서버 C의 기준: 25GiB 이하 주의, 20GiB 이하 신규 시험 제한(경계 포함). 모르면 해도 된다고 하지 않고, 기준이 없는 디스크와 나눈다")
    void homeLimits() {
        Limits d = Limits.DECIDED;
        assertThat(StorageAlarm.disk("HOME_C", 100 * GIB, 25 * GIB + 1, null, d)).isEmpty();
        assertThat(StorageAlarm.disk("HOME_C", 100 * GIB, 25 * GIB, null, d)).containsExactly(new Alarm(Kind.DISK_FREE_BYTES, Level.WARN, "HOME_C", (double) (25 * GIB)));
        assertThat(StorageAlarm.disk("HOME_D", 100 * GIB, 25 * GIB, null, d)).isEmpty();
        assertThat(homeAlarms(free(23_100_000_000L))).extracting(Alarm::kind, Alarm::level).containsExactly(org.assertj.core.groups.Tuple.tuple(Kind.DISK_FREE, Level.DANGER), org.assertj.core.groups.Tuple.tuple(Kind.DISK_FREE_BYTES, Level.WARN));
        for (String c : List.of("INTERNAL", "HOME_C")) {
            assertThat(StorageAlarm.testGate(c, 20 * GIB, d)).isEqualTo(StorageAlarm.TestGate.STOP);
            assertThat(StorageAlarm.testGate(c, 20 * GIB + 1, d)).isEqualTo(StorageAlarm.TestGate.CLEAR);
            assertThat(StorageAlarm.testGate(c, null, d)).isEqualTo(StorageAlarm.TestGate.UNKNOWN);
        }
        assertThat(StorageAlarm.testGate("HOME_D", null, d)).isEqualTo(StorageAlarm.TestGate.NONE);
    }

    @Test
    @DisplayName("홈서버 저장소의 백업: 비었으면 백업 없음, 복원해 보지 않은 것과 볼 수 없는 폴더를 나눈다")
    void homeBackup() {
        String place = "\"backup\":{\"version\":1,\"places\":[{\"name\":\"mysql\",\"available\":%s,\"unfinishedCnt\":0}],\"copies\":[%s]}";
        String copy = "{\"name\":\"shop-view_2026-12-25\",\"db\":\"shop-view\",\"place\":\"mysql\",\"kind\":\"DUMP\",\"copiedAt\":\"2026-12-25T01:00:00+09:00\",\"bytes\":5,\"checksumSaved\":true,\"restore\":{\"result\":\"NOT_VERIFIED\",\"testedAt\":null}}";
        assertThat(homeAlarms(HOME.replace("\"backup\":null", place.formatted(true, "")))).containsExactly(new Alarm(Kind.BACKUP_NONE, Level.DANGER, "HOME_D", null));
        assertThat(homeAlarms(HOME.replace("\"backup\":null", place.formatted(true, copy)))).containsExactly(new Alarm(Kind.RESTORE_NOT_VERIFIED, Level.WARN, "shop-view_2026-12-25", null));
        assertThat(homeAlarms(HOME.replace("\"backup\":null", place.formatted(false, "")))).containsExactly(new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, "mysql", null));
    }

    @Test
    @DisplayName("하루와 이레의 증가량: 견줄 날이 없으면 0이 아니라 null, 줄면 음수, 마지막 기록이 그저께면 말하지 않는다")
    void growth() {
        var d = LocalDate.of(2026, 12, 8);
        assertThat(StorageHistory.growth(days(100, 110, 120, 130, 140, 150, 160, 155), d)).isEqualTo(new StorageHistory.Growth(d, -5L, 55L));
        assertThat(StorageHistory.growth(days(100, 110, 120, 130, 140, 150, 160, 155), d.plusDays(1))).isEqualTo(new StorageHistory.Growth(d, -5L, 55L));
        assertThat(StorageHistory.growth(days(100, 110, 120, 130, 140, 150, -1, 155), d)).isEqualTo(new StorageHistory.Growth(d, null, 55L));
        assertThat(StorageHistory.growth(days(100, 110), LocalDate.of(2026, 12, 2))).isEqualTo(new StorageHistory.Growth(LocalDate.of(2026, 12, 2), 10L, null));
        assertThat(StorageHistory.growth(days(100, 110), LocalDate.of(2026, 12, 4))).isEqualTo(new StorageHistory.Growth(null, null, null));
        assertThat(StorageHistory.growth(List.of(), d)).isEqualTo(new StorageHistory.Growth(null, null, null));
    }

    @Test
    @DisplayName("세션 폴더: 잰 때가 따로 있고, 하루를 넘기면 크기를 비우고 때만 남긴다. 못 잰 세션은 0이 아니라 null, 이름이 섞이면 깨짐")
    void sessions() {
        String s = FILE.replaceFirst("\\{\"version\":1,", "{\"version\":1,\"sessions\":{\"measuredAt\":\"2026-12-24T18:05:00+09:00\",\"items\":[{\"session\":4,\"bytes\":2100},{\"session\":13,\"bytes\":null}]},");
        assertThat(parse(FILE).sessions()).isNull();
        assertThat(parse(s).sessions()).isEqualTo(new StorageOutside.Sessions(LocalDateTime.of(2026, 12, 24, 18, 5), List.of(new StorageOutside.SessionSize(4, 2100L), new StorageOutside.SessionSize(13, null))));
        assertThat(parse(s.replace("2026-12-24T18:05", "2026-12-24T01:59")).sessions()).isEqualTo(new StorageOutside.Sessions(LocalDateTime.of(2026, 12, 24, 1, 59), null));
        assertThat(parse(s.replace("2026-12-25T01:30", "2026-12-24T22:59")).sessions()).isEqualTo(new StorageOutside.Sessions(LocalDateTime.of(2026, 12, 24, 18, 5), null));
        for (String bad : List.of(s.replace("\"session\":4", "\"session\":\"s4-p2\""), s.replace("\"session\":4", "\"session\":0"), s.replace("2100", "-1"))) assertThat(parse(bad).state()).as(bad).isEqualTo(State.BROKEN);
    }
}
