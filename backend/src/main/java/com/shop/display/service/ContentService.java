package com.shop.display.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.domain.DisplayRows.*;
import com.shop.display.mapper.DisplayMapper;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 코디, 룩북, 매거진 (PM-404 B). 저장은 언제나 임시 저장이고, 모자란 칸은 검수를 요청할 때 본다.
 * 사진 사용 기한이 노출 종료보다 먼저 오면 게시 버전은 그 기한에 끝난다 (PM-72 A).
 */
@Service
public class ContentService {

    private static final Kind KIND = Kind.CONTENT;
    /** 구현 상수 */
    private static final int BLOCK_MAX = 60, BLOCK_PRODUCT_MAX = 30, PRODUCT_MAX = 200, TEXT_MAX = 5000, HEADING_MAX = 100, CAPTION_MAX = 300;
    private static final Set<String> TYPES = Set.of("LOOK", "LOOKBOOK", "MAGAZINE"), BLOCKS = Set.of("TEXT", "PHOTO", "PRODUCTS");
    /** 화면이 자리를 미리 잡도록 크기를 이름에 둔다. 저장할 때 다시 읽지 않아도 된다 */
    private static final Pattern IMAGE = Pattern.compile("contents/[0-9a-f]{2}/[0-9a-f]{32}-(\\d{1,5})x(\\d{1,5})\\.jpg"), KEY = Pattern.compile("[A-Za-z0-9_-]{1,50}");

    public record ProductInput(Long styleId, Long styleColorId, Long wornSkuId, BigDecimal x, BigDecimal y) {}
    public record BlockInput(String kind, String key, String heading, String body, String image, String alt, String caption, List<ProductInput> products) {}
    public record Input(Integer rowVersion, String type, Long campaignId, String title, String summary, String thumbnail, String thumbnailAlt, LocalDateTime startAt, LocalDateTime endAt,
                        List<String> channels, LocalDate usageUntil, String usageCondition, Boolean sponsored, String sponsorText, List<BlockInput> blocks) {}

    private record Draft(Content row, List<ContentProduct> products) {}

    private final DisplayMapper mapper;
    private final DisplayFlowService flow;
    private final NamedLock locks;
    private final ProductQueryService products;
    private final ExhibitionService exhibitions;

    public ContentService(DisplayMapper mapper, DisplayFlowService flow, NamedLock locks, ProductQueryService products, ExhibitionService exhibitions) {
        this.mapper = mapper;
        this.flow = flow;
        this.locks = locks;
        this.products = products;
        this.exhibitions = exhibitions;
    }

    // ---------------------------------------------------------------- 저장

    @Transactional
    public long create(Input in, long adminUserId) {
        LocalDateTime now = flow.now();
        Draft d = draft(in);
        String prefix = "CNT" + now.format(DateTimeFormatter.ofPattern("yyMM")) + "-";
        locks.lock(List.of("DISPLAY_CONTENT_NO:" + prefix));
        Integer max = mapper.maxNo(KIND, prefix);
        if (max != null && max >= 9999) throw DisplayFlowService.state("이달의 콘텐츠 번호를 모두 썼습니다.");
        d.row.contentNo = prefix + String.format("%04d", max == null ? 1 : max + 1);
        d.row.writtenByAdminUserId = adminUserId;
        mapper.insertContent(d.row);
        insert(d.row.displayContentId, d.products, now);
        flow.logWrite(KIND, d.row.displayContentId, adminUserId, DisplayFlowService.CREATED);
        return d.row.displayContentId;
    }

    @Transactional
    public void update(long id, Input in, long adminUserId) {
        LocalDateTime now = flow.now();
        Flow f = flow.lock(KIND, id, in.rowVersion());
        DisplayFlowService.requireEditable(f);
        Draft d = draft(in);
        if (!Objects.equals(d.row.displayStartAt, f.startAt) && flow.visible(KIND, id)) throw DisplayFlowService.invalid("보이는 동안에는 시작 시각을 바꿀 수 없습니다.");
        flow.saved(KIND, f, adminUserId, now);   // 먼저 작성으로: 필수 칸은 작성 상태에서만 비울 수 있다
        d.row.displayContentId = id;
        mapper.updateContent(d.row);
        mapper.deleteContentProducts(id);   // 통째로 다시 넣는다. 아무도 이 행을 가리키지 않는다
        insert(id, d.products, now);
    }

    private void insert(long id, List<ContentProduct> items, LocalDateTime now) {
        Actor by = ActorContext.current();
        if (!items.isEmpty()) mapper.insertContentProducts(id, items, by.type().name(), by.id(), now);
    }

    private Draft draft(Input in) {
        if (in.type() == null || !TYPES.contains(in.type())) throw DisplayFlowService.invalid("종류를 골라 주세요.");
        Content c = new Content();
        c.contentTypeCd = in.type();
        c.contentTitleNm = DisplayFlowService.text(in.title(), 100, "제목");
        c.summaryDesc = DisplayFlowService.optional(in.summary(), 167, "요약");
        c.thumbnailImageUrl = image(in.thumbnail());
        c.thumbnailAlternativeTextCn = DisplayFlowService.optional(in.thumbnailAlt(), 167, "목록 사진의 설명");
        if (in.endAt() != null && in.startAt() == null) throw DisplayFlowService.invalid("끝나는 시각을 정하려면 시작 시각도 필요합니다.");
        DisplayFlowService.period(in.startAt(), in.endAt(), "노출 기간");
        c.displayStartAt = in.startAt();
        c.displayEndAt = in.endAt();
        c.displayChannelJson = ExhibitionService.channels(in.channels());
        c.usageAllowedUntilAt = in.usageUntil() == null ? null : in.usageUntil().plusDays(1).atStartOfDay();   // 고른 날의 끝까지
        c.usageConditionMemoCn = DisplayFlowService.optional(in.usageCondition(), 334, "사용 조건");
        c.sponsoredYn = Boolean.TRUE.equals(in.sponsored()) ? "Y" : "N";
        c.sponsorshipDisclosureDesc = "Y".equals(c.sponsoredYn) ? DisplayFlowService.text(in.sponsorText(), 50, "협찬·광고 표시 문구") : null;
        if (in.campaignId() != null && mapper.countCampaign(in.campaignId()) == 0) throw DisplayFlowService.invalid("없는 캠페인입니다.");
        c.campaignId = in.campaignId();

        List<BlockInput> list = in.blocks() == null ? List.of() : in.blocks();
        if (list.size() > BLOCK_MAX) throw DisplayFlowService.invalid("덩이는 " + BLOCK_MAX + "개까지입니다.");
        if ("LOOK".equals(c.contentTypeCd) && (list.size() > 1 || list.stream().anyMatch(b -> b == null || !"PHOTO".equals(b.kind())))) throw DisplayFlowService.invalid("코디는 사진 한 장으로 만듭니다.");
        Set<String> keys = new HashSet<>();
        List<Map<String, Object>> blocks = new ArrayList<>();
        List<ContentProduct> items = new ArrayList<>();
        for (BlockInput b : list) blocks.add(block(b, keys, items));
        if (items.size() > PRODUCT_MAX) throw DisplayFlowService.invalid("상품은 모두 " + PRODUCT_MAX + "개까지입니다.");
        requireProducts(items);
        c.bodyBlockJson = DisplayFlowService.JSON.writeValueAsString(blocks);
        return new Draft(c, items);
    }

    private static Map<String, Object> block(BlockInput b, Set<String> keys, List<ContentProduct> items) {
        if (b == null || b.kind() == null || !BLOCKS.contains(b.kind())) throw DisplayFlowService.invalid("덩이의 종류를 골라 주세요.");
        boolean photo = "PHOTO".equals(b.kind());
        if (b.key() == null || !KEY.matcher(b.key()).matches() || !keys.add(b.key())) throw DisplayFlowService.invalid("덩이의 이름이 없거나 겹칩니다. 화면을 다시 불러와 주세요.");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", b.kind());
        out.put("key", b.key());
        if (photo) {
            out.put("image", image(b.image()));
            out.put("alt", DisplayFlowService.optional(b.alt(), 167, "사진의 설명"));
            out.put("caption", DisplayFlowService.optional(b.caption(), CAPTION_MAX, "사진 아래 글"));
        } else out.put("heading", DisplayFlowService.optional(b.heading(), HEADING_MAX, "소제목"));
        if ("TEXT".equals(b.kind())) out.put("body", DisplayFlowService.optional(b.body(), TEXT_MAX, "본문"));

        List<ProductInput> list = b.products() == null ? List.of() : b.products();
        if ("TEXT".equals(b.kind()) && !list.isEmpty()) throw DisplayFlowService.invalid("글 덩이에는 상품을 넣을 수 없습니다.");
        if (list.size() > BLOCK_PRODUCT_MAX) throw DisplayFlowService.invalid("한 덩이의 상품은 " + BLOCK_PRODUCT_MAX + "개까지입니다.");
        Set<Long> colors = new HashSet<>();
        for (ProductInput p : list) {
            if (p == null || p.styleId() == null || p.styleColorId() == null) throw DisplayFlowService.invalid("상품과 컬러를 골라 주세요.");
            if (!colors.add(p.styleColorId())) throw DisplayFlowService.invalid("한 덩이에 같은 컬러를 두 번 넣을 수 없습니다.");
            if ((p.x() == null) != (p.y() == null)) throw DisplayFlowService.invalid("사진 속 자리는 가로와 세로를 함께 정합니다.");
            if (!photo && (p.x() != null || p.wornSkuId() != null)) throw DisplayFlowService.invalid("자리와 입은 사이즈는 사진 덩이에서만 정합니다.");
            position(p.x());
            position(p.y());
            ContentProduct i = new ContentProduct();
            i.bodyBlockKeyVal = b.key();
            i.styleId = p.styleId();
            i.styleColorId = p.styleColorId();
            i.wornSkuId = p.wornSkuId();
            i.tagPositionXRt = p.x();
            i.tagPositionYRt = p.y();
            i.sortSn = colors.size() - 1;
            items.add(i);
        }
        return out;
    }

    private static void position(BigDecimal v) {
        if (v != null && (v.signum() < 0 || v.compareTo(BigDecimal.valueOf(100)) > 0 || v.stripTrailingZeros().scale() > 2)) throw DisplayFlowService.invalid("사진 속 자리는 0부터 100까지, 소수 둘째 자리까지입니다.");
    }

    private void requireProducts(List<ContentProduct> items) {
        if (items.isEmpty()) return;
        Set<String> pairs = mapper.findPairs(items.stream().map(i -> i.styleId).distinct().toList()).stream().map(p -> p.get("styleId") + ":" + p.get("styleColorId")).collect(Collectors.toSet());
        if (items.stream().anyMatch(i -> !pairs.contains(i.styleId + ":" + i.styleColorId))) throw DisplayFlowService.invalid("없는 상품이거나 그 상품의 컬러가 아닙니다.");
        Set<Long> worn = items.stream().filter(i -> i.wornSkuId != null).map(i -> i.styleColorId).collect(Collectors.toSet());
        if (worn.isEmpty()) return;
        Set<String> skus = mapper.findSkusOf(worn).stream().map(k -> k.get("styleColorId") + ":" + k.get("skuId")).collect(Collectors.toSet());
        if (items.stream().anyMatch(i -> i.wornSkuId != null && !skus.contains(i.styleColorId + ":" + i.wornSkuId))) throw DisplayFlowService.invalid("입은 사이즈가 그 컬러의 사이즈가 아닙니다.");
    }

    private static String image(String path) {
        if (path != null && !IMAGE.matcher(path).matches()) throw DisplayFlowService.invalid("올린 사진을 골라 주세요.");
        return path;
    }

    public String upload(byte[] bytes) {
        return exhibitions.image(bytes, "contents", p -> "-" + p.width() + "x" + p.height());
    }

    // ---------------------------------------------------------------- 처리

    @Transactional
    public void requestReview(long id, Integer rowVersion, long adminUserId) {
        Flow f = flow.lock(KIND, id, rowVersion);
        requireReady(load(id));
        flow.requestReview(KIND, f, adminUserId, flow.now());
    }

    @Transactional
    public void approve(long id, Integer rowVersion, String reason, String detail, long adminUserId) {
        Flow f = flow.lock(KIND, id, rowVersion);
        flow.requireApprovable(KIND, f, adminUserId);
        Draft d = load(id);
        requireReady(d);
        flow.approve(KIND, f, adminUserId, content(d), reason, detail, flow.now());
    }

    @Transactional
    public void reject(long id, Integer rowVersion, String reason) {
        flow.reject(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void unschedule(long id, Integer rowVersion) {
        flow.unschedule(KIND, flow.lock(KIND, id, rowVersion), flow.now());
    }

    @Transactional
    public void emergencyHide(long id, Integer rowVersion, String reason) {
        Flow f = flow.lock(KIND, id, rowVersion);
        fill(id);
        flow.emergencyHide(KIND, f, reason, flow.now());
    }

    @Transactional
    public void revoke(long id, Integer rowVersion, String reason) {
        Flow f = flow.lock(KIND, id, rowVersion);
        fill(id);
        flow.revoke(KIND, f, reason, flow.now());
    }

    /** 고치느라 목록 사진 같은 필수 칸을 비워 둔 채로도 바로 숨길 수 있어야 한다. 게시했던 값으로 채운다 */
    private void fill(long id) {
        Content c = mapper.findContent(id);
        if (c.thumbnailImageUrl != null && c.thumbnailAlternativeTextCn != null && c.displayStartAt != null) return;
        Version last = mapper.findLast(DisplayFlowService.key(KIND, id));
        if (last == null) throw DisplayFlowService.state("아직 공개한 적이 없는 임시 저장입니다. 지우기를 쓰세요.");
        JsonNode j = DisplayFlowService.JSON.readTree(last.contentJson);
        mapper.fillContent(id, j.get("image").asString(), j.get("alt").asString(), LocalDateTime.parse(j.get("startAt").asString()));
    }

    @Transactional
    public void delete(long id, Integer rowVersion, long adminUserId) {
        flow.delete(KIND, flow.lock(KIND, id, rowVersion), adminUserId, flow.now());
    }

    // ---------------------------------------------------------------- 게시할 내용

    private Draft load(long id) {
        Content c = mapper.findContent(id);
        if (c == null) throw DisplayFlowService.notFound(KIND);
        return new Draft(c, mapper.findContentProducts(id));
    }

    private void requireReady(Draft d) {
        List<String> missing = missing(d);
        if (!missing.isEmpty()) throw new BusinessException(ErrorCode.DISPLAY_INCOMPLETE, "아직 채우지 않은 칸이 있습니다.", Map.of("missing", missing));
        if (expired(d.row, flow.now())) throw DisplayFlowService.state("사진 사용 기한이 지났습니다. 사진을 바꾸거나 기한을 고쳐 주세요.");
    }

    private static List<String> missing(Draft d) {
        List<String> out = new ArrayList<>();
        if (d.row.thumbnailImageUrl == null) out.add("thumbnail");
        if (d.row.thumbnailAlternativeTextCn == null) out.add("thumbnailAlt");
        if (d.row.displayStartAt == null) out.add("startAt");
        JsonNode blocks = DisplayFlowService.JSON.readTree(d.row.bodyBlockJson);
        if (blocks.isEmpty()) out.add("blocks");
        Set<String> filled = d.products.stream().map(p -> p.bodyBlockKeyVal).collect(Collectors.toSet());
        for (JsonNode b : blocks) {
            String at = "blocks." + b.get("key").asString() + ".";
            switch (b.get("kind").asString()) {
                case "TEXT" -> { if (b.get("body").isNull()) out.add(at + "body"); }
                case "PHOTO" -> {
                    if (b.get("image").isNull()) out.add(at + "image");
                    if (b.get("alt").isNull()) out.add(at + "alt");
                }
                default -> { if (!filled.contains(b.get("key").asString())) out.add(at + "products"); }
            }
        }
        return out;
    }

    private static boolean expired(Content c, LocalDateTime now) {
        return c.usageAllowedUntilAt != null && !c.usageAllowedUntilAt.isAfter(now);
    }

    private static String usageState(LocalDateTime until, LocalDateTime end, LocalDateTime now) {
        return until == null ? "NONE" : !until.isAfter(now) ? "EXPIRED" : end == null || until.isBefore(end) ? "ENDS_BEFORE_POST" : "OK";
    }

    /** 고객에게 보일 내용의 사본. 칸을 바꾸면 CONTENT_SCHEMA_VER을 올린다 */
    private static Map<String, Object> content(Draft d) {
        Content c = d.row;
        LocalDateTime end = c.usageAllowedUntilAt != null && (c.displayEndAt == null || c.usageAllowedUntilAt.isBefore(c.displayEndAt)) ? c.usageAllowedUntilAt : c.displayEndAt;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contentNo", c.contentNo);
        out.put("type", c.contentTypeCd);
        out.put("title", c.contentTitleNm);
        out.put("summary", c.summaryDesc);
        out.put("image", c.thumbnailImageUrl);
        out.put("alt", c.thumbnailAlternativeTextCn);
        out.put("startAt", c.displayStartAt.toString());
        out.put("endAt", end == null ? null : end.toString());
        out.put("usageUntilAt", c.usageAllowedUntilAt == null ? null : c.usageAllowedUntilAt.toString());
        out.put("channels", ExhibitionService.tree(c.displayChannelJson));
        out.put("disclosure", c.sponsorshipDisclosureDesc);
        out.put("blocks", blocks(d, p -> {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("styleId", p.styleId);
            y.put("styleNo", p.styleNo);
            y.put("styleColorId", p.styleColorId);
            y.put("wornSize", p.wornSizeCd);
            y.put("x", p.tagPositionXRt);
            y.put("y", p.tagPositionYRt);
            return y;
        }));
        return out;
    }

    private static List<Map<String, Object>> blocks(Draft d, Function<ContentProduct, Map<String, Object>> product) {
        Map<String, List<ContentProduct>> items = d.products.stream().collect(Collectors.groupingBy(p -> p.bodyBlockKeyVal));
        List<Map<String, Object>> out = new ArrayList<>();
        for (JsonNode b : DisplayFlowService.JSON.readTree(d.row.bodyBlockJson)) {
            @SuppressWarnings("unchecked") Map<String, Object> x = DisplayFlowService.JSON.convertValue(b, LinkedHashMap.class);
            if (!"TEXT".equals(x.get("kind"))) x.put("products", items.getOrDefault(String.valueOf(x.get("key")), List.of()).stream().map(product).toList());
            out.add(x);
        }
        return out;
    }

    /** @return 공개하지 않은 까닭. 공개했거나 할 일이 없으면 null */
    String open(long id, LocalDateTime now) {
        Flow f = mapper.lockFlow(KIND, id);
        if (f == null || !"SCHEDULED".equals(f.status) || f.startAt.isAfter(now)) return null;
        Draft d = load(id);
        if (!expired(d.row, now) || f.endAt != null && !f.endAt.isAfter(now)) {
            flow.open(KIND, id, () -> content(d), now);
            return null;
        }
        flow.refuseOpening(KIND, f, "사진 사용 기한이 지나 공개하지 않았습니다.", now);
        return d.row.contentNo + ": 사진 사용 기한이 지나 공개하지 않았습니다.";
    }

    /** @return 사진 사용 기한 때문에 내렸으면 콘텐츠 번호, 그냥 끝났으면 빈 글자, 할 일이 없으면 null */
    String end(long id, LocalDateTime now) {
        Version v = mapper.findOpen(DisplayFlowService.key(KIND, id));
        if (!flow.end(KIND, id, now) || v == null) return null;
        JsonNode j = DisplayFlowService.JSON.readTree(v.contentJson), until = j.get("usageUntilAt");
        return !until.isNull() && until.equals(j.get("endAt")) ? j.get("contentNo").asString() : "";
    }

    static int[] size(String image) {
        Matcher m = IMAGE.matcher(image);
        return m.matches() ? new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))} : new int[]{0, 0};
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public ExhibitionService.Page search(String status, String type, String keyword, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        LocalDateTime now = flow.now();
        List<Map<String, Object>> rows = mapper.search(KIND, status, type, keyword, Math.multiplyExact(p - 1, n), n);
        for (Map<String, Object> r : rows) {
            LocalDateTime until = time(r.remove("usageAllowedUntilAt"));
            r.put("visible", DisplayQueryService.yes(r.get("visible")));
            r.put("usageState", usageState(until, time(r.get("endAt")), now));
            r.put("usageUntil", day(until));
        }
        return new ExhibitionService.Page(rows, mapper.countSearch(KIND, status, type, keyword), p, n);
    }

    private static LocalDateTime time(Object v) {
        return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v;
    }

    private static LocalDate day(LocalDateTime until) {
        return until == null ? null : until.toLocalDate().minusDays(1);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id, long adminUserId, List<String> permissions) {
        Flow f = mapper.findFlow(KIND, id);
        if (f == null) throw DisplayFlowService.notFound(KIND);
        Draft d = load(id);
        Content c = d.row;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contentId", id);
        out.put("contentNo", c.contentNo);
        out.put("type", c.contentTypeCd);
        out.put("campaignId", c.campaignId);
        out.put("title", c.contentTitleNm);
        out.put("summary", c.summaryDesc);
        out.put("thumbnail", c.thumbnailImageUrl);
        out.put("thumbnailAlt", c.thumbnailAlternativeTextCn);
        out.put("channels", ExhibitionService.tree(c.displayChannelJson));
        out.put("usageUntil", day(c.usageAllowedUntilAt));
        out.put("usageCondition", c.usageConditionMemoCn);
        out.put("usageState", usageState(c.usageAllowedUntilAt, c.displayEndAt, flow.now()));
        out.put("sponsored", "Y".equals(c.sponsoredYn));
        out.put("sponsorText", c.sponsorshipDisclosureDesc);
        out.putAll(flow.head(KIND, f, adminUserId, permissions));
        List<?> channels = (List<?>) ExhibitionService.tree(c.displayChannelJson);
        SalesChannel channel = channels == null || channels.contains("PC") ? SalesChannel.PC : SalesChannel.valueOf(String.valueOf(channels.getFirst()));
        Map<Long, ProductCard.ColorChip> chips = products.cards(channel, d.products.stream().map(p -> p.styleNo).distinct().toList()).stream()
                .flatMap(p -> p.colors.stream()).collect(Collectors.toMap(x -> x.styleColorId, Function.identity()));
        out.put("blocks", blocks(d, p -> product(p, chips.get(p.styleColorId))));
        out.put("missing", missing(d));
        out.put("changedItems", c.displayStartAt == null ? null : flow.changedItems(KIND, id, content(d)));
        return out;
    }

    /** visible이 아니면 고객에게는 사진의 점도 상품 카드도 나오지 않는다 */
    private static Map<String, Object> product(ContentProduct p, ProductCard.ColorChip c) {
        Map<String, Object> y = new LinkedHashMap<>();
        y.put("styleId", p.styleId);
        y.put("styleColorId", p.styleColorId);
        y.put("wornSkuId", p.wornSkuId);
        y.put("x", p.tagPositionXRt);
        y.put("y", p.tagPositionYRt);
        y.put("styleNo", p.styleNo);
        y.put("styleName", p.styleNm);
        y.put("colorName", p.colorNm);
        y.put("wornSizeName", p.wornSizeCd);
        y.put("visible", c != null);
        y.put("soldOut", c == null ? null : c.sizes.stream().allMatch(s -> s.soldOut));
        y.put("salePriceAmt", c == null ? null : c.salePriceAmt);
        y.put("thumbnailUrl", c == null ? null : c.thumbnailUrl);
        return y;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> versions(long id) {
        return flow.versions(KIND, id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> products(String keyword) {
        return sizes(exhibitions.products(keyword));
    }

    @Transactional(readOnly = true)
    public ExhibitionService.Lookup lookup(List<String> styleNos) {
        ExhibitionService.Lookup l = exhibitions.lookup(styleNos);
        return new ExhibitionService.Lookup(sizes(l.items()), l.missing());
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sizes(List<Map<String, Object>> styles) {
        List<Map<String, Object>> colors = styles.stream().flatMap(s -> ((List<Map<String, Object>>) s.get("colors")).stream()).toList();
        if (colors.isEmpty()) return styles;
        Map<Object, List<Map<String, Object>>> skus = mapper.findSkusOf(colors.stream().map(c -> ((Number) c.get("styleColorId")).longValue()).toList()).stream().collect(Collectors.groupingBy(k -> k.get("styleColorId")));
        for (Map<String, Object> c : colors) {
            List<Map<String, Object>> mine = skus.getOrDefault(c.get("styleColorId"), List.of());
            mine.forEach(k -> k.remove("styleColorId"));
            c.put("sizes", mine);
        }
        return styles;
    }
}
