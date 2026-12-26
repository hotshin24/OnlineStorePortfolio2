package com.shop.demo;

import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shop.common.time.BusinessCalendar;

/** DB/스프링을 시작하지 않는 실행기 명세·날짜·제외 조건 검증. */
public final class ExpoPlanChecks {
    static void check(boolean value, String label) { if(!value) throw new AssertionError(label); }
    public static void main(String[] args) throws Exception {
        var day=LocalDate.of(2026,12,27);
        var rows=ExpoToday.entries(day,LocalTime.of(13,30));
        check(rows.size()==1209,"2150/day at 13:30");
        check(ExpoToday.entries(day,LocalTime.MIDNIGHT).isEmpty(),"midnight count");
        var keys=new HashSet<String>();
        long paid=0,shipped=0;
        for(var e:rows) {
            check(keys.add(e.key()) && !e.key().startsWith("expo-202612-v1_"),"disjoint keys");
            check(ExpoOrders.ordinal(e)==14996+e.sequence(),"disjoint member ordinals");
            var at=ExpoOrders.orderedAt(e);
            check(at.toLocalDate().equals(day) && !at.isAfter(day.atTime(13,30)),"cutoff");
            if(e.outcome().equals("SHIPPED")) {
                check(!at.plusMinutes(10).isAfter(day.atTime(13,30)),"shipment cutoff"); shipped++;
            } else { check(e.outcome().equals("PAID"),"only paid or shipped"); paid++; }
        }
        check(paid>=60 && shipped>0,"paid and shipped mix");
        check(rows.subList(rows.size()-60,rows.size()).stream().allMatch(e->e.outcome().equals("PAID")),"recent sixty paid");
        check(rows.equals(ExpoToday.entries(day,LocalTime.of(13,30))),"deterministic resume");
        var plan=new ExpoToday.Plan("오늘",day.toString(),"13:30",2150,rows);
        var mapper=new ObjectMapper();
        check(plan.equals(mapper.readValue(mapper.writeValueAsString(plan),ExpoToday.Plan.class)),"today JSON round trip");
        var backlog=new ExpoBacklog.Plan("밀린 출고","2026-12-27T13:30",List.of(1L,2L),List.of(2L));
        check(backlog.equals(mapper.readValue(mapper.writeValueAsString(backlog),ExpoBacklog.Plan.class)),"backlog JSON round trip");
        var r=new HashMap<String,Object>();
        r.put("PAYMENT_COMPLETED_AT",java.sql.Timestamp.valueOf("2026-12-24 15:00:00"));
        for(String k:List.of("HELD","REQUEST_HELD","WAITING_STOCK","OTHER_ITEMS","EXCEPTIONS")) r.put(k,0L);
        r.put("REQUESTS",1L); r.put("READY",1L); r.put("DUE",java.sql.Date.valueOf("2026-12-29"));
        check(ExpoBacklog.reason(r).equals("READY"),"ready fixture");
        for(var entry:Map.of("HELD","HELD","REQUEST_HELD","HELD","WAITING_STOCK","WAITING_STOCK","OTHER_ITEMS","OTHER_STATE","EXCEPTIONS","EXCEPTION","REQUESTS","REQUEST_NOT_READY").entrySet()) {
            Object old=r.put(entry.getKey(),entry.getKey().equals("REQUESTS")?2L:1L);
            check(ExpoBacklog.reason(r).equals(entry.getValue()),"exclusion "+entry.getKey());
            r.put(entry.getKey(),old);
        }
        r.put("HELD",true); check(ExpoBacklog.reason(r).equals("HELD"),"boolean JDBC flag"); r.put("HELD",false);
        var calendar=new BusinessCalendar(null) {
            @Override public LocalDate plusBusinessDays(LocalDate from,int n) {
                while(n>0) {
                    from=from.plusDays(1);
                    if(from.getDayOfWeek()!=DayOfWeek.SATURDAY && from.getDayOfWeek()!=DayOfWeek.SUNDAY && !from.equals(LocalDate.of(2026,12,25))) n--;
                }
                return from;
            }
        };
        r.put("ORDER_ID",2L); check(ExpoBacklog.shipAt(calendar,r).toLocalDate().equals(LocalDate.of(2026,12,28)),"holiday plus one");
        r.put("ORDER_ID",3L); check(ExpoBacklog.shipAt(calendar,r).toLocalDate().equals(LocalDate.of(2026,12,29)),"holiday plus two");
        r.put("DUE",java.sql.Date.valueOf("2026-12-28"));
        check(ExpoBacklog.shipAt(calendar,r).toLocalDate().equals(LocalDate.of(2026,12,28)),"due clamps to first business day");
        r.put("DUE",java.sql.Date.valueOf("2026-12-25"));
        boolean rejected=false;
        try { ExpoBacklog.shipAt(calendar,r); } catch(IllegalStateException ex) { rejected=true; }
        check(rejected,"impossible deadline rejected");
        System.out.println("ExpoPlanChecks: today=1209, paid="+paid+", shipped="+shipped+"; cutoff/key/member/JSON/exclusion/calendar checks passed (no DB)");
    }
}
