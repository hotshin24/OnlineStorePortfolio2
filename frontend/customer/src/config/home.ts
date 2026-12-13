// 메인 정적 콘텐츠 한 곳 (구현 IM-354 A). 1차에는 메인 편성 설계가 없어 코드 설정으로 두고, 2차 전시 편성(PRM_DISPLAY_PAGE)이 생기면 그 API로 바꾼다.
// 이미지는 데모 시드가 로컬 미디어 폴더(editorial/)에 복사한다 (tools/pdfgen/ddl/demo_sql.py HOME_EDITORIAL, IM-338 A).
import type { Gender } from "@/lib/product";

export const hero = {
  image: "editorial/index_bg_main.webp",
  title: "New Season",
  text: "Considered shapes in wool, cotton and leather, made to be worn season after season.",
  cta: { label: "Shop New In", href: "/category?sort=NEW" },
};

export type Banner = { image: string; title: string; text: string; cta: { label: string; href: string }; imageSide: "left" | "right" };
export type Rail = { gender: Gender; title: string; text: string };

// 시안 index.html 흐름: 히어로 → 여성 New In → 배너 → 남성 New In → 배너 → 카테고리 (IM-353 B)
export const sections: ({ kind: "rail" } & Rail | { kind: "banner" } & Banner)[] = [
  { kind: "rail", gender: "FEMALE", title: "Women's New In", text: "Fresh arrivals for her: soft tailoring, knitwear and everyday dresses." },
  {
    kind: "banner",
    image: "editorial/index_collaboration_japanese.webp",
    title: "Denim, Washed Slowly",
    text: "Our denim is rinsed and finished in small batches for a softer hand and a deeper colour.",
    cta: { label: "Shop Bottoms", href: "/category/BOTTOM" },
    imageSide: "left",
  },
  { kind: "rail", gender: "MALE", title: "Men's New In", text: "New for him: outerwear, shirting and trousers cut for the season." },
  {
    kind: "banner",
    image: "editorial/index_bag_loafer.webp",
    title: "The Leather Bag Edit",
    text: "Structured shapes in supple leather, built to carry the day.",
    cta: { label: "Shop Bags", href: "/category/BAG" },
    imageSide: "right",
  },
];
