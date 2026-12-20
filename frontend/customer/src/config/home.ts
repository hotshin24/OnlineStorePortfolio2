// 메인 정적 콘텐츠 한 곳 (구현 IM-354 A). 1차에는 메인 편성 설계가 없어 코드 설정으로 두고, 2차 전시 편성(PRM_DISPLAY_PAGE)이 생기면 그 API로 바꾼다.
// 구성과 글 길이는 시안 index.html과 같게, 문구는 우리 몰 문구로 새로 쓴다 (IM-362 B). 이미지는 데모 시드가 editorial/에 복사 (IM-338 A).
import type { Gender } from "@/lib/product";

export const hero = {
  image: "editorial/index_bg_main.webp",
  // 대체 문구: 사진을 보고 쓴 글. 사진을 바꾸면 함께 고친다 (웹접근성 점검)
  alt: "Dark leather handbag with a green chameleon charm, set on a chair among tropical plants",
  title: "The Mono Bag",
  text:
    "Hand-finished in soft suede and smooth leather, the Mono Bag takes its shape from the shoe that inspired it. " +
    "Considered in every detail, and made to be carried every day.",
  cta: { label: "Shop the collection", href: "/category/BAG" },
};

export type Banner = { image: string; alt: string; title: string; text: string; cta: { label: string; href: string }; imageSide: "left" | "right" };
export type Rail = { gender: Gender; title: string; text: string };

// 시안 흐름: 히어로 → 남성 New In → 배너 → 여성 New In → 배너 → 카테고리 (IM-353 B)
export const sections: (({ kind: "rail" } & Rail) | ({ kind: "banner" } & Banner))[] = [
  {
    kind: "rail",
    gender: "MALE",
    title: "Men’s New In",
    text: "Clean tailoring, honest knitwear and everyday essentials for him, cut to be worn well beyond one season.",
  },
  {
    kind: "banner",
    image: "editorial/index_collaboration_japanese.webp",
    alt: "Distressed blue washed denim jeans laid flat",
    title: "Washed Denim",
    text:
      "Our denim is cut from heavyweight cotton and finished in small batches. Each pair is rinsed, washed and dried slowly, " +
      "so the indigo softens without losing its depth. Details are kept simple and sturdy: reinforced pockets, metal rivets " +
      "and a leather patch that ages along with you. The fit is relaxed through the leg and true to size. " +
      "Wear it often, because denim only gets better with time.",
    cta: { label: "Shop the collection", href: "/category/BOTTOM" },
    imageSide: "right",
  },
  {
    kind: "rail",
    gender: "FEMALE",
    title: "Women’s New In",
    text: "Soft tailoring, fluid dresses and knitwear for her, designed to move easily from weekday to weekend.",
  },
  {
    kind: "banner",
    image: "editorial/index_bag_loafer.webp",
    alt: "Brown suede tote bag with dark leather handles on a wooden stool",
    title: "The Leather Bag Story",
    text:
      "Every bag in the collection begins with a structured shape and a supple hide. Panels are cut by hand, edges are " +
      "painted in thin layers, and handles are stitched to carry weight comfortably. Sizes range from a compact crossbody " +
      "to an everyday tote, each with room for what you actually carry. The leather is left natural enough to develop " +
      "a soft patina over the years. Simple to look at, and made to be used.",
    cta: { label: "Shop the collection", href: "/category/BAG" },
    imageSide: "left",
  },
];

// Shop by Category 타일 이미지와 보일 위치(CSS object-position). 가로형 타일이라 메가 메뉴 전신 컷과 따로 둔다. 이미지가 없으면 메가 메뉴 첫 타일(site.ts navTiles)
export const categoryTiles: Record<string, { image?: string; alt?: string; position?: string } | undefined> = {
  OUTER: { image: "editorial/listCardSlotPage_womens_shoes_a01.webp", alt: "Woman in a cropped dark brown jacket over a grey dress", position: "center 15%" },
  TOP: { image: "editorial/listPage_mens_knitwear.webp", alt: "Man in a brown knit cardigan with window motifs" },
  BOTTOM: { image: "editorial/listPage_mens_trousers.webp", alt: "Man in wide tan corduroy trousers holding a brown leather tote" },
  DRESS: { image: "editorial/listPage_womens_dresses.webp", alt: "Woman in a sleeveless embellished print dress" },
  SHOES: { image: "editorial/listCardSlotPage_mens_jackets_a03.webp", alt: "Black leather Chelsea boots worn with navy trousers", position: "center bottom" },
  BAG: { image: "editorial/index_category_bags_01.webp", alt: "Woman in a striped knit carrying an orange canvas tote" },
  ACC: { image: "editorial/index_category_acc_01.webp", alt: "Man wearing a fluffy white shearling hat" },
};

// 성별 컬렉션 두 칸 (시안 index.html 7번째 블록 Men’s / Women’s Collection): Shop by Category 아래
export const collections = [
  { image: "editorial/index_menCollection.webp", alt: "Man in a chartreuse cable-knit cardigan among red flowers", title: "Men’s Collection", cta: "Shop the collection", href: "/category?gender=MALE" },
  { image: "editorial/index_womenCollection.webp", alt: "Woman in sunglasses and a black crochet dress with a raffia tote and gold chain", title: "Women’s Collection", cta: "Shop the collection", href: "/category?gender=FEMALE" },
];
