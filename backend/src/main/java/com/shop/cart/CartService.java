package com.shop.cart;

import com.shop.cart.CartMapper.Row;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.service.MemberWithdrawalListener;
import com.shop.member.wishlist.WishlistMapper;
import com.shop.product.domain.BagSku;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 회원의 서버 장바구니 (주문 2-1 A~2-9 A, OC-389 A). 로그인하지 않은 고객은 지금처럼 브라우저에 담고, 로그인하면 {@link #importLines}로 옮긴다.
 * 바꾸는 일은 모두 회원 행을 배타로 잠가 한 줄로 선다. 결제 완료는 주문 → 회원(공유) → 재고 → 장바구니 순이라 서로 막지 않는다.
 * 가격과 판매 상태는 저장하지 않고 열 때 읽는다. 담을 때 가격은 안내용이고 주문 금액이 아니다.
 */
@Service
public class CartService implements MemberWithdrawalListener {

    /** 브라우저 장바구니의 줄 수. 한 번에 옮길 수 있는 줄 수이기도 하다 (OC-369 A) */
    static final int BROWSER_ROWS = ProductQueryService.BAG_MAX_SKUS;
    static final int MAX_QTY = 99;

    /** @param source EXHIBITION이면 exhibitionNo. 비우거나 다른 값이면 직접 담은 것 */
    public record Add(Long skuId, Integer qty, String source, String exhibitionNo) {}
    public record Line(Long skuId, Integer qty) {}
    /** @param priceDropAmt 담을 때보다 내린 금액. 내리지 않았으면 null @param sku 지금 볼 수 없는 상품이면 null */
    public record Item(long cartId, long skuId, int qty, LocalDateTime changedAt, BigDecimal addedPriceAmt, BigDecimal priceDropAmt, String addedThumbnailUrl,
                       boolean restockRequested, BagSku sku) {}
    public record View(List<Item> items, int maxRows, int maxQty) {}
    /** @param skippedSkuIds 볼 수 없는 상품이라 옮기지 못한 것 */
    public record Imported(int movedCnt, List<Long> skippedSkuIds) {}

    /** 최근에 끝낸 옮기기. 서버를 다시 켜면 비고, 서버가 여러 대면 서로 모른다 */
    static final class Imports {
        private record Entry(Imported result, java.time.Instant until) {}
        private final Map<String, Entry> map = new java.util.LinkedHashMap<>() {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Imports.Entry> e) { return size() > 20_000; }
        };
        synchronized Imported get(String k, java.time.Instant now) {
            Entry e = map.get(k);
            return e == null || e.until().isBefore(now) ? null : e.result();
        }
        synchronized void put(String k, Imported r, java.time.Instant now) { map.put(k, new Entry(r, now.plus(java.time.Duration.ofDays(1)))); }
        synchronized void remove(String k) { map.remove(k); }
    }

    private final Imports imports = new Imports();
    private final CartMapper mapper;
    private final MemberAccountMapper members;
    private final ProductQueryService products;
    private final WishlistMapper exhibitions;
    private final com.shop.order.OrderPolicy policy;
    private final Clock clock;
    private final TransactionTemplate tx;

    public CartService(CartMapper mapper, com.shop.order.OrderPolicy policy, MemberAccountMapper members, ProductQueryService products, WishlistMapper exhibitions, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.policy = policy;
        this.members = members;
        this.products = products;
        this.exhibitions = exhibitions;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public View view(long memberId, SalesChannel channel) {
        List<Row> rows = mapper.list(memberId);
        Map<Long, BagSku> now = skus(channel, rows.stream().map(r -> r.skuId).toList());
        return new View(rows.stream().map(r -> {
            BagSku k = now.get(r.skuId);
            BigDecimal drop = k == null || k.salePriceAmt == null ? null : r.addedDisplayPriceAmt.subtract(k.salePriceAmt);
            return new Item(r.cartId, r.skuId, r.itemQty, r.lastCartActivityAt, r.addedDisplayPriceAmt, drop == null || drop.signum() <= 0 ? null : drop,
                    r.addedThumbnailUrl, "Y".equals(r.restockRequestedYn), k);
        }).toList(), policy.cartMemberMaxRows(), MAX_QTY);
    }

    /** 담기. 이미 있으면 수량을 더하고 담을 때 값을 지금 값으로 바꾼다 (OC-41 B) */
    public void add(long memberId, SalesChannel channel, Add in) {
        if (in == null || in.skuId() == null) throw invalid("담을 상품을 골라 주세요.");
        int qty = qty(in.qty() == null ? Integer.valueOf(1) : in.qty());
        BagSku k = buyable(channel, in.skuId());
        change("장바구니 담기", memberId, () -> {
            Row r = mapper.findBySku(memberId, k.skuId);
            if (r == null) {
                if (mapper.count(memberId) >= policy.cartMemberMaxRows()) throw full();
                r = new Row();
                r.memberId = memberId;
            }
            int sum = r.itemQty + qty;
            if (sum > MAX_QTY) throw new BusinessException(ErrorCode.CART_QTY_EXCEEDED, "한 상품은 " + MAX_QTY + "개까지 담을 수 있습니다.", Map.of("limit", MAX_QTY));
            r.itemQty = sum;
            Long exhibition = "EXHIBITION".equals(in.source()) && in.exhibitionNo() != null ? exhibitions.findLiveExhibitionId(in.exhibitionNo(), now()) : null;
            r.addedSourceTypeCd = exhibition == null ? "DIRECT" : "EXHIBITION";
            r.exhibitionId = exhibition;
            save(r, k);
            return null;
        });
    }

    public void changeQty(long memberId, long cartId, Integer qty) {
        int n = qty(qty);
        change("장바구니 수량", memberId, () -> {
            Row r = own(cartId, memberId);
            if (r.itemQty == n) return null;   // 바뀐 것이 없으면 마지막 활동 시각도 그대로 둔다
            r.itemQty = n;
            r.lastCartActivityAt = now();
            mapper.updateQty(r);
            return null;
        });
    }

    /** 사이즈나 컬러 바꾸기. 바꾼 옵션이 이미 담겨 있으면 그 줄에 더하고 이 줄은 지운다 (2-7 A) */
    public void changeSku(long memberId, SalesChannel channel, long cartId, Long skuId) {
        if (skuId == null) throw invalid("바꿀 옵션을 골라 주세요.");
        BagSku k = buyable(channel, skuId);
        change("장바구니 옵션", memberId, () -> {
            Row r = own(cartId, memberId);
            if (r.skuId == k.skuId) return null;
            Row same = mapper.findBySku(memberId, k.skuId);
            if (same != null) {
                same.itemQty = Math.min(MAX_QTY, same.itemQty + r.itemQty);
                mapper.delete(List.of(cartId), memberId);
                save(same, k);
            } else {
                save(r, k);
            }
            mapper.syncRestock(memberId, new Row());
            return null;
        });
    }

    /** 지우기. 없거나 남의 줄이면 아무 일도 없다 */
    public void remove(long memberId, List<Long> cartIds) {
        List<Long> ids = cartIds == null ? List.of() : cartIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty() || ids.size() > 1000) throw invalid("지울 줄을 1개에서 1,000" + "개까지 골라 주세요.");
        change("장바구니 지우기", memberId, () -> mapper.delete(ids, memberId));
    }

    /**
     * 브라우저에 담아 둔 줄을 로그인한 회원의 장바구니로 옮긴다 (2-2 A). 같은 상품은 수량을 더하되 1회 주문 한도와 99개를 넘지 않는다.
     * 품절이나 판매 중지여도 보이는 상품이면 옮긴다. 화면은 성공을 받은 뒤에 브라우저의 줄을 지운다.
     * 답을 잃고 다시 보내거나 두 창이 함께 보내도 요청 키가 같으면 한 번만 더하고 처음 결과를 돌려준다. 키는 이 서버의 메모리에 하루 둔다.
     * @param key 화면이 브라우저 장바구니와 함께 저장해 두고, 줄을 지울 때 새로 만드는 값
     */
    public Imported importLines(long memberId, SalesChannel channel, String key, List<Line> lines) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{8,64}")) throw invalid("요청 키(Idempotency-Key)는 영문, 숫자, -, _ 8~64자입니다.");
        if (lines == null || lines.isEmpty() || lines.size() > BROWSER_ROWS) throw invalid("옮길 줄은 1개에서 " + BROWSER_ROWS + "개까지입니다.");
        for (Line l : lines) {
            if (l == null || l.skuId() == null) throw invalid("옮길 상품을 확인해 주세요.");
            qty(l.qty());
        }
        Map<Long, Integer> want = lines.stream().collect(Collectors.toMap(Line::skuId, Line::qty, Integer::sum, java.util.LinkedHashMap::new));
        Map<Long, BagSku> skus = skus(channel, List.copyOf(want.keySet()));
        String done = memberId + ":" + key;
        boolean[] mine = {false};
        try {
            return change("장바구니 옮기기", memberId, () -> {
                Imported before = imports.get(done, clock.instant());   // 회원 행을 잠근 뒤에 본다. 앞의 요청이 끝난 다음이다
                if (before != null && !mine[0]) return before;
                Imported r = merge(memberId, want, skus);
                imports.put(done, r, clock.instant());
                mine[0] = true;
                return r;
            });
        } catch (RuntimeException e) {
            if (mine[0]) imports.remove(done);   // 되돌려졌으니 다시 보내면 옮긴다
            throw e;
        }
    }

    private Imported merge(long memberId, Map<Long, Integer> want, Map<Long, BagSku> skus) {
        int rows = mapper.count(memberId), moved = 0;
        int mergedMax = policy.cartMemberMaxRows() + BROWSER_ROWS;   // 합쳐서 상한을 넘어도 받고 지우지 않는다. 새로 담는 것만 막는다
        List<Long> skipped = new ArrayList<>();
        for (var e : want.entrySet()) {
            BagSku k = skus.get(e.getKey());
            Row r = k == null ? null : mapper.findBySku(memberId, k.skuId);
            if (k == null || k.salePriceAmt == null || (r == null && rows >= mergedMax)) {
                skipped.add(e.getKey());
                continue;
            }
            if (r == null) {
                r = new Row();
                r.memberId = memberId;
                r.addedSourceTypeCd = "DIRECT";
                rows++;
            }
            int limit = k.perOrderLimitQty == null ? MAX_QTY : Math.min(MAX_QTY, k.perOrderLimitQty);
            r.itemQty = Math.max(r.itemQty, Math.min(limit, r.itemQty + e.getValue()));   // 이미 한도보다 많이 담아 둔 것은 줄이지 않는다
            save(r, k);
            moved++;
        }
        mapper.syncRestock(memberId, new Row());
        return new Imported(moved, skipped);
    }

    /** 결제가 끝났다: 장바구니에서 온 주문이면 산 상품의 줄을 지운다. 주문한 뒤 담거나 바꾼 줄은 남긴다 (OC-389 A). 회원 행을 공유로 잠근 결제 트랜잭션 안에서 부른다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void ordered(long orderId, Long memberId) {
        if (memberId == null) return;
        List<Long> skus = mapper.findOrderedSkus(orderId);
        if (!skus.isEmpty()) mapper.deleteOrdered(orderId, memberId, skus);
    }

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) { mapper.deleteOfMember(memberId); }

    // ---------------------------------------------------------------- 도우미

    private <T> T change(String what, long memberId, Supplier<T> work) {
        return LockConflictRetry.run(what, () -> tx.execute(s -> ActorContext.callAs(Actor.member(memberId), () -> {
            MemberState m = members.lockMember(memberId);
            if (m == null || !"ACTIVE".equals(m.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "장바구니를 쓸 수 없는 회원 상태입니다.");
            return work.get();
        })));
    }

    private void save(Row r, BagSku k) {
        r.skuId = k.skuId;
        r.addedSalePriceAmt = k.salePriceAmt;
        r.addedDisplayPriceAmt = k.salePriceAmt;   // 모든 고객의 즉시 할인이 상품 화면에 붙으면 그 값으로 바꾼다 (OC-37 B)
        r.addedThumbnailUrl = k.thumbnailUrl;
        r.lastCartActivityAt = now();
        if (r.cartId == null) mapper.insert(r);
        else mapper.update(r);
    }

    private Row own(long cartId, long memberId) {
        Row r = mapper.find(cartId, memberId);
        if (r == null) throw new BusinessException(ErrorCode.CART_ITEM_NOT_FOUND, "장바구니에 없는 줄입니다.");
        return r;
    }

    private BagSku buyable(SalesChannel channel, long skuId) {
        BagSku k = skus(channel, List.of(skuId)).get(skuId);
        if (k == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품을 찾을 수 없습니다.");
        if (!k.purchasable) throw new BusinessException(ErrorCode.PRODUCT_NOT_ORDERABLE, "지금 살 수 없는 상품입니다.");
        return k;
    }

    private Map<Long, BagSku> skus(SalesChannel channel, List<Long> ids) {
        Map<Long, BagSku> out = new java.util.HashMap<>();
        for (int i = 0; i < ids.size(); i += ProductQueryService.BAG_MAX_SKUS)
            products.bagSkus(channel, ids.subList(i, Math.min(ids.size(), i + ProductQueryService.BAG_MAX_SKUS))).forEach(k -> out.put(k.skuId, k));
        return out;
    }

    private static int qty(Integer v) {
        if (v == null || v < 1 || v > MAX_QTY) throw invalid("수량은 1개에서 " + MAX_QTY + "개까지입니다.");
        return v;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static BusinessException invalid(String why) { return new BusinessException(ErrorCode.INVALID_REQUEST, why); }
    private BusinessException full() {
        int max = policy.cartMemberMaxRows();
        return new BusinessException(ErrorCode.CART_FULL, "장바구니에는 " + max + "줄까지 담을 수 있습니다.", Map.of("limit", max));
    }
}
