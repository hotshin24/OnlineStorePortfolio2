package com.shop.order.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.DelayNoticeService;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.order.domain.SupplyDeadlineItem;
import com.shop.order.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 공급 기한 감시 ORD_SUPPLY_DEADLINE_MONITOR (앱 배치 매일 09:00)와 공급 기한 목록 (주문 OC-247 A·OC-257 A·OC-361 A, 구현 IM-603 A~IM-606 A).
 * 대상은 기한이 지났거나 오늘인 미출고 주문 상품과, 기한이 다음 영업일까지인 재고 입고 대기 주문 상품. 배치와 목록이 같은 조회를 써 건수가 맞는다.
 * 같은 실행에서 기한 당일인 회원 주문 출고 요청마다 고객에게 배송 지연 안내를 먼저 보낸다 ({@link DelayNoticeService}).
 * 관리자 알림은 주문 쓰기 또는 출고 쓰기 권한이 있는 관리자마다 하루 1건, 키 ORD_SUPPLY_DEADLINE_ALERT:{기준 일자}:{관리자 ID}. 데이터는 고치지 않는다.
 */
@Service
public class SupplyDeadlineService {

    public static final String JOB = "ORD_SUPPLY_DEADLINE_MONITOR";
    /** 차단 사유 (정책명세 공급 기한 조의 순서). 재고 입고 대기·창고 작업 중은 구현이 더한 값 */
    public static final Map<String, String> REASONS;
    private static final NotificationType ALERT = NotificationType.ORD_SUPPLY_DEADLINE_ALERT;
    private static final int PAGE_MAX = 100;
    private static final Logger log = LoggerFactory.getLogger(SupplyDeadlineService.class);

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("NO_REQUEST", "출고 요청 없음");
        m.put("CONTRACT_NOT_ISSUED", "서면 미교부");
        m.put("REQUEST_HELD", "출고 요청 보류");
        m.put("WAITING_STOCK", "재고 입고 대기");
        m.put("NOT_RELEASED", "작업 지시 전");
        m.put("SHORTAGE_PENDING", "결품 대기");
        m.put("WAREHOUSE_WORKING", "창고 작업 중");
        REASONS = Collections.unmodifiableMap(m);
    }

    /** 목록 1행. timing: OVERDUE 기한 지남, DUE_TODAY 오늘, UPCOMING 다음 영업일까지(재고 입고 대기만) */
    public record Item(long orderItemId, String orderNo, String orderItemNo, String styleNm, String colorNm, String sizeNm, LocalDate supplyActionDueDt, String timing,
                       int orderQty, int canceledQty, int shippedQty, int remainingQty, String blockReasonCd, String holdReasonCd,
                       Long shipmentRequestId, String shipmentRequestStatusCd) {}

    /** 건수는 사유 조건과 상관없이 전체. totalCnt만 사유 조건을 적용한 수 */
    public record Result(LocalDate baseDt, int overdueCnt, int dueTodayCnt, int upcomingCnt, Map<String, Integer> reasonCnts,
                         int page, int size, int totalCnt, List<Item> items) {}

    private final BatchRunner runner;
    private final OrderMapper mapper;
    private final BusinessCalendar calendar;
    private final NotificationService notifications;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final DelayNoticeService delays;

    public SupplyDeadlineService(BatchRunner runner, OrderMapper mapper, BusinessCalendar calendar, NotificationService notifications, Clock clock,
                                 PlatformTransactionManager tm, DelayNoticeService delays) {
        this.delays = delays;
        this.runner = runner;
        this.mapper = mapper;
        this.calendar = calendar;
        this.notifications = notifications;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public Result list(String reason, int page, int size) {
        if (reason != null && !REASONS.containsKey(reason)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "차단 사유는 " + REASONS.keySet() + " 중 하나입니다.");
        if (page < 1 || size < 1 || size > PAGE_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, "쪽 번호는 1 이상, 쪽 크기는 1~" + PAGE_MAX + "입니다.");
        LocalDate today = LocalDate.now(clock);
        List<SupplyDeadlineItem> all = find(today);
        Counts c = count(all, today);
        List<SupplyDeadlineItem> rows = reason == null ? all : all.stream().filter(i -> reason.equals(i.blockReasonCd)).toList();
        List<Item> items = rows.stream().skip((long) (page - 1) * size).limit(size).map(i -> new Item(i.orderItemId, i.orderNo, i.orderItemNo, i.styleNm, i.colorDisplayNm,
                i.sizeNm, i.supplyActionDueDt, timing(i, today), i.orderQty, i.canceledQty, i.shippedQty, i.remainingQty(), i.blockReasonCd, i.holdReasonCd,
                i.shipmentRequestId, i.shipmentRequestStatusCd)).toList();
        return new Result(today, c.overdue, c.today, c.upcoming, c.reasons, page, size, rows.size(), items);
    }

    @Scheduled(cron = "${shop.batch.schedule.ord-supply-deadline-monitor:0 0 9 * * *}")
    @BatchJob(JOB)
    public BatchRunRow monitor() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDate today = ctx.now().toLocalDate();
        int notices = delays.noticeDueToday(today);   // 고객에게 지연 안내 (배송 DC-232 B)
        if (notices > 0) ctx.note("delay_notices", Map.of("count", notices));
        List<SupplyDeadlineItem> items = find(today);
        if (items.isEmpty()) return;
        Counts c = count(items, today);
        Set<Long> to = new TreeSet<>(notifications.activeAdminsWithPermission("ORD_ORDER", "WRITE"));
        to.addAll(notifications.activeAdminsWithPermission("DLV_SHIPMENT", "WRITE"));   // 사유가 고객 응대와 물류에 걸쳐 있음 (IM-605 A)
        Map<String, Object> note = new LinkedHashMap<>();
        note.put("overdue", c.overdue);
        note.put("due_today", c.today);
        note.put("waiting_stock_upcoming", c.upcoming);
        note.put("reasons", c.reasons);
        note.put("recipients", to.size());
        ctx.note("supply_deadline", note);
        if (to.isEmpty()) {
            log.warn("공급 기한 감시: 받는 관리자가 없음 (주문 상품 {}건)", items.size());
            return;
        }
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("기준일자", today.toString());
        vars.put("지난건수", Integer.toString(c.overdue));
        vars.put("오늘건수", Integer.toString(c.today));
        vars.put("입고대기건수", Integer.toString(c.upcoming));
        StringJoiner reasons = new StringJoiner(", ");
        c.reasons.forEach((k, n) -> reasons.add(REASONS.get(k) + " " + n + "건"));
        vars.put("사유요약", reasons.toString());
        String day = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        tx.executeWithoutResult(s -> {
            for (long admin : to) notifications.request(ALERT, Recipient.admin(admin), ALERT.name() + ":" + day + ":" + admin, null, null, vars);
        });
    }

    private List<SupplyDeadlineItem> find(LocalDate today) {
        return mapper.findSupplyDeadlineItems(today, calendar.plusBusinessDays(today, 1));
    }

    private static String timing(SupplyDeadlineItem i, LocalDate today) {
        int d = i.supplyActionDueDt.compareTo(today);
        return d < 0 ? "OVERDUE" : d == 0 ? "DUE_TODAY" : "UPCOMING";
    }

    private record Counts(int overdue, int today, int upcoming, Map<String, Integer> reasons) {}

    private static Counts count(List<SupplyDeadlineItem> items, LocalDate today) {
        Map<String, Integer> t = new HashMap<>();
        Map<String, Integer> found = new HashMap<>();
        for (SupplyDeadlineItem i : items) {
            t.merge(timing(i, today), 1, Integer::sum);
            found.merge(i.blockReasonCd, 1, Integer::sum);
        }
        Map<String, Integer> reasons = new LinkedHashMap<>();
        REASONS.keySet().forEach(k -> { if (found.containsKey(k)) reasons.put(k, found.get(k)); });
        return new Counts(t.getOrDefault("OVERDUE", 0), t.getOrDefault("DUE_TODAY", 0), t.getOrDefault("UPCOMING", 0), reasons);
    }
}
