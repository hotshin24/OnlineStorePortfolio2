// 서버·클라이언트가 함께 쓰는 상품 카드 타입 (서버 전용 조회는 catalog.ts)
import type { components } from "@/api/schema";

export type ProductCardData = components["schemas"]["ProductCard"];
export type ColorChip = components["schemas"]["ColorChip"];
export type CardSize = components["schemas"]["Size"];
export type ProductDetailData = components["schemas"]["ProductDetail"];
export type DetailColor = components["schemas"]["Color"];
export type DetailSku = components["schemas"]["Sku"];
export type DetailMedia = components["schemas"]["Media"];
export type Gender = "MALE" | "FEMALE";
export type ProductSort = "NEW" | "PRICE_ASC";
/** 목록 한 쪽: 상품, 다음 쪽 커서, 전체 수(첫 쪽만, IM-396 A) */
export type ProductPage = components["schemas"]["Page"];

/** 목록 정렬 (1차는 DB 정렬 둘, PC-351 A). 판매량순·이름순은 2차 */
export const SORT_OPTIONS: { value: ProductSort; label: string }[] = [
  { value: "NEW", label: "New In" },
  { value: "PRICE_ASC", label: "Price: Low to High" },
];

/** 한 번에 읽는 상품 수 (IM-35 B, 화면 PDF ③) */
export const LIST_PAGE_SIZE = 40;

/** 상품 상세 경로. 컬러 코드를 주면 상세가 그 컬러를 먼저 고른 채 연다 (`?color=`) */
export function productHref(styleNo: string, colorCd?: string | null): string {
  return colorCd ? `/products/${styleNo}?color=${encodeURIComponent(colorCd)}` : `/products/${styleNo}`;
}

/** 세트 구성품 (상품 PC-109 A·PC-157 A): 고른 세트 SKU의 구성품, 낱개 링크·품절. 화면은 구매 칸 아래 "Set includes" */
export type SetComponentData = components["schemas"]["SetComponent"];
/** 이 상품이 든 세트 (세트 구매 링크 Y이고 보이는 것) */
export type PartOfSetData = components["schemas"]["StoryStyle"];
