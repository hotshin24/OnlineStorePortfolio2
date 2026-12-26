package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inventory.service.StockQueryService;
import com.shop.inventory.service.StockQueryService.Availability;
import com.shop.order.OrderPolicy;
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

    /** totalCnt: 조건에 맞는 전체 상품 수, 첫 쪽(커서 없음)만 채우고 다음 쪽은 null (IM-396 A) */
    public record Page(List<ProductCard> items, String nextCursor, Integer totalCnt) {}

    private static final int MAX_SIZE = 100;
    private final ProductMapper mapper;
    private final Clock clock;
    private final StockQueryService stock;
    /** 배송비 조건은 주문 금액 계산과 같은 설정값을 읽는다 (IM-167 A) */
    private final OrderPolicy orderProps;

    public ProductQueryService(ProductMapper mapper, Clock clock, StockQueryService stock, OrderPolicy orderProps) {
        this.mapper = mapper;
        this.clock = clock;
        this.stock = stock;
        this.orderProps = orderProps;
    }

    /** 성별 조건 (구현 IM-355 A, IM-363 B): 그 성별 상품만, 공용은 조건이 없을 때만 */
    public enum Gender { MALE, FEMALE }

    public Page list(SalesChannel channel, String categoryPath, Gender gender, Sort sort, String cursor, int size) {
        return list(channel, categoryPath, gender, sort, cursor, size, null);
    }

    private Page list(SalesChannel channel, String categoryPath, Gender gender, Sort sort, String cursor, int size, List<Long> styleIds) {
        int n = Math.min(Math.max(size, 1), MAX_SIZE);
        LocalDateTime now = LocalDateTime.now(clock);
        Cursor c = cursor == null || cursor.isBlank() ? null : Cursor.decode(cursor, sort);
        List<ProductCard> rows = mapper.findCards(now, channel.name(), blankToNull(categoryPath), gender == null ? null : gender.name(), sort.name(),
                c == null ? null : c.time(), c == null ? null : c.price(), c == null ? null : c.id(), n + 1, null, styleIds);
        boolean more = rows.size() > n;
        List<ProductCard> items = more ? rows.subList(0, n) : rows;
        fill(now, channel, items);
        String next = more ? Cursor.of(sort, items.get(items.size() - 1)).encode() : null;
        Integer total = c == null ? mapper.countCards(now, channel.name(), blankToNull(categoryPath), gender == null ? null : gender.name(), styleIds) : null;
        return new Page(List.copyOf(items), next, total);
    }

    /** 정한 상품 안에서만 (고객 메뉴). 나머지는 list와 같다 */
    public Page listOf(SalesChannel channel, List<Long> styleIds, Gender gender, Sort sort, String cursor, int size) {
        if (styleIds.isEmpty()) return new Page(List.of(), null, cursor == null || cursor.isBlank() ? 0 : null);
        return list(channel, null, gender, sort, cursor, size, styleIds);
    }

    /** 카드의 컬러칩, 사이즈, 품절 */
    private void fill(LocalDateTime now, SalesChannel channel, List<ProductCard> items) {
        if (!items.isEmpty()) {
            Map<Long, ProductCard> byId = items.stream().collect(Collectors.toMap(p -> p.styleId, Function.identity()));
            Map<Long, ProductCard.ColorChip> chips = new java.util.LinkedHashMap<>();
            mapper.findColorChips(now, channel.name(), List.copyOf(byId.keySet())).forEach(ch -> {
                ch.discountRt = PriceBatchService.rate(ch.comparisonBasePriceAmt, ch.salePriceAmt);
                byId.get(ch.styleId).colors.add(ch);
                chips.put(ch.styleColorId, ch);
            });
            // 사이즈와 품절: 보이는 컬러의 보이는 SKU. 판정은 상세와 같다 (IM-41 A, 카드 담기 IM-356 B)
            items.forEach(p -> p.soldOut = true);
            if (!chips.isEmpty()) {
                List<ProductDetail.Sku> skus = mapper.findSkus(List.copyOf(chips.keySet()));
                Map<Long, Availability> av = stock.availability(skus.stream().map(k -> k.skuId).collect(Collectors.toSet()));
                for (ProductDetail.Sku k : skus) {
                    ProductCard.ColorChip ch = chips.get(k.styleColorId);
                    ProductCard p = byId.get(ch.styleId);
                    judge(now, k, ch.salePriceAmt, av.get(k.skuId), worst(p.saleStatusCd, ch.saleStatusCd, k.saleStatusCd),
                            SalePeriod.start(k.saleStartAt, ch.saleStartAt, p.saleStartAt), SalePeriod.end(k.saleEndAt, ch.saleEndAt, p.saleEndAt));
                    ProductCard.Size z = new ProductCard.Size();
                    z.skuId = k.skuId;
                    z.sizeCd = k.sizeCd;
                    z.salePriceAmt = k.salePriceAmt;
                    z.soldOut = k.soldOut;
                    z.purchasable = k.purchasable;
                    ch.sizes.add(z);
                    if (!k.soldOut) p.soldOut = false;
                }
            }
        }
    }

    /** 품번으로 지금의 카드. 고객에게 보이지 않는 상품은 빠지고, 순서는 준 순서 */
    public List<ProductCard> cards(SalesChannel channel, List<String> styleNos) {
        if (styleNos.isEmpty()) return List.of();
        LocalDateTime now = LocalDateTime.now(clock);
        List<ProductCard> rows = mapper.findCards(now, channel.name(), null, null, Sort.NEW.name(), null, null, null, styleNos.size(), styleNos, null);
        fill(now, channel, rows);
        Map<String, ProductCard> byNo = rows.stream().collect(Collectors.toMap(p -> p.styleNo, Function.identity()));
        return styleNos.stream().distinct().map(byNo::get).filter(java.util.Objects::nonNull).toList();
    }

    /** 품번 또는 품번:컬러 코드. 콤마로 잇는다 */
    private static final java.util.regex.Pattern CARD_REF = java.util.regex.Pattern.compile("([A-Za-z0-9-]{1,30})(?::([A-Za-z0-9]{0,10}))?");
    public static final int MAX_CARD_REFS = 30;

    /** 최근 본 상품처럼 화면이 정한 상품의 지금 카드. 순서는 준 순서이고, 보이지 않는 상품과 같은 상품의 되풀이는 빠진다 */
    public List<com.shop.product.domain.FeaturedCard> featuredCards(SalesChannel channel, String items) {
        String[] refs = items == null || items.isBlank() ? new String[0] : items.split(",", -1);
        if (refs.length == 0 || refs.length > MAX_CARD_REFS) throw new BusinessException(ErrorCode.INVALID_REQUEST, "상품은 1개에서 " + MAX_CARD_REFS + "개까지입니다.");
        Map<String, String> colorOf = new java.util.LinkedHashMap<>();
        for (String ref : refs) {
            java.util.regex.Matcher m = CARD_REF.matcher(ref);
            if (!m.matches()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "품번 또는 품번:컬러 코드로 적어 주세요.");
            colorOf.putIfAbsent(m.group(1), m.group(2) == null ? "" : m.group(2));
        }
        return cards(channel, List.copyOf(colorOf.keySet())).stream().map(p -> new com.shop.product.domain.FeaturedCard(p, p.colors.stream()
                .filter(c -> c.colorCd != null && c.colorCd.equals(colorOf.get(p.styleNo))).map(c -> c.styleColorId).findFirst().orElse(null))).toList();
    }

    /** @param materials 고시의 소재 글 원문. 적지 않은 상품은 null */
    public record SearchText(Long styleId, String materials, String summary) {}

    private static final tools.jackson.databind.json.JsonMapper NOTICE = tools.jackson.databind.json.JsonMapper.builder().build();

    /** 이미 보이는 것으로 고른 상품의 소재와 요약 설명 (AI-103 B) */
    public List<SearchText> searchTexts(List<Long> styleIds) {
        if (styleIds.isEmpty()) return List.of();
        return mapper.findStyleTexts(styleIds).stream().map(t -> new SearchText(t.styleId(), t.itemNoticeJson() == null ? null
                : NOTICE.readTree(t.itemNoticeJson()).properties().stream().filter(e -> e.getKey().contains("소재")).map(e -> e.getValue().asString("")).filter(v -> !v.isBlank()).findFirst().orElse(null),
                t.summaryDesc())).toList();
    }

    /** 여러 옷을 함께 파는 세트 상품의 품번. 코디에서 뺀다 (AI-127) */
    public java.util.Set<String> setStyleNos() { return new java.util.HashSet<>(mapper.findSetStyleNos()); }

    /** 컬러 코드 → 표준 컬러 계열 (고객 컬러 조건용) */
    public Map<String, String> colorFamilies() {
        return mapper.findColorFamilies().stream().collect(Collectors.toMap(ProductMapper.ColorFamily::colorCd, ProductMapper.ColorFamily::colorFamilyCd));
    }

    /** 고객 메뉴 트리 (IM-350 A): 대 → 중 → 소, 정렬 순. 스타일 수 0인 분류도 담고 화면이 숨긴다 */
    public List<com.shop.product.domain.CategoryNode> categories(SalesChannel channel) {
        List<com.shop.product.domain.CategoryNode> rows = mapper.findCategoryNodes(LocalDateTime.now(clock), channel.name());
        Map<String, com.shop.product.domain.CategoryNode> byPath = new java.util.HashMap<>();
        List<com.shop.product.domain.CategoryNode> roots = new java.util.ArrayList<>();
        for (var n : rows) {
            byPath.put(n.pathKey, n);
            var parent = n.parentPathKey == null ? null : byPath.get(n.parentPathKey);
            if (parent != null) parent.children.add(n);
            else if (n.level == 1) roots.add(n);  // 상위가 중지된 하위 분류는 메뉴에 걸 곳이 없어 뺀다
        }
        return roots;
    }

    /** 장바구니 쪽 배송비 안내 (구현 IM-451 A·IM-453 A): 주문 생성과 같은 설정값, 청약철회 기한 일수 */
    public DeliveryPolicy deliveryPolicy() {
        return new DeliveryPolicy(orderProps.baseDeliveryFee(), orderProps.freeShippingThreshold(), orderProps.returnDeliveryFee(),
                com.shop.order.service.ConsumerWithdrawalReturnService.CONSUMER_WITHDRAWAL_DAYS);
    }

    /**
     * @param baseDeliveryFeeAmt       기본 배송비 (IM-48 A)
     * @param freeShippingThresholdAmt 무료배송 기준 금액. null이면 기준 없음
     * @param returnDeliveryFeeAmt     단순 변심 반품 배송비 편도
     * @param withdrawalDays           청약철회 기한 (배송 완료부터 일수, OC-371 A)
     */
    public record DeliveryPolicy(long baseDeliveryFeeAmt, Long freeShippingThresholdAmt, long returnDeliveryFeeAmt, int withdrawalDays) {}

    public ProductDetail detail(SalesChannel channel, String styleNo) {
        LocalDateTime now = LocalDateTime.now(clock);
        ProductDetail d = mapper.findDetail(now, channel.name(), styleNo);
        if (d == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품을 찾을 수 없습니다.");
        d.itemNotice = DisplayContents.noticeForScreen(d.itemNotice);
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
                judge(now, k, c.salePriceAmt, av.get(k.skuId), worst(d.styleSaleStatusCd, c.saleStatusCd, k.saleStatusCd),
                        SalePeriod.start(k.saleStartAt, c.saleStartAt, d.styleSaleStartAt), SalePeriod.end(k.saleEndAt, c.saleEndAt, d.styleSaleEndAt));
                c.skus.add(k);
            }
            for (ProductDetail.Color c : d.colors) {
                c.discountRt = PriceBatchService.rate(c.comparisonBasePriceAmt, c.salePriceAmt);
                c.saleState = state(now, worst(d.styleSaleStatusCd, c.saleStatusCd), SalePeriod.start(c.saleStartAt, d.styleSaleStartAt), SalePeriod.end(c.saleEndAt, d.styleSaleEndAt));
                c.soldOut = c.skus.stream().allMatch(k -> k.soldOut);
                c.sizeMeasurementJson = SizeMeasurements.ofColor(d.sizeMeasurementJson, c);
                if (!c.soldOut) d.soldOut = false;
            }
        }
        d.storyStyles = storyStyles(now, channel, d.story);
        setLinks(now, channel, d);
        Set<Long> colorIds = d.colors.stream().map(x -> x.styleColorId).collect(Collectors.toSet());
        d.media = mapper.findMedia(now, channel.name(), d.styleId).stream()
                .filter(m -> m.styleColorId == null || colorIds.contains(m.styleColorId)).toList();
        return d;
    }

    /** 세트 구성품과 이 상품이 든 세트 (상품 PC-109 A, PC-157 A) */
    private void setLinks(LocalDateTime now, SalesChannel channel, ProductDetail d) {
        Set<Long> skuIds = d.colors.stream().flatMap(c -> c.skus.stream()).map(k -> k.skuId).collect(Collectors.toSet());
        if (skuIds.isEmpty()) return;
        d.setComponents = mapper.findSetComponents(now, channel.name(), skuIds);
        if (!d.setComponents.isEmpty()) {
            Map<Long, Availability> av = stock.availability(d.setComponents.stream().map(x -> x.componentSkuId).collect(Collectors.toSet()));
            for (ProductDetail.SetComponent x : d.setComponents) {
                Availability a = av.get(x.componentSkuId);
                x.soldOut = a == null || a.soldOut();
            }
        }
        d.partOfSets = mapper.findPartOfSets(now, channel.name(), skuIds);
    }

    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    /** STYLE INFO 품번 목록(`STORY_JSON.styleInfo`) → 보이는 상품, 저장 순서대로 (구현 IM-439 B). JSON이 깨졌으면 빈 목록 */
    private List<ProductDetail.StoryStyle> storyStyles(LocalDateTime now, SalesChannel channel, String story) {
        if (story == null || story.isBlank()) return new java.util.ArrayList<>();
        List<String> nos = new java.util.ArrayList<>();
        try {
            var info = JSON.readTree(story).get("styleInfo");
            if (info != null && info.isArray()) info.forEach(n -> { if (n.isString()) nos.add(n.asString()); });
        } catch (RuntimeException e) {
            return new java.util.ArrayList<>();
        }
        if (nos.isEmpty()) return new java.util.ArrayList<>();
        Map<String, ProductDetail.StoryStyle> found = mapper.findStoryStyles(now, channel.name(), nos).stream()
                .collect(Collectors.toMap(x -> x.styleNo, Function.identity()));
        return nos.stream().map(found::get).filter(java.util.Objects::nonNull).collect(Collectors.toCollection(java.util.ArrayList::new));
    }

    /** 장바구니 줄을 한 번에 읽을 수 있는 최대 SKU 수 = 브라우저 장바구니 줄 한도 (주문 OC-369 A) */
    public static final int BAG_MAX_SKUS = 50;

    /**
     * 장바구니 줄 (구현 IM-383 A): SKU ID 목록 → 이름·컬러·사이즈·썸네일·지금 가격·판매 상태·품절·구매 가능.
     * 보이지 않는 SKU(숨김, 비공개, 판매 중지 스타일)는 빠지고, 화면이 구매 불가로 본다.
     */
    public List<com.shop.product.domain.BagSku> bagSkus(SalesChannel channel, List<Long> skuIds) {
        List<Long> ids = skuIds == null ? List.of() : skuIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return List.of();
        if (ids.size() > BAG_MAX_SKUS) throw new BusinessException(ErrorCode.BAG_SKU_LIMIT_EXCEEDED, "한 번에 " + BAG_MAX_SKUS + "개까지 읽을 수 있습니다.");
        LocalDateTime now = LocalDateTime.now(clock);
        List<com.shop.product.domain.BagSku> rows = mapper.findBagSkus(now, channel.name(), ids);
        Map<Long, Availability> av = stock.availability(rows.stream().map(r -> r.skuId).collect(Collectors.toSet()));
        for (var r : rows) {
            ProductDetail.Sku k = new ProductDetail.Sku();
            k.skuId = r.skuId;
            k.extraPriceAmt = r.extraPriceAmt;
            judge(now, k, r.colorSalePriceAmt, av.get(r.skuId), worst(r.styleSaleStatusCd, r.colorSaleStatusCd, r.skuSaleStatusCd),
                    SalePeriod.start(r.skuSaleStartAt, r.colorSaleStartAt, r.styleSaleStartAt), SalePeriod.end(r.skuSaleEndAt, r.colorSaleEndAt, r.styleSaleEndAt));
            r.salePriceAmt = k.salePriceAmt;
            r.saleState = k.saleState;
            r.soldOut = k.soldOut;
            r.remainingQty = k.remainingQty;
            r.purchasable = k.purchasable;
        }
        // 같은 컬러의 보이는 사이즈 (구현 IM-450 A): 스타일·컬러 상태는 그 줄 값을 쓴다
        if (!rows.isEmpty()) {
            Map<Long, com.shop.product.domain.BagSku> byColor = new java.util.HashMap<>();
            rows.forEach(r -> byColor.putIfAbsent(r.styleColorId, r));
            List<ProductDetail.Sku> skus = mapper.findSkus(List.copyOf(byColor.keySet()));
            Map<Long, Availability> sav = stock.availability(skus.stream().map(k -> k.skuId).collect(Collectors.toSet()));
            Map<Long, List<ProductCard.Size>> sizes = new java.util.HashMap<>();
            for (ProductDetail.Sku k : skus) {
                var r = byColor.get(k.styleColorId);
                judge(now, k, r.colorSalePriceAmt, sav.get(k.skuId), worst(r.styleSaleStatusCd, r.colorSaleStatusCd, k.saleStatusCd),
                        SalePeriod.start(k.saleStartAt, r.colorSaleStartAt, r.styleSaleStartAt), SalePeriod.end(k.saleEndAt, r.colorSaleEndAt, r.styleSaleEndAt));
                ProductCard.Size z = new ProductCard.Size();
                z.skuId = k.skuId;
                z.sizeCd = k.sizeCd;
                z.salePriceAmt = k.salePriceAmt;
                z.soldOut = k.soldOut;
                z.purchasable = k.purchasable;
                sizes.computeIfAbsent(k.styleColorId, x -> new java.util.ArrayList<>()).add(z);
            }
            rows.forEach(r -> r.sizes = sizes.getOrDefault(r.styleColorId, new java.util.ArrayList<>()));
        }
        return rows;
    }

    /** 스타일 컬러 ID → 지금 모습. 보이지 않는 컬러도 {@code visible = false}로 담는다 (찜 목록에서 이름만 보임). 없는 ID는 빠진다 */
    public Map<Long, com.shop.product.domain.ColorItem> colorItems(SalesChannel channel, java.util.Collection<Long> styleColorIds) {
        if (styleColorIds.isEmpty()) return Map.of();
        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, com.shop.product.domain.ColorItem> out = mapper.findColorItems(now, channel.name(), styleColorIds).stream()
                .collect(Collectors.toMap(c -> c.styleColorId, Function.identity()));
        if (out.isEmpty()) return out;
        List<ProductDetail.Sku> skus = mapper.findSkus(List.copyOf(out.keySet()));
        Map<Long, Availability> av = stock.availability(skus.stream().map(k -> k.skuId).collect(Collectors.toSet()));
        for (ProductDetail.Sku k : skus) {
            var c = out.get(k.styleColorId);
            judge(now, k, c.salePriceAmt, av.get(k.skuId), worst(c.styleSaleStatusCd, c.colorSaleStatusCd, k.saleStatusCd),
                    SalePeriod.start(k.saleStartAt, c.colorSaleStartAt, c.styleSaleStartAt), SalePeriod.end(k.saleEndAt, c.colorSaleEndAt, c.styleSaleEndAt));
            c.skus.add(k);
        }
        for (var c : out.values()) {
            c.discountRt = PriceBatchService.rate(c.comparisonBasePriceAmt, c.salePriceAmt);
            c.saleStartAt = SalePeriod.start(c.colorSaleStartAt, c.styleSaleStartAt);
            c.saleState = state(now, worst(c.styleSaleStatusCd, c.colorSaleStatusCd), c.saleStartAt, SalePeriod.end(c.colorSaleEndAt, c.styleSaleEndAt));
            c.soldOut = c.skus.stream().allMatch(k -> k.soldOut);
        }
        return out;
    }

    /** 고객에게 보이는 사이즈의 컬러 ID. 숨긴 사이즈나 없는 번호면 null */
    public Long styleColorIdOf(long skuId) { return mapper.findStyleColorIdOfSku(skuId); }

    /**
     * SKU 한 줄의 최종가·판매 상태·품절·구매 가능 (상세와 카드가 같이 씀).
     * 판매 기간 = 스타일 ∩ 컬러 ∩ SKU (NULL이면 상위를 따름, PC-126 A, PC-139 A), 상위가 중지면 판매하지 않는다
     */
    private static void judge(LocalDateTime now, ProductDetail.Sku k, BigDecimal colorPrice, Availability a,
                              String status, LocalDateTime start, LocalDateTime end) {
        k.salePriceAmt = colorPrice == null ? null : colorPrice.add(k.extraPriceAmt == null ? BigDecimal.ZERO : k.extraPriceAmt);
        k.saleState = state(now, status, start, end);
        k.soldOut = a.soldOut();
        k.remainingQty = a.remainingQty();
        k.purchasable = "ON_SALE".equals(k.saleState) && k.salePriceAmt != null && !k.soldOut;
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
