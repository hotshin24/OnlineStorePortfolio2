package com.shop.pickup.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.vendor.ExternalVendors;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryPolicy;
import com.shop.delivery.DeliveryProperties;
import com.shop.delivery.carrier.CourierException;
import com.shop.pickup.courier.CourierUnknownException;
import com.shop.pickup.courier.ReturnCourierClient;
import com.shop.pickup.courier.ReturnCourierClient.Booked;
import com.shop.pickup.courier.ReturnCourierClient.BookedBox;
import com.shop.pickup.domain.PickupRows.CourierLog;
import com.shop.pickup.domain.PickupRows.Hist;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import com.shop.pickup.service.PickupSync.Cause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 택배 접수 (배송 DC-258 A, DC-260 A, 20-2, 26-1).
 * 접수 행과 연결을 먼저 커밋하고 택배사를 부른다. 답을 잃으면 접수를 "결과 확인 중"으로 두고 같은 키로 조회하거나 다시 보낸다. 새 키로 다시 보내지 않으므로 기사가 두 번 가지 않는다.
 */
@Service
public class PickupBookingService {

    public record BoxLine(long pickupRequestItemId, int qty) {}
    public record Box(String boxSizeCd, List<BoxLine> lines) {}
    public record Booking(long pickupId, boolean resultPending, String courierBookingNo, LocalDate scheduledVisitDt, List<String> trackingNos) {}

    private static final Logger log = LoggerFactory.getLogger(PickupBookingService.class);
    private static final Set<String> SIZES = Set.of("SMALL", "MEDIUM", "LARGE", "EXTRA_LARGE");

    private final PickupMapper mapper;
    private final PickupLocks locks;
    private final PickupSync sync;
    private final PickupAreas areas;
    private final CourierLogs logs;
    private final ReturnCourierClient courier;
    private final PickupRequestService requests;
    private final ExternalVendors vendors;
    private final DeliveryProperties props;
    private final FieldCipher cipher;
    private final PickupFreightService freight;
    private final DeliveryPolicy policy;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PickupBookingService(PickupMapper mapper, PickupLocks locks, PickupSync sync, PickupAreas areas, CourierLogs logs, ReturnCourierClient courier,
                                PickupRequestService requests, ExternalVendors vendors, DeliveryProperties props, FieldCipher cipher, PickupFreightService freight,
                                DeliveryPolicy policy, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.locks = locks;
        this.sync = sync;
        this.areas = areas;
        this.logs = logs;
        this.courier = courier;
        this.requests = requests;
        this.vendors = vendors;
        this.props = props;
        this.cipher = cipher;
        this.freight = freight;
        this.policy = policy;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    public Booking book(List<Long> requestIds, List<Box> boxes) { return book(requestIds, boxes, null); }

    /**
     * 여러 요청이면 한 번에 방문한다. 같은 신청 묶음, 같은 회수지, 같은 창고여야 한다 (DC-24 B, DC-192 A)
     *
     * @param overLimitReason 회수 실패로 다시 접수하는 횟수가 정책값을 넘을 때 더 접수하는 까닭 (DC-267 A)
     */
    public Booking book(List<Long> requestIds, List<Box> boxes, String overLimitReason) {
        shape(boxes);
        if (requestIds == null || requestIds.isEmpty() || requestIds.size() > 20 || new HashSet<>(requestIds).size() != requestIds.size()) throw invalid("회수 요청을 확인해 주세요.");
        long vendorId = vendors.id(props.carrierVendorCd());
        record Started(ReturnCourierClient.Booking call, CourierLog log, long pickupId) {}
        Started st = tx.execute(t -> {
            LocalDateTime now = LocalDateTime.now(clock);
            Locked k = locks.byRequests(requestIds, false);
            List<Request> rs = new TreeSet<>(requestIds).stream().map(k::request).toList();
            for (Request r : rs) {
                String why = bookBlocked(k, r);
                if (why != null) throw conflict(why);
                if (!lastFailed(k, r)) continue;   // 응답을 못 받아 다시 보내거나 회수지를 바꿔 다시 접수하는 것은 세지 않는다
                if (r.pickupRetryCnt >= policy.pickupRetryMax()) {
                    if (overLimitReason == null || overLimitReason.isBlank())
                        throw new BusinessException(ErrorCode.PICKUP_RETRY_LIMIT, "회수에 실패해 이미 " + r.pickupRetryCnt + "번 다시 접수했습니다. 더 접수하려면 까닭을 적어 주세요.");
                    PickupRequestService.reason(overLimitReason);
                }
                r.pickupRetryCnt++;
                if ("PICKUP_RETRY_LIMIT_EXCEEDED".equals(r.pickupManualCheckReasonCd) && r.manualCheckResolvedAt == null) r.manualCheckResolvedAt = now;
            }
            Request first = rs.get(0);
            for (Request r : rs.subList(1, rs.size())) sameVisit(first, r);
            checkLines(k, requestIds, boxes);
            PickupAreas.Judged area = areas.require(first.postalCodeVal, first.roadAddr, first.lotNumberAddr, first.legalDongCd, now.toLocalDate());

            Pickup p = new Pickup();
            String prefix = "PICKUP:" + first.pickupRequestId + ":";
            p.pickupBookingKeyVal = prefix + (mapper.countPickupsWithKeyPrefix(prefix) + 1);   // 요청 행을 잠그고 있어 순번이 겹치지 않는다
            p.pickupStatusCd = "PICKUP_REQUESTED";
            p.statusChangedAt = now;
            p.pickupBookedAt = now;
            p.senderNm = first.senderNm;
            p.senderMobilePhoneNumberEnc = first.senderMobilePhoneNumberEnc;
            p.postalCodeVal = first.postalCodeVal;
            p.roadAddr = first.roadAddr;
            p.lotNumberAddr = first.lotNumberAddr;
            p.detailAddressEnc = first.detailAddressEnc;
            p.pickupPlaceCd = first.pickupPlaceCd;
            p.pickupRequestEnc = first.pickupRequestEnc;
            p.remoteAreaCd = area.remoteAreaCd();
            p.remoteAreaPostcodeId = area.postcodeId();
            p.warehouseId = first.warehouseId;
            retention(p, rs);
            mapper.insertPickup(p);
            Hist h = PickupSync.hist(null, p.pickupStatusCd, "PICKUP_BOOKED", now, Cause.NONE);
            h.pickupId = p.pickupId;
            h.validWaybillCnt = 0;
            h.arrivedWaybillCnt = 0;
            h.lostWaybillCnt = 0;
            h.failedWaybillCnt = 0;
            mapper.insertHist(h);
            for (Request r : rs) {
                r.currentPickupId = p.pickupId;
                sync.write(r);
                Hist l = PickupSync.hist(r.pickupRequestStatusCd, r.pickupRequestStatusCd, "PICKUP_LINKED", now, Cause.NONE);
                l.historyEventTypeCd = "PICKUP_LINKED";
                l.pickupRequestId = r.pickupRequestId;
                l.targetRowVer = r.rowVer;
                l.sourcePickupId = p.pickupId;
                if (overLimitReason != null && !overLimitReason.isBlank()) l.changeReasonCn = overLimitReason.strip();
                mapper.insertHist(l);
            }
            CourierLog c = CourierLogs.row("BOOK_RETURN_PICKUP", vendorId, first.pickupRequestId, p.pickupId);
            c.requestKeyVal = p.pickupBookingKeyVal;
            logs.startIn(c);
            LocalDate desired = rs.stream().map(r -> r.desiredPickupDt).filter(Objects::nonNull).max(LocalDate::compareTo).orElse(null);
            return new Started(call(p, desired, boxes), c, p.pickupId);
        });
        return send(st.call(), st.log(), st.pickupId(), boxes);
    }

    /** 답을 모르는 접수를 택배사에 조회한다. 접수돼 있으면 반영하고, 없으면 결과 확인 중 그대로 돌려준다 */
    public Booking checkResult(long pickupId, List<Box> boxes) {
        if (boxes != null) shape(boxes);
        Pickup p = pendingPickup(pickupId);
        Optional<Booked> found = inquire(p);
        if (found.isEmpty()) return view(pickupId);
        return apply(pickupId, found.get(), boxes);
    }

    /** 택배사에 없다고 나온 접수를 같은 키로 다시 보낸다 (20-2의 4) */
    public Booking resend(long pickupId, List<Box> boxes) {
        shape(boxes);
        record Started(ReturnCourierClient.Booking call, CourierLog log) {}
        Pickup before = pendingPickup(pickupId);
        Optional<Booked> found = inquire(before);
        if (found.isPresent()) return apply(pickupId, found.get(), boxes);
        long vendorId = vendors.id(props.carrierVendorCd());
        Started st = tx.execute(t -> {
            Locked k = locks.byPickup(pickupId, false);
            Pickup p = k.pickup(pickupId);
            if (!k.pending(p)) throw conflict("이미 결과가 정해진 접수입니다.");
            List<Long> ids = k.requestsOfPickup.get(pickupId);
            checkLines(k, ids, boxes);
            LocalDate desired = ids.stream().map(id -> k.request(id).desiredPickupDt).filter(Objects::nonNull).max(LocalDate::compareTo).orElse(null);
            CourierLog c = CourierLogs.row("BOOK_RETURN_PICKUP", vendorId, ids.get(0), pickupId);
            c.requestKeyVal = p.pickupBookingKeyVal;
            logs.startIn(c);
            return new Started(call(p, desired, boxes), c);
        });
        return send(st.call(), st.log(), pickupId, boxes);
    }

    /** 택배사에 접수되지 않은 것을 확인하고 닫는다. 요청은 접수 대기로 남아 새 키로 다시 접수할 수 있다. 조회해서 접수돼 있으면 닫지 않는다 */
    public PickupResult notBooked(long pickupId, String reasonDesc) {
        PickupRequestService.reason(reasonDesc);
        Pickup p = pendingPickup(pickupId);
        if (inquire(p).isPresent()) throw conflict("택배사에는 접수돼 있습니다. 접수 결과를 다시 확인해 주세요.");
        return tx.execute(t -> {
            LocalDateTime now = LocalDateTime.now(clock);
            Locked k = locks.byPickup(pickupId, false);
            Pickup x = k.pickup(pickupId);
            if (!k.pending(x)) throw conflict("이미 결과가 정해진 접수입니다.");
            close(x, now, "NOT_BOOKED_AT_COURIER", "NOT_BOOKED_CONFIRMED", reasonDesc.strip());
            return PickupResult.of(k, pickupId);
        });
    }

    /** 접수 취소. 집화 전에만. 요청은 접수 대기로 돌아간다. 까닭은 회수지 변경이나 그 밖(DC-273 B)이고, 회수 자체를 그만두는 것은 요청 취소다 */
    public PickupResult cancelBooking(long pickupId, String reasonCd, String reasonDesc) {
        PickupRequestService.reason(reasonDesc);
        if (!List.of("ADDRESS_CHANGED", "OTHER").contains(reasonCd)) throw invalid("접수 취소 까닭은 회수지 변경(ADDRESS_CHANGED)이나 그 밖(OTHER)입니다. 고객이 직접 보내면 회수 요청을 취소하세요.");
        List<Waybill> boxes = tx.execute(t -> {
            Locked k = locks.byPickup(pickupId, false);
            String why = cancelBookingBlocked(k, k.pickup(pickupId));
            if (why != null) throw conflict(why);
            return k.waybillsOf(pickupId).stream().filter(w -> Locked.state(w) == PickupWaybillState.ISSUED).toList();
        });
        for (Waybill w : boxes) requests.cancelAtCourier(w, mapper.findRequestIdsOfPickup(pickupId).get(0));
        return tx.execute(t -> {
            LocalDateTime now = LocalDateTime.now(clock);
            Locked k = locks.byPickup(pickupId, false);
            if (k.pickup(pickupId).pickupStatusCd.equals("CANCELED")) return PickupResult.of(k, pickupId);
            String why = cancelBookingBlocked(k, k.pickup(pickupId));
            if (why != null) throw conflict(why);
            for (Waybill w : k.waybillsOf(pickupId)) {
                w.pickupWaybillStatusCd = PickupCodes.code(PickupWaybillState.CANCELED);
                sync.write(w);
            }
            k.cancelReason = reasonCd;
            sync.apply(k, now, Cause.admin(reasonDesc.strip(), null));
            return PickupResult.of(k, pickupId);
        });
    }

    static String cancelBookingBlocked(Locked k, Pickup p) {
        if (k.pending(p)) return "접수 결과를 먼저 확인해 주세요.";
        List<PickupWaybillState> s = k.waybillsOf(p.pickupId).stream().map(Locked::state).filter(x -> x != PickupWaybillState.CANCELED).toList();
        if (s.isEmpty()) return "이미 취소된 접수입니다.";
        return s.stream().allMatch(x -> x == PickupWaybillState.ISSUED) ? null : "기사가 가져갔거나 방문 결과가 나온 박스가 있습니다.";
    }

    // ---------------------------------------------------------------- 접수할 수 있는지

    static String bookBlocked(Locked k, Request r) {
        if (r.pickupRequestStatusCd.equals("PICKUP_COMPLETED") || r.pickupRequestStatusCd.equals("CANCELED")) return "끝난 회수입니다.";
        if ("WITHDRAWN".equals(r.claimStatusCd) || "REJECTED".equals(r.claimStatusCd)) return "철회되거나 거절된 반품입니다.";
        if (r.currentPickupId != null) {
            Pickup p = k.pickup(r.currentPickupId);
            if (k.pending(p)) return "접수 결과를 확인하고 있습니다.";
            if (k.alive(p)) return "이미 접수했습니다.";
        }
        return k.itemsOf(r.pickupRequestId).stream().noneMatch(i -> openQty(i) > 0) ? "접수할 상품이 남지 않았습니다." : null;
    }

    /** 바로 앞 접수에서 이 요청의 박스가 회수 실패로 끝났는지 */
    static boolean lastFailed(Locked k, Request r) {
        return r.currentPickupId != null && k.waybillsOfRequest(r.pickupRequestId).stream().anyMatch(w -> w.pickupId == r.currentPickupId && Locked.state(w) == PickupWaybillState.FAILED);
    }

    /** 새로 접수하거나 취소할 수 있는 수량. 이미 도착한 상품은 다시 접수하지 않는다 (DC-268 A) */
    static int openQty(Item i) {
        int need = i.requestQty - i.canceledQty;
        return Math.max(0, Math.min(need - i.bookedQty, need - i.arrivedQty));
    }

    private void sameVisit(Request a, Request b) {
        boolean same = a.warehouseId == b.warehouseId && Objects.equals(a.requestGroupNo, b.requestGroupNo) && Objects.equals(a.senderNm, b.senderNm)
                && Objects.equals(a.postalCodeVal, b.postalCodeVal) && Objects.equals(a.roadAddr, b.roadAddr) && Objects.equals(a.lotNumberAddr, b.lotNumberAddr)
                && Objects.equals(a.pickupPlaceCd, b.pickupPlaceCd)
                && Objects.equals(cipher.decryptToString(a.detailAddressEnc), cipher.decryptToString(b.detailAddressEnc))
                && Objects.equals(cipher.decryptToString(a.senderMobilePhoneNumberEnc), cipher.decryptToString(b.senderMobilePhoneNumberEnc));
        if (!same) throw conflict("같이 신청했고 회수지와 도착 창고가 같은 반품만 한 번에 접수할 수 있습니다.");
    }

    /** 합친 접수의 개인정보는 가장 늦은 날까지 둔다. 아직 날짜가 정해지지 않은 주문이 있으면 비워 둔다 */
    private static void retention(Pickup p, List<Request> rs) {
        p.piiRetentionReasonCd = rs.get(0).piiRetentionReasonCd;
        if (rs.stream().anyMatch(r -> r.piiRetentionEndDt == null)) return;
        Request last = rs.stream().max((a, b) -> a.piiRetentionEndDt.compareTo(b.piiRetentionEndDt)).orElseThrow();
        p.piiRetentionReasonCd = last.piiRetentionReasonCd;
        p.piiRetentionBaseDt = last.piiRetentionBaseDt;
        p.piiRetentionEndDt = last.piiRetentionEndDt;
    }

    private static void shape(List<Box> boxes) {
        if (boxes == null || boxes.isEmpty() || boxes.size() > 20) throw invalid("박스는 1개에서 20개까지 넣을 수 있습니다.");
        for (Box b : boxes) {
            if (!SIZES.contains(b.boxSizeCd()) || b.lines() == null || b.lines().isEmpty()) throw invalid("박스 크기와 담을 상품을 확인해 주세요.");
            if (b.lines().stream().anyMatch(l -> l.qty() < 1)) throw invalid("담을 수량은 1개 이상입니다.");
            if (b.lines().stream().map(BoxLine::pickupRequestItemId).distinct().count() != b.lines().size()) throw invalid("한 박스에 같은 상품이 두 번 있습니다.");
        }
    }

    private static void checkLines(Locked k, List<Long> requestIds, List<Box> boxes) {
        Map<Long, Integer> qty = new HashMap<>();
        Set<Long> used = new HashSet<>();
        for (Box b : boxes)
            for (BoxLine l : b.lines()) {
                Item i = k.items.get(l.pickupRequestItemId());
                if (i == null || !requestIds.contains(i.pickupRequestId)) throw invalid("이번에 접수하는 회수 요청의 상품이 아닙니다.");
                used.add(i.pickupRequestId);
                if (qty.merge(l.pickupRequestItemId(), l.qty(), Integer::sum) > openQty(i)) throw invalid("접수할 수 있는 수량보다 많이 담았습니다.");
            }
        if (used.size() != requestIds.size()) throw invalid("상품을 하나도 담지 않은 회수 요청이 있습니다.");
    }

    // ---------------------------------------------------------------- 택배사 호출과 반영

    private ReturnCourierClient.Booking call(Pickup p, LocalDate desired, List<Box> boxes) {
        String customer = mapper.findCourierCustomerCd(p.warehouseId);
        if (customer == null) throw conflict("이 창고에는 택배사 고객 코드가 없습니다.");
        return new ReturnCourierClient.Booking(p.pickupBookingKeyVal, customer, p.senderNm, cipher.decryptToString(p.senderMobilePhoneNumberEnc), p.postalCodeVal, p.roadAddr,
                cipher.decryptToString(p.detailAddressEnc), p.pickupPlaceCd, cipher.decryptToString(p.pickupRequestEnc), desired,
                boxes.stream().map(b -> new ReturnCourierClient.Box(b.boxSizeCd(), ref(b), freight.declaredValue(b.lines()))).toList());
    }

    private static String ref(Box b) {
        return b.lines().stream().map(l -> l.pickupRequestItemId() + ":" + l.qty()).collect(Collectors.joining(","));
    }

    private static List<BoxLine> lines(String ref) {
        if (ref == null || !ref.matches("[0-9]+:[0-9]+(,[0-9]+:[0-9]+)*")) return null;
        return Arrays.stream(ref.split(",")).map(x -> x.split(":")).map(x -> new BoxLine(Long.parseLong(x[0]), Integer.parseInt(x[1]))).toList();
    }

    static String resultOf(CourierException e) {
        return e instanceof CourierUnknownException ? "TIMEOUT" : "FAILURE";
    }

    private Booking send(ReturnCourierClient.Booking call, CourierLog c, long pickupId, List<Box> boxes) {
        Booked r;
        try {
            r = courier.book(call);
        } catch (CourierUnknownException e) {
            logs.finish(c, "TIMEOUT");
            return view(pickupId);
        } catch (CourierException e) {
            logs.finish(c, "FAILURE");
            // 택배사가 분명히 거절했다. 접수되지 않은 것으로 닫고 다시 접수할 수 있게 한다
            tx.executeWithoutResult(t -> {
                Locked k = locks.byPickup(pickupId, false);
                Pickup p = k.pickup(pickupId);
                if (k.pending(p)) close(p, LocalDateTime.now(clock), "NOT_BOOKED_AT_COURIER", "NOT_BOOKED_CONFIRMED", "택배사가 접수를 거절함");
            });
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사가 접수를 받지 않았습니다. 내용을 확인하고 다시 접수해 주세요.");
        }
        logs.finish(c, "SUCCESS");
        return apply(pickupId, r, boxes);
    }

    private Optional<Booked> inquire(Pickup p) {
        CourierLog c = CourierLogs.row("PICKUP_BOOKING_INQUIRY", vendors.id(props.carrierVendorCd()), mapper.findRequestIdsOfPickup(p.pickupId).get(0), p.pickupId);
        c.requestKeyVal = p.pickupBookingKeyVal;
        logs.start(c);
        try {
            Optional<Booked> r = courier.findBooking(p.pickupBookingKeyVal);
            logs.finish(c, "SUCCESS");
            return r;
        } catch (CourierException e) {
            logs.finish(c, resultOf(e));
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사에 접수 결과를 묻지 못했습니다. 잠시 뒤 다시 해 주세요.");
        }
    }

    private Pickup pendingPickup(long pickupId) {
        return tx.execute(t -> {
            Locked k = locks.byPickup(pickupId, false);
            Pickup p = k.pickup(pickupId);
            if (!k.pending(p)) throw conflict("이미 결과가 정해진 접수입니다.");
            return p;
        });
    }

    /** 택배사 결과를 한 번만 반영한다. 두 요청이 동시에 와도 나중 것은 이미 만든 박스를 그대로 돌려준다 */
    private Booking apply(long pickupId, Booked r, List<Box> given) {
        boolean late = Boolean.TRUE.equals(tx.execute(t -> {
            LocalDateTime now = LocalDateTime.now(clock);
            Locked k = locks.byPickup(pickupId, false);
            Pickup p = k.pickup(pickupId);
            List<Long> ids = k.requestsOfPickup.get(pickupId);
            if (!k.pending(p)) {
                if (!p.pickupStatusCd.equals("CANCELED") || !k.waybillsOf(pickupId).isEmpty()) return false;
                // 접수되지 않은 것으로 닫았는데 접수돼 있었다: 기사가 갈 수 있어 사람이 본다
                for (Long id : ids) {
                    PickupSync.flag(k.request(id), "COURIER_INTERFACE_FAILED", now);
                    if (k.request(id).dirty) sync.write(k.request(id));
                }
                return true;
            }
            long vendorId = vendors.id(props.carrierVendorCd());
            String customer = mapper.findCourierCustomerCd(p.warehouseId);
            List<List<BoxLine>> plans = plans(r, given);
            List<Box> checked = new ArrayList<>();
            for (int n = 0; n < plans.size(); n++) checked.add(new Box(r.boxes().get(n).boxSizeCd(), plans.get(n)));
            checkLines(k, ids, checked);
            for (int n = 0; n < plans.size(); n++) {
                Waybill w = new Waybill();
                w.pickupId = pickupId;
                w.trackingNo = r.boxes().get(n).trackingNo();
                w.externalVendorId = vendorId;
                w.courierCustomerCd = customer;
                w.pickupWaybillStatusCd = PickupCodes.code(PickupWaybillState.ISSUED);
                w.waybillIssuedAt = now;
                w.boxSizeCd = r.boxes().get(n).boxSizeCd();
                w.declaredValueAmt = freight.declaredValue(plans.get(n));
                mapper.insertWaybill(w);
                k.waybills.put(w.pickupWaybillId, w);
                for (BoxLine x : plans.get(n)) {
                    Line l = new Line();
                    l.pickupWaybillId = w.pickupWaybillId;
                    l.pickupRequestItemId = x.pickupRequestItemId();
                    l.bookedQty = x.qty();
                    mapper.insertLine(l);
                    k.lines.add(l);
                }
            }
            p.courierBookingNo = r.bookingNo();
            p.scheduledVisitDt = r.scheduledVisitDt();
            com.shop.common.persistence.RowVersions.requireUpdated(mapper.updatePickup(p), "DLV_PICKUP", pickupId);
            p.rowVer++;
            sync.apply(k, now, Cause.NONE);
            return false;
        }));
        if (late) {
            log.warn("닫은 회수 접수 {}에 택배사 접수가 뒤늦게 확인됨", pickupId);
            throw conflict("닫은 접수가 택배사에는 남아 있습니다. 예외 처리함에서 확인해 주세요.");
        }
        return view(pickupId);
    }

    /** 박스마다 담은 상품. 화면이 준 구성이 있으면 그것을, 없으면 접수할 때 함께 보낸 표시를 쓴다 */
    private static List<List<BoxLine>> plans(Booked r, List<Box> given) {
        List<List<BoxLine>> out = new ArrayList<>();
        for (BookedBox b : r.boxes()) out.add(lines(b.ref()));
        if (!out.contains(null)) return out;
        if (given == null || given.size() != r.boxes().size()) throw new BusinessException(ErrorCode.PICKUP_BOXES_REQUIRED, "택배사 답에 박스 구성이 없습니다. 박스마다 담은 상품을 넣어 다시 확인해 주세요.");
        return given.stream().map(Box::lines).toList();
    }

    private void close(Pickup p, LocalDateTime now, String cancelReasonCd, String histReasonCd, String desc) {
        String before = p.pickupStatusCd;
        p.pickupStatusCd = "CANCELED";
        p.pickupCancelReasonCd = cancelReasonCd;
        p.statusChangedAt = now;
        p.pickupRequestEnc = null;
        com.shop.common.persistence.RowVersions.requireUpdated(mapper.updatePickup(p), "DLV_PICKUP", p.pickupId);
        p.rowVer++;
        Hist h = PickupSync.hist(before, p.pickupStatusCd, histReasonCd, now, Cause.admin(desc, null));
        h.pickupId = p.pickupId;
        h.targetRowVer = p.rowVer;
        h.validWaybillCnt = 0;
        h.arrivedWaybillCnt = 0;
        h.lostWaybillCnt = 0;
        h.failedWaybillCnt = 0;
        mapper.insertHist(h);
    }

    private Booking view(long pickupId) {
        return tx.execute(t -> {
            Locked k = locks.byPickup(pickupId, false);
            Pickup p = k.pickup(pickupId);
            return new Booking(pickupId, k.pending(p), p.courierBookingNo, p.scheduledVisitDt, k.waybillsOf(pickupId).stream().map(w -> w.trackingNo).toList());
        });
    }

    private static BusinessException conflict(String why) { return PickupRequestService.conflict(why); }
    private static BusinessException invalid(String why) { return PickupRequestService.invalid(why); }
}
