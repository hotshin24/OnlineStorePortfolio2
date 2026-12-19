package com.shop.order.service;

import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.Audited;
import com.shop.order.mapper.OrderPiiArchiveMapper;
import com.shop.system.service.PiiArchive;
import com.shop.system.service.PiiArchive.Retention;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 탈퇴 회원 주문·결제 개인정보를 SYS_PII_ARCHIVE로 옮긴다 (주문 10-11 A, 회원 28-8·28-10, 시스템 SY-80 A, 구현 IM-859 A~IM-865 A).
 * 부르는 곳은 탈퇴 확정 배치(MBR_WITHDRAWAL_BATCH)의 뒤 단계다: 암호화 키가 앱에만 있어 DB 프로시저 ORD_PII_PURGE가 할 수 없다(배치 BT-67 A 변경).
 * 주문 1건 = 트랜잭션 1개. 주문 행을 먼저 잠그고 조건을 다시 본다(반품 확인도 주문 행을 먼저 잠근다).
 */
@Service
public class OrderPiiArchiveService {

    public static final String ORDER_TABLE = "ORD_ORDER_DETAIL";
    /** 주문에서 일찍 지우는 값이라 처리 기록의 변경 전 배송지에서도 보관하지 않는다 (주문 5-8 B, OC-202 C, IM-861 A) */
    private static final List<String> NOT_KEPT = List.of("공동현관출입", "배송요청");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 회원 행·상세 행 보관에 쓰는 기한: 결제된 주문 중 가장 늦은 파기 예정일 (IM-862 A) */
    public record MemberRetention(LocalDate baseDt, LocalDate endDt) {}

    private final OrderPiiArchiveMapper mapper;
    private final PiiArchive archive;
    private final FieldCipher cipher;

    public OrderPiiArchiveService(OrderPiiArchiveMapper mapper, PiiArchive archive, FieldCipher cipher) {
        this.mapper = mapper;
        this.archive = archive;
        this.cipher = cipher;
    }

    public List<Long> targets(long after, int limit, LocalDate today) {
        return mapper.findTargets(after, limit, today, WithdrawalReturnService.WITHDRAWAL_DAYS);
    }

    /** 결제된 주문이 없으면 null (보관할 거래 기록이 없음). 탈퇴 확정은 모든 거래가 끝난 뒤라 기한이 늘 있지만, 비어 있으면 오늘부터 5년 */
    public MemberRetention memberRetention(long memberId, LocalDate today) {
        Map<String, Object> r = mapper.findMemberRetention(memberId);
        if (((Number) r.get("ORDER_CNT")).intValue() == 0) return null;
        LocalDate base = r.get("BASE_DT") == null ? today : date(r.get("BASE_DT"));
        LocalDate end = r.get("END_DT") == null ? today.plusYears(OrderRecords.TRANSACTION_RETENTION_YEARS) : date(r.get("END_DT"));
        return new MemberRetention(base, end);
    }

    /** 옮겼으면 true, 그사이 대상이 아니게 됐으면 false */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean archive(long orderId, LocalDateTime now) {
        if (mapper.lockOrder(orderId) == null) return false;
        Map<String, Object> o = mapper.findTarget(orderId, now.toLocalDate(), WithdrawalReturnService.WITHDRAWAL_DAYS);
        if (o == null) return false;
        Long memberId = ((Number) o.get("MEMBER_ID")).longValue();
        LocalDate base = date(o.get("PII_RETENTION_BASE_DT")), end = date(o.get("PII_RETENTION_END_DT"));
        Retention order = new Retention("WITHDRAWN_ORDER", (String) o.get("PII_RETENTION_REASON_CD"), base, end);

        Map<String, String> v = new LinkedHashMap<>();
        v.put("RECIPIENT_NM", (String) o.get("RECIPIENT_NM"));
        v.put("RECIPIENT_MOBILE_PHONE_NUMBER", plain(o.get("RECIPIENT_MOBILE_PHONE_NUMBER_ENC")));
        v.put("DETAIL_ADDRESS", plain(o.get("DETAIL_ADDRESS_ENC")));
        if (!archive.store(memberId, ORDER_TABLE, orderId, v, order, now))
            throw new IllegalStateException("분리 보관할 수령인 정보가 없습니다: 주문 " + orderId);   // 끝난 주문에는 늘 있어야 한다 (RECIPIENT_REQUIRED)

        for (Map<String, Object> r : mapper.findRecords(orderId)) {
            Map<String, Object> before = JSON.readValue(plain(r.get("BEFORE_PERSONAL_VALUE_ENC")), new TypeReference<LinkedHashMap<String, Object>>() {});
            NOT_KEPT.forEach(before::remove);
            archive.store(memberId, "ORD_ORDER_RECORD", id(r, "ORDER_RECORD_ID"), Map.of("BEFORE_PERSONAL_VALUE", JSON.writeValueAsString(before)), order, now);
        }
        for (Map<String, Object> p : mapper.findPaymentMethods(orderId)) {
            Map<String, String> pv = new LinkedHashMap<>();
            pv.put("MOBILE_PHONE_NUMBER", plain(p.get("MOBILE_PHONE_NUMBER_ENC")));
            pv.put("DEPOSITOR_NM", (String) p.get("DEPOSITOR_NM"));
            archive.store(memberId, "PAY_PAYMENT_METHOD_DETAIL", id(p, "PAYMENT_ID"), pv, payment(p, base, end), now);
        }
        for (Map<String, Object> c : mapper.findRefundAccounts(orderId)) {
            Map<String, String> cv = new LinkedHashMap<>();
            cv.put("REFUND_ACCOUNT_NUMBER", plain(c.get("REFUND_ACCOUNT_NUMBER_ENC")));
            cv.put("REFUND_ACCOUNT_HOLDER_NM", (String) c.get("REFUND_ACCOUNT_HOLDER_NM"));
            archive.store(memberId, "PAY_PAYMENT_CANCEL_DETAIL", id(c, "PAYMENT_CANCEL_ID"), cv, payment(c, base, end), now);
        }
        mapper.clearOrder(orderId, new Audited() {});
        mapper.clearRecords(orderId, new Audited() {});
        mapper.clearPaymentMethods(orderId, new Audited() {});
        mapper.clearRefundAccounts(orderId, new Audited() {});
        mapper.clearShipments(orderId, new Audited() {});
        return true;
    }

    /** 결제 보유 사유는 결제·취소 행의 값, 날짜는 주문과 같은 날 (주문 10-1 A, 배치 BT-67 A) */
    private static Retention payment(Map<String, Object> row, LocalDate base, LocalDate end) {
        return new Retention("WITHDRAWN_PAYMENT", (String) row.get("PII_RETENTION_REASON_CD"), base, end);
    }

    private String plain(Object enc) {
        return cipher.decryptToString((byte[]) enc);
    }

    private static long id(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    private static LocalDate date(Object v) {
        return v == null ? null : v instanceof Date d ? d.toLocalDate() : (LocalDate) v;
    }
}
