package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.DeliveryCompletionService.CompletionResult;
import com.shop.delivery.service.DeliveryWarehouses;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WarehouseWorkService.ShortageResult;
import com.shop.delivery.service.WarehouseWorkService.WorkResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 창고 작업 관리자 API (IM-124 A): 지금 서비스만 있던 출고 작업·피킹 결품·배송 완료 입력·되돌림을 연다.
 * 모두 출고 처리 권한 (SHIPMENT, WRITE)이 필요하고(IM-119 A), 대상의 출고 창고가 담당 범위 안이어야 한다(IM-121 A).
 * 행위자는 세션의 관리자라 서비스의 관리자 검사(IM-66 A·IM-102 A)도 그대로 통과한다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminWarehouseController {

    private final WarehouseWorkService work;
    private final DeliveryCompletionService completion;
    private final DeliveryWarehouses warehouses;
    private final AdminAuthorization authz;

    public AdminWarehouseController(WarehouseWorkService work, DeliveryCompletionService completion, DeliveryWarehouses warehouses,
                                    AdminAuthorization authz) {
        this.work = work;
        this.completion = completion;
        this.warehouses = warehouses;
        this.authz = authz;
    }

    public record CreateShipmentRequest(@NotEmpty List<@NotNull Long> shipmentRequestIds) {}

    public record ShipmentResponse(long shipmentId, String shipmentNo, String shipmentStatusCd) {}

    public record PackLineRequest(@NotNull Long shipmentRequestItemId, @Min(1) int qty) {}

    public record IssueWaybillRequest(@NotEmpty List<@Valid PackLineRequest> lines, @NotBlank String boxSizeCd) {}

    public record PackVerificationRequest(@NotBlank String methodCd) {}

    public record PickShortageRequest(@Min(1) int qty, @NotBlank String noticeNo) {}

    public record DeliveryRequest(@NotNull LocalDateTime deliveredAt, @NotBlank String basisDesc) {}

    public record DeliveryRevertRequest(@NotBlank String reasonDesc) {}

    @PostMapping("/shipment-requests/{id}/release")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public WorkResult release(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofRequest(id))));
        return work.release(id);
    }

    @PostMapping("/shipments")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public ResponseEntity<ShipmentResponse> createShipment(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody CreateShipmentRequest body) {
        authz.requireWarehouses(p.adminUserId(), warehouses.ofRequests(body.shipmentRequestIds()));
        ShipmentRow s = work.createShipment(body.shipmentRequestIds());
        return ResponseEntity.status(HttpStatus.CREATED).body(new ShipmentResponse(s.shipmentId, s.shipmentNo, s.shipmentStatusCd));
    }

    @PostMapping("/shipments/{id}/waybills")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public ResponseEntity<IssuedWaybill> issueWaybill(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                      @Valid @RequestBody IssueWaybillRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofShipment(id))));
        IssuedWaybill w = work.issueWaybill(id, body.lines().stream().map(l -> new PackLine(l.shipmentRequestItemId(), l.qty())).toList(), body.boxSizeCd());
        return ResponseEntity.status(HttpStatus.CREATED).body(w);
    }

    @PostMapping("/waybills/{id}/pack-verification")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> verifyPack(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                           @Valid @RequestBody PackVerificationRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        work.verifyPack(id, body.methodCd());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/shipments/{id}/dispatch")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public WorkResult dispatch(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofShipment(id))));
        return work.dispatch(id);
    }

    @PostMapping("/shipment-request-items/{id}/pick-shortage")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public ShortageResult pickShortage(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody PickShortageRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofRequestItem(id))));
        return work.reportPickShortage(id, body.qty(), body.noticeNo());
    }

    @PostMapping("/waybills/{id}/delivery")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public CompletionResult deliver(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody DeliveryRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return completion.markDelivered(id, body.deliveredAt(), body.basisDesc());
    }

    @PostMapping("/waybills/{id}/delivery-revert")
    @AdminPermission(menu = "SHIPMENT", action = "WRITE")
    public CompletionResult revert(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody DeliveryRevertRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return completion.revertDelivered(id, body.reasonDesc());
    }

    /** 없는 행은 창고 검사를 건너뛰고 서비스가 404를 낸다 */
    private static List<Long> one(Long v) {
        return v == null ? List.of() : List.of(v);
    }
}
