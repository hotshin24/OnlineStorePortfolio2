package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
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
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 창고 작업 관리자 API (IM-124 A): 지금 서비스만 있던 출고 작업·피킹 결품·배송 완료 입력·되돌림을 연다.
 * 미수령 확정·출고 누락 재발송도 같은 권한·범위로 연다 (IM-137 A, 고객센터 역할 권한은 화면 설계 때).
 * 모두 출고 처리 권한 (DLV_SHIPMENT, WRITE)이 필요하고(IM-119 A), 대상의 출고 창고가 담당 범위 안이어야 한다(IM-121 A).
 * 작업마다 관리자 작업 로그 1행을 남긴다 (SY-7 A, STB-85). 거절된 요청(4xx)은 남기지 않고, 막힌 결과(done = false)는 까닭과 함께 남긴다.
 * 행위자는 세션의 관리자라 서비스의 관리자 검사(IM-66 A·IM-102 A)도 그대로 통과한다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminWarehouseController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WarehouseWorkService work;
    private final DeliveryCompletionService completion;
    private final WaybillShortageService shortages;
    private final com.shop.delivery.service.FoundItemService found;
    private final DeliveryWarehouses warehouses;
    private final AdminAuthorization authz;
    private final ConsumerWithdrawalReturnService returns;
    private final com.shop.order.service.ReturnRefundBreakdown breakdown;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminWarehouseController(com.shop.delivery.service.FoundItemService found, WarehouseWorkService work, DeliveryCompletionService completion, WaybillShortageService shortages,
                                    DeliveryWarehouses warehouses, AdminAuthorization authz, ConsumerWithdrawalReturnService returns,
                                    ActionLogWriter actionLog, Clock clock, com.shop.order.service.ReturnRefundBreakdown breakdown) {
        this.breakdown = breakdown;
        this.actionLog = actionLog;
        this.clock = clock;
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

    public record PackLineRequest(@NotNull Long shipmentRequestItemId, @Min(1) int qty, @NotNull Long rowVer) {}

    public record IssueWaybillRequest(@NotEmpty List<@Valid PackLineRequest> lines, @NotBlank String boxSizeCd) {}

    public record PackVerificationRequest(@NotBlank String methodCd, @Min(1) @jakarta.validation.constraints.Max(100_000) Integer weightGram) {}

    public record PickShortageRequest(@Min(1) int qty, @NotBlank String noticeNo) {}

    public record DeliveryRequest(@NotNull LocalDateTime deliveredAt, @NotBlank String basisDesc) {}

    public record DeliveryRevertRequest(@NotBlank String reasonDesc) {}

    public record ShortageLineRequest(@NotNull Long shipmentRequestItemId, @Min(0) int shortageQty, @NotBlank String shortageCauseCd,
                                      @Min(0) int confirmedDamagedQty, String damageCauseCd) {}

    public record ShortageConfirmRequest(@NotEmpty List<@Valid ShortageLineRequest> lines, @NotBlank String basisDesc) {}

    public record ReshipLineRequest(@NotNull Long shipmentRequestItemId, @Min(1) int qty, @NotNull Long rowVer) {}

    public record MissingReshipRequest(@NotEmpty List<@Valid ReshipLineRequest> lines) {}

    /** 받지 못한 수량의 환불 (구현 IM-979): 줄 하나, 수량, 화면에서 본 운송장 상품 행 버전과 환불 예정액 */
    public record MissingRefundRequest(@NotNull Long shipmentRequestItemId, @Min(1) int qty, @NotNull Long rowVer, @NotNull @Min(0) Long expectedRefundAmt,
                                       @NotBlank String evidenceDesc, @Valid MissingRefundCustomerRequest customerRequest, String requestKey) {}

    /** 재고가 있는데도 고객이 환불을 요청했을 때의 접수 근거 */
    public record MissingRefundCustomerRequest(@NotBlank String receiptChannelCd, @NotNull LocalDateTime receivedAt, @NotBlank String reasonDesc) {}

    /** 창고에서 찾은 상품 (DC-126 A, 구현 IM-896 A): 줄 하나, 수량, 찾은 내용, 화면에서 본 운송장 상품 행 버전 */
    public record FoundItemRequest(long shipmentRequestItemId, int qty, String note, long rowVer) {}

    /** 고객 철회 반품 확인 (OC-371 A, IM-390 A, 결제 PYC-219 B 창고 도착 일자) */
    public record WithdrawalReturnBody(@Min(1) int qty, @Min(0) int normalQty, @Min(0) int defectiveQty, @NotBlank String receiptChannelCd,
                                       @NotNull LocalDateTime receivedAt, @NotNull LocalDate arrivedDt, String memo, @NotNull Long rowVersion, @Min(0) Long expectedRefundAmt, String requestKey, Boolean sentByCustomer,
                                       Integer lostRefundedQty, String confirmedReasonCd, String reasonChangeDesc, String inspectionEvidenceDesc) {
        /** 미리 보기는 고르기 전에도 부른다. 고르지 않았으면 신청 사유 그대로 셈한다. 저장에는 꼭 있어야 한다 (IM-1425 A) */
        com.shop.claim.service.ReturnRequestService.Decision decision() {
            return confirmedReasonCd == null ? null : new com.shop.claim.service.ReturnRequestService.Decision(confirmedReasonCd, reasonChangeDesc, inspectionEvidenceDesc);
        }
    }

    @PostMapping("/shipment-requests/{id}/release")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public WorkResult release(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofRequest(id))));
        WorkResult r = work.release(id);
        log(p, req, "DLV_SHIPMENT_REQUEST", id, "작업 지시", blocked(r.done(), r.blockedReasonCd()));
        return r;
    }

    @PostMapping("/shipments")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<ShipmentResponse> createShipment(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody CreateShipmentRequest body) {
        authz.requireWarehouses(p.adminUserId(), warehouses.ofRequests(body.shipmentRequestIds()));
        ShipmentRow s = work.createShipment(body.shipmentRequestIds());
        log(p, req, "DLV_SHIPMENT", s.shipmentId, "출고 생성", Map.of("출고요청ID", body.shipmentRequestIds()));
        return ResponseEntity.status(HttpStatus.CREATED).body(new ShipmentResponse(s.shipmentId, s.shipmentNo, s.shipmentStatusCd));
    }

    @PostMapping("/shipments/{id}/waybills")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<IssuedWaybill> issueWaybill(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                      @Valid @RequestBody IssueWaybillRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofShipment(id))));
        IssuedWaybill w = work.issueWaybill(id, body.lines().stream().map(l -> new PackLine(l.shipmentRequestItemId(), l.qty(), l.rowVer())).toList(), body.boxSizeCd());
        log(p, req, "DLV_SHIPMENT_WAYBILL", w.waybillId(), "송장 발번", Map.of("출고ID", id, "상자규격코드", body.boxSizeCd()));
        return ResponseEntity.status(HttpStatus.CREATED).body(w);
    }

    @PostMapping("/waybills/{id}/pack-verification")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Void> verifyPack(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                           @Valid @RequestBody PackVerificationRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        work.verifyPack(id, body.methodCd(), body.weightGram());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "포장 확인", Map.of("확인방법코드", body.methodCd()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/shipments/{id}/dispatch")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public WorkResult dispatch(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofShipment(id))));
        WorkResult r = work.dispatch(id);
        log(p, req, "DLV_SHIPMENT", id, "출발 확정", blocked(r.done(), r.blockedReasonCd()));
        return r;
    }

    @PostMapping("/shipment-request-items/{id}/pick-shortage")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ShortageResult pickShortage(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody PickShortageRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofRequestItem(id))));
        ShortageResult r = work.reportPickShortage(id, body.qty(), body.noticeNo());
        Map<String, Object> more = blocked(r.done(), r.blockedReasonCd());
        more.put("수량", body.qty());
        log(p, req, "DLV_SHIPMENT_REQUEST_ITEM", id, "피킹 결품 등록", more);
        return r;
    }

    @PostMapping("/waybills/{id}/delivery")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public CompletionResult deliver(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DeliveryRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        CompletionResult r = completion.markDelivered(id, body.deliveredAt(), body.basisDesc());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "배송 완료 입력", blocked(r.done(), r.blockedReasonCd()));
        return r;
    }

    @PostMapping("/waybills/{id}/delivery-revert")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public CompletionResult revert(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DeliveryRevertRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        CompletionResult r = completion.revertDelivered(id, body.reasonDesc());
        Map<String, Object> more = blocked(r.done(), r.blockedReasonCd());
        more.put("사유", body.reasonDesc().strip());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "배송 완료 되돌림", more);   // AD-42 A
        return r;
    }

    @PostMapping("/waybills/{id}/shortage-confirmation")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ConfirmResult confirmShortage(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                         @Valid @RequestBody ShortageConfirmRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        ConfirmResult r = shortages.confirm(id, body.lines().stream().map(l -> new ShortageInput(l.shipmentRequestItemId(), l.shortageQty(),
                l.shortageCauseCd(), l.confirmedDamagedQty(), l.damageCauseCd())).toList(), body.basisDesc());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "미수령 확정", Map.of("출고요청상품ID", body.lines().stream().map(ShortageLineRequest::shipmentRequestItemId).toList()));
        return r;
    }

    @PostMapping("/waybills/{id}/found-items")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public com.shop.delivery.service.FoundItemService.Result returnFound(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                                        @RequestBody FoundItemRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        com.shop.delivery.service.FoundItemService.Result r = found.returnFound(id, body.shipmentRequestItemId(), body.qty(), body.note(), body.rowVer());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "찾은 상품 되돌리기", Map.of("출고요청상품ID", body.shipmentRequestItemId(), "수량", body.qty()));
        return r;
    }

    @PostMapping("/waybills/{id}/missing-reshipments")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<ReshipResult> requestMissingReship(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                             @Valid @RequestBody MissingReshipRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        ReshipResult r = shortages.requestMissingReship(id, body.lines().stream().map(l -> new ReshipInput(l.shipmentRequestItemId(), l.qty(), l.rowVer())).toList());
        log(p, req, "DLV_SHIPMENT_WAYBILL", id, "출고 누락 재발송 요청", Map.of("새출고요청ID", r.shipmentRequestId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    /** 다시 보낼 재고가 없는 미수령을 환불하면 얼마인지 (구현 IM-979) */
    @GetMapping("/waybills/{id}/missing-refunds/quote")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public WaybillShortageService.MissingRefundQuote quoteMissingRefund(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                                        @RequestParam long shipmentRequestItemId, @RequestParam(required = false) Integer qty) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return shortages.quoteMissingRefund(id, shipmentRequestItemId, qty);
    }

    @PostMapping("/waybills/{id}/missing-refunds")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public WaybillShortageService.MissingRefundResult refundMissing(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                                    @Valid @RequestBody MissingRefundRequest body) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        MissingRefundCustomerRequest cr = body.customerRequest();
        return shortages.refundMissing(id, new WaybillShortageService.MissingRefundInput(body.shipmentRequestItemId(), body.qty(), body.rowVer(), body.expectedRefundAmt(), body.evidenceDesc(),
                cr == null ? null : new WaybillShortageService.CustomerRequest(cr.receiptChannelCd(), cr.receivedAt(), cr.reasonDesc()), body.requestKey()), r -> {
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("작업", "못 받은 수량 환불");
            ref.put("운송장ID", id);
            ref.put("출고요청상품ID", body.shipmentRequestItemId());
            ref.put("수량", body.qty());
            ref.put("환불액", r.refundAmt());
            ref.put("환불배송비", r.deliveryFeeAmt());
            ref.put("환불요청ID", r.refundRequestId());
            if (cr != null) {
                ref.put("고객요청경로", cr.receiptChannelCd());
                ref.put("고객요청일시", cr.receivedAt().toString());
                ref.put("고객요청까닭", cr.reasonDesc().strip());
            }
            actionLog.writeWithReasonTogether(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), body.evidenceDesc().strip(), LocalDateTime.now(clock));
        });
    }

    /** 저장의 답이 끊겼을 때 미리 받은 요청 키로 처리 상태를 확인한다. 저장이 도는 중이면 끝날 때까지 기다린 답이다 */
    @GetMapping("/shipments/refund-status")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public com.shop.payment.service.RefundRequestService.RefundStatus refundStatusByKey(@AuthenticationPrincipal AdminPrincipal p, @RequestParam String requestKey) {
        java.util.regex.Matcher m = REFUND_KEY.matcher(requestKey);
        if (!m.matches()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "환불 요청 키의 모양이 아닙니다.");
        boolean missing = m.group("wb") != null;
        Long shipmentId = missing ? null : returns.shipmentOf(Long.parseLong(m.group("item")));
        Long warehouseId = missing ? warehouses.ofWaybill(Long.parseLong(m.group("wb"))) : shipmentId == null ? null : warehouses.ofShipment(shipmentId);
        if (warehouseId == null) throw new BusinessException(ErrorCode.NOT_FOUND, "이 화면에서 볼 수 있는 환불이 없습니다.");
        authz.requireWarehouses(p.adminUserId(), one(warehouseId));
        return missing ? shortages.missingRefundStatus(Long.parseLong(m.group("wb")), Long.parseLong(m.group("line")), Integer.parseInt(m.group("cum")))
                : returns.withdrawalRefundStatus(Long.parseLong(m.group("item")), Integer.parseInt(m.group("seq")));
    }

    private static final java.util.regex.Pattern REFUND_KEY = java.util.regex.Pattern.compile(
            "MISSING_REFUND:(?<wb>[1-9][0-9]{0,17}):(?<line>[1-9][0-9]{0,17}):(?<cum>[1-9][0-9]{0,5})|WITHDRAW:(?<item>[1-9][0-9]{0,17}):(?<seq>[1-9][0-9]{0,5})");

    /** 못 받은 수량이나 반품으로 만든 환불 하나의 진행. 물류 담당은 결제 메뉴를 볼 수 없어 여기에서 읽는다 */
    @GetMapping("/shipments/refund-status/{refundRequestId}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public com.shop.payment.service.RefundRequestService.RefundState refundStatus(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long refundRequestId) {
        var s = shortages.refundState(refundRequestId);
        String[] key = s == null ? new String[0] : s.refundRequestKeyVal().split(":");
        Long warehouseId = s == null ? null : key[0].equals("MISSING_REFUND") ? warehouses.ofWaybill(Long.parseLong(key[1]))
                : key[0].equals("WITHDRAW") ? warehouses.ofShipment(returns.shipmentOf(Long.parseLong(key[1]))) : null;
        if (warehouseId == null) throw new BusinessException(ErrorCode.NOT_FOUND, "이 화면에서 볼 수 있는 환불이 없습니다.");
        authz.requireWarehouses(p.adminUserId(), one(warehouseId));
        return s;
    }

    /** 이 박스에서 만든 환불과 진행 상태 */
    @GetMapping("/waybills/{id}/missing-refunds")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public List<com.shop.payment.service.RefundRequestService.RefundState> missingRefunds(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        authz.requireWarehouses(p.adminUserId(), one((warehouses.ofWaybill(id))));
        return shortages.missingRefunds(id);
    }

    /**
     * 고객 철회 반품 확인 (주문 OC-371 A·OC-372 A, 관리자 AD-51 A, 구현 IM-390 A·IM-391 A). 출고 권한과, 그 주문 상품을 내보낸 출고의 창고가
     * 담당 범위 안이어야 한다. 반품 재고도 그 창고에 넣는다.
     */
    /** 이 주문 상품의 주문에서 확인한 반품마다 상품 몫, 뺀 면제 배송비, 돌려준 처음 배송비, 실제 환불액 (구현 IM-981) */
    @GetMapping("/order-items/{id}/withdrawal-returns")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public List<com.shop.order.service.ReturnRefundBreakdown.Line> withdrawalReturns(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        Long shipmentId = returns.shipmentOf(id);
        if (shipmentId == null) return List.of();
        authz.requireWarehouses(p.adminUserId(), one(warehouses.ofShipment(shipmentId)));
        return breakdown.ofOrder(returns.orderOf(id));
    }

    @PostMapping("/order-items/{id}/withdrawal-returns/preview")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public com.shop.order.service.ConsumerWithdrawalReturnService.ReturnPreview previewWithdrawalReturn(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id,
                                                                                                         @Valid @RequestBody WithdrawalReturnBody body) {
        Long shipmentId = returns.shipmentOf(id);
        if (shipmentId == null) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "출고되지 않은 주문 상품입니다.");
        authz.requireWarehouses(p.adminUserId(), one(warehouses.ofShipment(shipmentId)));
        return returns.preview(id, new ReturnRequest(body.qty(), body.normalQty(), body.defectiveQty(), body.receiptChannelCd(), body.receivedAt(), body.arrivedDt(), body.memo(), body.rowVersion(),
                null, null, body.sentByCustomer(), null, body.decision()));
    }

    @PostMapping("/order-items/{id}/withdrawal-returns")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ReturnResult confirmWithdrawalReturn(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id,
                                                @Valid @RequestBody WithdrawalReturnBody body) {
        Long shipmentId = returns.shipmentOf(id);
        if (shipmentId == null) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "출고되지 않은 주문 상품입니다.");
        Long warehouseId = warehouses.ofShipment(shipmentId);
        authz.requireWarehouses(p.adminUserId(), one(warehouseId));
        if (body.expectedRefundAmt() == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "확인한 환불 금액(expectedRefundAmt)이 필요합니다. 환불 예정액을 먼저 확인하세요.");
        if (body.confirmedReasonCd() == null || body.confirmedReasonCd().isBlank()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "검수한 반품 사유(confirmedReasonCd)를 고르세요. 고객이 신청한 사유가 맞아도 직접 확인해 골라야 합니다.");
        if ((body.memo() == null || body.memo().isBlank()) && returns.requestedQty(id) == 0)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "고객의 반품 신청이 없으면 접수한 근거(문의 번호, 까닭)를 적어야 합니다.");
        ReturnResult r = returns.confirm(id, warehouseId, new ReturnRequest(body.qty(), body.normalQty(), body.defectiveQty(), body.receiptChannelCd(),
                body.receivedAt(), body.arrivedDt(), body.memo(), body.rowVersion(), body.expectedRefundAmt(), body.requestKey(), body.sentByCustomer(), body.lostRefundedQty(), body.decision()));
        Map<String, Object> more = new LinkedHashMap<>(Map.of("수량", body.qty(), "정상", body.normalQty(), "불량", body.defectiveQty(),
                "환불액", r.refundAmt() == null ? 0 : r.refundAmt(), "뺀면제배송비", r.waivedDeliveryFeeDeductedAmt(), "환불배송비", r.deliveryFeeRefundedAmt(), "뺀반품배송비", r.returnShippingFeeDeductedAmt()));
        if (body.lostRefundedQty() != null && body.lostRefundedQty() > 0) more.put("분실환불과다른상품임을확인", body.lostRefundedQty());
        more.put("확정사유", body.confirmedReasonCd());
        log(p, req, "ORD_ORDER_ITEM", id, "반품 도착 확인", more);
        return r;
    }

    /** 자유 입력 메모는 개인정보가 섞일 수 있어 넣지 않는다. 되돌림 사유만 넣는다 */
    private void log(AdminPrincipal p, HttpServletRequest req, String table, long id, String work, Map<String, Object> more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.putAll(more);
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), table, id);
    }

    private static Map<String, Object> blocked(boolean done, String reasonCd) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (!done) m.put("막힘", String.valueOf(reasonCd));
        return m;
    }

    /** 없는 행은 창고 검사를 건너뛰고 서비스가 404를 낸다 */
    private static List<Long> one(Long v) {
        return v == null ? List.of() : List.of(v);
    }
}
