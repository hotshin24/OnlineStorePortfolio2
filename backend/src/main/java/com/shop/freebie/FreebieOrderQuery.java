package com.shop.freebie;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

/** 사은품 예약 상태는 보존하고 출고 준비·후속 대기는 배송 요청에서 읽는다. */
@Service
@Transactional(readOnly = true)
public class FreebieOrderQuery {
    public record Waybill(String trackingNo, String statusCd, LocalDateTime shippedAt) {}
    public record View(String name, int qty, String statusCd, List<Waybill> waybills, long unitValueAmt) {}
    private final FreebieOrderMapper mapper;

    public FreebieOrderQuery(FreebieOrderMapper mapper) { this.mapper = mapper; }

    public View ofOrder(long orderId) { return view(mapper.findOrder(orderId), null); }
    public View ofRequest(long requestId) { return view(mapper.findForRequest(requestId), requestId); }

    private View view(FreebieOrderMapper.Row row, Long requestId) {
        if (row == null) return null;
        String status = switch (row.reservationStatusCd) {
            case "SHIPPED" -> "SHIPPED";
            case "RELEASED" -> "RELEASED";
            case "RESERVED" -> row.followUpPending ? "FOLLOW_UP_WAITING" : row.preparing ? "PREPARING" : "RESERVED";
            default -> throw new IllegalStateException("알 수 없는 사은품 예약 상태");
        };
        return new View(row.name, row.qty, status, List.copyOf(mapper.findWaybills(row.orderId, requestId)), row.unitValueAmt);
    }
}
