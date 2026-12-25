package com.shop.courier.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.persistence.Audited;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.mapper.TrackingMonitorMapper;
import com.shop.courier.mapper.TrackingMonitorMapper.Quiet;
import com.shop.delivery.DeliveryPolicy;
import com.shop.delivery.service.ShipmentTrackingService;
import com.shop.pickup.service.PickupBookingService;
import com.shop.pickup.service.PickupTrackingService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.IntSupplier;

/**
 * 배송이 끝나지 않은 박스를 챙기는 두 작업.
 * <ul>
 *   <li>DLV_TRACKING_POLL (10분마다): 출고와 회수 박스를 정한 간격(DC-274 B, 60분)이 지나면 택배사에 다시 묻고, 답을 잃은 회수 접수를 확인한다.
 *       접수를 새로 보내지는 않는다. 다시 움직인 박스와 접수된 요청의 예외는 여기서 닫는다.</li>
 *   <li>DLV_STALL_MONITOR (매일 09:00): 새 기록이 오래 없는 박스(DC-275 B, 72시간)와 목표일까지 택배사에 접수하지 못한 회수 요청(DC-276 A)을 예외 처리 목록에 올린다.</li>
 * </ul>
 * 배송이 끝난 박스는 묻지도 올리지도 않는다. 72시간을 셀 때 평일인 공휴일과 택배 휴무일은 빼고 토·일은 그대로 센다
 * (72시간이 주말을 넣어 정한 숫자, 확정설계_배송 28-7). 도서산간에 더할 시간은 답 대기(DC-278)라 지금은 똑같이 센다.
 */
@Service
public class TrackingMonitorService {

    static final String POLL = "DLV_TRACKING_POLL", STALL = "DLV_STALL_MONITOR";
    /** 한 번에 물을 박스 수. 남은 것은 10분 뒤에 이어 묻는다 */
    static final int ASK_MAX = 2000;

    private static class Stamp extends Audited {}

    private final BatchRunner runner;
    private final TrackingMonitorMapper mapper;
    private final ShipmentTrackingService shipments;
    private final PickupTrackingService pickups;
    private final PickupBookingService bookings;
    private final DeliveryPolicy policy;
    private final BusinessCalendar calendar;

    public TrackingMonitorService(BatchRunner runner, TrackingMonitorMapper mapper, ShipmentTrackingService shipments, PickupTrackingService pickups,
                                  PickupBookingService bookings, DeliveryPolicy policy, BusinessCalendar calendar) {
        this.runner = runner;
        this.mapper = mapper;
        this.shipments = shipments;
        this.pickups = pickups;
        this.bookings = bookings;
        this.policy = policy;
        this.calendar = calendar;
    }

    @Scheduled(cron = "${shop.batch.schedule.dlv-tracking-poll:0 */10 * * * *}", zone = "Asia/Seoul")
    @BatchJob(POLL)
    public BatchRunRow poll() {
        return runner.run(POLL, ctx -> {
            LocalDateTime since = ctx.now().minusMinutes(policy.trackingInquiryIntervalMinutes());
            ctx.each(mapper.findShipmentsToAsk(since, ASK_MAX), id -> "SHIPMENT:" + id, id -> ask(() -> shipments.refresh(id)));
            ctx.each(mapper.findPickupsToAsk(since, ASK_MAX), id -> "PICKUP:" + id, id -> ask(() -> pickups.refresh(id)));
            ctx.each(mapper.findPendingBookings(since, ASK_MAX), id -> "BOOKING:" + id, id -> ask(() -> bookings.checkResult(id, null)));
            LocalDateTime now = ctx.now();
            sweep(ctx, "tracking_resumed", () -> mapper.resolveShipments(new Stamp(), now) + mapper.resolvePickups(new Stamp(), now));
            sweep(ctx, "booking_caught_up", () -> mapper.resolveRequests(new Stamp(), now));
        });
    }

    /** 택배사가 답하지 않은 박스는 실패로 세고 다음 박스로 간다. 박스 구성을 사람이 골라야 하는 접수는 담당자가 접수 화면에서 확인한다 */
    private static Outcome ask(Runnable call) {
        try {
            call.run();
            return Outcome.SUCCESS;
        } catch (BusinessException e) {
            return e.code() == ErrorCode.PICKUP_BOXES_REQUIRED ? Outcome.SKIPPED : Outcome.failed(e.code().name());
        }
    }

    @Scheduled(cron = "${shop.batch.schedule.dlv-stall-monitor:0 0 9 * * *}", zone = "Asia/Seoul")
    @BatchJob(STALL)
    public BatchRunRow stall() {
        return runner.run(STALL, ctx -> {
            LocalDateTime now = ctx.now();
            Duration limit = Duration.ofHours(policy.trackingStalledHours());
            LocalDateTime before = now.minus(limit);   // 쉬는 날을 빼기 전에도 한도를 넘지 않은 박스는 읽지 않는다
            flag(ctx, "SHIPMENT", mapper.findQuietShipments(before), limit, now);
            flag(ctx, "PICKUP", mapper.findQuietPickups(before), limit, now);
            sweep(ctx, "booking_late", () -> mapper.flagLateRequests(now.toLocalDate(), new Stamp(), now));
        });
    }

    private void flag(BatchContext ctx, String kind, List<Quiet> boxes, Duration limit, LocalDateTime now) {
        List<Quiet> stalled = boxes.stream().filter(q -> openTime(q.lastAt, now).compareTo(limit) >= 0).toList();
        ctx.each(stalled, q -> kind + ":" + q.id, q ->
                (kind.equals("SHIPMENT") ? mapper.flagShipment(q, new Stamp(), now) : mapper.flagPickup(q, new Stamp(), now)) == 1 ? Outcome.SUCCESS : Outcome.SKIPPED);
    }

    /** 평일인데 택배 집화가 없는 날만 뺀 시간. 예: 12월 24일(목) 18시 → 28일(월) 9시는 87시간에서 25일 하루를 뺀 63시간 */
    Duration openTime(LocalDateTime from, LocalDateTime to) {
        Duration sum = Duration.ZERO;
        for (LocalDate d = from.toLocalDate(); !d.isAfter(to.toLocalDate()); d = d.plusDays(1)) {
            boolean weekend = d.getDayOfWeek().getValue() >= 6;
            if (!weekend && !calendar.isOpen(d, BusinessCalendar.Kind.PICKUP)) continue;
            LocalDateTime a = d.atStartOfDay().isBefore(from) ? from : d.atStartOfDay(), b = d.plusDays(1).atStartOfDay().isAfter(to) ? to : d.plusDays(1).atStartOfDay();
            sum = sum.plus(Duration.between(a, b));
        }
        return sum;
    }

    private static void sweep(BatchContext ctx, String name, IntSupplier update) {
        ctx.each(List.of(name), n -> n, n -> {
            int c = update.getAsInt();
            for (int i = 0; i < c; i++) ctx.count(n);
            return Outcome.SUCCESS;
        });
    }
}
