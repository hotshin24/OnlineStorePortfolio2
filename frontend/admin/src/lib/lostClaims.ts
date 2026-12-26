import { adminCall } from "./api";
import type { Row } from "./orders";
import type { Actions } from "./pickups";
import { useSafeAction } from "./useSafeAction";

// 오지 않은 반품 상품의 심사 (22번, CL-220 조건부 A, IM-1423 A). 계약 docs/db/2차구현/API계약_배송회수.md 끝 (16번 LostClaimService).
// 목록은 DB 칸 이름 대문자, 상세는 camelCase. 목표일, 걸린 날수, 할 수 있는 처리는 서버 값만 쓴다.
export type LostClaimPage = { page: number; size: number; totalCnt: number; items: Row[] };
export type LostClaimStep = { reasonCd: string; detail: string | null; occurredAt: string; adminNm: string | null };
export type LostClaim = {
  item: { claimItemId: number; claimNo: string; claimRowVer: number; orderNo: string; itemNm: string; requestedQty: number; arrivedQty: number; confirmedLostQty: number | null; itemResultCd: string; pickupRequestId: number };
  missingQty: number; steps: LostClaimStep[]; actions: Actions;
  review: { targetDt: string | null; requestedAt: string | null; decidedAt: string | null; days: number | null };
};
/** 단계에 적힌 글. customerReason만 고객에게 가고 나머지는 관리자만 본다 */
export type StepText = { qty?: number; opinion?: string; why?: string; evidence?: string; customerReason?: string };

const URL = "/api/admin/lost-claims";
export const fetchLostClaims = (q: URLSearchParams): Promise<LostClaimPage> => adminCall(`${URL}?${q}`);
export const fetchLostClaim = (id: string): Promise<LostClaim> => adminCall(`${URL}/${encodeURIComponent(id)}`);
export type LostClaimCall = { action: "review-requests" | "approve" | "reject" | "objections"; body: Record<string, unknown> & { rowVersion: number } };
export const useLostClaimAction = (id: string, onDone: () => void) =>
  useSafeAction(["lostClaim", "lostClaims", "pickup", "pickups", "returns", "refunds"], (c: LostClaimCall) => adminCall(`${URL}/${encodeURIComponent(id)}/${c.action}`, { method: "POST", body: JSON.stringify(c.body) }), onDone);

/** 글이 JSON이 아니면 화면이 깨지지 않게 그대로 보인다 */
export function textOf(s: LostClaimStep): StepText {
  try {
    const v: unknown = JSON.parse(s.detail ?? "{}");
    return v && typeof v === "object" ? (v as StepText) : { why: s.detail ?? "" };
  } catch {
    return { why: s.detail ?? "" };
  }
}
