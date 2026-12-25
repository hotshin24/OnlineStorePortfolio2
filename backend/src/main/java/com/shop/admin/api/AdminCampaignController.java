package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.promotion.mapper.CampaignMapper.AdminOption;
import com.shop.promotion.mapper.CampaignMapper.Campaign;
import com.shop.promotion.service.CampaignService;
import com.shop.promotion.service.CampaignService.CampaignInput;
import com.shop.promotion.service.CampaignService.Detail;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** 관리자 캠페인 API. 할인 정책과 같은 메뉴 권한을 쓴다 */
@RestController
@RequestMapping("/api/admin/campaigns")
public class AdminCampaignController {

    private final CampaignService service;

    public AdminCampaignController(CampaignService service) { this.service = service; }

    public record UpdateRequest(@NotNull Long rowVer, @NotNull CampaignInput campaign) {}

    public record StatusRequest(@NotNull Long rowVer, @NotBlank String statusCd, String reason) {}

    /** @param rowVer 할인 정책의 행 버전 @param campaignNo 비우면 캠페인에서 뺀다 */
    public record AssignRequest(@NotBlank String policyNo, @NotNull Long rowVer, String campaignNo) {}

    @GetMapping
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public List<Campaign> list(@RequestParam(required = false) String status, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.list(status, from == null ? null : from.atStartOfDay(), to == null ? null : to.plusDays(1).atStartOfDay());
    }

    public record Options(List<AdminOption> admins) {}

    /** 화면이 고를 값: 담당 관리자 */
    @GetMapping("/options")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public Options options() { return new Options(service.adminOptions()); }

    @GetMapping("/{no}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "READ")
    public Detail detail(@PathVariable String no) { return service.detail(no); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody CampaignInput body, HttpServletRequest req) {
        return service.create(p.adminUserId(), body, req.getRemoteAddr());
    }

    @PutMapping("/{no}")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String no, @Valid @RequestBody UpdateRequest body, HttpServletRequest req) {
        return service.update(p.adminUserId(), no, body.rowVer(), body.campaign(), req.getRemoteAddr());
    }

    @PostMapping("/{no}/status")
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public Detail status(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String no, @Valid @RequestBody StatusRequest body, HttpServletRequest req) {
        return service.changeStatus(p.adminUserId(), no, body.rowVer(), body.statusCd(), body.reason(), req.getRemoteAddr());
    }

    @PostMapping("/assign")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "PRM_DISCOUNT_POLICY", action = "WRITE")
    public void assign(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody AssignRequest body, HttpServletRequest req) {
        service.assign(p.adminUserId(), body.policyNo(), body.rowVer(), body.campaignNo(), req.getRemoteAddr());
    }
}
