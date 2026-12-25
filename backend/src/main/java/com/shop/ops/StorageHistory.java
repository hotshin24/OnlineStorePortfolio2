package com.shop.ops;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 저장 용량의 하루 기록 (SYS_STORAGE_DAILY_RECORD 작업의 실행 결과 칸). 빠진 날은 줄이 없고 0이 아니다 */
final class StorageHistory {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** 배치 실행 이력의 보관 기간(12개월)보다 조금 길게. 날마다 보이는 것은 31일이고 그 앞은 달의 마지막 기록만 */
    static final int KEEP_DAYS = 400, DAILY = 31;

    private StorageHistory() {}

    /** @param domains 도메인마다 크기. DB를 읽지 못한 날은 null @param diskUsed 디스크마다 쓴 양. 그날 재지 못한 디스크는 없음 */
    record Record(LocalDate date, Map<String, Long> domains, Map<String, Long> diskUsed) {
        public Long totalBytes() { return domains == null ? null : domains.values().stream().mapToLong(Long::longValue).sum(); }
    }

    /** 같은 날이 두 줄이면(부분 실패 뒤 재실행) 뒤의 것이 이기되, 뒤에서 재지 못한 것은 앞의 값을 남긴다 */
    static List<Record> read(List<Map<String, Object>> rows) {
        Map<LocalDate, Record> out = new TreeMap<>();
        for (Map<String, Object> r : rows) {
            LocalDate date = r.get("baseDt") instanceof java.sql.Date d ? d.toLocalDate() : LocalDate.parse(r.get("baseDt").toString());
            Map<String, Long> domains = map((String) r.get("domains"), "domain", "bytes"), disks = map((String) r.get("disks"), "code", "usedBytes");
            if (domains == null && disks == null) continue;
            out.merge(date, new Record(date, domains, disks == null ? Map.of() : disks), (a, b) -> new Record(date, b.domains() == null ? a.domains() : b.domains(), both(a.diskUsed(), b.diskUsed())));
        }
        return List.copyOf(out.values());
    }

    private static Map<String, Long> both(Map<String, Long> a, Map<String, Long> b) {
        Map<String, Long> m = new LinkedHashMap<>(a);
        m.putAll(b);
        return m;
    }

    private static Map<String, Long> map(String json, String key, String value) {
        if (json == null) return null;
        try {
            Map<String, Long> m = new LinkedHashMap<>();
            for (JsonNode n : JSON.readTree(json)) if (n.path(value).isIntegralNumber()) m.put(n.path(key).asString(), n.path(value).asLong());
            return m.isEmpty() ? null : m;
        } catch (JacksonException e) {
            return null;
        }
    }

    static List<StorageAlarm.Day> used(List<Record> all, String disk) {
        return all.stream().filter(r -> r.diskUsed().containsKey(disk)).map(r -> new StorageAlarm.Day(r.date(), r.diskUsed().get(disk))).toList();
    }

    /**
     * 하루와 이레 동안 늘어난 양. 하루 기록끼리 뺀다. 견줄 날의 기록이 없으면 null이고 0이 아니다. 줄었으면 음수
     * @param baseDate 견준 마지막 기록의 날. 오늘이나 어제의 기록이 없으면 셋 다 null
     */
    record Growth(LocalDate baseDate, Long day, Long week) {}

    static Growth growth(List<StorageAlarm.Day> days, LocalDate today) {
        Map<LocalDate, Long> by = new TreeMap<>();
        days.stream().filter(d -> !d.date().isAfter(today)).forEach(d -> by.put(d.date(), d.usedBytes()));
        LocalDate last = by.containsKey(today) ? today : today.minusDays(1);
        Long now = by.get(last);
        return now == null ? new Growth(null, null, null) : new Growth(last, minus(now, by.get(last.minusDays(1))), minus(now, by.get(last.minusDays(7))));
    }

    private static Long minus(long a, Long b) { return b == null ? null : a - b; }

    /** 화면이 받는 것: 최근 31일은 날마다, 그 앞은 달마다 마지막 기록 하나 */
    static List<Map<String, Object>> shown(List<Record> all, LocalDate today) {
        LocalDate from = today.minusDays(DAILY);
        Map<YearMonth, Record> months = new TreeMap<>();
        all.stream().filter(r -> !r.date().isAfter(from)).forEach(r -> months.put(YearMonth.from(r.date()), r));
        return java.util.stream.Stream.of(months.values(), all.stream().filter(r -> r.date().isAfter(from)).toList()).flatMap(Collection::stream).map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", r.date());
            m.put("daily", r.date().isAfter(from));
            m.put("totalBytes", r.totalBytes());
            m.put("domains", r.domains());
            m.put("disks", r.diskUsed());
            return m;
        }).toList();
    }
}
