package com.shop.order.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.member.domain.OrderMemberSnapshot;
import com.shop.member.service.MemberOrderSupport;
import com.shop.order.OrderPolicy;
import com.shop.order.discount.DiscountResolver.Resolved;
import com.shop.order.discount.OrderCoupons;
import com.shop.order.discount.EmployeeDiscount;
import com.shop.order.discount.EmployeeLimits;
import com.shop.order.discount.OrderPoints;
import com.shop.order.discount.OrderDiscountService;
import com.shop.order.discount.PaymentChoice;
import com.shop.order.discount.OrderDiscounts;
import com.shop.order.domain.*;
import com.shop.order.mapper.OrderMapper;
import com.shop.product.domain.OrderableSku;
import com.shop.product.service.ProductOrderService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 회원 주문 생성 (IM-44 B~IM-52 A). 한 트랜잭션에서
 * ① 회원 행 잠금(OC-268 A) ② 요청 키 중복 판정(OC-66 B, IM-51 A) ③ 상품 판매 조건(OC-327 A) ④ 구매 대상·한도(8-1 A, OC-333 A)
 * ⑤ 금액 계산·화면 금액 대조(IM-45 A, IM-48 A, IM-50 A) ⑥ 주문 행 6개 테이블 INSERT ⑦ 재고 예약을 맨 마지막(8-2 A)에 한다.
 * 재고가 모자라면 OUT_OF_STOCK으로 전체를 되돌린다.
 */
@Service
public class OrderCreateService {

    /** 주문번호 무작위 부분 글자 (헷갈리는 0·1·I·L·O 제외, ORD_ORDER CK 형식) */
    private static final char[] ORDER_NO_CHARS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();
    private static final int ORDER_NO_RETRY = 5;
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;
    private static final java.util.regex.Pattern REQUEST_KEY = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{8,64}");

    private final OrderMapper mapper;
    private final MemberOrderSupport members;
    private final ProductOrderService products;
    @org.springframework.beans.factory.annotation.Autowired
    private com.shop.freebie.FreebieAwardService freebies;
    private final StockCommitmentService stock;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final OrderPolicy props;
    private final Clock clock;
    private final com.shop.member.service.MemberAddressService addresses;
    private final SecureRandom random = new SecureRandom();
    private final org.springframework.transaction.support.TransactionTemplate tx;
    private final com.shop.delivery.service.DeliveryAreas areas;
    private final OrderDiscountService discounts;
    private final OrderCoupons coupons;
    private final OrderPoints points;
    private final EmployeeLimits employees;

    public OrderCreateService(OrderMapper mapper, MemberOrderSupport members, ProductOrderService products,
                              StockCommitmentService stock, FieldCipher cipher, Hasher hasher, OrderPolicy props, Clock clock,
                              com.shop.member.service.MemberAddressService addresses, org.springframework.transaction.PlatformTransactionManager tm,
                              com.shop.delivery.service.DeliveryAreas areas, OrderDiscountService discounts, OrderCoupons coupons, OrderPoints points, EmployeeLimits employees) {
        this.employees = employees;
        this.points = points;
        this.areas = areas;
        this.discounts = discounts;
        this.coupons = coupons;
        this.tx = new org.springframework.transaction.support.TransactionTemplate(tm);
        this.mapper = mapper;
        this.members = members;
        this.products = products;
        this.stock = stock;
        this.cipher = cipher;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
        this.addresses = addresses;
    }

    /** 만든 주문(created=true) 또는 같은 요청 키로 이미 만든 주문(created=false)의 주문번호 */
    public record Result(String orderNo, boolean created, String freebieNotice) {
        public Result(String orderNo, boolean created) { this(orderNo, created, null); }
    }

    /**
     * 트랜잭션은 안에서 연다: 교착·잠금 대기 초과면 트랜잭션 전체를 다시 실행한다 (구현 IM-973 A). 같은 요청 키라 다시 실행해도 주문은 하나.
     * 호출자가 이미 트랜잭션 안이면 거기에 합류하고 다시 시도하지 않는다.
     */
    public Result create(long memberId, SalesChannel channel, String requestKey, String requestIp, OrderCreateRequest req) {
        if (requestKey == null || !REQUEST_KEY.matcher(requestKey).matches())
            throw new BusinessException(ErrorCode.ORDER_REQUEST_KEY_REQUIRED, "주문 요청 키 헤더 Idempotency-Key(영문·숫자·-·_ 8~64자)가 필요합니다.");
        Set<Long> seen = new HashSet<>();
        for (OrderCreateRequest.Line l : req.items())
            if (!seen.add(l.skuId())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 상품을 두 줄로 담을 수 없습니다. SKU " + l.skuId());

        return com.shop.common.persistence.LockConflictRetry.run("주문 생성", () -> tx.execute(st -> ActorContext.callAs(Actor.member(memberId), () -> {
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            LocalDate today = now.toLocalDate();

            // ① 회원 행 잠금: 같은 회원의 동시 주문·한도 판정·같은 키 재요청이 여기서 줄을 선다
            OrderMemberSnapshot m = members.lockForOrder(memberId, today);

            // ② 요청 키: 같은 회원·같은 내용이면 기존 주문, 내용이 다르거나 다른 회원 키면 거부
            byte[] contentHash = contentHash(req);
            OrderKey existing = mapper.findByRequestKey(requestKey);
            if (existing != null) {
                if (Objects.equals(existing.memberId, memberId) && Arrays.equals(existing.orderRequestContentHash, contentHash))
                    return new Result(existing.orderNo, false);
                throw keyReused();
            }
            var ad = req.address();
            areas.requireDeliverable(ad.postalCode(), ad.roadAddr(), ad.lotNumberAddr(), ad.legalDongCd());   // 같은 키의 기존 주문은 위에서 그대로 돌려준다 (구현 IM-993)

            // ③ 상품 판매 조건 (보이는지, 판매 중, 가격 행, 고시 버전, 예약 판매 아님)
            List<Long> skuIds = req.items().stream().map(OrderCreateRequest.Line::skuId).toList();
            List<OrderableSku> skus = products.requireOrderable(channel, skuIds, now);
            Map<Long, Integer> qtyBySku = req.items().stream()
                    .collect(Collectors.toMap(OrderCreateRequest.Line::skuId, OrderCreateRequest.Line::qty, (a, b) -> a, LinkedHashMap::new));

            // ④ 구매 대상·한도
            checkTargetAndLimits(m, skus, qtyBySku, today);

            // ⑤ 금액
            OrderDiscountService.Selection sel = selection(req.items(), req.cartMemberCouponId(), req.deliveryFeeMemberCouponId());
            EmployeeLimits.State employee = employees.open(memberId, now, true);   // 회원 → 한도 → 할인 정책 → 쿠폰
            OrderDiscountService.Prepared discount = discounts.prepare(m, skus, sel, now, true, employee);
            Amounts a = computeAmounts(m, skus, qtyBySku, discount.pay(req.payment()), req.pointUseAmt(), employee);
            // 고른 쿠폰을 하나라도 못 쓰면 주문하지 않는다. 고객이 할인된 줄 알고 결제하는 일을 막는다
            if (!discount.unused().isEmpty())
                throw new BusinessException(ErrorCode.COUPON_NOT_USABLE, "쓸 수 없는 쿠폰이 있습니다. 쿠폰을 다시 고르세요.", Map.of("unusedCoupons", discount.unused()));
            requireMinPayment(a.paymentAmt);
            if (a.paymentAmt != req.expectedPaymentAmt())
                throw new BusinessException(ErrorCode.ORDER_AMOUNT_CHANGED, "주문 금액이 바뀌었습니다. 다시 확인한 뒤 주문하세요.",
                        Map.of("paymentAmt", a.paymentAmt));

            // ⑥ 행 INSERT
            OrderRow order = orderRow(m, channel, requestKey, contentHash, req, skus, a, now);
            var giftPlan = freebies == null ? null : freebies.prepare(m, skus, a.items.stream().collect(Collectors.toMap(i -> i.sku.skuId, i -> i.itemPaymentAmt + i.pointUsedAmt)), now);
            insertWithOrderNo(order, now);
            coupons.reserve(memberId, order.orderId, sel.all(), discount.used(), now);   // 회원 → 주문 → 쿠폰 → 재고. 주문 상품이 쿠폰을 FK로 가리키기 전에
            OrderPoints.Split point = points.reserve(memberId, order.orderId, a.items.stream().mapToLong(ItemAmounts::pointUsedAmt).toArray());   // 회원은 이미 배타로 잡았다
            mapper.insertOrderDetail(detailRow(order.orderId, req, requestIp, now));
            employees.reserve(employee, a.employeeDiscountAmt);
            mapper.insertMemberOrderDetail(memberDetailRow(order.orderId, m, a, employee));
            PaymentChoice condition = discount.appliedCondition();   // 결제 수단 할인을 준 주문만 조건을 적는다 (OC-392 B, PYC-254 A)
            if (condition != null) mapper.insertPaymentCondition(order.orderId, condition, new com.shop.common.persistence.Audited() {});
            List<StockCommitmentService.ReserveLine> reserve = new ArrayList<>();
            int sn = 0;
            for (ItemAmounts ia : a.items) {
                sn++;
                OrderItemRow item = itemRow(order, sn, ia);
                mapper.insertOrderItem(item);
                OrderItemDetailRow d = new OrderItemDetailRow();
                d.orderItemId = item.orderItemId;
                d.orderQty = ia.qty;
                d.itemGradeDiscountAmt = ia.gradeDiscountAmt;
                d.itemEmployeeDiscountAmt = ia.employeeDiscountAmt;
                d.employeeAnnualDiscountLimitId = ia.employeeDiscountAmt > 0 ? employee.limitId() : null;
                d.productDiscountPolicyId = ia.discountPolicyId;
                d.itemPromotionDiscountAmt = ia.promotionDiscountAmt;
                d.productMemberCouponId = ia.productCouponAmt > 0 ? sel.productCouponBySku().get(ia.sku.skuId) : null;
                d.itemProductCouponDiscountAmt = ia.productCouponAmt;
                d.cartMemberCouponId = ia.cartCouponAmt > 0 ? sel.cartCouponId() : null;
                d.itemCartCouponDiscountAmt = ia.cartCouponAmt;
                d.paymentMethodDiscountPolicyId = ia.paymentMethodAmt > 0 ? a.paymentMethodPolicyId : null;
                d.itemPaymentMethodDiscountAmt = ia.paymentMethodAmt;
                d.itemPurchasePointUsedAmt = point.purchase()[sn - 1];
                d.itemOtherPointUsedAmt = point.other()[sn - 1];
                d.pointEarnRt = ia.pointRt;
                d.expectedPointEarnAmt = ia.expectedPointEarnAmt;
                mapper.insertOrderItemDetail(d);
                OrderItemStatusHistRow h = new OrderItemStatusHistRow();
                h.orderItemId = item.orderItemId;
                h.afterOrderItemRowVer = d.rowVer;
                h.afterStatusCd = "PAYMENT_PENDING";
                h.statusChangeReasonCd = "ORDER_CREATED";
                h.statusChangedAt = now;
                mapper.insertStatusHist(h);
                reserve.add(new StockCommitmentService.ReserveLine(item.orderItemId, ia.sku.skuId, ia.qty));
            }

            // ⑥-2 주소록 (구현 IM-956 A): 고른 배송지의 최근 사용 일시, 새 주소 저장. 회원 행을 잡은 뒤라 회원 상세 행 잠금이 그 뒤에 온다
            if (req.deliveryAddressId() != null || Boolean.TRUE.equals(req.saveAddress()))
                addresses.useForOrder(memberId, req.deliveryAddressId(), Boolean.TRUE.equals(req.saveAddress()), addressInput(req), now);

            // ⑦ 재고 예약은 마지막 (8-2 A). 품절이면 예외로 주문 전체가 되돌아간다
            stock.reserve(reserve);
            String giftNotice = freebies == null ? null : freebies.reserve(giftPlan, order.orderId, now);
            return new Result(order.orderNo, true, giftNotice);
        })));
    }

    // ---------------------------------------------------------------- 금액 미리 보기 (구현 IM-490 A)

    /** 주문서 금액 미리 보기 요청: 주문 생성과 같은 진입 경로·줄 (결제 금액 없음). 우편번호는 고른 뒤에만 보내며, 보내면 배송할 수 있는 지역인지 본다 (구현 IM-993) */
    public record QuoteRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Pattern(regexp = "CART|BUY_NOW") String orderEntryPath,
                               @jakarta.validation.constraints.NotEmpty @jakarta.validation.constraints.Size(max = 50)
                               @jakarta.validation.Valid List<OrderCreateRequest.Line> items,
                               @jakarta.validation.constraints.Pattern(regexp = "[0-9]{5}") String postalCode,
                               Long cartMemberCouponId, Long deliveryFeeMemberCouponId, @jakarta.validation.constraints.Min(0) Long pointUseAmt,
                               /* 고른 결제 수단. 아직 고르지 않았으면 비움 */ @jakarta.validation.Valid PaymentChoice payment) {
        public QuoteRequest(String orderEntryPath, List<OrderCreateRequest.Line> items, String postalCode, Long cartMemberCouponId, Long deliveryFeeMemberCouponId, Long pointUseAmt) { this(orderEntryPath, items, postalCode, cartMemberCouponId, deliveryFeeMemberCouponId, pointUseAmt, null); }
        public QuoteRequest(String orderEntryPath, List<OrderCreateRequest.Line> items, String postalCode, Long cartMemberCouponId, Long deliveryFeeMemberCouponId) { this(orderEntryPath, items, postalCode, cartMemberCouponId, deliveryFeeMemberCouponId, null); }
        public QuoteRequest(String orderEntryPath, List<OrderCreateRequest.Line> items) { this(orderEntryPath, items, null); }
        public QuoteRequest(String orderEntryPath, List<OrderCreateRequest.Line> items, String postalCode) { this(orderEntryPath, items, postalCode, null, null); }
    }

    /** 줄별 금액과 합계. unusedCoupons는 고른 쿠폰 가운데 쓰지 못한 것과 까닭이고, 비어 있지 않으면 주문이 거절된다. paymentAmt를 주문 생성의 expectedPaymentAmt로, appliedTermsVer를 그대로 보낸다 */
    public record Quote(List<QuoteLine> lines, long productTotalAmt, long gradeDiscountAmt, long baseDeliveryFeeAmt,
                        long deliveryFeeDiscountAmt, String deliveryFeeDiscountReasonCd, long deliveryFeeAmt, long paymentAmt,
                        @com.fasterxml.jackson.annotation.JsonProperty("expectedPointAmt") long expectedPointEarnAmt, Long freeDeliveryThresholdAmt, String appliedTermsVer,
                        long promotionDiscountAmt, long couponDiscountAmt,
                        Map<Long, com.shop.order.discount.DiscountResolver.Unused> unusedCoupons, List<OrderDiscountService.AvailableCoupon> availableCoupons,
                        /* 이 주문에 쓰는 적립금, 지금 가장 많이 쓸 수 있는 금액. 기능이 꺼져 있으면 0 */ long pointUsedAmt, long maxPointUseAmt,
                        /* 임직원 할인과 결과(APPLIED, LIMIT_PARTIAL, LIMIT_EXHAUSTED, ITEMS_EXCLUDED), 이 주문을 하기 전에 남은 한도. 임직원이 아니면 0, null, null */
                        long employeeDiscountAmt, String employeeDiscountResultCd, Long employeeLimitLeftAmt,
                        /* 고른 수단으로 받은 결제 수단 할인 (promotionDiscountAmt에 이미 들어 있다)과 그 이름 */ long paymentMethodDiscountAmt, String paymentMethodDiscountNm,
                        /* 이 상품들에 열린 결제 수단 할인을 조건마다 하나씩 */ List<PaymentOffer> paymentOffers,
                        /* 지금보다 덜 내는 다른 수단 가운데 가장 적게 내는 것. 없으면 null. 알려 주기만 하고 바꾸지 않는다 (PYC-255 A) */ BetterPayment betterPayment) {}

    /** @param paymentAmt 이 수단을 고르면 낼 금액. 지금 고른 쿠폰과 적립금으로는 셈할 수 없으면 null @param shortAmt 최소 구매 금액까지 모자란 금액 */
    public record PaymentOffer(PaymentChoice condition, String name, com.shop.promotion.service.CouponWalletService.Benefit benefit, long minPurchaseAmt, String stateCd, long shortAmt, Long paymentAmt) {}

    public record BetterPayment(PaymentChoice condition, String name, long paymentAmt, long saveAmt) {}

    public record QuoteLine(long skuId, int qty, long unitPriceAmt, long productAmt, long gradeDiscountAmt, long itemPaymentAmt,
                            long promotionDiscountAmt, String promotionNm, long productCouponDiscountAmt, long cartCouponDiscountAmt, long pointUsedAmt, long employeeDiscountAmt, long paymentMethodDiscountAmt) {}

    /**
     * 주문 생성의 ①회원 확인 ③판매 조건 ④구매 대상·한도 ⑤금액을 저장 없이 한다 (구현 IM-490 A, 화면 금액 = 서버 금액, IM-50 A).
     * 회원 행 잠금은 생성과 같은 순서로 잡았다 트랜잭션 끝에 푼다. 재고는 보지 않는다(품절은 생성 때 OUT_OF_STOCK).
     */
    @Transactional
    public Quote quote(long memberId, SalesChannel channel, QuoteRequest req) {
        Set<Long> seen = new HashSet<>();
        for (OrderCreateRequest.Line l : req.items())
            if (!seen.add(l.skuId())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 상품을 두 줄로 담을 수 없습니다. SKU " + l.skuId());
        if (req.postalCode() != null) areas.requireDeliverable(req.postalCode());
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDate today = now.toLocalDate();
        OrderMemberSnapshot m = members.lockForOrder(memberId, today);
        List<Long> skuIds = req.items().stream().map(OrderCreateRequest.Line::skuId).toList();
        List<OrderableSku> skus = products.requireOrderable(channel, skuIds, now);
        Map<Long, Integer> qtyBySku = req.items().stream()
                .collect(Collectors.toMap(OrderCreateRequest.Line::skuId, OrderCreateRequest.Line::qty, (x, y) -> x, LinkedHashMap::new));
        checkTargetAndLimits(m, skus, qtyBySku, today);
        EmployeeLimits.State employee = employees.open(memberId, now, false);
        OrderDiscountService.Prepared discount = discounts.prepare(m, skus, selection(req.items(), req.cartMemberCouponId(), req.deliveryFeeMemberCouponId()), now, false, employee);
        List<PaymentOffer> offers = paymentOffers(m, skus, qtyBySku, discount, req.pointUseAmt(), employee);
        Amounts a = computeAmounts(m, skus, qtyBySku, discount.pay(req.payment()), req.pointUseAmt(), employee);   // 고른 수단은 마지막에 셈한다. 준비한 것에는 마지막 결과가 남는다
        requireMinPayment(a.paymentAmt);
        BetterPayment better = offers.stream().filter(o -> o.paymentAmt != null && o.paymentAmt < a.paymentAmt && o.paymentAmt >= props.minPaymentAmount()).min(java.util.Comparator.comparing(PaymentOffer::paymentAmt))
                .map(o -> new BetterPayment(o.condition, o.name, o.paymentAmt, a.paymentAmt - o.paymentAmt)).orElse(null);
        List<QuoteLine> lines = a.items.stream()
                .map(i -> new QuoteLine(i.sku().skuId, i.qty(), i.unitPriceAmt(), i.productAmt(), i.gradeDiscountAmt(), i.itemPaymentAmt(),
                        i.promotionDiscountAmt(), discount.name(i.discountPolicyId()), i.productCouponAmt(), i.cartCouponAmt(), i.pointUsedAmt(), i.employeeDiscountAmt(), i.paymentMethodAmt())).toList();
        return new Quote(lines, a.productTotalAmt, a.gradeDiscountAmt, a.baseDeliveryFeeAmt, a.deliveryFeeDiscountAmt,
                a.deliveryFeeDiscountReasonCd, a.baseDeliveryFeeAmt - a.deliveryFeeDiscountAmt, a.paymentAmt, a.expectedPointTotal,
                a.freeDeliveryThresholdAmt, members.termsOfServiceVersion(), a.promotionDiscountAmt, a.couponDiscountAmt, discount.unused(), discounts.available(m, skus, now, employee.employee()),
                a.pointUsedAmt, points.max(memberId, a.productTotalAmt - a.gradeDiscountAmt - a.employeeDiscountAmt - a.promotionDiscountAmt - a.couponDiscountAmt, a.paymentAmt + a.pointUsedAmt, props.minPaymentAmount()),
                a.employeeDiscountAmt, a.employeeDiscountResultCd, employee.employee() ? (Long) Math.max(0, employee.leftAmt()) : null,
                a.paymentMethodDiscountAmt, discount.name(a.paymentMethodPolicyId), offers, better);
    }

    /** 결제 수단 할인마다 그 수단을 골랐을 때의 결과. 주문 생성과 같은 셈을 조건마다 한 번씩 한다 */
    private List<PaymentOffer> paymentOffers(OrderMemberSnapshot m, List<OrderableSku> skus, Map<Long, Integer> qtyBySku, OrderDiscountService.Prepared discount, Long pointUseAmt, EmployeeLimits.State employee) {
        List<PaymentOffer> out = new ArrayList<>();
        for (PaymentChoice c : discount.paymentConditions()) {
            Long amt = null;
            try {
                amt = computeAmounts(m, skus, qtyBySku, discount.pay(c), pointUseAmt, employee).paymentAmt;
            } catch (BusinessException e) {
                if (e.code() != ErrorCode.POINT_USE_LIMIT) throw e;   // 더 깎이면 쓰겠다고 적은 적립금이 남는 상품 금액을 넘을 수 있다
            }
            OrderDiscountService.OfferResult r = discount.paymentOffer();
            out.add(new PaymentOffer(c, r.name(), r.benefit(), r.minPurchaseAmt(), r.state().name(), r.shortAmt(), amt));
        }
        return out;
    }

    /** 최소 결제 금액 (주문 3-8 C, CM-43 A, 구현 IM-854 B): 주문 생성과 금액 미리 보기에서 같은 오류로 거절 */
    private void requireMinPayment(long paymentAmt) {
        long min = props.minPaymentAmount();
        if (paymentAmt < min)
            throw new BusinessException(ErrorCode.ORDER_AMOUNT_BELOW_MIN, String.format("결제 금액이 %,d원보다 작아 주문할 수 없습니다.", min),
                    Map.of("paymentAmt", paymentAmt, "minPaymentAmt", min));
    }

    // ---------------------------------------------------------------- 구매 대상·한도

    private void checkTargetAndLimits(OrderMemberSnapshot m, List<OrderableSku> skus, Map<Long, Integer> qtyBySku, LocalDate today) {
        Map<Long, Integer> styleQty = new LinkedHashMap<>();
        Map<Long, OrderableSku> styleOf = new LinkedHashMap<>();
        for (OrderableSku k : skus) {
            int q = qtyBySku.get(k.skuId);
            if (k.skuPerOrderLimitQty != null && q > k.skuPerOrderLimitQty)
                throw limit(k, "이 사이즈는 한 번에 " + k.skuPerOrderLimitQty + "개까지 살 수 있습니다.");
            styleQty.merge(k.styleId, q, Integer::sum);
            styleOf.putIfAbsent(k.styleId, k);
        }
        for (OrderableSku k : styleOf.values()) {
            // 임직원 전용은 회원 자격(2차) 전이라 받지 않는다
            if ("EMPLOYEE".equals(k.purchaseTargetCd))
                throw new BusinessException(ErrorCode.PURCHASE_NOT_ALLOWED, "임직원 전용 상품입니다. " + k.styleNo);
            if (k.minPurchaseGradeCd != null) {
                Integer need = members.gradeOrderSn(k.minPurchaseGradeCd, today);
                if (need == null || m.gradeOrderSn < need)
                    throw new BusinessException(ErrorCode.PURCHASE_NOT_ALLOWED, "구매할 수 있는 등급이 아닙니다. " + k.styleNo);
            }
            int q = styleQty.get(k.styleId);
            if (k.perOrderLimitQty != null && q > k.perOrderLimitQty)
                throw limit(k, "한 번에 " + k.perOrderLimitQty + "개까지 살 수 있습니다.");
        }
        List<Long> dailyStyles = styleOf.values().stream().filter(k -> k.dailyLimitQty != null).map(k -> k.styleId).toList();
        if (!dailyStyles.isEmpty()) {
            Map<Long, Long> bought = sum(mapper.sumMemberStyleQty(m.memberId, dailyStyles, today.atStartOfDay()));
            for (Long id : dailyStyles) {
                OrderableSku k = styleOf.get(id);
                if (bought.getOrDefault(id, 0L) + styleQty.get(id) > k.dailyLimitQty)
                    throw limit(k, "하루에 " + k.dailyLimitQty + "개까지 살 수 있습니다.");
            }
        }
        List<Long> totalStyles = styleOf.values().stream().filter(k -> k.perMemberTotalLimitQty != null).map(k -> k.styleId).toList();
        if (!totalStyles.isEmpty()) {
            Map<Long, Long> bought = sum(mapper.sumMemberStyleQty(m.memberId, totalStyles, null));
            for (Long id : totalStyles) {
                OrderableSku k = styleOf.get(id);
                if (bought.getOrDefault(id, 0L) + styleQty.get(id) > k.perMemberTotalLimitQty)
                    throw limit(k, "1인당 " + k.perMemberTotalLimitQty + "개까지 살 수 있습니다.");
            }
        }
    }

    private static Map<Long, Long> sum(List<Map<String, Object>> rows) {
        Map<Long, Long> out = new HashMap<>();
        for (Map<String, Object> r : rows)
            out.put(((Number) r.get("STYLE_ID")).longValue(), ((Number) r.get("QTY")).longValue());
        return out;
    }

    private static BusinessException limit(OrderableSku k, String message) {
        return new BusinessException(ErrorCode.PURCHASE_LIMIT_EXCEEDED, message + " " + k.styleNo);
    }

    // ---------------------------------------------------------------- 금액

    record ItemAmounts(OrderableSku sku, int qty, long unitPriceAmt, long productAmt, long gradeDiscountAmt, long itemPaymentAmt,
                       BigDecimal pointRt, long expectedPointEarnAmt, Long discountPolicyId, long promotionDiscountAmt, long productCouponAmt, long cartCouponAmt, long pointUsedAmt, long employeeDiscountAmt, long paymentMethodAmt) {}

    private static OrderDiscountService.Selection selection(List<OrderCreateRequest.Line> items, Long cartCouponId, Long deliveryCouponId) {
        Map<Long, Long> bySku = new LinkedHashMap<>();
        items.stream().filter(l -> l.memberCouponId() != null).forEach(l -> bySku.put(l.skuId(), l.memberCouponId()));
        return new OrderDiscountService.Selection(bySku, cartCouponId, deliveryCouponId);
    }

    static final class Amounts {
        List<ItemAmounts> items = new ArrayList<>();
        long productTotalAmt, gradeDiscountAmt, gradeDiscountBaseAmt, gradePointEarnBaseAmt, expectedPointTotal;
        long baseDeliveryFeeAmt, deliveryFeeDiscountAmt, paymentAmt, pgTaxableAmt, pgTaxExemptAmt, pgVatAmt;
        String deliveryFeeDiscountReasonCd, gradeDiscountResultCd, gradePointEarnResultCd;
        Long freeDeliveryThresholdAmt, deliveryCouponId;
        long promotionDiscountAmt, couponDiscountAmt, pointUsedAmt, employeeDiscountAmt, paymentMethodDiscountAmt;   // 프로모션 할인에는 결제 수단 할인이 들어 있다 (OC-392 B)
        Long paymentMethodPolicyId;
        String employeeDiscountResultCd;
    }

    /**
     * 등급 할인은 상품 금액 × 할인율의 원 단위 버림(6-5 A, 상품별), 등급 할인 제외 상품은 0.
     * 즉시 할인과 쿠폰은 할인 준비(OrderDiscountService)가 고르고 나눈다. 등급 할인과 함께 못 쓰는 정책이 더 유리하면 그 상품의 등급 할인이 0이 되고 대상 금액에서도 빠진다 (PM-25 A).
     * 임직원이면 상품마다 등급 할인과 임직원 할인 가운데 큰 쪽 하나만 준다 (PM-206 A, EmployeeDiscount).
     * 적립 예정은 할인 뒤 상품 결제 금액 × 적립률 버림, 적립 제외 상품은 적립률 0.
     * 배송비는 기본 배송비, 등급 무료배송이면 전액 할인(GRADE_BENEFIT), 아니면 (상품 금액 − 상품 할인) ≥ 무료배송 기준이면 전액 할인(FREE_THRESHOLD),
     * 도서산간 추가 배송비는 1차 0 (IM-48 A). 과세 금액에는 배송비를 넣는다(과세 용역).
     */
    Amounts computeAmounts(OrderMemberSnapshot m, List<OrderableSku> skus, Map<Long, Integer> qtyBySku, OrderDiscountService.Prepared discount, Long pointUseAmt, EmployeeLimits.State employee) {
        Amounts a = new Amounts();
        BigDecimal discountRt = nz(m.discountRt), pointRt = nz(m.pointEarnRt);
        int excludedDiscount = 0;
        int n = skus.size();
        boolean[] excluded = new boolean[n];
        long[] unit = new long[n], sale = new long[n], grade = new long[n];
        for (int i = 0; i < n; i++) {
            OrderableSku k = skus.get(i);
            unit[i] = k.salePriceAmt.longValueExact() + k.extraPriceAmt.longValueExact();
            sale[i] = unit[i] * qtyBySku.get(k.skuId);
            excluded[i] = "Y".equals(k.employeeDiscountExcludedYn);
            if (!"Y".equals(k.gradeDiscountExcludedYn)) grade[i] = pct(sale[i], discountRt);
        }
        int[] qty = skus.stream().mapToInt(k -> qtyBySku.get(k.skuId)).toArray();
        long[] full = employee.employee() ? EmployeeDiscount.full(sale, excluded, employee.rate()) : new long[n];
        EmployeeDiscount.Plan plan = EmployeeDiscount.best(sale, grade, full, employee.leftAmt(), (amts, emp) -> discount.items(sale, qty, amts, emp));
        Resolved r = plan.resolved();
        a.employeeDiscountResultCd = employee.resultCd(plan, full);
        a.paymentMethodPolicyId = r.paymentPolicyId();
        // 적립금은 할인을 모두 뺀 상품 금액에서 쓴다. 무료배송 기준에는 넣지 않는다 (OC-97 A)
        long[] before = new long[n];
        for (int i = 0; i < n; i++) before[i] = sale[i] - r.amounts().lines().get(i).total();
        long[] point = points.share(pointUseAmt, sale, before);
        for (int i = 0; i < n; i++) {
            OrderableSku k = skus.get(i);
            OrderDiscounts.LineResult x = r.amounts().lines().get(i);
            long gradeAmt = plan.employee()[i] ? 0 : x.gradeAmt(), employeeAmt = x.gradeAmt() - gradeAmt;
            if ("Y".equals(k.gradeDiscountExcludedYn) || gradeAmt < grade[i] || employeeAmt > 0) excludedDiscount++;
            else a.gradeDiscountBaseAmt += sale[i];
            long pay = before[i] - point[i];
            BigDecimal itemPointRt = "Y".equals(k.pointEarnExcludedYn) ? BigDecimal.ZERO : pointRt;
            long earn = pct(pay, itemPointRt);
            if (!"Y".equals(k.pointEarnExcludedYn)) a.gradePointEarnBaseAmt += pay;
            a.items.add(new ItemAmounts(k, qtyBySku.get(k.skuId), unit[i], sale[i], gradeAmt, pay, itemPointRt.setScale(2, RoundingMode.UNNECESSARY), earn,
                    r.instantPolicyId().get(i), x.promotionAmt(), x.couponAmt(), x.cartCouponAmt(), point[i], employeeAmt, x.paymentMethodAmt()));
            a.employeeDiscountAmt += employeeAmt;
            a.pointUsedAmt += point[i];
            a.productTotalAmt += sale[i];
            a.gradeDiscountAmt += gradeAmt;
            a.promotionDiscountAmt += x.promotionAmt() + x.paymentMethodAmt();
            a.paymentMethodDiscountAmt += x.paymentMethodAmt();
            a.couponDiscountAmt += x.couponAmt() + x.cartCouponAmt();
            a.expectedPointTotal += earn;
            if ("TAXABLE".equals(k.taxationTypeCd)) a.pgTaxableAmt += pay; else a.pgTaxExemptAmt += pay;
        }
        a.gradeDiscountResultCd = discountRt.signum() == 0 ? "NO_GRADE_BENEFIT"
                : excludedDiscount == skus.size() ? "ALL_EXCLUDED"
                : excludedDiscount > 0 ? "PARTIALLY_EXCLUDED" : "APPLIED";
        a.gradePointEarnResultCd = pointRt.signum() == 0 ? "NO_GRADE_BENEFIT"
                : a.gradePointEarnBaseAmt == 0 ? "NO_BASE_AMOUNT"
                : a.expectedPointTotal == 0 ? "ROUNDED_TO_ZERO" : "APPLIED";

        a.baseDeliveryFeeAmt = props.baseDeliveryFee();
        a.freeDeliveryThresholdAmt = props.freeShippingThreshold();
        long afterDiscount = a.productTotalAmt - a.gradeDiscountAmt - a.employeeDiscountAmt - a.promotionDiscountAmt - a.couponDiscountAmt;   // 무료배송 기준은 상품 할인을 모두 뺀 금액 (OC-97 A)
        if (a.baseDeliveryFeeAmt > 0 && "Y".equals(m.freeDeliveryYn)) {
            a.deliveryFeeDiscountAmt = a.baseDeliveryFeeAmt;
            a.deliveryFeeDiscountReasonCd = "GRADE_BENEFIT";
        } else if (a.baseDeliveryFeeAmt > 0 && a.freeDeliveryThresholdAmt != null && afterDiscount >= a.freeDeliveryThresholdAmt) {
            a.deliveryFeeDiscountAmt = a.baseDeliveryFeeAmt;
            a.deliveryFeeDiscountReasonCd = "FREE_THRESHOLD";
        }
        OrderDiscountService.DeliveryFee fee = discount.deliveryFee(a.baseDeliveryFeeAmt, a.deliveryFeeDiscountAmt > 0);
        if (fee.couponId() != null) {
            a.deliveryCouponId = fee.couponId();
            a.deliveryFeeDiscountAmt = fee.amt();
            a.deliveryFeeDiscountReasonCd = "COUPON";
        }
        long deliveryNet = a.baseDeliveryFeeAmt - a.deliveryFeeDiscountAmt;
        a.pgTaxableAmt += deliveryNet;
        a.paymentAmt = afterDiscount + deliveryNet - a.pointUsedAmt;
        a.pgVatAmt = a.pgTaxableAmt / 11;
        return a;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static long pct(long amt, BigDecimal rate) {
        return BigDecimal.valueOf(amt).multiply(rate).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValueExact();
    }

    // ---------------------------------------------------------------- 행 만들기

    private OrderRow orderRow(OrderMemberSnapshot m, SalesChannel channel, String key, byte[] hash, OrderCreateRequest req,
                              List<OrderableSku> skus, Amounts a, LocalDateTime now) {
        OrderRow o = new OrderRow();
        o.orderRequestKeyVal = key;
        o.orderRequestContentHash = hash;
        o.orderedAt = now;
        o.paymentDueAt = now.plus(props.paymentDueDefault());
        o.memberId = m.memberId;
        o.salesChannelCd = channel.name();
        o.orderEntryPathCd = req.orderEntryPath();
        o.osCd = req.osCd();
        o.paymentAmt = a.paymentAmt;
        o.productTotalAmt = a.productTotalAmt;
        o.gradeDiscountAmt = a.gradeDiscountAmt;
        o.employeeDiscountAmt = a.employeeDiscountAmt;
        o.promotionDiscountAmt = a.promotionDiscountAmt;
        o.couponDiscountAmt = a.couponDiscountAmt;
        o.pointUsedAmt = a.pointUsedAmt;
        o.deliveryFeeMemberCouponId = a.deliveryCouponId;
        o.baseDeliveryFeeAmt = a.baseDeliveryFeeAmt;
        o.deliveryFeeDiscountAmt = a.deliveryFeeDiscountAmt;
        o.deliveryFeeDiscountReasonCd = a.deliveryFeeDiscountReasonCd;
        o.freeDeliveryThresholdAmt = a.freeDeliveryThresholdAmt;
        o.returnDeliveryFeeAmt = props.returnDeliveryFee();
        o.pgTaxableAmt = a.pgTaxableAmt;
        o.pgVatAmt = a.pgVatAmt;
        o.pgTaxExemptAmt = a.pgTaxExemptAmt;
        OrderableSku first = skus.get(0);
        String nm = first.styleNm + (skus.size() > 1 ? " 외 " + (skus.size() - 1) + "건" : "");
        o.representativeProductNm = nm.length() > 67 ? nm.substring(0, 67) : nm;
        o.orderItemCnt = skus.size();
        o.representativeImageUrl = first.productImageUrl;
        return o;
    }

    /** 주문번호 = 주문일 8자리 + '-' + 무작위 6자리, UK 충돌이면 다시 만든다 (주문 2-1). 요청 키 UK 충돌은 다른 요청이 먼저 쓴 것 */
    private void insertWithOrderNo(OrderRow o, LocalDateTime now) {
        for (int i = 0; ; i++) {
            o.orderNo = now.format(YMD) + "-" + randomPart();
            try {
                mapper.insertOrder(o);
                return;
            } catch (DuplicateKeyException e) {
                String msg = String.valueOf(e.getMostSpecificCause().getMessage());
                if (msg.contains("UK_ORD_ORDER_ORDER_REQUEST_KEY_VAL")) throw keyReused();
                if (!msg.contains("UK_ORD_ORDER_ORDER_NO") || i + 1 >= ORDER_NO_RETRY) throw e;
            }
        }
    }

    private String randomPart() {
        char[] c = new char[6];
        for (int i = 0; i < c.length; i++) c[i] = ORDER_NO_CHARS[random.nextInt(ORDER_NO_CHARS.length)];
        return new String(c);
    }

    private OrderDetailRow detailRow(long orderId, OrderCreateRequest req, String ip, LocalDateTime now) {
        OrderDetailRow d = new OrderDetailRow();
        d.orderId = orderId;
        OrderAddresses.fill(d, req.address(), cipher, hasher);   // 관리자 배송지 변경과 같은 규칙 (구현 IM-406 A)
        d.orderContentVerifiedAt = now;
        d.appliedTermsVer = req.appliedTermsVer();
        d.orderRequestIp = ip != null && ip.length() <= 45 ? ip : null;
        return d;
    }

    private byte[] encrypt(String plain, int maxBytes) {
        if (plain.getBytes(StandardCharsets.UTF_8).length > maxBytes)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "입력이 너무 깁니다.");
        return cipher.encrypt(plain);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static MemberOrderDetailRow memberDetailRow(long orderId, OrderMemberSnapshot m, Amounts a, EmployeeLimits.State employee) {
        MemberOrderDetailRow r = new MemberOrderDetailRow();
        r.orderId = orderId;
        r.orderGradeId = m.gradeId;
        r.orderGradeCd = m.gradeCd;
        r.orderMemberTypeCd = m.memberTypeCd;
        r.orderGradeDiscountRt = nz(m.discountRt);
        r.orderGradePointEarnRt = nz(m.pointEarnRt);
        r.orderGradeFreeDeliveryYn = m.freeDeliveryYn;
        r.orderMonthlyFreeReturnExchangeLimitCnt = m.monthlyFreeReturnExchangeLimitCnt;
        r.orderEarlyAccessYn = m.earlyAccessYn;
        r.gradeDiscountResultCd = a.gradeDiscountResultCd;
        r.gradeDiscountBaseAmt = a.gradeDiscountBaseAmt;
        r.gradePointEarnResultCd = a.gradePointEarnResultCd;
        r.gradePointEarnBaseAmt = a.gradePointEarnBaseAmt;
        r.orderTestAccountYn = m.testAccountYn;
        r.orderManualGradeYn = m.manualGradeYn;
        r.orderManualGradeEndDt = m.manualGradeEndDt;
        r.orderManualVipEndDt = m.manualVipEndDt;
        if (employee.judged()) {
            r.orderEmployeeYn = employee.employee() ? "Y" : "N";
            r.orderEmployeeReverificationDueDt = employee.dueDt();
            r.orderCouponPointRestrictedYn = employee.couponPointRestrictedYn();
            r.orderRecentTwelveMonthPurchaseConfirmedAmt = employee.recentPurchaseAmt();
        }
        if (employee.employee()) {
            r.employeeAnnualDiscountLimitId = employee.limitId();
            r.orderEmployeeAnnualLimitAmt = employee.limitAmt();
            r.employeeUsedBeforeOrderAmt = employee.usedBeforeAmt();
            r.employeeDiscountResultCd = a.employeeDiscountResultCd;
        }
        return r;
    }

    private static OrderItemRow itemRow(OrderRow o, int sn, ItemAmounts ia) {
        OrderableSku k = ia.sku;
        OrderItemRow i = new OrderItemRow();
        i.orderId = o.orderId;
        i.orderItemSn = sn;
        i.orderItemNo = o.orderNo + "-" + String.format("%02d", sn);
        i.skuId = k.skuId;
        i.styleId = k.styleId;
        i.orderQty = ia.qty;
        i.productAmt = ia.productAmt;
        i.itemPaymentAmt = ia.itemPaymentAmt;
        i.employeePurchaseMarketPriceAmt = ia.employeeDiscountAmt > 0 ? (Long) (ia.productAmt - ia.promotionDiscountAmt) : null;
        i.listPriceAmt = k.listPriceAmt.longValueExact();
        i.salePriceAmt = k.salePriceAmt.longValueExact();
        i.skuExtraPriceAmt = k.extraPriceAmt.longValueExact();
        i.priceHistId = k.salePriceHistId;
        i.unitPriceAmt = ia.unitPriceAmt;
        i.styleNo = k.styleNo;
        i.styleNm = k.styleNm;
        i.brandNm = k.brandNm;
        i.colorCd = k.colorCd;
        i.colorDisplayNm = k.colorDisplayNm;
        i.sizeCd = k.sizeCd;
        i.sizeNm = k.sizeCd;   // 사이즈 고객 표시 표기 공통코드(C-252 A) 반영 전이라 사이즈 코드를 그대로
        i.skuNo = k.skuNo;
        i.taxationTypeCd = k.taxationTypeCd;
        i.productImageUrl = k.productImageUrl;
        i.styleDisplayContentHistId = k.itemNoticeHistId;
        // 상품의 NONE(제한 없음)은 주문 사본에서 NULL (ORD_ORDER_ITEM CK: 값은 VALUE_DECREASE_BY_USE 하나, 고지 문구와 함께 NULL·NOT NULL)
        boolean restricted = k.consumerWithdrawalRestrictionCd != null && !"NONE".equals(k.consumerWithdrawalRestrictionCd);
        i.consumerWithdrawalRestrictionCd = restricted ? k.consumerWithdrawalRestrictionCd : null;
        i.consumerWithdrawalRestrictionNoticeCn = restricted ? k.consumerWithdrawalRestrictionNoticeCn : null;
        return i;
    }

    // ---------------------------------------------------------------- 요청 키

    /**
     * 주문 요청 내용 해시: 클라이언트가 보낸 값(SKU·수량을 SKU 순, 쿠폰·적립금·예치금, 화면 결제 금액, 진입 경로, 배송지)을 정해진 순서로 이어 SHA-256.
     * 1차는 쿠폰·적립금·예치금이 없어 빈 값·0으로 넣는다 (ORD_ORDER.ORDER_REQUEST_CONTENT_HASH 설명).
     */
    private static com.shop.member.service.MemberAddressService.Input addressInput(OrderCreateRequest req) {
        OrderCreateRequest.Address a = req.address();
        String place = a.deliveryPlaceCd() == null ? "DOOR" : a.deliveryPlaceCd();
        return new com.shop.member.service.MemberAddressService.Input(null, a.recipientNm(), a.recipientPhone(), a.postalCode(), a.roadAddr(),
                a.lotNumberAddr(), a.detailAddress(), a.legalDongCd(), place, a.entranceAccessMethodCd(), a.entranceAccess(), a.deliveryRequest(),
                req.makeDefaultAddress());
    }

    /**
     * 같은 키로 다른 상품이나 금액을 보냈는지만 본다. 주문과 함께 10년 남으므로 배송지와 연락처는 넣지 않는다 (OC-81 A, 구현 IM-1110).
     * 그래서 같은 키로 배송지만 바꿔 보내면 기존 주문을 돌려준다. 고객 화면은 배송지가 바뀌면 새 키를 만든다
     */
    static byte[] contentHash(OrderCreateRequest req) {
        StringBuilder sb = new StringBuilder("v2");
        req.items().stream().sorted(Comparator.comparing(OrderCreateRequest.Line::skuId))
                .forEach(l -> sb.append('|').append(l.skuId()).append(':').append(l.qty()).append(l.memberCouponId() == null ? "" : ":c" + l.memberCouponId()));
        sb.append("|coupon:").append(req.cartMemberCouponId() == null && req.deliveryFeeMemberCouponId() == null ? "" : req.cartMemberCouponId() + "," + req.deliveryFeeMemberCouponId())
                .append("|point:0|deposit:0|pay:").append(req.expectedPaymentAmt()).append("|path:").append(req.orderEntryPath());
        if (req.payment() != null) sb.append("|method:").append(req.payment().methodCd()).append(',').append(req.payment().easyPayProviderCd()).append(',').append(req.payment().cardCompanyCd());
        return Hasher.sha256(sb.toString());
    }

    private static BusinessException keyReused() {
        return new BusinessException(ErrorCode.ORDER_REQUEST_KEY_REUSED, "이미 다른 내용으로 쓴 주문 요청 키입니다. 새 키로 다시 요청하세요.");
    }
}
