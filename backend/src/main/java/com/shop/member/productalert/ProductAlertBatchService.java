package com.shop.member.productalert;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.persistence.IdRow;
import com.shop.common.web.SalesChannel;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.service.StockQueryService;
import com.shop.inventory.service.StockQueryService.Increase;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.productalert.ProductAlertMapper.Row;
import com.shop.member.service.MemberLockSupport;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import com.shop.product.domain.ColorItem;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 재입고·발매 알림 보내기와 정리 (작업 88·89, 회원 C-402 A, 구현 IM-1505).
 * <p>재입고: 판매 가능 수량이 기준(3) 이상인 사이즈를, 신청한 뒤 정상 수량이 늘어난 원장마다 (늘어난 수량 × 배수)까지 신청한 순서로 보낸다.
 * 신청 1건 = 트랜잭션 1개이고, 대기 행을 잡아 알림 행을 만들며 "발송 요청"으로 바꾸므로 두 번 보내지 않는다.
 * 새 알림 종류라 {@code shop.member.product-alert.send-enabled}를 켜기 전에는 한 건도 보내지 않는다. 이미 보낸 것의 결과 반영은 켜짐과 상관없다.</p>
 */
@Service
public class ProductAlertBatchService implements NotificationBusinessApplier, com.shop.member.service.MemberWithdrawalListener {

    public static final String SEND_JOB = "MBR_PRODUCT_NOTIFICATION_SEND", PURGE_JOB = "MBR_PRODUCT_NOTIFICATION_PURGE";
    private static final Logger log = LoggerFactory.getLogger(ProductAlertBatchService.class);
    private static final DateTimeFormatter KEY_AT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSSSSS");
    private static final int CHUNK = 100;

    private final BatchRunner runner;
    private final ProductAlertMapper mapper;
    private final MemberLockSupport locks;
    private final MemberAccountMapper members;
    private final MemberPolicy policy;
    private final InventoryPolicy stockPolicy;
    private final StockQueryService stock;
    private final ProductQueryService products;
    private final NotificationService notifications;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate newTx;
    private final boolean sendEnabled;
    private final com.shop.cart.CartMapper carts;
    private final com.shop.member.setting.MemberSettingService settings;
    /** 보내는 시간대를 보는 시계. 시험에서 바꾼다 */
    Clock hours;

    public ProductAlertBatchService(BatchRunner runner, ProductAlertMapper mapper, MemberLockSupport locks, MemberAccountMapper members, MemberPolicy policy,
                                    InventoryPolicy stockPolicy, StockQueryService stock, ProductQueryService products, NotificationService notifications, Clock clock,
                                    PlatformTransactionManager tm, @Value("${shop.member.product-alert.send-enabled:false}") boolean sendEnabled,
                                    com.shop.cart.CartMapper carts, com.shop.member.setting.MemberSettingService settings) {
        this.carts = carts;
        this.settings = settings;
        this.runner = runner;
        this.mapper = mapper;
        this.locks = locks;
        this.members = members;
        this.policy = policy;
        this.stockPolicy = stockPolicy;
        this.stock = stock;
        this.products = products;
        this.notifications = notifications;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
        this.newTx = new TransactionTemplate(tm);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.sendEnabled = sendEnabled;
        this.hours = clock;
    }

    // ---------------------------------------------------------------- 보내기

    @Scheduled(fixedDelayString = "${shop.batch.schedule.mbr-product-notification-send:PT5M}", initialDelayString = "${shop.batch.schedule.mbr-product-notification-send:PT5M}")
    @BatchJob(SEND_JOB)
    public BatchRunRow send() {
        return runner.run(SEND_JOB, ctx -> {
            ctx.each(mapper.findFailedSends(ctx.pageSize()), r -> "ALERT:" + r.productNotificationRequestId, r -> tx.execute(s -> {
                r.statusChangedAt = ctx.now();
                r.deleteDueAt = ctx.now().plusDays(policy.restockSentRetentionDays());
                if (mapper.markFailed(r) != 1) return Outcome.SKIPPED;
                carts.syncRestock(mapper.find(r.productNotificationRequestId).memberId, new Row());
                ctx.count("failed");
                return Outcome.SUCCESS;
            }));
            if (!sendEnabled) {
                ctx.count("sendDisabled");
                return;
            }
            if (!AlertHours.open(hours)) {   // 밤에 들어온 것은 아침에, 그때의 재고로 보낸다
                ctx.count("outOfHours");
                return;
            }
            long after = 0;
            for (List<Long> skus; !(skus = mapper.findWaitingSkus(after, ctx.pageSize())).isEmpty(); after = skus.getLast())
                ctx.each(skus, id -> "SKU:" + id, id -> count(ctx, "restock", sendRestock(id)));
            after = 0;
            for (List<Long> colors; !(colors = mapper.findWaitingLaunchColors(after, ctx.pageSize())).isEmpty(); after = colors.getLast())
                ctx.each(colors, id -> "COLOR:" + id, id -> count(ctx, "launch", sendLaunch(id)));
        });
    }

    private static Outcome count(BatchRunner.BatchContext ctx, String name, int n) {
        for (int i = 0; i < n; i++) ctx.count(name);
        return n > 0 ? Outcome.SUCCESS : Outcome.SKIPPED;
    }

    /** @return 이번에 알림을 만든 수 */
    int sendRestock(long skuId) {
        if (stock.availability(List.of(skuId)).get(skuId).orderableQty() < stockPolicy.restockNotifyMinQty()) return 0;
        Long colorId = products.styleColorIdOf(skuId);
        ColorItem c = colorId == null ? null : visibleSomewhere(colorId);
        ProductDetail.Sku k = c == null ? null : c.skus.stream().filter(x -> x.skuId == skuId).findFirst().orElse(null);
        if (k == null || !k.purchasable) return 0;
        LocalDateTime first = mapper.firstWaitingAt(skuId);
        if (first == null) return 0;
        int sent = 0;
        for (Increase in : stock.normalIncreases(skuId, first)) {
            int left = (int) Math.min(CHUNK * 100L, (long) in.qty() * policy.restockSendMultiplier() - mapper.countByLedger(in.stockLedgerId()));
            while (left > 0) {
                List<Long> ids = mapper.findWaitingBySku(skuId, in.createdAt(), Math.min(left, CHUNK));
                int n = 0;
                for (long id : ids) if (sendOne(id, in.stockLedgerId(), Map.of("상품명", c.styleNm, "옵션명", c.colorDisplayNm + " " + k.sizeCd))) n++;
                sent += n;
                left -= n;
                if (n == 0 || ids.size() < CHUNK) break;
            }
        }
        return sent;
    }

    int sendLaunch(long styleColorId) {
        ColorItem c = visibleSomewhere(styleColorId);
        if (c == null || !"ON_SALE".equals(c.saleState)) return 0;
        int sent = 0;
        long after = 0;
        for (List<Long> ids; !(ids = mapper.findWaitingByColor(styleColorId, after, CHUNK)).isEmpty(); after = ids.getLast())
            for (long id : ids) if (sendOne(id, null, Map.of("상품명", c.styleNm, "컬러명", c.colorDisplayNm))) sent++;
        return sent;
    }

    /** 신청 하나. 회원 행 → 신청 행 순서로 잠가 취소, 다시 신청, 탈퇴 확정과 줄을 선다 */
    boolean sendOne(long id, Long ledgerId, Map<String, String> vars) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            Row r = mapper.find(id);
            if (r == null) return false;
            locks.lockShared(r.memberId);
            MemberState m = members.findMember(r.memberId);
            if (m == null || !"ACTIVE".equals(m.memberStatusCd) || !receives(r) || missedWhilePaused(r) || mapper.lockWaiting(id, r.requestedAt) == null) return false;
            NotificationType type = ProductAlertService.typeOf(r.notificationRequestTypeCd);
            String key = type.name() + ":" + id + ":" + KEY_AT.format(r.requestedAt);
            int before = notifications.countRequests(key);   // 보내기 직전에 조건이 사라져 대기로 돌아온 신청은 키가 달라야 다시 보낸다
            r.notificationSendId = notifications.request(type, Recipient.member(r.memberId), before == 0 ? key : key + ":" + before,
                    ProductAlertService.REF, id, vars);
            r.sourceStockLedgerId = ledgerId;
            r.statusChangedAt = now();
            r.deleteDueAt = r.statusChangedAt.plusDays(policy.restockSentRetentionDays());
            if (mapper.markSendRequested(r) != 1) throw new IllegalStateException("상품 알림 신청을 발송 요청으로 바꾸지 못함: " + id);
            return true;
        }));
    }

    /** 채널 가운데 하나라도 보이는 곳이 있으면 그 모습 */
    private ColorItem visibleSomewhere(long styleColorId) {
        for (SalesChannel ch : SalesChannel.values()) {
            ColorItem c = products.colorItems(ch, List.of(styleColorId)).get(styleColorId);
            if (c != null && c.visible) return c;
        }
        return null;
    }

    // ---------------------------------------------------------------- 보내기 직전 (사용자 답 2026-12-25 11:33, 알림시간 A)

    /**
     * 시간대, 신청 취소, 회원 상태, 재고와 판매 상태를 다시 본다.
     * 회원의 수신 설정도 본다. 끈 동안에는 보내지 않고 신청은 남긴다 (C-250 A).
     */
    @Override
    public Hold beforeSend(NotificationSendRow row) {
        Row r = row.businessRefId == null ? null : mapper.find(row.businessRefId);
        if (!sendEnabled || r == null || !"SEND_REQUESTED".equals(r.requestStatusCd) || !r.notificationSendId.equals(notifications.firstAttemptId(row.sendKeyVal))) return new Hold(null);
        Duration wait = AlertHours.untilOpen(hours);
        if (!wait.isZero()) return new Hold(now().plus(wait));
        MemberState m = members.findMember(r.memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd) || !receives(r)) return new Hold(null);
        ColorItem c = visibleSomewhere(r.styleColorId);
        if (c == null) return new Hold(null);
        if (r.skuId == null) return "ON_SALE".equals(c.saleState) ? null : new Hold(null);
        return c.skus.stream().anyMatch(k -> k.skuId.equals(r.skuId) && k.purchasable) ? null : new Hold(null);
    }

    /** 수신을 다시 켤 때 이미 팔고 있던 발매. 판매 시작이 다시 잡히면 그때 보낸다. 재입고는 고르는 조회가 켠 뒤의 입고만 본다 (IM-1578 A) */
    private boolean missedWhilePaused(Row r) {
        if (r.skuId != null || !r.statusChangedAt.isAfter(r.requestedAt)) return false;
        ColorItem c = visibleSomewhere(r.styleColorId);
        return c == null || c.saleStartAt == null || !c.saleStartAt.isAfter(r.statusChangedAt);
    }

    private boolean receives(Row r) {
        var s = settings.notifications(r.memberId);
        return r.skuId == null ? s.launch() : s.restock();
    }

    /** 조건이 사라져 보내지 않은 신청은 다시 기다린다. 다음 입고나 판매 시작 때 받는다. 취소한 신청은 행이 없어 그대로다 */
    @Override
    public void onSuppressed(NotificationSendRow row) {
        Row r = mapper.find(row.businessRefId);
        if (r == null) return;
        r.notificationSendId = notifications.firstAttemptId(row.sendKeyVal);
        r.statusChangedAt = waitsFrom(r);
        r.deleteDueAt = r.skuId == null ? null : r.requestedAt.plusDays(policy.restockRequestValidDays());   // 발매는 매일 정리가 판매 시작으로 다시 채운다
        mapper.backToWaiting(r);
    }

    /**
     * 돌아온 신청이 언제부터의 소식을 받나. 발매와, 재고는 있는데 화면에서만 잠깐 내려간 재입고는 그 소식을 다시 받을 수 있게 그 입고 직전으로 둔다.
     * 품절로 돌아온 재입고는 지금부터 기다려 다음 입고 때 받는다. 수신을 꺼서 돌아온 것은 다시 켤 때 그때로 바뀐다.
     */
    private LocalDateTime waitsFrom(Row r) {
        if (r.skuId == null) return r.requestedAt;
        LocalDateTime in = r.sourceStockLedgerId == null ? null : stock.ledgerCreatedAt(r.sourceStockLedgerId);
        return in == null || stock.availability(List.of(r.skuId)).get(r.skuId).orderableQty() <= 0 ? now() : in.minusNanos(1000);
    }

    // ---------------------------------------------------------------- 결과 반영 (알림 NT-19 A)

    @Override
    public boolean supports(String typeCd) { return NotificationType.MBR_RESTOCK.name().equals(typeCd) || NotificationType.MBR_LAUNCH.name().equals(typeCd); }

    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) {
        Row r = new Row();
        r.productNotificationRequestId = row.businessRefId;
        r.notificationSendId = notifications.firstAttemptId(row.sendKeyVal);   // 대체 채널로 간 행도 처음 요청 번호로 찾는다
        r.statusChangedAt = now();
        r.notificationSentAt = at;
        r.deleteDueAt = at.plusDays(policy.restockSentRetentionDays());
        if (mapper.markSent(r) == 1) carts.syncRestock(row.memberId, new Row());   // 0행이면 취소했거나 다시 신청한 뒤에 온 옛 결과
    }

    // ---------------------------------------------------------------- 지우기

    /** 탈퇴 확정: 찜과 신청을 바로 지운다 (28-4, C-402 A) */
    @Override
    public void onWithdrawn(long memberId, LocalDateTime at) { mapper.forget(memberId); }

    @Scheduled(cron = "${shop.batch.schedule.mbr-product-notification-purge:0 15 4 * * *}", zone = "Asia/Seoul")
    @BatchJob(PURGE_JOB)
    public BatchRunRow purge() {
        return runner.run(PURGE_JOB, ctx -> ctx.each(List.of("LAUNCH_DUE", "DISCONTINUED", "DUE"), x -> x, step -> {
            int n = switch (step) {
                case "LAUNCH_DUE" -> tx.execute(s -> mapper.refreshLaunchDue(policy.restockSentRetentionDays(), new IdRow(0)));
                case "DISCONTINUED" -> tx.execute(s -> mapper.deleteDiscontinued(null, null, null) + mapper.deleteDiscontinuedWishes(null, null));
                default -> {
                    int sum = 0;
                    for (Integer d; (d = tx.execute(s -> mapper.deleteDue(ctx.now(), 1000))) > 0; ) sum += d;
                    tx.executeWithoutResult(s -> carts.clearStaleRestock(new Row()));   // 신청을 지운 장바구니 표시도 끈다 (OC-49 B)
                    yield sum;
                }
            };
            ctx.note("steps", Map.of("step", step, "rows", n));
            return Outcome.SUCCESS;
        }));
    }

    /** 단종은 바로 지운다 (상품 42 세부 B). 단종이 커밋된 뒤 따로 지우고, 실패하면 매일 정리가 다시 지운다 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDiscontinued(StyleLifecycleService.Discontinued e) {
        try {
            newTx.executeWithoutResult(s -> {
                mapper.deleteDiscontinued(e.styleId(), e.styleColorId(), e.skuId());
                if (e.skuId() == null) mapper.deleteDiscontinuedWishes(e.styleId(), e.styleColorId());
            });
        } catch (RuntimeException x) {
            log.warn("단종한 상품의 찜과 알림 신청을 지우지 못함. 매일 정리가 다시 지운다: {}", e, x);
        }
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
