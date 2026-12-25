package com.shop.product.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.domain.StyleRelation;
import com.shop.product.mapper.StyleRelationMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 연관 상품 (PC-403 A, PC-406 A): 담당자가 고른 것만 저장한다. 살 수 있는지는 읽을 때마다 다시 본다.
 * 보일 것이 하나도 없는 컬러만 화면이 같은 분류의 신상품으로 채운다. 섞지 않는다.
 */
@Service
public class StyleRelationService {

    static final String TABLE = "PRD_STYLE_RELATION";
    private static final String PAIR = "SETUP_PAIR", SUBSTITUTE = "SUBSTITUTE", SUCCESSOR = "SUCCESSOR";
    private static final Set<String> TYPES = Set.of("COORDINATION", PAIR, SUBSTITUTE, SUCCESSOR);
    /** 구현 상수: 한 상품에서 고르는 줄 수 */
    private static final int MAX = 50;

    public record Input(Integer rowVersion, Long baseColorId, String type, Long styleId, Long colorId, String title, LocalDateTime startAt, LocalDateTime endAt) {}
    public record OrderLine(Long relationId, Integer rowVersion) {}
    /** 고객에게 보일 한 줄. @param colorCd 카드가 먼저 보일 컬러. 고르지 않았으면 null @param title 담당자가 적은 말. 없으면 null이고 화면이 유형의 기본 말을 쓴다 */
    public record Related(String type, String title, String colorCd, ProductCard product) {}

    private final StyleRelationMapper mapper;
    private final ProductQueryService products;
    private final NamedLock locks;
    private final AdminWorkLog workLog;
    private final Clock clock;

    public StyleRelationService(StyleRelationMapper mapper, ProductQueryService products, NamedLock locks, AdminWorkLog workLog, Clock clock) {
        this.mapper = mapper;
        this.products = products;
        this.locks = locks;
        this.workLog = workLog;
        this.clock = clock;
    }

    /** 이 상품에서 본 모양. 상대가 고른 셋업 짝은 기준과 상대를 뒤집고, 문구는 상대 상품에 맞춘 말이라 쓰지 않는다 */
    private record Side(StyleRelation row, boolean fromOther, Long baseColorId, String baseColorNm, long styleId, String styleNo, String styleNm, Long colorId, String colorCd, String colorNm, String title) {}

    private List<Side> sides(long styleId) {
        return mapper.findOf(styleId).stream().map(r -> r.styleId == styleId
                ? new Side(r, false, r.styleColorId, r.colorDisplayNm, r.relatedStyleId, r.relatedStyleNo, r.relatedStyleNm, r.relatedStyleColorId, r.relatedColorCd, r.relatedColorDisplayNm, r.relationTitleNm)
                : new Side(r, true, r.relatedStyleColorId, r.relatedColorDisplayNm, r.styleId, r.styleNo, r.styleNm, r.styleColorId, r.colorCd, r.colorDisplayNm, null)).toList();
    }

    private Map<String, ProductCard> cards(SalesChannel channel, Collection<String> styleNos) {
        return products.cards(channel, List.copyOf(new LinkedHashSet<>(styleNos))).stream().collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
    }

    private static boolean buyable(ProductCard card, Long colorId) {
        return card != null && card.colors.stream().filter(c -> colorId == null || c.styleColorId.equals(colorId)).anyMatch(c -> c.sizes.stream().anyMatch(z -> z.purchasable));
    }

    private static boolean inPeriod(StyleRelation r, LocalDateTime now) {
        return (r.displayStartAt == null || !r.displayStartAt.isAfter(now)) && (r.displayEndAt == null || r.displayEndAt.isAfter(now));
    }

    // ---------------------------------------------------------------- 고객

    /** 컬러 코드마다 보일 줄. 보일 것이 없는 컬러는 빈 목록이고 화면이 저절로 고른 줄로 채운다 */
    @Transactional(readOnly = true)
    public Map<String, List<Related>> related(SalesChannel channel, String styleNo) {
        ProductCard base = products.cards(channel, List.of(styleNo)).stream().findFirst().orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품을 찾을 수 없습니다."));
        LocalDateTime now = LocalDateTime.now(clock);
        List<Side> sides = sides(base.styleId).stream().filter(s -> "Y".equals(s.row.useYn) && inPeriod(s.row, now)).toList();
        Map<String, ProductCard> cards = sides.isEmpty() ? Map.of() : cards(channel, sides.stream().map(Side::styleNo).toList());
        Map<String, List<Related>> out = new LinkedHashMap<>();
        for (ProductCard.ColorChip color : base.colors) {
            boolean selling = buyable(base, color.styleColorId);
            Set<String> seen = new HashSet<>();
            out.put(color.colorCd, sides.stream()
                    .filter(s -> s.baseColorId == null || s.baseColorId.equals(color.styleColorId))
                    .filter(s -> !SUBSTITUTE.equals(s.row.relationTypeCd) || !selling)
                    .filter(s -> buyable(cards.get(s.styleNo), s.colorId))
                    .filter(s -> seen.add(s.styleNo + "/" + s.colorCd))
                    .map(s -> new Related(s.row.relationTypeCd, s.title, s.colorCd, cards.get(s.styleNo))).toList());
        }
        return out;
    }

    // ---------------------------------------------------------------- 관리자

    @Transactional(readOnly = true)
    public Map<String, Object> list(long styleId) {
        String styleNo = mapper.findStyleNo(styleId);
        if (styleNo == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
        LocalDateTime now = LocalDateTime.now(clock);
        List<Side> sides = sides(styleId);
        Set<String> nos = new LinkedHashSet<>(List.of(styleNo));
        sides.forEach(s -> nos.add(s.styleNo));
        Map<String, ProductCard> cards = cards(SalesChannel.PC, nos);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", sides.stream().map(s -> {
            ProductCard card = cards.get(s.styleNo);
            boolean on = "Y".equals(s.row.useYn);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("relationId", s.row.styleRelationId);
            x.put("rowVersion", s.row.rowVer);
            x.put("baseColorId", s.baseColorId);
            x.put("baseColorName", s.baseColorNm);
            x.put("type", s.row.relationTypeCd);
            x.put("styleId", s.styleId);
            x.put("styleNo", s.styleNo);
            x.put("styleName", s.styleNm);
            x.put("colorId", s.colorId);
            x.put("colorName", s.colorNm);
            x.put("imageUrl", image(card, s.colorId));
            x.put("title", s.title);
            x.put("sort", s.row.sortSn);
            x.put("startAt", s.row.displayStartAt);
            x.put("endAt", s.row.displayEndAt);
            x.put("on", on);
            x.put("pickedByName", s.row.registeredByAdminNm);
            x.put("status", status(s, card, cards.get(styleNo), now));
            x.put("fromOther", s.fromOther);
            x.put("actions", s.fromOther ? List.of() : List.of("EDIT", on ? "HIDE" : "SHOW", "MOVE", "DELETE"));
            return x;
        }).toList());
        out.put("colors", mapper.findColors(styleId));
        return out;
    }

    private static String image(ProductCard card, Long colorId) {
        if (card == null) return null;
        return card.colors.stream().filter(c -> c.styleColorId.equals(colorId) && c.thumbnailUrl != null).map(c -> c.thumbnailUrl).findFirst().orElse(card.thumbnailUrl);
    }

    private static String status(Side s, ProductCard card, ProductCard base, LocalDateTime now) {
        StyleRelation r = s.row;
        if (!"Y".equals(r.useYn)) return "HIDDEN";
        if (r.displayStartAt != null && r.displayStartAt.isAfter(now)) return "BEFORE_PERIOD";
        if (r.displayEndAt != null && !r.displayEndAt.isAfter(now)) return "ENDED";
        // 뒤집힌 줄은 상대의 판매 상태를 카드로만 본다
        List<String> states = s.fromOther ? List.of() : Arrays.asList(r.relatedSaleStatusCd, r.relatedColorSaleStatusCd);
        for (String bad : List.of("DISCONTINUED", "SUSPENDED")) if (states.contains(bad)) return bad;
        if (card == null || s.colorId != null && card.colors.stream().noneMatch(c -> c.styleColorId.equals(s.colorId))) return "NOT_DISPLAYED";
        if (!buyable(card, s.colorId)) {
            List<ProductCard.Size> sizes = card.colors.stream().filter(c -> s.colorId == null || c.styleColorId.equals(s.colorId)).flatMap(c -> c.sizes.stream()).toList();
            return !sizes.isEmpty() && sizes.stream().allMatch(z -> z.soldOut) ? "SOLD_OUT" : "NOT_DISPLAYED";
        }
        if (SUBSTITUTE.equals(r.relationTypeCd) && base != null
                && base.colors.stream().filter(c -> s.baseColorId == null || c.styleColorId.equals(s.baseColorId)).allMatch(c -> buyable(base, c.styleColorId))) return "WAITING";
        return "VISIBLE";
    }

    @Transactional
    public long create(long styleId, Input in, long adminUserId) {
        lock(styleId, in.type, in.styleId);
        StyleRelation r = new StyleRelation();
        r.styleId = styleId;
        r.registeredByAdminUserId = adminUserId;
        r.sortSn = mapper.nextSort(styleId);
        fill(r, in);
        if (mapper.findOf(styleId).stream().filter(x -> x.styleId == styleId).count() >= MAX) throw bad("한 상품에는 " + MAX + "개까지 고를 수 있습니다.");
        mapper.insert(r);
        log(adminUserId, r, "연관 상품 넣기", null);
        return r.styleRelationId;
    }

    @Transactional
    public void update(long styleId, long id, Input in, long adminUserId) {
        lock(styleId, in.type, in.styleId);
        StyleRelation r = own(styleId, id, in.rowVersion);
        Map<String, Object> before = values(r);
        fill(r, in);
        RowVersions.requireUpdated(mapper.update(r), TABLE, id);
        log(adminUserId, r, "연관 상품 고치기", before);
    }

    @Transactional
    public void turn(long styleId, long id, Integer rowVersion, boolean on, long adminUserId) {
        lock(styleId, null, null);
        StyleRelation r = own(styleId, id, rowVersion);
        r.useYn = on ? "Y" : "N";
        RowVersions.requireUpdated(mapper.update(r), TABLE, id);
        log(adminUserId, r, on ? "연관 상품 다시 보이기" : "연관 상품 숨기기", null);
    }

    @Transactional
    public void order(long styleId, List<OrderLine> lines, long adminUserId) {
        lock(styleId, null, null);
        Map<Long, StyleRelation> mine = mapper.findOf(styleId).stream().filter(r -> r.styleId == styleId).collect(Collectors.toMap(r -> r.styleRelationId, Function.identity()));
        if (lines == null || lines.stream().anyMatch(l -> l == null || l.relationId == null || l.rowVersion == null)) throw bad("순서를 정할 줄을 모두 보내 주세요.");
        // 그사이 다른 담당자가 넣거나 뺐으면 화면의 순서가 옛것이다
        if (lines.size() != mine.size() || !lines.stream().map(OrderLine::relationId).collect(Collectors.toSet()).equals(mine.keySet())) throw new RowVersionConflictException(TABLE, styleId);
        int n = 0;
        for (OrderLine l : lines) {
            StyleRelation r = mine.get(l.relationId);
            if (!r.rowVer.equals(l.rowVersion)) throw new RowVersionConflictException(TABLE, l.relationId);
            n++;
            if (r.sortSn == n) continue;
            r.sortSn = n;
            RowVersions.requireUpdated(mapper.update(r), TABLE, r.styleRelationId);
        }
        if (n > 0) workLog.together(adminUserId, "PRD_STYLE", "PRD_STYLE", styleId, "연관 상품 순서 바꾸기", null, Map.of("순서", lines.stream().map(OrderLine::relationId).toList()));
    }

    @Transactional
    public void delete(long styleId, long id, Integer rowVersion, long adminUserId) {
        lock(styleId, null, null);
        StyleRelation r = own(styleId, id, rowVersion);
        RowVersions.requireUpdated(mapper.delete(id, r.rowVer), TABLE, id);
        log(adminUserId, r, "연관 상품 빼기", null);
    }

    /**
     * 후속 상품은 서로 다른 상품의 줄이 이어져 고리가 되므로 한 줄로 세운다. 이름 잠금이 행 잠금보다 먼저다.
     * 줄을 넣으면 FK가 상대 상품의 행도 잡으므로, 두 상품을 서로 고르는 두 담당자가 엇갈리지 않게 번호 순으로 함께 잠근다.
     */
    private void lock(long styleId, String type, Long relatedId) {
        if (SUCCESSOR.equals(type)) locks.lock(List.of("STYLE_SUCCESSOR"));
        if (!mapper.lockStyles(relatedId == null ? List.of(styleId) : List.of(styleId, relatedId)).contains(styleId)) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
    }

    private StyleRelation own(long styleId, long id, Integer rowVersion) {
        StyleRelation r = mapper.find(id);
        if (r == null || r.styleId != styleId) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "연관 상품이 없습니다: " + id);
        if (rowVersion == null) throw bad("행 버전이 필요합니다.");
        if (!r.rowVer.equals(rowVersion)) throw new RowVersionConflictException(TABLE, id);
        return r;
    }

    private void fill(StyleRelation r, Input in) {
        if (in.type == null || !TYPES.contains(in.type)) throw bad("관계를 골라 주세요.");
        if (in.styleId == null || mapper.countStyle(in.styleId) == 0) throw bad("보일 상품을 골라 주세요.");
        if (in.styleId.equals(r.styleId)) throw bad("자기 자신은 고를 수 없습니다.");
        if (in.baseColorId != null && mapper.countColor(r.styleId, in.baseColorId) == 0) throw bad("이 상품의 컬러가 아닙니다.");
        if (in.colorId != null && mapper.countColor(in.styleId, in.colorId) == 0) throw bad("고른 상품의 컬러가 아닙니다.");
        String title = in.title == null || in.title.isBlank() ? null : in.title.strip();
        if (title != null && title.length() > 50) throw bad("문구는 50자까지입니다.");
        if (in.startAt != null && in.endAt != null && !in.endAt.isAfter(in.startAt)) throw bad("끝은 시작보다 뒤여야 합니다.");
        if (SUCCESSOR.equals(in.type) && reaches(in.styleId, r.styleId, r.styleRelationId)) throw bad("후속 상품이 돌고 돌아 이 상품으로 옵니다.");
        r.styleColorId = in.baseColorId;
        r.relationTypeCd = in.type;
        r.relatedStyleId = in.styleId;
        r.relatedStyleColorId = in.colorId;
        r.relationTitleNm = title;
        r.displayStartAt = in.startAt;
        r.displayEndAt = in.endAt;
        if (mapper.countSame(r) > 0) throw new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, "이미 고른 상품입니다.");
    }

    private boolean reaches(long from, long to, Long exceptId) {
        Deque<Long> next = new ArrayDeque<>(List.of(from));
        Set<Long> seen = new HashSet<>();
        while (!next.isEmpty()) {
            long s = next.pop();
            if (s == to) return true;
            if (seen.add(s)) next.addAll(mapper.findSuccessors(s, exceptId));
        }
        return false;
    }

    private static Map<String, Object> values(StyleRelation r) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("관계", r.relationTypeCd);
        x.put("기준컬러", r.styleColorId);
        x.put("상품", r.relatedStyleId);
        x.put("컬러", r.relatedStyleColorId);
        x.put("문구", r.relationTitleNm);
        x.put("시작", r.displayStartAt == null ? null : r.displayStartAt.toString());
        x.put("종료", r.displayEndAt == null ? null : r.displayEndAt.toString());
        return x;
    }

    private void log(long adminUserId, StyleRelation r, String work, Map<String, Object> before) {
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("연관번호", r.styleRelationId);
        if (before != null) more.put("전", before);
        more.put(before == null ? "내용" : "후", values(r));
        workLog.together(adminUserId, "PRD_STYLE", "PRD_STYLE", r.styleId, work, null, more);
    }

    private static BusinessException bad(String message) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, message);
    }
}
