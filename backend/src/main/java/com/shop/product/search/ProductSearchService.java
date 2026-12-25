package com.shop.product.search;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.search.StyleFinder.Found;
import com.shop.product.search.StyleFinder.PriceRange;
import com.shop.product.search.StyleFinder.Sort;
import com.shop.product.service.ProductQueryService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 상품 검색 (검색-방식 수정 B, IM-1575 조건부 B). 검색어는 저장하지도 기록하지도 않는다.
 * 순서: 품번이면 그 상품 → 값을 뗀다 → 낱말로 나눈다 → 모두 맞는 상품. 하나도 없으면 비슷한 말을 권하고, 권할 말이 없으면 모르는 낱말을 빼고 다시 찾아 무엇을 뺐는지 알린다.
 */
@Service
@EnableConfigurationProperties(SearchProperties.class)
public class ProductSearchService {

    /**
     * @param totalCnt   첫 쪽에서만
     * @param expandedTo 사전으로 넓혀 찾은 말. 넓히지 않았으면 null
     * @param suggestion 결과가 없을 때 비슷한 말
     * @param ignored    빼고 찾은 낱말. 없으면 빈 목록
     */
    public record Page(List<ProductCard> items, String nextCursor, Integer totalCnt, String expandedTo, String suggestion, List<String> ignored) {}

    public record Preview(List<ProductCard> items) {}

    static final int MAX_LENGTH = 100, MAX_TERMS = 8, PREVIEW = 5, MAX_SIZE = 100;
    private static final Page NOTHING = new Page(List.of(), null, 0, null, null, List.of());
    private static final Pattern STYLE_NO = Pattern.compile("[a-z]{2}[0-9]{2}[a-z]{4}[0-9]{3}"), WORDS = Pattern.compile("[^\\p{L}\\p{N}]");

    private final SearchDictionary dictionary;
    private final StyleFinder finder;
    private final SearchMapper mapper;
    private final ProductQueryService products;
    private final SearchProperties props;
    private final Clock clock;
    private final Map<String, int[]> uses = new ConcurrentHashMap<>();
    private volatile Categories categories;

    public ProductSearchService(SearchDictionary dictionary, StyleFinder finder, SearchMapper mapper, ProductQueryService products, SearchProperties props, Clock clock) {
        this.dictionary = dictionary;
        this.finder = finder;
        this.mapper = mapper;
        this.products = products;
        this.props = props;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page search(SalesChannel channel, String q, ProductQueryService.Gender gender, Sort sort, String cursor, int size, String address) {
        limit("S|" + address, props.searchPerMinute());
        String query = checked(q);
        int n = Math.min(Math.max(size, 1), MAX_SIZE);
        if (!longEnough(query)) return NOTHING;
        String no = WORDS.matcher(SearchDictionary.plain(query)).replaceAll("");
        if (STYLE_NO.matcher(no).matches()) {
            List<ProductCard> one = products.cards(channel, List.of(no.toUpperCase(java.util.Locale.ROOT)));
            return new Page(one, null, one.size(), null, null, List.of());
        }
        Cursor c = cursor == null || cursor.isBlank() ? null : Cursor.decode(cursor, sort);
        Asked a = read(query, gender);
        if (a == null) return NOTHING;
        List<Found> rows = find(channel, a, sort, c == null ? null : c.last(), n + 1, c != null && c.relaxed());
        List<String> ignored = List.of();
        boolean relaxed = c != null && c.relaxed();
        if (relaxed) ignored = a.unknown();
        if (rows.isEmpty() && c == null) {
            String near = suggestion(a);
            if (near != null) return new Page(List.of(), null, 0, null, near, List.of());
            if (a.canRelax()) {
                rows = find(channel, a, sort, null, n + 1, true);
                relaxed = !rows.isEmpty();
                if (relaxed) ignored = a.unknown();
            }
        }
        boolean more = rows.size() > n;
        List<Found> page = more ? rows.subList(0, n) : rows;
        String next = more ? new Cursor(sort, relaxed, page.getLast()).encode() : null;
        return new Page(products.cards(channel, page.stream().map(f -> f.styleNo).toList()), next, c != null ? null : rows.isEmpty() ? 0 : rows.getFirst().totalCnt, rows.isEmpty() ? null : a.expanded(), null, ignored);
    }

    /** 적는 동안의 상품. 검색과 같은 규칙이고 빼고 찾기와 권하기는 하지 않는다 */
    @Transactional(readOnly = true)
    public Preview preview(SalesChannel channel, String q, String address) {
        if (!props.previewEnabled()) throw new BusinessException(ErrorCode.SEARCH_PREVIEW_OFF, "Press enter to search.");
        limit("P|" + address, props.previewPerMinute());
        String query = checked(q);
        Asked a = longEnough(query) ? read(query, null) : null;
        if (a == null) return new Preview(List.of());
        List<SearchTerm> terms = new ArrayList<>(a.terms());
        // 아직 다 적지 않은 마지막 영문 낱말은 앞부분만 맞아도 된다: "coa" → coat
        if (!terms.isEmpty() && !terms.getLast().known() && query.toLowerCase(java.util.Locale.ROOT).endsWith(terms.getLast().word()) && terms.getLast().word().matches("[a-z0-9]{2,}"))
            terms.set(terms.size() - 1, new SearchTerm(terms.getLast().word(), false, List.of(new SearchTerm.Meaning("(?<![a-z-])" + terms.getLast().word(), List.of(), List.of(), List.of(), List.of(), null, null, null))));
        a = new Asked(terms, a.words(), a.gender(), a.price(), null);
        return new Preview(products.cards(channel, find(channel, a, Sort.RELEVANCE, null, PREVIEW, false).stream().map(f -> f.styleNo).toList()));
    }

    private List<Found> find(SalesChannel channel, Asked a, Sort sort, Found after, int limit, boolean relaxed) {
        List<SearchTerm> terms = relaxed ? a.terms().stream().filter(SearchTerm::known).toList() : a.terms();
        if (terms.stream().anyMatch(t -> t.meanings().isEmpty())) return List.of();   // 한 글자 낱말처럼 찾을 수 없는 것
        return finder.find(channel, LocalDateTime.now(clock), terms, a.gender(), a.price(), sort, after, limit);
    }

    // ---- 검색어 읽기

    /** @param words 고객이 적은 차례의 낱말(성별 포함, 버리는 말 제외) */
    private record Asked(List<SearchTerm> terms, List<String> words, String gender, PriceRange price, String expanded) {
        List<String> unknown() { return terms.stream().filter(t -> !t.known()).map(SearchTerm::word).toList(); }

        boolean canRelax() { return terms.stream().anyMatch(SearchTerm::known) && terms.stream().anyMatch(t -> !t.known()); }
    }

    private Asked read(String query, ProductQueryService.Gender chosen) {
        PriceWords price = PriceWords.read(query);
        List<String> words = dictionary.split(price.rest()).stream().filter(w -> !dictionary.ignored(w)).distinct().limit(MAX_TERMS).toList();
        Set<String> said = words.stream().map(dictionary::gender).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        String gender = chosen != null ? chosen.name() : said.size() == 1 ? said.iterator().next() : null;
        List<SearchTerm> terms = words.stream().filter(w -> dictionary.gender(w) == null).map(this::term).toList();
        if (terms.isEmpty() && gender == null && price.range().equals(PriceRange.ANY)) return null;
        // 고객의 말과 대표하는 말이 다를 때만: "잠바" → "점퍼"
        List<String> wide = new ArrayList<>();
        boolean widened = false;
        for (SearchTerm t : terms) {
            List<SearchDictionary.Concept> of = dictionary.of(t.word());
            String head = of.size() == 1 ? of.getFirst().words().getFirst() : t.word();
            boolean other = of.size() == 1 && !hasLatin(t.word()) && !head.replace(" ", "").equals(t.word());
            widened |= other;
            wide.add(other ? head : t.word());
        }
        return new Asked(terms, words, gender, price.range(), widened ? String.join(" ", wide) : null);
    }

    private SearchTerm term(String word) {
        List<SearchDictionary.Concept> of = dictionary.of(word);
        if (of.isEmpty()) {
            if (word.length() < 2) return new SearchTerm(word, false, List.of());
            boolean latin = word.chars().allMatch(ch -> ch < 128);
            return new SearchTerm(word, false, List.of(latin ? new SearchTerm.Meaning(whole(List.of(word)), List.of(), List.of(), List.of(), List.of(), whole(List.of(word)), null, null)
                    : new SearchTerm.Meaning(null, List.of(), List.of(), List.of(), List.of(), null, null, "%" + WORDS.matcher(word).replaceAll("") + "%")));
        }
        return new SearchTerm(word, true, of.stream().map(c -> meaning(c, categories())).toList());
    }

    private static SearchTerm.Meaning meaning(SearchDictionary.Concept c, Categories cats) {
        List<Long> main = c.categories().isEmpty() ? List.of() : cats.named(c.categories().subList(0, 1));
        List<Long> near = c.categories().size() < 2 ? List.of() : cats.named(c.categories().subList(1, c.categories().size()));
        List<Long> around = c.modifier() || c.categories().isEmpty() ? List.of() : cats.sameLarge(main, near);
        List<String> families = c.colors().stream().filter(f -> !f.startsWith("@")).toList(), names = c.colors().stream().filter(f -> f.startsWith("@")).map(f -> f.substring(1)).toList();
        List<String> latin = c.words().stream().filter(ProductSearchService::hasLatin).toList();
        return new SearchTerm.Meaning(inName(c), around, main, near, families, names.isEmpty() ? null : whole(names),
                c.colors().isEmpty() || latin.isEmpty() ? null : whole(latin), null);
    }

    /** 이름이 영어여도 한글이어도 찾는다. 한 글자 한글("울")은 떨어져 있을 때만: "서울"에서 찾지 않게 */
    private static String inName(SearchDictionary.Concept c) {
        List<String> or = new ArrayList<>();
        if (!c.names().isEmpty()) or.add(whole(c.names()));
        for (String w : c.words()) if (!hasLatin(w)) or.add(w.length() == 1 ? "(?<![가-힣])" + w + "(?![가-힣])" : WORDS.matcher(w).replaceAll(" ?"));
        return or.isEmpty() ? null : String.join("|", or);
    }

    /** 낱말 전체가 맞을 때만. 복수형은 같은 말로 본다 */
    private static String whole(List<String> words) {
        return "(?<![a-z-])(?:" + words.stream().map(w -> w.replaceAll("[^\\p{L}\\p{N} -]", "")).filter(w -> !w.isBlank()).collect(Collectors.joining("|")) + ")(?:s|es)?(?![a-z-])";
    }

    private static boolean hasLatin(String s) { return s.chars().anyMatch(ch -> ch >= 'a' && ch <= 'z'); }

    private String suggestion(Asked a) {
        boolean changed = false;
        List<String> out = new ArrayList<>();
        for (String w : a.words()) {
            String near = dictionary.gender(w) != null || !dictionary.of(w).isEmpty() ? null : dictionary.near(w);
            changed |= near != null;
            out.add(near == null ? w : near);
        }
        return changed ? String.join(" ", out) : null;
    }

    // ---- 분류 이름 (1분에 한 번 다시 읽음)

    private record Categories(LocalDateTime readAt, Map<Long, Set<String>> names, Map<Long, String> large) {
        List<Long> named(List<String> wanted) { return names.entrySet().stream().filter(e -> wanted.stream().anyMatch(e.getValue()::contains)).map(Map.Entry::getKey).sorted().toList(); }

        List<Long> sameLarge(List<Long> a, List<Long> b) {
            Set<String> l = new HashSet<>();
            a.forEach(id -> l.add(large.get(id)));
            b.forEach(id -> l.add(large.get(id)));
            return large.entrySet().stream().filter(e -> l.contains(e.getValue())).map(Map.Entry::getKey).sorted().toList();
        }
    }

    private Categories categories() {
        Categories c = categories;
        LocalDateTime now = LocalDateTime.now(clock);
        if (c != null && c.readAt().plusMinutes(1).isAfter(now) && !c.readAt().isAfter(now)) return c;
        List<SearchMapper.CategoryName> rows = mapper.findCategoryNames();
        Map<String, SearchMapper.CategoryName> byPath = rows.stream().collect(Collectors.toMap(SearchMapper.CategoryName::pathKey, x -> x));
        Map<Long, Set<String>> names = new java.util.HashMap<>();
        Map<Long, String> large = new java.util.HashMap<>();
        for (SearchMapper.CategoryName r : rows) {
            Set<String> s = new LinkedHashSet<>();
            for (String path = r.pathKey(); path != null; path = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : null) {
                SearchMapper.CategoryName p = byPath.get(path);
                if (p == null) continue;
                s.add(p.nameKo());
                // "미니"가 스커트에도 원피스에도 있어 영어 이름으로 가른다
                if (p.nameEn() != null && p.nameEn().endsWith("Skirt")) s.add(p.nameKo() + " 스커트");
                if (p.nameEn() != null && p.nameEn().endsWith("Dress")) s.add(p.nameKo() + " 원피스");
            }
            names.put(r.categoryId(), s);
            large.put(r.categoryId(), r.pathKey().split("/")[0]);
        }
        return categories = new Categories(now, names, large);
    }

    // ---- 길이, 한도, 커서

    private static String checked(String q) {
        if (q == null || q.length() > MAX_LENGTH) throw new BusinessException(ErrorCode.INVALID_REQUEST, "Please search with fewer words.");
        return q.strip();
    }

    /** 한글이 있으면 한 글자("울")부터, 영문과 숫자는 두 글자부터 */
    static boolean longEnough(String q) { return q.chars().anyMatch(ch -> ch >= 0xAC00 && ch <= 0xD7A3) || WORDS.matcher(q).replaceAll("").length() >= 2; }

    /** 이 서버 하나의 메모리에서 센다. 서버가 여럿이면 저마다 센다 */
    private void limit(String key, int max) {
        int minute = (int) (clock.instant().getEpochSecond() / 60);
        if (uses.size() > 10_000) uses.values().removeIf(v -> v[0] != minute);
        int[] now = uses.compute(key, (k, v) -> v == null || v[0] != minute ? new int[]{minute, 1} : new int[]{minute, v[1] + 1});
        if (now[1] > max) throw new BusinessException(ErrorCode.SEARCH_LIMIT_EXCEEDED, "Please wait a moment and try again.");
    }

    record Cursor(Sort sort, boolean relaxed, Found last) {
        String encode() {
            String v = switch (sort) { case RELEVANCE -> String.valueOf(last.score); case NEW -> last.firstDisplayedAt.toString(); case PRICE_ASC -> last.price.toPlainString(); };
            return Base64.getUrlEncoder().withoutPadding().encodeToString((sort + "|" + (relaxed ? 1 : 0) + "|" + v + "|" + last.styleId).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String s, Sort expected) {
            try {
                String[] p = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8).split("\\|", -1);
                if (p.length != 4 || Sort.valueOf(p[0]) != expected) throw new IllegalArgumentException();
                Found f = new Found();
                f.styleId = Long.parseLong(p[3]);
                switch (expected) { case RELEVANCE -> f.score = Integer.parseInt(p[2]); case NEW -> f.firstDisplayedAt = LocalDateTime.parse(p[2]); case PRICE_ASC -> f.price = new BigDecimal(p[2]); }
                return new Cursor(expected, p[1].equals("1"), f);
            } catch (RuntimeException e) {
                throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 커서가 올바르지 않습니다. 처음부터 다시 불러오세요.");
            }
        }
    }
}
