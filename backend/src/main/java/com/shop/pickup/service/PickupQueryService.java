package com.shop.pickup.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.pickup.domain.PickupRows.Item;
import com.shop.pickup.domain.PickupRows.Line;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.domain.PickupRows.Waybill;
import com.shop.pickup.mapper.PickupQueryMapper;
import com.shop.pickup.mapper.PickupQueryMapper.Filter;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** 관리자 회수 조회. 할 수 있는 처리와 막힌 까닭은 쓰기 서비스와 같은 검사로 구한다 */
@Service
public class PickupQueryService {

    public record Search(String status, String reason, Long warehouseId, String claimNo, String orderNo, LocalDate from, LocalDate to, boolean openOnly,
                         boolean manualOpen, boolean overdue, boolean countWaiting, boolean resultPending) {}
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}
    /** 접속 기록에 남길 정보주체와 조건을 함께 돌려준다 */
    public record Detail(Long memberId, String orderNo, Map<String, Object> body) {}

    private final PickupQueryMapper mapper;
    private final PickupLocks locks;
    private final FieldCipher cipher;
    private final Clock clock;

    public PickupQueryService(PickupQueryMapper mapper, PickupLocks locks, FieldCipher cipher, Clock clock) {
        this.mapper = mapper;
        this.locks = locks;
        this.cipher = cipher;
        this.clock = clock;
    }

    /** scopes: 담당 창고. null이면 전체 */
    @Transactional(readOnly = true)
    public Page list(Search s, Integer page, Integer size, List<Long> scopes) {
        if (s.from() != null && s.to() != null && s.from().isAfter(s.to())) throw PickupRequestService.invalid("시작일이 종료일보다 늦습니다.");
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.min(100, Math.max(1, size));
        if (scopes != null && scopes.isEmpty()) return new Page(p, n, 0, List.of());
        Filter f = new Filter(s.status(), s.reason(), s.warehouseId(), s.claimNo(), s.orderNo(), s.from() == null ? null : s.from().atStartOfDay(),
                s.to() == null ? null : s.to().plusDays(1).atStartOfDay(), s.openOnly(), s.manualOpen(), s.overdue(), s.countWaiting(), s.resultPending(),
                LocalDate.now(clock), scopes, n, (long) (p - 1) * n);
        return new Page(p, n, mapper.count(f), mapper.list(f));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> counts(List<Long> scopes) {
        if (scopes != null && scopes.isEmpty()) {
            Map<String, Object> zero = new LinkedHashMap<>();
            for (String c : List.of("PICKUP_READY", "PICKUP_BOOKED", "PICKUP_FAILED", "ARRIVAL_CHECKING", "RESULT_PENDING", "COUNT_WAITING", "MANUAL_OPEN", "OVERDUE")) zero.put(c, 0);
            return zero;
        }
        return mapper.counts(LocalDate.now(clock), scopes);
    }

    /** 박스를 받은 담당자가 송장번호로 연다. 이름과 주소는 없다. 출고 송장이면 담당 창고의 출고 요청만 알려 준다 */
    @Transactional(readOnly = true)
    public Map<String, Object> byTrackingNo(String raw, List<Long> scopes) {
        String no = raw == null ? "" : raw.replaceAll("[-\\s]", "");
        if (!no.matches("[0-9A-Za-z]{6,30}")) throw PickupRequestService.invalid("송장번호를 확인해 주세요.");
        Map<String, Object> w = mapper.findByTrackingNo(no);
        if (w == null) {
            List<Map<String, Object>> s = mapper.shipmentOfTrackingNo(no);
            if (s.isEmpty()) throw PickupLocks.notFound();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("KIND", "SHIPMENT");
            out.put("SHIPMENT_REQUEST_IDS", s.stream().filter(x -> scopes == null || scopes.contains(((Number) x.get("WAREHOUSE_ID")).longValue())).map(x -> x.get("SHIPMENT_REQUEST_ID")).toList());
            return out;
        }
        if (scopes != null && !scopes.contains(((Number) w.get("WAREHOUSE_ID")).longValue())) throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "담당 창고가 아닙니다.");
        PickupWaybillState state = PickupCodes.waybill((String) w.get("PICKUP_WAYBILL_STATUS_CD"));
        List<Map<String, Object>> rs = mapper.requestsOfWaybill(((Number) w.get("PICKUP_WAYBILL_ID")).longValue());
        for (Map<String, Object> r : rs) {
            boolean ended = List.of("PICKUP_COMPLETED", "CANCELED").contains((String) r.get("PICKUP_REQUEST_STATUS_CD"));
            boolean counted = ((Number) r.remove("UNCOUNTED_CNT")).longValue() == 0;
            r.put("NEXT_ACTION_CD", switch (state) {
                case CANCELED -> ended ? "CUSTOMER_PROPERTY" : "RESTORE";
                case ARRIVED -> counted ? "VIEW" : "COUNT";
                case LOST -> "VIEW";
                default -> "ARRIVAL";
            });
        }
        Map<String, Object> out = new LinkedHashMap<>(w);
        out.put("REQUESTS", rs);
        return out;
    }

    @Transactional(readOnly = true)
    public Detail detail(long requestId) {
        Locked k = locks.peek(requestId);
        Request r = k.request(requestId);
        Map<String, Object> head = mapper.head(requestId, java.time.LocalDateTime.now(clock));
        Map<Long, Map<String, Object>> names = new HashMap<>();
        mapper.itemNames(k.requests.keySet()).forEach(m -> names.put(((Number) m.get("PICKUP_REQUEST_ITEM_ID")).longValue(), m));
        List<Waybill> boxes = k.waybillsOfRequest(requestId);
        List<Pickup> pickups = k.pickups.values().stream().filter(p -> k.requestsOfPickup.getOrDefault(p.pickupId, List.of()).contains(requestId)).toList();

        TreeSet<Long> admins = new TreeSet<>();
        boxes.forEach(w -> {
            add(admins, w.manualDeliveryInputByAdminUserId);
            k.linesOf(w.pickupWaybillId).forEach(l -> { add(admins, l.countedByAdminUserId); add(admins, l.countCorrectedByAdminUserId); add(admins, l.differenceResolvedByAdminUserId); });
        });
        Map<Long, Object> adminNm = new HashMap<>();
        if (!admins.isEmpty()) mapper.adminNames(admins).forEach(a -> adminNm.put(((Number) a.get("ADMIN_USER_ID")).longValue(), a.get("ADMIN_NM")));
        Map<Long, List<Map<String, Object>>> events = new HashMap<>();
        if (!boxes.isEmpty()) mapper.events(boxes.stream().map(w -> w.pickupWaybillId).toList())
                .forEach(e -> events.computeIfAbsent(((Number) e.get("PICKUP_WAYBILL_ID")).longValue(), x -> new ArrayList<>()).add(e));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request", request(r, head));
        body.put("items", k.itemsOf(requestId).stream().map(i -> item(k, i, names.getOrDefault(i.pickupRequestItemId, Map.of()))).toList());
        // 지금 접수에 함께 묶인 다른 회수의 상품. 박스를 다시 적을 때 필요하다
        body.put("mergedItems", r.currentPickupId == null ? List.of() : k.requestsOfPickup.get(r.currentPickupId).stream().filter(x -> x != requestId).flatMap(x -> k.itemsOf(x).stream())
                .map(i -> merged(i, names.getOrDefault(i.pickupRequestItemId, Map.of()))).toList());
        body.put("pickups", pickups.stream().map(p -> pickup(k, p)).toList());
        body.put("boxes", boxes.stream().map(w -> box(k, w, requestId, names, adminNm, events.getOrDefault(w.pickupWaybillId, List.of()))).toList());
        body.put("history", mapper.history(requestId, pickups.stream().map(p -> p.pickupId).toList()));
        body.put("actions", actions(k, r));
        Object member = head.get("MEMBER_ID");
        return new Detail(member == null ? null : ((Number) member).longValue(), (String) head.get("ORDER_NO"), body);
    }

    public static final java.util.Set<String> UNMASK_GROUPS = java.util.Set.of("SENDER_CONTACT", "PICKUP_ADDRESS", "PICKUP_REQUEST_NOTE");

    /** 고른 항목만 원래 값으로. 파기되었거나 없으면 null */
    @Transactional(readOnly = true)
    public Detail unmask(long requestId, java.util.Collection<String> groups) {
        if (groups == null || groups.isEmpty() || !UNMASK_GROUPS.containsAll(groups)) throw PickupRequestService.invalid("가림을 풀 항목을 골라 주세요.");
        Request r = locks.peek(requestId).request(requestId);
        Map<String, Object> head = mapper.head(requestId, java.time.LocalDateTime.now(clock));
        Map<String, Object> m = new LinkedHashMap<>();
        if (groups.contains("SENDER_CONTACT")) {
            m.put("SENDER_NM", r.senderNm);
            m.put("SENDER_MOBILE_PHONE_NUMBER", cipher.decryptToString(r.senderMobilePhoneNumberEnc));
        }
        if (groups.contains("PICKUP_ADDRESS")) {
            m.put("POSTAL_CODE_VAL", r.postalCodeVal);
            m.put("ROAD_ADDR", r.roadAddr);
            m.put("LOT_NUMBER_ADDR", r.lotNumberAddr);
            m.put("DETAIL_ADDRESS", cipher.decryptToString(r.detailAddressEnc));
        }
        if (groups.contains("PICKUP_REQUEST_NOTE")) m.put("PICKUP_REQUEST_NOTE", cipher.decryptToString(r.pickupRequestEnc));
        Object member = head.get("MEMBER_ID");
        return new Detail(member == null ? null : ((Number) member).longValue(), (String) head.get("ORDER_NO"), m);
    }

    private Map<String, Object> request(Request r, Map<String, Object> head) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PICKUP_REQUEST_ID", r.pickupRequestId);
        m.put("CLAIM_NO", head.get("CLAIM_NO"));
        m.put("CLAIM_STATUS_CD", head.get("CLAIM_STATUS_CD"));
        m.put("CLAIM_REQUESTED_AT", head.get("CLAIM_REQUESTED_AT"));
        m.put("PICKUP_DUE_AT", head.get("PICKUP_DUE_AT"));   // 회수 기한 (CL-216 A)
        m.put("PICKUP_OVERDUE_YN", head.get("PICKUP_OVERDUE_YN"));
        m.put("ORDER_NO", head.get("ORDER_NO"));
        m.put("PICKUP_REASON_CD", r.pickupReasonCd);
        m.put("PICKUP_REQUEST_STATUS_CD", r.pickupRequestStatusCd);
        m.put("PICKUP_REQUEST_CANCEL_REASON_CD", r.pickupRequestCancelReasonCd);
        m.put("WAREHOUSE_ID", r.warehouseId);
        m.put("REQUESTED_AT", r.requestedAt);
        m.put("INTERNAL_PICKUP_TARGET_DT", r.internalPickupTargetDt);
        m.put("DESIRED_PICKUP_DT", r.desiredPickupDt);
        m.put("FIRST_BOX_ARRIVED_AT", r.firstBoxArrivedAt);
        m.put("LAST_BOX_ARRIVED_AT", r.lastBoxArrivedAt);
        m.put("SENDER_NM", maskName(r.senderNm));
        m.put("SENDER_MOBILE_PHONE_NUMBER", maskPhone(cipher.decryptToString(r.senderMobilePhoneNumberEnc)));
        m.put("POSTAL_CODE_VAL", r.postalCodeVal);
        m.put("ROAD_ADDR", r.roadAddr);
        m.put("DETAIL_ADDRESS", r.detailAddressEnc == null ? null : "***");
        m.put("PICKUP_REQUEST_NOTE_YN", r.pickupRequestEnc == null ? "N" : "Y");
        m.put("PICKUP_PLACE_CD", r.pickupPlaceCd);
        m.put("CURRENT_PICKUP_ID", r.currentPickupId);
        m.put("PICKUP_RETRY_CNT", r.pickupRetryCnt);
        m.put("LAST_PICKUP_FAILURE_REASON_CD", r.lastPickupFailureReasonCd);
        m.put("PICKUP_MANUAL_CHECK_REASON_CD", r.pickupManualCheckReasonCd);
        m.put("MANUAL_CHECK_FLAGGED_AT", r.manualCheckFlaggedAt);
        m.put("MANUAL_CHECK_RESOLVED_AT", r.manualCheckResolvedAt);
        m.put("ROW_VER", r.rowVer);
        return m;
    }

    private static Map<String, Object> item(Locked k, Item i, Map<String, Object> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PICKUP_REQUEST_ITEM_ID", i.pickupRequestItemId);
        for (String c : List.of("ORDER_ITEM_ID", "FREEBIE_ITEM_ID", "ITEM_NM", "COLOR_NM", "SIZE_NM")) m.put(c, names.get(c));
        m.put("LOST_CLAIM_ITEM_ID", names.get("LOST_CLAIM_ITEM_ID"));   // 오지 않은 상품의 심사가 있거나 시작해야 하면 그 신청 상품 (CL-220 A)
        m.put("PICKUP_REQUEST_ITEM_STATUS_CD", i.pickupRequestItemStatusCd);
        m.put("REQUEST_QTY", i.requestQty);
        m.put("CANCELED_QTY", i.canceledQty);
        m.put("BOOKED_QTY", i.bookedQty);
        m.put("PICKED_UP_QTY", i.pickedUpQty);
        m.put("ARRIVED_QTY", i.arrivedQty);
        m.put("NOT_ARRIVED_QTY", i.notArrivedQty);
        m.put("EXCESS_ARRIVED_QTY", i.excessArrivedQty);
        m.put("COURIER_LOST_QTY", i.courierLostQty);
        m.put("COURIER_DAMAGED_QTY", i.courierDamagedQty);
        m.put("EXCESS_HANDLING_CD", i.excessHandlingCd);
        int open = PickupBookingService.openQty(i);
        m.put("BOOKABLE_QTY", open);
        m.put("CANCELABLE_QTY", open);
        m.put("ROW_VER", i.rowVer);
        m.put("actions", map("HANDLE_EXCESS", PickupCountService.excessBlocked(k, i)));
        return m;
    }

    private static Map<String, Object> merged(Item i, Map<String, Object> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PICKUP_REQUEST_ITEM_ID", i.pickupRequestItemId);
        m.put("PICKUP_REQUEST_ID", i.pickupRequestId);
        for (String c : List.of("ITEM_NM", "COLOR_NM", "SIZE_NM")) m.put(c, names.get(c));
        m.put("BOOKABLE_QTY", PickupBookingService.openQty(i));
        return m;
    }

    private static Map<String, Object> pickup(Locked k, Pickup p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PICKUP_ID", p.pickupId);
        m.put("PICKUP_STATUS_CD", p.pickupStatusCd);
        m.put("RESULT_PENDING_YN", k.pending(p) ? "Y" : "N");
        m.put("PICKUP_BOOKED_AT", p.pickupBookedAt);
        m.put("COURIER_BOOKING_NO", p.courierBookingNo);
        m.put("SCHEDULED_VISIT_DT", p.scheduledVisitDt);
        m.put("PICKUP_FAILURE_REASON_CD", p.pickupFailureReasonCd);
        m.put("PICKUP_CANCEL_REASON_CD", p.pickupCancelReasonCd);
        m.put("REMOTE_AREA_CD", p.remoteAreaCd);
        m.put("MERGED_REQUEST_IDS", k.requestsOfPickup.get(p.pickupId));
        m.put("ROW_VER", p.rowVer);
        return m;
    }

    private static Map<String, Object> box(Locked k, Waybill w, long requestId, Map<Long, Map<String, Object>> names, Map<Long, Object> admins, List<Map<String, Object>> events) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PICKUP_WAYBILL_ID", w.pickupWaybillId);
        m.put("PICKUP_ID", w.pickupId);
        m.put("TRACKING_NO", w.trackingNo);
        m.put("BOX_SIZE_CD", w.boxSizeCd);
        m.put("WEIGHT_GRAM_VAL", w.weightGramVal);
        m.put("DECLARED_VALUE_AMT", w.declaredValueAmt);
        m.put("BASE_FREIGHT_AMT", w.baseFreightAmt);
        m.put("SURCHARGE_FREIGHT_AMT", w.surchargeFreightAmt);
        m.put("FREIGHT_BEARER_CD", w.freightBearerCd);
        m.put("PICKUP_WAYBILL_STATUS_CD", w.pickupWaybillStatusCd);
        m.put("PICKED_UP_AT", w.pickedUpAt);
        m.put("EXPECTED_DELIVERY_DT", w.expectedDeliveryDt);
        m.put("DELIVERED_AT", w.deliveredAt);
        m.put("DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL", w.deliveryEvidenceCourierEventRawVal);
        m.put("MANUAL_DELIVERY_BASIS_CN", w.manualDeliveryBasisCn);
        m.put("MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_NM", nm(admins, w.manualDeliveryInputByAdminUserId));
        m.put("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD", w.pickupWaybillManualCheckReasonCd);
        m.put("MANUAL_CHECK_RESOLVED_AT", w.manualCheckResolvedAt);
        m.put("ROW_VER", w.rowVer);
        List<Line> lines = k.linesOf(w.pickupWaybillId);
        // 세기는 박스 전체를 한 번에 하므로 합친 박스면 다른 요청의 상품도 보인다. 어느 요청의 것인지 함께 준다
        m.put("lines", lines.stream().map(l -> line(k, w, l, requestId, names.getOrDefault(l.pickupRequestItemId, Map.of()), admins)).toList());
        m.put("events", events);
        m.put("actions", map("ARRIVAL", PickupCountService.arrivalBlocked(k, w), "COUNT", PickupCountService.countBlocked(k, w), "CONFIRM_LOSS", PickupCountService.lossBlocked(k, w),
                "WEIGHT", PickupFreightService.measureBlocked(w), "RESOLVE_CHECK", PickupManualCheckService.blocked(w), "REFRESH_TRACKING", null));   // 취소한 송장도 읽는다: 실제로 움직인 박스를 찾으려고
        return m;
    }

    private static Map<String, Object> line(Locked k, Waybill w, Line l, long requestId, Map<String, Object> names, Map<Long, Object> admins) {
        Map<String, Object> m = new LinkedHashMap<>();
        long owner = k.item(l.pickupRequestItemId).pickupRequestId;
        m.put("PICKUP_REQUEST_ITEM_ID", l.pickupRequestItemId);
        m.put("PICKUP_REQUEST_ID", owner);
        for (String c : List.of("ITEM_NM", "COLOR_NM", "SIZE_NM")) m.put(c, names.get(c));
        m.put("OTHER_REQUEST_YN", owner == requestId ? "N" : "Y");
        m.put("WITHDRAWN_YN", k.withdrawn(l.pickupRequestItemId) ? "Y" : "N");
        m.put("BOOKED_QTY", l.bookedQty);
        m.put("COUNTED_QTY", l.countedQty);
        m.put("COUNT_METHOD_CD", l.countMethodCd);
        m.put("COUNTED_AT", l.countedAt);
        m.put("COUNTED_BY_ADMIN_USER_NM", nm(admins, l.countedByAdminUserId));
        m.put("SHORTAGE_QTY", l.countedQty == null ? null : l.shortageQty());
        m.put("EXCESS_QTY", l.countedQty == null ? null : Math.max(0, l.countedQty - l.bookedQty));
        m.put("COURIER_LOST_QTY", l.courierLostQty);
        m.put("NOT_PACKED_QTY", l.notPackedQty);
        m.put("OTHER_BOX_QTY", l.otherBoxQty);
        m.put("COURIER_DAMAGED_QTY", l.courierDamagedQty);
        m.put("DIFFERENCE_RESOLVED_AT", l.differenceResolvedAt);
        m.put("PREVIOUS_COUNTED_QTY", l.previousCountedQty);
        m.put("COUNT_CORRECTED_AT", l.countCorrectedAt);
        m.put("COUNT_CORRECTED_BY_ADMIN_USER_NM", nm(admins, l.countCorrectedByAdminUserId));
        m.put("COUNT_CORRECTION_REASON_CN", l.countCorrectionReasonCn);
        m.put("ROW_VER", l.rowVer);
        m.put("actions", map("CORRECT", PickupCountService.correctBlocked(k, w, l), "RESOLVE", PickupCountService.resolveBlocked(k, w, l)));
        return m;
    }

    private static Map<String, Object> actions(Locked k, Request r) {
        Pickup p = r.currentPickupId == null ? null : k.pickup(r.currentPickupId);
        boolean pending = p != null && k.pending(p);
        String notPending = pending ? null : "확인할 접수 결과가 없습니다.";
        String book = PickupBookingService.bookBlocked(k, r);
        return map("BOOK", book, "CHANGE_SENDER", PickupRequestService.changeBlocked(k, r), "CANCEL_BOOKING", p == null ? "접수한 것이 없습니다." : PickupBookingService.cancelBookingBlocked(k, p),
                "CANCEL", PickupRequestService.cancelBlocked(k, r), "CHECK_RESULT", notPending, "RESEND", notPending, "NOT_BOOKED", notPending, "RESOLVE_CHECK", PickupManualCheckService.blocked(k, r));
    }

    /** 값이 null이어도 칸을 꼭 보낸다. null이면 지금 할 수 있다는 뜻이다 */
    private static Map<String, Object> map(String... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static void add(TreeSet<Long> s, Long v) {
        if (v != null) s.add(v);
    }

    private static Object nm(Map<Long, Object> admins, Long id) {
        return id == null ? null : admins.get(id);
    }

    /** 1차 관리자 조회와 같은 가림 (홍길동 → 홍*동) */
    static String maskName(String n) {
        if (n == null || n.isEmpty()) return n;
        if (n.length() == 1) return "*";
        return n.length() == 2 ? n.charAt(0) + "*" : n.charAt(0) + "*".repeat(n.length() - 2) + n.charAt(n.length() - 1);
    }

    static String maskPhone(String p) {
        return p == null ? null : p.length() < 8 ? "***" : p.substring(0, 3) + "-****-" + p.substring(p.length() - 4);
    }
}
