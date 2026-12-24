package com.shop.delivery.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryPolicy;
import com.shop.delivery.domain.*;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.DirectLine;
import com.shop.member.service.Normalize;
import com.shop.product.service.ProductOrderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 비주문 출고(협찬, 임직원 샘플, 기타) 요청의 등록과 취소 (배송 DC-40 B, DC-42 A, DC-45 A, DC-234 A, DC-235 B, 구현 IM-835 A, IM-866~IM-869).
 * <ul>
 *   <li>등록: 주문 없이 SKU와 수량만 지정하고, 출고 센터 재고를 바로 할당한다. 안전 재고는 쓰지 않는다 (IM-867 A).</li>
 *   <li>이후 작업 지시 → 출고 생성 → 송장 → 포장 확인 → 출발 → 배송 완료는 {@link WarehouseWorkService}와 같은 흐름이다. 주문과 합치지 않는다 (IM-869 A).</li>
 *   <li>취소: 작업 지시 전(출고 대기)일 때만. 확보를 풀고 받는 사람 정보를 비운다. 작업 지시 뒤면 창고 작업을 먼저 취소한다 (DC-184 A).</li>
 * </ul>
 * 보상품 유형은 클레임 번호가 필요해 2차다 (CK_DLV_SHIPMENT_REQUEST_CLAIM_ID).
 */
@Service
public class NonOrderShipmentService {

    private static final Set<String> TYPES = Set.of("SPONSORSHIP", "EMPLOYEE_SAMPLE", "OTHER");
    private static final Set<String> PLACES = Set.of("DOOR", "SECURITY_OFFICE", "PARCEL_LOCKER", "IN_PERSON", "OTHER");

    public record Line(long skuId, int qty) {}

    /** @param memberNo 받는 사람이 회원이면 회원번호 (DC-42 A). targetDt를 비우면 등록일 + 3영업일 (DC-235 B) */
    public record Input(String typeCd, String reasonDesc, String memberNo, LocalDate targetDt, NonOrderRecipient recipient, List<Line> lines) {}

    /** created = false면 같은 요청 키로 이미 만든 요청 */
    public record Created(long shipmentRequestId, String shipmentRequestStatusCd, LocalDate internalShipTargetDt, boolean created) {}

    private final DeliveryMapper mapper;
    private final DeliveryHistory history;
    private final StockCommitmentService commitments;
    private final ProductOrderService products;
    private final DeliveryPolicy policy;
    private final BusinessCalendar calendar;
    private final FieldCipher cipher;
    private final Clock clock;
    private final DeliveryAreas areas;

    public NonOrderShipmentService(DeliveryMapper mapper, DeliveryHistory history, StockCommitmentService commitments, ProductOrderService products,
                                   DeliveryPolicy policy, BusinessCalendar calendar, FieldCipher cipher, Clock clock, DeliveryAreas areas) {
        this.areas = areas;
        this.mapper = mapper;
        this.history = history;
        this.commitments = commitments;
        this.products = products;
        this.policy = policy;
        this.calendar = calendar;
        this.cipher = cipher;
        this.clock = clock;
    }

    /** @param requestKey 화면이 만든 요청 키 (UUID). 저장 단추를 두 번 눌러도 요청은 한 건이다 (DC-31 A) */
    @Transactional
    public Created create(UUID requestKey, Input in) {
        requireAdmin();
        String key = "NON_ORDER:" + requestKey;
        ShipmentRequestRow same = mapper.findRequestByKey(key);
        if (same != null) return new Created(same.shipmentRequestId, same.shipmentRequestStatusCd, same.internalShipTargetDt, false);

        LocalDateTime now = now();
        if ("COMPENSATION".equals(in.typeCd())) throw invalid("보상품 출고는 클레임 기능과 함께 열립니다. 지금은 협찬, 임직원 샘플, 기타만 만들 수 있습니다.");
        if (!TYPES.contains(in.typeCd())) throw invalid("비주문 출고 유형 코드가 잘못됐습니다: " + in.typeCd());
        String desc = WarehouseUndoService.reason(in.reasonDesc());
        if (in.lines() == null || in.lines().isEmpty()) throw invalid("보낼 상품이 없습니다.");
        if (in.lines().stream().anyMatch(l -> l.qty() < 1)) throw invalid("수량은 1 이상입니다.");
        List<Long> skuIds = in.lines().stream().map(Line::skuId).distinct().toList();
        if (skuIds.size() != in.lines().size()) throw invalid("같은 상품이 두 번 있습니다.");
        Set<Long> known = products.unitPrices(skuIds).keySet();
        for (Long id : skuIds) if (!known.contains(id)) throw invalid("없는 상품입니다. SKU " + id);
        if (in.targetDt() != null && in.targetDt().isBefore(now.toLocalDate())) throw invalid("목표 출고일은 오늘부터 고를 수 있습니다.");
        Long memberId = null;
        if (in.memberNo() != null && !in.memberNo().isBlank()) {
            memberId = mapper.findActiveMemberId(in.memberNo().strip());
            if (memberId == null) throw invalid("정상 회원을 찾을 수 없습니다. 회원번호를 확인하세요.");
        }
        WarehouseRow wh = mapper.findFulfillmentWarehouse();
        if (wh == null) throw new IllegalStateException("사용 중인 출고 센터가 없습니다.");

        ShipmentRequestRow r = new ShipmentRequestRow();
        r.shipmentRequestReasonCd = "NON_ORDER";
        r.shipmentRequestKeyVal = key;
        r.nonOrderTypeCd = in.typeCd();
        r.nonOrderReasonCn = desc;
        r.memberId = memberId;
        NonOrderRecipient to = clean(in.recipient());
        areas.requireDeliverable(to.postalCode(), to.roadAddr(), to.lotNumberAddr(), null);   // 구현 IM-993
        r.nonOrderRecipientJsonEnc = to.encrypt(cipher);
        r.shipmentRequestStatusCd = "READY";
        r.requestedAt = now;
        r.statusChangedAt = now;
        r.internalShipTargetDt = in.targetDt() != null ? in.targetDt()
                : calendar.plus(now.toLocalDate(), policy.nonOrderTargetDays(), BusinessCalendar.Kind.SHIPPING);
        r.deliveryServiceTypeCd = "STANDARD";
        r.warehouseId = wh.warehouseId;
        mapper.insertRequest(r);

        List<ShipmentRequestItemRow> rows = new ArrayList<>();
        List<DirectLine> stock = new ArrayList<>();
        for (Line l : in.lines()) {
            ShipmentRequestItemRow i = new ShipmentRequestItemRow();
            i.shipmentRequestId = r.shipmentRequestId;
            i.shipmentRequestReasonCd = "NON_ORDER";
            i.skuId = l.skuId();
            i.bundleDeliveryYn = "Y";   // 비주문 줄은 늘 Y (DC-176 A)
            i.requestQty = l.qty();
            mapper.insertRequestItem(i);
            rows.add(i);
            stock.add(new DirectLine(i.shipmentRequestItemId, l.skuId(), l.qty()));
        }
        commitments.allocateNonOrder(stock);   // 모자라면 요청 전체가 되돌아간다
        history.request(r, null, "REQUEST_CREATED", null, rows, now);
        return new Created(r.shipmentRequestId, r.shipmentRequestStatusCd, r.internalShipTargetDt, true);
    }

    @Transactional
    public void cancel(long shipmentRequestId, String reason) {
        requireAdmin();
        String desc = WarehouseUndoService.reason(reason);
        LocalDateTime now = now();
        List<ShipmentRequestRow> locked = mapper.lockRequests(List.of(shipmentRequestId));
        if (locked.isEmpty()) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + shipmentRequestId);
        ShipmentRequestRow r = locked.getFirst();
        if (!r.nonOrder()) throw conflict("비주문 출고 요청만 여기서 취소합니다.");
        if (!"READY".equals(r.shipmentRequestStatusCd))
            throw conflict("작업 지시 전인 요청만 취소할 수 있습니다. 창고 작업을 먼저 취소하세요. 지금 " + r.shipmentRequestStatusCd);
        Map<Long, String> keys = new TreeMap<>();
        for (ShipmentRequestItemRow i : mapper.findRequestItems(List.of(shipmentRequestId))) {
            int q = i.packableQty();
            if (q < 1) continue;
            if (mapper.cancelRequestItem(new ItemShortageChange(i.shipmentRequestItemId, q, "OTHER", now, i.rowVer)) == 0)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청 상품 " + i.shipmentRequestItemId + "이 다른 처리에서 바뀌었습니다.");
            keys.put(i.shipmentRequestItemId, "DLV_REQ:" + i.shipmentRequestItemId + ":" + (i.canceledQty + q));   // 재고 IC-538 A
        }
        commitments.releaseByRequestItems(keys);
        String before = r.shipmentRequestStatusCd;
        r.expectStatusCd = before;
        r.expectRowVer = r.rowVer;
        r.shipmentRequestStatusCd = "CANCELED";
        r.statusChangedAt = now;
        r.canceledAt = now;
        r.shipmentRequestCancelReasonCd = "OTHER";
        if (mapper.updateRequest(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "출고 요청이 다른 처리에서 바뀌었습니다.");
        r.rowVer++;
        history.request(r, before, "OTHER", desc, null, mapper.findRequestItems(List.of(shipmentRequestId)), now);
    }

    /** 상품 고르기: 품번이나 SKU 번호로 찾고, 지금 보낼 수 있는 수량(안전 재고를 뺀 출고 센터 수량)을 함께 준다 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> skus(String no) {
        String t = no == null ? "" : no.strip();
        return t.isEmpty() ? List.of() : mapper.findNonOrderSkus(t);
    }

    /** 앞뒤 공백을 떼고 길이를 본다. 상세 주소·배송 요청의 바이트 상한은 출고 행 암호문 칸과 같다 */
    private static NonOrderRecipient clean(NonOrderRecipient p) {
        if (p == null) throw invalid("받는 사람을 넣어야 합니다.");
        String phone = Normalize.phone(p.mobilePhone());
        if (phone == null || phone.length() < 9 || phone.length() > 11) throw invalid("받는 사람 전화번호를 확인하세요.");
        if (p.postalCode() == null || !p.postalCode().matches("[0-9]{5}")) throw invalid("우편번호는 숫자 5자리입니다.");
        String place = blankToNull(p.deliveryPlaceCd());
        if (place != null && !PLACES.contains(place)) throw invalid("수령 장소 코드가 잘못됐습니다: " + place);
        return new NonOrderRecipient(text("받는 사람 이름", Normalize.name(p.recipientNm()), 50), phone, p.postalCode(), text("도로명 주소", p.roadAddr(), 100),
                bytes("지번 주소", blankToNull(p.lotNumberAddr()), 300), bytes("상세 주소", text("상세 주소", p.detailAddress(), 200), 200), place,
                bytes("배송 요청", blankToNull(p.deliveryRequest()), 300));
    }

    private static String text(String what, String v, int max) {
        String t = blankToNull(v);
        if (t == null) throw invalid(what + "을(를) 넣어야 합니다.");
        if (t.length() > max) throw invalid(what + "은(는) " + max + "자 이하입니다.");
        return t;
    }

    private static String bytes(String what, String v, int max) {
        if (v != null && v.getBytes(StandardCharsets.UTF_8).length > max) throw invalid(what + "이(가) 너무 깁니다.");
        return v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "비주문 출고는 관리자만 다룹니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.INVALID_REQUEST, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, m);
    }
}
