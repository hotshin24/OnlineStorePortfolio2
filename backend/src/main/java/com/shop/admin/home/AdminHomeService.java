package com.shop.admin.home;

import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminQueryService.OrderSearch;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.ShipmentSearch;
import com.shop.admin.service.AdminAuthorization;
import com.shop.claim.service.ReturnListService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.StyleAdminService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 홈 (관리자 29, 구현 IM-939 A·IM-940 B·IM-941 A).
 * <ul>
 *   <li>오늘의 할 일: 권한 있는 칸만 건수. 건수는 그 칸이 여는 목록과 같은 조건의 목록 서비스에서 센다 (담당 창고·브랜드 범위 그대로).
 *       숫자만이라 열람 사유·접속 기록을 남기지 않는다 (출고 정체 건수 IM-811 B와 같음).</li>
 *   <li>주문 처리 현황: 날짜별 결제 완료 주문(테스트 계정 제외)·창고 출발 출고·배송 완료 상품·구매 확정 상품.</li>
 *   <li>최근 발송 실패: 마지막 시도가 실패한 알림 5건, 종류·채널·사유·시각만.</li>
 * </ul>
 */
@Service
public class AdminHomeService {

    public static final int FLOW_MAX_DAYS = 31;
    static final int FAILED_DAYS = 7;
    static final int FAILED_LIMIT = 5;

    private final AdminHomeMapper mapper;
    private final AdminAuthorization authz;
    private final AdminQueryService queries;
    private final AdminPaymentQueryService payments;
    private final SupplyDeadlineService supply;
    private final StockExceptionService stockExceptions;
    private final StyleAdminService styles;
    private final PriceChangeService prices;
    private final ReturnListService returns;
    private final com.shop.admin.query.AdminStockMoveQueryService moves;
    private final Clock clock;

    public AdminHomeService(AdminHomeMapper mapper, AdminAuthorization authz, AdminQueryService queries, AdminPaymentQueryService payments,
                            SupplyDeadlineService supply, StockExceptionService stockExceptions, StyleAdminService styles,
                            PriceChangeService prices, ReturnListService returns, com.shop.admin.query.AdminStockMoveQueryService moves, Clock clock) {
        this.mapper = mapper;
        this.authz = authz;
        this.queries = queries;
        this.payments = payments;
        this.supply = supply;
        this.stockExceptions = stockExceptions;
        this.styles = styles;
        this.prices = prices;
        this.returns = returns;
        this.moves = moves;
        this.clock = clock;
    }

    /** 칸 코드 → 건수. 순서는 화면 순서. 권한이 없는 칸은 빠진다 */
    public record Todo(LocalDate baseDt, String roleNms, Map<String, Long> counts) {}

    @Transactional(readOnly = true)
    public Todo todo(long adminUserId) {
        Set<String> perms = Set.copyOf(authz.permissions(adminUserId));
        LocalDate today = LocalDate.now(clock);
        Map<String, Long> c = new LinkedHashMap<>();
        Paging one = new Paging(1, 1);
        if (perms.contains("ORD_ORDER:READ")) {
            c.put("PAYMENT_PENDING", queries.orders(new OrderSearch(null, null, "PAYMENT_PENDING", null, null, null, null), one).totalCnt());
            c.put("SUPPLY_OVERDUE", (long) supply.list(null, 1, 1).overdueCnt());
            c.put("ORDER_SHIPPED", queries.orders(new OrderSearch(null, null, "SHIPPED", null, null, null, null), one).totalCnt());
        }
        // 반품 도착 대기 (IM-958 A): 주문 조회면 전부, 출고 조회만이면 담당 창고에서 나간 상품만 (반품 목록과 같은 범위)
        if (perms.contains("ORD_ORDER:READ")) c.put("RETURN_WAITING", returns.waitingCount(null));
        else if (perms.contains("DLV_SHIPMENT:READ")) {
            List<Long> scopes = authz.warehouseScopes(adminUserId);
            c.put("RETURN_WAITING", returns.waitingCount(scopes.contains(-1L) ? null : scopes));
        }
        // 창고 이동에서 모자라 취소할지 정해야 하는 이동 (STB-109)
        if (perms.contains("ORD_ORDER:READ")) c.put("TRANSFER_SHORTAGE", moves.shortages(1, 1).totalCnt());
        if (perms.contains("DLV_SHIPMENT:READ")) {
            List<Long> scopes = authz.warehouseScopes(adminUserId);
            List<Long> ws = scopes.contains(-1L) ? null : scopes;
            for (String st : List.of("READY", "WAITING_STOCK", "WAREHOUSE_WORKING"))
                c.put("SHIPMENT_" + st, shipments(new ShipmentSearch(null, null, st, null, null, null, null, null, null, false, true, false, false, false, false, false, null), ws));
            c.put("SHIPMENT_HOLD", shipments(new ShipmentSearch(null, null, null, null, null, null, null, null, null, true, true, false, false, false, false, false, null), ws));
        }
        if (perms.contains("PAY_PAYMENT:READ")) {
            c.put("REFUND_DUE", mapper.countRefundsDue(today));
            Map<String, Object> ex = payments.exceptions(false);
            c.put("PAYMENT_EXCEPTION", (long) (((List<?>) ex.get("payments")).size() + ((List<?>) ex.get("cancels")).size()));
        }
        if (perms.contains("INV_STOCK:READ")) {
            List<Long> scopes = authz.warehouseScopes(adminUserId);
            c.put("STOCK_EXCEPTION", (long) stockExceptions.list(null, "CHECKING", scopes.contains(-1L) ? null : scopes, null, null).size());
        }
        if (perms.contains("PRD_STYLE:READ")) {
            c.put("STYLE_INSPECTION", styles.list(adminUserId, new StyleAdminService.Search(null, null, null, "REVIEW_REQUESTED", null, null, null), 1, 1).totalCnt());
            c.put("STYLE_REVISION", styles.list(adminUserId, new StyleAdminService.Search(null, null, null, "MODIFICATION_REQUESTED", null, null, null), 1, 1).totalCnt());
        }
        if (perms.contains("PRD_PRICE_CHANGE:READ"))
            c.put("PRICE_APPROVAL", prices.list(adminUserId, "ACTIVE", null, true, null, null, null, 1, 1).totalCnt());
        return new Todo(today, mapper.roleNames(adminUserId), c);
    }

    private long shipments(ShipmentSearch s, List<Long> scopes) {
        if (scopes != null && scopes.isEmpty()) return 0;
        return queries.shipments(s, new Paging(1, 1), scopes).totalCnt();
    }

    /** 날짜별 주문 처리 건수, 오늘까지 days일 (오래된 날짜부터, 건이 없는 날도 0으로) */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> orderFlow(int days) {
        if (days < 1 || days > FLOW_MAX_DAYS) throw new BusinessException(ErrorCode.INVALID_REQUEST, "일수는 1~" + FLOW_MAX_DAYS + "입니다.");
        LocalDate today = LocalDate.now(clock), from = today.minusDays(days - 1L);
        Map<String, Map<String, Object>> byDate = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("flowDt", d.toString());
            for (String k : List.of("paidOrderCnt", "shippedCnt", "deliveredItemCnt", "confirmedItemCnt")) r.put(k, 0L);
            byDate.put(d.toString(), r);
        }
        for (Map<String, Object> row : mapper.orderFlow(from.atStartOfDay(), today.plusDays(1).atStartOfDay())) {
            Map<String, Object> r = byDate.get(String.valueOf(row.get("flowDt")));
            if (r == null) continue;
            for (String k : List.of("paidOrderCnt", "shippedCnt", "deliveredItemCnt", "confirmedItemCnt"))
                r.put(k, row.get(k) == null ? 0L : ((Number) row.get(k)).longValue());
        }
        return List.copyOf(byDate.values());
    }

    public record FailedSends(int days, long totalCnt, List<Map<String, Object>> items) {}

    /** 최근 7일 마지막 시도가 실패한 알림 (IM-941 A) */
    @Transactional(readOnly = true)
    public FailedSends failedSends() {
        LocalDateTime from = LocalDate.now(clock).minusDays(FAILED_DAYS - 1L).atStartOfDay();
        return new FailedSends(FAILED_DAYS, mapper.countFailedSends(from), mapper.recentFailedSends(from, FAILED_LIMIT));
    }
}
