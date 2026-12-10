package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inventory.service.StockQueryService;
import com.shop.inventory.service.StockQueryService.Availability;
import com.shop.order.OrderProperties;
import com.shop.product.domain.ProductCard;
import com.shop.product.domain.ProductDetail;
import com.shop.product.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 고객 상품 목록·상세 (IM-32 B). 시각은 Clock 하나에서 얻어 한 요청 안의 판정이 같은 시각을 쓴다. */
@Service
@Transactional(readOnly = true)
public class ProductQueryService {

    public enum Sort { NEW, PRICE_ASC }

    public record Page(List<ProductCard> items, String nextCursor) {}

    private static final int MAX_SIZE = 100;
    private final ProductMapper mapper;
    private final Clock clock;
    private final StockQueryService stock;
    /** 배송비 조건은 주문 금액 계산과 같은 설정값을 읽는다 (IM-167 A) */
    private final OrderProperties orderProps;

    public ProductQueryService(ProductMapper mapper, Clock clock, StockQueryService stock, OrderProperties orderProps) {
        this.mapper = mapper;
        this.clock = clock;
        this.stock = stock;
        this.orderProps = orderProps;
    }

    public Page list(SalesChannel channel, String categoryPath, Sort sort, String cursor, int size) {
        int n = Math.min(Math.max(size, 1), MAX_SIZE);
        LocalDateTime now = LocalDateTime.now(clock);
        Cursor c = cursor == null || cursor.isBlank() ? null : Cursor.decode(cursor, sort);
        List<ProductCard> rows = mapper.findCards(now, channel.name(), blankToNull(categoryPath), sort.name(),
                c == null ? null : c.time(), c == null ? null : c.price(), c == null ? null : c.id(), n + 1);
        boolean more = rows.size() > n;
        List<ProductCard> items = more ? rows.subList(0, n) : rows;
        if (!items.isEmpty()) {
            Map<Long, ProductCard> byId = items.stream().collect(Collectors.toMap(p -> p.styleId, Function.identity()));
            mapper.findColorChips(now, List.copyOf(byId.keySet())).forEach(ch -> {
                ch.discountRt = PriceBatchService.rate(ch.compareBasePriceAmt, ch.salePriceAmt);
                byId.get(ch.styleId).colors.add(ch);
            });
            // 품절: 보이는 사이즈가 하나도 없거나 모두 품절 (IM-41 A)
            List<Map<String, Long>> skus = mapper.findCardSkus(now, List.copyOf(byId.keySet()));
            Map<Long, Availability> av = stock.availability(skus.stream().map(m -> m.get("skuId")).collect(Collectors.toSet()));
            items.forEach(p -> p.soldOut = true);
            for (Map<String, Long> m : skus) if (!av.get(m.get("skuId")).soldOut()) byId.get(m.get("styleId")).soldOut = false;
        }
        String next = more ? Cursor.of(sort, items.get(items.size() - 1)).encode() : null;
        return new Page(List.copyOf(items), next);
    }

    public ProductDetail detail(SalesChannel channel, String styleNo) {
        LocalDateTime now = LocalDateTime.now(clock);
        ProductDetail d = mapper.findDetail(now, channel.name(), styleNo);
        if (d == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품을 찾을 수 없습니다.");
        d.saleState = state(now, d.styleSaleStatusCd, d.styleSaleStartAt, d.styleSaleEndAt);
        d.deliveryFee = ProductDetail.DeliveryFee.of(orderProps.freeShippingThreshold(), orderProps.baseDeliveryFee(),
                orderProps.returnDeliveryFee(), d.deliveryTypeCd, d.bundleDeliveryYn);
        d.colors = mapper.findColors(now, d.styleId);
        d.soldOut = true;
        if (!d.colors.isEmpty()) {
            Map<Long, ProductDetail.Color> byId = d.colors.stream().collect(Collectors.toMap(x -> x.styleColorId, Function.identity()));
            List<ProductDetail.Sku> skus = mapper.findSkus(List.copyOf(byId.keySet()));
            Map<Long, Availability> av = stock.availability(skus.stream().map(k -> k.skuId).collect(Collectors.toSet()));
            for (ProductDetail.Sku k : skus) {
                ProductDetail.Color c = byId.get(k.styleColorId);
                k.salePriceAmt = c.salePriceAmt == null ? null : c.salePriceAmt.add(k.extraPriceAmt == null ? BigDecimal.ZERO : k.extraPriceAmt);
                // 판매 기간 = 스타일 ∩ 컬러 ∩ SKU (NULL이면 상위를 따름, PC-126 A, PC-139 A), 상위가 중지면 판매하지 않는다
                LocalDateTime start = first(k.saleStartAt, c.saleStartAt, d.styleSaleStartAt);
                LocalDateTime end = first(k.saleEndAt, c.saleEndAt, d.styleSaleEndAt);
                String status = worst(d.styleSaleStatusCd, c.saleStatusCd, k.saleStatusCd);
                k.saleState = state(now, status, start, end);
                Availability a = av.get(k.skuId);
                k.soldOut = a.soldOut();
                k.remainingQty = a.remainingQty();
                k.purchasable = "ON_SALE".equals(k.saleState) && k.salePriceAmt != null && !k.soldOut;
                c.skus.add(k);
            }
            for (ProductDetail.Color c : d.colors) {
                c.discountRt = PriceBatchService.rate(c.compareBasePriceAmt, c.salePriceAmt);
                c.saleState = state(now, worst(d.styleSaleStatusCd, c.saleStatusCd), first(c.saleStartAt, d.styleSaleStartAt), first(c.saleEndAt, d.styleSaleEndAt));
                c.soldOut = c.skus.stream().allMatch(k -> k.soldOut);
                if (!c.soldOut) d.soldOut = false;
            }
        }
        Set<Long> colorIds = d.colors.stream().map(x -> x.styleColorId).collect(Collectors.toSet());
        d.media = mapper.findMedia(now, channel.name(), d.styleId).stream()
                .filter(m -> m.styleColorId == null || colorIds.contains(m.styleColorId)).toList();
        return d;
    }

    /** 표시용 판매 상태. 상태 코드가 판매 중이어도 기간 밖이면 시작 전·종료 (PC-45 A: 종료 뒤에도 상태 코드는 그대로) */
    static String state(LocalDateTime now, String status, LocalDateTime start, LocalDateTime end) {
        if ("SUSPENDED".equals(status)) return "SUSPENDED";
        if ("DISCONTINUED".equals(status)) return "ENDED";
        if (end != null && !now.isBefore(end)) return "ENDED";
        if ("READY".equals(status) || start == null || now.isBefore(start)) return "COMING_SOON";
        return "ON_SALE";
    }

    /** 상위부터 가장 막힌 상태: 단종 > 중지 > 준비 > 판매 중 */
    static String worst(String... statuses) {
        List<String> order = List.of("DISCONTINUED", "SUSPENDED", "READY", "ON_SALE");
        String w = "ON_SALE";
        for (String s : statuses) if (s != null && order.indexOf(s) < order.indexOf(w)) w = s;
        return w;
    }

    @SafeVarargs
    private static <T> T first(T... v) {
        for (T x : v) if (x != null) return x;
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** 커서 = base64url("정렬|정렬 값|스타일 ID"). 정렬이 바뀌면 쓸 수 없다. */
    record Cursor(Sort sort, LocalDateTime time, BigDecimal price, Long id) {
        static Cursor of(Sort sort, ProductCard last) {
            return new Cursor(sort, last.firstDisplayedAt, last.salePriceAmt, last.styleId);
        }

        String encode() {
            String v = sort == Sort.PRICE_ASC ? String.valueOf(price) : time.toString();
            return Base64.getUrlEncoder().withoutPadding().encodeToString((sort + "|" + v + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String s, Sort expected) {
            try {
                String[] p = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8).split("\\|", -1);
                Sort sort = Sort.valueOf(p[0]);
                if (p.length != 3 || sort != expected) throw new IllegalArgumentException();
                long id = Long.parseLong(p[2]);
                return sort == Sort.PRICE_ASC ? new Cursor(sort, null, new BigDecimal(p[1]), id)
                        : new Cursor(sort, LocalDateTime.parse(p[1]), null, id);
            } catch (RuntimeException e) {
                throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 커서가 올바르지 않습니다. 처음부터 다시 불러오세요.");
            }
        }
    }
}
