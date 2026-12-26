import "server-only";
import { cacheLife } from "next/cache";
import { connection } from "next/server";
import { DISPLAY_MENU_ENABLED, LIST_PATH_PARAM } from "@/config/display";
import { visibleTree, type CategoryNode } from "./category";
import type { Gender, ProductCardData, ProductDetailData, ProductPage, ProductSort } from "./product";
import type { SalesChannel } from "./channel";

// 서버에서 백엔드를 바로 부른다(브라우저는 같은 출처 /api/**를 부르고 Next가 넘김, IM-343 A).
const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8089";

/** 쪽의 주인 데이터를 읽지 못했을 때 (백엔드 오류·꺼짐). 오류 쪽이 받는다 (고객 12, IM-750 B). 메뉴·메인 줄은 던지지 않고 빈 채로 둔다 */
export class BackendError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "BackendError";
  }
}

/** 메뉴용 관리 분류 트리 (구현 IM-350 A). 분류는 자주 바뀌지 않아 몇 분 캐시한다. 백엔드가 꺼져 있으면 빈 메뉴 */
export async function getCategories(channel: SalesChannel): Promise<CategoryNode[]> {
  await connection(); // 빌드 중 빈 분류가 고정되지 않도록 요청 시점에 읽는다.
  // 실패는 캐시 밖에서 빈 목록으로 바꾼다: 캐시 안에서 바꾸면 빈 메뉴가 몇 분 캐시되어 백엔드가 살아나도 비어 있다 (고객 12)
  try {
    return await fetchCategories(channel);
  } catch {
    return [];
  }
}

/** 전시 메뉴를 켜도 언제나 관리 분류. 취향은 관리 분류로 셈한다 (3차) */
export async function getManagedCategories(channel: SalesChannel): Promise<CategoryNode[]> {
  await connection(); // 빌드 중 빈 분류가 고정되지 않도록 요청 시점에 읽는다.
  return fetchCategories(channel, "categories").catch(() => []);
}

async function fetchCategories(channel: SalesChannel, from: "menus" | "categories" = DISPLAY_MENU_ENABLED ? "menus" : "categories"): Promise<CategoryNode[]> {
  "use cache";
  cacheLife("minutes");
  const res = await fetch(`${backendUrl}/api/${from}`, { headers: { "X-Sales-Channel": channel } });
  if (!res.ok) throw new BackendError(`categories ${res.status}`);
  return (await res.json()) as CategoryNode[];
}

/**
 * 상품 목록 첫 쪽 (GET /api/products, IM-32 B). 메인 New In 줄은 성별 조건(그 성별만, IM-363 B) + 신상품순 (IM-353 B, IM-355 A).
 * 가격·품절이 바뀌므로 짧게(초 단위) 캐시한다. 백엔드가 꺼져 있으면 빈 목록
 */
export async function getProducts(
  channel: SalesChannel,
  q: { gender?: Gender; category?: string; sort?: "NEW" | "PRICE_ASC"; size?: number },
): Promise<ProductCardData[]> {
  await connection(); // 빌드 중 실패를 정적 빈 화면으로 굳히지 않는다.
  try {
    return await fetchProducts(channel, q);
  } catch {
    return [];
  }
}

async function fetchProducts(
  channel: SalesChannel,
  q: { gender?: Gender; category?: string; sort?: "NEW" | "PRICE_ASC"; size?: number },
): Promise<ProductCardData[]> {
  "use cache";
  cacheLife("seconds");
  const params = new URLSearchParams({ sort: q.sort ?? "NEW", size: String(q.size ?? 8) });
  if (q.gender) params.set("gender", q.gender);
  if (q.category) params.set("category", q.category); // 상세의 "You may also like": 메뉴를 켜도 관리 분류로 고른다
  const res = await fetch(`${backendUrl}/api/products?${params}`, { headers: { "X-Sales-Channel": channel } });
  if (!res.ok) throw new BackendError(`products ${res.status}`);
  return ((await res.json()).items ?? []) as ProductCardData[];
}

/**
 * 상품 목록 첫 쪽과 전체 수 (고객 03, IM-395 A·IM-396 A). 다음 쪽은 브라우저가 같은 API를 커서로 부른다.
 * 쪽의 주인 데이터라 백엔드 오류·연결 실패는 던져 오류 쪽(app/error.tsx)이 받는다 (고객 12, IM-750 B). 빈 목록은 정상 응답일 때만
 */
export async function getProductPage(
  channel: SalesChannel,
  q: { category?: string; gender?: Gender; sort: ProductSort | null; size: number },
): Promise<ProductPage> {
  "use cache";
  cacheLife("seconds");
  const params = new URLSearchParams({ ...(q.sort ? { sort: q.sort } : {}), size: String(q.size) });
  if (q.gender) params.set("gender", q.gender);
  if (q.category) params.set(LIST_PATH_PARAM, q.category);
  const res = await fetch(`${backendUrl}/api/products?${params}`, { headers: { "X-Sales-Channel": channel } });
  if (!res.ok) throw new BackendError(`product list ${res.status}`);
  return (await res.json()) as ProductPage;
}

/**
 * 상품 상세 (GET /api/products/{품번}, IM-32 B). 없거나 보이지 않는 상품(응답 404)이면 null (쪽은 404).
 * 그 밖의 오류·연결 실패는 던진다: 장애가 "없는 상품"으로 보이지 않게 (고객 12, IM-750 B)
 */
export async function getProductDetail(channel: SalesChannel, styleNo: string): Promise<ProductDetailData | null> {
  "use cache";
  cacheLife("seconds");
  const res = await fetch(`${backendUrl}/api/products/${encodeURIComponent(styleNo)}`, { headers: { "X-Sales-Channel": channel } });
  if (res.status === 404) return null;
  if (!res.ok) throw new BackendError(`product detail ${res.status}`);
  return (await res.json()) as ProductDetailData;
}

/**
 * 사이트맵에 넣을 분류와 상품 (AI-93 A). 기존 목록 API를 커서로 끝까지 읽는다: 목록에 보이는 상품만 담기므로 숨김·판매 중지·공개 전은 들어가지 않는다.
 * 채널마다 노출이 달라 PC와 모바일 웹 모두에서 보이는 것만 담는다: 어느 로봇이 와도 404가 나지 않게. 실패는 던진다
 */
export async function getSitemapEntries(): Promise<{ categories: string[]; styleNos: string[] }> {
  "use cache";
  cacheLife("minutes");
  const [pc, mobile] = await Promise.all((["PC", "MOBILE_WEB"] as const).map(async (ch) => {
    const flat = (nodes: CategoryNode[]): string[] => nodes.flatMap((n) => [n.pathKey!, ...flat(n.children ?? [])]);
    return { categories: flat(visibleTree(await fetchCategories(ch))), styleNos: await allStyleNos(ch) };
  }));
  const both = (k: "categories" | "styleNos") => { const m = new Set(mobile[k]); return [...new Set(pc[k])].filter((x) => m.has(x)); };
  return { categories: both("categories"), styleNos: both("styleNos") };
}

async function allStyleNos(channel: SalesChannel): Promise<string[]> {
  const out: string[] = [];
  let cursor: string | undefined;
  do {
    const params = new URLSearchParams({ sort: "NEW", size: "100", ...(cursor ? { cursor } : {}) });
    const res = await fetch(`${backendUrl}/api/products?${params}`, { headers: { "X-Sales-Channel": channel } });
    if (!res.ok) throw new BackendError(`sitemap ${res.status}`);
    const page = (await res.json()) as ProductPage;
    out.push(...(page.items ?? []).map((p) => p.styleNo!));
    cursor = page.nextCursor ?? undefined;
  } while (cursor && out.length < 50_000);   // 사이트맵 파일 하나의 상한
  return out;
}

/** 배송비·반품 정책값 (GET /api/products/delivery-policy, 구현 IM-451 A). 주문 생성과 같은 설정값이라 배송·반품 안내 쪽(고객 10)도 이것을 쓴다. 백엔드가 꺼져 있으면 null */
export type DeliveryPolicy = {
  baseDeliveryFeeAmt: number;
  freeShippingThresholdAmt: number | null;
  returnDeliveryFeeAmt: number;
  withdrawalDays: number;
};

export async function getDeliveryPolicy(): Promise<DeliveryPolicy | null> {
  await connection(); // 빌드 중 실패를 정적 빈 화면으로 굳히지 않는다.
  try {
    return await fetchDeliveryPolicy();
  } catch {
    return null;
  }
}

async function fetchDeliveryPolicy(): Promise<DeliveryPolicy> {
  "use cache";
  cacheLife("minutes");
  // 정책값은 판매 채널과 관계없어 PC로 부른다
  const res = await fetch(`${backendUrl}/api/products/delivery-policy`, { headers: { "X-Sales-Channel": "PC" } });
  if (!res.ok) throw new BackendError(`delivery policy ${res.status}`);
  return (await res.json()) as DeliveryPolicy;
}
