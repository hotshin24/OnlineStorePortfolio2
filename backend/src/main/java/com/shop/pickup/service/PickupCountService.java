package com.shop.pickup.service;

import com.shop.common.web.BusinessException;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import com.shop.pickup.service.PickupSync.Cause;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 창고에서 하는 일: 박스 도착 입력, 수량 세기, 정정, 부족 원인 나누기, 분실 확정, 초과 상품 처리 (배송 DC-245 A~DC-251 A, DC-268 A).
 * 모든 박스를 세고 차이를 나누면 회수가 끝난다. 창고에 온 상품의 재고와 환불은 반품 확인이 한다. 택배사가 잃어버린 상품만 회수가 끝날 때 환불한다(CL-219 A).
 */
@Service
public class PickupCountService {

    public record CountLine(long pickupRequestItemId, int countedQty, int damagedQty) {}

    private static final Set<String> METHODS = Set.of("BARCODE_SCAN", "MANUAL_COUNT");
    private static final Set<String> EXCESS = Set.of("RETURN_TO_CUSTOMER", "REGISTER_NEW_RETURN");

    private final PickupLocks locks;
    private final PickupSync sync;
    private final PickupMapper mapper;
    private final PickupLossRefund losses;
    private final Clock clock;

    public PickupCountService(PickupLocks locks, PickupSync sync, PickupMapper mapper, PickupLossRefund losses, Clock clock) {
        this.losses = losses;
        this.locks = locks;
        this.sync = sync;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 택배사 도착 기록 없이 박스가 창고에 있을 때 */
    @Transactional
    public PickupResult arrive(long waybillId, LocalDateTime arrivedAt, String basis, long rowVersion, long adminId) {
        PickupRequestService.reason(basis);
        LocalDateTime now = now();
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        PickupRequestService.version(w.rowVer, rowVersion, waybillId);
        stop(arrivalBlocked(k, w));
        if (arrivedAt == null || arrivedAt.isAfter(now) || arrivedAt.isBefore(w.waybillIssuedAt.truncatedTo(ChronoUnit.SECONDS)) || (w.pickedUpAt != null && arrivedAt.isBefore(w.pickedUpAt)))
            throw PickupRequestService.invalid("도착 일시는 송장을 받은 뒤(집화했으면 집화 뒤)부터 지금까지여야 합니다.");
        w.pickupWaybillStatusCd = PickupCodes.code(PickupWaybillState.ARRIVED);
        w.deliveredAt = arrivedAt;
        w.statusEventOccurredAt = arrivedAt;
        w.manualDeliveryBasisCn = basis.strip();
        w.manualDeliveryInputAt = now;
        w.manualDeliveryInputByAdminUserId = adminId;
        if (k.late(w)) PickupSync.flag(w, "OTHER", now);   // 끝난 회수에 뒤늦게 온 박스
        else if (w.pickupWaybillManualCheckReasonCd != null && w.manualCheckResolvedAt == null) w.manualCheckResolvedAt = now;
        sync.write(w);
        sync.apply(k, now, Cause.admin(basis.strip(), waybillId));
        losses.settle(k);
        return PickupResult.of(k, w.pickupId);
    }

    static String arrivalBlocked(Locked k, Waybill w) {
        PickupWaybillState s = Locked.state(w);
        return s == PickupWaybillState.ARRIVED ? "이미 도착한 박스입니다." : s.isFinal() ? "취소되거나 분실된 박스입니다."
                : !Locked.live(w) && k.overbooked(w) ? "이 상품을 다른 박스로 다시 접수했습니다. 새 접수를 먼저 정리해 주세요." : null;
    }

    /** 한 박스의 모든 상품을 한 번에 센다. 부족하지 않은 줄은 바로 확정된다 */
    @Transactional
    public PickupResult count(long waybillId, String methodCd, List<CountLine> input, long rowVersion, long adminId) {
        if (!METHODS.contains(methodCd) || input == null) throw PickupRequestService.invalid("세는 방법과 수량을 확인해 주세요.");
        LocalDateTime now = now();
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        PickupRequestService.version(w.rowVer, rowVersion, waybillId);
        stop(countBlocked(k, w));
        Map<Long, CountLine> by = new HashMap<>();
        input.forEach(l -> by.put(l.pickupRequestItemId(), l));
        List<Line> lines = k.linesOf(waybillId);
        if (by.size() != input.size() || !by.keySet().equals(Set.copyOf(lines.stream().map(l -> l.pickupRequestItemId).toList())))
            throw PickupRequestService.invalid("박스에 든 상품을 빠짐없이 한 번씩 세어 주세요.");
        for (Line l : lines) {
            CountLine c = by.get(l.pickupRequestItemId);
            quantity(c.countedQty(), c.damagedQty());
            l.countedQty = c.countedQty();
            l.countMethodCd = methodCd;
            l.countedAt = now;
            l.countedByAdminUserId = adminId;
            l.courierDamagedQty = c.damagedQty();
            resolveIfEven(k, l, now, adminId);
            sync.write(l);
        }
        sync.write(w);   // 같은 화면을 두 사람이 저장하면 나중 것을 거절하도록 박스의 행 버전도 올린다
        sync.apply(k, now, Cause.admin(null, waybillId));
        losses.settle(k);
        return PickupResult.of(k, w.pickupId);
    }

    static String countBlocked(Locked k, Waybill w) {
        if (Locked.state(w) != PickupWaybillState.ARRIVED) return "도착한 박스만 셀 수 있습니다.";
        if (k.linesOf(w.pickupWaybillId).stream().allMatch(l -> k.closed(l.pickupRequestItemId))) return "끝난 회수입니다.";
        return k.linesOf(w.pickupWaybillId).stream().anyMatch(l -> l.countedQty != null) ? "이미 센 박스입니다. 잘못 셌으면 정정해 주세요." : null;
    }

    /** 잘못 센 수량을 고친다. 회수가 끝나기 전, 반품 검수를 저장하기 전, 사고에 잇기 전에만 (DC-251 A) */
    @Transactional
    public PickupResult correct(long waybillId, long itemId, int countedQty, String reason, long rowVersion, long adminId) {
        PickupRequestService.reason(reason);
        LocalDateTime now = now();
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        Line l = line(k, waybillId, itemId);
        PickupRequestService.version(l.rowVer, rowVersion, itemId);
        stop(correctBlocked(k, w, l));
        quantity(countedQty, 0);
        if (l.countedQty == countedQty) throw PickupRequestService.invalid("전에 센 수량과 같습니다.");
        l.previousCountedQty = l.countedQty;
        l.countedQty = countedQty;
        l.countCorrectedAt = now;
        l.countCorrectedByAdminUserId = adminId;
        l.countCorrectionReasonCn = reason.strip();
        // 수량이 달라졌으니 나눠 둔 원인은 처음부터 다시 나눈다
        l.courierLostQty = 0;
        l.notPackedQty = 0;
        l.otherBoxQty = 0;
        l.courierDamagedQty = Math.min(l.courierDamagedQty, countedQty);
        l.differenceResolvedAt = null;
        l.differenceResolvedByAdminUserId = null;
        resolveIfEven(k, l, now, adminId);
        sync.write(l);
        sync.apply(k, now, Cause.admin(reason.strip(), waybillId));
        losses.settle(k);
        return PickupResult.of(k, w.pickupId);
    }

    static String correctBlocked(Locked k, Waybill w, Line l) {
        if (l.countedQty == null) return "아직 세지 않은 상품입니다.";
        if ("BOX_LOST".equals(l.countMethodCd)) return "분실로 확정한 박스입니다.";
        if (k.closed(l.pickupRequestItemId) && !k.withdrawn(l.pickupRequestItemId)) return "끝난 회수입니다.";
        if (k.item(l.pickupRequestItemId).excessHandlingCd != null && k.withdrawn(l.pickupRequestItemId)) return "철회한 상품을 이미 처리했습니다.";
        if (k.item(l.pickupRequestItemId).inspectedAt != null) return "반품 검수를 이미 저장했습니다.";
        return l.lossPickupWaybillAccidentId != null || l.damagePickupWaybillAccidentId != null ? "배송 사고에 이어진 상품입니다." : null;
    }

    /** 부족한 수량을 원인별로 나눈다. 합이 부족 수량과 같아야 한다 (DC-247 A) @param basis 판단 근거. 통째로 분실된 박스의 철회한 상품이면 꼭 적는다 */
    @Transactional
    public PickupResult resolve(long waybillId, long itemId, int courierLostQty, int notPackedQty, int otherBoxQty, String basis, long rowVersion, long adminId) {
        LocalDateTime now = now();
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        Line l = line(k, waybillId, itemId);
        PickupRequestService.version(l.rowVer, rowVersion, itemId);
        stop(resolveBlocked(k, w, l));
        boolean withdrawn = k.withdrawn(itemId);
        if (withdrawn) PickupRequestService.reason(basis);
        if (courierLostQty < 0 || notPackedQty < 0 || otherBoxQty < 0 || courierLostQty > l.bookedQty || notPackedQty > l.bookedQty || otherBoxQty > l.bookedQty
                || courierLostQty + notPackedQty + otherBoxQty != l.shortageQty()) throw PickupRequestService.invalid("원인별 수량의 합이 부족한 " + l.shortageQty() + "개와 같아야 합니다.");
        l.courierLostQty = courierLostQty;
        l.notPackedQty = notPackedQty;
        l.otherBoxQty = otherBoxQty;
        l.differenceResolvedAt = now;
        l.differenceResolvedByAdminUserId = adminId;
        sync.write(l);
        if (withdrawn) closeCheck(k, k.request(k.item(itemId).pickupRequestId), now);
        sync.apply(k, now, Cause.admin(basis == null || basis.isBlank() ? null : basis.strip(), waybillId));
        if (withdrawn && courierLostQty > 0) losses.withdrawn(k.item(itemId).claimItemId, courierLostQty, basis);   // 박스째 분실은 택배사가 이미 인정한 것이다
        losses.settle(k);
        return PickupResult.of(k, w.pickupId);
    }

    static String resolveBlocked(Locked k, Waybill w, Line l) {
        if (l.countedQty == null) return "아직 세지 않은 상품입니다.";
        if (l.shortageQty() == 0) return "부족한 수량이 없습니다.";
        if (k.withdrawn(l.pickupRequestItemId)) return l.differenceResolvedAt != null ? "이미 정했습니다." : null;
        if (k.closed(l.pickupRequestItemId)) return "끝난 회수입니다.";
        return l.lossPickupWaybillAccidentId != null ? "배송 사고에 이어진 상품입니다." : null;
    }

    /** 택배사가 분실이라고 한 박스를 도착 0으로 확정한다 (20-3) */
    @Transactional
    public PickupResult confirmLoss(long waybillId, long rowVersion, long adminId) {
        LocalDateTime now = now();
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        PickupRequestService.version(w.rowVer, rowVersion, waybillId);
        stop(lossBlocked(k, w));
        return writeLoss(k, w, null, adminId, now);
    }

    /** 사고 승인에서만 사용한다. 주문·회수부터 잠근 상태로 미확정 여부를 다시 확인한다. */
    public void checkAccidentLoss(long waybillId) {
        Locked k = locks.byWaybill(waybillId, true);
        stop(accidentLossBlocked(k, k.waybill(waybillId)));
    }

    @Transactional
    public PickupResult confirmAccidentLoss(long waybillId, long accidentId, long adminId) {
        Locked k = locks.byWaybill(waybillId, true);
        Waybill w = k.waybill(waybillId);
        stop(accidentLossBlocked(k, w));
        // 관리자 확정이다. 택배사 추적 이벤트나 이벤트 시각은 만들지 않는다.
        w.pickupWaybillStatusCd = PickupCodes.code(PickupWaybillState.LOST);
        return writeLoss(k, w, accidentId, adminId, now());
    }

    private static String accidentLossBlocked(Locked k, Waybill w) {
        if (Locked.state(w) == PickupWaybillState.ARRIVED || Locked.state(w) == PickupWaybillState.FAILED || Locked.state(w) == PickupWaybillState.CANCELED)
            return "도착하거나 실패·취소된 박스는 분실 확정할 수 없습니다.";
        if (k.linesOf(w.pickupWaybillId).isEmpty() || k.linesOf(w.pickupWaybillId).stream().anyMatch(l -> l.countedQty != null || l.lossPickupWaybillAccidentId != null || (k.closed(l.pickupRequestItemId) && !k.withdrawn(l.pickupRequestItemId))))
            return "이미 확정했거나 끝난 회수의 박스입니다.";
        return null;
    }

    private PickupResult writeLoss(Locked k, Waybill w, Long accidentId, long adminId, LocalDateTime now) {
        long waybillId = w.pickupWaybillId;
        for (Line l : k.linesOf(waybillId)) {
            l.countedQty = 0;
            l.countMethodCd = "BOX_LOST";
            l.countedAt = now;
            l.countedByAdminUserId = adminId;
            // 철회한 상품이 이 박스에 들어 있었는지는 알 수 없다. 예외 처리함에 올리고 사람이 증거를 보고 고른다 (DC-271 A에 이은 답, 2026-12-25 08:26)
            if (!k.withdrawn(l.pickupRequestItemId)) {
                l.courierLostQty = l.bookedQty;
                if (accidentId != null) l.lossPickupWaybillAccidentId = accidentId;
                l.differenceResolvedAt = now;
                l.differenceResolvedByAdminUserId = adminId;
            }
            sync.write(l);
        }
        sync.write(w);
        sync.apply(k, now, Cause.admin(null, waybillId));
        losses.settle(k);
        return PickupResult.of(k, w.pickupId);
    }

    static String lossBlocked(Locked k, Waybill w) {
        if (Locked.state(w) != PickupWaybillState.LOST) return "택배사가 분실로 알린 박스가 아닙니다.";
        return k.linesOf(w.pickupWaybillId).stream().anyMatch(l -> l.countedQty != null) ? "이미 확정했습니다." : null;
    }

    /** 신청보다 더 온 상품은 고객의 것이다. 돌려보내거나 새 반품으로 받기로 해야 회수가 끝난다 (DC-249 A) */
    @Transactional
    public PickupResult handleExcess(long itemId, String handlingCd, long rowVersion, long adminId) {
        if (!EXCESS.contains(handlingCd)) throw PickupRequestService.invalid("처리 방법을 골라 주세요.");
        LocalDateTime now = now();
        Long requestId = mapper.findRequestIdOfItem(itemId);
        if (requestId == null) throw PickupLocks.notFound();
        Locked k = locks.byRequest(requestId, true);
        Item i = k.item(itemId);
        PickupRequestService.version(i.rowVer, rowVersion, itemId);
        stop(excessBlocked(k, i));
        i.excessHandlingCd = handlingCd;
        i.excessHandledAt = now;
        i.excessHandledByAdminUserId = adminId;
        i.dirty = true;
        Request r = k.request(requestId);
        if (r.pickupRequestStatusCd.equals("CANCELED")) closeCheck(k, r, now);
        sync.apply(k, now, Cause.NONE);
        losses.settle(k);
        return PickupResult.of(k, k.request(requestId).currentPickupId);
    }

    /** 철회한 상품에 남은 일이 없으면 예외를 닫는다 */
    private static void closeCheck(Locked k, Request r, LocalDateTime now) {
        if (r.pickupManualCheckReasonCd == null || r.manualCheckResolvedAt != null || PickupSync.withdrawnOpen(k, r)) return;
        r.manualCheckResolvedAt = now;
        r.dirty = true;
    }

    static String excessBlocked(Locked k, Item i) {
        if (i.excessArrivedQty == 0) return "더 온 상품이 없습니다.";
        if (i.excessHandlingCd != null) return "이미 처리했습니다.";
        Request r = k.request(i.pickupRequestId);
        return r.pickupRequestStatusCd.equals("PICKUP_COMPLETED") ? "끝난 회수입니다." : null;
    }

    /** 부족하지 않으면 바로 확정한다. 철회한 상품이 없는 것은 고객이 넣지 않은 것이라 묻지 않고 확정한다 (DC-271 A) */
    private static void resolveIfEven(Locked k, Line l, LocalDateTime now, long adminId) {
        if (l.shortageQty() > 0 && k.withdrawn(l.pickupRequestItemId)) l.notPackedQty = l.shortageQty();
        else if (l.shortageQty() > 0) return;
        l.differenceResolvedAt = now;
        l.differenceResolvedByAdminUserId = adminId;
    }

    private static void quantity(int counted, int damaged) {
        if (counted < 0 || counted > 9999 || damaged < 0 || damaged > counted) throw PickupRequestService.invalid("수량을 확인해 주세요. 훼손 수량은 센 수량보다 많을 수 없습니다.");
    }

    private static Line line(Locked k, long waybillId, long itemId) {
        return k.linesOf(waybillId).stream().filter(l -> l.pickupRequestItemId == itemId).findFirst().orElseThrow(PickupLocks::notFound);
    }

    private static void stop(String why) {
        if (why != null) throw (BusinessException) PickupRequestService.conflict(why);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
