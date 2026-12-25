package com.shop.delivery.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.carrier.CourierException;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.domain.ShipmentTrackingEventRow;
import com.shop.delivery.domain.ShipmentTrackingLogRow;
import com.shop.delivery.domain.ShipmentWaybillRow;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.delivery.mapper.ShipmentTrackingMapper;
import com.shop.delivery.service.DeliveryCompletionService.Locked;
import com.shop.delivery.tracking.ShipmentReplay;
import com.shop.delivery.tracking.ShipmentTrackingClient;
import com.shop.delivery.tracking.WaybillStep;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 출고 추적 (배송 DC-20 B, DC-132 A~DC-138 A, DC-263 A). 택배사 기록을 그대로 저장하고, 그 박스의 기록 전부로 상태를 다시 정한다.
 * <ul>
 *   <li>배송 완료가 되면 관리자가 넣은 것과 같은 코드로 출고와 주문 상품을 배송 완료로 바꾼다 (계기 WAYBILL_DELIVERED).</li>
 *   <li>배송 완료·반송 완료·분실로 끝난 박스는 늦게 온 기록이 되돌리지 않는다. 앞뒤가 맞지 않으면 운송장 예외로 올려 사람이 본다 (DC-269 A).</li>
 *   <li>관리자가 되돌리며 무효로 한 기록은 다시 와도 무효 그대로다 (DC-136 A, DC-188 A).</li>
 *   <li>잠금 순서는 배송 완료 입력과 같다: 주문 → 주문 상품 상세 → 출고 → 운송장 (DC-159 A). 택배사 호출은 잠금 밖에서 한다.</li>
 * </ul>
 */
@Service
public class ShipmentTrackingService {

    /** 가짜 택배사의 코드 → 우리 상태. 실제 코드표는 계약 뒤에 넣는다 [확인 필요: 택배사 계약] */
    static final Map<String, WaybillStep> CODES = Map.of("11", WaybillStep.PICKED_UP, "41", WaybillStep.IN_TRANSIT, "82", WaybillStep.OUT_FOR_DELIVERY,
            "84", WaybillStep.DELIVERY_FAILED, "91", WaybillStep.DELIVERED, "71", WaybillStep.COURIER_RETURNING, "72", WaybillStep.COURIER_RETURNED, "99", WaybillStep.LOST);
    private static final Set<String> FAILURES = Set.of("RECIPIENT_ABSENT", "ADDRESS_UNCLEAR", "ACCESS_UNAVAILABLE", "RECIPIENT_REFUSED");
    private static final Set<String> HANDOVERS = Set.of("SELF", "PROXY", "SECURITY_OFFICE", "PARCEL_LOCKER", "DOOR");
    /** 택배사와 우리 서버의 시계 차이로 보는 시간. 회수 추적과 같다 */
    private static final int MAX_FUTURE_MINUTES = 5;

    private final DeliveryMapper delivery;
    private final ShipmentTrackingMapper mapper;
    private final DeliveryCompletionService completion;
    private final WarehouseWorkService work;
    private final DeliveryHistory history;
    private final DeliveryNotices notices;
    private final ShipmentTrackingClient courier;
    private final TransactionTemplate tx;
    private final TransactionTemplate own;
    private final Clock clock;

    public ShipmentTrackingService(DeliveryMapper delivery, ShipmentTrackingMapper mapper, DeliveryCompletionService completion, WarehouseWorkService work,
                                   DeliveryHistory history, DeliveryNotices notices, ShipmentTrackingClient courier, PlatformTransactionManager tm, Clock clock) {
        this.delivery = delivery;
        this.mapper = mapper;
        this.completion = completion;
        this.work = work;
        this.history = history;
        this.notices = notices;
        this.courier = courier;
        this.tx = new TransactionTemplate(tm);
        this.own = new TransactionTemplate(tm);
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /** @param rejected 앞날이거나 송장보다 오래된 기록, 같은 번호인데 시각이 다른 기록 */
    public record TrackingResult(String shipmentWaybillStatusCd, String shipmentStatusCd, int stored, int duplicated, int rejected, boolean needsManualCheck) {}

    /** 택배사에 물어 새 기록을 받는다 */
    public TrackingResult refresh(long waybillId) {
        ShipmentWaybillRow w = delivery.findWaybill(waybillId);
        if (w == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        ShipmentTrackingLogRow log = new ShipmentTrackingLogRow();
        log.requestedAt = now();
        log.externalVendorId = w.externalVendorId;
        log.courierApiTypeCd = "TRACKING_INQUIRY";
        log.apiCallResultCd = "IN_PROGRESS";
        log.shipmentWaybillId = waybillId;
        log.trackingNo = w.trackingNo;
        own.executeWithoutResult(t -> mapper.insertLog(log));
        List<ShipmentTrackingClient.Event> events;
        try {
            events = courier.track(w.trackingNo);
        } catch (CourierException e) {
            finish(log, "FAILURE", null);
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사에서 배송 기록을 읽지 못했습니다. 잠시 뒤 다시 해 주세요.");
        }
        TrackingResult r = receive(waybillId, events, "POLLING", log);
        finish(log, "SUCCESS", r);
        return r;
    }

    private void finish(ShipmentTrackingLogRow log, String resultCd, TrackingResult r) {
        LocalDateTime now = now();
        log.apiCallResultCd = resultCd;
        log.respondedAt = now.isBefore(log.requestedAt) ? log.requestedAt : now;
        log.elapsedMillisecondCnt = Duration.between(log.requestedAt, log.respondedAt).toMillis();
        if (r != null) {
            log.receivedEventCnt = r.stored() + r.duplicated() + r.rejected();
            log.storedEventCnt = r.stored();
            log.duplicateEventCnt = r.duplicated();
            log.rejectedEventCnt = r.rejected();
        }
        own.executeWithoutResult(t -> mapper.updateLog(log));
    }

    /** 받은 기록을 저장하고 상태를 다시 정한다. 같은 기록이 다시 와도 한 번만 저장된다 */
    TrackingResult receive(long waybillId, List<ShipmentTrackingClient.Event> received, String channelCd, ShipmentTrackingLogRow log) {
        return tx.execute(t -> {
            LocalDateTime now = now();
            Locked k = completion.lock(waybillId);
            ShipmentWaybillRow w = k.waybill();
            List<ShipmentTrackingEventRow> all = new ArrayList<>(mapper.findEvents(waybillId));
            Map<String, ShipmentTrackingEventRow> known = new HashMap<>();
            Map<String, LocalDateTime> ids = new HashMap<>();
            for (ShipmentTrackingEventRow e : all) {
                known.put(e.key(), e);
                if (e.courierEventIdVal != null) ids.put(e.courierEventIdVal, e.eventOccurredAt);
            }
            List<ShipmentTrackingEventRow> fresh = new ArrayList<>();
            int dup = 0, rejected = 0;
            boolean mismatched = false;
            for (ShipmentTrackingClient.Event x : received) {
                LocalDateTime at = x.occurredAt() == null ? null : x.occurredAt().truncatedTo(ChronoUnit.SECONDS);
                if (x.code() == null || at == null || at.isAfter(now.plusMinutes(MAX_FUTURE_MINUTES)) || at.isBefore(w.waybillIssuedAt.truncatedTo(ChronoUnit.SECONDS))) {
                    rejected++;
                    continue;
                }
                if (x.eventId() != null && ids.containsKey(x.eventId()) && !ids.get(x.eventId()).equals(at)) {   // 같은 번호인데 시각이 다름 (DC-133 A)
                    rejected++;
                    mismatched = true;
                    continue;
                }
                ShipmentTrackingEventRow e = row(waybillId, x, at, channelCd, log, now);
                if (known.putIfAbsent(e.key(), e) != null) {
                    mapper.countDuplicate(e);
                    dup++;
                    continue;
                }
                if (x.eventId() != null) ids.put(x.eventId(), at);
                fresh.add(e);
                all.add(e);
            }
            boolean flagged = decide(k, all, fresh, mismatched, now);
            return new TrackingResult(w.shipmentWaybillStatusCd, k.shipment().shipmentStatusCd, fresh.size(), dup, rejected, flagged);
        });
    }

    private static ShipmentTrackingEventRow row(long waybillId, ShipmentTrackingClient.Event x, LocalDateTime at, String channelCd, ShipmentTrackingLogRow log, LocalDateTime now) {
        ShipmentTrackingEventRow e = new ShipmentTrackingEventRow();
        e.shipmentWaybillId = waybillId;
        e.eventOccurredAt = at;
        e.eventDedupKeyVal = x.eventId() != null ? x.eventId()
                : x.code() + "|" + at + "|" + (x.locationCd() == null ? "" : x.locationCd()) + "|" + (x.sequenceNo() == null ? "" : x.sequenceNo());
        e.eventSourceCd = "COURIER";
        e.courierEventCd = x.code();
        e.courierEventNm = masked(x.name(), 100);
        WaybillStep step = CODES.get(x.code());
        e.waybillStatusCd = step == null ? null : step.name();
        e.receivedAt = now;
        e.locationNm = masked(x.location(), 34);
        e.courierLocationCd = x.locationCd();
        e.courierIngestChannelCd = channelCd;
        e.courierEventIdVal = x.eventId();
        e.courierEventSequenceNo = x.sequenceNo();
        if (log != null) {
            e.sourceInterfaceLogId = log.courierInterfaceLogId;
            e.sourceInterfaceRequestedAt = log.requestedAt;
        }
        if (step == WaybillStep.DELIVERY_FAILED) {
            e.courierFailureReasonCd = x.failureCode();
            e.deliveryFailureReasonCd = x.failureCode() != null && FAILURES.contains(x.failureCode()) ? x.failureCode() : "OTHER";
            e.deliveryAttemptNo = x.attemptNo() == null || x.attemptNo() < 1 ? null : x.attemptNo();
            e.redeliveryScheduledDt = x.redeliveryDt();
        }
        if (step == WaybillStep.DELIVERED) {
            e.receiptMethodCd = x.handoverMethod() != null && HANDOVERS.contains(x.handoverMethod()) ? x.handoverMethod() : null;
            e.deliveryProofRefVal = x.proofRef();
        }
        return e;
    }

    /** 택배사가 보낸 이름과 위치에 섞인 기사 이름과 전화번호를 가린다 (DC-263 A) */
    static String masked(String s, int max) {
        if (s == null) return null;
        String t = s.replaceAll("\\d{2,4}[- ]?\\d{3,4}[- ]?\\d{4}", "***").replaceAll("[가-힣]{2,4}\\s*(기사|배송원)", "$1");
        return t.length() > max ? t.substring(0, max) : t;
    }

    // ---------------------------------------------------------------- 상태 다시 정하기

    static ShipmentReplay.Outcome replay(List<ShipmentTrackingEventRow> events, boolean withFinals) {
        return ShipmentReplay.decide(events.stream().filter(ShipmentTrackingEventRow::counts)
                .map(e -> new ShipmentReplay.Event(e.key(), e.eventOccurredAt, e.courierEventSequenceNo, WaybillStep.valueOf(e.waybillStatusCd)))
                .filter(e -> withFinals || !e.step().isFinal()).toList());
    }

    /** @return 이번에 받은 것 때문에 사람이 봐야 하는지 */
    private boolean decide(Locked k, List<ShipmentTrackingEventRow> all, List<ShipmentTrackingEventRow> fresh, boolean mismatched, LocalDateTime now) {
        ShipmentRow s = k.shipment();
        ShipmentWaybillRow w = k.waybill();
        WaybillStep current = WaybillStep.valueOf(w.shipmentWaybillStatusCd);
        String before = w.shipmentWaybillStatusCd;
        ShipmentReplay.Outcome o = replay(all, true);
        String reason = o.contradictory() ? "COURIER_RECONCILIATION_MISMATCH" : null;
        ShipmentTrackingEventRow basis = find(all, o.basisKey());
        WaybillStep next = o.step();

        boolean departed = s.shippedAt != null && !"DISPATCH_VOIDED".equals(s.shipmentStatusCd);
        if (current.isFinal()) {
            // 끝난 결과는 자동으로 바꾸지 않는다 (DC-269 A)
            if (current == WaybillStep.WAYBILL_CANCELED ? next != WaybillStep.WAYBILL_ISSUED : next.isFinal() && next != current) reason = "COURIER_RECONCILIATION_MISMATCH";
            // 수기로 넣은 배송 완료 날짜와 택배사 기록의 날짜가 다름: 청약철회와 자동 확정의 기준일이라 사람이 본다
            if (current == WaybillStep.DELIVERED && next == current && !basis.eventOccurredAt.toLocalDate().equals(w.deliveredAt.toLocalDate())) reason = "COURIER_RECONCILIATION_MISMATCH";
            next = current;
        } else if (!departed) {   // 창고 출발 확정 전에 택배사가 먼저 움직임. 출발을 확정하면 다음 조회에서 반영된다
            if (next != WaybillStep.WAYBILL_ISSUED) reason = "OTHER";
            next = current;
        } else if (next == WaybillStep.DELIVERED && basis.eventOccurredAt.isBefore(s.shippedAt)) {   // 우리 출고 일시보다 이른 배송 완료
            reason = "COURIER_RECONCILIATION_MISMATCH";
            o = replay(all, false);
            basis = find(all, o.basisKey());
            next = o.step();
        }
        boolean applied = next != current;
        if (applied && next == WaybillStep.LOST) reason = "OTHER";               // 배송 사고 등록은 담당자가 한다
        if (applied && next == WaybillStep.COURIER_RETURNED) reason = "OTHER";   // 돌아온 상품의 입고 확인
        if (applied && next == WaybillStep.DELIVERY_FAILED && "ADDRESS_UNCLEAR".equals(basis.deliveryFailureReasonCd)) reason = "ADDRESS_CHECK";
        if (mismatched) reason = "COURIER_RECONCILIATION_MISMATCH";
        if (fresh.stream().anyMatch(e -> e.waybillStatusCd == null)) reason = "COURIER_CODE_UNMAPPED";

        for (ShipmentTrackingEventRow e : fresh) {
            e.previousWaybillStatusCd = before;
            e.statusDecidedAt = now;
            e.statusDecisionCd = judged(e, applied ? basis : null, current, next, o.contradictory(), departed);
            mapper.insertEvent(e);
        }

        boolean changed = false;
        if (departed && current != WaybillStep.WAYBILL_CANCELED) {
            if (o.pickedUpAt() != null && w.pickedUpAt == null && (w.deliveredAt == null || !o.pickedUpAt().isAfter(w.deliveredAt))) {
                w.pickedUpAt = o.pickedUpAt();
                w.expectedDeliveryDt = work.expectedDeliveryDt(w.pickedUpAt.toLocalDate(), s.remoteAreaCd);   // 집화 일자로 다시 계산 (DC-26 A, DC-231 A)
                changed = true;
            }
            if (o.outForDeliveryAt() != null && !o.outForDeliveryAt().equals(w.outForDeliveryAt)) {
                w.outForDeliveryAt = o.outForDeliveryAt();
                changed = true;
            }
        }
        // 이미 확인을 마친 예외를 조회할 때마다 다시 올리지 않게, 새 기록이 있거나 상태가 바뀔 때만 올린다
        boolean flag = reason != null && (!fresh.isEmpty() || applied || mismatched);
        if (flag && (w.manualCheckFlaggedAt == null || w.manualCheckResolvedAt != null)) {   // 열려 있는 예외(예: 끝나지 않은 송장 취소)는 덮지 않는다
            w.shipmentWaybillManualCheckReasonCd = reason;
            w.manualCheckFlaggedAt = now;
            w.manualCheckResolvedAt = null;
            changed = true;
        }
        if (!applied && !changed) return flag;

        ShipmentTrackingEventRow cause = null;
        if (applied) {
            cause = fresh.contains(basis) ? basis : redecided(w.shipmentWaybillId, next, basis, all, before, now);
            w.shipmentWaybillStatusCd = next.name();
            w.statusEventOccurredAt = basis.eventOccurredAt;
            if (next == WaybillStep.DELIVERED) {
                w.deliveredAt = basis.eventOccurredAt;
                w.deliveryEvidenceCourierEventRawVal = basis.courierEventCd;
                w.deliveryEvidenceLocationNm = basis.locationNm;
                w.deliveryHandoverMethodCd = basis.receiptMethodCd;
                w.deliveryEvidenceProofRefVal = basis.deliveryProofRefVal;
                if (w.carrierCancelOpen()) w.manualCheckResolvedAt = now;   // 배달됐으면 취소하다 만 송장이 아니다 (수기 입력과 같음)
            }
        }
        w.expectStatusCd = before;
        w.expectRowVer = w.rowVer;
        if (mapper.updateWaybill(w) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "운송장이 다른 처리에서 바뀌었습니다.");
        if (!applied) return flag;

        String shipmentBefore = s.shipmentStatusCd;
        switch (next) {
            case DELIVERED -> s.deliveredWaybillCnt++;
            case COURIER_RETURNED -> s.courierReturnedWaybillCnt++;
            case LOST -> s.lostWaybillCnt++;
            default -> { }
        }
        completion.recompute(s, now);
        if (!shipmentBefore.equals(s.shipmentStatusCd) || next.isFinal()) {
            completion.writeShipment(s, shipmentBefore);
            if (!shipmentBefore.equals(s.shipmentStatusCd)) history.shipmentByCourier(s, shipmentBefore, w.shipmentWaybillId, cause.trackingEventId, basis.eventOccurredAt);
        }
        if (next == WaybillStep.DELIVERED) {
            completion.judgeOrders(k, "WAYBILL_DELIVERED", "택배사 배송 완료 기록 (운송장 ID " + w.shipmentWaybillId + ")", now);
            notices.delivered(w.shipmentWaybillId, k.orders().values(), w.trackingNo, w.deliveredAt);
            completion.receivedChanged(k, now);
        }
        return flag;
    }

    private static ShipmentTrackingEventRow find(List<ShipmentTrackingEventRow> all, String key) {
        return key == null ? null : all.stream().filter(e -> e.counts() && e.key().equals(key)).findFirst().orElseThrow();
    }

    private static String judged(ShipmentTrackingEventRow e, ShipmentTrackingEventRow basis, WaybillStep current, WaybillStep next, boolean contradictory, boolean departed) {
        if (e.waybillStatusCd == null) return "UNMAPPED_CODE";
        if (e == basis) return "APPLIED";
        if (current == WaybillStep.WAYBILL_CANCELED) return "CANCELED_WAYBILL";
        WaybillStep step = WaybillStep.valueOf(e.waybillStatusCd);
        if (step == next) return "STATUS_UNCHANGED";
        if (current.isFinal()) return step.isFinal() ? "INVALID_TRANSITION" : "STALE_EVENT";
        if (!departed || (contradictory && step.isFinal())) return "ORDER_UNCERTAIN";
        return basis != null && e.eventOccurredAt.isAfter(basis.eventOccurredAt) ? "INVALID_TRANSITION" : "STALE_EVENT";
    }

    /** 전에 저장한 기록으로 상태가 정해지면 "시스템" 재판정 행을 남긴다. 다음 판정의 근거에는 넣지 않는다 (26-3) */
    private ShipmentTrackingEventRow redecided(long waybillId, WaybillStep next, ShipmentTrackingEventRow basis, List<ShipmentTrackingEventRow> all, String before, LocalDateTime now) {
        long trigger = all.stream().filter(x -> x.trackingEventId != null).mapToLong(x -> x.trackingEventId).max().orElse(0);
        ShipmentTrackingEventRow e = new ShipmentTrackingEventRow();
        e.shipmentWaybillId = waybillId;
        e.eventDedupKeyVal = "REDECIDE:" + trigger;
        e.eventSourceCd = "SYSTEM";
        e.waybillStatusCd = next.name();
        e.eventOccurredAt = basis.eventOccurredAt;
        e.receivedAt = now;
        e.statusDecisionCd = "APPLIED";
        e.statusDecidedAt = now;
        e.previousWaybillStatusCd = before;
        mapper.insertEvent(e);
        return e;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
