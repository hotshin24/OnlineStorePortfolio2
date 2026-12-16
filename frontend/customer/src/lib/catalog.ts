import "server-only";
import { cacheLife } from "next/cache";
import type { CategoryNode } from "./category";
import type { Gender, ProductCardData, ProductDetailData, ProductPage, ProductSort } from "./product";
import type { SalesChannel } from "./channel";

// 서버에서 백엔드를 바로 부른다(브라우저는 같은 출처 /api/**를 부르고 Next가 넘김, IM-343 A).
const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8089";

/** 메뉴용 관리 분류 트리 (구현 IM-350 A). 분류는 자주 바뀌지 않아 몇 분 캐시한다. 백엔드가 꺼져 있으면 빈 메뉴 */
export async function getCategories(channel: SalesChannel): Promise<CategoryNode[]> {
  "use cache";
  cacheLife("minutes");
  try {
    const res = await fetch(`${backendUrl}/api/categories`, { headers: { "X-Sales-Channel": channel } });
    if (!res.ok) return [];
    return (await res.json()) as CategoryNode[];
  } catch {
    return [];
  }
}

/**
 * 상품 목록 첫 쪽 (GET /api/products, IM-32 B). 메인 New In 줄은 성별 조건(그 성별만, IM-363 B) + 신상품순 (IM-353 B, IM-355 A).
 * 가격·품절이 바뀌므로 짧게(초 단위) 캐시한다. 백엔드가 꺼져 있으면 빈 목록
 */
export async function getProducts(
  channel: SalesChannel,
  q: { gender?: Gender; category?: string; sort?: "NEW" | "PRICE_ASC"; size?: number },
): Promise<ProductCardData[]> {
  "use cache";
  cacheLife("seconds");
  const params = new URLSearchParams({ sort: q.sort ?? "NEW", size: String(q.size ?? 8) });
  if (q.gender) params.set("gender", q.gender);
  if (q.category) params.set("category", q.category);
  try {
    const res = await fetch(`${backendUrl}/api/products?${params}`, { headers: { "X-Sales-Channel": channel } });
    if (!res.ok) return [];
    return ((await res.json()).items ?? []) as ProductCardData[];
  } catch {
    return [];
  }
}

/**
 * 상품 목록 첫 쪽과 전체 수 (고객 03, IM-395 A·IM-396 A). 다음 쪽은 브라우저가 같은 API를 커서로 부른다.
 * 백엔드가 꺼져 있으면 빈 쪽
 */
export async function getProductPage(
  channel: SalesChannel,
  q: { category?: string; gender?: Gender; sort: ProductSort; size: number },
): Promise<ProductPage> {
  "use cache";
  cacheLife("seconds");
  const params = new URLSearchParams({ sort: q.sort, size: String(q.size) });
  if (q.gender) params.set("gender", q.gender);
  if (q.category) params.set("category", q.category);
  try {
    const res = await fetch(`${backendUrl}/api/products?${params}`, { headers: { "X-Sales-Channel": channel } });
    if (!res.ok) return { items: [], totalCnt: 0 };
    return (await res.json()) as ProductPage;
  } catch {
    return { items: [], totalCnt: 0 };
  }
}

/** 상품 상세 (GET /api/products/{품번}, IM-32 B). 없거나 보이지 않는 상품이면 null (쪽은 404) */
export async function getProductDetail(channel: SalesChannel, styleNo: string): Promise<ProductDetailData | null> {
  "use cache";
  cacheLife("seconds");
  try {
    const res = await fetch(`${backendUrl}/api/products/${encodeURIComponent(styleNo)}`, { headers: { "X-Sales-Channel": channel } });
    if (!res.ok) return null;
    return (await res.json()) as ProductDetailData;
  } catch {
    return null;
  }
}

/** 배송비·반품 정책값 (GET /api/products/delivery-policy, 구현 IM-451 A). 주문 생성과 같은 설정값이라 배송·반품 안내 쪽(고객 10)도 이것을 쓴다. 백엔드가 꺼져 있으면 null */
export type DeliveryPolicy = {
  baseDeliveryFeeAmt: number;
  freeShippingThresholdAmt: number | null;
  returnDeliveryFeeAmt: number;
  withdrawalDays: number;
};

export async function getDeliveryPolicy(): Promise<DeliveryPolicy | null> {
  "use cache";
  cacheLife("minutes");
  try {
    // 정책값은 판매 채널과 관계없어 PC로 부른다
    const res = await fetch(`${backendUrl}/api/products/delivery-policy`, { headers: { "X-Sales-Channel": "PC" } });
    if (!res.ok) return null;
    return (await res.json()) as DeliveryPolicy;
  } catch {
    return null;
  }
}
