package com.shop.common.time;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 영업일 달력 SYS_BUSINESS_CALENDAR로 세는 기한 (시스템 SY-21 A, 구현 IM-544 A·IM-548 A).
 * 계산할 때마다 DB를 읽어 관리자 수정이 바로 반영된다. 기한은 "기준일 다음 날부터 세어 n번째 Y 날짜"다.
 * <ul>
 *   <li>{@link Kind#BUSINESS} 법정 영업일: 공급 조치 기한(주문 8-4 A), 법정 출고 기한(배송 DC-3 A), 환급 기한(결제 PYC-208 A), 접속 기록 업무 시간 밖(IM-527 A)</li>
 *   <li>{@link Kind#SHIPPING} 출고 작업일: 내부 출고 목표일(배송 DC-54 A, 재발송 IM-135 A), 당일 출고 마감 감시(DC-49 A, IM-964 B)</li>
 *   <li>{@link Kind#PICKUP} 택배 집화일: 도착 예정일(배송 DC-26 A, DC-231 A)</li>
 * </ul>
 * 달력에 없는 날짜는 토·일만 빼고 세고 경고 로그를 남긴다. 빠진 해는 시스템 매일 검증이 60일 전에 알린다 (IM-547 A).
 */
@Component
public class BusinessCalendar {

    public enum Kind {
        BUSINESS("BUSINESS_DAY_YN"), SHIPPING("SHIPMENT_WORK_YN"), PICKUP("COURIER_PICKUP_YN");

        public final String column;

        Kind(String column) {
            this.column = column;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(BusinessCalendar.class);

    private final CalendarMapper mapper;

    public BusinessCalendar(CalendarMapper mapper) {
        this.mapper = mapper;
    }

    /** d 다음 날부터 세어 n번째 kind 날짜 (n이 0이면 d) */
    public LocalDate plus(LocalDate d, int n, Kind kind) {
        if (n <= 0) return d;
        // 넉넉한 창(n × 3 + 40일)을 한 번에 읽고 차례로 센다. 창을 넘기면 다음 창을 읽는다
        LocalDate x = d;
        int left = n;
        while (true) {
            LocalDate from = x.plusDays(1), to = x.plusDays(left * 3L + 40);
            Map<LocalDate, Boolean> days = read(from, to, kind);
            for (LocalDate y = from; !y.isAfter(to); y = y.plusDays(1)) {
                if (open(y, days)) left--;
                if (left == 0) return y;
            }
            x = to;
        }
    }

    /** d가 kind 날짜인가 */
    public boolean isOpen(LocalDate d, Kind kind) {
        return open(d, read(d, d, kind));
    }

    /** d 앞의 가장 가까운 kind 날짜 (d는 빼고) */
    public LocalDate previous(LocalDate d, Kind kind) {
        LocalDate x = d;
        while (true) {
            LocalDate from = x.minusDays(40), to = x.minusDays(1);
            Map<LocalDate, Boolean> days = read(from, to, kind);
            for (LocalDate y = to; !y.isBefore(from); y = y.minusDays(1))
                if (open(y, days)) return y;
            x = from;
        }
    }

    /** 법정 영업일 기준 n번째 날짜 */
    public LocalDate plusBusinessDays(LocalDate d, int n) {
        return plus(d, n, Kind.BUSINESS);
    }

    /** 법정 영업일인가 */
    public boolean isBusinessDay(LocalDate d) {
        return open(d, read(d, d, Kind.BUSINESS));
    }

    private Map<LocalDate, Boolean> read(LocalDate from, LocalDate to, Kind kind) {
        List<Map<String, Object>> rows = mapper.findBetween(from, to, kind.column);
        Map<LocalDate, Boolean> m = new HashMap<>();
        for (Map<String, Object> r : rows) {
            Object dt = r.get("calendarDt");
            LocalDate k = dt instanceof LocalDate ld ? ld : ((java.sql.Date) dt).toLocalDate();
            m.put(k, "Y".equals(r.get("openYn")));
        }
        return m;
    }

    private boolean open(LocalDate d, Map<LocalDate, Boolean> days) {
        Boolean v = days.get(d);
        if (v != null) return v;
        log.warn("영업일 달력에 {} 행이 없어 토·일만 빼고 셉니다 (IM-547 A)", d);
        return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY;
    }
}
