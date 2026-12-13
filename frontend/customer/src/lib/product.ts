// 서버·클라이언트가 함께 쓰는 상품 카드 타입 (서버 전용 조회는 catalog.ts)
import type { components } from "@/api/schema";

export type ProductCardData = components["schemas"]["ProductCard"];
export type ColorChip = components["schemas"]["ColorChip"];
export type CardSize = components["schemas"]["Size"];
export type Gender = "MALE" | "FEMALE";

export function productHref(styleNo: string): string {
  return `/products/${styleNo}`;
}
