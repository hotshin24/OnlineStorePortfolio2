package com.shop.demo;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/** 기존 14,996건과 별도 키를 갖는 오늘 구역. 같은 날짜·기준시각·명세로 재개한다. */
public final class ExpoToday {
    public record Plan(String section, String date, String asOf, int dailyRate, List<ExpoOrders.Entry> today) {}
    static boolean isToday(ExpoOrders.Entry e) { return e.key().startsWith("expo-today-v1_"); }
    static List<ExpoOrders.Entry> entries(LocalDate day, LocalTime asOf) {
        if (day.isBefore(LocalDate.of(2026, 12, 27))) throw new IllegalArgumentException("오늘 구역은 2026-12-27 이후");
        int count = (int) (asOf.toSecondOfDay() * 2150L / 86400);
        var rows = new ArrayList<ExpoOrders.Entry>();
        for (int i = 0; i < count; i++) {
            // 최근 60건 및 절반을 대기로 남기고 나머지는 결제 10분 뒤 출고한다.
            long seconds = (i + 1L) * 86400 / 2150;
            String outcome = i < count - 60 && i % 2 == 0 && seconds + 600 <= asOf.toSecondOfDay() ? "SHIPPED" : "PAID";
            rows.add(new ExpoOrders.Entry(day.toString(), i, "expo-today-v1_" + day + "_" + String.format(java.util.Locale.ROOT, "%06d", i), outcome));
        }
        return List.copyOf(rows);
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 7 || !args[5].equals("OWNER_APPROVED_SHOP_EXPO"))
            throw new IllegalArgumentException("today manifest.json date HH:mm:ss offset limit OWNER_APPROVED_SHOP_EXPO workers 필요");
        var day = LocalDate.parse(args[1]);
        var asOf = LocalTime.parse(args[2]);
        if (LocalDateTime.of(day, asOf).isAfter(LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"))))
            throw new IllegalArgumentException("미래 기준 시각 금지");
        var rows = entries(day, asOf);
        int offset = Integer.parseInt(args[3]), limit = Integer.parseInt(args[4]);
        int workers = Integer.parseInt(args[6]);
        if (offset < 0 || offset >= rows.size() || limit < 1 || limit > 500 || workers < 1 || workers > 4)
            throw new IllegalArgumentException("유효 offset, limit 1~500, workers 1~4 필요");
        var plan = new Plan("오늘", day.toString(), asOf.toString(), 2150, rows);
        var path = Path.of(args[0]);
        var mapper = new ObjectMapper();
        if (java.nio.file.Files.exists(path)) {
            if (!plan.equals(mapper.readValue(path.toFile(), Plan.class)))
                throw new IllegalArgumentException("기존 오늘 명세와 날짜·시각·키·결과 다름: 원래 인수로 재개");
        } else {
            java.nio.file.Files.writeString(path, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(plan),
                    java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        System.out.println("EXPO_TODAY date=" + day + " as-of=" + asOf + " count=" + rows.size());
        ExpoOrders.execute(rows, offset, limit, workers, null);
    }
}
