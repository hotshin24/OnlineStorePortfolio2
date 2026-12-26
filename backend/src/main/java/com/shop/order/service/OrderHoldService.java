package com.shop.order.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.order.domain.OrderDetailRow;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.domain.OrderShipmentOrder;
import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 관리자 주문 보류·해제와 출고 요청 뒤 배송지 변경 (주문 7-6 A, OC-74 B, OC-224 C, 관리자 AD-50 A, 구현 IM-400~IM-406).
 * 모두 주문 행을 먼저 잠그고(잠금 순서 주문 → 출고 요청, DC-148 A) 화면에서 본 주문 행 버전과 비교한다(다르면 409, IM-409 A).
 * 관리자 작업 로그는 컨트롤러가 이 트랜잭션이 끝난 뒤 남긴다(IM-403 A, IM-405 A).
 * 같은 트랜잭션에서 주문 처리 기록 변경 행을 남긴다(주문 OC-376 A·OC-377 A, 구현 IM-455 A·IM-456 A).
 */
@Service
public class OrderHoldService {

    /** 보류 사유 (주문 OC-72 A 값 목록) */
    public static final Set<String> HOLD_REASONS = Set.of("RESALE_SUSPECTED", "PAYMENT_REVIEW", "ADDRESS_CHECK", "CUSTOMER_REQUEST", "OTHER");
    /** 관리자가 고르는 해제 사유. 자동 해제 ORDER_CLOSED는 받지 않는다 (IM-409 A) */
    public static final Set<String> RELEASE_REASONS = Set.of("REVIEW_CLEARED", "CUSTOMER_REQUEST_REVOKED", "OTHER");
    private static final Set<String> BEFORE_SHIP = Set.of("PAID", "SHIPMENT_REQUESTED");
    /** 처리 기록 요청자 (관리자 API라 선물 받는 사람·시스템은 받지 않음, IM-455 A) */
    public static final Set<String> REQUESTERS = Set.of("ORDERER", "RECIPIENT", "ADMIN");
    /** 처리 기록 접수 경로 (관리자 API라 고객 화면 CUSTOMER_SCREEN은 받지 않음, IM-455 A) */
    public static final Set<String> CHANNELS = Set.of("PHONE", "INQUIRY", "CHAT", "INTERNAL", "EMAIL");
    /** 배송지 변경 본인 확인 방법 (인증번호·본인인증은 근거 행이 없어 1차에는 받지 않음, IM-455 A) */
    public static final Set<String> IDENTITY_METHODS = Set.of("ORDER_INFO_MATCH", "NONE");

    /** 처리 기록의 요청자·접수 경로·본인 확인 (IM-455 A) */
    public record Requester(String requesterTypeCd, String requestChannelCd, String requesterVerificationMethodCd) {}

    /** 처리 결과: 관리자 작업 로그에 쓸 값 */
    public record Done(long orderId, int shipmentRequestCnt, List<String> changedItems) {}

    private final OrderMapper mapper;
    private final WarehouseWorkService warehouse;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final OrderRecords records;
    private final Clock clock;
    private final com.shop.delivery.service.DeliveryAreas areas;

    public OrderHoldService(OrderMapper mapper, WarehouseWorkService warehouse, FieldCipher cipher, Hasher hasher, OrderRecords records,
                            Clock clock, com.shop.delivery.service.DeliveryAreas areas) {
        this.areas = areas;
        this.mapper = mapper;
        this.warehouse = warehouse;
        this.cipher = cipher;
        this.hasher = hasher;
        this.records = records;
        this.clock = clock;
    }

    /**
     * 보류 (IM-400 A, IM-401 A): 결제가 끝났고 출고 전 주문 상품(결제 완료·출고 요청)이 하나 이상 남은 주문만, 이미 보류 중이면 409.
     * 같은 트랜잭션에서 아직 출발하지 않은 출고 요청 모두에 ORDER_HOLD 보류를 건다.
     */
    @Transactional
    public Done hold(String orderNo, String reasonCd, String memo, Requester who, long rowVersion) {
        if (!HOLD_REASONS.contains(reasonCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "보류 사유 코드가 잘못됐습니다: " + reasonCd);
        memo(reasonCd, memo);
        Requester rq = holdRequester(who);
        OrderShipmentOrder o = lock(orderNo, rowVersion);
        if (o.holdActive) throw new BusinessException(ErrorCode.ORDER_ALREADY_HELD, "이미 보류 중인 주문입니다. 사유를 바꾸려면 풀고 다시 거세요.");
        List<OrderShipmentItem> items = mapper.lockShipmentItems(o.orderId);
        if (items.stream().noneMatch(i -> BEFORE_SHIP.contains(i.orderItemStatusCd)))
            throw new BusinessException(ErrorCode.ORDER_NOT_HOLDABLE, "결제가 끝났고 출고 전 상품이 남은 주문만 보류할 수 있습니다. 지금 " + o.orderStatusCd);
        if (mapper.holdOrder(o.orderId, o.rowVer, reasonCd, new Audited() {}) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문이 다른 처리에서 바뀌었습니다.");
        records.hold(o.orderId, reasonCd, memo, rq.requesterTypeCd(), rq.requestChannelCd(), now());
        return new Done(o.orderId, warehouse.holdForOrder(o.orderId), List.of());
    }

    /**
     * 재판매 의심 자동 보류 (주문 8-3 A, 구현 IM-851 B): 결제 승인 트랜잭션이 주문 행을 이미 잠근 상태에서 부른다.
     * 처리 기록의 요청자는 SYSTEM, 접수 경로는 INTERNAL. 해제는 관리자가 보통 보류처럼 한다.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    void holdByResaleCheck(long orderId, String memo) { holdBySystem(orderId, "RESALE_SUSPECTED", memo); }

    /** 거짓 인증이나 강제 취소로 임직원 자격이 끝난 회원의 출고 전 주문 (C-335 조건부 A, NS-132 A). 이미 보류 중이면 그 보류를 둔다 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void holdForEmployeeReview(long orderId, String memo) { holdBySystem(orderId, "EMPLOYEE_ELIGIBILITY_REVIEW", memo); }

    private void holdBySystem(long orderId, String reasonCd, String memo) {
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        if (o.holdActive) return;
        if (mapper.holdOrder(o.orderId, o.rowVer, reasonCd, new Audited() {}) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문이 다른 처리에서 바뀌었습니다.");
        records.hold(o.orderId, reasonCd, memo, "SYSTEM", "INTERNAL", now());
        warehouse.holdForOrder(o.orderId);
    }

    /** 해제 (IM-400 A): 주문 해제 세 값과 출고 요청의 풀리지 않은 ORDER_HOLD 보류를 같은 해제 사유로 */
    @Transactional
    public Done release(String orderNo, String reasonCd, String memo, Requester who, long rowVersion, long adminId) {
        if (!RELEASE_REASONS.contains(reasonCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "해제 사유 코드가 잘못됐습니다: " + reasonCd);
        memo(reasonCd, memo);
        Requester rq = holdRequester(who);
        OrderShipmentOrder o = lock(orderNo, rowVersion);
        if (!o.holdActive) throw new BusinessException(ErrorCode.ORDER_NOT_HELD, "보류 중인 주문이 아닙니다.");
        String holdReasonCd = records.activeHoldReasonCd(o.orderId);
        if (mapper.releaseOrderHold(o.orderId, o.rowVer, reasonCd, adminId, new Audited() {}) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문이 다른 처리에서 바뀌었습니다.");
        mapper.lockShipmentItems(o.orderId);   // 주문 → 주문 상품 상세 순서로 잠근 뒤 미룬다
        mapper.extendConfirmDueByHold(o.orderId, new Audited() {});
        records.release(o.orderId, holdReasonCd, reasonCd, memo, rq.requesterTypeCd(), rq.requestChannelCd(), now());
        return new Done(o.orderId, warehouse.releaseOrderHold(o.orderId, reasonCd), List.of());
    }

    /**
     * 배송지 변경 (IM-404 A, IM-406 A): 끝나지 않은 출고 요청이 모두 창고 작업 지시 전일 때만. 배송지 칸 전부를 주문 생성과 같은 규칙으로 덮어쓴다.
     * 바꾸기 전 값은 처리 기록 행에 암호화해 남기고(IM-456 A), 작업 로그에는 바뀐 항목 이름만(IM-405 A). 나중에 만드는 출고가 새 값을 복사한다.
     */
    @Transactional
    public Done changeAddress(String orderNo, OrderCreateRequest.Address ad, String memo, Requester who, long rowVersion) {
        Requester rq = addressRequester(who);
        OrderShipmentOrder o = lock(orderNo, rowVersion);
        if (!BEFORE_SHIP.contains(o.orderStatusCd))
            throw new BusinessException(ErrorCode.ADDRESS_CHANGE_NOT_ALLOWED, "출고 전 결제 완료 주문만 배송지를 바꿀 수 있습니다. 지금 " + o.orderStatusCd);
        warehouse.requireBeforeWarehouseWork(o.orderId);
        areas.requireDeliverable(ad.postalCode(), ad.roadAddr(), ad.lotNumberAddr(), ad.legalDongCd());   // 구현 IM-993
        OrderDetailRow before = mapper.findDeliveryAddress(o.orderId);
        OrderDetailRow d = new OrderDetailRow();
        d.orderId = o.orderId;
        OrderAddresses.fill(d, ad, cipher, hasher);
        List<String> changed = changed(before, d);
        if (changed.isEmpty()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "바뀐 배송지 항목이 없습니다.");
        mapper.updateDeliveryAddress(d);
        if (mapper.touchOrder(o.orderId, o.rowVer, new Audited() {}) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문이 다른 처리에서 바뀌었습니다.");
        records.address(o.orderId, before, d, changed, memo, rq.requesterTypeCd(), rq.requestChannelCd(), rq.requesterVerificationMethodCd(), now());
        return new Done(o.orderId, 0, changed);
    }

    private OrderShipmentOrder lock(String orderNo, long rowVersion) {
        Long orderId = mapper.findOrderIdByNo(orderNo);
        if (orderId == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문을 찾을 수 없습니다.");
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        if (o.rowVer != rowVersion)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문이 다른 처리에서 바뀌었습니다. 화면을 다시 불러오세요.");
        return o;
    }

    /** 보류·해제: 요청자·접수 경로를 생략하면 ADMIN·INTERNAL, 본인 확인 방법은 받지 않음 (IM-455 A) */
    private static Requester holdRequester(Requester who) {
        String t = who == null || who.requesterTypeCd() == null ? "ADMIN" : who.requesterTypeCd();
        String c = who == null || who.requestChannelCd() == null ? "INTERNAL" : who.requestChannelCd();
        check(t, c);
        if (who != null && who.requesterVerificationMethodCd() != null)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "보류·해제에는 본인 확인 방법을 받지 않습니다.");
        return new Requester(t, c, null);
    }

    /** 배송지 변경: 요청자·접수 경로·본인 확인 방법 모두 필수 (IM-455 A) */
    private static Requester addressRequester(Requester who) {
        if (who == null || who.requesterTypeCd() == null || who.requestChannelCd() == null || who.requesterVerificationMethodCd() == null)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "배송지 변경은 요청자 유형·접수 경로·본인 확인 방법이 필요합니다.");
        check(who.requesterTypeCd(), who.requestChannelCd());
        if (!IDENTITY_METHODS.contains(who.requesterVerificationMethodCd()))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "본인 확인 방법은 ORDER_INFO_MATCH·NONE입니다: " + who.requesterVerificationMethodCd());
        return who;
    }

    private static void check(String requesterTypeCd, String channelCd) {
        if (!REQUESTERS.contains(requesterTypeCd))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "요청자 유형은 ORDERER·RECIPIENT·ADMIN입니다: " + requesterTypeCd);
        if (!CHANNELS.contains(channelCd))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "접수 경로는 PHONE·INQUIRY·CHAT·INTERNAL·EMAIL입니다: " + channelCd);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    /** 메모: 사유가 기타면 필수, 200자까지 (IM-403 A) */
    private static void memo(String reasonCd, String memo) {
        if ("OTHER".equals(reasonCd) && (memo == null || memo.isBlank()))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "사유가 기타이면 메모를 적어 주세요.");
        if (memo != null && memo.length() > 200) throw new BusinessException(ErrorCode.INVALID_REQUEST, "메모는 200자까지입니다.");
    }

    private List<String> changed(OrderDetailRow a, OrderDetailRow b) {
        List<String> out = new ArrayList<>();
        if (!Objects.equals(a.recipientNm, b.recipientNm)) out.add("RECIPIENT_NM");
        if (!Objects.equals(text(a.recipientMobilePhoneNumberEnc), text(b.recipientMobilePhoneNumberEnc))) out.add("RECIPIENT_MOBILE_PHONE_NUMBER_ENC");
        if (!Objects.equals(a.postalCodeVal, b.postalCodeVal)) out.add("POSTAL_CODE_VAL");
        if (!Objects.equals(a.roadAddr, b.roadAddr)) out.add("ROAD_ADDR");
        if (!Objects.equals(a.lotNumberAddr, b.lotNumberAddr)) out.add("LOT_NUMBER_ADDR");
        if (!Objects.equals(text(a.detailAddressEnc), text(b.detailAddressEnc))) out.add("DETAIL_ADDRESS_ENC");
        if (!Objects.equals(a.legalDongCd, b.legalDongCd)) out.add("LEGAL_DONG_CD");
        if (!Objects.equals(a.deliveryPlaceCd, b.deliveryPlaceCd)) out.add("DELIVERY_PLACE_CD");
        if (!Objects.equals(a.entranceAccessMethodCd, b.entranceAccessMethodCd)) out.add("ENTRANCE_ACCESS_METHOD_CD");
        if (!Objects.equals(text(a.entranceAccessEnc), text(b.entranceAccessEnc))) out.add("ENTRANCE_ACCESS_ENC");
        if (!Objects.equals(text(a.deliveryRequestEnc), text(b.deliveryRequestEnc))) out.add("DELIVERY_REQUEST_ENC");
        return out;
    }

    private String text(byte[] enc) {
        return enc == null ? null : cipher.decryptToString(enc);
    }

}
