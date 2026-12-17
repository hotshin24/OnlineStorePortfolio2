package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Created;
import com.shop.product.service.PriceChangeService.Decided;
import com.shop.product.service.PriceChangeService.EndChange;
import com.shop.product.service.PriceChangeService.EndChangeWithdrawn;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.PriceChangeService.Withdrawn;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 관리자 가격 변경 요청·결재 API (IM-156 A). 경로의 요청 번호는 PCR-yyyyMMdd-NNN (IM-151 A).
 * 요청·철회는 (PRD_PRICE_CHANGE, WRITE), 결재는 (PRD_PRICE_CHANGE, APPROVE) 권한이 필요하고(IM-149 재확인 A),
 * 종료 변경(IM-158 A~IM-165 A)도 같은 권한이고, 대상 가격 행 스타일의 브랜드로 범위를 본다.
 * 대상 스타일의 브랜드가 담당 범위 안이어야 한다(상위 브랜드 담당이면 그 라인 포함, 전체 담당은 통과, IM-149 A). 목록은 권한만 본다.
 * 목록·상세 조회는 (PRD_PRICE_CHANGE, READ)이라 가격 결재 역할도 볼 수 있다 (AD-39 A, 구현 IM-313 A).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminPriceController {

    private final PriceChangeService prices;
    private final AdminAuthorization authz;

    public AdminPriceController(PriceChangeService prices, AdminAuthorization authz) {
        this.prices = prices;
        this.authz = authz;
    }

    public record LineRequest(@NotBlank String priceRowTypeCd, @NotNull Long styleId, Long styleColorId, Long skuId, @NotNull BigDecimal amount,
                              @NotNull LocalDateTime applyStartAt, LocalDateTime applyEndAt, @NotBlank String priceChangeReasonCd) {}

    /** 종료 변경 한 줄: 대상 가격 이력 ID, 새 종료 일시, 사유, 상세, 재요청 원래 종료 변경 행 (IM-159 A, IM-162 A) */
    public record EndChangeRequest(@NotNull Long priceHistId, @NotNull LocalDateTime newApplyEndAt, @NotBlank String reasonCd, String reasonCn,
                                   Long retryOfEndChangeId) {}

    /** lines와 endChanges 중 하나 이상 (IM-159 A) */
    public record CreateRequest(@NotBlank String title, String desc, List<@Valid LineRequest> lines, Map<Long, String> overlapChoices,
                                List<@Valid EndChangeRequest> endChanges) {}

    public record CommentRequest(String comment) {}

    public record WithdrawRequest(@NotBlank String reasonCd, String reasonCn) {}

    @PostMapping("/price-change-requests")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public ResponseEntity<Created> create(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody CreateRequest body) {
        List<LineRequest> ls = body.lines() == null ? List.of() : body.lines();
        List<EndChangeRequest> es = body.endChanges() == null ? List.of() : body.endChanges();
        authz.requireBrands(p.adminUserId(), prices.brandsOfCreate(ls.stream().map(LineRequest::styleId).toList(),
                es.stream().map(EndChangeRequest::priceHistId).toList()));
        List<Line> lines = ls.stream().map(l -> new Line(l.priceRowTypeCd(), l.styleId(), l.styleColorId(), l.skuId(), l.amount(),
                l.applyStartAt(), l.applyEndAt(), l.priceChangeReasonCd())).toList();
        List<EndChange> ends = es.stream().map(e -> new EndChange(e.priceHistId(), e.newApplyEndAt(), e.reasonCd(), e.reasonCn(), e.retryOfEndChangeId())).toList();
        Created c = prices.create(p.adminUserId(), new CreateInput(body.title(), body.desc(), lines, body.overlapChoices(), ends));
        return ResponseEntity.status(HttpStatus.CREATED).body(c);
    }

    /** 목록 (IM-627 A): 담당 브랜드 범위로 거름, status = ACTIVE(기본)·WITHDRAWN·ALL, waitingForMe = 내가 결재할 것 */
    @GetMapping("/price-change-requests")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public PriceChangeService.Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(defaultValue = "ACTIVE") String status,
                                        @RequestParam(required = false) String approvalStatusCd,
                                        @RequestParam(defaultValue = "false") boolean waitingForMe,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
                                        @RequestParam(required = false) String styleNo,
                                        @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return prices.list(p.adminUserId(), status, approvalStatusCd, waitingForMe, from, to, styleNo, page, size);
    }

    /** 스타일 가격 행 (IM-628 A): 상품 상세 가격 구역과 요청 만들기가 같이 씀. 상품 조회 권한 + 담당 브랜드 */
    @GetMapping("/styles/{styleId}/prices")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public List<Map<String, Object>> stylePrices(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfStyles(List.of(styleId)));
        return prices.stylePrices(styleId);
    }

    @GetMapping("/price-change-requests/{requestNo}")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestNo) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        return prices.detail(requestNo);
    }

    @PostMapping("/price-change-requests/{requestNo}/approve")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "APPROVE")
    public Decided approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestNo, @RequestBody(required = false) CommentRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        return prices.approve(p.adminUserId(), requestNo, body == null ? null : body.comment());
    }

    @PostMapping("/price-change-requests/{requestNo}/reject")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "APPROVE")
    public Decided reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestNo, @RequestBody CommentRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        return prices.reject(p.adminUserId(), requestNo, body.comment());
    }

    @PostMapping("/price-change-requests/{requestNo}/withdraw")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public Withdrawn withdrawRequest(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestNo, @Valid @RequestBody WithdrawRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        return prices.withdrawRequest(p.adminUserId(), requestNo, body.reasonCd(), body.reasonCn());
    }

    @PostMapping("/price-hists/{priceHistId}/withdraw")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public Withdrawn withdrawRow(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long priceHistId, @Valid @RequestBody WithdrawRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfHist(priceHistId));
        return prices.withdrawRow(p.adminUserId(), priceHistId, body.reasonCd(), body.reasonCn());
    }

    /** 종료 변경 행 단위 철회 (IM-163 A) */
    @PostMapping("/price-end-changes/{priceEndChangeId}/withdraw")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public EndChangeWithdrawn withdrawEndChange(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long priceEndChangeId,
                                                @Valid @RequestBody WithdrawRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfEndChange(priceEndChangeId));
        return prices.withdrawEndChange(p.adminUserId(), priceEndChangeId, body.reasonCd(), body.reasonCn());
    }
}
