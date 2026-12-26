package com.shop.display.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.NamedLock;
import com.shop.common.photo.PhotoException;
import com.shop.common.photo.PhotoSanitizer;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.audience.AudienceService;
import com.shop.display.domain.DisplayRows.*;
import com.shop.display.mapper.DisplayMapper;
import com.shop.product.domain.ProductCard;
import com.shop.product.media.MediaStorage;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 관리자의 기획전. 탭과 넣을 상품까지 한 번에 저장한다. 잠금은 기획전 행 하나이고 탭과 상품은 그 뒤에만 고친다 */
@Service
public class ExhibitionService {

    private static final Kind KIND = Kind.EXHIBITION;
    /** 구현 상수 */
    private static final int SECTION_MAX = 20, ITEM_MAX = 300;
    private static final Set<String> TYPES = Set.of("CAMPAIGN", "COLLECTION", "SALE", "BRAND_WEEK", "NEW_ARRIVAL"), SORTS = Set.of("RECOMMEND", "NEW", "PRICE_ASC");
    private static final Pattern IMAGE = Pattern.compile("exhibitions/[0-9a-f]{2}/[0-9a-f]{32}\\.jpg");

    public record ItemInput(Long styleId, Long styleColorId, Integer pin, LocalDateTime pinStartAt, LocalDateTime pinEndAt, LocalDateTime endAt, String note) {}
    public record SectionInput(Long sectionId, String name, String description, String pcImage, String mobileImage, String alt, String defaultSort, LocalDateTime startAt, LocalDateTime endAt,
                               List<String> channels, Boolean use, List<ItemInput> items) {}
    public record Input(Integer rowVersion, String type, Long campaignId, String name, String displayName, String summary, String benefitNotice, BigDecimal maxDiscountRt, String pcImage,
                        String mobileImage, LocalDateTime startAt, LocalDateTime endAt, List<String> channels, Boolean detailPage, Integer detailPriority, List<SectionInput> sections) {}
    public record Page(List<Map<String, Object>> items, int totalCnt, int page, int size) {}

    private final DisplayMapper mapper;
    private final DisplayFlowService flow;
    private final NamedLock locks;
    private final ProductQueryService products;
    private final PhotoSanitizer sanitizer;
    private final MediaStorage storage;
    private final AudienceService audience;

    public ExhibitionService(DisplayMapper mapper, DisplayFlowService flow, NamedLock locks, ProductQueryService products, PhotoSanitizer sanitizer, MediaStorage storage, AudienceService audience) {
        this.mapper = mapper;
        this.flow = flow;
        this.locks = locks;
        this.products = products;
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.audience = audience;
    }

    // ---------------------------------------------------------------- 저장

    @Transactional
    public long create(Input in, long adminUserId) {
        if (in.type() == null || !TYPES.contains(in.type())) throw DisplayFlowService.invalid("기획전 유형을 골라 주세요.");
        LocalDateTime now = flow.now();
        Exhibition e = row(in);
        String prefix = "EXH" + now.format(DateTimeFormatter.ofPattern("yyMM")) + "-";
        locks.lock(List.of("EXHIBITION_NO:" + prefix));
        Integer max = mapper.maxNo(KIND, prefix);
        if (max != null && max >= 9999) throw DisplayFlowService.state("이달의 기획전 번호를 모두 썼습니다.");
        e.exhibitionNo = prefix + String.format("%04d", max == null ? 1 : max + 1);
        e.exhibitionTypeCd = in.type();
        e.writtenByAdminUserId = adminUserId;
        mapper.insertExhibition(e);
        sections(e, List.of(), now);
        flow.logWrite(KIND, e.exhibitionId, adminUserId, DisplayFlowService.CREATED);
        return e.exhibitionId;
    }

    @Transactional
    public void update(long id, Input in, long adminUserId) {
        LocalDateTime now = flow.now();
        Flow f = flow.lock(KIND, id, in.rowVersion());
        DisplayFlowService.requireEditable(f);
        Exhibition e = row(in);
        if (in.type() != null && !in.type().equals(f.typeCd)) throw DisplayFlowService.invalid("유형은 만든 뒤 바꿀 수 없습니다.");
        if (!e.displayStartAt.equals(f.startAt) && flow.visible(KIND, id)) throw DisplayFlowService.invalid("보이는 동안에는 시작 시각을 바꿀 수 없습니다.");
        e.exhibitionId = id;
        mapper.updateExhibition(e);
        sections(e, mapper.findSections(id), now);
        f.startAt = e.displayStartAt;
        f.endAt = e.displayEndAt;
        flow.saved(KIND, f, adminUserId, now);
    }

    /** 누구에게 보일지만 고친다. 내용과 같이 승인받아야 고객에게 쓰인다: 공개 중이면 검수 대기로 가고, 그동안은 앞서 승인한 대상이 쓰인다 */
    @Transactional
    public void targets(long id, List<AudienceService.TargetInput> targets, Integer rowVersion, long adminUserId) {
        LocalDateTime now = flow.now();
        Flow f = flow.lock(KIND, id, rowVersion);
        DisplayFlowService.requireEditable(f);
        audience.replace(id, targets, adminUserId, now);
        flow.saved(KIND, f, adminUserId, now);
    }

    private void sections(Exhibition e, List<Section> before, LocalDateTime now) {
        Map<Long, Section> old = before.stream().collect(Collectors.toMap(s -> s.exhibitionSectionId, Function.identity()));
        if (!before.isEmpty()) mapper.deleteItems(e.exhibitionId);   // 상품은 통째로 다시 넣는다. 아무도 이 행을 가리키지 않는다
        Set<Long> kept = new HashSet<>();
        List<Item> items = new ArrayList<>();
        for (Section s : e.sections) {
            s.exhibitionId = e.exhibitionId;
            if (s.exhibitionSectionId == null) mapper.insertSection(s);
            else {
                if (!old.containsKey(s.exhibitionSectionId) || !kept.add(s.exhibitionSectionId)) throw DisplayFlowService.invalid("이 기획전의 탭이 아닙니다.");
                mapper.updateSection(s);
            }
            for (Item i : s.items) i.exhibitionSectionId = s.exhibitionSectionId;
            items.addAll(s.items);
        }
        for (long id : old.keySet()) if (!kept.contains(id)) mapper.deleteSection(id);
        Actor by = ActorContext.current();
        for (int n = 0; n < items.size(); n += 500) mapper.insertItems(items.subList(n, Math.min(items.size(), n + 500)), by.type().name(), by.id(), now);
    }

    private Exhibition row(Input in) {
        Exhibition e = new Exhibition();
        e.exhibitionNm = DisplayFlowService.text(in.name(), 100, "관리 이름");
        e.customerDisplayNm = DisplayFlowService.text(in.displayName(), 50, "고객에게 보일 이름");
        e.summaryDesc = DisplayFlowService.optional(in.summary(), 167, "요약");
        e.benefitNoticeDesc = DisplayFlowService.optional(in.benefitNotice(), 667, "혜택과 유의 사항");
        if (in.maxDiscountRt() != null && (in.maxDiscountRt().compareTo(new BigDecimal("0.1")) < 0 || in.maxDiscountRt().compareTo(new BigDecimal(100)) > 0 || in.maxDiscountRt().stripTrailingZeros().scale() > 1))
            throw DisplayFlowService.invalid("최대 할인율은 0.1부터 100까지입니다.");
        e.benefitMaxDiscountRt = in.maxDiscountRt();
        images(in.pcImage(), in.mobileImage());
        e.pcBannerImageUrl = in.pcImage();
        e.mobileBannerImageUrl = in.mobileImage();
        if (in.startAt() == null) throw DisplayFlowService.invalid("시작 시각을 정해 주세요.");
        DisplayFlowService.period(in.startAt(), in.endAt(), "노출 기간");
        e.displayStartAt = in.startAt();
        e.displayEndAt = in.endAt();
        e.displayChannelJson = channels(in.channels());
        e.detailPageDisplayYn = Boolean.TRUE.equals(in.detailPage()) ? "Y" : "N";
        if ("Y".equals(e.detailPageDisplayYn) && (in.detailPriority() == null || in.detailPriority() < 0)) throw DisplayFlowService.invalid("상품 상세에 보일 순서를 정해 주세요.");
        e.detailPagePrioritySn = "Y".equals(e.detailPageDisplayYn) ? in.detailPriority() : null;
        if (in.campaignId() != null && mapper.countCampaign(in.campaignId()) == 0) throw DisplayFlowService.invalid("없는 캠페인입니다.");
        e.campaignId = in.campaignId();
        List<SectionInput> list = in.sections() == null ? List.of() : in.sections();
        if (list.size() > SECTION_MAX) throw DisplayFlowService.invalid("탭은 " + SECTION_MAX + "개까지입니다.");
        for (SectionInput x : list) e.sections.add(section(x, e.sections.size()));
        products(e.sections);
        return e;
    }

    private Section section(SectionInput x, int sort) {
        Section s = new Section();
        s.exhibitionSectionId = x.sectionId();
        s.sectionNm = DisplayFlowService.text(x.name(), 34, "탭 이름");
        s.sectionDesc = DisplayFlowService.optional(x.description(), 167, "탭 설명");
        images(x.pcImage(), x.mobileImage());
        s.pcImageUrl = x.pcImage();
        s.mobileImageUrl = x.mobileImage();
        s.alternativeTextCn = x.pcImage() == null ? null : DisplayFlowService.text(x.alt(), 167, "탭 이미지의 대체 문구");
        s.sortSn = sort;
        s.defaultSortMethodCd = x.defaultSort() == null ? "RECOMMEND" : x.defaultSort();
        if (!SORTS.contains(s.defaultSortMethodCd)) throw DisplayFlowService.invalid("탭의 상품 순서를 골라 주세요.");
        if (x.endAt() != null && x.startAt() == null) throw DisplayFlowService.invalid("탭이 끝나는 시각을 정하려면 시작 시각도 필요합니다.");
        DisplayFlowService.period(x.startAt(), x.endAt(), "탭 기간");
        s.displayStartAt = x.startAt();
        s.displayEndAt = x.endAt();
        s.displayChannelJson = channels(x.channels());
        s.useYn = Boolean.FALSE.equals(x.use()) ? "N" : "Y";
        List<ItemInput> items = x.items() == null ? List.of() : x.items();
        if (items.size() > ITEM_MAX) throw DisplayFlowService.invalid("한 탭의 상품은 " + ITEM_MAX + "개까지입니다.");
        Set<String> seen = new HashSet<>();
        for (ItemInput y : items) {
            if (y == null || y.styleId() == null) throw DisplayFlowService.invalid("상품을 확인해 주세요.");
            if (!seen.add(y.styleId() + ":" + y.styleColorId())) throw DisplayFlowService.invalid("한 탭에 같은 상품을 두 번 넣을 수 없습니다.");
            if (y.pin() != null && y.pin() < 1) throw DisplayFlowService.invalid("고정 순서는 1부터입니다.");
            if (y.pin() == null && (y.pinStartAt() != null || y.pinEndAt() != null)) throw DisplayFlowService.invalid("고정 기간은 고정 순서와 함께 정합니다.");
            DisplayFlowService.period(y.pinStartAt(), y.pinEndAt(), "고정 기간");
            Item i = new Item();
            i.styleId = y.styleId();
            i.styleColorId = y.styleColorId();
            i.manualSortSn = s.items.size();
            i.pinSn = y.pin();
            i.pinStartAt = y.pinStartAt();
            i.pinEndAt = y.pinEndAt();
            i.applyEndAt = y.endAt();
            i.exceptionReasonCn = DisplayFlowService.optional(y.note(), 167, "메모");
            for (Item o : s.items) if (i.pinSn != null && i.pinSn.equals(o.pinSn) && overlap(i, o)) throw DisplayFlowService.invalid("고정 순서 " + i.pinSn + "번의 기간이 겹칩니다.");
            s.items.add(i);
        }
        return s;
    }

    private static boolean overlap(Item a, Item b) {
        return (a.pinStartAt == null || b.pinEndAt == null || a.pinStartAt.isBefore(b.pinEndAt)) && (b.pinStartAt == null || a.pinEndAt == null || b.pinStartAt.isBefore(a.pinEndAt));
    }

    private void products(List<Section> sections) {
        List<Long> ids = sections.stream().flatMap(s -> s.items.stream()).map(i -> i.styleId).distinct().toList();
        if (ids.isEmpty()) return;
        Set<String> pairs = new HashSet<>();
        for (Map<String, Object> p : mapper.findPairs(ids)) {
            pairs.add(p.get("styleId") + ":null");
            pairs.add(p.get("styleId") + ":" + p.get("styleColorId"));
        }
        for (Section s : sections) for (Item i : s.items) if (!pairs.contains(i.styleId + ":" + i.styleColorId)) throw DisplayFlowService.invalid("없는 상품이거나 그 상품의 컬러가 아닙니다.");
    }

    private static void images(String pc, String mobile) {
        if ((pc == null) != (mobile == null)) throw DisplayFlowService.invalid("PC와 모바일 이미지를 함께 넣어 주세요.");
        if (pc != null && (!IMAGE.matcher(pc).matches() || !IMAGE.matcher(mobile).matches())) throw DisplayFlowService.invalid("올린 이미지를 골라 주세요.");
    }

    static String channels(List<String> channels) {
        if (channels == null) return null;
        Set<String> all = Arrays.stream(SalesChannel.values()).map(Enum::name).collect(Collectors.toSet());
        if (channels.isEmpty() || new HashSet<>(channels).size() != channels.size() || !all.containsAll(channels)) throw DisplayFlowService.invalid("보일 채널을 골라 주세요.");
        return DisplayFlowService.JSON.writeValueAsString(channels);
    }

    /** 받은 그림을 저장하지 않고 다시 만든 JPEG만 둔다 */
    public String image(byte[] bytes) {
        return image(bytes, "exhibitions", p -> "");
    }

    String image(byte[] bytes, String folder, Function<PhotoSanitizer.Photo, String> suffix) {
        try {
            String name = UUID.randomUUID().toString().replace("-", "");
            PhotoSanitizer.Photo p = sanitizer.sanitize(bytes);
            return storage.put(folder + "/" + name.substring(0, 2) + "/" + name + suffix.apply(p) + ".jpg", p.jpeg()).path();
        } catch (PhotoException e) {
            throw new BusinessException(ErrorCode.DISPLAY_IMAGE_INVALID, "JPG나 PNG 이미지를 10MB까지 올릴 수 있습니다.", Map.of("reason", e.reason.name()));
        }
    }

    // ---------------------------------------------------------------- 처리

    @Transactional
    public void requestReview(long id, Integer rowVersion, long adminUserId) {
        Flow f = flow.lock(KIND, id, rowVersion);
        if (load(id).sections.stream().noneMatch(s -> "Y".equals(s.useYn) && !s.items.isEmpty())) throw DisplayFlowService.invalid("상품이 든 탭이 하나는 있어야 합니다.");
        flow.requestReview(KIND, f, adminUserId, flow.now());
    }

    @Transactional
    public void approve(long id, Integer rowVersion, String reason, String detail, long adminUserId) {
        Flow f = flow.lock(KIND, id, rowVersion);
        flow.requireApprovable(KIND, f, adminUserId);
        audience.requireNoTagDiscount(id, flow.now());
        Exhibition e = load(id);
        Discount d = discount(channels(e), styleNos(e));
        if (e.benefitMaxDiscountRt != null && e.benefitMaxDiscountRt.compareTo(BigDecimal.valueOf(d.maxRt)) > 0)
            throw new BusinessException(ErrorCode.DISPLAY_DISCOUNT_OVERSTATED, "할인율 문구가 실제 최대 할인율 " + d.maxRt + "%보다 큽니다.", Map.of("actualMaxDiscountRt", d.maxRt));
        flow.approve(KIND, f, adminUserId, content(e, d), reason, detail, flow.now());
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
        flow.emergencyHide(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void revoke(long id, Integer rowVersion, String reason) {
        flow.revoke(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void delete(long id, Integer rowVersion, long adminUserId) {
        flow.delete(KIND, flow.lock(KIND, id, rowVersion), adminUserId, flow.now());
    }

    // ---------------------------------------------------------------- 게시할 내용

    record Discount(int maxRt, int minRt, int productCount, int maxRtProductCount) {}

    private Exhibition load(long id) {
        Exhibition e = mapper.findExhibition(id);
        if (e == null) throw DisplayFlowService.notFound(KIND);
        e.sections = mapper.findSections(id);
        Map<Long, List<Item>> items = mapper.findItems(id).stream().collect(Collectors.groupingBy(i -> i.exhibitionSectionId));
        for (Section s : e.sections) s.items = items.getOrDefault(s.exhibitionSectionId, List.of());
        e.targets = audience.targets(id);
        return e;
    }

    private List<ProductCard> cards(Exhibition e, List<String> styleNos) {
        List<String> ch = channels(e);
        return products.cards(ch == null || ch.contains("PC") ? SalesChannel.PC : SalesChannel.valueOf(ch.getFirst()), styleNos);
    }

    /** 보이는 탭의 상품 가운데 지금 보이고 품절이 아닌 것의 할인율 (PM-95 A). 고객 카드와 같은 값을 쓴다 */
    private Discount discount(List<String> channels, List<String> styleNos) {
        List<Integer> rates = products.cards(channels == null || channels.contains("PC") ? SalesChannel.PC : SalesChannel.valueOf(channels.getFirst()), styleNos).stream()
                .filter(c -> !c.soldOut).map(c -> c.discountRt == null ? 0 : c.discountRt).toList();
        int max = rates.stream().mapToInt(x -> x).max().orElse(0);
        return new Discount(max, rates.stream().mapToInt(x -> x).min().orElse(0), rates.size(), (int) rates.stream().filter(x -> x == max).count());
    }

    private static List<String> channels(Exhibition e) {
        return e.displayChannelJson == null ? null : Arrays.asList(DisplayFlowService.JSON.readValue(e.displayChannelJson, String[].class));
    }

    private static List<String> styleNos(Exhibition e) {
        return e.sections.stream().filter(s -> "Y".equals(s.useYn)).flatMap(s -> s.items.stream()).map(i -> i.styleNo).distinct().toList();
    }

    /** 공개 중인 버전의 할인율 문구가 지금도 맞는지 (매일 검증). 고치는 중인 행은 보지 않는다. 맞으면 null */
    @Transactional(readOnly = true)
    public String overstated(Version open) {
        JsonNode c = DisplayFlowService.JSON.readTree(open.contentJson), rt = c.get("maxDiscountRt"), ch = c.get("channels");
        if (rt == null || rt.isNull()) return null;
        List<String> channels = ch == null || ch.isNull() ? null : ch.valueStream().map(JsonNode::asString).toList();
        List<String> nos = c.get("sections").valueStream().flatMap(s -> s.get("items").valueStream()).map(i -> i.get("styleNo").asString()).distinct().toList();
        return rt.decimalValue().compareTo(BigDecimal.valueOf(discount(channels, nos).maxRt)) > 0 ? c.get("exhibitionNo").asString() : null;
    }

    /** 가격 반영 배치가 1분마다 돌아 할인 시작이 조금 늦을 수 있다. 이만큼은 기다린다 (구현 상수) */
    static final int OPEN_WAIT_MINUTES = 10;

    /**
     * 예약한 때가 된 기획전을 공개한다. 승인 뒤에 할인이 끝나 할인율 문구가 거짓이 됐으면 공개하지 않고 작성으로 돌린다 (PM-95 A).
     * @return 공개하지 않은 까닭. 공개했거나 할 일이 없으면 null
     */
    String open(long id, LocalDateTime now) {
        Flow f = mapper.lockFlow(KIND, id);
        if (f == null || !"SCHEDULED".equals(f.status) || f.startAt.isAfter(now)) return null;
        Exhibition e = load(id);
        Discount d = discount(channels(e), styleNos(e));
        boolean over = e.benefitMaxDiscountRt != null && e.benefitMaxDiscountRt.compareTo(BigDecimal.valueOf(d.maxRt)) > 0, ended = f.endAt != null && !f.endAt.isAfter(now);
        if (!over || ended) {
            flow.open(KIND, id, () -> content(e, d), now);
            return null;
        }
        if (now.isBefore(f.startAt.plusMinutes(OPEN_WAIT_MINUTES))) return null;
        String reason = "할인율 문구 " + e.benefitMaxDiscountRt.stripTrailingZeros().toPlainString() + "%가 실제 최대 할인율 " + d.maxRt + "%보다 커서 공개하지 않았습니다.";
        flow.refuseOpening(KIND, f, reason, now);
        return e.exhibitionNo + ": " + reason;
    }

    /** 고객에게 보일 내용의 사본. 칸을 바꾸면 CONTENT_SCHEMA_VER을 올린다 */
    private static Map<String, Object> content(Exhibition e, Discount d) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exhibitionNo", e.exhibitionNo);
        out.put("type", e.exhibitionTypeCd);
        out.put("name", e.customerDisplayNm);
        out.put("summary", e.summaryDesc);
        out.put("benefitNotice", e.benefitNoticeDesc);
        out.put("maxDiscountRt", e.benefitMaxDiscountRt);
        out.put("pcImageUrl", e.pcBannerImageUrl);
        out.put("mobileImageUrl", e.mobileBannerImageUrl);
        out.put("startAt", e.displayStartAt.toString());
        out.put("endAt", e.displayEndAt == null ? null : e.displayEndAt.toString());
        out.put("channels", tree(e.displayChannelJson));
        out.put("detailPriority", e.detailPagePrioritySn);
        if (!e.targets.isEmpty()) out.put("targets", AudienceService.content(e.targets));
        List<Map<String, Object>> sections = new ArrayList<>();
        for (Section s : e.sections) {
            if (!"Y".equals(s.useYn)) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("sectionId", s.exhibitionSectionId);
            x.put("name", s.sectionNm);
            x.put("description", s.sectionDesc);
            x.put("pcImageUrl", s.pcImageUrl);
            x.put("mobileImageUrl", s.mobileImageUrl);
            x.put("alt", s.alternativeTextCn);
            x.put("defaultSort", s.defaultSortMethodCd);
            x.put("startAt", s.displayStartAt == null ? null : s.displayStartAt.toString());
            x.put("endAt", s.displayEndAt == null ? null : s.displayEndAt.toString());
            x.put("channels", tree(s.displayChannelJson));
            List<Map<String, Object>> items = new ArrayList<>();
            for (Item i : s.items) {
                Map<String, Object> y = new LinkedHashMap<>();
                y.put("styleId", i.styleId);
                y.put("styleNo", i.styleNo);
                y.put("styleColorId", i.styleColorId);
                y.put("pin", i.pinSn);
                y.put("pinStartAt", i.pinStartAt == null ? null : i.pinStartAt.toString());
                y.put("pinEndAt", i.pinEndAt == null ? null : i.pinEndAt.toString());
                y.put("endAt", i.applyEndAt == null ? null : i.applyEndAt.toString());
                items.add(y);
            }
            x.put("items", items);
            sections.add(x);
        }
        out.put("sections", sections);
        out.put(DisplayFlowService.DISCOUNT_BASIS, map(d));
        return out;
    }

    private static Map<String, Object> map(Discount d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("maxRt", d.maxRt);
        m.put("minRt", d.minRt);
        m.put("productCount", d.productCount);
        m.put("maxRtProductCount", d.maxRtProductCount);
        return m;
    }

    static Object tree(String json) {
        return json == null ? null : DisplayFlowService.JSON.readValue(json, Object.class);
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Page search(String status, String type, String keyword, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        List<Map<String, Object>> rows = mapper.search(KIND, status, type, keyword, Math.multiplyExact(p - 1, n), n);
        rows.forEach(r -> r.put("visible", DisplayQueryService.yes(r.get("visible"))));
        return new Page(rows, mapper.countSearch(KIND, status, type, keyword), p, n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id, long adminUserId, List<String> permissions) {
        Flow f = mapper.findFlow(KIND, id);
        if (f == null) throw DisplayFlowService.notFound(KIND);
        Exhibition e = load(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exhibitionId", id);
        out.put("exhibitionNo", e.exhibitionNo);
        out.put("type", e.exhibitionTypeCd);
        out.put("campaignId", e.campaignId);
        out.put("name", e.exhibitionNm);
        out.put("displayName", e.customerDisplayNm);
        out.put("summary", e.summaryDesc);
        out.put("benefitNotice", e.benefitNoticeDesc);
        out.put("maxDiscountRt", e.benefitMaxDiscountRt);
        out.put("pcImage", e.pcBannerImageUrl);
        out.put("mobileImage", e.mobileBannerImageUrl);
        out.put("channels", tree(e.displayChannelJson));
        out.put("detailPage", "Y".equals(e.detailPageDisplayYn));
        out.put("detailPriority", e.detailPagePrioritySn);
        out.put("targets", e.targets);
        out.putAll(flow.head(KIND, f, adminUserId, permissions));
        Map<String, ProductCard> cards = cards(e, e.sections.stream().flatMap(s -> s.items.stream()).map(i -> i.styleNo).distinct().toList()).stream().collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
        List<Map<String, Object>> sections = new ArrayList<>();
        for (Section s : e.sections) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("sectionId", s.exhibitionSectionId);
            x.put("name", s.sectionNm);
            x.put("description", s.sectionDesc);
            x.put("pcImage", s.pcImageUrl);
            x.put("mobileImage", s.mobileImageUrl);
            x.put("alt", s.alternativeTextCn);
            x.put("defaultSort", s.defaultSortMethodCd);
            x.put("startAt", s.displayStartAt);
            x.put("endAt", s.displayEndAt);
            x.put("channels", tree(s.displayChannelJson));
            x.put("use", "Y".equals(s.useYn));
            x.put("items", s.items.stream().map(i -> item(i, cards.get(i.styleNo))).toList());
            sections.add(x);
        }
        out.put("sections", sections);
        Discount d = discount(channels(e), styleNos(e));
        out.put("discount", map(d));
        out.put("changedItems", flow.changedItems(KIND, id, content(e, d)));
        return out;
    }

    private static Map<String, Object> item(Item i, ProductCard c) {
        Map<String, Object> y = new LinkedHashMap<>();
        y.put("styleId", i.styleId);
        y.put("styleColorId", i.styleColorId);
        y.put("pin", i.pinSn);
        y.put("pinStartAt", i.pinStartAt);
        y.put("pinEndAt", i.pinEndAt);
        y.put("endAt", i.applyEndAt);
        y.put("note", i.exceptionReasonCn);
        y.put("styleNo", i.styleNo);
        y.put("styleName", i.styleNm);
        y.put("colorName", i.colorNm);
        y.put("visible", c != null);
        y.put("thumbnailUrl", c == null ? null : c.thumbnailUrl);
        y.put("salePriceAmt", c == null ? null : c.salePriceAmt);
        y.put("discountRt", c == null ? null : c.discountRt);
        y.put("soldOut", c == null ? null : c.soldOut);
        return y;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> versions(long id) {
        return flow.versions(KIND, id);
    }

    /** 품번 여러 개로 한 번에. 못 찾은 품번도 돌려준다 */
    public record Lookup(List<Map<String, Object>> items, List<String> missing) {}

    @Transactional(readOnly = true)
    public Lookup lookup(List<String> styleNos) {
        List<String> nos = styleNos == null ? List.of() : styleNos.stream().filter(Objects::nonNull).map(s -> s.strip().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty()).distinct().toList();
        if (nos.isEmpty() || nos.size() > ITEM_MAX) throw DisplayFlowService.invalid("품번을 1개부터 " + ITEM_MAX + "개까지 넣어 주세요.");
        Map<Object, Map<String, Object>> found = colors(mapper.findStylesByNo(nos)).stream().collect(Collectors.toMap(r -> r.get("styleNo"), Function.identity()));
        return new Lookup(nos.stream().map(found::get).filter(Objects::nonNull).toList(), nos.stream().filter(n -> !found.containsKey(n)).toList());
    }

    /** 끝나지 않은 캠페인 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> campaigns() {
        return mapper.findCampaigns(flow.now());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> products(String keyword) {
        if (keyword == null || keyword.strip().length() < 2) return List.of();
        return colors(mapper.searchStyles(keyword.strip()));
    }

    private List<Map<String, Object>> colors(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) return rows;
        Map<Object, List<Map<String, Object>>> colors = mapper.findStyleColors(rows.stream().map(r -> ((Number) r.get("styleId")).longValue()).toList()).stream()
                .collect(Collectors.groupingBy(c -> c.get("styleId")));
        for (Map<String, Object> r : rows) {
            List<Map<String, Object>> mine = colors.getOrDefault(r.get("styleId"), List.of());
            mine.forEach(c -> c.remove("styleId"));
            r.put("colors", mine);
        }
        return rows;
    }
}
