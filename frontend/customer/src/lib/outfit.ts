import { addToBag, BAG_MAX_LINES, BAG_MAX_QTY, readBag, removeFromBag, setBagQty } from "@/components/layout/bag";
import { memberCall } from "./order";
import type { ProductCardData } from "./product";

// 스타일리스트의 코디 (AI-241~245). 가격, 재고, 합계는 서버가 준 값만 보이고 화면에서 더하지 않는다. AI를 부르지 않는 조회다.
export type Piece = {
  part: string; styleNo: string; colorCd: string | null;
  /** 지금 살 수 없으면 null */ priceAmt: number | null; inStock: boolean;
  skuId: number | null; sizeCd: string | null; included: boolean; perOrderLimitQty: number | null; product: ProductCardData | null;
};
export type Outfit = { pieces: Piece[]; /** 하나라도 살 수 없으면 null */ totalAmt: number | null; budgetAmt: number | null; budgetBelow: boolean; overBudgetAmt: number | null };
export type Swap = { product: ProductCardData; colorCd: string | null; priceAmt: number; totalAmt: number | null };
export type Swaps = { items: Swap[]; /** 예산 안에 바꿀 것이 없을 때, 바꾸면 가장 싼 합계 */ cheapestTotalAmt: number | null };
export type Pick = { part: string; styleNo: string; colorCd: string | null; skuId: number | null; include: boolean };

const NAMES: Record<string, string> = { OUTER: "Outerwear", TOP: "Top", BOTTOM: "Bottoms", DRESS: "Dress", SHOES: "Shoes", HAT: "Hat", SCARF: "Scarf", BAG: "Bag" };
export const partName = (part: string) => NAMES[part] ?? "Item";

type Row = Record<string, unknown>;
const row = (v: unknown): v is Row => typeof v === "object" && v !== null && !Array.isArray(v);
const text = (v: unknown) => (typeof v === "string" && v ? v : null);
const num = (v: unknown) => (typeof v === "number" && Number.isFinite(v) && v >= 0 ? v : null);
const card = (v: unknown) => (row(v) && text(v.styleNo) ? (v as ProductCardData) : null);

/** 한 줄이라도 읽지 못하면 코디 전체를 보이지 않는다: 일부만 보이면 합계가 거짓이 된다 */
export function readOutfit(raw: unknown): Outfit | null {
  if (!row(raw) || !Array.isArray(raw.items) || raw.items.length < 2) return null;
  const pieces: Piece[] = [];
  for (const i of raw.items as unknown[]) {
    if (!row(i) || !text(i.part) || !text(i.styleNo)) return null;
    pieces.push({ part: text(i.part)!, styleNo: text(i.styleNo)!, colorCd: text(i.colorCd), priceAmt: num(i.priceAmt), inStock: i.inStock === true, skuId: num(i.skuId), sizeCd: text(i.sizeCd),
      included: i.included !== false, perOrderLimitQty: num(i.perOrderLimitQty), product: card(i.product) });
  }
  return { pieces, totalAmt: num(raw.totalAmt), budgetAmt: num(raw.budgetAmt), budgetBelow: raw.budgetBelow === true, overBudgetAmt: num(raw.overBudgetAmt) };
}

/** 고객이 말했지만 코디에 적용하지 못한 것의 이름 (STB-161). 코디가 없는 답에도 온다 */
export function readNotApplied(raw: unknown): string[] {
  return row(raw) && Array.isArray(raw.notApplied) ? raw.notApplied.filter((x): x is string => !!text(x)) : [];
}

export async function changeOutfit(at: { conversationNo: string; runNo: string }, items: Pick[], swap?: { part: string; skip: string[] }): Promise<{ outfit: Outfit; swaps: Swaps | null }> {
  const r = await memberCall<Row>("/api/members/ai/outfit", { method: "POST", body: JSON.stringify({ ...at, items, swapPart: swap?.part, skip: swap?.skip }) });
  const outfit = readOutfit(r?.outfit), s = r?.swaps;
  if (!outfit) throw { status: 502 };
  const items2 = row(s) && Array.isArray(s.products) ? (s.products as unknown[]).flatMap((x) => (row(x) && card(x.product) && num(x.priceAmt) !== null ? [{ product: card(x.product)!, colorCd: text(x.colorCd), priceAmt: num(x.priceAmt)!, totalAmt: num(x.totalAmt) }] : [])) : [];
  return { outfit, swaps: row(s) ? { items: items2, cheapestTotalAmt: num(s.cheapestTotalAmt) } : null };
}

/** 담은 결과를 상품마다 알린다. ready: 담을 수 있었지만 다른 상품 때문에 담지 않음 */
export type BagResult = { styleNo: string; name: string; state: "added" | "ready" | "soldOut" | "limit" | "full" };

/**
 * 방금 서버가 다시 확인한 코디를 담는다. 하나라도 안 되면 아무것도 담지 않는다 (AI-245). 서버의 장바구니가 아니라 이 브라우저의 장바구니라 여기서 나눠질 일은 없다.
 */
export function addOutfit(o: Outfit): BagResult[] {
  const lines = readBag(), want = o.pieces.filter((p) => p.included);
  const free = BAG_MAX_LINES - lines.length - want.filter((p) => !lines.some((l) => l.skuId === p.skuId)).length;
  const out = want.map((p): BagResult => {
    const now = lines.find((l) => l.skuId === p.skuId)?.qty ?? 0;
    return { styleNo: p.styleNo, name: p.product?.styleNm ?? partName(p.part),
      state: !p.inStock || p.skuId === null ? "soldOut" : now + 1 > Math.min(BAG_MAX_QTY, p.perOrderLimitQty || BAG_MAX_QTY) ? "limit" : free < 0 && !now ? "full" : "ready" };
  });
  if (!out.length || out.some((r) => r.state !== "ready")) return out;
  want.forEach((p) => addToBag(p.skuId!));
  return out.map((r) => ({ ...r, state: "added" }));
}

/** 담은 하나씩만 뺀다. 그사이 고객이 바꾼 수량은 지킨다 */
export function undoOutfit(skuIds: number[]): void {
  for (const id of skuIds) {
    const left = (readBag().find((l) => l.skuId === id)?.qty ?? 0) - 1;
    if (left > 0) setBagQty(id, left);
    else removeFromBag(id);
  }
}
