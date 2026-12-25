package com.shop.ops;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * 저장 공간의 경보 판정 (저장 용량 관제). DB와 시계 없이 값만 받는다: 디스크가 모자란 상태를 실제로 만들지 않고 시험하려는 것이다 (시나리오는 docs/아키텍처고도화/저장용량_관제_과제.md 8-2).
 * 기준값은 여기에 없다. 정해지지 않은 기준(null)은 판정하지 않고, 화면은 "기준을 정하지 않음"이라고 보인다.
 */
public final class StorageAlarm {

    private StorageAlarm() {}

    private static final long GIB = 1L << 30;

    /**
     * 모든 기준은 "이 값과 같거나 더 나쁘면" 경보다. freePct 10이면 남은 공간이 정확히 10%여도 경보
     * @param dangerFreeBytes 디스크 코드마다 남은 양의 절대 기준. 비율은 디스크 크기에 따라 뜻이 달라져서 함께 둔다. 없는 디스크는 비율만 본다
     */
    public record Limits(Double warnFreePct, Double dangerFreePct, Integer warnDays, Integer dangerDays, Duration backupAge, Map<String, Long> dangerFreeBytes, Map<String, Long> warnFreeBytes, Map<String, Long> testStopBytes, Map<String, Long> goalFreeBytes) {
        public Limits(Double warnFreePct, Double dangerFreePct, Integer warnDays, Integer dangerDays, Duration backupAge, Map<String, Long> dangerFreeBytes) {
            this(warnFreePct, dangerFreePct, warnDays, dangerDays, backupAge, dangerFreeBytes, Map.of(), Map.of(), Map.of());
        }
        public static final Limits UNDECIDED = new Limits(null, null, null, null, null, Map.of());
        /** 사용자 답 2026-12-25 07:09 (용량-3 A, "비율 경보와 기존 절대 여유 공간 기준을 함께 유지"). 내장 20GiB는 새 빌드와 시험을 멈추던 기준(mem_ok.sh, df -g)과 같은 단위다. 외장은 정하지 않았다 */
        public static final Limits DECIDED = new Limits(20.0, 10.0, 30, 7, Duration.ofDays(7), Map.of("INTERNAL", 20 * GIB),
                // 홈서버 C: 25번이 용량 정리 때 정한 경보(25GB 주의, 20GB 신규 시험 금지, 1024 단위). 새 시험을 막는 것은 mem_ok.sh와 25번의 스크립트이고 관제는 알리기만 한다
                Map.of("HOME_C", 25 * GIB), Map.of("INTERNAL", 20 * GIB, "HOME_C", 20 * GIB),
                // 목표: 사용자 지시 2026-12-25 (맥북 100GB, C 40~50GB, D 150GB). 경보가 아니다. 화면의 단위(1,000배)로 본다
                Map.of("INTERNAL", 100_000_000_000L, "HOME_C", 40_000_000_000L, "HOME_D", 150_000_000_000L));
    }

    /** 심한 차례 */
    public enum Level { DANGER, WARN, UNKNOWN }

    public enum Kind { DISK_FREE, DISK_FREE_BYTES, DISK_DAYS, DISK_UNREADABLE, COLLECT_STOPPED, BACKUP_NONE, BACKUP_OLD, BACKUP_UNFINISHED, BACKUP_PLACE_UNREADABLE, RESTORE_FAILED, RESTORE_NOT_VERIFIED }

    /** @param target 디스크 코드, DB 이름, 폴더 이름이나 복사본 이름 @param value 남은 비율(%), 남은 바이트, 남은 날수, 지난 날수, 멈춘 파일 수. 없으면 null */
    public record Alarm(Kind kind, Level level, String target, Double value) {}

    /** 하루에 하나, 날짜 차례. 빠진 날은 줄이 없다 */
    public record Day(LocalDate date, long usedBytes) {}

    /** NO_DATA 기록이 모자람, NOT_GROWING 늘지 않음, JUMP 하루에 몰려 늘어 짐작할 수 없음, GAP 크게 는 때에 기록이 빠져 몰린 것인지 알 수 없음, DAYS 남은 날수를 말할 수 있음 */
    public enum Guess { NO_DATA, NOT_GROWING, JUMP, GAP, DAYS }

    public record Forecast(Guess guess, Long days, Long bytesPerDay, int dayCnt) {}

    /** 예측에 쓰는 기록: 최근 14일 가운데 이레에 걸친 닷새 이상. 마지막 기록이 사흘 넘게 지났으면 쓰지 않는다. 재기 전에 정한 값이고 결과를 보고 바꾸지 않는다 */
    static final int WINDOW = 14, MIN_SPAN = 7, MIN_CNT = 5, MAX_GAP = 3;

    /**
     * 지금처럼 늘면 며칠 뒤 가득 차나. 지난 날수로 나누므로 빠진 날을 0으로 보지 않는다. 두 주의 속도와 마지막 이레의 속도 가운데 빠른 쪽으로 말한다: 요즘 빨라졌는데 긴 평균으로 날짜를 늦추지 않게.
     * 늘어난 양의 절반 넘게가 한 번에 몰렸으면(가져오기, 색인 다시 만들기) 날마다 그만큼 는다고 볼 수 없어 날짜를 말하지 않는다. 경보도 아니고 화면이 글로 알린다.
     * 그 절반 넘게가 기록이 빠진 구간에 있으면 고르게 는 것인지 하루에 는 것인지 알 수 없으므로 역시 날짜를 말하지 않는다 (서버가 꺼져 있던 날).
     */
    public static Forecast forecast(List<Day> days, long freeBytes, LocalDate today) {
        List<Day> d = days.stream().filter(x -> !x.date().isAfter(today) && x.date().isAfter(today.minusDays(WINDOW + 1L))).sorted(Comparator.comparing(Day::date)).toList();
        if (d.size() < MIN_CNT || between(d.getFirst(), d.getLast()) < MIN_SPAN || ChronoUnit.DAYS.between(d.getLast().date(), today) > MAX_GAP) return new Forecast(Guess.NO_DATA, null, null, d.size());
        Day week = d.stream().filter(x -> between(x, d.getLast()) >= MIN_SPAN).reduce((a, b) -> b).orElseThrow();
        // 두 주 안에 크게 지웠으면 전체로는 늘지 않은 것이 되어 급증이 가려진다. 그래서 마지막 이레 안에서도 따로 본다
        List<Day> last = d.subList(d.indexOf(week), d.size());
        if (jumped(d) || jumped(last)) return new Forecast(Guess.JUMP, null, null, d.size());
        if (hidden(d) || hidden(last)) return new Forecast(Guess.GAP, null, null, d.size());
        double perDay = Math.max(speed(d.getFirst(), d.getLast()), speed(week, d.getLast()));
        if (perDay <= 0) return new Forecast(Guess.NOT_GROWING, null, null, d.size());
        return new Forecast(Guess.DAYS, (long) Math.floor(freeBytes / perDay), Math.round(perDay), d.size());
    }

    private static boolean jumped(List<Day> d) {
        long grown = d.getLast().usedBytes() - d.getFirst().usedBytes();
        return grown > 0 && IntStream.range(1, d.size()).anyMatch(i -> speed(d.get(i - 1), d.get(i)) * 2 > grown);
    }

    /** 기록이 하루라도 빠진 구간 하나에서 늘어난 양의 절반 넘게가 늘었나 */
    private static boolean hidden(List<Day> d) {
        long grown = d.getLast().usedBytes() - d.getFirst().usedBytes();
        return grown > 0 && IntStream.range(1, d.size()).anyMatch(i -> between(d.get(i - 1), d.get(i)) > 1 && (d.get(i).usedBytes() - d.get(i - 1).usedBytes()) * 2 > grown);
    }

    private static long between(Day a, Day b) { return ChronoUnit.DAYS.between(a.date(), b.date()); }

    private static double speed(Day a, Day b) { return (b.usedBytes() - a.usedBytes()) / (double) between(a, b); }

    /** 디스크마다 따로 본다. 둘을 더하거나 평균 내지 않는다 */
    public static List<Alarm> disk(String code, Long totalBytes, Long freeBytes, Forecast f, Limits l) {
        if (totalBytes == null || freeBytes == null || totalBytes <= 0) return List.of(new Alarm(Kind.DISK_UNREADABLE, Level.UNKNOWN, code, null));
        List<Alarm> out = new ArrayList<>();
        double pct = Math.floor(freeBytes * 1000.0 / totalBytes) / 10;   // 화면에 보이는 값으로 판정한다. 10.04%를 10.0%로 보이면서 정상이라고 하지 않게
        add(out, Kind.DISK_FREE, code, pct, l.warnFreePct(), l.dangerFreePct());
        Long least = l.dangerFreeBytes().get(code), few = l.warnFreeBytes().get(code);
        if (least != null && freeBytes <= least) out.add(new Alarm(Kind.DISK_FREE_BYTES, Level.DANGER, code, freeBytes.doubleValue()));
        else if (few != null && freeBytes <= few) out.add(new Alarm(Kind.DISK_FREE_BYTES, Level.WARN, code, freeBytes.doubleValue()));
        if (f != null && f.guess() == Guess.DAYS) add(out, Kind.DISK_DAYS, code, f.days().doubleValue(), l.warnDays() == null ? null : l.warnDays().doubleValue(), l.dangerDays() == null ? null : l.dangerDays().doubleValue());
        return out;
    }

    /** 새 시험을 시작해도 되나. UNKNOWN은 남은 양을 모르는 것이고 해도 된다는 뜻이 아니다. NONE은 기준을 정하지 않은 디스크 */
    public enum TestGate { STOP, CLEAR, UNKNOWN, NONE }

    public static TestGate testGate(String code, Long freeBytes, Limits l) {
        Long stop = l.testStopBytes().get(code);
        return stop == null ? TestGate.NONE : freeBytes == null ? TestGate.UNKNOWN : freeBytes <= stop ? TestGate.STOP : TestGate.CLEAR;
    }

    /**
     * 홈서버. 잠깐 끊긴 것은 화면에만 보이고, 값이 오래돼 판정할 수 없게 됐을 때 알린다. 맥북의 값과 따로 봐서 하나가 멈춰도 다른 쪽의 경보가 가려지지 않는다.
     * 중앙 저장소를 아직 만들지 않았으면(backup이 null) 백업을 판정하지 않는다. 있어야 할 DB의 백업은 맥북 쪽에서 본다
     */
    public static List<Alarm> home(StorageOutside.View v, Map<String, Forecast> forecasts, LocalDateTime now, Limits l) {
        StorageOutside.State s = v.state();
        if (s == StorageOutside.State.OFF) return List.of();
        if (s != StorageOutside.State.OK) {
            boolean brief = s == StorageOutside.State.DISCONNECTED && v.collectedAt() != null && !v.collectedAt().plus(StorageOutside.OLD).isBefore(now);
            return brief ? List.of() : List.of(new Alarm(Kind.COLLECT_STOPPED, Level.UNKNOWN, "HOME", v.collectedAt() == null ? null : (double) ChronoUnit.DAYS.between(v.collectedAt(), now)));
        }
        List<Alarm> out = new ArrayList<>();
        if (v.disks() == null) out.add(new Alarm(Kind.DISK_UNREADABLE, Level.UNKNOWN, "HOME", null));
        else v.disks().forEach(d -> out.addAll(disk(d.code(), d.totalBytes(), d.freeBytes(), forecasts.get(d.code()), l)));
        if (v.places() != null) backup(v.places(), v.copies(), List.of(), now, l).forEach(a -> out.add(a.target() == null ? new Alarm(a.kind(), a.level(), "HOME_D", a.value()) : a));
        return out;
    }

    /** 걸린 기준 가운데 가장 심한 단계. 없으면 null */
    public static Level worst(List<Alarm> alarms) { return alarms.stream().map(Alarm::level).min(Comparator.naturalOrder()).orElse(null); }

    private static void add(List<Alarm> out, Kind k, String target, double v, Double warn, Double danger) {
        if (danger != null && v <= danger) out.add(new Alarm(k, Level.DANGER, target, v));
        else if (warn != null && v <= warn) out.add(new Alarm(k, Level.WARN, target, v));
    }

    /**
     * @param expectedDbs 복사본이 있어야 하는 DB. 하나도 없는 DB는 여기에 적혀 있어야만 알 수 있다
     * 수집이 멈췄으면 그 안의 값으로는 아무것도 판정하지 않는다. 옛 값의 "정상"이 멈춤을 가리지 않게
     */
    public static List<Alarm> outside(StorageOutside.View v, Map<String, Forecast> forecasts, List<String> expectedDbs, LocalDateTime now, Limits l) {
        if (v.state() == StorageOutside.State.OFF) return List.of();
        if (v.state() != StorageOutside.State.OK) return List.of(new Alarm(Kind.COLLECT_STOPPED, Level.UNKNOWN, null, v.collectedAt() == null ? null : (double) ChronoUnit.DAYS.between(v.collectedAt(), now)));
        List<Alarm> out = new ArrayList<>();
        if (v.disks() == null) out.add(new Alarm(Kind.DISK_UNREADABLE, Level.UNKNOWN, null, null));
        else v.disks().forEach(d -> out.addAll(disk(d.code(), d.totalBytes(), d.freeBytes(), forecasts.get(d.code()), l)));
        out.addAll(backup(v.places(), v.copies(), expectedDbs, now, l));
        return out;
    }

    /**
     * DB마다 따로 본다: 한 DB의 새 복사본이 다른 DB의 오래된 것을 가리지 않는다. 복원해 보지 않은 것은 DB마다 가장 새 복사본만, 실패는 모든 복사본에서 알린다.
     * 폴더를 하나라도 볼 수 없으면 거기에 복사본이 있을 수 있으므로 "없음"과 "오래됨"을 말하지 않는다.
     */
    static List<Alarm> backup(List<StorageOutside.Place> places, List<StorageOutside.Copy> copies, List<String> expectedDbs, LocalDateTime now, Limits l) {
        if (places == null || copies == null || places.isEmpty()) return List.of(new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, null, null));
        List<Alarm> out = new ArrayList<>();
        places.stream().filter(p -> !p.available()).forEach(p -> out.add(new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, p.name(), null)));
        boolean allSeen = out.isEmpty();
        places.stream().filter(p -> p.unfinishedCnt() > 0).forEach(p -> out.add(new Alarm(Kind.BACKUP_UNFINISHED, Level.WARN, p.name(), (double) p.unfinishedCnt())));
        if (allSeen && copies.isEmpty() && expectedDbs.isEmpty()) out.add(new Alarm(Kind.BACKUP_NONE, Level.DANGER, null, null));
        Map<String, List<StorageOutside.Copy>> byDb = new TreeMap<>();
        expectedDbs.forEach(db -> byDb.put(db, new ArrayList<>()));
        copies.forEach(c -> byDb.computeIfAbsent(c.db(), k -> new ArrayList<>()).add(c));
        byDb.forEach((db, mine) -> {
            if (mine.isEmpty()) {
                if (allSeen) out.add(new Alarm(Kind.BACKUP_NONE, Level.DANGER, db, null));
                return;
            }
            StorageOutside.Copy last = mine.stream().max(Comparator.comparing(StorageOutside.Copy::copiedAt)).orElseThrow();
            if (allSeen && l.backupAge() != null && !last.copiedAt().plus(l.backupAge()).isAfter(now)) out.add(new Alarm(Kind.BACKUP_OLD, Level.WARN, db, (double) ChronoUnit.DAYS.between(last.copiedAt(), now)));
            if ("NOT_VERIFIED".equals(last.restoreResult())) out.add(new Alarm(Kind.RESTORE_NOT_VERIFIED, Level.WARN, last.name(), null));
            mine.stream().filter(c -> List.of("FAILED", "UNREADABLE").contains(c.restoreResult())).forEach(c -> out.add(new Alarm(Kind.RESTORE_FAILED, Level.DANGER, c.name(), null)));
        });
        return out;
    }
}
