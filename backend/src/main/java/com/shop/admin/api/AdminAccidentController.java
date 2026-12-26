package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.courier.domain.AccidentKind;
import com.shop.courier.service.AccidentApprovalService;
import com.shop.courier.service.AccidentQueryService;
import com.shop.courier.service.AccidentService;
import com.shop.courier.service.AccidentService.Result;
import com.shop.courier.service.CompensationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
 * 배송 사고 (2차 배송, DC-207~DC-243). 경로의 {kind}는 shipment(출고)나 pickup(회수)이다. 메뉴 DLV_SHIPMENT, 담당 창고의 박스만.
 * 청구보다 덜 받고 끝내기, 청구액 낮추기, 같은 사고의 재청구, 배상금 돌려주기는 승인을 요청하고({@link AdminAccidentApprovalController}에서 결정) 바로 저장하지 않는다 (DC-281 A).
 */
@RestController
@RequestMapping("/api/admin/accidents/{kind}")
public class AdminAccidentController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AccidentService service;
    private final CompensationService money;
    private final AccidentQueryService find;
    private final AccidentApprovalService approvals;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminAccidentController(AccidentService service, CompensationService money, AccidentQueryService find, AccidentApprovalService approvals, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.money = money;
        this.find = find;
        this.approvals = approvals;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record RegisterRequest(@NotNull Long waybillId, String type, String detection, LocalDateTime detectedAt, String description, Long responsibleAdminId, LocalDateTime nextFollowupAt,
                                  LocalDate recoveredDt, boolean pastChecked) {}
    public record TypeRequest(String type, LocalDate recoveredDt, @NotNull Long rowVersion) {}
    public record EditRequest(String description, Long responsibleAdminId, LocalDateTime nextFollowupAt, @NotNull Long rowVersion) {}
    public record LinkRequest(@NotNull List<Long> requestItemIds, @NotNull Long rowVersion) {}
    public record AtRequest(LocalDateTime at, @NotNull Long rowVersion) {}
    public record AcceptedRequest(String caseNo, LocalDateTime at, @NotNull Long rowVersion) {}
    public record ClaimRequest(@NotNull Long amount, LocalDateTime at, String expectedMethodCd, @NotNull Long rowVersion) {}
    public record ClaimAmountRequest(@NotNull Long amount, @NotNull Long rowVersion) {}
    public record DecisionRequest(String decisionCd, @NotNull Long approvedAmt, String rejectionReason, LocalDateTime at, @NotNull Long rowVersion) {}
    public record ObjectionRequest(String ground, LocalDateTime at, @NotNull Long rowVersion) {}
    public record ReceivedRequest(@NotNull Long totalAmt, LocalDateTime at, @NotNull Long rowVersion) {}
    public record SupplementRequest(LocalDateTime at, LocalDate dueDt, @NotNull Long rowVersion) {}
    /** 승인 요청. 증빙 파일은 files 부분으로 함께 보낸다 */
    public record ApprovalAsk(@NotNull String typeCd, @NotNull Long amount, String closeReasonCd, LocalDate recoveredDt, String recoveredItemCondition, String reason, String requestKey, @NotNull Long rowVersion) {}
    public record CloseRequest(String reasonCd, String reasonDesc, @NotNull Long rowVersion) {}

    @GetMapping
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public AccidentQueryService.Page list(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String kind, AccidentQueryService.Search s) {
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        return find.list(kind(kind), s, scopes.contains(-1L) ? null : scopes);
    }

    @GetMapping("/admins")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public List<Map<String, Object>> admins(@PathVariable String kind) { return find.admins(); }

    @GetMapping("/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public AccidentQueryService.Detail detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String kind, @PathVariable long id) {
        scope(p, kind(kind), id);
        return find.detail(kind(kind), id);
    }

    @GetMapping("/boxes/{waybillId}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "READ")
    public AccidentQueryService.BoxView box(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String kind, @PathVariable long waybillId) {
        warehouse(p, find.warehouseOfBox(kind(kind), waybillId));
        return find.box(kind(kind), waybillId);
    }

    @PostMapping
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<Result> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @Valid @RequestBody RegisterRequest b) {
        AccidentKind k = kind(kind);
        warehouse(p, find.warehouseOfBox(k, b.waybillId()));
        Result r = service.register(k, b.waybillId(), new AccidentService.Register(b.type(), b.detection(), b.detectedAt(), b.description(), b.responsibleAdminId(), b.nextFollowupAt(),
                b.recoveredDt(), b.pastChecked()));
        log(p, req, k, r.accidentId(), "사고 등록", null);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @Transactional
    @PutMapping("/{id}")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody EditRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "사고 담당·일정 고치기", null, service.edit(k, id, b.description(), b.responsibleAdminId(), b.nextFollowupAt(), b.rowVersion()));
    }

    @PutMapping("/{id}/type")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result type(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody TypeRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "사고 유형 바꾸기", null, service.changeType(k, id, b.type(), b.recoveredDt(), b.rowVersion()));
    }

    @PostMapping("/{id}/items")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result link(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody LinkRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "사고에 상품 잇기", null, service.link(k, id, b.requestItemIds(), b.rowVersion()));
    }

    @PostMapping("/{id}/notification")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result notified(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody AtRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "택배사 통지", null, service.notifyCourier(k, id, b.at(), b.rowVersion()));
    }

    @PostMapping("/{id}/acceptance")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result accepted(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody AcceptedRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "택배사 접수 확인", null, service.accepted(k, id, b.caseNo(), b.at(), b.rowVersion()));
    }

    @PostMapping("/{id}/claim")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result claim(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody ClaimRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "배상 청구 " + b.amount() + "원", null, money.claim(k, id, b.amount(), b.at(), b.expectedMethodCd(), b.rowVersion()));
    }

    @PutMapping("/{id}/claim")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result changeClaim(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody ClaimAmountRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "청구액 고치기 " + b.amount() + "원", null, money.changeClaim(k, id, b.amount(), b.rowVersion()));
    }

    @Transactional
    @PostMapping("/{id}/decision")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result decide(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody DecisionRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "택배사 결정 " + b.decisionCd() + " " + b.approvedAmt() + "원", null, money.decide(k, id, b.decisionCd(), b.approvedAmt(), b.rejectionReason(), b.at(), b.rowVersion()));
    }

    @Transactional
    @PutMapping("/{id}/decision")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result correctDecision(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody DecisionRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "잘못 적은 결정 고치기 " + b.decisionCd() + " " + b.approvedAmt() + "원", null, money.correctDecision(k, id, b.decisionCd(), b.approvedAmt(), b.rejectionReason(), b.at(), b.rowVersion()));
    }

    @PostMapping("/{id}/objection")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result object(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody ObjectionRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "결정에 이의", b.ground(), money.object(k, id, b.ground(), b.at(), b.rowVersion()));
    }

    @Transactional
    @PutMapping("/{id}/received")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result received(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody ReceivedRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "받은 배상 합계 " + b.totalAmt() + "원", null, money.received(k, id, b.totalAmt(), b.at(), b.rowVersion()));
    }

    @PostMapping("/{id}/proof")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result proof(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody AtRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "손해 서류 제출", null, service.proofSubmitted(k, id, b.at(), b.rowVersion()));
    }

    @Transactional
    @PostMapping("/{id}/supplement-request")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result supplementRequested(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody SupplementRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "서류 보완 요청 받음", null, service.supplementRequested(k, id, b.at(), b.dueDt(), b.rowVersion()));
    }

    @PostMapping("/{id}/supplement")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result supplementSubmitted(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody AtRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "서류 보완 제출", null, service.supplementSubmitted(k, id, b.at(), b.rowVersion()));
    }

    @PostMapping("/{id}/close")
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public Result close(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id, @Valid @RequestBody CloseRequest b) {
        AccidentKind k = scope(p, kind(kind), id);
        return log(p, req, k, "사고 종결 " + b.reasonCd(), b.reasonDesc(), money.close(k, id, b.reasonCd(), b.reasonDesc(), b.rowVersion()));
    }

    /** 기존 금액 승인과 회수 전부 분실 확정(TOTAL_LOSS_CONFIRMATION, amount=0, 선택 필드 null)을 요청한다 (DC-281 A, HX-68 A) */
    @PostMapping(value = "/{id}/approval-requests", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @AdminPermission(menu = "DLV_SHIPMENT", action = "WRITE")
    public ResponseEntity<AccidentApprovalService.Outcome> askApproval(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String kind, @PathVariable long id,
                                                                       @Valid @RequestPart("request") ApprovalAsk b,
                                                                       @RequestPart("files") List<org.springframework.web.multipart.MultipartFile> files) throws java.io.IOException {
        AccidentKind k = scope(p, kind(kind), id);
        List<byte[]> bodies = new java.util.ArrayList<>();
        for (var f : files) bodies.add(f.getBytes());
        var r = approvals.request(k, id, new AccidentApprovalService.Ask(b.typeCd(), b.amount(), b.closeReasonCd(), b.recoveredDt(), b.recoveredItemCondition(), b.reason(), b.requestKey(), bodies), b.rowVersion());
        log(p, req, k, id, "승인 요청 " + r.approvalRequestId() + " " + b.typeCd() + " " + b.amount() + "원", null);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    private static AccidentKind kind(String v) {
        return switch (v) {
            case "shipment" -> AccidentKind.SHIPMENT;
            case "pickup" -> AccidentKind.PICKUP;
            default -> throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.ACCIDENT_NOT_FOUND, "없는 주소입니다.");
        };
    }

    private AccidentKind scope(AdminPrincipal p, AccidentKind kind, long id) {
        warehouse(p, find.warehouseOfAccident(kind, id));
        return kind;
    }

    /** 없는 행은 창고 검사를 건너뛰고 서비스가 404를 낸다 */
    private void warehouse(AdminPrincipal p, Long warehouseId) {
        authz.requireWarehouses(p.adminUserId(), warehouseId == null ? List.of() : List.of(warehouseId));
    }

    private Result log(AdminPrincipal p, HttpServletRequest req, AccidentKind kind, String work, String reason, Result r) {
        log(p, req, kind, r.accidentId(), work, reason);
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, AccidentKind kind, long id, String work, String reason) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        if (reason != null) ref.put("사유", reason.strip());
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "DLV_SHIPMENT", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), kind.getTable(), id);
    }
}
