package com.shop.ai.search;

import com.shop.ai.search.SearchState.Kind;
import com.shop.product.domain.CategoryNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 고객의 글에서 서버가 직접 읽는 조건 (STB-159). 모델과 DB 없이 */
public class StatedTest {

    private static CategoryNode node(String path, String en, String ko, CategoryNode... children) {
        CategoryNode n = new CategoryNode();
        n.pathKey = path;
        n.name = en;
        n.nameKo = ko;
        n.styleCnt = 5;
        n.children.addAll(List.of(children));
        return n;
    }

    /** 시드의 이름 그대로 */
    public static final List<CategoryNode> TREE = List.of(
            node("OUTER", "Outer", "아우터", node("OUTER/COAT", "Coat", "코트", node("OUTER/COAT/TRENCH", "Trench Coat", "트렌치")), node("OUTER/JACKET", "Jacket", "재킷"), node("OUTER/JUMPER", "Jumper", "점퍼")),
            node("TOP", "Top", "상의", node("TOP/TSHIRT", "T-Shirt", "티셔츠"), node("TOP/SHIRT", "Shirt", "셔츠"), node("TOP/KNIT", "Knit", "니트")),
            node("BOTTOM", "Bottom", "하의", node("BOTTOM/PANTS", "Pants", "바지"), node("BOTTOM/DENIM", "Denim", "데님"), node("BOTTOM/SKIRT", "Skirt", "스커트")),
            node("ONEPIECE", "Dress", "원피스"), node("SHOES", "Shoes", "신발", node("SHOES/SNEAKERS", "Sneakers", "스니커즈")), node("ACC", "Accessories", "잡화", node("ACC/HAT", "Hat", "모자"), node("ACC/SCARF", "Scarf", "스카프")));

    private static Stated read(String said) { return new Said(said, () -> TREE).stated(); }

    private static String all(Stated s) {
        List<String> out = new ArrayList<>();
        for (Kind k : Kind.values()) s.values(k).forEach(v -> out.add(k + "=" + v));
        return String.join(" ", out);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("또렷이 말한 가격, 색, 종류, 사이즈, 소재를 읽는다")
    @CsvSource(delimiter = '|', value = {
            "black coat under 300,000 won|CATEGORY=OUTER/COAT PRICE_BELOW=300000 COLOR=BLACK",
            "30만 원 이하 블랙 코트|CATEGORY=OUTER/COAT MAX_PRICE=300000 COLOR=BLACK",
            "삼십만 원 이하로 검정 코트 보여 주세요|CATEGORY=OUTER/COAT MAX_PRICE=300000 COLOR=BLACK",
            "백이십만 원까지 볼게요|MAX_PRICE=1200000",
            "Hi! My sister is graduating, could you find a navy wool coat under ₩500,000 please?|CATEGORY=OUTER/COAT PRICE_BELOW=500000 COLOR=NAVY MATERIAL=WOOL",
            "이런 옷인데 100만 원 아래로|PRICE_BELOW=1000000",
            "예산은 50만 원이고 울 니트요|CATEGORY=TOP/KNIT MAX_PRICE=500000 MATERIAL=WOOL",
            "my budget is around 400k, white sneakers size 250|CATEGORY=SHOES/SNEAKERS MAX_PRICE=400000 COLOR=WHITE SIZE=S250",
            "no more than 200,000 won|MAX_PRICE=200000", "30만 원 넘지 않는 걸로|MAX_PRICE=300000", "30만 원 넘는 건 빼고 보여줘|MAX_PRICE=300000", "300,000 won or less|MAX_PRICE=300000",
            "20만 원대 니트|CATEGORY=TOP/KNIT MIN_PRICE=200000 PRICE_BELOW=300000", "20~30만 원 셔츠|CATEGORY=TOP/SHIRT MIN_PRICE=200000 MAX_PRICE=300000", "between 200,000 and 300,000 won|MIN_PRICE=200000 MAX_PRICE=300000", "at least 500,000 won|MIN_PRICE=500000", "50만 원 이상 코트|CATEGORY=OUTER/COAT MIN_PRICE=500000",
            "a black coat in M|CATEGORY=OUTER/COAT COLOR=BLACK SIZE=M", "저는 L 사이즈예요. 검은 재킷 보여 주세요|CATEGORY=OUTER/JACKET COLOR=BLACK SIZE=L", "허리 30인치 바지|CATEGORY=BOTTOM/PANTS SIZE=W30",
            "black or navy coat|CATEGORY=OUTER/COAT COLOR=BLACK COLOR=NAVY", "코트나 재킷|CATEGORY=OUTER/COAT CATEGORY=OUTER/JACKET", "I need a gift. A hat or a scarf, please.|CATEGORY=ACC/HAT CATEGORY=ACC/SCARF",
            "denim jacket|CATEGORY=OUTER/JACKET", "니트 원피스|CATEGORY=ONEPIECE", "흰 티셔츠|CATEGORY=TOP/TSHIRT COLOR=WHITE", "검정 말고 네이비 코트|CATEGORY=OUTER/COAT COLOR=NAVY",
            "캐시미어 니트 40만 원 이내|CATEGORY=TOP/KNIT MAX_PRICE=400000 MATERIAL=CASHMERE", "looking for a black coat|CATEGORY=OUTER/COAT COLOR=BLACK", "검정 코트 있어요?|CATEGORY=OUTER/COAT COLOR=BLACK",
            "50만 원 넘으면 안 돼요|MAX_PRICE=500000", "최대 40만원 스니커즈 270|CATEGORY=SHOES/SNEAKERS MAX_PRICE=400000 SIZE=S270", "jeans size 30 under 200,000|CATEGORY=BOTTOM/DENIM PRICE_BELOW=200000 SIZE=W30", "₩200,000–₩300,000 knit|CATEGORY=TOP/KNIT MIN_PRICE=200000 MAX_PRICE=300000", "신발은 됐고 모자요|CATEGORY=ACC/HAT", "가격은 상관없는데 울이면 좋겠어요|MATERIAL=WOOL",
            "남성용 검정 코트|CATEGORY=OUTER/COAT GENDER=MALE COLOR=BLACK", "여자 니트 보여줘|CATEGORY=TOP/KNIT GENDER=FEMALE", "men's black coat|CATEGORY=OUTER/COAT GENDER=MALE COLOR=BLACK", "coats for women|CATEGORY=OUTER/COAT GENDER=FEMALE", "a scarf for my dad|CATEGORY=ACC/SCARF GENDER=MALE", "여자친구 생일 선물로 니트|CATEGORY=TOP/KNIT GENDER=FEMALE", "여성용 말고 남성용 코트|CATEGORY=OUTER/COAT GENDER=MALE",
            "세일 상품만 보여 주세요|ON_SALE=Y", "할인하는 코트|CATEGORY=OUTER/COAT ON_SALE=Y", "black coats on sale|CATEGORY=OUTER/COAT COLOR=BLACK ON_SALE=Y", "남성 코트 세일 상품, 30만 원 이하|CATEGORY=OUTER/COAT GENDER=MALE ON_SALE=Y MAX_PRICE=300000",
            "삼만 오천 원 미만|PRICE_BELOW=35000", "오천 원 미만|PRICE_BELOW=5000", "3만 5천 원 이하|MAX_PRICE=35000", "1억 원 이하 코트|CATEGORY=OUTER/COAT MAX_PRICE=100000000", "between 1,000,000,000 and 2,000,000,000 won|MIN_PRICE=999999999", "10억 원 이상|MIN_PRICE=999999999", "I can stretch to 400,000 won|MAX_PRICE=400000",
            "색은 네이비요. 코트 찾아요|CATEGORY=OUTER/COAT COLOR=NAVY", "It has to be black. Show me a coat|CATEGORY=OUTER/COAT COLOR=BLACK", "Something in navy that hides stains. A dress please|CATEGORY=ONEPIECE COLOR=NAVY", "코트요. 울 100%로요|CATEGORY=OUTER/COAT MATERIAL=WOOL", "저는 M 입어요. 코트 보여 주세요|CATEGORY=OUTER/COAT SIZE=M", "genuine leather jacket|CATEGORY=OUTER/JACKET MATERIAL=LEATHER", "made of silk|MATERIAL=SILK",
            "린넨 셔츠 화이트 M|CATEGORY=TOP/SHIRT COLOR=WHITE SIZE=M MATERIAL=LINEN", "show me dresses|CATEGORY=ONEPIECE", "up my budget to 700,000|MAX_PRICE=700000",
            "50만 원 넘는 코트는 빼고 보여주세요|CATEGORY=OUTER/COAT MAX_PRICE=500000", "만원 미만|PRICE_BELOW=10000", "만 원도 안 되는 티셔츠|CATEGORY=TOP/TSHIRT PRICE_BELOW=10000",
            "티셔츠 만 원 미만|CATEGORY=TOP/TSHIRT PRICE_BELOW=10000", "신사용 코트|CATEGORY=OUTER/COAT GENDER=MALE", "숙녀용 코트|CATEGORY=OUTER/COAT GENDER=FEMALE", "menswear coat|CATEGORY=OUTER/COAT GENDER=MALE", "코트 ５０만 원 이하|CATEGORY=OUTER/COAT MAX_PRICE=500000", "최대 ₩450,000 L 사이즈|MAX_PRICE=450000 SIZE=L",
            "30만원이하검정코트보여주세요|CATEGORY=OUTER/COAT MAX_PRICE=300000 COLOR=BLACK", "블랙코트M사이즈|CATEGORY=OUTER/COAT COLOR=BLACK SIZE=M", "검정🖤코트 30만원💸이하|CATEGORY=OUTER/COAT MAX_PRICE=300000 COLOR=BLACK", "코트 < 300,000원|CATEGORY=OUTER/COAT PRICE_BELOW=300000", "코트 ~30만원|CATEGORY=OUTER/COAT MAX_PRICE=300000", "I don't want to spend more than 300,000 won|MAX_PRICE=300000", "30만 원보다 더 쓰고 싶지 않아요|MAX_PRICE=300000", "코트에서 재킷으로 바꿔 주세요|CATEGORY=OUTER/JACKET",
            "a menswear-inspired blazer for women|CATEGORY=OUTER/JACKET GENDER=FEMALE", "boyfriend fit jeans for women|CATEGORY=BOTTOM/DENIM GENDER=FEMALE", "남성복 느낌의 여성 재킷|CATEGORY=OUTER/JACKET GENDER=FEMALE", "남자 스타일로 여자가 입을 코트|CATEGORY=OUTER/COAT GENDER=FEMALE", "a men's coat|CATEGORY=OUTER/COAT GENDER=MALE",
            "검정색 울코트 찾아 줘|CATEGORY=OUTER/COAT COLOR=BLACK MATERIAL=WOOL", "울니트 보여 줘|CATEGORY=TOP/KNIT MATERIAL=WOOL", "캐시미어코트 찾아 줘|CATEGORY=OUTER/COAT MATERIAL=CASHMERE", "검은색울코트 찾아 줘|CATEGORY=OUTER/COAT COLOR=BLACK MATERIAL=WOOL", "면바지|CATEGORY=BOTTOM/PANTS MATERIAL=COTTON", "린넨셔츠 L|CATEGORY=TOP/SHIRT MATERIAL=LINEN SIZE=L", "가죽재킷 50만원이하|CATEGORY=OUTER/JACKET MATERIAL=LEATHER MAX_PRICE=500000", "울롱코트|CATEGORY=OUTER/COAT MATERIAL=WOOL",
            "budget은 30만원, 코트|CATEGORY=OUTER/COAT MAX_PRICE=300000", "30만원 budget 코트|CATEGORY=OUTER/COAT MAX_PRICE=300000", "맥스 30만원 코트|CATEGORY=OUTER/COAT MAX_PRICE=300000", "30만원 under 코트|CATEGORY=OUTER/COAT PRICE_BELOW=300000", "코트 under 30만원|CATEGORY=OUTER/COAT PRICE_BELOW=300000", "30만원이하검정울코트M|CATEGORY=OUTER/COAT MAX_PRICE=300000 COLOR=BLACK MATERIAL=WOOL SIZE=M", "여성울코트|CATEGORY=OUTER/COAT GENDER=FEMALE MATERIAL=WOOL",
            "울 아니면 안 입어요. 코트 보여 주세요|CATEGORY=OUTER/COAT MATERIAL=WOOL", "검정 말고는 안 입어요. 모자요|CATEGORY=ACC/HAT COLOR=BLACK", "검정 외에는 안 입어요. 코트요|CATEGORY=OUTER/COAT COLOR=BLACK", "캐시미어 빼고는 관심 없어요. 니트요|CATEGORY=TOP/KNIT MATERIAL=CASHMERE", "저는 검정밖에 안 입어요. 코트요|CATEGORY=OUTER/COAT COLOR=BLACK", "I won't wear anything but black. a coat|CATEGORY=OUTER/COAT COLOR=BLACK", "Why not a red hat?|CATEGORY=ACC/HAT COLOR=RED", "I don't mind paying up to 500,000 won for a black coat|CATEGORY=OUTER/COAT COLOR=BLACK MAX_PRICE=500000",
            "Not those hats. Show me coats up to 300,000 won|CATEGORY=OUTER/COAT MAX_PRICE=300000", "I need a hat, nothing fancy, 100,000 won tops|CATEGORY=ACC/HAT MAX_PRICE=100000", "tops under 100,000 won|CATEGORY=TOP PRICE_BELOW=100000", "black tops, 100,000 won or less|CATEGORY=TOP COLOR=BLACK MAX_PRICE=100000", "What coats do you have for less than half a million won?|CATEGORY=OUTER/COAT PRICE_BELOW=500000", "a coat up to a million won|CATEGORY=OUTER/COAT MAX_PRICE=1000000",
            "흰색 니트 L 남아 있어요?|CATEGORY=TOP/KNIT COLOR=WHITE SIZE=L", "니트 L 재고 있어요?|CATEGORY=TOP/KNIT SIZE=L",
            "black & white|COLOR=BLACK COLOR=WHITE", "코트 색은 네이비|CATEGORY=OUTER/COAT COLOR=NAVY", "BLACK COAT|CATEGORY=OUTER/COAT COLOR=BLACK", "블랙이요|COLOR=BLACK", "와인색 니트|CATEGORY=TOP/KNIT COLOR=RED", "burgundy scarf|CATEGORY=ACC/SCARF COLOR=RED", "a wine colored knit|CATEGORY=TOP/KNIT COLOR=RED", "in navy please|COLOR=NAVY", "Navy Wool Coat|CATEGORY=OUTER/COAT COLOR=NAVY MATERIAL=WOOL", "black slim fit wool coat|CATEGORY=OUTER/COAT COLOR=BLACK MATERIAL=WOOL", "흰 티|COLOR=WHITE", "black suit|COLOR=BLACK", "블랙 코트 있어요|CATEGORY=OUTER/COAT COLOR=BLACK", "오버핏 네이비 코트 M|CATEGORY=OUTER/COAT COLOR=NAVY SIZE=M",
            "not too formal, black coat|CATEGORY=OUTER/COAT COLOR=BLACK", "30만 원보다 싼 코트|CATEGORY=OUTER/COAT PRICE_BELOW=300000"})
    void clear(String said, String expected) {
        assertThat(all(read(said)).split(" ")).as(said).containsExactlyInAnyOrder(expected.split(" "));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("조건이 아닌 말을 조건으로 읽지 않는다")
    @CsvSource(delimiter = '|', value = {
            "30만 원짜리 말고요|''", "예산은 상관없어|''", "예산은 상관없으니 좋은 코트|CATEGORY=OUTER/COAT", "price doesn't matter, a nice coat|CATEGORY=OUTER/COAT",
            "사이즈 M인 친구 선물|''", "M 입는 친구 선물로 스카프|CATEGORY=ACC/SCARF", "a scarf for a friend who wears M|CATEGORY=ACC/SCARF",
            "친구가 M 입는데 네이비 코트 추천해줘|CATEGORY=OUTER/COAT COLOR=NAVY", "a coat for a size M friend|CATEGORY=OUTER/COAT", "a leather jacket that isn't black|CATEGORY=OUTER/JACKET MATERIAL=LEATHER", "이 코트 말고 다른 색으로|''",
            "남자친구 선물인데 제 옷도 볼게요|''", "남자친구 선물인데 제 옷|''", "여성용 말고|''", "a gift from my girlfriend|''", "boyfriend jeans|CATEGORY=BOTTOM/DENIM", "for my sister's wedding, a coat|CATEGORY=OUTER/COAT", "여성스러운 니트|CATEGORY=TOP/KNIT", "a coat for me, my husband is waiting|CATEGORY=OUTER/COAT", "men's and women's coats|CATEGORY=OUTER/COAT", "남녀공용 모자|CATEGORY=ACC/HAT",
            "세일 아니어도 돼요|''", "세일 상품 아니어도 괜찮아요. 코트요|CATEGORY=OUTER/COAT", "it doesn't have to be on sale|''", "not on sale is fine|''", "is it on sale?|''", "when do coats go on sale?|CATEGORY=OUTER/COAT", "세일은 언제 하나요|''", "세일 상품 말고 코트|CATEGORY=OUTER/COAT", "검정 아니어도 돼요. 코트면 됩니다|CATEGORY=OUTER/COAT", "it doesn't have to be black|''",
            "Show me a coat. I live in Orange County|CATEGORY=OUTER/COAT", "Mr. Brown needs a hat|CATEGORY=ACC/HAT", "my friend Olive wants a scarf|CATEGORY=ACC/SCARF", "a dress to wear to a Pink Floyd concert|CATEGORY=ONEPIECE", "something to wear while drinking red wine|''", "white wine tasting outfit|''",
            "I just moved to Red Hook. Show me a coat|CATEGORY=OUTER/COAT", "I work at Silk Road Coffee. I need a shirt|CATEGORY=TOP/SHIRT", "We watched Black Swan last night. A dress, please|CATEGORY=ONEPIECE", "저는 블랙야크 다녀요. 니트 보여주세요|CATEGORY=TOP/KNIT", "어제 화이트 칙스 봤어요. 스카프 추천해 주세요|CATEGORY=ACC/SCARF", "실크로드 여행 가요. 셔츠 보여주세요|CATEGORY=TOP/SHIRT", "점심에 면 먹었어요. 코트 보여주세요|CATEGORY=OUTER/COAT", "제 차는 모델 S예요. 재킷 보여주세요|CATEGORY=OUTER/JACKET",
            "I already have a black coat so I need a knit|CATEGORY=TOP/KNIT", "코트는 있으니까 니트 보여주세요|CATEGORY=TOP/KNIT", "I'm Violet, looking for a coat|CATEGORY=OUTER/COAT", "블랙핑크 콘서트에 입을 재킷|CATEGORY=OUTER/JACKET", "I ran a 10k run, need shoes|CATEGORY=SHOES",
            "엄마가 검정 코트를 사 주셨어요. 네이비 코트 보여주세요|CATEGORY=OUTER/COAT COLOR=NAVY", "Mr. Black wants a coat|CATEGORY=OUTER/COAT", "신사동에서 입을 코트|CATEGORY=OUTER/COAT", "검정만 아니면 돼요. 코트|CATEGORY=OUTER/COAT", "nothing in black, a coat|CATEGORY=OUTER/COAT",
            "I work at a women's store. a coat please|CATEGORY=OUTER/COAT", "제 상사가 여자예요. 재킷이요|CATEGORY=OUTER/JACKET", "the coat I bought last year was great. a knit|CATEGORY=TOP/KNIT", "작년에 산 코트는 좋았어요. 니트 보여주세요|CATEGORY=TOP/KNIT", "25만 원 제한 빼 주세요|''",
            "a women-owned shop, nice. a coat please|CATEGORY=OUTER/COAT", "여성이 세운 가게라면서요. 코트 보여주세요|CATEGORY=OUTER/COAT", "coat designed by a woman|CATEGORY=OUTER/COAT",
            "서울코트 보여 줘|CATEGORY=OUTER/COAT", "겨울코트 찾아 줘|CATEGORY=OUTER/COAT", "한겨울코트|CATEGORY=OUTER/COAT", "거울셔츠|CATEGORY=TOP/SHIRT", "화면셔츠|CATEGORY=TOP/SHIRT", "울산에서 입을 코트|CATEGORY=OUTER/COAT", "면접재킷|CATEGORY=OUTER/JACKET",
            "30만 원짜리 상품은 빼 주세요|''", "no 300,000 won items please|''", "세일 때 산 니트는 있어요. 코트요|CATEGORY=OUTER/COAT",
            "검정 말고 코트|CATEGORY=OUTER/COAT", "anything but black. a coat|CATEGORY=OUTER/COAT", "검정 빼고 다 좋아요. 코트요|CATEGORY=OUTER/COAT", "울은 안 입어요. 니트요|CATEGORY=TOP/KNIT",
            "세일 때 산 니트가 있어요. 코트 보여주세요|CATEGORY=OUTER/COAT", "bought a sweater in the sale last year and now want a coat|CATEGORY=OUTER/COAT", "got my knit on discount, now a coat please|CATEGORY=OUTER/COAT", "my knit was on sale, now I want a coat|CATEGORY=OUTER/COAT", "not those 300,000 won ones|''", "except the one that costs 300,000 won|''",
            "지난번에 산 모자랑 어울리는 코트요|CATEGORY=OUTER/COAT", "작년에 산 검정 코트에 맞는 바지|CATEGORY=BOTTOM/PANTS", "작년에 산 코트랑 입을 니트 보여 주세요|CATEGORY=TOP/KNIT",
            "my name is Violet, looking for a coat|CATEGORY=OUTER/COAT", "골드 회원인데 코트|CATEGORY=OUTER/COAT", "민트 초코 좋아하는데 니트 추천|CATEGORY=TOP/KNIT",
            "제 친구 보라가 입을 니트|CATEGORY=TOP/KNIT", "보라카이 갈 때 입을 원피스|CATEGORY=ONEPIECE", "레드벨벳 콘서트에 입고 갈 재킷|CATEGORY=OUTER/JACKET", "화이트와인 마실 때 입을 원피스|CATEGORY=ONEPIECE", "화이트 와인 좋아하는 엄마 스카프|CATEGORY=ACC/SCARF", "골드코스트에서 입을 셔츠|CATEGORY=TOP/SHIRT",
            "검정 코트는 이미 있어요. 니트 보여주세요|CATEGORY=TOP/KNIT", "코트는 집에 많아요. 재킷 추천해 주세요|CATEGORY=OUTER/JACKET", "네이비 재킷 가지고 있어요. 어울리는 바지 보여줘|CATEGORY=BOTTOM/PANTS", "S급 캐시미어 니트|CATEGORY=TOP/KNIT MATERIAL=CASHMERE", "저 M 등급 회원인데 코트 보여주세요|CATEGORY=OUTER/COAT", "grade S leather jacket|CATEGORY=OUTER/JACKET MATERIAL=LEATHER",
            "not the 300,000 won one|''", "300,000 won짜리 말고|''", "black doesn't suit me, a coat please|CATEGORY=OUTER/COAT", "검정은 안 어울려요 코트|CATEGORY=OUTER/COAT",
            "흰 셔츠랑 입을 네이비 니트|CATEGORY=TOP/KNIT COLOR=NAVY", "검은 바지에 어울리는 니트|CATEGORY=TOP/KNIT", "a coat that goes with my black pants|CATEGORY=OUTER/COAT", "a hat to go with a navy coat|CATEGORY=ACC/HAT",
            "I already have a black coat, show me something navy|COLOR=NAVY", "검정 코트는 있는데 네이비 코트 보여줘|CATEGORY=OUTER/COAT COLOR=NAVY", "I paid 900,000 won last year|''", "free shipping over 50,000 won?|''", "5만 원 쿠폰 쓸 수 있어요?|''",
            "for a wine party|''", "a dress for a black tie event|CATEGORY=ONEPIECE", "블랙프라이데이 할인하나요|''", "와인 파티에 입을 원피스|CATEGORY=ONEPIECE", "블루투스 되나요|''",
            "without wool|''", "울 말고 면으로|MATERIAL=COTTON", "울 알레르기가 있어요. 니트 추천해 줘|CATEGORY=TOP/KNIT", "I'm not sure about the size|''", "it's a large family gift|''", "a small logo is fine|''",
            "금색 단추 달린 코트|CATEGORY=OUTER/COAT", "black buttons on a navy coat|CATEGORY=OUTER/COAT COLOR=NAVY", "something for winter|''", "더 고급스러운 걸로|''", "비슷한 느낌으로|''", "Show me nicer ones|''", "이만하면 됐어요|''", "faux leather jacket|CATEGORY=OUTER/JACKET", "비건 레더 재킷|CATEGORY=OUTER/JACKET"})
    void notConditions(String said, String expected) {
        assertThat(all(read(said))).as(said).satisfies(x -> assertThat(x.isEmpty() ? new String[0] : x.split(" ")).containsExactlyInAnyOrder(expected.isEmpty() ? new String[0] : expected.split(" ")));
    }

    @Test
    @DisplayName("상한인지 모르는 금액, 떨어진 두 종류는 넣지 않고 묻는다. 서로 다른 예산도 묻는다")
    void unclear() {
        assertThat(read("30만 원짜리 코트").unclear(Kind.MAX_PRICE)).containsExactly("300000");
        assertThat(read("black coat, 300,000 won").unclear(Kind.MAX_PRICE)).containsExactly("300000");
        for (String said : List.of("30만 원짜리 말고요", "not the 300,000 won one", "300,000 won짜리 말고", "30만 원 말고 다른 거")) assertThat(read(said).unclear(Kind.MAX_PRICE)).as(said).isEmpty();
        assertThat(read("my budget was 300k but I can do 400k now").unclear(Kind.MAX_PRICE)).containsExactlyInAnyOrder("300000", "400000");
        assertThat(read("under 300,000 won. Actually up to 200,000").unclear(Kind.MAX_PRICE)).containsExactlyInAnyOrder("300000", "200000");
    }

    @Test
    @DisplayName("빼 달라는 상품: 품번, 화면의 차례, 하나뿐인 '이거'")
    void excluded() {
        SearchState s = SearchState.EMPTY.show(List.of("MW26FWCT101", "MW26FWCT102"));
        assertThat(read("a black cotton coat under 250,000 won, not MW26FWCT105").excluded(s)).containsExactly("MW26FWCT105");
        assertThat(read("MW26FWCT105 말고 MW26FWCT104 보여줘").excluded(s)).containsExactly("MW26FWCT105");
        assertThat(read("두 번째 거 빼고 보여줘").excluded(s)).containsExactly("MW26FWCT102");
        assertThat(read("anything but the first one").excluded(s)).containsExactly("MW26FWCT101");
        assertThat(read("이거 말고 다른 거").excluded(s)).as("둘이 보여 어느 것인지 모른다").isEmpty();
        assertThat(read("이거 말고 다른 거").excluded(SearchState.EMPTY.show(List.of("MW26FWCT101")))).containsExactly("MW26FWCT101");
        assertThat(read("show me the first one").excluded(s)).isEmpty();
    }

    @Test
    void relativePriceWithoutReferenceIsNotApplied() {
        for (String said : List.of("더 싼 것", "더 저렴한 코트", "show me something cheaper")) {
            assertThat(read(said).notes(SearchState.EMPTY, Map.of()))
                    .as(said).contains("Lower price (comparison price unknown)");
        }
        assertThat(read("30만 원보다 더 싼 코트").values(Kind.PRICE_BELOW)).containsExactly("300000");
        assertThat(read("30만 원보다 더 싼 코트").notes(SearchState.EMPTY, Map.of()))
                .doesNotContain("Lower price (comparison price unknown)");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("거르지 못하는 말은 적용하지 않았다고 적는다")
    @CsvSource(delimiter = '|', value = {"오버핏 검정 코트|Fit", "a striped shirt|Pattern", "체크무늬 셔츠|Pattern", "a waterproof coat|Function", "not black, please|Not Black", "울 말고요|Not Wool", "울 알레르기가 있어요|Not Wool", "faux leather jacket|Material detail", "sneakers in US 9|Size", "등산용 재킷|Occasion", "a coat for the office|Occasion", "looking for a really nice coat|''", "키 170cm인데 M 코트|''", "총장 100cm 코트|Length", "이탈리아에서 만든 코트|Country of origin", "주머니 있는 코트|Details", "a coat with pockets|Details", "도톰한 니트|Season or weight", "신축성 좋은 바지|Stretch", "black coat|''", "검정 말고 네이비로|''", "여성용 말고요|Not Women", "세일 아니어도 돼요|''", "검정 아니어도 돼요|''", "남자친구 선물인데 제 옷|''", "unisex hat|Unisex", "M 입는 친구 선물|''", "예산은 상관없어|''"})
    void notes(String said, String expected) {
        Stated s = read(said);
        SearchState now = SearchState.EMPTY;
        for (Kind k : Kind.values()) if (!s.values(k).isEmpty()) now = now.set(k, s.values(k), true);
        assertThat(s.notes(now, Map.of())).as(said).containsExactlyElementsOf(expected.isEmpty() ? List.of() : Arrays.asList(expected.split(",")));
    }

    @Test
    @DisplayName("모델이 고른 비슷한 색과 하위 분류는 고객의 말과 어긋나지 않는다")
    void fits() {
        assertThat(read("a dark blue coat").fits(Kind.COLOR, "NAVY")).isTrue();
        assertThat(read("a blue coat").fits(Kind.COLOR, "NAVY")).isFalse();
        assertThat(read("검정 코트").fits(Kind.CATEGORY, "OUTER/COAT/TRENCH")).isTrue();
        assertThat(read("검정 코트").fits(Kind.CATEGORY, "ACC/HAT")).isFalse();
        assertThat(read("not a black coat").denied(Kind.COLOR, "BLACK")).isTrue();
    }
}
