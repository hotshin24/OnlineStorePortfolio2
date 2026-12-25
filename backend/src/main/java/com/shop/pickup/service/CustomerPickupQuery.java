package com.shop.pickup.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.CustomerLegacyCodes;
import com.shop.delivery.DeliveryProperties;
import com.shop.pickup.mapper.CustomerPickupMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 고객의 반품 화면: 택배 회수의 진행과 회수 주소. 이름은 가려 주고, 원문 주소는 본인에게만 따로 준다 */
@Service
public class CustomerPickupQuery {
    /** 배송 상세의 운송장과 같은 칸 이름을 쓴다. redeliveryDt는 회수에서는 다시 방문하는 날 */
    public record Parcel(String trackingNo, String carrierNm, String trackingUrl, String waybillStatusCd, LocalDateTime shippedAt, LocalDate expectedDeliveryDt, LocalDateTime deliveredAt,
                         List<String> orderItemNos, String receiptMethodCd, String failureReasonCd, LocalDate redeliveryDt, boolean hasHistory) {}

    /** autoCancelDt는 자동 철회(CL-216 A)를 만들 때까지 비어 있다 */
    public record View(String statusCd, boolean confirming, LocalDate preferredDt, LocalDate scheduledVisitDt, String senderNm, String address, String failureReasonCd,
                       boolean partlyArrived, boolean addressChangeable, LocalDate autoCancelDt, boolean takeOutOfBox, boolean lost, List<Parcel> parcels) {}

    public record Address(String recipientNm, String recipientPhone, String postalCode, String roadAddr, String lotNumberAddr, String detailAddress, String legalDongCd,
                          String deliveryPlaceCd, String deliveryRequest, Long rowVersion) {
        @Override public String toString() { return "Address[가림]"; }
    }

    private final CustomerPickupMapper mapper;
    private final DeliveryProperties props;
    private final FieldCipher cipher;

    public CustomerPickupQuery(CustomerPickupMapper mapper, DeliveryProperties props, FieldCipher cipher) {
        this.mapper = mapper;
        this.props = props;
        this.cipher = cipher;
    }

    /** 클레임 → 회수. 다시 만든 회수가 있으면 마지막 것 */
    @Transactional(readOnly = true)
    public Map<Long, View> ofOrder(long orderId) {
        List<CustomerPickupMapper.Row> rows = mapper.findByOrder(orderId);
        if (rows.isEmpty()) return Map.of();
        Map<Long, Map<String, Parcel>> parcels = new LinkedHashMap<>();
        for (CustomerPickupMapper.ParcelRow p : mapper.findParcels(orderId)) {
            Parcel x = parcels.computeIfAbsent(p.pickupRequestId, k -> new LinkedHashMap<>()).computeIfAbsent(p.trackingNo, k -> new Parcel(p.trackingNo, props.carrierNm(), url(p.trackingNo),
                    CustomerLegacyCodes.waybillStatus(p.statusCd), p.pickedUpAt, p.expectedDeliveryDt, p.deliveredAt, new ArrayList<>(), null, p.failureReasonCd, p.revisitDt, p.hasHistory));
            if (p.orderItemNo != null && !x.orderItemNos().contains(p.orderItemNo)) x.orderItemNos().add(p.orderItemNo);
        }
        Map<Long, View> out = new LinkedHashMap<>();
        for (CustomerPickupMapper.Row r : rows) {
            List<Parcel> ps = List.copyOf(parcels.getOrDefault(r.pickupRequestId, Map.of()).values());
            long arrived = ps.stream().filter(p -> p.waybillStatusCd().equals("DELIVERED")).count();
            // PickupRequestService.changeBlocked와 같은 조건을 잠그지 않고 읽는다
            boolean changeable = !r.confirming && !r.open && !Set.of("PICKUP_COMPLETED", "CANCELED", "ARRIVAL_CHECKING").contains(r.statusCd);
            out.put(r.claimId, new View(r.statusCd, r.confirming, r.preferredDt, r.scheduledVisitDt, PickupQueryService.maskName(r.senderNm), r.address, r.failureReasonCd,
                    arrived > 0 && arrived < ps.size(), changeable, null, r.takeOutOfBox, r.lost, ps));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Address address(long memberId, String orderNo, String claimNo) {
        CustomerPickupMapper.AddressRow a = find(memberId, orderNo, claimNo);
        return new Address(a.senderNm, cipher.decryptToString(a.senderMobilePhoneNumberEnc), a.postalCodeVal, a.roadAddr, a.lotNumberAddr, cipher.decryptToString(a.detailAddressEnc),
                a.legalDongCd, a.pickupPlaceCd, a.pickupRequestEnc == null ? null : cipher.decryptToString(a.pickupRequestEnc), a.rowVer);
    }

    /** 주소를 바꿀 회수 요청. 남의 주문이면 없는 것으로 답한다 */
    @Transactional(readOnly = true)
    public long requestId(long memberId, String orderNo, String claimNo) { return find(memberId, orderNo, claimNo).pickupRequestId; }

    private CustomerPickupMapper.AddressRow find(long memberId, String orderNo, String claimNo) {
        CustomerPickupMapper.AddressRow a = mapper.findAddress(memberId, orderNo, claimNo);
        if (a == null) throw PickupLocks.notFound();
        return a;
    }

    private String url(String trackingNo) {
        String t = props.carrierTrackingUrl();
        return t == null || t.isBlank() ? null : t.replace("{trackingNo}", URLEncoder.encode(trackingNo, StandardCharsets.UTF_8));
    }
}
