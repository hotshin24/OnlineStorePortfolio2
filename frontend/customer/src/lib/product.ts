// 서버·클라이언트가 함께 쓰는 상품 카드 타입 (서버 전용 조회는 catalog.ts)
import type { components } from "@/api/schema";

export type ProductCardData = components["schemas"]["ProductCard"];
export type ColorChip = components["schemas"]["ColorChip"];
export type CardSize = components["schemas"]["Size"];
export type Gender = "MALE" | "FEMALE";

/** 상품 상세 경로. 컬러 코드를 주면 상세가 그 컬러를 먼저 고른 채 연다 (`?color=`) */
export function productHref(styleNo: string, colorCd?: string | null): string {
  return colorCd ? `/products/${styleNo}?color=${encodeURIComponent(colorCd)}` : `/products/${styleNo}`;
}
