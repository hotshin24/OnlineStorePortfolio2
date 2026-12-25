package com.shop.member.productalert;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.common.web.TimeCursor;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.productalert.ProductAlertMapper.Row;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.service.NotificationService;
import com.shop.product.domain.ColorItem;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 재입고·발매 알림 신청 (회원 C-402 A, 구현 IM-1504). 같은 대상은 한 행이고, 보낸 뒤 다시 신청하면 그 행을 대기로 되돌린다.
 * <p>잠금 순서는 회원 → 발송 행 → 신청 행이다. 신청과 취소는 회원 행을 배타로, 보내기는 공유로 잡아 서로 줄을 선다.
 * 그래서 취소한 뒤에 알림이 새로 만들어지지 않고, 동시에 여러 개를 신청해도 한도를 넘지 않는다.</p>
 */
@Service
public class ProductAlertService {

    public static final String REF = "MBR_PRODUCT_NOTIFICATION_REQUEST";
    static final String RESTOCK = "RESTOCK", LAUNCH = "LAUNCH", WAITING = "WAITING";
    static final Set<String> RESTOCK_SOURCES = Set.of("PRODUCT_DETAIL", "CART", "WISHLIST"), LAUNCH_SOURCES = Set.of("PRODUCT_DETAIL", "WISHLIST");
    static final int MAX_SIZE = 50;

    /** 재입고는 skuId, 발매는 styleColorId. 재입고의 컬러는 서버가 찾는다 */
    public record Input(String type, Long skuId, Long styleColorId, String source) {}

    public record Alert(long alertId, String type, String status, LocalDateTime requestedAt, LocalDateTime expiresAt) {}

    public record Created(Alert alert, boolean created) {}

    public record Item(long alertId, String type, String status, LocalDateTime requestedAt, LocalDateTime sentAt, LocalDateTime expiresAt, boolean available,
                       boolean canRequestAgain, String styleNo, String styleNm, long styleColorId, String colorCd, String colorDisplayNm, Long skuId, String sizeCd,
                       String thumbnailUrl) {}

    public record Page(List<Item> items, String nextCursor, Integer totalCount) {}

    public record RestockKey(long skuId, long alertId) {}

    public record LaunchKey(long styleColorId, long alertId) {}

    public record Keys(List<RestockKey> restock, List<LaunchKey> launch) {}

    private final ProductAlertMapper mapper;
    private final MemberAccountMapper members;
    private final MemberPolicy policy;
    private final ProductQueryService products;
    private final NotificationService notifications;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final com.shop.cart.CartMapper carts;

    public ProductAlertService(ProductAlertMapper mapper, MemberAccountMapper members, MemberPolicy policy, ProductQueryService products,
                               NotificationService notifications, Clock clock, PlatformTransactionManager tm, com.shop.cart.CartMapper carts) {
        this.carts = carts;
        this.mapper = mapper;
        this.members = members;
        this.policy = policy;
        this.products = products;
        this.notifications = notifications;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    static NotificationType typeOf(String type) { return RESTOCK.equals(type) ? NotificationType.MBR_RESTOCK : NotificationType.MBR_LAUNCH; }

    public Created request(long memberId, SalesChannel channel, Input in) {
        boolean restock = in != null && RESTOCK.equals(in.type());
        if (in == null || !restock && !LAUNCH.equals(in.type()) || (restock ? in.skuId() : in.styleColorId()) == null
                || in.source() == null || !(restock ? RESTOCK_SOURCES : LAUNCH_SOURCES).contains(in.source()))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "알림 신청 내용이 올바르지 않습니다.");
        Long colorId = restock ? products.styleColorIdOf(in.skuId()) : in.styleColorId();
        if (colorId == null) throw notFound();
        return LockConflictRetry.run("상품 알림 신청", () -> tx.execute(s -> ActorContext.callAs(Actor.member(memberId), () -> {
            Created c = save(memberId, channel, in, restock, colorId);
            if (restock) carts.syncRestock(memberId, new Row());   // 장바구니의 "신청함" 표시 (OC-49 B)
            return c;
        })));
    }

    private Created save(long memberId, SalesChannel channel, Input in, boolean restock, long colorId) {
        MemberState m = members.lockMember(memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "알림을 신청할 수 없는 회원 상태입니다.");
        Row old = mapper.findByTarget(memberId, in.type(), colorId, restock ? in.skuId() : null);
        if (old != null && (WAITING.equals(old.requestStatusCd) || "SEND_REQUESTED".equals(old.requestStatusCd))) {
            if (!old.requestSourceCd.equals(in.source())) {   // 마지막으로 신청한 화면 (주문 OC-53 A)
                old.requestSourceCd = in.source();
                mapper.updateSource(old);
            }
            return new Created(alert(old), false);
        }
        ColorItem c = products.colorItems(channel, List.of(colorId)).get(colorId);
        if (c == null || !c.visible) throw notFound();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Row r = old == null ? new Row() : old;
        if (restock) {
            checkRestock(c, in.skuId());
            int max = policy.restockRequestMaxCount();
            if (mapper.countOpenRestock(memberId) >= max)
                throw new BusinessException(ErrorCode.PRODUCT_ALERT_LIMIT_EXCEEDED, "재입고 알림은 " + max + "개까지 신청할 수 있습니다.", Map.of("limit", max));
            r.deleteDueAt = now.plusDays(policy.restockRequestValidDays());
        } else {
            if (!"COMING_SOON".equals(c.saleState)) throw new BusinessException(ErrorCode.PRODUCT_ALERT_ALREADY_ON_SALE, "이미 판매를 시작한 컬러입니다.");
            r.deleteDueAt = c.saleStartAt == null ? null : c.saleStartAt.plusDays(policy.restockSentRetentionDays());
        }
        r.memberId = memberId;
        r.notificationRequestTypeCd = in.type();
        r.styleColorId = colorId;
        r.skuId = restock ? in.skuId() : null;
        r.requestSourceCd = in.source();
        r.requestStatusCd = WAITING;
        r.requestedAt = now;
        r.statusChangedAt = now;
        if (old == null) mapper.insert(r);
        else if (mapper.reopen(r) != 1) throw new IllegalStateException("상품 알림 신청을 다시 열지 못함: " + r.productNotificationRequestId);
        return new Created(alert(r), old == null);
    }

    /** 지금 품절인 사이즈만. 판매가 끝난 것은 다시 들어오지 않으므로 없음으로, 판매 전이면 발매 알림의 몫이다 */
    private static void checkRestock(ColorItem c, long skuId) {
        ProductDetail.Sku k = c.skus.stream().filter(x -> x.skuId == skuId).findFirst().orElseThrow(ProductAlertService::notFound);
        if ("ENDED".equals(k.saleState)) throw notFound();
        if (!k.soldOut || "COMING_SOON".equals(k.saleState)) throw new BusinessException(ErrorCode.PRODUCT_ALERT_NOT_SOLD_OUT, "품절인 사이즈만 신청할 수 있습니다.");
    }

    /** 취소. 없거나 남의 신청이면 아무것도 하지 않는다. 아직 나가지 않은 알림도 함께 거둔다 */
    public void cancel(long memberId, long alertId) {
        LockConflictRetry.run("상품 알림 취소", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.member(memberId), () -> {
            members.lockMember(memberId);
            Row r = mapper.find(alertId);
            if (r == null || r.memberId != memberId) return;
            if (r.notificationSendId != null) notifications.withdraw(typeOf(r.notificationRequestTypeCd), REF, alertId, memberId);
            mapper.delete(alertId, memberId);
            carts.syncRestock(memberId, new Row());
        })));
    }

    public Keys keys(long memberId) {
        List<Row> rows = mapper.waiting(memberId);
        return new Keys(rows.stream().filter(r -> r.skuId != null).map(r -> new RestockKey(r.skuId, r.productNotificationRequestId)).toList(),
                rows.stream().filter(r -> r.skuId == null).map(r -> new LaunchKey(r.styleColorId, r.productNotificationRequestId)).toList());
    }

    public Page list(long memberId, SalesChannel channel, String cursor, int size) {
        int n = Math.min(Math.max(size, 1), MAX_SIZE);
        TimeCursor c = TimeCursor.decode(cursor);
        List<Row> rows = mapper.page(memberId, c == null ? null : c.at(), c == null ? null : c.id(), n + 1);
        boolean more = rows.size() > n;
        if (more) rows = rows.subList(0, n);
        Map<Long, ColorItem> items = products.colorItems(channel, rows.stream().map(r -> r.styleColorId).distinct().toList());
        return new Page(rows.stream().map(r -> item(r, items.get(r.styleColorId))).toList(),
                more ? new TimeCursor(rows.getLast().requestedAt, rows.getLast().productNotificationRequestId).encode() : null, c == null ? mapper.count(memberId) : null);
    }

    private static Item item(Row r, ColorItem c) {
        ProductDetail.Sku k = r.skuId == null ? null : c.skus.stream().filter(x -> x.skuId.equals(r.skuId)).findFirst().orElse(null);
        boolean available = c.visible && (r.skuId == null || k != null);
        boolean ended = "SENT".equals(r.requestStatusCd) || "FAILED".equals(r.requestStatusCd);
        boolean again = available && ended && (k == null ? "COMING_SOON".equals(c.saleState) : k.soldOut && !"ENDED".equals(k.saleState) && !"COMING_SOON".equals(k.saleState));
        return new Item(r.productNotificationRequestId, r.notificationRequestTypeCd, r.requestStatusCd, r.requestedAt, r.notificationSentAt, r.deleteDueAt, available, again,
                available ? c.styleNo : null, c.styleNm, r.styleColorId, available ? c.colorCd : null, c.colorDisplayNm, r.skuId, k == null ? null : k.sizeCd,
                available ? c.thumbnailUrl : null);
    }

    private static Alert alert(Row r) { return new Alert(r.productNotificationRequestId, r.notificationRequestTypeCd, r.requestStatusCd, r.requestedAt, r.deleteDueAt); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품을 찾을 수 없습니다."); }
}
