package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.DeliveryCompletionService.CompletionResult;
import com.shop.delivery.service.DeliveryWarehouses;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WaybillShortageService;
import com.shop.delivery.service.WaybillShortageService.ConfirmResult;
import com.shop.delivery.service.WaybillShortageService.ReshipInput;
import com.shop.delivery.service.WaybillShortageService.ReshipResult;
import com.shop.delivery.service.WaybillShortageService.ShortageInput;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WarehouseWorkService.ShortageResult;
import com.shop.delivery.service.WarehouseWorkService.WorkResult;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 창고 작업 관리자 API (IM-124 A): 지금 서비스만 있던 출고 작업·피킹 결품·배송 완료 입력·되돌림을 연다.
 * 미수령 확정·출고 누락 재발송도 같은 권한·범위로 연다 (IM-137 A, 고객센터 역할 권한은 화면 설계 때).
 * 모두 출고 처리 권한 (DLV_SHIPMENT, WRITE)이 필요하고(IM-119 A), 대상의 출고 창고가 담당 범위 안이어야 한다(IM-121 A).
 * 행위자는 세션의 관리자라 서비스의 관리자 검사(IM-66 A·IM-102 A)도 그대로 통과한다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminWarehouseController {

    private final WarehouseWorkService work;
    private final DeliveryCompletionService completion;
    private final WaybillShortageService shortages;
    private final com.shop.delivery.service.FoundItemService found;
    private final DeliveryWarehouses warehouses;
    private final AdminAuthorization authz;
    private final ConsumerWithdrawalReturnService returns;

    public AdminWarehouseController(com.shop.delivery.service.FoundItemService found, WarehouseWorkService work, DeliveryCompletionService completion, WaybillShortageService shortages,
                                    DeliveryWarehouses warehouses, AdminAuthorization authz, ConsumerWithdrawalReturnService returns) {
        this.returns = returns;
        this.work = work;
        this.completion = completion;
        this.shortages = shortages;
        this.found = found;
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

    public record ShortageLineRequest(@NotNull Long shipmentRequestItemId, @Min(0) int shortageQty, @NotBlank String shortageCauseCd,
                                      @Min(0) int confirmedDamagedQty, String damageCauseCd) {}

    public record ShortageConfirmRequest(@NotEmpty List<@Valid ShortageLineRequest> lines, @NotBlank String basisDesc) {}

    public record ReshipLineRequest(@NotNull Long shipmentRequestItemId, @Min(1) int qty) {}

    public record MissingReshipRequest(@NotEmpty List<@Valid ReshipLineRequest> lines) {}

    /** 창고에서 찾은 상품 (DC-126 A, 구현 IM-896 A): 줄 하나, 수량, 찾은 내용, 화면에서 본 운송장 상품 행 버전 */
    public record FoundItemRequest(long shipmentRequestItemId, int qty, String note, long rowVer) {}

    /** 고객 철회 반품 확인 (OC-371 A, IM-390 A, 결제 PYC-219 B 창고 도착 일자) */
    public record WithdrawalReturnBody(@Min(1) int qty, @Min(0) int normalQty, @Min(0) int defectiveQty, @NotBlank String receiptChannelCd,
                                       @NotNull LocalDateTime receivedAt, @NotNull LocalDate arrivedDt, String memo, @NotNull Long rowVersion, Boolean sentByCustomer) {}

    @PostMapping("/shipment-requests/{id}/release")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public WorkResult release(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofRequest(id))));
        return work.release(id);
    }

    @PostMapping("/shipments")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<ShipmentResponse> createShipment(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody CreateShipmentRequest body) {
        authz.requireWarehouses(p.adminUserId(), warehouses.ofRequests(body.shipmentRequestIds()));
        ShipmentRow s = work.createShipment(body.shipmentRequestIds());
        return ResponseEntity.status(HttpStatus.CREATED).body(new ShipmentResponse(s.shipmentId, s.shipmentNo, s.shipmentStatusCd));
    }

    @PostMapping("/shipments/{id}/waybills")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<IssuedWaybill> issueWaybill(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                      @Valid @RequestBody IssueWaybillRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofShipment(id))));
        IssuedWaybill w = work.issueWaybill(id, body.lines().stream().map(l -> new PackLine(l.shipmentRequestItemId(), l.qty())).toList(), body.boxSizeCd());
        return ResponseEntity.status(HttpStatus.CREATED).body(w);
    }

    @PostMapping("/waybills/{id}/pack-verification")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> verifyPack(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                           @Valid @RequestBody PackVerificationRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        work.verifyPack(id, body.methodCd());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/shipments/{id}/dispatch")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public WorkResult dispatch(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofShipment(id))));
        return work.dispatch(id);
    }

    @PostMapping("/shipment-request-items/{id}/pick-shortage")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ShortageResult pickShortage(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody PickShortageRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofRequestItem(id))));
        return work.reportPickShortage(id, body.qty(), body.noticeNo());
    }

    @PostMapping("/waybills/{id}/delivery")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public CompletionResult deliver(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody DeliveryRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return completion.markDelivered(id, body.deliveredAt(), body.basisDesc());
    }

    @PostMapping("/waybills/{id}/delivery-revert")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public CompletionResult revert(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @Valid @RequestBody DeliveryRevertRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return completion.revertDelivered(id, body.reasonDesc());
    }

    @PostMapping("/waybills/{id}/shortage-confirmation")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ConfirmResult confirmShortage(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                         @Valid @RequestBody ShortageConfirmRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return shortages.confirm(id, body.lines().stream().map(l -> new ShortageInput(l.shipmentRequestItemId(), l.shortageQty(),
                l.shortageCauseCd(), l.confirmedDamagedQty(), l.damageCauseCd())).toList(), body.basisDesc());
    }

    @PostMapping("/waybills/{id}/found-items")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public com.shop.delivery.service.FoundItemService.Result returnFound(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                                        @RequestBody FoundItemRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return found.returnFound(id, body.shipmentRequestItemId(), body.qty(), body.note(), body.rowVer());
    }

    @PostMapping("/waybills/{id}/missing-reshipments")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<ReshipResult> requestMissingReship(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                             @Valid @RequestBody MissingReshipRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        ReshipResult r = shortages.requestMissingReship(id, body.lines().stream().map(l -> new ReshipInput(l.shipmentRequestItemId(), l.qty())).toList());
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    /**
     * 고객 철회 반품 확인 (주문 OC-371 A·OC-372 A, 관리자 AD-51 A, 구현 IM-390 A·IM-391 A). 출고 권한과, 그 주문 상품을 내보낸 출고의 창고가
     * 담당 범위 안이어야 한다. 반품 재고도 그 창고에 넣는다.
     */
    @PostMapping("/order-items/{id}/withdrawal-returns")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ReturnResult confirmWithdrawalReturn(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                @Valid @RequestBody WithdrawalReturnBody body) {
        Long shipmentId = returns.shipmentOf(id);
        if (shipmentId == null) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "출고되지 않은 주문 상품입니다.");
        Long warehouseId = warehouses.ofShipment(shipmentId);
        authz.requireWarehouses(p.adminUserId(), one(warehouseId));
        return returns.confirm(id, warehouseId, new ReturnRequest(body.qty(), body.normalQty(), body.defectiveQty(), body.receiptChannelCd(),
                body.receivedAt(), body.arrivedDt(), body.memo(), body.rowVersion(), body.sentByCustomer()));
    }

    /** 없는 행은 창고 검사를 건너뛰고 서비스가 404를 낸다 */
    private static List<Long> one(Long v) {
        return v == null ? List.of() : List.of(v);
    }
}
