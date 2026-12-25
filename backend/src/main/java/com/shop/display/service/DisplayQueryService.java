package com.shop.display.service;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.audience.AudienceService;
import com.shop.display.audience.AudienceService.Gate;
import com.shop.display.domain.DisplayRows.Kind;
import com.shop.display.domain.DisplayRows.Version;
import com.shop.display.mapper.DisplayMapper;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 고객이 보는 기획전과 공지. 승인되어 진행 중인 게시 버전만 읽는다. 고치는 중인 행은 읽지 않는다 */
@Service
public class DisplayQueryService {

    public enum Sort { NEW, PRICE_ASC }

    public record ExhibitionView(String exhibitionNo, String type, String name, String summary, String pcImageUrl, String mobileImageUrl, String startAt, String endAt) {}
    public record SectionView(long sectionId, String name, String description, String pcImageUrl, String mobileImageUrl, String alt, String defaultSort, int productCount) {}
    public record ExhibitionDetail(@JsonUnwrapped ExhibitionView head, String benefitNotice, java.math.BigDecimal maxDiscountRt, List<SectionView> sections) {}
    /** 1차 상품 카드에 담당자가 고른 컬러만 더한다 */
    public record Card(@JsonUnwrapped ProductCard card, Long featuredStyleColorId) {}
    public record CardPage(List<Card> items, String nextCursor, Integer totalCnt) {}
    public record Link(String exhibitionNo, String name) {}
    public record NoticeView(long noticeId, String type, String title, boolean topFixed, LocalDateTime postedAt) {}
    public record NoticeDetail(@JsonUnwrapped NoticeView head, String body, int version, LocalDateTime updatedAt) {}
    public record NoticeLink(long noticeId, String title) {}
    public record Page<T>(List<T> items, String nextCursor, Integer totalCount) {}

    private final DisplayMapper mapper;
    private final ProductQueryService products;
    private final DisplayFlowService flow;
    private final AudienceService audience;

    public DisplayQueryService(DisplayMapper mapper, ProductQueryService products, DisplayFlowService flow, AudienceService audience) {
        this.mapper = mapper;
        this.products = products;
        this.flow = flow;
        this.audience = audience;
    }

    // ---------------------------------------------------------------- 기획전

    /** 회원을 주지 않은 아래 네 가지는 비회원으로 본다 */
    @Transactional(readOnly = true)
    public Page<ExhibitionView> exhibitions(SalesChannel channel, String cursor, Integer size) { return exhibitions(channel, cursor, size, null); }

    @Transactional(readOnly = true)
    public ExhibitionDetail exhibition(SalesChannel channel, String no) { return exhibition(channel, no, null); }

    @Transactional(readOnly = true)
    public CardPage products(SalesChannel channel, String no, long sectionId, Sort sort, String cursor, Integer size) { return products(channel, no, sectionId, sort, cursor, size, null); }

    @Transactional(readOnly = true)
    public List<Link> ofProduct(SalesChannel channel, String styleNo) { return ofProduct(channel, styleNo, null); }

    @Transactional(readOnly = true)
    public Page<ExhibitionView> exhibitions(SalesChannel channel, String cursor, Integer size, Long memberId) {
        Gate gate = audience.gate(memberId, flow.now());
        List<ExhibitionView> all = mapper.findOpenAll(Kind.EXHIBITION, flow.now()).stream().map(DisplayQueryService::json).filter(c -> on(c, channel) && gate.allows(c)).map(DisplayQueryService::head)
                .sorted(Comparator.comparing(ExhibitionView::startAt).reversed().thenComparing(ExhibitionView::exhibitionNo, Comparator.reverseOrder())).toList();
        return page(all, ExhibitionView::exhibitionNo, cursor, size == null ? 12 : size);
    }

    @Transactional(readOnly = true)
    public ExhibitionDetail exhibition(SalesChannel channel, String no, Long memberId) {
        JsonNode c = open(channel, no, memberId);
        LocalDateTime now = flow.now();
        List<JsonNode> tabs = c.get("sections").valueStream().filter(s -> on(s, channel) && in(s, now)).toList();
        Map<String, ProductCard> cards = cards(channel, tabs, now);
        List<SectionView> sections = new ArrayList<>();
        for (JsonNode s : tabs) {
            int n = (int) items(s, now).stream().filter(i -> shown(i, cards) != null).count();
            if (n > 0) sections.add(new SectionView(s.get("sectionId").asLong(), str(s, "name"), str(s, "description"), str(s, "pcImageUrl"), str(s, "mobileImageUrl"), str(s, "alt"), str(s, "defaultSort"), n));
        }
        return new ExhibitionDetail(head(c), str(c, "benefitNotice"), nil(c, "maxDiscountRt") ? null : c.get("maxDiscountRt").decimalValue(), sections);
    }

    /** 고정한 것 → 정한 순서(또는 고른 정렬) → 품절은 맨 뒤. 더 읽는 사이 품절되면 그 상품은 뒤에서 다시 나올 수 있다 */
    @Transactional(readOnly = true)
    public CardPage products(SalesChannel channel, String no, long sectionId, Sort sort, String cursor, Integer size, Long memberId) {
        LocalDateTime now = flow.now();
        JsonNode tab = open(channel, no, memberId).get("sections").valueStream().filter(s -> s.get("sectionId").asLong() == sectionId && on(s, channel) && in(s, now)).findFirst().orElseThrow(DisplayQueryService::none);
        Map<String, ProductCard> cards = cards(channel, List.of(tab), now);
        List<Card> all = new ArrayList<>();
        Map<Card, Integer> pins = new IdentityHashMap<>();
        for (JsonNode i : items(tab, now)) {
            ProductCard p = shown(i, cards);
            if (p == null) continue;
            Card card = new Card(p, nil(i, "styleColorId") ? null : i.get("styleColorId").asLong());
            all.add(card);
            if (sort == null && !nil(i, "pin") && in(i, now, "pinStartAt", "pinEndAt")) pins.put(card, i.get("pin").asInt());
        }
        String by = sort != null ? sort.name() : str(tab, "defaultSort");
        Comparator<Card> order = switch (by == null ? "" : by) {
            case "NEW" -> Comparator.comparing((Card x) -> x.card.firstDisplayedAt, Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(x -> -x.card.styleId);
            case "PRICE_ASC" -> Comparator.comparing((Card x) -> x.card.salePriceAmt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(x -> x.card.styleId);
            default -> (a, b) -> 0;   // 담당자가 정한 순서 그대로
        };
        all.sort(Comparator.comparing((Card x) -> x.card.soldOut).thenComparing(x -> pins.getOrDefault(x, Integer.MAX_VALUE)).thenComparing(order));
        Page<Card> p = page(all, x -> x.card.styleId + "-" + x.featuredStyleColorId, cursor, size == null ? 40 : size);
        return new CardPage(p.items, p.nextCursor, p.totalCount);
    }

    private record OpenContent(JsonNode json, Set<String> styleNos) {}

    /** 게시 버전의 내용은 만든 뒤 바뀌지 않으므로 번호로 기억한다. 무엇이 진행 중인지는 매번 DB에서 읽어, 긴급 숨김과 철회가 바로 반영된다 */
    private volatile Map<Long, OpenContent> contents = Map.of();

    private Collection<OpenContent> openContents() {
        List<Long> ids = mapper.findOpenExhibitionVersionIds();
        Map<Long, OpenContent> known = contents;
        List<Long> missing = ids.stream().filter(i -> !known.containsKey(i)).toList();
        if (missing.isEmpty() && known.size() == ids.size()) return known.values();
        Map<Long, OpenContent> next = new HashMap<>();
        for (Long i : ids) if (known.containsKey(i)) next.put(i, known.get(i));
        if (!missing.isEmpty()) for (Version v : mapper.findVersionsById(missing)) {
            JsonNode c = json(v);
            next.put(v.displayPublishHistId, new OpenContent(c, c.get("sections").valueStream().flatMap(s -> s.get("items").valueStream()).map(i -> str(i, "styleNo")).collect(Collectors.toUnmodifiableSet())));
        }
        contents = next;
        return next.values();
    }

    /** 상품 상세의 "이 기획전 보러 가기". 순서가 앞선 하나 (PM-62 B) */
    @Transactional(readOnly = true)
    public List<Link> ofProduct(SalesChannel channel, String styleNo, Long memberId) {
        LocalDateTime now = flow.now();
        Gate gate = audience.gate(memberId, now);
        return openContents().stream().filter(c -> c.styleNos.contains(styleNo)).map(OpenContent::json)
                .filter(c -> (nil(c, "endAt") || now.isBefore(LocalDateTime.parse(str(c, "endAt")))) && !nil(c, "detailPriority") && on(c, channel) && gate.allows(c))
                .filter(c -> c.get("sections").valueStream().anyMatch(s -> on(s, channel) && in(s, now) && items(s, now).stream().anyMatch(i -> styleNo.equals(str(i, "styleNo")))))
                .sorted(Comparator.comparing((JsonNode c) -> c.get("detailPriority").asInt()).thenComparing(c -> str(c, "startAt"), Comparator.reverseOrder())).limit(1)
                .map(c -> new Link(str(c, "exhibitionNo"), str(c, "name"))).toList();
    }

    private JsonNode open(SalesChannel channel, String no, Long memberId) {
        Version v = mapper.findOpenExhibition(no, flow.now());
        JsonNode c = v == null ? null : json(v);
        if (c == null || !on(c, channel)) throw none();
        if (!audience.gate(memberId, flow.now()).allows(c)) throw new BusinessException(ErrorCode.EXHIBITION_AUDIENCE_ONLY, "대상 회원 전용 기획전입니다.");
        return c;
    }

    private Map<String, ProductCard> cards(SalesChannel channel, List<JsonNode> tabs, LocalDateTime now) {
        List<String> nos = tabs.stream().flatMap(s -> items(s, now).stream()).map(i -> str(i, "styleNo")).distinct().toList();
        return products.cards(channel, nos).stream().collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
    }

    /** 지금 보이는 상품이고, 컬러를 정했으면 그 컬러도 보일 때만 */
    private static ProductCard shown(JsonNode item, Map<String, ProductCard> cards) {
        ProductCard c = cards.get(str(item, "styleNo"));
        if (c == null || nil(item, "styleColorId")) return c;
        long color = item.get("styleColorId").asLong();
        return c.colors.stream().anyMatch(x -> x.styleColorId == color) ? c : null;
    }

    private static List<JsonNode> items(JsonNode section, LocalDateTime now) {
        return section.get("items").valueStream().filter(i -> nil(i, "endAt") || now.isBefore(LocalDateTime.parse(str(i, "endAt")))).toList();
    }

    private static ExhibitionView head(JsonNode c) {
        return new ExhibitionView(str(c, "exhibitionNo"), str(c, "type"), str(c, "name"), str(c, "summary"), str(c, "pcImageUrl"), str(c, "mobileImageUrl"), str(c, "startAt"), str(c, "endAt"));
    }

    // ---------------------------------------------------------------- 공지

    @Transactional(readOnly = true)
    public Page<NoticeView> notices(String cursor, Integer size) {
        List<NoticeView> all = mapper.findOpenAll(Kind.NOTICE, flow.now()).stream().map(v -> notice(v, json(v)))
                .sorted(Comparator.comparing(NoticeView::topFixed).reversed().thenComparing(NoticeView::postedAt, Comparator.reverseOrder()).thenComparing(NoticeView::noticeId, Comparator.reverseOrder())).toList();
        return page(all, n -> String.valueOf(n.noticeId), cursor, size == null ? 20 : size);
    }

    @Transactional(readOnly = true)
    public NoticeDetail notice(long id) {
        Version v = mapper.findOpenAll(Kind.NOTICE, flow.now()).stream().filter(x -> x.noticeId == id).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND, "공지가 없습니다."));
        JsonNode c = json(v);
        return new NoticeDetail(notice(v, c), str(c, "body"), v.publishVer, v.publishVer == 1 ? null : v.publishStartAt);
    }

    /** 진행 중인 개인정보 유출 공지 */
    @Transactional(readOnly = true)
    public List<NoticeLink> important() {
        return mapper.findOpenAll(Kind.NOTICE, flow.now()).stream().filter(v -> "PII_BREACH".equals(str(json(v), "type"))).map(v -> new NoticeLink(v.noticeId, str(json(v), "title"))).toList();
    }

    private static NoticeView notice(Version v, JsonNode c) {
        return new NoticeView(v.noticeId, str(c, "type"), str(c, "title"), c.get("topFixed").asBoolean(), v.firstStartAt);
    }

    // ----------------------------------------------------------------

    /** 커서는 마지막으로 준 것의 이름과 자리다. 그것이 빠졌으면 자리에서 이어 읽는다 */
    private static <T> Page<T> page(List<T> all, Function<T, String> key, String cursor, int size) {
        int n = Math.clamp(size, 1, 100), from = 0;
        if (cursor != null && !cursor.isBlank()) {
            if (!cursor.matches("\\d{1,6}~[A-Za-z0-9-]{1,60}")) throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 위치가 잘못됐습니다.");
            String last = cursor.substring(cursor.indexOf('~') + 1);
            from = Integer.parseInt(cursor.substring(0, cursor.indexOf('~')));
            for (int i = 0; i < all.size(); i++) if (key.apply(all.get(i)).equals(last)) from = i + 1;
        }
        from = Math.min(from, all.size());
        int to = Math.min(all.size(), from + n);
        return new Page<>(all.subList(from, to), to < all.size() ? to + "~" + key.apply(all.get(to - 1)) : null, cursor == null || cursor.isBlank() ? all.size() : null);
    }

    private static JsonNode json(Version v) {
        return DisplayFlowService.JSON.readTree(v.contentJson);
    }

    private static boolean on(JsonNode c, SalesChannel channel) {
        return nil(c, "channels") || c.get("channels").valueStream().anyMatch(x -> channel.name().equals(x.asString()));
    }

    private static boolean in(JsonNode c, LocalDateTime now) {
        return in(c, now, "startAt", "endAt");
    }

    private static boolean in(JsonNode c, LocalDateTime now, String start, String end) {
        return (nil(c, start) || !now.isBefore(LocalDateTime.parse(str(c, start)))) && (nil(c, end) || now.isBefore(LocalDateTime.parse(str(c, end))));
    }

    private static boolean nil(JsonNode c, String k) {
        return c.get(k) == null || c.get(k).isNull();
    }

    private static String str(JsonNode c, String k) {
        return nil(c, k) ? null : c.get(k).asString();
    }

    private static BusinessException none() {
        return DisplayFlowService.notFound(Kind.EXHIBITION);
    }

    static boolean yes(Object v) {
        return v instanceof Number n ? n.intValue() != 0 : Boolean.TRUE.equals(v);
    }
}
