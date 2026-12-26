import { adminCall, adminDownload } from "./api";
import type { Actions } from "./purchaseOrders";
import type { Sourced } from "./settlement";
import { useSafeAction } from "./useSafeAction";

// 손실·조정 요청 (4차 정산, 30번, IM-1603 A. 서버 AdminSettlementAdjustmentController, 20번). 요청한 사람은 승인할 수 없고, 승인한 뒤에만 원장에 줄이 생긴다.
type Opt<T> = T | null;
export type Adjustment = {
  adjustmentRequestId: number; adjustmentRequestNo: string; adjustmentRequestStatusCd: string; adjustmentTypeCd: string; /** 비용은 +, 돌려받은 돈은 − */ adjustmentAmt: number; adjustmentYm: string; originalYm: string; accountCd: string; accountNm: string;
  correctionYn: string; reasonCn: string; requestedByAdminNm?: Opt<string>; requestedAt: string; decidedByAdminNm?: Opt<string>; decidedAt?: Opt<string>; decisionReasonCn?: Opt<string>; originalAdjustmentLedgerId?: Opt<number>;
  reconciliationDifferenceId?: Opt<number>; adjustmentLedgerId?: Opt<number>; occurredAt: string; evidenceCnt: number; rowVer: number; actions: Actions;
};
export type AdjustmentPageData = Sourced & { page: number; size: number; totalCnt: number; waitingCnt: number; items: Adjustment[] };
export type AdjustmentOptions = { /** 없으면 지금 요청할 수 있는 달이 없다 */ openYm?: Opt<string>; adjustmentTypeCds: string[]; accounts: { accountCd: string; accountNm: string }[] };
export type AdjustmentInput = {
  requestKey: string; adjustmentTypeCd: string; adjustmentAmt: number; originalYm: string; accountCd: string; reconciliationDifferenceId: Opt<number>; occurredAt: string; reasonCn: string; evidenceFiles: string[];
};

export const ADJUSTMENT_KEYS = ["status", "ym", "mine", "page", "size"] as const;
const A = "/api/admin/settlement-adjustments";
const post = (path: string, body: unknown): Promise<Adjustment> => adminCall(path, { method: "POST", body: JSON.stringify(body) });

export const fetchAdjustments = (q: URLSearchParams): Promise<AdjustmentPageData> => adminCall(`${A}?${q}`);
export const fetchAdjustment = (id: number): Promise<Adjustment> => adminCall(`${A}/${id}`);
export const fetchAdjustmentOptions = (): Promise<AdjustmentOptions> => adminCall(`${A}/options`);
/** 손실·조정 원장의 한 줄. 지우거나 고치지 않고 반대 금액의 줄로 정정한다 */
export type AdjustmentLedger = {
  adjustmentLedgerId: number; adjustmentTypeCd: string; adjustmentTypeNm?: Opt<string>; adjustmentAmt: number; bookValueAmt?: Opt<number>; adjustmentYm: string; originalYm: string; accountCd: string; accountNm: string; reasonCn?: Opt<string>;
  /** 이 줄이 정정인가 */ correctionYn: string; /** 이 줄이 정정됐나 */ correctedYn: string; requestedByAdminNm?: Opt<string>; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; occurredAt: string; reconciliationDifferenceId?: Opt<number>;
  originalAdjustmentLedgerId?: Opt<number>; /** 비어 있으면 요청이 아니라 다른 업무가 넣은 줄 */ adjustmentRequestId?: Opt<number>;
};
export const LEDGER_KEYS = ["ym", "type", "page", "size"] as const;
export const fetchAdjustmentLedger = (q: URLSearchParams): Promise<{ page: number; size: number; totalCnt: number; /** 조건에 맞는 모든 줄의 합 */ totalAmt: number; items: AdjustmentLedger[] }> => adminCall(`${A}/ledger?${q}`);
export const requestAdjustment = (b: AdjustmentInput) => post(A, b);
export const decideAdjustment = (id: number, step: "approve" | "reject" | "withdraw", b: { rowVer: number; reasonCn: Opt<string> }) => post(`${A}/${id}/${step}`, b);
export const correctAdjustment = (id: number, reasonCn: string) => post(`${A}/${id}/corrections`, { reasonCn });
export const uploadAdjustmentEvidence = async (file: File): Promise<string> => {
  const f = new FormData();
  f.append("file", file);
  return (await adminCall<{ fileName: string }>(`${A}/evidence-files`, { method: "POST", body: f })).fileName;
};
export const downloadAdjustmentEvidence = (id: number, no: number) => adminDownload(`${A}/${id}/evidence-files/${no}`);

/** 요청이 바뀌면 차이 건과 마감의 "승인을 기다리는 요청"도 달라진다 */
export const useAdjustmentAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) =>
  useSafeAction(["settlementAdjustments", "settlementAdjustment", "settlementAdjustmentLedger", "settlementDifference", "settlementDifferences", "settlementClosing", "settlementClosings"], fn, onDone);
