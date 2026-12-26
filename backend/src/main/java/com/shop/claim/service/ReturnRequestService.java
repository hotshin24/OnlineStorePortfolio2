package com.shop.claim.service;

import com.shop.claim.domain.ClaimRows;
import com.shop.claim.mapper.ClaimMapper;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.service.OrderSummaryWriter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 1차 고객 반품 신청 (클레임 CL-107~CL-116, 차수-20, 2026-12-20).
 * <ul>
 *   <li>회원이 주문 상세에서, 관리자가 고객 대신(CL-114 A) 한 주문 안 주문 상품 여러 개를 상품마다 수량을 정해 신청한다(CL-111 A).</li>
 *   <li>배송 완료 일자 + 7일 안이면 같은 트랜잭션에서 접수 → 자동 승인(CL-109 A). 구매 확정된 상품도 받는다(주문 OC-372 A).</li>
 *   <li>단순 변심은 귀책 고객, 불량·오배송은 귀책 판매자(반송비 면제 표시, CL-110 A). 회수는 고객 직접 반송만(CL-108 A).</li>
 *   <li>관리자 도착 확인 전(승인)까지 고객이 철회한다(CL-113 A).</li>
 *   <li>관리자 반품 확인(주문 {@code ConsumerWithdrawalReturnService})이 같은 트랜잭션에서 {@link #onArrival}을 불러 신청 상품의 승인 수량과
 *       클레임 완료를 쓴다. 재고·환불은 1차 철회 반품 처리 그대로다(CL-115 A). 신청 없이 들어온 반품은 관리자 대리 신청을 만들어 잇는다(CL-114 A).</li>
 * </ul>
 */
@Service
public class ReturnRequestService {
    public static final int WITHDRAWAL_DAYS = 7;   // 정책값 CLAIM_POLICY.SIMPLE_CHANGE_WITHDRAWAL_DAYS, 주문 철회 반품과 같은 값
    /** 표시·광고나 계약과 다른 상품의 청약철회 기간 (전자상거래법 17조 3항) */
    public static final int SELLER_FAULT_MONTHS = 3;
    /** 판매자 귀책 사유: 반송비를 우리가 낸다. 나머지는 고객 귀책 (CL-110 A, 공통코드 CLAIM_REASON의 기본 귀책) */
    public static final Set<String> SELLER_REASONS = Set.of("DEFECTIVE", "WRONG_DELIVERY", "MISREPRESENTATION");
    private static final Set<String> CUSTOMER_REASONS = Set.of("SIMPLE_CHANGE_OF_MIND", "SIZE_TOO_SMALL", "SIZE_TOO_LARGE", "COLOR_DESIGN_DIFFERENT", "OTHER");
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final SecureRandom RND = new SecureRandom();

    public record Line(String orderItemNo, int qty, String reasonCd) {}
    public record Candidate(String orderItemNo, String styleNm, String colorNm, String sizeNm, String imageUrl, int returnableQty, boolean restricted) {}
    public record ReturnsView(java.time.LocalDate returnBy, List<Candidate> candidates, List<ClaimView> claims) {}
    public record ItemView(long orderItemId, String orderItemNo, String styleNm, String colorNm, String sizeNm, int requestedQty,
                           int approvedQty, String itemResultCd, String reasonCd, String reasonDetail, int courierLostQty, String confirmedReasonCd) {}
    public record ClaimView(String claimNo, String claimStatusCd, String applicantTypeCd, String faultPartyCd, LocalDateTime requestedAt,
                            LocalDateTime completedAt, LocalDateTime withdrawnAt, boolean withdrawable, List<ItemView> items, String rejectionReasonCd,
                            /* 택배 회수가 있을 때만 */ com.shop.pickup.service.CustomerPickupQuery.View pickup, com.shop.freebie.FreebiePickupService.Notice freebieReturn) {}

    /**
     * 관리자가 검수하고 확정한 반품 사유 (대기-53). 고객이 고른 사유는 그대로 두고 따로 적는다.
     * 신청 사유와 다르면 바꾼 까닭과 검수 증빙이 꼭 있어야 한다. 신청 없이 온 상품을 판매자 잘못으로 볼 때도 같다.
     */
    public record Decision(String reasonCd, String changeDesc, String evidenceDesc) {}

    /** 고객이 신청한 사유와 다르게 확정함. 신청 상품마다 처음 확정할 때 한 번뿐이다 @param requestedReasonCds 고객이 고른 사유 */
    public record ReasonChange(long claimId, List<String> requestedReasonCds) {}
    public record Arrival(ReasonChange reasonChange, long firstClaimItemId) {}

    /** 이번 반품 확인의 환불액과, 신청 사유 그대로였으면 환불했을 금액. 매일 검증이 실제 환불과 맞춰 본다 */
    public record Refunded(int seq, long amt, long byRequestedReason) {}

    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebiePickupService freebiePickups;
    private final ClaimMapper mapper;
    private final OrderSummaryWriter orderSummary;
    private final Clock clock;

    private final com.shop.pickup.mapper.PickupReturnMapper pickups;
    private final com.shop.pickup.service.CustomerPickupQuery pickupViews;

    public ReturnRequestService(ClaimMapper mapper, com.shop.pickup.mapper.PickupReturnMapper pickups, com.shop.pickup.service.CustomerPickupQuery pickupViews, OrderSummaryWriter orderSummary, Clock clock) {
        this.pickupViews = pickupViews;
        this.mapper = mapper;
        this.pickups = pickups;
        this.orderSummary = orderSummary;
        this.clock = clock;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    /** 회원 신청 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String requestByMember(long memberId, String orderNo, List<Line> lines, String reasonDetail) {
        return requestByMember(memberId, orderNo, lines, reasonDetail, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String requestByMember(long memberId, String orderNo, List<Line> lines, String reasonDetail, Integer freebieReturnQty) {
        Map<String, Object> o = lockOrder(orderNo);
        Object mid = o.get("MEMBER_ID");
        if (mid == null || ((Number) mid).longValue() != memberId) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        return create(((Number) o.get("ORDER_ID")).longValue(), memberId, null, lines, reasonDetail, now(), freebieReturnQty);
    }

    /** 관리자 대리 신청 (CL-114 A). 접수 일시가 철회 기한의 기준이다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String requestByAdmin(long adminUserId, String orderNo, List<Line> lines, String reasonDetail, LocalDateTime receivedAt) {
        return requestByAdmin(adminUserId, orderNo, lines, reasonDetail, receivedAt, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String requestByAdmin(long adminUserId, String orderNo, List<Line> lines, String reasonDetail, LocalDateTime receivedAt, Integer freebieReturnQty) {
        Map<String, Object> o = lockOrder(orderNo);
        LocalDateTime at = receivedAt == null ? now() : receivedAt.truncatedTo(ChronoUnit.MICROS);
        if (at.isAfter(now())) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "접수 일시는 지금보다 늦을 수 없습니다.");
        Object mid = o.get("MEMBER_ID");
        return create(((Number) o.get("ORDER_ID")).longValue(), mid == null ? null : ((Number) mid).longValue(), adminUserId, lines, reasonDetail, at, freebieReturnQty);
    }

    /** 신청할 수 있는 마지막 날. sellerFault: 관리자가 대신 접수한 판매자 잘못 */
    public static java.time.LocalDate lastDay(LocalDateTime deliveredAt, boolean sellerFault) {
        return sellerFault ? deliveredAt.toLocalDate().plusMonths(SELLER_FAULT_MONTHS) : deliveredAt.toLocalDate().plusDays(WITHDRAWAL_DAYS);
    }

    /** 이번에 도착한 qty 가운데 판매자 잘못으로 신청한 수량. onArrival이 신청을 채우는 것과 같은 셈이다 (STB-73). 고객이 직접 부친 상품이면 회수로 오고 있는 신청의 사유를 빌리지 않는다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int sellerFaultQty(long orderItemId, int qty, Boolean sent, Decision d) {
        List<ClaimRows.Item> open = mapper.lockOpenItems(orderItemId);
        Map<ClaimRows.Item, Integer> filled = fill(open, arrivedByPickup(open), qty, Boolean.TRUE.equals(sent));
        int seller = filled.entrySet().stream().filter(e -> SELLER_REASONS.contains(reason(e.getKey(), d))).mapToInt(Map.Entry::getValue).sum();
        int noRequest = qty - filled.values().stream().mapToInt(x -> x).sum();
        return d != null && SELLER_REASONS.contains(d.reasonCd()) ? seller + noRequest : seller;
    }

    /** 이번에 도착을 확인하는 신청 → 확정 뒤 판매자 잘못인지. 고객이 직접 부친 상품과 신청 없이 온 상품은 우리가 받을 반품 배송비가 없다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Boolean> feeClaims(long orderItemId, int qty, Boolean sent, Decision d) {
        if (Boolean.TRUE.equals(sent)) return Map.of();
        List<ClaimRows.Item> open = mapper.lockOpenItems(orderItemId);
        Map<Long, Boolean> out = new TreeMap<>();
        for (ClaimRows.Item i : fill(open, arrivedByPickup(open), qty, false).keySet())
            out.put(i.claimId, SELLER_REASONS.contains(reason(i, d)) || mapper.countSellerFaultItems(i.claimId, i.claimItemId) > 0);
        return out;
    }

    /** 등급의 월 무료 횟수를 쓸 수 있는 사유로 확정하는지. 확정하지 않으면 null */
    public static Boolean freeCountReason(Decision d) {
        return d == null ? null : Set.of("SIMPLE_CHANGE_OF_MIND", "SIZE_TOO_SMALL", "SIZE_TOO_LARGE").contains(d.reasonCd());
    }

    private static String reason(ClaimRows.Item i, Decision d) {
        return d != null ? d.reasonCd() : i.confirmedReasonCd != null ? i.confirmedReasonCd : i.customerReasonCd;
    }

    /** 확정한 사유로 받을 수 있는지 저장 전에 본다. 신청 상품 하나에는 사유가 하나라, 이미 환불한 수량이 있으면 사유를 바꾸지 못한다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void checkDecision(long orderItemId, int qty, Boolean sent, Decision d) {
        if (d == null) return;
        boolean seller = SELLER_REASONS.contains(d.reasonCd());
        if (d.reasonCd() == null || !seller && !CUSTOMER_REASONS.contains(d.reasonCd())) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "확정할 반품 사유를 고르세요.");
        if (d.changeDesc() != null && d.changeDesc().strip().length() > 80 || d.evidenceDesc() != null && d.evidenceDesc().strip().length() > 80)
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "바꾼 까닭과 검수 증빙은 각각 80자까지입니다.");
        List<ClaimRows.Item> open = mapper.lockOpenItems(orderItemId);
        Map<ClaimRows.Item, Integer> filled = fill(open, arrivedByPickup(open), qty, Boolean.TRUE.equals(sent));
        for (ClaimRows.Item i : filled.keySet())
            if (i.approvedQty > 0 && !d.reasonCd().equals(reason(i, null)))
                throw new BusinessException(ErrorCode.RETURN_REASON_FIXED, "이 신청은 앞서 온 " + i.approvedQty + "개를 다른 사유로 환불했습니다. 남은 수량도 같은 사유로 확인하고, 차이는 고객센터에서 따로 처리하세요.", Map.of("confirmedReasonCd", reason(i, null)));
        boolean changed = filled.keySet().stream().anyMatch(i -> !d.reasonCd().equals(i.customerReasonCd)) || seller && filled.values().stream().mapToInt(x -> x).sum() < qty;
        if (changed && (blank(d.changeDesc()) || blank(d.evidenceDesc())))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "고객이 신청한 사유와 다르게 확정하려면 바꾼 까닭과 검수에서 확인한 증빙을 적으세요.");
        String restriction = mapper.findTarget(orderItemId).consumerWithdrawalRestrictionCd;
        if (!seller && changed && restriction != null && !"NONE".equals(restriction))
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "불량·오배송·설명과 다른 경우에만 반품할 수 있는 상품이라 이 사유로 확정해 환불할 수 없습니다.");
    }

    private static String line(String s) { return s.strip().replaceAll("\\s+", " "); }
    private static boolean blank(String s) { return s == null || s.isBlank(); }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sellerFault(long claimItemId) { return SELLER_REASONS.contains(mapper.findReason(claimItemId)); }

    /** 택배로 회수하는 신청 상품 → 창고에서 센 수량. 회수도 주문을 먼저 잠그고 세므로 여기서 읽은 수량은 끝날 때까지 바뀌지 않는다 */
    private Map<Long, Integer> arrivedByPickup(List<ClaimRows.Item> open) {
        Map<Long, Integer> arrived = new HashMap<>();
        if (!open.isEmpty()) pickups.findArrived(open.stream().map(i -> i.claimItemId).toList()).forEach(x -> arrived.put(x.claimItemId, x.arrivedQty));
        return arrived;
    }

    /** 도착한 수량을 먼저 신청한 것부터 채운다. 택배로 회수하는 신청은 센 수량까지만, 고객이 직접 부친 상품이면 건너뛴다 */
    private static Map<ClaimRows.Item, Integer> fill(List<ClaimRows.Item> open, Map<Long, Integer> arrived, int qty, boolean sentByCustomer) {
        Map<ClaimRows.Item, Integer> out = new LinkedHashMap<>();
        int left = qty;
        for (ClaimRows.Item i : open) {
            Integer counted = arrived.get(i.claimItemId);
            if (counted != null && sentByCustomer) continue;
            int take = Math.min(left, (counted == null ? i.requestedQty : Math.min(i.requestedQty, counted)) - i.approvedQty);
            if (take <= 0) continue;
            out.put(i, take);
            left -= take;
        }
        return out;
    }

    /** 접수됐고 아직 창고에 도착하지 않은 반품 신청 수량 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int openQty(long orderItemId) {
        return mapper.lockOpenItems(orderItemId).stream().mapToInt(i -> i.requestedQty - i.approvedQty).sum();
    }

    /** 회수 중 택배사가 잃어버려 이미 환불한 수량 (CL-219 A). 주문 행을 잠근 뒤에 읽는다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int lostRefundedQty(long orderItemId) { return mapper.sumLostRefunded(orderItemId); }

    /** 이 주문에서 판매자 잘못으로 돌려받은 수량 합계 (onArrival 뒤에 부르면 이번 수량도 든다) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int sellerFaultReturned(long orderId) {
        return mapper.sumSellerFaultReturned(orderId);
    }

    private Map<String, Object> lockOrder(String orderNo) {
        Map<String, Object> o = mapper.lockOrder(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        return o;
    }

    private String create(long orderId, Long memberId, Long proxyAdmin, List<Line> lines, String reasonDetail, LocalDateTime at, Integer freebieReturnQty) {
        if (lines == null || lines.isEmpty()) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "반품할 상품을 고르세요.");
        String detail = reasonDetail == null || reasonDetail.isBlank() ? null : reasonDetail.strip();
        if (detail != null && detail.length() > 334) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "사유 설명은 334자까지입니다.");
        Map<String, ClaimRows.Target> ts = new HashMap<>();
        for (ClaimRows.Target t : mapper.lockTargets(orderId)) ts.put(t.orderItemNo, t);
        Set<String> seen = new HashSet<>();
        boolean seller = false;
        for (Line l : lines) {
            if (!seen.add(l.orderItemNo())) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "같은 상품을 두 번 넣었습니다.");
            if (l.reasonCd() == null || !SELLER_REASONS.contains(l.reasonCd()) && !CUSTOMER_REASONS.contains(l.reasonCd())) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "반품 사유를 고르세요.");
            ClaimRows.Target t = ts.get(l.orderItemNo());
            if (t == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "이 주문의 상품이 아닙니다.");
            if (!Set.of("DELIVERED", "PURCHASE_CONFIRMED").contains(t.orderItemStatusCd) || t.deliveredAt == null)
                throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "배송이 끝난 상품만 반품 신청을 받습니다.");
            // 관리자 대신 접수만, 판매자 잘못이면 3개월까지 (결정 대기 35번 A, 전자상거래법 17조 3항). 고객 화면은 7일 그대로
            boolean longer = proxyAdmin != null && SELLER_REASONS.contains(l.reasonCd());
            if (at.toLocalDate().isAfter(lastDay(t.deliveredAt, longer)))
                throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "반품 신청은 배송 완료(" + t.deliveredAt.toLocalDate() + ")부터 "
                        + (longer ? SELLER_FAULT_MONTHS + "개월" : WITHDRAWAL_DAYS + "일") + " 안에 할 수 있습니다.");
            boolean restricted = t.consumerWithdrawalRestrictionCd != null && !"NONE".equals(t.consumerWithdrawalRestrictionCd);
            if (restricted && !SELLER_REASONS.contains(l.reasonCd()))
                throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "불량·오배송·설명과 다른 경우에만 반품할 수 있는 상품입니다.");
            int left = t.orderQty - t.canceledQty - t.returnedQty - t.openClaimQty;
            if (l.qty() < 1 || l.qty() > left)
                throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "신청 수량이 남은 수량(" + left + ")을 넘습니다.", Map.of("availableQty", left));
            if (SELLER_REASONS.contains(l.reasonCd())) seller = true;
        }
        ClaimRows.Claim c = new ClaimRows.Claim();
        c.orderId = orderId;
        c.applicantTypeCd = proxyAdmin == null ? "MEMBER" : "ADMIN_PROXY";
        c.memberId = memberId;
        c.proxyAdminUserId = proxyAdmin;
        c.requestedAt = at;
        c.faultPartyCd = seller ? "SELLER" : "CUSTOMER";
        c.shippingFeeWaiverReasonCd = seller ? "SELLER_FAULT" : null;
        c.rowVer = 2;   // 접수(1) → 자동 승인(2)
        for (int k = 0; ; k++) {
            c.claimNo = "C" + at.format(YMD) + "-" + String.format("%06d", RND.nextInt(1_000_000));
            if (mapper.countClaimNo(c.claimNo) > 0) continue;
            try { mapper.insertClaim(c); break; }
            catch (DuplicateKeyException e) { if (k > 5) throw e; }
        }
        for (Line l : lines) {
            ClaimRows.Target t = ts.get(l.orderItemNo());
            ClaimRows.Item i = new ClaimRows.Item();
            i.claimId = c.claimId;
            i.orderItemId = t.orderItemId;
            i.skuId = t.skuId;
            i.requestedQty = l.qty();
            i.customerReasonCd = l.reasonCd();
            i.reasonDetailDesc = detail;
            i.withdrawalBaseAt = t.deliveredAt;
            i.requestDeadlineAt = lastDay(t.deliveredAt, proxyAdmin != null && SELLER_REASONS.contains(l.reasonCd())).plusDays(1).atStartOfDay();
            i.withdrawalBasisCd = SELLER_REASONS.contains(l.reasonCd()) ? "MISREPRESENTATION_3M" : "SIMPLE_CHANGE_7D";
            i.taxationTypeCd = t.taxationTypeCd;
            mapper.insertItem(i);
        }
        hist(c.claimId, null, "REQUESTED", "REQUESTED", 1, at, null);
        if (freebiePickups != null) freebiePickups.request(orderId, c.claimId, freebieReturnQty, at);
        hist(c.claimId, "REQUESTED", "APPROVED", "AUTO_APPROVED", 2, at, null);
        orderSummary.claimChanged(orderId, now());   // 끝난 주문이면 보존 기산일을 비운다 (주문 10-9 B)
        return c.claimNo;
    }

    private void hist(long claimId, String before, String after, String reason, long ver, LocalDateTime at, String detail) {
        ClaimRows.Hist h = new ClaimRows.Hist();
        h.claimId = claimId;
        h.beforeStatusCd = before;
        h.afterStatusCd = after;
        h.statusChangeReasonCd = reason;
        h.statusChangeDetailDesc = detail;
        h.occurredAt = at;
        h.claimRowVer = ver;
        mapper.insertHist(h);
    }

    /** 회원 철회 (CL-113 A). 도착 확인 전(승인)만 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdrawByMember(long memberId, String orderNo, String claimNo) {
        Map<String, Object> o = lockOrder(orderNo);
        Object mid = o.get("MEMBER_ID");
        if (mid == null || ((Number) mid).longValue() != memberId) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        mapper.lockTargets(((Number) o.get("ORDER_ID")).longValue());   // 잠금 순서: 주문 → 주문 상품 상세 → 클레임 (도착 확인과 같은 순서)
        ClaimRows.Claim c = mapper.lockClaim(((Number) o.get("ORDER_ID")).longValue(), claimNo);
        if (c == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "반품 신청이 없습니다.");
        if (!"APPROVED".equals(c.claimStatusCd) || mapper.sumApproved(c.claimId) > 0)
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "상품이 도착해 처리 중이거나 이미 끝난 신청은 철회할 수 없습니다.");
        LocalDateTime at = now();
        Actor a = ActorContext.current();
        if (mapper.withdraw(c.claimId, c.rowVer, at, "CUSTOMER_REQUEST", "MEMBER", a.type().name(), a.id()) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        hist(c.claimId, "APPROVED", "WITHDRAWN", "CUSTOMER_WITHDRAWN", c.rowVer + 1, at, null);
        orderSummary.claimChanged(((Number) o.get("ORDER_ID")).longValue(), at);
    }

    /** 회수 기한이 지난 신청을 끝내기 전의 잠금 (주문은 부르는 쪽이 먼저 잠금). 아직 승인이고 확인한 상품이 없을 때만 true */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockWaiting(long orderId, long claimId) {
        mapper.lockTargets(orderId);
        ClaimRows.Claim c = mapper.lockClaimById(claimId);
        return c != null && "APPROVED".equals(c.claimStatusCd) && mapper.sumApproved(claimId) == 0;
    }

    /** 회수 기한이 지나 자동으로 철회한다 (CL-216 A). lockWaiting이 true를 준 같은 트랜잭션에서만 부른다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void withdrawExpired(long claimId, LocalDateTime at) {
        ClaimRows.Claim c = mapper.lockClaimById(claimId);
        Actor a = ActorContext.current();
        if (mapper.withdraw(claimId, c.rowVer, at, "PICKUP_DEADLINE_EXPIRED", a.type().name(), a.type().name(), a.id()) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        hist(claimId, "APPROVED", "WITHDRAWN", "AUTO_WITHDRAWN", c.rowVer + 1, at, "회수 기한이 지남");
    }

    /**
     * 관리자 반품 확인(도착 확인)이 같은 트랜잭션에서 부른다 (CL-115 A). 그 주문 상품의 진행 중 신청 상품에 먼저 신청한 것부터 수량을 채우고,
     * 택배로 회수한 신청 상품에는 창고에서 센 수량까지만 담는다(D23-16). 센 것보다 많으면 거절해 없는 상품이 재고에 들어가거나 환불되지 않게 한다. 고객이 직접 부친 상품(sentByCustomer)은 센 기록이 없어 회수 중인 신청을 건너뛴다.
     * 신청 상품이 모두 끝나면 클레임을 완료한다. 고객에게 알릴 사유 변경(없으면 null)과 실제로 처리한 첫 신청 상품 번호를 돌려준다. 진행 중 신청이 모자라면 관리자 대리 신청을 만들어 남는 수량을 담는다(CL-114 A).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Arrival onArrival(long orderId, Long memberId, long orderItemId, int qty, Boolean sent, int returnableQty, LocalDateTime receivedAt, Decision d, Refunded refunded, LocalDateTime now) {
        Actor a = ActorContext.current();
        int left = qty;
        Long firstClaimItemId = null;
        Set<Long> touched = new LinkedHashSet<>();
        Long changedClaim = null;
        Set<String> was = new LinkedHashSet<>();
        List<ClaimRows.Item> open = mapper.lockOpenItems(orderItemId);
        Map<Long, Integer> arrived = arrivedByPickup(open);
        if (sent == null && !arrived.isEmpty())
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "이 상품은 택배 회수가 있습니다. 택배로 회수한 상품인지 고객이 직접 부친 상품인지 골라 주세요.");
        boolean sentByCustomer = Boolean.TRUE.equals(sent);
        if (sentByCustomer && !arrived.isEmpty()) {   // 회수로 오고 있는 수량은 남겨 둔다. 아니면 같은 상품을 두 번 반품 처리한다
            int coming = open.stream().filter(i -> arrived.containsKey(i.claimItemId)).mapToInt(i -> i.requestedQty - i.approvedQty).sum();
            if (qty > returnableQty - coming)
                throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "이 상품은 택배로 " + coming + "개를 회수하고 있습니다. 고객이 회수를 기다리지 않고 부쳤다면 회수 요청을 먼저 취소해 주세요.");
        }
        for (var e : fill(open, arrived, qty, sentByCustomer).entrySet()) {
            if (mapper.approveItem(e.getKey().claimItemId, e.getValue(), d == null ? null : d.reasonCd(), now, a.type().name(), a.id()) == 0)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
            if (d != null) decide(e.getKey(), e.getValue(), d, refunded, now);
            if (d != null && e.getKey().approvedQty == 0 && !d.reasonCd().equals(e.getKey().customerReasonCd)) {
                if (changedClaim == null) changedClaim = e.getKey().claimId;
                was.add(e.getKey().customerReasonCd);
            }
            if (firstClaimItemId == null) firstClaimItemId = e.getKey().claimItemId;
            left -= e.getValue();
            touched.add(e.getKey().claimId);
        }
        if (left > 0 && !sentByCustomer && !arrived.isEmpty())
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "택배로 회수한 반품은 창고에서 센 수량까지만 확인할 수 있습니다. 고객이 직접 부친 상품이면 그렇게 골라 주세요.");
        if (left > 0) {
            ClaimRows.Claim closed = mapper.findClosedNotArrived(orderItemId);
            if (closed != null)   // 처음 신청한 사유(반송비 부담)와 신청 일시를 잃지 않게 사람이 보고 다시 접수한다 (STB-103)
                throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "오지 않아 닫은 반품 신청 " + closed.claimNo + "(신청 " + closed.requestedAt.withNano(0).toString().replace('T', ' ')
                        + ")의 상품일 수 있습니다. 그 신청 일시와 사유로 반품을 대신 접수한 뒤 확인하세요.");
        }
        if (left > 0) {   // 신청 없이 들어온 반품: 관리자 대리 신청 (사유 단순 변심, 접수 일시 = 고객센터 접수 일시)
            ClaimRows.Item added = proxy(orderId, memberId, orderItemId, left, receivedAt, "관리자 반품 확인에서 대리 신청", d, refunded, now);
            if (firstClaimItemId == null) firstClaimItemId = added.claimItemId;
            touched.add(added.claimId);
        }
        touched.forEach(claimId -> completeIfDone(claimId, now));
        orderSummary.claimChanged(orderId, now);   // 일부 반품도 주문의 거래 종료일을 다시 계산한다 (주문 10-9 B)
        return new Arrival(changedClaim == null ? null : new ReasonChange(changedClaim, List.copyOf(was)), firstClaimItemId);
    }

    /** 확정한 사유, 바꾼 까닭, 검수 증빙, 확정 전과 후의 환불액을 이력 한 줄(JSON)로 남기고 귀책을 확정한다. 정한 사람은 이력의 작성자와 귀책 확정 관리자다 */
    private void decide(ClaimRows.Item i, int qty, Decision d, Refunded refunded, LocalDateTime now) {
        Actor a = ActorContext.current();
        ClaimRows.Claim c = mapper.lockClaimById(i.claimId);
        if (mapper.confirmFault(i.claimId, c.rowVer, Long.parseLong(a.id()), now, a.type().name(), a.id()) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        ClaimRows.Hist h = new ClaimRows.Hist();
        h.claimId = i.claimId;
        h.beforeStatusCd = h.afterStatusCd = c.claimStatusCd;
        h.statusChangeReasonCd = "ITEM_RESULT_CHANGED";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", i.customerReasonCd);
        body.put("to", d.reasonCd());
        body.put("before", refunded.byRequestedReason());
        body.put("after", refunded.amt());
        body.put("seq", refunded.seq());
        if (!blank(d.changeDesc())) body.put("why", line(d.changeDesc()));
        if (!blank(d.evidenceDesc())) body.put("evidence", line(d.evidenceDesc()));
        h.statusChangeDetailDesc = JSON.writeValueAsString(body);
        if (h.statusChangeDetailDesc.length() > 334) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_INVALID, "바꾼 까닭과 검수 증빙이 깁니다. 조금 줄여 주세요.");
        h.occurredAt = now;
        h.claimRowVer = c.rowVer + 1;
        h.claimItemId = i.claimItemId;
        h.itemApprovedQty = i.approvedQty + qty;
        h.itemRejectedQty = 0;
        mapper.insertHist(h);
    }

    /** 신청 없이 처리하는 수량의 대리 신청. 승인 수량까지 채운다 */
    private ClaimRows.Item proxy(long orderId, Long memberId, long orderItemId, int qty, LocalDateTime receivedAt, String why, Decision d, Refunded refunded, LocalDateTime now) {
        Actor a = ActorContext.current();
        ClaimRows.Item i = proxyItem(orderId, memberId, orderItemId, qty, receivedAt, why, d != null && SELLER_REASONS.contains(d.reasonCd()), a);
        mapper.approveItem(i.claimItemId, qty, d == null ? null : d.reasonCd(), now, a.type().name(), a.id());
        if (d != null) decide(i, qty, d, refunded, now);
        return i;
    }

    private ClaimRows.Item proxyItem(long orderId, Long memberId, long orderItemId, int qty, LocalDateTime receivedAt, String why, boolean seller, Actor a) {
        ClaimRows.Target t = mapper.findTarget(orderItemId);
        ClaimRows.Claim c = new ClaimRows.Claim();
        c.orderId = orderId;
        c.applicantTypeCd = "ADMIN_PROXY";
        c.memberId = memberId;
        c.proxyAdminUserId = "ADMIN".equals(a.type().name()) ? Long.valueOf(a.id()) : null;
        if (c.proxyAdminUserId == null) throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "관리자만 반품 확인을 합니다.");
        c.requestedAt = receivedAt.truncatedTo(ChronoUnit.MICROS);
        c.faultPartyCd = "CUSTOMER";
        c.rowVer = 2;
        for (int k = 0; ; k++) {
            c.claimNo = "C" + c.requestedAt.format(YMD) + "-" + String.format("%06d", RND.nextInt(1_000_000));
            if (mapper.countClaimNo(c.claimNo) > 0) continue;
            try { mapper.insertClaim(c); break; }
            catch (DuplicateKeyException e) { if (k > 5) throw e; }
        }
        ClaimRows.Item i = new ClaimRows.Item();
        i.claimId = c.claimId; i.orderItemId = orderItemId; i.skuId = t.skuId; i.requestedQty = qty;
        i.customerReasonCd = "SIMPLE_CHANGE_OF_MIND"; i.withdrawalBaseAt = t.deliveredAt;
        i.requestDeadlineAt = lastDay(t.deliveredAt, seller).plusDays(1).atStartOfDay();
        i.withdrawalBasisCd = seller ? "MISREPRESENTATION_3M" : "SIMPLE_CHANGE_7D"; i.taxationTypeCd = t.taxationTypeCd;
        mapper.insertItem(i);
        hist(c.claimId, null, "REQUESTED", "REQUESTED", 1, c.requestedAt, why);
        hist(c.claimId, "REQUESTED", "APPROVED", "AUTO_APPROVED", 2, c.requestedAt, null);
        orderSummary.claimChanged(orderId, LocalDateTime.now(clock));   // 상품 행까지 생긴 뒤 거래 종료일을 다시 계산한다 (주문 10-9 B)
        return i;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void completeIfDone(long claimId, LocalDateTime now) {
        if (mapper.countPendingItems(claimId) > 0) return;
        Actor a = ActorContext.current();
        ClaimRows.Claim c = mapper.lockClaimById(claimId);
        if (!"APPROVED".equals(c.claimStatusCd)) return;   // 끝난 신청의 이의를 다시 심사한 경우
        if (mapper.complete(claimId, c.rowVer, now, a.type().name(), a.id()) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        hist(claimId, "APPROVED", "COMPLETED", "PROCESS_COMPLETED", c.rowVer + 1, now, null);
    }

    // ---------------------------------------------------------------- 회수 중 분실 (CL-219 A)

    /** 이 주문 상품에서 지금 환불할 수 있는 분실. 조건은 {@code ConsumerWithdrawalReturnService.settleLosses}에 적었다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<com.shop.pickup.mapper.PickupReturnMapper.Loss> lossesToSettle(long orderItemId) {
        // 이미 결과를 정한 상품은 뺀다. 다른 상품의 확인이 남아 신청이 열려 있으면 여기에 함께 나온다
        List<Long> open = new ArrayList<>(mapper.lockOpenItems(orderItemId).stream().filter(i -> "PENDING".equals(i.itemResultCd)).map(i -> i.claimItemId).toList());
        open.addAll(mapper.lockUnsettledLosses(orderItemId));
        return open.isEmpty() ? List.of() : pickups.findLosses(open).stream().filter(l -> l.dueQty() > 0 && l.approvedQty >= l.arrivedQty).toList();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long orderItemOf(long claimItemId) { return mapper.findOrderItemId(claimItemId); }

    /** 철회한 반품의 분실을 환불할 대리 신청. 같은 상품을 다시 신청했거나 이미 반품했으면 그 수량은 만들 수 없다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public long requestForLoss(long orderId, Long memberId, long orderItemId, int qty, LocalDateTime now) {
        ClaimRows.Target t = mapper.lockTargets(orderId).stream().filter(x -> x.orderItemId == orderItemId).findFirst().orElseThrow();
        if (qty > t.orderQty - t.canceledQty - t.returnedQty - t.openClaimQty)
            throw new BusinessException(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, "이 상품은 다른 반품 신청이 있거나 이미 반품되어 분실로 환불할 수 없습니다.");
        return proxyItem(orderId, memberId, orderItemId, qty, now, "철회한 반품의 회수 중 분실로 대리 신청", false, ActorContext.current()).claimItemId;
    }

    /** 분실을 승인 수량에 넣고 검수 수량을 한꺼번에 정한다. 나머지는 오지 않은 수량으로 남아 심사하고, 택배사가 나중에 인정하면 다시 불린다. 0이면 오지 않은 수량을 모두 거절한다. 거절했던 것을 이의 심사에서 받아들일 때도 부른다 (CL-220 A) */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordLoss(long claimItemId, int lostQty, LocalDateTime now) { recordLoss(claimItemId, lostQty, null, now); }

    /** @param resolvedBy 관리자가 아니라 배치나 택배사 기록이 부를 때 검수한 사람으로 적을, 분실 수량을 정한 관리자 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordLoss(long claimItemId, int lostQty, Long resolvedBy, LocalDateTime now) {
        Actor a = ActorContext.current();
        long by = "ADMIN".equals(a.type().name()) || resolvedBy == null ? Long.parseLong(a.id()) : resolvedBy;
        if (mapper.recordLoss(claimItemId, lostQty, by, now, a.type().name(), a.id()) == 0
                && (lostQty == 0 || mapper.recordLossAfterRejection(claimItemId, lostQty, by, now, a.type().name(), a.id()) == 0))
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "반품 신청이 다른 처리에서 바뀌었습니다.");
        completeIfDone(mapper.findClaimId(claimItemId), now);
    }

    /** 주문의 반품 신청 목록 (주문 상세 화면) */
    @Transactional(readOnly = true)
    public List<ClaimView> list(long orderId) {
        Map<Long, List<ItemView>> items = new HashMap<>();
        for (Map<String, Object> r : mapper.listItems(orderId))
            items.computeIfAbsent(num(r.get("CLAIM_ID")), k -> new ArrayList<>()).add(new ItemView(num(r.get("ORDER_ITEM_ID")), str(r.get("ORDER_ITEM_NO")),
                    str(r.get("STYLE_NM")), str(r.get("COLOR_DISPLAY_NM")), str(r.get("SIZE_NM")), (int) num(r.get("REQUESTED_QTY")),
                    (int) num(r.get("APPROVED_QTY")), str(r.get("ITEM_RESULT_CD")), str(r.get("CUSTOMER_REASON_CD")), str(r.get("REASON_DETAIL_DESC")), (int) num(r.get("CONFIRMED_COURIER_LOST_QTY")), str(r.get("CONFIRMED_REASON_CD"))));
        Map<Long, com.shop.pickup.service.CustomerPickupQuery.View> pv = pickupViews.ofOrder(orderId);
        List<ClaimView> out = new ArrayList<>();
        for (Map<String, Object> r : mapper.listClaims(orderId)) {  // 신청 목록
            List<ItemView> is = items.getOrDefault(num(r.get("CLAIM_ID")), List.of());
            boolean open = "APPROVED".equals(r.get("CLAIM_STATUS_CD"));
            boolean anyArrived = mapper.sumApproved(num(r.get("CLAIM_ID"))) > 0;
            out.add(new ClaimView(str(r.get("CLAIM_NO")), str(r.get("CLAIM_STATUS_CD")), str(r.get("APPLICANT_TYPE_CD")), str(r.get("FAULT_PARTY_CD")),
                    (LocalDateTime) r.get("REQUESTED_AT"), (LocalDateTime) r.get("COMPLETED_AT"), (LocalDateTime) r.get("WITHDRAWN_AT"), open && !anyArrived, is, str(r.get("REJECTION_REASON_CD")), pv.get(num(r.get("CLAIM_ID"))), freebiePickups == null ? null : freebiePickups.notice(orderId, num(r.get("CLAIM_ID")))));
        }
        return out;
    }

    /** 회원 본인 주문의 반품 화면 자료: 반품할 수 있는 상품(남은 수량), 신청 기한, 신청 목록 */
    @Transactional(readOnly = true)
    public ReturnsView viewForMember(long memberId, String orderNo) {
        Map<String, Object> o = mapper.findOrder(orderNo);
        Object mid = o == null ? null : o.get("MEMBER_ID");
        if (mid == null || ((Number) mid).longValue() != memberId) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        long orderId = num(o.get("ORDER_ID"));
        java.time.LocalDate today = now().toLocalDate(), by = null;
        List<Candidate> cs = new ArrayList<>();
        for (ClaimRows.Target t : mapper.listTargets(orderId)) {
            if (!Set.of("DELIVERED", "PURCHASE_CONFIRMED").contains(t.orderItemStatusCd) || t.deliveredAt == null) continue;
            java.time.LocalDate d = t.deliveredAt.toLocalDate().plusDays(WITHDRAWAL_DAYS);
            if (by == null || d.isAfter(by)) by = d;
            int left = t.orderQty - t.canceledQty - t.returnedQty - t.openClaimQty;
            if (left < 1 || today.isAfter(d)) continue;
            cs.add(new Candidate(t.orderItemNo, t.styleNm, t.colorNm, t.sizeNm, t.imageUrl, left,
                    t.consumerWithdrawalRestrictionCd != null && !"NONE".equals(t.consumerWithdrawalRestrictionCd)));
        }
        return new ReturnsView(by, cs, list(orderId));
    }

    /** 관리자 화면 (주문번호로) */
    @Transactional(readOnly = true)
    public List<ClaimView> listByOrderNo(String orderNo) {
        Map<String, Object> o = mapper.findOrder(orderNo);
        if (o == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        return list(num(o.get("ORDER_ID")));
    }

    private static long num(Object v) { return v == null ? 0 : ((Number) v).longValue(); }
    private static String str(Object v) { return v == null ? null : v.toString(); }
}
