package com.shop.delivery.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.domain.ShipmentWaybillRow;
import com.shop.delivery.mapper.DeliveryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 출고·운송장 예외 "처리 완료" (배송 DC-25 A, DC-120 A, 구현 IM-894 A). 완료 일시만 채우고 사유와 표시 일시는 남긴다. 누가 무엇을 했는지는 관리자 작업 로그에 남긴다.
 * 같은 사유가 다시 생기면 자동 흐름이 예외를 다시 연다.
 * 택배사 송장 취소가 끝나지 않은 예외(COURIER_INTERFACE_FAILED)는 닫을 수 없다: 이 표시가 출발 확정과 취소 철회를 막고 있고, 송장 취소를 다시 해 성공하면 저절로 풀린다.
 */
@Service
public class DeliveryManualCheckService {

    private final DeliveryMapper mapper;
    private final Clock clock;

    public DeliveryManualCheckService(DeliveryMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public LocalDateTime resolveShipment(long shipmentId, String seenReasonCd) {
        ShipmentRow s = mapper.lockShipment(shipmentId);
        if (s == null) throw new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "출고가 없습니다. " + shipmentId);
        check(s.shipmentManualCheckReasonCd, s.manualCheckFlaggedAt, s.manualCheckResolvedAt, seenReasonCd);
        s.expectStatusCd = s.shipmentStatusCd;
        s.expectRowVer = s.rowVer;
        s.manualCheckResolvedAt = now(s.manualCheckFlaggedAt);
        mapper.updateShipment(s);
        return s.manualCheckResolvedAt;
    }

    @Transactional
    public LocalDateTime resolveWaybill(long waybillId, String seenReasonCd) {
        ShipmentWaybillRow w = mapper.lockWaybill(waybillId);
        if (w == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        check(w.shipmentWaybillManualCheckReasonCd, w.manualCheckFlaggedAt, w.manualCheckResolvedAt, seenReasonCd);
        if ("COURIER_INTERFACE_FAILED".equals(w.shipmentWaybillManualCheckReasonCd))
            throw new BusinessException(ErrorCode.MANUAL_CHECK_NOT_OPEN, "택배사 송장 취소가 끝나지 않은 예외는 닫을 수 없습니다. 취소 확정이나 송장 재발번을 다시 하면 풀립니다.");
        w.expectStatusCd = w.shipmentWaybillStatusCd;
        w.expectRowVer = w.rowVer;
        w.manualCheckResolvedAt = now(w.manualCheckFlaggedAt);
        mapper.updateWaybillDelivery(w);
        return w.manualCheckResolvedAt;
    }

    private static void check(String reasonCd, LocalDateTime flagged, LocalDateTime resolved, String seen) {
        if (flagged == null || resolved != null) throw new BusinessException(ErrorCode.MANUAL_CHECK_NOT_OPEN, "처리할 예외가 없거나 이미 처리했습니다.");
        if (!reasonCd.equals(seen)) throw new BusinessException(ErrorCode.MANUAL_CHECK_NOT_OPEN, "예외 사유가 화면과 다릅니다. 지금 " + reasonCd);
    }

    /** 표시 일시보다 앞서지 않게 (CK 예외 수동 처리) */
    private LocalDateTime now(LocalDateTime flagged) {
        LocalDateTime n = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        return n.isBefore(flagged) ? flagged : n;
    }
}
