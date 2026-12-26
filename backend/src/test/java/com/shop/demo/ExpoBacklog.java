package com.shop.demo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shop.common.web.SalesChannel;
import com.shop.common.time.BusinessCalendar;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 출고 대기의 고정 명세와 실제 서비스 진행. 상품 금액/재고/주문 상태를 SQL로 쓰지 않는다. */
public final class ExpoBacklog {
    public record Plan(String section, String asOf, List<Long> orders, List<Long> reserved) {}
    private static Path manifest;
    public static void main(String[] args) throws Exception {
        if (args.length != 6 || !args[5].equals("OWNER_APPROVED_SHOP_EXPO"))
            throw new IllegalArgumentException("backlog manifest.json date HH:mm:ss limit workers OWNER_APPROVED_SHOP_EXPO 필요");
        manifest = Path.of(args[0]);
        var at = LocalDateTime.of(LocalDate.parse(args[1]), LocalTime.parse(args[2]));
        int limit = Integer.parseInt(args[3]), workers = Integer.parseInt(args[4]);
        if (limit < 1 || limit > 500 || workers < 1 || workers > 4 || at.isAfter(LocalDateTime.now(ZoneId.of("Asia/Seoul"))))
            throw new IllegalArgumentException("미래 시각 금지, limit 1~500, workers 1~4 필요");
        ExpoOrders.execute(null, 0, limit, workers, at);
    }
    static final String ROW = """
        SELECT o.ORDER_ID, o.ORDER_NO, o.MEMBER_ID, o.SALES_CHANNEL_CD, o.PAYMENT_COMPLETED_AT,
          (o.HELD_AT IS NOT NULL AND o.HOLD_RELEASED_AT IS NULL) AS HELD,
          (SELECT MIN(d.SUPPLY_ACTION_DUE_DT) FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d
             ON d.ORDER_ITEM_ID=i.ORDER_ITEM_ID WHERE i.ORDER_ID=o.ORDER_ID) AS DUE,
          (SELECT COUNT(*) FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID=i.ORDER_ITEM_ID
             WHERE i.ORDER_ID=o.ORDER_ID AND d.ORDER_ITEM_STATUS_CD NOT IN ('PAID','SHIPMENT_REQUESTED')) AS OTHER_ITEMS,
          (SELECT MAX(r.REQUESTED_AT) FROM DLV_SHIPMENT_REQUEST r WHERE r.ORDER_ID=o.ORDER_ID
             AND r.SHIPMENT_REQUEST_REASON_CD='ORDER' AND r.SHIPMENT_REQUEST_STATUS_CD<>'CANCELED') AS REQUESTED_AT,
          (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r WHERE r.ORDER_ID=o.ORDER_ID
             AND r.SHIPMENT_REQUEST_REASON_CD='ORDER' AND r.SHIPMENT_REQUEST_STATUS_CD<>'CANCELED') AS REQUESTS,
          (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r WHERE r.ORDER_ID=o.ORDER_ID
             AND r.SHIPMENT_REQUEST_REASON_CD='ORDER' AND r.SHIPMENT_REQUEST_STATUS_CD='READY'
             AND r.ACTIVE_HOLD_CNT=0) AS READY,
          (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r WHERE r.ORDER_ID=o.ORDER_ID
             AND r.SHIPMENT_REQUEST_STATUS_CD<>'CANCELED' AND r.ACTIVE_HOLD_CNT>0) AS REQUEST_HELD,
          (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r WHERE r.ORDER_ID=o.ORDER_ID
             AND r.SHIPMENT_REQUEST_STATUS_CD='WAITING_STOCK') AS WAITING_STOCK,
          (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r JOIN DLV_SHIPMENT_REQUEST_ITEM ri
             ON ri.SHIPMENT_REQUEST_ID=r.SHIPMENT_REQUEST_ID WHERE r.ORDER_ID=o.ORDER_ID
             AND r.SHIPMENT_REQUEST_STATUS_CD<>'CANCELED'
             AND (ri.OUT_OF_STOCK_QTY>0 OR ri.CANCEL_PENDING_QTY>0 OR ri.CANCELED_QTY>0 OR ri.SHIPPED_QTY>0)) AS EXCEPTIONS
        FROM ORD_ORDER o WHERE o.ORDER_ID=?
        """;
    static long n(Map<String,Object> r, String key) { Object value=r.get(key); return value instanceof Boolean b ? (b ? 1 : 0) : ((Number)value).longValue(); }
    static String reason(Map<String,Object> r) {
        if (r.get("PAYMENT_COMPLETED_AT") == null) return "UNPAID";
        if (n(r,"HELD") != 0 || n(r,"REQUEST_HELD") != 0) return "HELD";
        if (n(r,"WAITING_STOCK") != 0) return "WAITING_STOCK";
        if (n(r,"OTHER_ITEMS") != 0) return "OTHER_STATE";
        if (n(r,"EXCEPTIONS") != 0) return "EXCEPTION";
        if (n(r,"REQUESTS") != 1 || n(r,"READY") != 1) return "REQUEST_NOT_READY";
        if (r.get("DUE") == null) return "NO_DEADLINE";
        return "READY";
    }
    static LocalDateTime shipAt(BusinessCalendar calendar, Map<String,Object> r) {
        var paid = ((java.sql.Timestamp)r.get("PAYMENT_COMPLETED_AT")).toLocalDateTime();
        var due = ((java.sql.Date)r.get("DUE")).toLocalDate();
        int days = (int)(1 + n(r,"ORDER_ID") % 2);
        var day = calendar.plusBusinessDays(paid.toLocalDate(), days);
        if (day.isAfter(due)) day = calendar.plusBusinessDays(paid.toLocalDate(), 1);
        if (day.isAfter(due)) throw new IllegalStateException("1영업일도 공급 기한 밖");
        return day.atTime(9, 0).plusSeconds(Math.floorMod(n(r,"ORDER_ID") * 7919, 8 * 3600));
    }
    static void run(ConfigurableApplicationContext ctx, LocalDateTime at, int limit, int workers) throws Exception {
        var s = new DemoOrders.Scenario(ctx);
        var calendar = ctx.getBean(BusinessCalendar.class);
        var mapper = new ObjectMapper();
        // 주문 생성기와 같은 잠금: 오늘 생성/알림/출고와 중복 실행되지 않는다.
        try (var c = ctx.getBean(javax.sql.DataSource.class).getConnection(); var lock = c.createStatement()) {
            try (var rs = lock.executeQuery("SELECT GET_LOCK('expo-orders-v1',0)")) {
                if (!rs.next() || rs.getInt(1)!=1) throw new IllegalStateException("다른 실행기 동작 중");
            }
            try {
                Plan plan;
                if (Files.exists(manifest)) {
                    plan = mapper.readValue(manifest.toFile(), Plan.class);
                    if (!plan.section().equals("밀린 출고") || !plan.asOf().equals(at.toString())
                            || new HashSet<>(plan.orders()).size()!=plan.orders().size()
                            || !plan.orders().containsAll(plan.reserved()) || plan.reserved().size()>60)
                        throw new IllegalArgumentException("출고 명세/기준시각 불일치");
                } else {
                    var ids = s.jdbc.queryForList("""
                        SELECT o.ORDER_ID FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL
                        AND o.PAYMENT_COMPLETED_AT<=? AND EXISTS (SELECT 1 FROM ORD_ORDER_ITEM i
                        JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID=i.ORDER_ITEM_ID WHERE i.ORDER_ID=o.ORDER_ID
                        AND d.ORDER_ITEM_STATUS_CD IN ('PAID','SHIPMENT_REQUESTED'))
                        ORDER BY o.PAYMENT_COMPLETED_AT DESC,o.ORDER_ID DESC
                        """, Long.class, at);
                    var reserved = new ArrayList<Long>();
                    for (long id:ids) {
                        var row = s.jdbc.queryForMap(ROW,id);
                        if (reserved.size()<60 && reason(row).equals("READY")
                                && ((java.sql.Date)row.get("DUE")).toLocalDate().isAfter(at.toLocalDate())) reserved.add(id);
                    }
                    plan = new Plan("밀린 출고",at.toString(),ids,List.copyOf(reserved));
                    Files.writeString(manifest,mapper.writerWithDefaultPrettyPrinter().writeValueAsString(plan),StandardOpenOption.CREATE_NEW);
                }
                var jobs = new ArrayList<Long>();
                for (long id:plan.orders()) {
                    var row = s.jdbc.queryForMap(ROW,id);
                    if (!reason(row).equals("READY")) continue;
                    if (plan.reserved().contains(id) && ((java.sql.Date)row.get("DUE")).toLocalDate().isAfter(at.toLocalDate())) continue;
                    try { if (shipAt(calendar,row).isAfter(at)) continue; }
                    catch (IllegalStateException ex) { continue; }
                    if (jobs.size()<limit) jobs.add(id);
                }
                var failed = new AtomicInteger();
                var done = new AtomicInteger();
                var failures = new ConcurrentHashMap<Long,String>();
                try (var executor = Executors.newFixedThreadPool(workers)) {
                    var futures = new ArrayList<Future<?>>();
                    // 각 주문의 출고 단계 전체를 트랜잭션으로 묶어 실패하면 상태와 재고를 함께 되돌린다.
                    for (long id:jobs) futures.add(executor.submit(() -> {
                        var local = new DemoOrders.Scenario(ctx);
                        var tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
                        try {
                            var row=local.jdbc.queryForMap(ROW,id);
                            if (!reason(row).equals("READY")) throw new IllegalStateException("선정 뒤 상태 변경: "+reason(row));
                            var ship=shipAt(calendar,row);
                            if (((java.sql.Timestamp)row.get("REQUESTED_AT")).toLocalDateTime().isAfter(ship))
                                throw new IllegalStateException("REQUEST_AFTER_SHIP");
                            local.clock.set(ship.minusMinutes(1));
                            var order=new DemoOrders.Order(ExpoOrders.member(n(row,"MEMBER_ID"),0),SalesChannel.valueOf((String)row.get("SALES_CHANNEL_CD")));
                            order.orderId=id; order.orderNo=(String)row.get("ORDER_NO");
                            // 미교부이면 기존 통지를 보내거나 서비스로 요청한 뒤 가짜 업체 도달 결과를 반영한다.
                            synchronized (ExpoBacklog.class) {
                                ExpoOrders.notices(local,tx,ctx.getBean(com.shop.order.service.OrderNotices.class),order);
                                ExpoOrders.deliverNotices(local,order);
                                if (local.jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID=?",java.sql.Timestamp.class,id)==null) {
                                    com.shop.common.actor.ActorContext.runAs(DemoOrders.WORKER, () ->
                                        ctx.getBean(com.shop.order.service.OrderNoticeAdminService.class).resendContract(order.orderNo));
                                    ExpoOrders.deliverNotices(local,order);
                                }
                            }
                            var issued=local.jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID=?",java.sql.Timestamp.class,id);
                            if (issued==null || issued.toLocalDateTime().isAfter(ship)) throw new IllegalStateException("CONTRACT_NOT_ISSUED_BEFORE_SHIP");
                            local.clock.set(ship);
                            tx.executeWithoutResult(t -> local.ship(order));
                            done.incrementAndGet();
                            System.out.println("EXPO_BACKLOG_DONE order-id="+id+" ship-at="+ship);
                        } catch (RuntimeException ex) {
                            failed.incrementAndGet();
                            String message=DemoOrders.Scenario.message(ex);
                            failures.put(id,message.contains("CONTRACT_NOT_ISSUED_BEFORE_SHIP")?"CONTRACT_AFTER_SHIP_OR_UNISSUED":message.contains("REQUEST_AFTER_SHIP")?"REQUEST_AFTER_SHIP":"SERVICE_FAILURE");
                            System.err.println("EXPO_BACKLOG_FAILED order-id="+id+" reason="+DemoOrders.Scenario.message(ex));
                        }
                    }));
                    for (var f:futures) f.get();
                }
                var counts=new TreeMap<String,Integer>();
                for (long id:plan.orders()) {
                    var row=s.jdbc.queryForMap(ROW,id);
                    int left=s.jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID=i.ORDER_ITEM_ID WHERE i.ORDER_ID=? AND d.ORDER_ITEM_STATUS_CD IN ('PAID','SHIPMENT_REQUESTED')",Integer.class,id);
                    if(left==0) continue;
                    String why=reason(row);
                    if(why.equals("READY")) {
                        if(plan.reserved().contains(id) && ((java.sql.Date)row.get("DUE")).toLocalDate().isAfter(at.toLocalDate())) why="RESERVED_RECENT";
                        else try { why=shipAt(calendar,row).isAfter(at)?"NOT_YET_DUE":"READY_NEXT_BATCH"; }
                        catch(IllegalStateException ex) { why="NO_VALID_BUSINESS_DAY"; }
                    }
                    why=failures.getOrDefault(id,why);
                    counts.merge(why,1,Integer::sum);
                }
                System.out.println("EXPO_BACKLOG_RESULT succeeded="+done+" failed="+failed+" remaining="+counts.values().stream().mapToInt(Integer::intValue).sum()+" reasons="+counts);
                if(failed.get()>0) throw new IllegalStateException("출고 실패: 같은 명세로 재개 필요");
            } finally { lock.executeQuery("SELECT RELEASE_LOCK('expo-orders-v1')").close(); }
        }
    }
}
