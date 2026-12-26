package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.promotion.domain.PackRows.Pack;
import com.shop.promotion.service.CouponPackService;
import com.shop.promotion.service.CouponPackService.Detail;
import com.shop.promotion.service.CouponPackService.ItemInput;
import com.shop.promotion.service.CouponPackService.PackInput;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** 관리자 쿠폰팩 API. 할인 정책과 같은 메뉴 권한을 쓴다. 구성 확인은 등록한 사람이 아닌 관리자만 (PM-184 A) */
@RestController
@RequestMapping("/api/admin/coupon-packs")
public class AdminCouponPackController {

    private final CouponPackService service;

    public AdminCouponPackController(CouponPackService service) { this.service = service; }

    public record PackRequest(@NotNull Long rowVer, @NotNull PackInput pack) {}

    /** @param replacePackNo 가입·첫 구매 팩에서 지금 사용 중인 팩을 바꿀 때 그 팩 번호 */
    public record StartRequest(@NotNull Long rowVer, String replacePackNo) {}

    public record StopRequest(@NotNull Long rowVer, @NotNull String reasonCd, String detail) {}

    public record ItemRequest(@NotNull Long rowVer, @NotNull ItemInput item) {}

    public record SeenRequest(@NotNull Long rowVer) {}

    public record EndRequest(@NotNull Long rowVer, @NotNull LocalDate applyEndDt) {}

    @GetMapping
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public List<Pack> list(@RequestParam(required = false) String type, @RequestParam(required = false) String useYn) { return service.list(type, useYn); }

    @GetMapping("/{packNo}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public Detail detail(@PathVariable String packNo) { return service.detail(packNo); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody PackInput body, HttpServletRequest req) {
        return service.create(p.adminUserId(), body, req.getRemoteAddr());
    }

    @PutMapping("/{packNo}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @Valid @RequestBody PackRequest body, HttpServletRequest req) {
        return service.update(p.adminUserId(), packNo, body.rowVer(), body.pack(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/start")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail start(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @Valid @RequestBody StartRequest body, HttpServletRequest req) {
        return service.start(p.adminUserId(), packNo, body.rowVer(), body.replacePackNo(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/stop")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @Valid @RequestBody StopRequest body, HttpServletRequest req) {
        return service.stop(p.adminUserId(), packNo, body.rowVer(), body.reasonCd(), body.detail(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public void delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @Valid @RequestBody SeenRequest body, HttpServletRequest req) {
        service.delete(p.adminUserId(), packNo, body.rowVer(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/items")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail addItem(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @RequestBody ItemInput body, HttpServletRequest req) {
        return service.addItem(p.adminUserId(), packNo, body, req.getRemoteAddr());
    }

    @PutMapping("/{packNo}/items/{itemId}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail updateItem(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @PathVariable long itemId, @Valid @RequestBody ItemRequest body, HttpServletRequest req) {
        return service.updateItem(p.adminUserId(), packNo, itemId, body.rowVer(), body.item(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/items/{itemId}/verify")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail verifyItem(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @PathVariable long itemId, @Valid @RequestBody SeenRequest body, HttpServletRequest req) {
        return service.verifyItem(p.adminUserId(), packNo, itemId, body.rowVer(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/items/{itemId}/shorten")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail shortenItem(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @PathVariable long itemId, @Valid @RequestBody EndRequest body, HttpServletRequest req) {
        return service.shortenItem(p.adminUserId(), packNo, itemId, body.rowVer(), body.applyEndDt(), req.getRemoteAddr());
    }

    @PostMapping("/{packNo}/items/{itemId}/stop")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail stopItem(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String packNo, @PathVariable long itemId, @Valid @RequestBody StopRequest body, HttpServletRequest req) {
        return service.stopItem(p.adminUserId(), packNo, itemId, body.rowVer(), body.reasonCd(), req.getRemoteAddr());
    }
}
