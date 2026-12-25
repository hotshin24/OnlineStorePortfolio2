package com.shop.order.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.Audited;
import com.shop.order.domain.OrderDetailRow;
import com.shop.order.domain.OrderRecordRow;
import com.shop.order.mapper.OrderRecordMapper;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 주문 처리 기록과 개인정보 보유 칸 쓰기. 호출자가 주문 행을 잠근 트랜잭션 안에서 부른다.
 * <ul>
 *   <li>처리 기록 (주문 OC-376 A~OC-378 A, 구현 IM-455 A·IM-456 A): 1차는 배송지 변경·보류·해제 변경 행만. 고객 안내 일시는 비워 둔다.</li>
 *   <li>보유 칸 (구현 IM-457 A): 주문이 끝 상태가 되면 기산일 = 그날, 예정일 = 기산일 + 5년(거래 기록), 결제 만료면 만료일과 + 30일.
 *       같은 트랜잭션에서 주문의 공동현관 출입·배송 요청을 지우고, 묶인 주문이 모두 끝난 출고의 배송 요청도 지운다 (주문 5-8 B, 배송 DC-27 B).
 *       결제·결제 취소는 같은 값, 출고는 묶인 주문이 모두 정해졌을 때 가장 늦은 값 (주문 10-1 A·10-2 A, 배송 DC-27 B).</li>
 * </ul>
 */
@Component
public class OrderRecords {

    /** 거래 기록 보존 5년 (전자상거래법 시행령 6조 1항, 주문 10-1 A) */
    public static final int TRANSACTION_RETENTION_YEARS = 5;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OrderRecordMapper mapper;
    private final FieldCipher cipher;
    private final com.shop.order.OrderPolicy policy;
    private final com.shop.pickup.service.PickupRetention pickups;

    public OrderRecords(OrderRecordMapper mapper, FieldCipher cipher, com.shop.order.OrderPolicy policy, com.shop.pickup.service.PickupRetention pickups) {
        this.mapper = mapper;
        this.cipher = cipher;
        this.policy = policy;
        this.pickups = pickups;
    }

    /** 보류 행. 사유가 결제 확인이면 원인 결제 = 그 주문의 승인 결제 (OC-212 A) */
    public long hold(long orderId, String reasonCd, String memo, String requesterTypeCd, String channelCd, LocalDateTime now) {
        OrderRecordRow r = base(orderId, "HOLD", requesterTypeCd, channelCd, reasonCd, memo, now);
        r.afterValueJson = json(Map.of("HOLD_REASON_CD", reasonCd));
        if ("PAYMENT_REVIEW".equals(reasonCd)) r.paymentId = mapper.findApprovedPaymentId(orderId);
        mapper.insertRecord(r);
        return r.orderRecordId;
    }

    /** 관리자 해제 행: 대상 = 마지막 보류 행, 사유 ADMIN_ACTION */
    public long release(long orderId, String holdReasonCd, String releaseReasonCd, String memo, String requesterTypeCd, String channelCd,
                        LocalDateTime now) {
        return releaseRow(orderId, holdReasonCd, releaseReasonCd, "ADMIN_ACTION", memo, requesterTypeCd, channelCd, now);
    }

    /** 끝 상태 자동 해제 행 (주문 OC-79 A, 구현 IM-402 A·IM-456 A): 사유 ORDER_CLOSED, 요청자 SYSTEM, 경로 INTERNAL */
    void autoRelease(long orderId, String holdReasonCd, LocalDateTime now) {
        releaseRow(orderId, holdReasonCd, "ORDER_CLOSED", "ORDER_CLOSED", null, "SYSTEM", "INTERNAL", now);
    }

    private long releaseRow(long orderId, String holdReasonCd, String releaseReasonCd, String changeReasonCd, String memo,
                            String requesterTypeCd, String channelCd, LocalDateTime now) {
        OrderRecordRow r = base(orderId, "HOLD_RELEASE", requesterTypeCd, channelCd, changeReasonCd, memo, now);
        r.targetOrderRecordId = mapper.findOpenHoldRecordId(orderId);
        if (r.targetOrderRecordId == null) return 0;   // 처리 기록 전에 건 보류(1차 처리 기록 이전 데이터)는 짝이 없어 남기지 않는다
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("HOLD_REASON_CD", holdReasonCd);
        r.beforeValueJson = json(before);
        r.afterValueJson = json(Map.of("HOLD_RELEASE_REASON_CD", releaseReasonCd));
        mapper.insertRecord(r);
        return r.orderRecordId;
    }

    /**
     * 배송지 변경 행 (OC-16 A, OC-252 A, OC-307 A): 바꾸기 전 수령인·연락처·주소·수령 장소를 JSON으로 암호화해 한 칸에.
     * 공동현관 출입 방법과 배송 요청은 주문에서 일찍 지우는 값이라 넣지 않는다 (OC-202 C, 5-8 B).
     * 변경 이력 ID = 자기 행 번호, 대체한 기록 = 같은 주문의 이전 배송지 변경 행. 1차 도서산간은 늘 NONE이라 결제 조정 0.
     */
    public long address(long orderId, OrderDetailRow before, OrderDetailRow after, List<String> changedItems, String memo,
                        String requesterTypeCd, String channelCd, String requesterVerificationMethodCd, LocalDateTime now) {
        // 고객(주문자·수령인)이 요청하면 CUSTOMER_REQUEST, 관리자 판단이면 ADMIN_ACTION (테스트 데이터 주문 1 행과 같음)
        OrderRecordRow r = base(orderId, "DELIVERY_ADDRESS", requesterTypeCd, channelCd, "ADMIN".equals(requesterTypeCd) ? "ADMIN_ACTION" : "CUSTOMER_REQUEST",
                memo, now);
        r.requesterVerificationMethodCd = requesterVerificationMethodCd;
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("수령인", before.recipientNm);
        old.put("휴대폰", text(before.recipientMobilePhoneNumberEnc));
        old.put("우편번호", before.postalCodeVal);
        old.put("도로명주소", before.roadAddr);
        old.put("지번주소", before.lotNumberAddr);
        old.put("상세주소", text(before.detailAddressEnc));
        old.put("수령장소", before.deliveryPlaceCd);
        r.beforePersonalValueEnc = cipher.encrypt(json(old));
        r.afterValueJson = json(Map.of("changedItems", changedItems));
        r.paymentAdjustmentAmt = 0L;
        r.beforeRemoteAreaCd = before.remoteAreaCd == null ? "NONE" : before.remoteAreaCd;
        r.afterRemoteAreaCd = after.remoteAreaCd == null ? "NONE" : after.remoteAreaCd;
        r.supersededOrderRecordId = mapper.findLastAddressRecordId(orderId);
        mapper.insertRecord(r);
        mapper.setSelfChangeHistId(r.orderRecordId);
        return r.orderRecordId;
    }

    /** 첫 출고 일시만 고친 정정 행 (주문 OC-383 A, OC-277 B): 요청자 관리자·경로 내부, 전·후 JSON은 고친 SHIPPED_AT만 */
    void shippedAtCorrection(long orderId, long orderItemId, LocalDateTime before, LocalDateTime after, String reason, LocalDateTime now) {
        OrderRecordRow r = base(orderId, "FULFILLMENT_TIME_CORRECTION", "ADMIN", "INTERNAL", "ADMIN_ACTION", reason, now);
        r.orderItemId = orderItemId;
        r.beforeValueJson = json(Map.of("FIRST_SHIPPED_AT", before.toString()));
        r.afterValueJson = json(Map.of("FIRST_SHIPPED_AT", after.toString()));
        mapper.insertRecord(r);
    }

    /** 끝 상태가 된 주문의 보유 칸 (IM-457 A). 미성년 주문은 취소권 기간(성년이 된 날 + 3년, 길어도 주문일 + 10년)이 더 길면 그날까지 (10-2 A, 민법 146조) */
    void retainClosed(long orderId, LocalDateTime now) {
        LocalDate base = now.toLocalDate();
        LocalDate end = base.plusYears(TRANSACTION_RETENTION_YEARS);
        LocalDate minorEnd = mapper.findMinorRetentionEnd(orderId);
        retain(orderId, null, base, minorEnd != null && minorEnd.isAfter(end) ? minorEnd : end);
    }

    /** 결제 만료 주문의 보유 칸: 사유 EXPIRED_ORDER, 만료일 + 정책값 EXPIRED_ORDER_RETENTION(30일) (주문 3-5 A, 공통코드 CM-42 A, 구현 IM-568 A) */
    void retainExpired(long orderId, LocalDateTime expiredAt) {
        LocalDate base = expiredAt.toLocalDate();
        retain(orderId, "EXPIRED_ORDER", base, base.plusDays(policy.expiredOrderRetentionDays()));
    }

    private void retain(long orderId, String reasonCd, LocalDate base, LocalDate end) {
        Audited row = new Audited() {};
        mapper.setOrderRetention(orderId, reasonCd, base, end, row);
        mapper.setRecordRetention(orderId, reasonCd, base, end, new Audited() {});
        mapper.setPaymentRetention(orderId, base, end, new Audited() {});
        mapper.setArchiveRetention(orderId, base, end, new Audited() {});   // 탈퇴 뒤 늦게 확인한 반품 등 (구현 IM-863 A)
        for (Map<String, Object> s : mapper.findShipmentRetention(orderId)) {
            if (((Number) s.get("OPEN_CNT")).intValue() > 0) continue;   // 묶인 주문이 아직 끝나지 않음
            mapper.setShipmentRetention(((Number) s.get("SHIPMENT_ID")).longValue(), date(s.get("BASE_DT")), date(s.get("END_DT")), new Audited() {});
        }
        pickups.apply(orderId, reasonCd, base, end);   // 이 주문의 회수 요청과 접수도 같은 날로 (2차 배송)
    }

    /** 보류 중이면 보류 사유, 아니면 null */
    String activeHoldReasonCd(long orderId) {
        return mapper.findActiveHoldReasonCd(orderId);
    }

    private static OrderRecordRow base(long orderId, String typeCd, String requesterTypeCd, String channelCd, String reasonCd, String memo,
                                       LocalDateTime now) {
        OrderRecordRow r = new OrderRecordRow();
        r.orderId = orderId;
        r.orderChangeTypeCd = typeCd;
        r.recordedAt = now;
        r.requesterTypeCd = requesterTypeCd;
        r.requestChannelCd = channelCd;
        r.changeReasonCd = reasonCd;
        r.changeReasonCn = memo == null || memo.isBlank() ? null : memo.strip();
        return r;
    }

    private String text(byte[] enc) {
        return enc == null ? null : cipher.decryptToString(enc);
    }

    private static LocalDate date(Object v) {
        return v instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) v;
    }

    private static String json(Object v) {
        return JSON.writeValueAsString(v);
    }
}
