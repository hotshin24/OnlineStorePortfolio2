import { adminCall } from "./api";
import { won } from "./format";
import type { Actions } from "./purchaseOrders";

// 4차 정산 관리자 API (30번, IM-1602~1606 A). 서버가 아직 없어 이 모양이 화면의 제안이다(20번과 맞춘다).
// 합계, 차이, 막는 까닭, 할 수 있는 일은 모두 서버 값이다. 화면은 더하거나 짐작하지 않는다.

type Opt<T> = T | null;
/**
 * DB면 우리 장부에서 읽은 숫자. 그 밖이거나 빠졌으면 화면이 "시험용 가짜 자료"로 보인다 (승인 조건 8).
 * 장부에 있어도 가짜 결제사·은행·택배사가 만든 줄이면 실제로 오간 돈이 아니다. N이라고 밝힌 때만 가짜 업체가 없는 것으로 본다
 */
export type Sourced = { dataSourceCd?: string; fakeVendorYn?: string };

export type ClosingRow = {
  closingYm: string; settlementClosingStatusCd: string; preClosedAt?: Opt<string>; /** 배치가 했으면 비어 있다 */ preClosedByAdminNm?: Opt<string>; closedAt?: Opt<string>; closedByAdminNm?: Opt<string>;
  handedOverAt?: Opt<string>; handedOverByAdminNm?: Opt<string>; finalizedAt?: Opt<string>; finalizedByAdminNm?: Opt<string>; openDifferenceCnt: number; blockCnt: number; closeCancelCnt: number;
};
export type ClosingList = Sourced & { years: string[]; items: ClosingRow[] };
/** 무엇을 막나: CLOSE 마감, FINALIZE 결산 확정, MEMO 막지는 않지만 까닭을 적어야 함, NOTE 알림, OK 통과 */
export type ClosingCheck = { checkCd: string; levelCd: "CLOSE" | "FINALIZE" | "MEMO" | "NOTE" | "OK"; messageCn: string };
/** 금액이 null이면 원가를 모르는 것이다. 0원이 아니다 (WC-443 A) */
export type RevenueRow = {
  salesChannelCd: string; brandNm: string; taxationTypeCd: string; salesAmt: number; discountAmt: number; pointAmt: number; netSalesAmt: number; vatAmt: number; returnAmt: number; costOfGoodsSoldAmt: Opt<number>; unknownCostItemCnt: number; freightAmt: number;
};
export type BalanceRow = {
  balanceTypeCd: string; openingBalanceAmt: number; earnedAmt: number; restoredAmt: number; usedAmt: number; withdrawnAmt: number; revokedAmt: number; expiredAmt: number; adjustedAmt: number; closingBalanceAmt: number; ledgerVerifiedAt?: Opt<string>;
};
export type VatRow = { vatEvidenceTypeCd: string; vatLineKindCd: string; taxationTypeCd: string; supplyAmt: number; vatAmt: number; transactionCnt: number; includedInTotalYn: string };
export type JournalRow = { journalSummaryId: number; accountCd: string; accountNm: string; debitCreditCd: string; journalAmt: number; journalDesc?: Opt<string>; salesChannelCd?: Opt<string>; brandNm?: Opt<string> };
export type ClosingHist = { changedAt: string; beforeStatusCd?: Opt<string>; afterStatusCd: string; reasonCn?: Opt<string>; adminNm?: Opt<string> };
export type ClosingDetail = Sourced & ClosingRow & {
  /** 회계 검토를 마쳤다고 밝힌 때만 Y (WC-473 A). 없으면 검토 전으로 본다 */ accountingReviewedYn?: Opt<string>; accountingPolicyVer?: Opt<string>;
  rowVer: number; closingNoteCn?: Opt<string>; closeCancelReasonCn?: Opt<string>; calculatedAt?: Opt<string>;
  /** 마감 전에 분명히 보일 네 가지 (승인 조건 8) */
  openDifferenceAmt: number; unknownCostItemCnt: number; provisionalReceiptCnt: number; estimatedCostItemCnt: number; pendingAdjustmentCnt: number; pendingOpeningBalanceCnt: number;
  checks: ClosingCheck[]; revenues: RevenueRow[]; balances: BalanceRow[]; vats: VatRow[]; journals: JournalRow[]; debitTotalAmt: number; creditTotalAmt: number; history: ClosingHist[]; actions: Actions;
};
export type ItemCost = {
  itemMonthlyCostId: number; itemKindCd: string; itemNo: string; itemNm: string; costBasisStatusCd: string; openingQty: number; openingAmt: Opt<number>; inboundQty: number; inboundAmt: Opt<number>; averageUnitCostAmt: Opt<number>;
  soldQty: number; costOfGoodsSoldAmt: Opt<number>; closingQty: number; closingAmt: Opt<number>; estimateReasonCn?: Opt<string>; estimateApprovedByAdminNm?: Opt<string>;
};
export type ItemCostPage = Sourced & { page: number; size: number; totalCnt: number; items: ItemCost[] };

export type Difference = {
  reconciliationDifferenceId: number; fakeVendorYn?: string; reconciliationKindCd: string; counterpartNm?: Opt<string>; differenceTypeCd: string; differenceStatusCd: string; targetText: string; paymentNo?: Opt<string>; shipmentRequestId?: Opt<number>;
  ourAmt?: Opt<number>; counterpartAmt?: Opt<number>; ourVal?: Opt<string>; counterpartVal?: Opt<string>; differenceAmt: number; firstOurAmt?: Opt<number>; firstCounterpartAmt?: Opt<number>;
  firstDetectedAt: string; lastDetectedAt: string; detectedCnt: number; recurrenceSn: number; previousReconciliationDifferenceId?: Opt<number>; responsibleAdminUserId?: Opt<number>; responsibleAdminNm?: Opt<string>;
  differenceResolutionCd?: Opt<string>; resolvedAt?: Opt<string>; handlingMemoCn?: Opt<string>; rowVer: number;
};
export type DifferenceDetail = Sourced & Difference & { periodStartDt: string; periodEndDt: string; runSn: number; /** 지금 고를 수 있는 처리 방법 */ resolutionCds: string[]; actions: Actions };
export type DifferenceListPage = Sourced & { page: number; size: number; totalCnt: number; openCnt: number; items: Difference[] };

export const DIFFERENCE_KEYS = ["kind", "type", "status", "from", "to", "mine", "recurring", "page", "size"] as const;

const CLOSING = "/api/admin/settlement-closings", DIFF = "/api/admin/settlement-differences";
const post = (path: string, body: unknown): Promise<unknown> => adminCall(path, { method: "POST", body: JSON.stringify(body) });

export const fetchClosings = (year: string): Promise<ClosingList> => adminCall(`${CLOSING}${year ? `?year=${encodeURIComponent(year)}` : ""}`);
export const fetchClosing = (ym: string): Promise<ClosingDetail> => adminCall(`${CLOSING}/${encodeURIComponent(ym)}`);
export const fetchItemCosts = (ym: string, status: string, page: number, size: number): Promise<ItemCostPage> =>
  adminCall(`${CLOSING}/${encodeURIComponent(ym)}/item-costs?${new URLSearchParams({ ...(status ? { costBasisStatusCd: status } : {}), page: String(page), size: String(size) })}`);
export type ClosingStep = "pre-close" | "close" | "hand-over" | "cancel-close" | "finalize";
export const closingStep = (ym: string, step: ClosingStep, body: { rowVer: number; noteCn?: string }) => post(`${CLOSING}/${encodeURIComponent(ym)}/${step}`, body);

/** 진행 중인 요청만 조회. 재가마감 후 request는 null이다. 월 rowVer와 요청 rowVer는 서로 다르다. */
export type Reopening = {
  closingReopeningId: number; requestedByAdminUserId: number; rowVer: number;
  beforeClosingVersionNo: number; beforeClosingStatusCd: string; beforeAccountingPolicyVer: string | null;
  closingReopeningStatusCd: string; requestReasonCn: string;
};
export const fetchReopening = (ym: string): Promise<{ request: Reopening | null }> => adminCall(`${CLOSING}/${encodeURIComponent(ym)}/reopening`);
export const requestReopening = (ym: string, body: { rowVer: number; reasonCn: string }): Promise<{ request: Reopening | null }> =>
  adminCall(`${CLOSING}/${encodeURIComponent(ym)}/reopening`, { method: "POST", body: JSON.stringify(body) });
export const approveReopening = (ym: string, id: number, rowVer: number): Promise<ClosingDetail> =>
  adminCall(`${CLOSING}/${encodeURIComponent(ym)}/reopening/${id}/approve`, { method: "POST", body: JSON.stringify({ rowVer }) });
export const decideReopening = (ym: string, id: number, decision: "withdraw" | "reject", body: { rowVer: number; reasonCn: string }): Promise<{ request: Reopening | null }> =>
  adminCall(`${CLOSING}/${encodeURIComponent(ym)}/reopening/${id}/${decision}`, { method: "POST", body: JSON.stringify(body) });

export const fetchDifferences = (q: URLSearchParams): Promise<DifferenceListPage> => adminCall(`${DIFF}?${q}`);
export const fetchDifference = (id: number): Promise<DifferenceDetail> => adminCall(`${DIFF}/${id}`);
export const assignDifference = (id: number, rowVer: number) => post(`${DIFF}/${id}/assign`, { rowVer });
/** 닫은 차이를 새 건으로 올린다. 응답은 새 건 */
export const reraiseDifference = (id: number, body: { reasonCn: string; rowVer: number }): Promise<DifferenceDetail> => adminCall(`${DIFF}/${id}/reraise`, { method: "POST", body: JSON.stringify(body) });
export const resolveDifference = (id: number, body: { differenceResolutionCd: string; handlingMemoCn: string; rowVer: number }) => post(`${DIFF}/${id}/resolve`, body);

/** "2026-11" → "2026년 11월" */
export const ymText = (ym: string) => `${ym.slice(0, 4)}년 ${Number(ym.slice(5, 7))}월`;
/** 그 달의 마지막 날 "2026-11-30" */
export const lastDay = (ym: string) => `${ym}-${new Date(Date.UTC(Number(ym.slice(0, 4)), Number(ym.slice(5, 7)), 0)).getUTCDate()}`;
/** 금액이 아닌 것(박스 규격 등)은 글로 견준다 */
export const side = (amt?: number | null, val?: string | null) => [val, amt == null ? null : won(amt)].filter(Boolean).join(", ") || "기록 없음";
export const signed = (v: number) => `${v > 0 ? "+" : ""}${won(v)}`;

// C42-002: 월 버전은 요청 생성, 요청 버전은 승인·거두기·반려에만 쓴다.
export type Reopening = {
  closingReopeningId: number; requestedByAdminUserId: number; rowVer: number; beforeClosingVersionNo: number;
  beforeClosingStatusCd: string; closingReopeningStatusCd: string; requestReasonCn: string; beforeAccountingPolicyVer: string | null;
};
const reopeningUrl = (ym: string) => `/api/admin/settlement-closings/${encodeURIComponent(ym)}/reopening`;
export const fetchReopening = (ym: string): Promise<{ request: Reopening | null }> => adminCall(reopeningUrl(ym));
export const requestReopening = (ym: string, body: { rowVer: number; reasonCn: string }): Promise<{ request: Reopening | null }> => adminCall(reopeningUrl(ym), { method: "POST", body: JSON.stringify(body) });
export const approveReopening = (ym: string, id: number, rowVer: number): Promise<ClosingDetail> => adminCall(`${reopeningUrl(ym)}/${id}/approve`, { method: "POST", body: JSON.stringify({ rowVer }) });
export const decideReopening = (ym: string, id: number, decision: "withdraw" | "reject", body: { rowVer: number; reasonCn: string }): Promise<{ request: null }> => adminCall(`${reopeningUrl(ym)}/${id}/${decision}`, { method: "POST", body: JSON.stringify(body) });
