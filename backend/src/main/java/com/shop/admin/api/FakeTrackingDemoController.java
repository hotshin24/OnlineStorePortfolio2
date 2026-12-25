package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.common.env.NotInProduction;
import com.shop.delivery.tracking.FakeShipmentTrackingClient;
import com.shop.delivery.tracking.ShipmentTrackingClient;
import com.shop.pickup.courier.FakeReturnCourierClient;
import com.shop.pickup.courier.ReturnCourierClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 화면 시험용: 가짜 택배사에 추적 기록을 넣는다. 가짜 택배사를 쓸 때만 생기고 운영에서는 뜨지 않는다.
 * 우리 DB는 바꾸지 않는다. 넣은 기록은 보통의 추적 읽기가 읽어 가야 반영된다. 출고와 회수의 송장번호가 겹치지 않으므로 두 쪽에 모두 넣는다.
 */
@RestController
@NotInProduction
@ConditionalOnProperty(name = "shop.delivery.courier.client", havingValue = "fake")
public class FakeTrackingDemoController {

    private final FakeShipmentTrackingClient shipments;
    private final FakeReturnCourierClient pickups;

    public FakeTrackingDemoController(FakeShipmentTrackingClient shipments, FakeReturnCourierClient pickups) {
        this.shipments = shipments;
        this.pickups = pickups;
    }

    /** code는 택배사가 보내는 코드. failureCode는 회수 실패(PICKUP_FAIL)일 때의 까닭 */
    public record TrackingEvent(@NotBlank @Pattern(regexp = "[0-9]{8,20}") String trackingNo, @NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 50) String name,
                                @NotNull LocalDateTime occurredAt, @Size(max = 50) String location, @Size(max = 30) String failureCode) {}

    @PostMapping("/api/admin/demo/tracking-events")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@Valid @RequestBody TrackingEvent e) {
        String id = "DEMO-" + e.code() + "-" + e.occurredAt();
        shipments.addEvent(e.trackingNo(), new ShipmentTrackingClient.Event(e.code(), e.name(), e.occurredAt(), e.location(), null, null, id, e.failureCode(), null, null, null, null));
        pickups.addEvent(e.trackingNo(), new ReturnCourierClient.Event(e.code(), e.name(), e.occurredAt(), null, id, e.location(), e.failureCode(), null));
    }
}
