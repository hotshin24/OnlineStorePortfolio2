package com.shop.claim.api;

import com.shop.claim.service.ReturnRequestService;
import com.shop.claim.service.ReturnRequestService.ClaimView;
import com.shop.claim.service.ReturnRequestService.Line;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 1차 고객 반품 신청 API (클레임 CL-107~CL-116, 2026-12-20): 주문의 반품 신청 목록, 신청, 철회 */
@RestController
@RequestMapping("/api/members/orders/{orderNo}/returns")
public class MemberReturnController {
    public record ItemBody(@NotNull String orderItemNo, int qty, @NotNull String reasonCd) {}
    public record RequestBody_(@NotEmpty @Size(max = 50) List<@Valid ItemBody> items, @Size(max = 334) String reasonDetail, @jakarta.validation.constraints.Min(0) Integer freebieReturnQty) {}

    private final ReturnRequestService returns;
    private final com.shop.pickup.service.CustomerPickupQuery pickups;
    private final com.shop.pickup.service.PickupRequestService pickupRequests;

    public MemberReturnController(ReturnRequestService returns, com.shop.pickup.service.CustomerPickupQuery pickups,
                                  com.shop.pickup.service.PickupRequestService pickupRequests) {
        this.pickups = pickups;
        this.pickupRequests = pickupRequests;
        this.returns = returns;
    }

    @GetMapping
    public ReturnRequestService.ReturnsView list(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo) {
        return returns.viewForMember(Long.parseLong(jwt.getSubject()), orderNo);
    }

    @PostMapping
    public ResponseEntity<ReturnRequestService.ReturnsView> request(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @Valid @RequestBody RequestBody_ body) {
        long memberId = Long.parseLong(jwt.getSubject());
        returns.requestByMember(memberId, orderNo, body.items().stream().map(i -> new Line(i.orderItemNo(), i.qty(), i.reasonCd())).toList(), body.reasonDetail(), body.freebieReturnQty());
        return ResponseEntity.status(HttpStatus.CREATED).body(returns.viewForMember(memberId, orderNo));
    }

    /** 회수 주소 원문. 본인에게만 */
    @GetMapping("/{claimNo}/pickup-address")
    public com.shop.pickup.service.CustomerPickupQuery.Address pickupAddress(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String claimNo) {
        return pickups.address(Long.parseLong(jwt.getSubject()), orderNo, claimNo);
    }

    /** 회수 주소 바꾸기. 택배사에 접수했으면 409 PICKUP_STATE_CONFLICT, 읽은 뒤 바뀌었으면 409 ROW_VERSION_CONFLICT */
    @PutMapping("/{claimNo}/pickup-address")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePickupAddress(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String claimNo,
                                    @RequestBody com.shop.pickup.service.CustomerPickupQuery.Address in) {
        if (in.rowVersion() == null) throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.INVALID_REQUEST, "읽은 회수 주소의 rowVersion이 필요합니다.");
        pickupRequests.changeSender(pickups.requestId(Long.parseLong(jwt.getSubject()), orderNo, claimNo), new com.shop.pickup.service.PickupRequestService.Sender(in.recipientNm(), in.recipientPhone(),
                in.postalCode(), in.roadAddr(), in.lotNumberAddr(), in.legalDongCd(), in.detailAddress(), in.deliveryPlaceCd(), in.deliveryRequest()), in.rowVersion());
    }

    @PostMapping("/{claimNo}/withdraw")
    public ReturnRequestService.ReturnsView withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String claimNo) {
        long memberId = Long.parseLong(jwt.getSubject());
        returns.withdrawByMember(memberId, orderNo, claimNo);
        return returns.viewForMember(memberId, orderNo);
    }
}
