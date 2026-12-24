package com.shop.ops;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 저장 공간의 경보 판정 (저장 용량 관제). DB와 시계 없이 값만 받는다: 디스크가 모자란 상태를 실제로 만들지 않고 시험하려는 것이다 (시나리오는 docs/아키텍처고도화/저장용량_관제_과제.md 8-2).
 * 기준값은 여기에 없다. 정해지지 않은 기준(null)은 판정하지 않고, 화면은 "기준을 정하지 않음"이라고 보인다.
 */
public final class StorageAlarm {

    private StorageAlarm() {}

    /** 모든 기준은 "이 값과 같거나 더 나쁘면" 경보다. freePct 10이면 남은 공간이 정확히 10%여도 경보 */
    public record Limits(Double warnFreePct, Double dangerFreePct, Integer warnDays, Integer dangerDays, Duration backupAge) {
        public static final Limits UNDECIDED = new Limits(null, null, null, null, null);
    }

    public enum Level { DANGER, WARN, UNKNOWN }

    public enum Kind { DISK_FREE, DISK_DAYS, DISK_UNREADABLE, COLLECT_STOPPED, BACKUP_NONE, BACKUP_OLD, BACKUP_PLACE_UNREADABLE, RESTORE_FAILED, RESTORE_NOT_VERIFIED }

    /** @param target 디스크 코드나 복사본 이름 @param value 남은 비율(%), 남은 날수, 지난 날수. 없으면 null */
    public record Alarm(Kind kind, Level level, String target, Double value) {}

    /** 하루에 하나, 날짜 차례. 빠진 날은 줄이 없다 */
    public record Day(LocalDate date, long usedBytes) {}

    /** NO_DATA 기록이 모자람, NOT_GROWING 늘지 않음, JUMP 하루에 몰려 늘어 짐작할 수 없음, DAYS 남은 날수를 말할 수 있음 */
    public enum Guess { NO_DATA, NOT_GROWING, JUMP, DAYS }

    public record Forecast(Guess guess, Long days, Long bytesPerDay, int dayCnt) {}

    /** 예측에 필요한 기록: 이레에 걸친 닷새 이상 */
    static final int MIN_SPAN = 7, MIN_CNT = 5;

    /**
     * 지금처럼 늘면 며칠 뒤 가득 차나. 처음과 끝의 차이를 지난 날수로 나누므로 빠진 날을 0으로 보지 않는다.
     * 늘어난 양의 절반 넘게가 한 번에 몰렸으면(가져오기, 색인 다시 만들기) 날마다 그만큼 는다고 볼 수 없어 날짜를 말하지 않는다.
     */
    public static Forecast forecast(List<Day> days, long freeBytes) {
        List<Day> d = days.stream().sorted(Comparator.comparing(Day::date)).toList();
        long span = d.isEmpty() ? 0 : ChronoUnit.DAYS.between(d.getFirst().date(), d.getLast().date());
        if (d.size() < MIN_CNT || span < MIN_SPAN) return new Forecast(Guess.NO_DATA, null, null, d.size());
        long grown = d.getLast().usedBytes() - d.getFirst().usedBytes();
        if (grown <= 0) return new Forecast(Guess.NOT_GROWING, null, null, d.size());
        for (int i = 1; i < d.size(); i++) {
            long gap = ChronoUnit.DAYS.between(d.get(i - 1).date(), d.get(i).date());
            double perDay = (d.get(i).usedBytes() - d.get(i - 1).usedBytes()) / (double) gap;
            if (perDay * 2 > grown) return new Forecast(Guess.JUMP, null, null, d.size());
        }
        double perDay = grown / (double) span;
        return new Forecast(Guess.DAYS, (long) Math.floor(freeBytes / perDay), Math.round(perDay), d.size());
    }

    /** 디스크마다 따로 본다. 둘을 더하거나 평균 내지 않는다 */
    public static List<Alarm> disk(String code, Long totalBytes, Long freeBytes, Forecast f, Limits l) {
        if (totalBytes == null || freeBytes == null || totalBytes <= 0) return List.of(new Alarm(Kind.DISK_UNREADABLE, Level.UNKNOWN, code, null));
        List<Alarm> out = new ArrayList<>();
        double pct = Math.floor(freeBytes * 1000.0 / totalBytes) / 10;   // 화면에 보이는 값으로 판정한다. 10.04%를 10.0%로 보이면서 정상이라고 하지 않게
        add(out, Kind.DISK_FREE, code, pct, l.warnFreePct(), l.dangerFreePct());
        if (f != null && f.guess() == Guess.DAYS) add(out, Kind.DISK_DAYS, code, f.days().doubleValue(), l.warnDays() == null ? null : l.warnDays().doubleValue(), l.dangerDays() == null ? null : l.dangerDays().doubleValue());
        return out;
    }

    private static void add(List<Alarm> out, Kind k, String target, double v, Double warn, Double danger) {
        if (danger != null && v <= danger) out.add(new Alarm(k, Level.DANGER, target, v));
        else if (warn != null && v <= warn) out.add(new Alarm(k, Level.WARN, target, v));
    }

    /** 수집이 멈췄으면 그 안의 값으로는 아무것도 판정하지 않는다. 옛 값의 "정상"이 멈춤을 가리지 않게 */
    public static List<Alarm> outside(StorageOutside.View v, LocalDateTime now, Limits l) {
        if (v.state() == StorageOutside.State.OFF) return List.of();
        if (v.state() != StorageOutside.State.OK) return List.of(new Alarm(Kind.COLLECT_STOPPED, Level.UNKNOWN, null, v.collectedAt() == null ? null : (double) ChronoUnit.DAYS.between(v.collectedAt(), now)));
        List<Alarm> out = new ArrayList<>();
        if (v.disks() == null) out.add(new Alarm(Kind.DISK_UNREADABLE, Level.UNKNOWN, null, null));
        else v.disks().forEach(d -> out.addAll(disk(d.code(), d.totalBytes(), d.freeBytes(), null, l)));
        out.addAll(backup(v.places(), v.copies(), now, l));
        return out;
    }

    /** 복사본마다 복원 시험을 본다: 다른 복사본의 통과가 실패를 가리지 않는다. 폴더를 볼 수 없으면 "없음"이라고 하지 않는다 */
    static List<Alarm> backup(List<StorageOutside.Place> places, List<StorageOutside.Copy> copies, LocalDateTime now, Limits l) {
        if (places == null || copies == null) return List.of(new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, null, null));
        List<Alarm> out = new ArrayList<>();
        places.stream().filter(p -> !p.available()).forEach(p -> out.add(new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, p.name(), null)));
        boolean allSeen = out.isEmpty() && !places.isEmpty();
        if (copies.isEmpty()) {
            if (allSeen) out.add(new Alarm(Kind.BACKUP_NONE, Level.DANGER, null, null));
            else if (places.isEmpty()) out.add(new Alarm(Kind.BACKUP_PLACE_UNREADABLE, Level.UNKNOWN, null, null));
            return out;
        }
        LocalDateTime last = copies.stream().map(StorageOutside.Copy::copiedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElseThrow();
        // 볼 수 없는 폴더에 더 새 복사본이 있을 수 있으므로, 다 보았을 때만 오래됐다고 말한다
        if (allSeen && l.backupAge() != null && !last.plus(l.backupAge()).isAfter(now)) out.add(new Alarm(Kind.BACKUP_OLD, Level.WARN, null, (double) ChronoUnit.DAYS.between(last, now)));
        for (StorageOutside.Copy c : copies) switch (c.restoreResult()) {
            case "PASSED" -> { }
            case "NOT_VERIFIED" -> out.add(new Alarm(Kind.RESTORE_NOT_VERIFIED, Level.WARN, c.name(), null));
            default -> out.add(new Alarm(Kind.RESTORE_FAILED, Level.DANGER, c.name(), null));   // FAILED, UNREADABLE
        }
        return out;
    }
}
