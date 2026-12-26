package com.shop.member.wishlist;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.common.web.TimeCursor;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.wishlist.WishlistMapper.Row;
import com.shop.product.domain.ColorItem;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 찜 (회원 C-402 A, 구현 IM-1503). 컬러마다 한 건이고, 다시 찜하면 처음 찜한 때와 화면과 가격을 그대로 둔 채 성공한다.
 * <p>회원 행을 공유 잠금한 뒤 상태를 다시 본다. 탈퇴 확정이 회원 행을 배타로 잡고 찜을 지우므로, 그 뒤에 새 찜이 남지 않는다.</p>
 */
@Service
public class WishlistService {

    /** 이관(UNKNOWN)과 검색(검색 기능이 생길 때)은 화면에서 받지 않는다 */
    static final Set<String> SOURCES = Set.of("PRODUCT_DETAIL", "PRODUCT_LIST", "EXHIBITION", "RECOMMENDATION");
    static final int MAX_SIZE = 50;

    /** @param exhibitionNo source가 EXHIBITION일 때만 본다. 끝난 기획전이면 번호 없이 저장한다 */
    public record Input(String source, Long preferredSkuId, String exhibitionNo) {}

    public record Saved(long wishlistItemId, LocalDateTime wishlistedAt) {}

    public record Size(long skuId, String sizeCd, BigDecimal salePriceAmt, String saleState, boolean soldOut, boolean purchasable, Integer remainingQty) {}

    /**
     * savedPriceAmt는 찜했을 때의 판매가(모르면 null), droppedAmt는 지금 값이 그보다 낮을 때만 그 차이. 할인율(discountRt)은 이전 20일 최저가와 견준 다른 값이다.
     * available이 거짓이면 이름과 savedPriceAmt만 있고 나머지는 null. source는 찜한 화면이고, 지운 찜을 되돌릴 때 화면이 이 값을 그대로 다시 보낸다
     */
    public record Item(long wishlistItemId, long styleColorId, LocalDateTime wishlistedAt, String source, boolean available, String styleNo, String styleNm, String colorCd,
                       String colorDisplayNm, String thumbnailUrl, String hoverImageUrl, BigDecimal salePriceAmt, BigDecimal compareBasePriceAmt, Integer discountRt,
                       String saleState, LocalDateTime saleStartAt, Boolean soldOut, Long preferredSkuId, List<Size> sizes, BigDecimal savedPriceAmt, BigDecimal droppedAmt, Boolean priceAlert) {}

    /**
     * totalCount는 첫 쪽만.
     * @param priceAlertSending 가격 인하 알림을 실제로 보내는가. 거짓이면 켜 둘 수만 있고 아직 보내지 않는다
     * @param emailMarketingAgreed 지금 이메일 광고에 동의했는가. 거짓이면 켜 둔 알림도 쉰다
     */
    public record Page(List<Item> items, String nextCursor, Integer totalCount, boolean priceAlertSending, boolean emailMarketingAgreed) {}

    private final WishlistMapper mapper;
    private final MemberLockSupport locks;
    private final MemberAccountMapper members;
    private final ProductQueryService products;
    private final Clock clock;
    private final TransactionTemplate tx;

    private final PriceDropService priceDrops;

    public WishlistService(WishlistMapper mapper, MemberLockSupport locks, MemberAccountMapper members, ProductQueryService products, Clock clock, PlatformTransactionManager tm, PriceDropService priceDrops) {
        this.priceDrops = priceDrops;
        this.mapper = mapper;
        this.locks = locks;
        this.members = members;
        this.products = products;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public Saved add(long memberId, SalesChannel channel, long styleColorId, Input in) {
        if (in == null || in.source() == null || !SOURCES.contains(in.source())) throw invalid("찜한 화면이 올바르지 않습니다.");
        ColorItem c = products.colorItems(channel, List.of(styleColorId)).get(styleColorId);
        if (c == null || !c.visible) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품을 찾을 수 없습니다.");
        if (in.preferredSkuId() != null && c.skus.stream().noneMatch(k -> k.skuId.equals(in.preferredSkuId()))) throw invalid("이 컬러의 사이즈가 아닙니다.");
        try {
            return LockConflictRetry.run("찜", () -> save(memberId, channel, c, in));
        } catch (DuplicateKeyException e) {   // 같은 찜이 동시에 들어와 다른 쪽이 먼저 저장함
            Row r = mapper.find(memberId, styleColorId);
            if (r == null) throw e;
            return new Saved(r.wishlistItemId, r.wishlistedAt);
        }
    }

    private Saved save(long memberId, SalesChannel channel, ColorItem c, Input in) {
        return tx.execute(s -> ActorContext.callAs(Actor.member(memberId), () -> {
            locks.lockShared(memberId);
            if (!"ACTIVE".equals(members.findMember(memberId).memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "찜할 수 없는 회원 상태입니다.");
            Row old = mapper.find(memberId, c.styleColorId);
            if (old != null) return new Saved(old.wishlistItemId, old.wishlistedAt);
            Row r = new Row();
            r.memberId = memberId;
            r.styleColorId = c.styleColorId;
            r.wishlistedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            r.wishlistSourceCd = in.source();
            r.wishlistChannelCd = channel.name();
            r.preferredSkuId = in.preferredSkuId();
            r.wishlistedSalePriceAmt = c.salePriceAmt;
            r.wishlistedPriceHistId = c.priceHistId;
            if ("EXHIBITION".equals(in.source()) && in.exhibitionNo() != null) r.sourceExhibitionId = mapper.findLiveExhibitionId(in.exhibitionNo(), r.wishlistedAt);
            mapper.insert(r);
            return new Saved(r.wishlistItemId, r.wishlistedAt);
        }));
    }

    /** 없어도 성공. 아직 보내지 않은 가격 알림도 거둔다 */
    public void remove(long memberId, long styleColorId) {
        LockConflictRetry.run("찜 지우기", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.member(memberId), () -> {
            locks.lockShared(memberId);
            Row w = mapper.lock(memberId, styleColorId);
            if (w == null) return;
            priceDrops.forget(w);
            mapper.delete(memberId, styleColorId);
        })));
    }

    public List<Long> keys(long memberId) { return mapper.keys(memberId); }

    /** @param dropped 참이면 찜했을 때보다 값이 내린 것만. 건수도 그 수 */
    public Page list(long memberId, SalesChannel channel, String cursor, int size, boolean dropped) {
        int n = Math.min(Math.max(size, 1), MAX_SIZE);
        TimeCursor c = TimeCursor.decode(cursor);
        if (dropped) return droppedPage(memberId, channel, c, n);
        List<Row> rows = mapper.page(memberId, c == null ? null : c.at(), c == null ? null : c.id(), n + 1);
        boolean more = rows.size() > n;
        if (more) rows = rows.subList(0, n);
        Map<Long, ColorItem> items = products.colorItems(channel, rows.stream().map(r -> r.styleColorId).toList());
        return new Page(rows.stream().map(r -> item(r, items.get(r.styleColorId))).toList(),
                more ? new TimeCursor(rows.getLast().wishlistedAt, rows.getLast().wishlistItemId).encode() : null, c == null ? mapper.count(memberId) : null, priceDrops.sending(), priceDrops.emailAgreed(memberId));
    }

    private Page droppedPage(long memberId, SalesChannel channel, TimeCursor c, int n) {
        List<Row> all = mapper.dropped(memberId);
        Map<Long, ColorItem> colors = products.colorItems(channel, all.stream().map(r -> r.styleColorId).toList());
        List<Item> items = all.stream().map(r -> item(r, colors.get(r.styleColorId))).filter(i -> i.droppedAmt() != null).toList();
        List<Item> rest = c == null ? items : items.stream().filter(i -> i.wishlistedAt().isBefore(c.at()) || i.wishlistedAt().equals(c.at()) && i.wishlistItemId() < c.id()).toList();
        boolean more = rest.size() > n;
        List<Item> page = more ? rest.subList(0, n) : rest;
        return new Page(page, more ? new TimeCursor(page.getLast().wishlistedAt(), page.getLast().wishlistItemId()).encode() : null, c == null ? items.size() : null, priceDrops.sending(), priceDrops.emailAgreed(memberId));
    }

    private static Item item(Row r, ColorItem c) {
        if (!c.visible) return new Item(r.wishlistItemId, r.styleColorId, r.wishlistedAt, r.wishlistSourceCd, false, null, c.styleNm, null, c.colorDisplayNm,
                null, null, null, null, null, null, null, null, null, List.of(), r.wishlistedSalePriceAmt, null, alert(r));
        BigDecimal drop = r.wishlistedSalePriceAmt == null || c.salePriceAmt == null ? null : r.wishlistedSalePriceAmt.subtract(c.salePriceAmt);
        return new Item(r.wishlistItemId, r.styleColorId, r.wishlistedAt, r.wishlistSourceCd, true, c.styleNo, c.styleNm, c.colorCd, c.colorDisplayNm, c.thumbnailUrl, c.hoverImageUrl,
                c.salePriceAmt, c.comparisonBasePriceAmt, c.discountRt, c.saleState, c.saleStartAt, c.soldOut, r.preferredSkuId, c.skus.stream().map(WishlistService::size).toList(),
                r.wishlistedSalePriceAmt, drop == null || drop.signum() <= 0 ? null : drop, alert(r));
    }

    /** 찜할 때의 값을 모르면 켤 수 없어 null */
    private static Boolean alert(Row r) { return r.wishlistedSalePriceAmt == null ? null : "Y".equals(r.priceDropNotificationYn); }

    private static Size size(ProductDetail.Sku k) { return new Size(k.skuId, k.sizeCd, k.salePriceAmt, k.saleState, k.soldOut, k.purchasable, k.remainingQty); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.INVALID_REQUEST, m); }
}
