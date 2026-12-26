package com.shop.order.service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 회원 주문 생성 요청 (IM-44 B). 쿠폰은 회원 쿠폰 번호로 고른다(상품마다 상품 쿠폰 한 장, 주문에 장바구니 쿠폰과 배송비 쿠폰 한 장씩, OC-153 A). 적립금·예치금 칸은 아직 없다.
 * expectedPaymentAmt는 화면에 보인 결제 금액이고, 서버 계산과 다르면 주문을 만들지 않는다 (IM-50 A).
 *
 * @param orderEntryPath  CART, BUY_NOW (주문 진입 경로)
 * @param osCd            기기 운영체제 (IOS, ANDROID, WINDOWS, MACOS, OTHER), 모르면 비움
 * @param appliedTermsVer 결제 전 확인 화면에 보여 준 이용약관 버전 (OC-120 A)
 */
public record OrderCreateRequest(
        @NotBlank @Pattern(regexp = "CART|BUY_NOW") String orderEntryPath,
        @Pattern(regexp = "IOS|ANDROID|WINDOWS|MACOS|OTHER") String osCd,
        @NotEmpty @Size(max = 50) List<@Valid Line> items,
        @NotNull @Min(1) Long expectedPaymentAmt,
        @NotNull @Valid Address address,
        @NotBlank @Size(max = 20) String appliedTermsVer,
        Long deliveryAddressId,
        Boolean saveAddress,
        Boolean makeDefaultAddress,
        Long cartMemberCouponId,
        Long deliveryFeeMemberCouponId,
        /* 쓸 적립금. 비우면 0 */ @Min(0) Long pointUseAmt,
        /* 고른 결제 수단 (PYC-255 A). 비우면 결제 수단 할인 없이 */ @Valid com.shop.order.discount.PaymentChoice payment) {

    /** 결제 수단을 고르지 않은 주문 */
    public OrderCreateRequest(String orderEntryPath, String osCd, List<Line> items, Long expectedPaymentAmt, Address address, String appliedTermsVer,
                              Long deliveryAddressId, Boolean saveAddress, Boolean makeDefaultAddress, Long cartMemberCouponId, Long deliveryFeeMemberCouponId, Long pointUseAmt) {
        this(orderEntryPath, osCd, items, expectedPaymentAmt, address, appliedTermsVer, deliveryAddressId, saveAddress, makeDefaultAddress, cartMemberCouponId, deliveryFeeMemberCouponId, pointUseAmt, null);
    }

    /** 적립금을 쓰지 않는 주문 */
    public OrderCreateRequest(String orderEntryPath, String osCd, List<Line> items, Long expectedPaymentAmt, Address address, String appliedTermsVer,
                              Long deliveryAddressId, Boolean saveAddress, Boolean makeDefaultAddress, Long cartMemberCouponId, Long deliveryFeeMemberCouponId) {
        this(orderEntryPath, osCd, items, expectedPaymentAmt, address, appliedTermsVer, deliveryAddressId, saveAddress, makeDefaultAddress, cartMemberCouponId, deliveryFeeMemberCouponId, null);
    }

    /** 쿠폰을 고르지 않은 주문 */
    public OrderCreateRequest(String orderEntryPath, String osCd, List<Line> items, Long expectedPaymentAmt, Address address, String appliedTermsVer,
                              Long deliveryAddressId, Boolean saveAddress, Boolean makeDefaultAddress) {
        this(orderEntryPath, osCd, items, expectedPaymentAmt, address, appliedTermsVer, deliveryAddressId, saveAddress, makeDefaultAddress, null, null, null);
    }

    /** 주소록을 쓰지 않는 주문 (시험·데모·기존 호출) */
    public OrderCreateRequest(String orderEntryPath, String osCd, List<Line> items, Long expectedPaymentAmt, Address address, String appliedTermsVer) {
        this(orderEntryPath, osCd, items, expectedPaymentAmt, address, appliedTermsVer, null, null, null);
    }

    /** @param memberCouponId 이 상품에 쓸 상품 쿠폰 */
    public record Line(@NotNull Long skuId, @NotNull @Min(1) @Max(99) Integer qty, Long memberCouponId) {
        public Line(Long skuId, Integer qty) { this(skuId, qty, null); }
    }

    /**
     * 배송지 전체를 요청 본문으로 받는다 (IM-47 A). 주소록에서 고른 배송지면 deliveryAddressId(최근 사용 일시만 고침),
     * 새 주소를 주소록에 저장하려면 saveAddress = true (회원 배송지 1차 C-311 A, 구현 IM-956 A)
     */
    public record Address(
            @NotBlank @Size(max = 50) String recipientNm,
            @NotBlank @Pattern(regexp = "[0-9-]{9,20}") String recipientPhone,
            @NotBlank @Pattern(regexp = "[0-9]{5}") String postalCode,
            @NotBlank @Size(max = 100) String roadAddr,
            @Size(max = 100) String lotNumberAddr,
            @NotBlank @Size(max = 200) String detailAddress,
            @Pattern(regexp = "DOOR|SECURITY_OFFICE|PARCEL_LOCKER|IN_PERSON|OTHER") String deliveryPlaceCd,
            @Pattern(regexp = "PASSWORD|CALL_SECURITY|FREE_ACCESS|OTHER") String entranceAccessMethodCd,
            @Size(max = 100) String entranceAccess,
            @Size(max = 300) String deliveryRequest,
            @Pattern(regexp = "[0-9]{10}") String legalDongCd) {
    }
}
