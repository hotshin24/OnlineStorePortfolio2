import { MEASURE_PARTS } from "./detailLabels";
import { channelFromUserAgent } from "./channel";
import { formatPrice } from "./format";
import { memberCall } from "./order";
import type { DetailColor, ProductCardData, ProductDetailData } from "./product";
import { measurementOf } from "@/lib/measurement";

// 상품 찾기 (#1, AI-103~AI-112)의 조건 줄, 더 보기, 정렬, 비교. 모델을 부르지 않고 서버가 준 값만 보인다.
// 조건을 빼거나 바꾸는 것은 고객이 누를 때만 보낸다. 화면이 스스로 조건을 풀지 않는다.

/** 조건의 출처 (사진조건-1 A). 서버가 준 것만 보이고, 없거나 모르는 값이면 짐작해 적지 않는다 */
export const SOURCES = { MESSAGE: "from your message", CHOICE: "your choice", PHOTO: "from your photo", SUGGESTED: "suggested" } as const;
export type Source = keyof typeof SOURCES;
export type Condition = { kind: string; value: string; must: boolean; label: string; source?: Source };
const KIND_NAMES: Record<string, string> = { CATEGORY: "Type", GENDER: "For", MIN_PRICE: "Price", MAX_PRICE: "Price", PRICE_BELOW: "Price", COLOR: "Color", SIZE: "Size", MATERIAL: "Material" };
/** "Type: Coat (from your photo)" */
export const sourced = (c: Condition) => `${KIND_NAMES[c.kind] ? `${KIND_NAMES[c.kind]}: ` : ""}${c.label}${c.source ? ` (${SOURCES[c.source]})` : ""}`;
export type SearchSort = "MATCH" | "NEW" | "PRICE_ASC";
export type SearchView = {
  conditions: Condition[]; relaxed: Condition[]; /** 고객이 이번 말에서 빼 달라고 해서 서버가 뺀 조건 (조건철회-1 A) */ removed: Condition[]; /** 고객이 말했지만 거르지 못한 것의 이름 (STB-159) */ notApplied: string[]; sort: SearchSort;
  /** 새로 찾지 않은 답이면 null */
  totalCount: number | null; /** 가격 조건만 뺐을 때의 개수. 서버가 줄 때만 있고 화면에서 세지 않는다 */ withoutPriceCount: number | null; remainingCount: number | null; exact: boolean; stateToken: string;
};
export type ChoiceOption = { optionNo: number; op: string; kind: string; value: string | null; label: string; count: number | null };
export type ChoiceSet = { question: string; options: ChoiceOption[] };
/** 카드 자료에 이 답에서만 붙는 것: 고른 까닭, 먼저 열 색, 찾는 소재가 안감에만 있는지 */
export type FoundProduct = ProductCardData & { why?: string; colorCd?: string | null; liningOnly?: boolean };
export type Found = { products: FoundProduct[]; search: SearchView; choices: ChoiceSet | null };
export type SearchAction = { action: "MORE" } | { action: "SORT"; sort: SearchSort } | { action: "SET"; kind: string; value: string } | { action: "REMOVE"; kind: string; value: string | null }
  | { choice: { runNo: string; optionNo: number } };

export const SEARCH_SORTS: { value: SearchSort; label: string }[] = [
  { value: "MATCH", label: "Best match" },
  { value: "NEW", label: "New In" },
  { value: "PRICE_ASC", label: "Price: Low to High" },
];
/** 예산 상한 두 가지("까지"와 "미만"). 하나만 있을 수 있고, 숫자로 고치면 늘 "까지"가 된다 */
export const isBudget = (kind: string) => kind === "MAX_PRICE" || kind === "PRICE_BELOW";
export const MAX_COMPARE = 4;

/** 사진에서 읽은 종류나 색 가운데 찾은 조건에 없는 것. 고객이 글로 다르게 말한 것은 글이 먼저라 뺀다 (사진조건-1 A) */
export function notFiltered(seen: { type: string | null; color: string | null }, conditions: Condition[]): string[] {
  const has = (kind: string, code: string) => conditions.some((c) => c.kind === kind && (c.source === "MESSAGE" || c.source === "CHOICE" || c.value.split(/[/,]/).includes(code)));
  return [seen.type && !has("CATEGORY", seen.type) ? seen.type : null, seen.color && !has("COLOR", seen.color) ? seen.color : null].filter((x): x is string => !!x);
}

export type Check = { label: string; met: boolean };
/**
 * 상품 하나가 조건을 채우는지. 가격은 카드에 보이는 DB의 판매가와 여기서 견주고, 나머지는 서버가 DB에서 그 조건으로 거른 결과다. AI의 말은 쓰지 않는다.
 * relaxed: 맞는 상품이 없어 서버가 뺀 희망 조건. 채웠다고 보이지 않는다. sameColor: 서버가 고른 색을 보고 있는지 (색 조건은 그 색에만 맞다)
 */
export function checksOf(s: SearchView, price: number | undefined, sameColor: boolean): Check[] {
  const met = (c: Condition) => {
    if (c.kind === "COLOR") return sameColor;
    if (c.kind !== "MAX_PRICE" && c.kind !== "PRICE_BELOW" && c.kind !== "MIN_PRICE") return true;
    const v = Number(c.value);
    if (price == null || !Number.isFinite(v)) return false;
    return c.kind === "MAX_PRICE" ? price <= v : c.kind === "PRICE_BELOW" ? price < v : price >= v;
  };
  return [...s.conditions.map((c) => ({ label: c.label, met: met(c) })), ...s.relaxed.map((c) => ({ label: c.label, met: false }))];
}

type Row = Record<string, unknown>;
const rows = (v: unknown): Row[] => (Array.isArray(v) ? v.filter((x): x is Row => typeof x === "object" && x !== null) : []);
const text = (v: unknown) => (typeof v === "string" && v ? v : undefined);
const count = (v: unknown) => (typeof v === "number" && Number.isInteger(v) && v >= 0 ? v : null);
const conditions = (v: unknown): Condition[] => rows(v).flatMap((c) => (text(c.kind) && text(c.value) && text(c.label) ? [{ kind: text(c.kind)!, value: text(c.value)!, label: text(c.label)!, must: c.must !== false, source: typeof c.source === "string" && Object.hasOwn(SOURCES, c.source) ? (c.source as Source) : undefined }] : []));

/** 답의 선택 단추. 상품 찾기와 스타일리스트가 같은 모양을 쓴다 */
export function readChoices(raw: unknown): ChoiceSet | null {
  const c = (typeof raw === "object" && raw !== null ? (raw as Row).choices : null) as Row | null | undefined;
  const options = rows(c?.options).flatMap((o) =>
    count(o.optionNo) && text(o.label) && text(o.kind) ? [{ optionNo: count(o.optionNo)!, op: text(o.op) ?? "SET", kind: text(o.kind)!, value: text(o.value) ?? null, label: text(o.label)!, count: count(o.count) }] : [],
  );
  return options.length ? { question: text(c?.question) ?? "Would you like to change one of these?", options } : null;
}

/** 답이나 조회 응답에서 찾기 부분만 읽는다. 이어 갈 토큰이 없으면 null이고, 그때 화면은 보통 답으로 보인다 */
export function readFound(raw: unknown): Found | null {
  if (typeof raw !== "object" || raw === null) return null;
  const a = raw as Row, s = a.search as Row | null | undefined;
  if (typeof s !== "object" || s === null || !text(s.stateToken)) return null;
  return {
    products: rows(a.products).filter((p) => text(p.styleNo)) as FoundProduct[],
    search: {
      conditions: conditions(s.conditions), relaxed: conditions(s.relaxed), removed: conditions(s.removed), notApplied: Array.isArray(s.notApplied) ? s.notApplied.filter((x): x is string => !!text(x)) : [], sort: SEARCH_SORTS.find((x) => x.value === s.sort)?.value ?? "MATCH",
      totalCount: count(s.totalCount), withoutPriceCount: count(s.withoutPriceCount), remainingCount: count(s.remainingCount), exact: s.exact !== false, stateToken: text(s.stateToken)!,
    },
    choices: readChoices(raw),
  };
}

export async function searchProducts(stateToken: string, act: SearchAction, agentCd?: string): Promise<Found> {
  const found = readFound(await memberCall("/api/members/ai/product-search", { method: "POST", body: JSON.stringify({ stateToken, ...act, agentCd }) }));
  if (!found) throw { status: 502 };
  return found;
}

/** 아래에 이어 붙인다. 서버도 본 상품을 빼지만, 같은 품번은 화면에서도 한 번만 */
export function appendNew(shown: FoundProduct[], more: FoundProduct[]): FoundProduct[] {
  const seen = new Set(shown.map((p) => p.styleNo));
  return [...shown, ...more.filter((p) => !seen.has(p.styleNo) && seen.add(p.styleNo))];
}

/** 이 단추가 지금 조건의 무엇을 바꾸는지. 고객이 필수 조건을 바꾼다는 것을 알고 누르게 한다 */
export function replacedBy(o: ChoiceOption, now: Condition[]): string | null {
  const same = now.filter((c) => (c.kind === o.kind || (isBudget(c.kind) && isBudget(o.kind))) && (o.op !== "REMOVE" || o.value === null || c.value === o.value)).map((c) => c.label);
  return same.length ? `${o.op === "REMOVE" ? "removes" : "instead of"} ${same.join(" or ")}` : null;
}

// ---- 비교: 고객이 고른 상품을 상품 상세 API로 지금 다시 읽는다. 서버에 없는 값은 "Not provided"로 두고 채우지 않는다
export const NOT_PROVIDED = "Not provided";
export type CompareTable = { heads: { styleNo: string; name: string; colorCd?: string; gone: boolean }[]; rows: { label: string; cells: string[] }[]; /** 실측은 모두에게 있는 한 사이즈로만 견준다 */ size: string | null; measures: { label: string; cells: string[] }[]; note: string | null };

function json(v: unknown): Row | null {
  try {
    const x: unknown = typeof v === "string" ? JSON.parse(v) : v;
    return typeof x === "object" && x !== null && !Array.isArray(x) ? (x as Row) : null;
  } catch {
    return null;
  }
}

/** 사이즈 → "Chest" → cm. 세트는 구성품마다 표가 있어 "Piece 1 Chest"로 편다 */
function measured(d: ProductDetailData, color?: DetailColor): Map<string, Map<string, number>> {
  const out = new Map<string, Map<string, number>>();
  const add = (size: string, parts: unknown, piece = "") => {
    for (const [part, cm] of Object.entries(json(parts) ?? {})) {
      if (typeof cm !== "number") continue;
      if (!out.has(size)) out.set(size, new Map());
      out.get(size)!.set(piece + (MEASURE_PARTS.find(([p]) => p === part)?.[1] ?? part), cm);
    }
  };
  for (const [k, v] of Object.entries(json(measurementOf(d, color)) ?? {})) {
    const inner = json(v) ?? {};
    if (Object.values(inner).some((x) => json(x))) Object.entries(inner).forEach(([size, parts]) => add(size, parts, `Piece ${k} `));
    else add(k, inner);
  }
  return out;
}

export function compareTable(picks: { styleNo: string; name: string; colorCd?: string }[], details: (ProductDetailData | null)[]): CompareTable {
  const colors = details.map((d, i) => d?.colors?.find((c) => c.colorCd === picks[i].colorCd) ?? d?.colors?.[0]);
  const sizes = details.map((d, i) => (d ? measured(d, colors[i]) : new Map<string, Map<string, number>>()));
  const known = sizes.filter((_, i) => details[i]);
  const order = colors.flatMap((c) => (c?.skus ?? []).map((k) => k.sizeCd ?? ""));
  const size = order.find((z) => known.length > 0 && known.every((m) => m.has(z)));
  const row = (label: string, cell: (d: ProductDetailData, i: number) => string | null | undefined) => ({ label, cells: details.map((d, i) => (d ? cell(d, i) || NOT_PROVIDED : "No longer available")) });
  const parts = size ? [...new Set(known.flatMap((m) => [...m.get(size)!.keys()]))] : [];
  return {
    heads: picks.map((p, i) => ({ ...p, name: details[i]?.styleNm ?? p.name, gone: !details[i] })),
    rows: [
      row("Colour", (_, i) => colors[i]?.colorDisplayNm),
      row("Price", (_, i) => {
        const live = (colors[i]?.skus ?? []).filter((k) => k.purchasable && k.salePriceAmt != null).map((k) => k.salePriceAmt!);
        if (!live.length) return formatPrice(colors[i]?.salePriceAmt);
        const low = Math.min(...live), high = Math.max(...live);
        return low === high ? formatPrice(low) : `${formatPrice(low)} – ${formatPrice(high)}`;
      }),
      row("Sizes in stock", (_, i) => {
        const skus = colors[i]?.skus;
        return skus?.length ? skus.filter((k) => k.purchasable).map((k) => k.sizeCd).join(", ") || "Sold out" : null;
      }),
      row("Material", (d) => {
        const m = (json(d.itemNotice) ?? {})["소재"] ?? (json(d.itemNoticeJson) ?? {})["소재"];
        return typeof m === "string" ? m : null;
      }),
    ],
    size: size ?? null,
    measures: parts.map((part) => row(part, (_, i) => (sizes[i].get(size!)?.has(part) ? `${sizes[i].get(size!)!.get(part)} cm` : null))),
    note: size ? null : "We don't have measurements in a shared size for these items.",
  };
}

export async function compareProducts(picks: { styleNo: string; name: string; colorCd?: string }[]): Promise<CompareTable> {
  const details = await Promise.all(
    picks.map(async (p) => {
      const r = await fetch(`/api/products/${encodeURIComponent(p.styleNo)}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
      if (r.status === 404) return null;   // 그사이 내려간 상품
      if (!r.ok) throw { status: r.status };
      return (await r.json()) as ProductDetailData;
    }),
  );
  return compareTable(picks, details);
}
