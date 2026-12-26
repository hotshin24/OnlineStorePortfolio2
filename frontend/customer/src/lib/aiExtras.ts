import type { AiSource, AiTable } from "./aiRun";

// 새 도우미의 답 칸을 읽는다 (두 앱이 같이 씀). 단일 출처는 frontend/shared/aiExtras.ts이고 scripts/sync-tokens.mjs가 두 앱 src/lib로 복사한다. 복사본은 고치지 않는다.
// 모양은 7번이 확정함: docs/AI설계_답칸5개_2026-12-24.md. 더하기만 하므로 모르는 칸은 무시하고, 아는 칸의 모양이 틀리면 null로 둔다.
// 금액과 개수를 화면이 고치거나 채우지 않는다. 동작(actions)은 고객 앱 lib/aiActions.ts가 읽는다.
export type ImageFeatures = { type: string | null; color: string | null; fit: string | null; pattern: string | null };
export type OutfitItem = { styleNo: string; styleNm: string; colorCd: string; color: string; skuId: number; size: string; priceAmt: number };
export type Outfit = { items: OutfitItem[]; totalAmt: number; budgetAmt: number | null };
export type Scenario = {
  styleNo: string | null; styleNm: string | null;
  /** 실제 */ from: string; to: string; days: number; baseQty: number; baseSalesAmt: number; stockQty: number | null;
  /** 가정 (사용자가 넣은 값) */ discountRt: number; qtyChangeRt: number;
  /** 계산 */ projectedQty: number; projectedSalesAmt: number; discountCostAmt: number; salesDiffAmt: number; salesDiffRt: number; stockOutDt: string | null;
};
const CHILD_STATUSES = ["ACCEPTED", "RUNNING", "SUCCEEDED", "PARTIALLY_SUCCEEDED", "FAILED", "CANCELED", "NOT_PERMITTED", "NOT_AVAILABLE"] as const;
/** 하위 도우미가 자료를 읽은 상태 (STB-158). 0건(EMPTY)은 읽은 것이고 실패가 아니다. writing: 조회와 따로, 분석 글을 만들었는지 */
const READINGS = ["NOT_READ", "FAILED", "EMPTY", "PARTIAL", "COMPLETE"] as const;
export type MeetingReading = { state: (typeof READINGS)[number] | "UNKNOWN"; writing: "DONE" | "FAILED"; reasons: string[] };
export type MeetingChild = {
  agentCd: string; name: string; status: (typeof CHILD_STATUSES)[number]; question: string; failure: string | null; elapsedMs: number | null; /** 회의가 시작한 때부터 이 부분이 시작할 때까지 */ startedMs: number | null; /** 서버가 끝난 부분마다 주는 이름 있는 값. 회의실이 읽는다 */ facts?: unknown; systemCheck?: unknown;
  /** SYS_AI 조회 권한이 없으면 null: 0으로 보이지 않는다 */
  inputTokens: number | null; outputTokens: number | null; costUsd: number | null;
  /** 답 부분(text, tables, checkPoints, sources, fake). readAnswer로 읽는다 */
  answer: { text?: string; tables?: AiTable[]; checkPoints?: string[]; sources?: AiSource[]; fake?: boolean };
  /** 끝나지 않았거나, 시작하지 않았거나, 이 칸을 주지 않는 서버면 null */ reading: MeetingReading | null;
};

type Obj = Record<string, unknown>;
const obj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);
const text = (v: unknown): v is string => typeof v === "string" && v.trim() !== "";
const num = (v: unknown): v is number => typeof v === "number" && Number.isFinite(v);
const orNull = <T>(v: unknown, ok: (x: unknown) => x is T) => (v === undefined || v === null ? null : ok(v) ? v : undefined);
const day = (v: unknown): v is string => typeof v === "string" && /^\d{4}-\d{2}-\d{2}$/.test(v);

export function readImageFeatures(raw: unknown): ImageFeatures | null {
  if (!obj(raw)) return null;
  const one = (v: unknown) => (typeof v === "string" && /^[A-Z_]{1,30}$/.test(v) ? v : null);
  const f = { type: one(raw.type), color: one(raw.color), fit: one(raw.fit), pattern: one(raw.pattern) };
  return Object.values(f).some(Boolean) ? f : null;
}

/** 하나라도 읽지 못하거나 합계가 상품 값의 합과 다르면 코디 전체를 보이지 않는다: 일부만 보이면 총액이 거짓이 된다 */
export function readOutfit(raw: unknown): Outfit | null {
  if (!obj(raw) || !Array.isArray(raw.items) || raw.items.length < 2 || raw.items.length > 6 || !num(raw.totalAmt)) return null;
  const items = raw.items as unknown[];
  if (!items.every((i): i is OutfitItem => obj(i) && [i.styleNo, i.styleNm, i.colorCd, i.color, i.size].every(text) && num(i.skuId) && num(i.priceAmt) && i.priceAmt >= 0)) return null;
  const budgetAmt = orNull(raw.budgetAmt, num);
  if (budgetAmt === undefined || new Set(items.map((i) => i.skuId)).size !== items.length || items.reduce((s, i) => s + i.priceAmt, 0) !== raw.totalAmt) return null;
  return { items, totalAmt: raw.totalAmt, budgetAmt };
}

/** 읽지 못한 안이 있으면 null: 빠진 채로 비교하지 않는다 */
export function readScenarios(raw: unknown): Scenario[] | null {
  if (!Array.isArray(raw) || !raw.length || raw.length > 3) return null;
  const NUMS = ["days", "baseQty", "baseSalesAmt", "discountRt", "qtyChangeRt", "projectedQty", "projectedSalesAmt", "discountCostAmt", "salesDiffAmt", "salesDiffRt"];
  const out = raw.map((s) => {
    if (!obj(s) || !day(s.from) || !day(s.to) || !NUMS.every((k) => num(s[k]))) return null;
    const rest = { styleNo: orNull(s.styleNo, text), styleNm: orNull(s.styleNm, text), stockQty: orNull(s.stockQty, num), stockOutDt: orNull(s.stockOutDt, day) };
    return Object.values(rest).includes(undefined) ? null : ({ ...s, ...rest } as Scenario);
  });
  return out.includes(null) ? null : (out as Scenario[]);
}

const reading = (v: unknown): MeetingReading | null => (obj(v) && READINGS.includes(v.state as (typeof READINGS)[number]) && (v.writing === "DONE" || v.writing === "FAILED")
  ? { state: v.state as MeetingReading["state"], writing: v.writing, reasons: Array.isArray(v.reasons) ? v.reasons.filter(text) : [] }
  : v === undefined || v === null ? null : { state: "UNKNOWN", writing: "DONE", reasons: [] });   // 칸은 있는데 모르는 값이면 "분석 완료"로 보이지 않게

/** 상태를 모르는 자식이 하나라도 있으면 null: 실패를 빼고 "모두 끝남"으로 보이지 않게 */
export function readChildren(raw: unknown): MeetingChild[] | null {
  if (!Array.isArray(raw)) return null;
  const out = raw.map((c): MeetingChild | null => {
    if (!obj(c) || !text(c.agentCd) || !text(c.name) || !CHILD_STATUSES.includes(c.status as MeetingChild["status"])) return null;
    const n = (v: unknown) => (num(v) && v >= 0 ? v : null);
    return {
      agentCd: c.agentCd, name: c.name, status: c.status as MeetingChild["status"], question: text(c.question) ? c.question : "", failure: text(c.failure) ? c.failure : null,
      elapsedMs: n(c.elapsedMs), startedMs: n(c.startedMs), facts: c.facts, systemCheck: c.systemCheck, inputTokens: n(c.inputTokens), outputTokens: n(c.outputTokens), costUsd: n(c.costUsd),
      answer: { text: c.text, tables: c.tables, checkPoints: c.checkPoints, sources: c.sources, fake: c.fake } as MeetingChild["answer"],
      reading: reading(c.reading),
    };
  });
  return out.includes(null) ? null : (out as MeetingChild[]);
}
