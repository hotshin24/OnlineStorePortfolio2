package com.shop.display.service;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.shop.common.web.SalesChannel;
import com.shop.display.domain.DisplayRows.*;
import com.shop.display.mapper.DisplayMapper;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.shop.display.service.DisplayQueryService.*;

/**
 * 고객이 읽는 코디, 룩북, 매거진. 진행 중인 게시 버전만 읽는다.
 * 나온 상품은 읽을 때마다 상품 쪽에 다시 물어, 내려간 상품은 사진의 점과 상품 목록 두 곳에서 함께 빠진다.
 */
@Service
public class StoryQueryService {

    public record StoryView(String contentNo, String type, String title, String summary, String imageUrl, String imageAlt, String disclosure, LocalDateTime postedAt) {}
    /** 점을 찍을 자리. 이름과 가격은 products의 같은 컬러에서 읽는다 */
    public record Tag(long styleColorId, BigDecimal x, BigDecimal y, String wornSize) {}
    public record Image(String url, int width, int height, String alt, String caption, List<Tag> tags) {}
    public record Block(String kind, String text, List<Image> images, List<Long> styleColorIds) {}
    public record StoryProduct(@JsonUnwrapped ProductCard card, long featuredStyleColorId, String wornSize) {}
    public record StoryDetail(@JsonUnwrapped StoryView head, List<Block> blocks, List<StoryProduct> products) {}
    public record StoryPage(List<StoryView> items, String nextCursor, Integer totalCount, List<String> types) {}
    public record StoryLink(String contentNo, String title, String imageUrl) {}

    private static final Logger log = LoggerFactory.getLogger(StoryQueryService.class);
    private static final List<String> TYPES = List.of("LOOK", "LOOKBOOK", "MAGAZINE");
    private static final int OF_PRODUCT_MAX = 4;

    private final DisplayMapper mapper;
    private final ProductQueryService products;
    private final DisplayFlowService flow;

    public StoryQueryService(DisplayMapper mapper, ProductQueryService products, DisplayFlowService flow) {
        this.mapper = mapper;
        this.products = products;
        this.flow = flow;
    }

    private record Open(Version version, JsonNode json) {}

    private List<Open> open(SalesChannel channel) {
        List<Open> result = new ArrayList<>();
        for (Version v : mapper.findOpenAll(Kind.CONTENT, flow.now())) {
            JsonNode c;
            try {
                c = json(v);
            } catch (tools.jackson.core.JacksonException e) {
                warnInvalid(v);
                continue;
            }
            if (!readable(c) || v.firstStartAt == null) {
                warnInvalid(v);
                continue;
            }
            if (on(c, channel)) result.add(new Open(v, c));
        }
        return List.copyOf(result);
    }

    private static void warnInvalid(Version v) {
        log.warn("Skipping malformed story snapshot: contentId={}, publishHistId={}", v.displayContentId, v.displayPublishHistId);
    }

    /** 고객 조회에서 사용하는 구조를 검사한다. 잘못된 한 게시물이 다른 게시물을 막지 않는다. */
    private static boolean readable(JsonNode c) {
        if (c == null || !c.isObject() || !text(c, "contentNo") || !text(c, "title")
                || !text(c, "image") || !text(c, "type") || !TYPES.contains(str(c, "type"))
                || c.get("blocks") == null || !c.get("blocks").isArray() || c.get("blocks").isEmpty()) return false;
        if (!nil(c, "channels") && (!c.get("channels").isArray()
                || c.get("channels").valueStream().anyMatch(x -> !x.isString()))) return false;
        for (String key : List.of("summary", "alt", "disclosure"))
            if (!nil(c, key) && !c.get(key).isString()) return false;
        for (JsonNode b : c.get("blocks")) {
            if (!b.isObject() || !text(b, "kind")) return false;
            for (String key : List.of("heading", "body", "alt", "caption"))
                if (!nil(b, key) && !b.get(key).isString()) return false;
            String kind = str(b, "kind");
            if ("TEXT".equals(kind)) {
                if (!text(b, "body") || !nil(b, "products")) return false;
                continue;
            }
            if (!List.of("PHOTO", "PRODUCTS").contains(kind)
                    || "PHOTO".equals(kind) && !text(b, "image")
                    || b.get("products") == null || !b.get("products").isArray()) return false;
            for (JsonNode p : b.get("products")) {
                if (!p.isObject() || !text(p, "styleNo") || p.get("styleColorId") == null
                        || !p.get("styleColorId").isIntegralNumber() || !p.get("styleColorId").canConvertToLong()
                        || p.get("styleColorId").asLong() <= 0) return false;
                if (!nil(p, "wornSize") && !p.get("wornSize").isString()) return false;
                if (nil(p, "x") != nil(p, "y")) return false;
                if (!nil(p, "x") && (!p.get("x").isNumber() || !p.get("y").isNumber())) return false;
            }
        }
        return true;
    }

    private static boolean text(JsonNode c, String key) {
        return !nil(c, key) && c.get(key).isString() && !str(c, key).isBlank();
    }

    @Transactional(readOnly = true)
    public StoryPage list(SalesChannel channel, String type, String cursor, Integer size) {
        List<StoryView> all = open(channel).stream().map(o -> head(o.version, o.json))
                .sorted(Comparator.comparing(StoryView::postedAt).reversed().thenComparing(StoryView::contentNo, Comparator.reverseOrder())).toList();
        Set<String> used = all.stream().map(StoryView::type).collect(Collectors.toSet());
        Page<StoryView> p = page(all.stream().filter(s -> type == null || type.isBlank() || type.equals(s.type)).toList(), StoryView::contentNo, cursor, size == null ? 12 : size);
        return new StoryPage(p.items(), p.nextCursor(), p.totalCount(), TYPES.stream().filter(used::contains).toList());
    }

    @Transactional(readOnly = true)
    public StoryDetail story(SalesChannel channel, String no) {
        Open o = open(channel).stream().filter(x -> no.equals(str(x.json, "contentNo"))).findFirst().orElseThrow(() -> DisplayFlowService.notFound(Kind.CONTENT));
        List<JsonNode> all = tags(o.json).toList();
        Map<String, ProductCard> cards = products.cards(channel, all.stream().map(i -> str(i, "styleNo")).distinct().toList()).stream().collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
        Map<Long, StoryProduct> shown = new LinkedHashMap<>();
        for (JsonNode i : all) {
            ProductCard c = cards.get(str(i, "styleNo"));
            long color = i.get("styleColorId").asLong();
            if (c == null || c.colors.stream().noneMatch(x -> x.styleColorId == color)) continue;
            StoryProduct before = shown.get(color);
            if (before == null || before.wornSize == null) shown.put(color, new StoryProduct(c, color, str(i, "wornSize")));
        }
        List<Block> blocks = new ArrayList<>();
        for (JsonNode b : o.json.get("blocks")) {
            if (!nil(b, "heading")) blocks.add(new Block("HEADING", str(b, "heading"), null, null));
            switch (str(b, "kind")) {
                case "TEXT" -> blocks.add(new Block("TEXT", str(b, "body"), null, null));
                case "PHOTO" -> {
                    int[] size = ContentService.size(str(b, "image"));
                    List<Tag> tags = b.get("products").valueStream().filter(i -> !nil(i, "x") && shown.containsKey(i.get("styleColorId").asLong()))
                            .map(i -> new Tag(i.get("styleColorId").asLong(), i.get("x").decimalValue(), i.get("y").decimalValue(), str(i, "wornSize"))).toList();
                    blocks.add(new Block("IMAGE", null, List.of(new Image(url(str(b, "image")), size[0], size[1], str(b, "alt"), str(b, "caption"), tags)), null));
                }
                default -> blocks.add(new Block("PRODUCTS", null, null, b.get("products").valueStream().map(i -> i.get("styleColorId").asLong()).filter(shown::containsKey).toList()));
            }
        }
        return new StoryDetail(head(o.version, o.json), blocks, List.copyOf(shown.values()));
    }

    /** 상품 상세의 "Styled in" */
    @Transactional(readOnly = true)
    public List<StoryLink> ofProduct(SalesChannel channel, String styleNo) {
        return open(channel).stream().filter(o -> tags(o.json).anyMatch(i -> styleNo.equals(str(i, "styleNo")))).map(o -> head(o.version, o.json))
                .sorted(Comparator.comparing(StoryView::postedAt).reversed()).limit(OF_PRODUCT_MAX).map(s -> new StoryLink(s.contentNo, s.title, s.imageUrl)).toList();
    }

    private static java.util.stream.Stream<JsonNode> tags(JsonNode c) {
        return c.get("blocks").valueStream().filter(b -> b.get("products") != null).flatMap(b -> b.get("products").valueStream());
    }

    private static StoryView head(Version v, JsonNode c) {
        return new StoryView(str(c, "contentNo"), str(c, "type"), str(c, "title"), str(c, "summary"), url(str(c, "image")), str(c, "alt"), str(c, "disclosure"), v.firstStartAt);
    }

    private static String url(String path) {
        return "/media/" + path;
    }
}
