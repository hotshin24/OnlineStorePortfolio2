package com.shop.ai.answer;

import com.shop.ai.agent.CopyCheck;
import com.shop.ai.search.Materials;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 상품 문구 초안을 등록된 사실과 맞춰 본다 (상품등록-1, 상품등록-4). 근거는 상품 고시, 이름, 분류뿐이다: 앞서 적어 둔 문구는 승인되지 않은 글일 수 있어 근거로 치지 않는다.
 * 옳고 그름은 낱말만으로 정할 수 없으므로 초안을 지우지 않고 사람이 확인할 말을 알린다.
 */
final class DraftFacts {

    private final String facts;
    /** 초안을 쓸 재료가 없을 때 고객 대신 담당자에게 보일 말, 있으면 null */
    final String notReady;

    private DraftFacts(String facts, String notReady) {
        this.facts = facts;
        this.notReady = notReady;
    }

    static DraftFacts of(Collection<Outcome> outcomes) {
        StringBuilder facts = new StringBuilder();
        boolean read = false, material = false;
        Set<String> missing = new LinkedHashSet<>();
        for (Outcome o : outcomes) if (o.ok() && o.tool().equals("style_info")) for (Map<String, Object> r : o.rows()) {
            read = true;
            for (String k : List.of("notice", "styleNm", "category")) if (r.get(k) != null) facts.append(r.get(k)).append('\n');
            if (r.get("notice") instanceof Map<?, ?> n) material |= n.entrySet().stream().anyMatch(e -> e.getKey().toString().contains("소재") && e.getValue() != null && !e.getValue().toString().isBlank());
            if (r.get("missing") instanceof Collection<?> l) l.forEach(x -> missing.add(x.toString()));
        }
        String not = !read ? "상품의 등록 내용을 읽지 않아 초안을 보이지 않습니다. 상품 상세 화면에서 다시 부탁해 주세요."
                : !material ? "상품 고시의 소재가 비어 있어 초안을 만들지 않았습니다. 먼저 채울 항목: " + (missing.isEmpty() ? "소재" : String.join(", ", missing)) : null;
        return new DraftFacts(facts.toString(), not);
    }

    /** Materials가 보지 않는 소재. down은 "turn down"처럼 다른 뜻이 많아, 채움재로 쓴 꼴만 본다 */
    private static final Pattern FIBER = Pattern.compile("\\b(?:tencel|lyocell|ramie|merino|pima|supima|feathers?|(?:goose|duck)[- ]down)\\b|\\bdown[- ](?:fill(?:ed|ing)?|padd(?:ed|ing)|insulat\\w+|feathers?|blend|jacket|coat|parka|vest|puffer)\\b"
            + "|(?<=% )down\\b|(?<=\\b(?:filled|padded|stuffed|insulated|lined) with )(?:[a-z]+ ){0,3}?down\\b", Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> FIBER_KOREAN = Map.of("tencel", "텐셀", "lyocell", "리오셀", "ramie", "라미|모시", "merino", "메리노", "pima", "피마", "feather", "깃털|페더", "down", "다운|솜털|\\bdown\\b");
    /** 함께 입을 다른 옷을 말하는 부분: "Pair this coat with denim jeans"의 with 뒤 */
    private static final Pattern OTHER_ITEM = Pattern.compile("(\\b(?:pair|wear|style|layer|team|match|combine|complete|finish)\\w*\\b[^.!?;]*?)\\b(?:with|over|under)\\b[^.!?;]*", Pattern.CASE_INSENSITIVE);

    /** 나라를 말하는 다른 낱말 (나라 이름은 자바의 목록에서). 앞은 영어, 뒤는 고시에 적힐 수 있는 말 */
    private record Origin(String iso, String words, String known) {}
    private static final List<Origin> ORIGINS = List.of(
            new Origin("KR", "korean?|seoul", "한국"), new Origin("IT", "italian|milan(?:ese)?|tuscany?|florence|florentine|como", "이태리"), new Origin("FR", "french(?! (?:terry|seams?|cuffs?))|paris(?:ian)?", "프랑스"),
            new Origin("JP", "japanese|tokyo|kyoto|okayama", "일본"), new Origin("CN", "chinese|shanghai", "중국"), new Origin("US", "u\\.?s\\.?a\\.?|made in (?:the )?us|americana?|new york", "미국"),
            new Origin("GB", "u\\.?k\\.?|england|english|scotland|scottish|wales|welsh|britain|british|london", "영국"), new Origin("TR", "turkey|turkish|istanbul", "터키|튀르키예"), new Origin("VN", "viet ?nam(?:ese)?", "베트남"),
            new Origin("IN", "indian", "인도(?!네)"), new Origin("PT", "portuguese", "포르투갈"), new Origin("ES", "spanish", "스페인"), new Origin("DE", "german", "독일"), new Origin("PE", "peruvian", "페루"),
            new Origin("MN", "mongolian", "몽골"), new Origin("AU", "australian", "호주"), new Origin("EG", "egyptian", "이집트"), new Origin("ID", "indonesian", "인도네시아"), new Origin("TW", "taiwanese", "대만"),
            new Origin("TH", "thai", "태국"), new Origin("BE", "belgian", "벨기에"), new Origin("CH", "swiss", "스위스"), new Origin("IE", "irish", "아일랜드"), new Origin("PL", "polish(?= )(?=.{0,20}(?:craft|made|wool|linen))", "폴란드"),
            new Origin("RO", "romanian", "루마니아"), new Origin("MA", "moroccan", "모로코"), new Origin("KH", "cambodian", "캄보디아"), new Origin("BD", "bangladeshi", "방글라데시"), new Origin("SE", "swedish", "스웨덴"), new Origin("DK", "danish", "덴마크"));

    /** 등록된 사실에 없는 소재와 나라, 근거를 확인할 말(waterproof, the best). 초안의 글자 그대로 */
    List<String> toCheck(String field, String draft) {
        String own = field.equals("stylingTip") ? OTHER_ITEM.matcher(draft).replaceAll("$1") : draft;   // 스타일링 팁이 권하는 다른 옷의 소재는 이 상품의 소재가 아니다
        Set<String> out = new LinkedHashSet<>(Materials.unsupported(own, facts));
        String known = facts.toLowerCase(Locale.ROOT);
        for (Matcher m = FIBER.matcher(own); m.find(); ) {
            String w = m.group().toLowerCase(Locale.ROOT), key = FIBER_KOREAN.keySet().stream().filter(w::contains).findFirst().orElseThrow();
            if (!known.contains(w) && !has(known, FIBER_KOREAN.get(key))) out.add(w);
        }
        for (Map<String, Object> f : CopyCheck.scan(Map.of("draft", draft))) {
            String word = f.get("word").toString().toLowerCase(Locale.ROOT);
            if (!known.contains(word)) out.add(word);
        }
        for (Matcher m = CARE.matcher(draft); m.find(); ) if (!known.contains(m.group().toLowerCase(Locale.ROOT))) out.add(m.group().toLowerCase(Locale.ROOT));
        for (String iso : Locale.getISOCountries()) {
            if (iso.equals("JE")) continue;   // Jersey는 천 이름
            Locale l = Locale.of("", iso);
            String en = l.getDisplayCountry(Locale.ENGLISH);
            Origin o = ORIGINS.stream().filter(x -> x.iso().equals(iso)).findFirst().orElse(null);
            Matcher m = Pattern.compile("(?<![A-Za-z])(?:" + Pattern.quote(en) + (o == null ? "" : "|" + o.words()) + ")(?![A-Za-z])", o == null ? 0 : Pattern.CASE_INSENSITIVE).matcher(draft);
            if (!m.find()) continue;
            boolean registered = known.contains(en.toLowerCase(Locale.ROOT)) || known.contains(l.getDisplayCountry(Locale.KOREAN)) || o != null && has(known, o.known() + "|(?<![a-z])(?:" + o.words() + ")(?![a-z])");
            if (!registered) do out.add(m.group()); while (m.find());
        }
        for (Matcher m = MADE_IN.matcher(draft); m.find(); ) {   // 목록에 없는 도시와 지방: "Hand-stitched in Naples"
            String place = m.group(1);
            if (!known.contains(place.toLowerCase(Locale.ROOT)) && !(registeredOrigin(known, place)) && out.stream().noneMatch(x -> x.contains(place))) out.add(place);
        }
        for (Matcher m = SHARE.matcher(own); m.find(); ) if (!has(known, "(?<![0-9])" + m.group(1) + " ?% ?" + Pattern.quote(m.group(2).toLowerCase(Locale.ROOT)))
                && (known.contains(m.group(2).toLowerCase(Locale.ROOT)) || !has(known, "(?<![0-9])" + m.group(1) + " ?%"))) out.add(m.group());   // 고시가 우리말이면 비율만 맞댄다
        for (Matcher m = NUMBER.matcher(own); m.find(); ) if (!has(known, "(?<![0-9.])" + Pattern.quote(m.group(1)) + "(?![0-9])") && out.stream().noneMatch(x -> x.contains(m.group(1)))) out.add(m.group().strip());
        // 나머지 낱말: 옷의 모양과 입는 자리를 말하는 말이거나 등록된 사실에 있어야 한다. 지우지는 않고 사람이 볼 말로 알린다
        Set<String> facts = new LinkedHashSet<>(), said = new LinkedHashSet<>();
        for (Matcher m = WORD.matcher(known); m.find(); ) facts.add(ShopTalk.stem(m.group()));
        out.forEach(x -> { for (Matcher m = WORD.matcher(x.toLowerCase(Locale.ROOT)); m.find(); ) said.add(m.group()); });
        for (Matcher m = WORD.matcher(own); m.find(); ) {
            String w = m.group().toLowerCase(Locale.ROOT).replaceAll("['’]s$", "");
            if (!FIBERS.contains(ShopTalk.stem(w)) && !ShopTalk.neutral(w) && !GARMENT.contains(ShopTalk.stem(w)) && !facts.contains(ShopTalk.stem(w)) && !said.contains(w) && !place(m.group(), known)) out.add(m.group());
        }
        return new ArrayList<>(out);
    }

    /** 위의 나라 검사가 등록된 나라로 본 말 */
    private static boolean place(String word, String known) { return Character.isUpperCase(word.charAt(0)) && registeredOrigin(known, word); }

    private static final Pattern SHARE = Pattern.compile("([0-9]+(?:\\.[0-9]+)?) ?% ([A-Za-z]+)"), NUMBER = Pattern.compile("([0-9][0-9,]*(?:\\.[0-9]+)?)(?: ?(?:%|°[CF]|cm|mm|kg|g|oz|won))?"), WORD = Pattern.compile("[A-Za-z]{2,}(?:['’][a-z]+)?");
    /** 소재의 이름은 위에서 이미 고시와 맞댔다 (고시가 우리말이어도) */
    private static final Set<String> FIBERS = java.util.Arrays.stream("wool woolen woollen cotton silk linen cashmere polyester polyamide nylon acrylic viscose rayon cupro acetate elastane spandex mohair alpaca angora leather suede denim velvet satin fleece tweed corduroy canvas jersey tencel lyocell modal ramie merino hemp down feather feathers goose duck filled padding polyurethane".split(" ")).map(ShopTalk::stem).collect(java.util.stream.Collectors.toUnmodifiableSet());
    /** 옷의 모양, 부분, 짜임, 색, 입는 자리를 말하는 낱말. 맞는지는 사람이 사진과 견준다 */
    private static final Set<String> GARMENT = java.util.Arrays.stream(("coat jacket blazer parka trench vest cape knit knitwear sweater cardigan jumper pullover top tee shirt blouse hoodie sweatshirt dress skirt trousers pants jeans shorts leggings shoes boots sneakers loafers heels sandals flats bag tote clutch backpack hat cap beanie scarf gloves belt socks suit garment layer layering outerwear tailoring "
            + "fabric cloth yarn weave woven twill rib ribbed cable gauge brushed quilted padded lined lining unlined shell seam stitch stitching topstitch pleat pleated dart gather tuck hem cuff collar lapel notch placket button buttoned zip zipper snap clasp buckle strap handle pocket flap patch welt hood drawstring waistband elastic neckline neck crew turtleneck mock scoop boat sleeve raglan shoulder dropped back yoke vent slit panel fringe tie bow trim piping logo embroidery print stripe check plaid pattern graphic motif bodice bust chest waist hip thigh leg knee ankle wrist body toe sole heel upper insole gusset compartment interior exterior closure fastening "
            + "breasted single double row line column shape silhouette cut drape fall volume structure proportion length long longline midi maxi mini cropped short straight slim relaxed loose boxy oversized fitted tapered wide flared aline narrow clean minimal simple classic modern timeless soft smooth light lightweight heavy heavyweight thick thin fine textured matte sheen crisp fluid easy comfortable cozy warm warmth cool sharp neat polished refined understated elegant casual formal everyday tonal contrast solid neutral bold subtle deep pale muted rich "
            + "black white ivory cream beige camel brown grey gray charcoal navy blue green khaki olive red burgundy pink purple yellow orange silver gold color shade tone hue "
            + "office commute evening weekend dinner travel layer indoors outdoors morning night city street season autumn winter spring summer "
            + "designed crafted made constructed built shaped finished detailed framed defined balanced worn styled drapes sits falls skims opens closes keeps holds adds brings offers creates gives features moves "
            + "blend craftsmanship fully two three four one pair side front inner outer upper lower full half detachable removable adjustable reversible hidden concealed visible throughout underneath over under open closed turn down up drape button clean french combine complete team match layered pieces wardrobe staple look touch detail element edge feel hand handfeel").split(" ")).map(ShopTalk::stem).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** 세탁 방법은 고시에 있는 사실이다. 이미 올린 문구의 점검에서는 보지 않는다 */
    private static final Pattern CARE = Pattern.compile("\\b(?:dry[- ]?clean(?:ing)?(?: only)?|do not (?:wash|bleach|iron|tumble dry)|tumble dry|cold wash|iron(?:ing)? (?:low|inside out))\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MADE_IN = Pattern.compile("\\b(?i:made|crafted|stitched|handmade|woven|knit|knitted|spun|sewn|tailored|milled|sourced|dyed|finished|produced|designed|wool|cotton|silk|linen|leather|fabric|cloth)(?i: by hand)? (?:in|from)(?i: the)? ([A-Z][a-z]+)");

    /** "Made in Korea"의 Korea처럼 위에서 이미 등록된 나라로 본 말 */
    private static boolean registeredOrigin(String known, String place) {
        String p = place.toLowerCase(Locale.ROOT);
        for (Origin o : ORIGINS) if (Pattern.compile("(?:" + o.words() + ")(?![a-z])").matcher(p).lookingAt()) return has(known, o.known()) || known.contains(Locale.of("", o.iso()).getDisplayCountry(Locale.KOREAN));
        for (String iso : Locale.getISOCountries()) if (Locale.of("", iso).getDisplayCountry(Locale.ENGLISH).equals(place)) return known.contains(Locale.of("", iso).getDisplayCountry(Locale.KOREAN));
        return place.equals("South") || place.equals("Black") || place.equals("White") || place.equals("Navy");
    }

    private static boolean has(String text, String regex) { return Pattern.compile(regex).matcher(text).find(); }
}
