package com.shop.pickup.service;

import com.shop.common.code.CodeCache;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.carrier.CourierException;
import com.shop.pickup.courier.ReturnCourierClient;
import com.shop.pickup.domain.PickupRows.CourierLog;
import com.shop.pickup.domain.PickupRows.Hist;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Source;
import com.shop.pickup.domain.PickupRows.SourceItem;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupExpiryRules;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import com.shop.pickup.service.PickupSync.Cause;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 회수 요청: 만들기, 회수지 변경, 취소 (배송 DC-244 A, DC-257 A, 20-1) */
@Service
public class PickupRequestService {

    public record Sender(String name, String mobilePhone, String postalCode, String roadAddress, String lotNumberAddress, String legalDongCd,
                         String detailAddress, String placeCd, String requestNote) {
        @Override public String toString() { return "Sender[가림]"; }
    }

    private static final List<String> PLACES = List.of("DOOR", "SECURITY_OFFICE", "PARCEL_LOCKER", "IN_PERSON", "OTHER");

    private final PickupMapper mapper;
    private final PickupLocks locks;
    private final PickupSync sync;
    private final CourierLogs logs;
    private final ReturnCourierClient courier;
    private final FieldCipher cipher;
    private final CodeCache codes;
    private final BusinessCalendar calendar;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final PolicyValues policy;
    private final boolean createEnabled;

    public PickupRequestService(PickupMapper mapper, PickupLocks locks, PickupSync sync, CourierLogs logs, ReturnCourierClient courier, FieldCipher cipher,
                                CodeCache codes, BusinessCalendar calendar, PlatformTransactionManager tm, Clock clock, PolicyValues policy,
                                @org.springframework.beans.factory.annotation.Value("${shop.pickup.create-enabled:false}") boolean createEnabled) {
        this.policy = policy;
        this.createEnabled = createEnabled;
        this.mapper = mapper;
        this.locks = locks;
        this.sync = sync;
        this.logs = logs;
        this.courier = courier;
        this.cipher = cipher;
        this.codes = codes;
        this.calendar = calendar;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /**
     * 승인된 반품 신청 1건에 회수 요청 1건. 회수지는 주문의 배송지를 복사한다.
     * 목표 접수일은 서버가 요청일 + 원인 코드의 영업일 수(ATTR1)로 계산하고 그 뒤 고치지 않는다 (DC-54 A).
     */
    @Transactional
    public long create(String claimNo, LocalDate desiredDt, String requestNote) {
        // 새 회수를 만드는 자리는 여기 하나다. 끄면 새 회수만 막고, 이미 시작한 회수는 끝까지 처리한다
        if (!createEnabled) throw new BusinessException(ErrorCode.PICKUP_DISABLED, "택배 회수는 아직 열지 않은 기능입니다. 고객이 직접 보내는 반품으로 처리해 주세요.");
        LocalDateTime now = LocalDateTime.now(clock);
        Long orderId = mapper.findOrderIdOfClaim(claimNo);
        if (orderId == null) throw PickupLocks.notFound();
        mapper.lockOrders(List.of(orderId));
        Source s = mapper.lockSource(claimNo);
        if (!s.claimTypeCd.equals("RETURN") || !s.claimStatusCd.equals("APPROVED")) throw conflict("승인된 반품 신청만 회수할 수 있습니다.");
        if (s.piiPurgedAt != null || s.senderNm == null) throw conflict("주문의 배송지 정보가 지워져 회수지를 만들 수 없습니다.");
        if (mapper.countRequestsOfClaim(s.claimId) > 0) throw conflict("이미 회수 요청이 있는 반품입니다.");
        List<SourceItem> items = mapper.findSourceItems(s.claimId).stream().filter(i -> i.openQty > 0).toList();
        if (items.isEmpty()) throw conflict("회수할 상품이 없습니다.");
        List<Long> warehouses = items.stream().map(i -> i.warehouseId).distinct().toList();
        if (warehouses.size() != 1 || warehouses.get(0) == null) throw conflict("상품을 보낸 창고가 하나로 정해지지 않아 회수 요청을 만들 수 없습니다.");
        if (desiredDt != null && desiredDt.isBefore(now.toLocalDate())) throw invalid("희망일은 오늘부터 고를 수 있습니다.");

        Request r = new Request();
        r.pickupReasonCd = "RETURN_PICKUP";
        r.pickupRequestKeyVal = "CLAIM:" + s.claimId;
        r.orderId = s.orderId;
        r.claimId = s.claimId;
        r.pickupRequestStatusCd = "PICKUP_READY";
        r.requestedAt = now;
        r.statusChangedAt = now;
        r.internalPickupTargetDt = target(r.pickupReasonCd, now.toLocalDate());
        r.warehouseId = warehouses.get(0);
        r.desiredPickupDt = desiredDt;
        r.senderNm = s.senderNm;
        r.senderMobilePhoneNumberEnc = s.senderMobilePhoneNumberEnc;
        r.postalCodeVal = s.postalCodeVal;
        r.legalDongCd = s.legalDongCd;
        r.roadAddr = s.roadAddr;
        r.lotNumberAddr = s.lotNumberAddr;
        r.detailAddressEnc = s.detailAddressEnc;
        r.pickupPlaceCd = s.pickupPlaceCd;
        r.pickupRequestEnc = note(requestNote);
        r.piiRetentionReasonCd = s.piiRetentionReasonCd;
        r.piiRetentionBaseDt = s.piiRetentionBaseDt;
        r.piiRetentionEndDt = s.piiRetentionEndDt;
        mapper.insertRequest(r);
        mapper.updateClaimPickupMethod(method(s.claimId, "COURIER_PICKUP", PickupExpiryRules.dueAt((s.approvedAt == null ? now : s.approvedAt).toLocalDate(), policy.number(PolicyKey.CLAIM_PICKUP_LIMIT_DAYS)), now));
        for (SourceItem x : items) {
            Item i = new Item();
            i.pickupRequestId = r.pickupRequestId;
            i.claimItemId = x.claimItemId;
            i.skuId = x.skuId;
            i.freebieItemId = x.freebieItemId;
            i.pickupRequestItemStatusCd = "WAITING";
            i.statusChangedAt = now;
            i.requestQty = x.openQty;
            mapper.insertItem(i);
        }
        Hist h = PickupSync.hist(null, r.pickupRequestStatusCd, "PICKUP_REQUEST_CREATED", now, Cause.NONE);
        h.pickupRequestId = r.pickupRequestId;
        mapper.insertHist(h);
        return r.pickupRequestId;
    }

    private LocalDate target(String reasonCd, LocalDate today) {
        var reason = codes.values("PICKUP_REASON").get(reasonCd);
        if (reason == null || reason.attr1Val == null) throw new BusinessException(ErrorCode.PICKUP_NOT_DECIDED, "회수 접수의 목표 일수가 정해지지 않아 회수 요청을 만들 수 없습니다.");   // DC-272
        return calendar.plusBusinessDays(today, Integer.parseInt(reason.attr1Val));
    }

    /** 접수 전이나 회수 실패 뒤에만. 이미 택배사에 보낸 주소는 접수 행에 그대로 남는다. 이력에는 바뀐 항목 이름만 남긴다 */
    @Transactional
    public PickupResult changeSender(long requestId, Sender s, long rowVersion) {
        LocalDateTime now = LocalDateTime.now(clock);
        String phone = s.mobilePhone() == null ? "" : s.mobilePhone().replaceAll("[^0-9]", "");
        if (blank(s.name(), 50) || !phone.matches("01[0-9]{8,9}") || s.postalCode() == null || !s.postalCode().matches("[0-9]{5}") || blank(s.roadAddress(), 100)
                || blank(s.detailAddress(), 60) || (s.lotNumberAddress() != null && s.lotNumberAddress().length() > 100)
                || (s.legalDongCd() != null && !s.legalDongCd().matches("[0-9]{10}")) || !PLACES.contains(s.placeCd())) throw invalid("회수지를 확인해 주세요.");
        Locked k = locks.byRequest(requestId, false);
        Request r = k.request(requestId);
        version(r.rowVer, rowVersion, requestId);
        String why = changeBlocked(k, r);
        if (why != null) throw conflict(why);

        List<String> changed = new ArrayList<>();
        if (!Objects.equals(r.senderNm, s.name())) changed.add("이름");
        if (!Objects.equals(cipher.decryptToString(r.senderMobilePhoneNumberEnc), phone)) changed.add("휴대폰 번호");
        if (!Objects.equals(r.postalCodeVal, s.postalCode()) || !Objects.equals(r.roadAddr, s.roadAddress()) || !Objects.equals(r.lotNumberAddr, s.lotNumberAddress())) changed.add("주소");
        if (!Objects.equals(cipher.decryptToString(r.detailAddressEnc), s.detailAddress())) changed.add("상세 주소");
        if (!Objects.equals(r.pickupPlaceCd, s.placeCd())) changed.add("회수 장소");
        String note = s.requestNote() == null || s.requestNote().isBlank() ? null : s.requestNote().strip();
        if (!Objects.equals(cipher.decryptToString(r.pickupRequestEnc), note)) changed.add("요청 사항");
        if (changed.isEmpty()) return PickupResult.of(k, null);

        r.senderNm = s.name();
        r.senderMobilePhoneNumberEnc = cipher.encrypt(phone);
        r.postalCodeVal = s.postalCode();
        r.legalDongCd = s.legalDongCd();
        r.roadAddr = s.roadAddress();
        r.lotNumberAddr = s.lotNumberAddress();
        r.detailAddressEnc = cipher.encrypt(s.detailAddress());
        r.pickupPlaceCd = s.placeCd();
        r.pickupRequestEnc = note(note);
        sync.write(r);
        Hist h = PickupSync.hist(r.pickupRequestStatusCd, r.pickupRequestStatusCd, "SENDER_ADDRESS_CHANGED", now, Cause.NONE);
        h.historyEventTypeCd = "SENDER_ADDRESS_CHANGED";
        h.pickupRequestId = requestId;
        h.targetRowVer = r.rowVer;
        h.changedItemsJson = "[\"" + String.join("\",\"", changed) + "\"]";   // 위에서 정한 항목 이름뿐이라 따로 바꿀 글자가 없다
        mapper.insertHist(h);
        return PickupResult.of(k, null);
    }

    static String changeBlocked(Locked k, Request r) {
        if (r.pickupRequestStatusCd.equals("PICKUP_COMPLETED") || r.pickupRequestStatusCd.equals("CANCELED")) return "끝난 회수입니다.";
        if (r.currentPickupId != null) {
            Pickup p = k.pickup(r.currentPickupId);
            if (k.pending(p)) return "접수 결과를 먼저 확인해 주세요.";
            if (k.alive(p)) return "택배 접수를 취소한 뒤 바꿀 수 있습니다.";
        }
        return r.pickupRequestStatusCd.equals("ARRIVAL_CHECKING") ? "상품이 이미 도착했습니다." : null;
    }

    /**
     * 회수 요청 취소. 내 상품만 든 박스는 송장을 취소하고, 다른 반품과 함께 담기로 한 박스는 그대로 보내며 내 상품만 세지 않는다 (DC-271 A).
     * 택배사에 먼저 취소를 보내고 다시 잠가 확인한 뒤 반영한다. 중간에 끊겨도 같은 요청을 다시 보내면 이어진다.
     * 철회된 반품이면 까닭은 언제나 철회다. 아니면 관리자가 고른다: 고객 직접 발송이면 클레임의 회수 방법을 직접 발송으로 바꾸고 반품 신청은 그대로 둔다 (DC-273 B)
     */
    public PickupResult cancel(long requestId, String reasonCd, String reasonDesc, long rowVersion) {
        reason(reasonDesc);
        if (!CANCEL_REASONS.contains(reasonCd)) throw invalid("취소 까닭은 고객 직접 발송(CUSTOMER_SEND)이나 그 밖(OTHER)입니다.");
        record Plan(List<Waybill> boxes, Long pickupId) {}
        Plan plan = tx.execute(t -> {
            Locked k = locks.byRequest(requestId, true);
            Request r = k.request(requestId);
            version(r.rowVer, rowVersion, requestId);
            requireCancelable(k, r);
            return new Plan(open(k, r), r.currentPickupId);
        });
        for (Waybill w : plan.boxes()) cancelAtCourier(w, requestId);
        return tx.execute(t -> {
            LocalDateTime now = LocalDateTime.now(clock);
            Locked k = locks.byRequest(requestId, true);
            Request r = k.request(requestId);
            if (r.pickupRequestStatusCd.equals("CANCELED")) return PickupResult.of(k, null);
            // 취소를 보내는 사이 기사가 가져갔으면 회수를 이어 간다. 되돌릴 송장이 있어 사람이 본다
            requireCancelable(k, r);
            boolean withdrawn = "WITHDRAWN".equals(r.claimStatusCd);
            k.cancelReason = withdrawn ? "CLAIM_WITHDRAWN" : reasonCd;
            k.requestCancelReason = k.cancelReason;
            if (!withdrawn && reasonCd.equals("CUSTOMER_SEND") && r.claimId > 0) mapper.updateClaimPickupMethod(method(r.claimId, reasonCd, null, now));
            if (open(k, r).stream().anyMatch(w -> plan.boxes().stream().noneMatch(b -> b.pickupWaybillId.equals(w.pickupWaybillId))))
                throw conflict("그사이 접수가 바뀌었습니다. 새로 고친 뒤 다시 해 주세요.");
            for (Waybill w : open(k, r)) {
                w.pickupWaybillStatusCd = PickupCodes.code(PickupWaybillState.CANCELED);
                sync.write(w);
            }
            cancelItems(k, requestId, now);
            sync.apply(k, now, Cause.admin(reasonDesc.strip(), null));
            return PickupResult.of(k, r.currentPickupId);
        });
    }

    /** 요청 상품을 모두 취소로. 부르기 전에 k.requestCancelReason을 정하고, 부른 뒤 PickupSync가 요청의 상태를 다시 구한다 */
    static void cancelItems(Locked k, long requestId, LocalDateTime now) {
        for (Item i : k.itemsOf(requestId)) {
            i.canceledQty = i.requestQty;
            i.lastCanceledAt = now;
            i.lastCancelReasonCd = k.requestCancelReason;
            i.dirty = true;
        }
    }

    private static final java.util.Set<String> CANCEL_REASONS = java.util.Set.of("CUSTOMER_SEND", "OTHER");

    private static com.shop.pickup.domain.PickupRows.ClaimMethod method(long claimId, String methodCd, LocalDateTime dueAt, LocalDateTime now) {
        var m = new com.shop.pickup.domain.PickupRows.ClaimMethod();
        m.claimId = claimId;
        m.pickupMethodCd = methodCd;
        m.pickupDueAt = dueAt;
        m.setUpdatedAt(now);
        return m;
    }

    /** 함께 취소할 박스: 아직 가져가지 않았고 내 상품만 든 것 */
    private static List<Waybill> open(Locked k, Request r) {
        return k.waybillsOfRequest(r.pickupRequestId).stream().filter(w -> Locked.state(w) == PickupWaybillState.ISSUED && !shared(k, w, r)).toList();
    }

    private static void requireCancelable(Locked k, Request r) {
        String why = cancelBlocked(k, r);
        if (why != null) throw conflict(why);
    }

    /** 다른 반품의 상품이 함께 든 박스. 이미 취소된 반품의 상품은 세지 않는다. 그런 박스는 송장을 취소하지 않고 그대로 보낸다 (DC-271 A) */
    static boolean shared(Locked k, Waybill w, Request r) {
        return k.linesOf(w.pickupWaybillId).stream().anyMatch(l -> k.item(l.pickupRequestItemId).pickupRequestId != r.pickupRequestId && !k.closed(l.pickupRequestItemId));
    }

    static String cancelBlocked(Locked k, Request r) {
        if (r.pickupRequestStatusCd.equals("PICKUP_COMPLETED") || r.pickupRequestStatusCd.equals("CANCELED")) return "끝난 회수입니다.";
        if (r.currentPickupId != null && k.pending(k.pickup(r.currentPickupId))) return "접수 결과를 먼저 확인해 주세요.";
        if (k.waybillsOfRequest(r.pickupRequestId).stream().map(Locked::state).anyMatch(s -> s == PickupWaybillState.PICKED_UP || s == PickupWaybillState.IN_TRANSIT
                || s == PickupWaybillState.ARRIVED || s == PickupWaybillState.LOST)) return "기사가 가져간 박스가 있어 취소할 수 없습니다.";
        return null;
    }

    void cancelAtCourier(Waybill w, long requestId) {
        CourierLog log = CourierLogs.row("CANCEL_TRACKING_NO", w.externalVendorId, requestId, w.pickupId);
        log.pickupWaybillId = w.pickupWaybillId;
        log.trackingNo = w.trackingNo;
        logs.start(log);
        try {
            courier.cancel(w.trackingNo);
        } catch (CourierException e) {
            logs.finish(log, PickupBookingService.resultOf(e));
            throw new BusinessException(ErrorCode.CARRIER_ERROR, "택배사에서 송장을 취소하지 못했습니다. 같은 요청을 다시 보내 주세요.");
        }
        logs.finish(log, "SUCCESS");
    }

    private byte[] note(String v) {
        if (v == null || v.isBlank()) return null;
        if (v.strip().length() > 100) throw invalid("요청 사항은 100자까지 넣을 수 있습니다.");
        return cipher.encrypt(v.strip());
    }

    private static boolean blank(String v, int max) {
        return v == null || v.isBlank() || v.length() > max;
    }

    static void reason(String v) {
        if (blank(v, 167)) throw invalid("까닭을 1자에서 167자로 적어 주세요.");
    }

    static void version(long actual, long seen, long id) {
        if (actual != seen) throw new com.shop.common.persistence.RowVersionConflictException("DLV_PICKUP", id);
    }

    static BusinessException conflict(String why) {
        return new BusinessException(ErrorCode.PICKUP_STATE_CONFLICT, why);
    }

    static BusinessException invalid(String why) {
        return new BusinessException(ErrorCode.PICKUP_INPUT_INVALID, why);
    }
}
