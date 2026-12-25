package com.shop.display.service;

import com.shop.common.web.SalesChannel;
import com.shop.display.domain.MenuRows.*;
import com.shop.display.mapper.MenuMapper;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 고객 메뉴 (PM-401 A). 결과를 쌓지 않고 열 때마다 조건으로 고른다: 같은 종류는 "또는", 다른 종류는 "그리고", 빼기가 넣기보다, 직접 넣거나 뺀 상품이 조건보다 앞선다.
 * 넣는 조건이 하나도 켜져 있지 않으면 빈 메뉴다. 판정은 여기 한 곳에서만 하므로 목록과 개수가 어긋나지 않는다.
 */
@Service
public class MenuService {

    /** 따라가는 후속 메뉴의 수 */
    private static final int SUCCESSOR_MAX = 5;

    /** @param genderFixed 성별 조건이 있는 메뉴. 화면이 성별 고르기를 보이지 않는다 */
    public record MenuNode(String pathKey, String parentPathKey, int level, String name, String nameKo, int sortSn, long styleCnt, boolean genderFixed, List<MenuNode> children) {}
    public record Redirect(String path) {}

    private final MenuMapper mapper;
    private final ProductQueryService products;
    private final DisplayFlowService flow;

    public MenuService(MenuMapper mapper, ProductQueryService products, DisplayFlowService flow) {
        this.mapper = mapper;
        this.products = products;
        this.flow = flow;
    }

    // ---------------------------------------------------------------- 판정

    static boolean on(Rule r, LocalDateTime now) {
        return "Y".equals(r.useYn) && (r.applyStartAt == null || !now.isBefore(r.applyStartAt)) && (r.applyEndAt == null || now.isBefore(r.applyEndAt));
    }

    static boolean on(MenuItem i, LocalDateTime now) {
        return i.applyEndAt == null || now.isBefore(i.applyEndAt);
    }

    static boolean pinned(MenuItem i, LocalDateTime now) {
        return i.pinSn != null && on(i, now) && (i.pinStartAt == null || !now.isBefore(i.pinStartAt)) && (i.pinEndAt == null || now.isBefore(i.pinEndAt));
    }

    private static boolean matches(Rule r, MenuStyle s) {
        return switch (r.ruleConditionTypeCd) {
            case "CATEGORY" -> s.categoryPath.equals(r.categoryPath) || s.categoryPath.startsWith(r.categoryPath + "/");
            case "GENDER" -> r.targetGenderCd.equals(s.targetGenderCd);
            case "BRAND" -> r.brandId == s.brandId || r.brandId.equals(s.parentBrandId);
            case "SEASON" -> r.seasonId == s.seasonId;
            default -> false;
        };
    }

    static List<MenuStyle> select(List<MenuStyle> visible, List<Rule> rules, List<MenuItem> items, LocalDateTime now) {
        Map<Long, String> direct = items.stream().filter(i -> on(i, now)).collect(Collectors.toMap(i -> i.styleId, i -> i.inclusionTypeCd));
        List<Rule> live = rules.stream().filter(r -> on(r, now)).toList();
        Map<String, List<Rule>> include = live.stream().filter(r -> "INCLUDE".equals(r.inclusionTypeCd)).collect(Collectors.groupingBy(r -> r.ruleConditionTypeCd));
        List<Rule> exclude = live.stream().filter(r -> "EXCLUDE".equals(r.inclusionTypeCd)).toList();
        return visible.stream().filter(s -> {
            String d = direct.get(s.styleId);
            if (d != null) return "INCLUDE".equals(d);
            return !include.isEmpty() && exclude.stream().noneMatch(r -> matches(r, s)) && include.values().stream().allMatch(same -> same.stream().anyMatch(r -> matches(r, s)));
        }).toList();
    }

    // ---------------------------------------------------------------- 고객

    /** 중지한 메뉴와, 위가 중지된 메뉴는 빠진다 */
    @Transactional(readOnly = true)
    public List<MenuNode> tree(SalesChannel channel) {
        LocalDateTime now = flow.now();
        List<MenuStyle> visible = mapper.findVisibleStyles(now, channel.name());
        Map<Long, List<Rule>> rules = mapper.findRules(null).stream().collect(Collectors.groupingBy(r -> r.displayCategoryId));
        Map<Long, List<MenuItem>> items = mapper.findItems(null).stream().collect(Collectors.groupingBy(i -> i.displayCategoryId));
        Map<String, MenuNode> byPath = new HashMap<>();
        List<MenuNode> roots = new ArrayList<>();
        for (Menu m : mapper.findMenus()) {
            if (!"Y".equals(m.useYn)) continue;
            MenuNode parent = m.parentPathKeyVal == null ? null : byPath.get(m.parentPathKeyVal);
            if (m.parentPathKeyVal != null && parent == null) continue;
            List<Rule> mine = rules.getOrDefault(m.displayCategoryId, List.of());
            long n = select(visible, mine, items.getOrDefault(m.displayCategoryId, List.of()), now).stream().filter(s -> s.hasColor).count();
            MenuNode node = new MenuNode(m.displayCategoryPathKeyVal, m.parentPathKeyVal, level(m), m.displayCategoryEnNm, m.displayCategoryNm, m.sortSn, n,
                    mine.stream().anyMatch(r -> on(r, now) && "GENDER".equals(r.ruleConditionTypeCd) && "INCLUDE".equals(r.inclusionTypeCd)), new ArrayList<>());
            byPath.put(node.pathKey, node);
            (parent == null ? roots : parent.children).add(node);
        }
        return roots;
    }

    static int level(Menu m) {
        return m.depth3Cd != null ? 3 : m.depth2Cd != null ? 2 : 1;
    }

    /** 정렬을 고르지 않았으면 메뉴의 기본 정렬이고, 그때만 고정한 상품이 맨 앞에 온다 */
    @Transactional(readOnly = true)
    public ProductQueryService.Page products(SalesChannel channel, String path, ProductQueryService.Gender gender, ProductQueryService.Sort sort, String cursor, int size) {
        Menu m = mapper.findByPath(path);
        if (m == null || !shown(m)) return new ProductQueryService.Page(List.of(), null, 0);
        LocalDateTime now = flow.now();
        List<MenuItem> items = mapper.findItems(List.of(m.displayCategoryId));
        List<MenuStyle> visible = mapper.findVisibleStyles(now, channel.name());
        List<Long> ids = select(visible, mapper.findRules(List.of(m.displayCategoryId)), items, now).stream().map(s -> s.styleId).toList();
        ProductQueryService.Sort by = sort != null ? sort : "PRICE_ASC".equals(m.defaultSortMethodCd) ? ProductQueryService.Sort.PRICE_ASC : ProductQueryService.Sort.NEW;
        Set<Long> in = new HashSet<>(ids);
        List<MenuItem> pins = sort != null ? List.of() : items.stream().filter(i -> pinned(i, now) && in.contains(i.styleId)).toList();
        if (pins.isEmpty()) return products.listOf(channel, ids, gender, by, cursor, size);

        Map<Long, String> genders = visible.stream().collect(Collectors.toMap(s -> s.styleId, s -> s.targetGenderCd));   // 카드에는 성별이 없다
        List<ProductCard> front = products.cards(channel, pins.stream().map(i -> i.styleNo).toList()).stream().filter(c -> gender == null || gender.name().equals(genders.get(c.styleId))).toList();
        Set<Long> pinned = front.stream().map(c -> c.styleId).collect(Collectors.toSet());
        List<Long> rest = ids.stream().filter(i -> !pinned.contains(i)).toList();
        boolean first = cursor == null || cursor.isBlank();
        ProductQueryService.Page p = products.listOf(channel, rest, gender, by, cursor, first ? Math.max(1, size - front.size()) : size);
        if (!first) return p;
        List<ProductCard> all = new ArrayList<>(front);
        all.addAll(p.items());
        return new ProductQueryService.Page(all, p.nextCursor(), p.totalCnt() + front.size());
    }

    /** 메인 화면의 신상품 줄. 메뉴를 정하지 않으면 모든 상품에서 고른다 */
    List<ProductCard> newest(SalesChannel channel, Long menuId, String gender, int limit, LocalDateTime now) {
        List<MenuStyle> visible = mapper.findVisibleStyles(now, channel.name());
        if (menuId != null) {
            Menu m = mapper.find(menuId);
            if (m == null || !shown(m)) return List.of();
            visible = select(visible, mapper.findRules(List.of(menuId)), mapper.findItems(List.of(menuId)), now);
        }
        List<Long> ids = visible.stream().filter(s -> s.hasColor && (gender == null || gender.equals(s.targetGenderCd))).map(s -> s.styleId).toList();
        return products.listOf(channel, ids, null, ProductQueryService.Sort.NEW, null, limit).items();
    }

    /** 자기와 위의 메뉴가 모두 쓰는 중 */
    private boolean shown(Menu m) {
        for (Menu x = m; x != null; x = x.parentPathKeyVal == null ? null : mapper.findByPath(x.parentPathKeyVal)) if (!"Y".equals(x.useYn)) return false;
        return true;
    }

    /** 옛 주소(대문자, 밑줄)와 중지한 메뉴의 주소를 지금 쓰는 메뉴로. 갈 곳이 없으면 path가 null이고 화면은 전체 상품을 보인다 */
    @Transactional(readOnly = true)
    public Redirect redirect(String raw) {
        String path = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT).replace('_', '-');
        return new Redirect(path.length() > 62 ? null : resolve(mapper.findByPath(path)));
    }

    String resolve(Menu m) {
        for (int i = 0; m != null && i <= SUCCESSOR_MAX; i++) {
            if (shown(m)) return m.displayCategoryPathKeyVal;
            m = m.successorDisplayCategoryId == null ? null : mapper.find(m.successorDisplayCategoryId);
        }
        return null;
    }

    /**
     * 상품 상세의 경로 표시 (확정표 2장): 눌러 들어온 메뉴에 지금도 있으면 그 메뉴, 아니면 그 상품의 관리 분류를 넣는 조건이 있는 가장 깊은 메뉴, 같은 깊이면 경로가 사전 순으로 앞선 것
     */
    @Transactional(readOnly = true)
    public String pathOf(SalesChannel channel, String styleNo, String from) {
        LocalDateTime now = flow.now();
        List<MenuStyle> one = mapper.findVisibleStyles(now, channel.name()).stream().filter(s -> s.styleNo.equals(styleNo)).toList();
        if (one.isEmpty()) return null;
        Map<Long, List<Rule>> rules = mapper.findRules(null).stream().collect(Collectors.groupingBy(r -> r.displayCategoryId));
        Map<Long, List<MenuItem>> items = mapper.findItems(null).stream().collect(Collectors.groupingBy(i -> i.displayCategoryId));
        List<Menu> all = mapper.findMenus();
        Map<String, Menu> byPath = all.stream().collect(Collectors.toMap(m -> m.displayCategoryPathKeyVal, Function.identity()));
        List<Menu> in = all.stream().filter(m -> {
            for (Menu x = m; x != null; x = x.parentPathKeyVal == null ? null : byPath.get(x.parentPathKeyVal)) if (!"Y".equals(x.useYn)) return false;
            return !select(one, rules.getOrDefault(m.displayCategoryId, List.of()), items.getOrDefault(m.displayCategoryId, List.of()), now).isEmpty();
        }).toList();
        if (from != null && in.stream().anyMatch(m -> m.displayCategoryPathKeyVal.equals(from))) return from;
        return in.stream().filter(m -> rules.getOrDefault(m.displayCategoryId, List.of()).stream().anyMatch(r -> on(r, now) && "CATEGORY".equals(r.ruleConditionTypeCd) && "INCLUDE".equals(r.inclusionTypeCd) && matches(r, one.getFirst())))
                .min(Comparator.comparing((Menu m) -> -level(m)).thenComparing(m -> m.displayCategoryPathKeyVal)).map(m -> m.displayCategoryPathKeyVal).orElse(null);
    }
}
