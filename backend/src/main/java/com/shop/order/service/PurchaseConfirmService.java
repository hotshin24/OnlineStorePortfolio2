package com.shop.order.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.domain.*;
import com.shop.order.mapper.OrderMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 구매 확정 (7-5 A). 고객 확정(IM-112 A)과 자동 구매 확정 배치(IM-110 A, IM-111 A). 둘 다 주문 행 → 주문 상품 상세 행 순으로 잠그고
 * 상태가 배송 완료일 때만 확정한다 (OC-301 A). 적립금 확정은 2차라 하지 않는다.
 * <ul>
 *   <li>자동 확정: 저장된 예정일이 오늘이거나 지난 주문 상품. 예정일은 배송 완료 때 그때의 일수로 정해져 정책값이 바뀌어도 그대로다 (OC-396 A, STB-126). 그때의 기준을 알 수 없는 옛 상품은 V47이 배송 완료 + 31일을 저장했고(근거 MAX_PERIOD_EXCEPTION), 확정할 때 이력 사유로도 구분한다 (OC-398 A). 주문 1개 = 트랜잭션 1개 (IM-111 A). 이력에 기준 배송 완료 일시와
 *       기준 이력 행(바로 앞 배송 완료 행, OC-293 A·OC-302 A)과 배치 실행 ID. 시각 정정 처리 기록은 2차라 1차 기준은 늘 이력 행이다.</li>
 *   <li>진행 중 클레임이 있으면 건너뛰는 검사(OC-341 A)는 클레임이 2차라 아직 없다.</li>
 * </ul>
 */
@Service
public class PurchaseConfirmService {

    public static final String AUTO_JOB = "ORD_AUTO_PURCHASE_CONFIRM";
    /** 예외 기간으로 확정한 이력의 사유 */
    public static final String UNKNOWN_BASIS = "배송 완료 때의 확정 기준을 알 수 없어 배송 완료 + 31일로 확정 (OC-397 A)";

    private final OrderMapper mapper;
    private final OrderSummaryWriter summary;
    private final BatchRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PurchaseConfirmService(OrderMapper mapper, OrderSummaryWriter summary, BatchRunner runner,
                                  PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.summary = summary;
        this.runner = runner;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 고객 확정 (IM-112 A)

    /** 본인 주문의 배송 완료 주문 상품을 확정한다. 이미 확정이면 아무것도 하지 않는다 */
    @Transactional
    public void confirmByCustomer(long memberId, String orderNo, String orderItemNo) {
        Long orderId = mapper.findMemberOrderId(memberId, orderNo);
        if (orderId == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        List<OrderShipmentItem> items = mapper.lockShipmentItems(orderId);
        OrderShipmentItem it = items.stream().filter(i -> i.orderItemNo.equals(orderItemNo)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다."));
        if ("PURCHASE_CONFIRMED".equals(it.orderItemStatusCd)) return;
        if (!"DELIVERED".equals(it.orderItemStatusCd))
            throw new BusinessException(ErrorCode.ORDER_ITEM_NOT_CONFIRMABLE, "배송 완료된 주문 상품만 구매 확정할 수 있습니다. 지금 " + it.orderItemStatusCd);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        confirm(it, "CUSTOMER", now);
        OrderItemStatusHistRow h = hist(it, "CUSTOMER_ACTION", now);
        mapper.insertStatusHist(h);
        it.orderItemStatusCd = "PURCHASE_CONFIRMED";
        summary.resummarize(o, items);
    }

    // ---------------------------------------------------------------- 자동 구매 확정 배치 (IM-110 A, IM-111 A)

    @Scheduled(cron = "${shop.batch.schedule.ord-auto-purchase-confirm:0 0 2 * * *}", zone = "Asia/Seoul")
    @BatchJob(AUTO_JOB)
    public BatchRunRow autoConfirm() {
        return runner.run(AUTO_JOB, ctx -> {
            LocalDate today = ctx.now().toLocalDate();
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findAutoConfirmOrderIds(today, after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "ORDER:" + id, id -> tx.execute(s -> autoConfirmOrder(ctx, id, today)));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    private Outcome autoConfirmOrder(BatchContext ctx, long orderId, LocalDate today) {
        LocalDateTime now = ctx.now();
        OrderShipmentOrder o = mapper.lockForShipment(orderId);
        if (o == null || o.holdActive) {   // 보류 중인 주문은 풀릴 때까지 자동으로 확정하지 않는다 (CM-60 사용자 조건, OC-397 A). 고객이 직접 확정하는 것은 막지 않는다
            ctx.count("skipped_held");
            return Outcome.SKIPPED;
        }
        List<OrderShipmentItem> items = mapper.lockShipmentItems(orderId);
        // 반품 신청도 이 행들을 먼저 잠그므로, 잠근 뒤에 읽으면 신청과 확정이 서로를 놓치지 않는다. 클레임이 끝나면 다음 실행에서 확정한다 (STB-59, 대기-23 B)
        List<Long> claimed = mapper.findItemsWithOpenClaim(orderId);
        List<OrderShipmentItem> targets = items.stream().filter(i -> !claimed.contains(i.orderItemId))
                .filter(i -> "DELIVERED".equals(i.orderItemStatusCd) && i.deliveredAt != null && i.autoPurchaseConfirmDueDt != null && !i.autoPurchaseConfirmDueDt.isAfter(today)).toList();
        if (targets.isEmpty()) {   // 잠그기 전 사이에 되돌림·고객 확정·반품 신청이 먼저 됨
            ctx.count("skipped_changed");
            return Outcome.SKIPPED;
        }
        for (OrderShipmentItem it : targets) {
            OrderItemStatusHistRow basis = mapper.findLastItemHist(it.orderItemId);
            if (basis == null || !"DELIVERED".equals(basis.afterStatusCd))
                throw new IllegalStateException("주문 상품 " + it.orderItemId + "의 마지막 이력이 배송 완료 행이 아닙니다.");
            LocalDateTime basisDeliveredAt = it.deliveredAt;
            confirm(it, "AUTO", now);
            OrderItemStatusHistRow h = hist(it, "AUTO_CONFIRMATION", now);
            h.batchRunId = ctx.runId();
            h.autoConfirmBasisDeliveredAt = basisDeliveredAt;
            if ("MAX_PERIOD_EXCEPTION".equals(it.autoPurchaseConfirmBasisCd)) {   // 어느 근거로 확정했는지 이력에도 구분한다 (OC-397 A, OC-398 A)
                h.statusChangeReasonCn = UNKNOWN_BASIS;
                ctx.count("confirmed_unknown_basis");
            }
            h.autoConfirmBasisOrderItemStatusHistId = basis.orderItemStatusHistId;
            mapper.insertStatusHist(h);
            it.orderItemStatusCd = "PURCHASE_CONFIRMED";
            ctx.count("confirmed_items");
        }
        summary.resummarize(o, items);
        return Outcome.SUCCESS;
    }

    // ----------------------------------------------------------------

    private void confirm(OrderShipmentItem it, String methodCd, LocalDateTime now) {
        OrderItemDeliveryChange c = new OrderItemDeliveryChange();
        c.orderItemId = it.orderItemId;
        c.beforeStatusCd = it.orderItemStatusCd;
        c.afterStatusCd = "PURCHASE_CONFIRMED";
        c.rowVer = it.rowVer;
        c.expectDeliveredAt = it.deliveredAt;
        c.deliveredAt = it.deliveredAt;
        c.autoPurchaseConfirmDueDt = it.autoPurchaseConfirmDueDt;
        c.autoPurchaseConfirmBasisCd = it.autoPurchaseConfirmBasisCd;
        c.purchaseConfirmedAt = now;
        c.purchaseConfirmationMethodCd = methodCd;
        if (mapper.updateItemDelivery(c) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "주문 상품 " + it.orderItemId + "이 다른 처리에서 바뀌었습니다.");
        it.rowVer++;
        it.purchaseConfirmedAt = now;
    }

    private static OrderItemStatusHistRow hist(OrderShipmentItem it, String reasonCd, LocalDateTime at) {
        OrderItemStatusHistRow h = new OrderItemStatusHistRow();
        h.orderItemId = it.orderItemId;
        h.afterOrderItemRowVer = it.rowVer;
        h.beforeStatusCd = it.orderItemStatusCd;
        h.afterStatusCd = "PURCHASE_CONFIRMED";
        h.statusChangeReasonCd = reasonCd;
        h.statusChangedAt = at;
        return h;
    }
}
