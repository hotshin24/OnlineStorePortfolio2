import { adminCall, adminDownload } from "./api";
import { useSafeAction } from "./useSafeAction";

// 해외 운송 손실 청구 관리자 API (4차, 30번, IM-1607 A. 계약 4차대금_API계약_28번.md 끝 절, 서버 AdminCargoLossClaimController).
// 입금 적기와 덜 받고 끝내기는 정산 서버 뒤에 열린다. 이 화면은 보험사나 운송사에 아무것도 보내지 않는다.

type Opt<T> = T | null;
export type ClaimRow = {
  cargoLossClaimNo: string; cargoShipmentId: number; billOfLadingNo: string; lossClaimTypeCd: string; lossClaimStatusCd: string; counterpartyVendorId: number; counterpartyVendorNm: string; lossConfirmedDt: string; currencyCd: string;
  claimForeignAmt: number; claimExchangeRateVal?: Opt<number>; claimKrwAmt: number; acceptedForeignAmt?: Opt<number>; receivedForeignAmt: number; receivedKrwAmt: number; claimDueDt: string; claimDueBasisCn: string; submittedDt?: Opt<string>;
  counterpartyClaimNo?: Opt<string>; decidedDt?: Opt<string>; decisionReasonCn?: Opt<string>; requestedByAdminNm?: Opt<string>; requestedAt?: Opt<string>; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; closedAt?: Opt<string>; closeReasonCn?: Opt<string>;
  responsibleAdminUserId: number; responsibleAdminNm: string; rowVer: number; createdAt: string;
};
export type ClaimPage = { page: number; size: number; totalCnt: number; items: ClaimRow[] };
export type LossItem = { cargoShipmentItemId: number; lostQty: number; claimForeignAmt: number };
export type ClaimAction = "change" | "addEvidence" | "request" | "withdraw" | "reject" | "approve" | "submit" | "decide" | "cancel";
/** 막지 않고 견주어 보일 뿐이다: 받은 뒤에 파손을 알게 되는 일이 있다. planReceivedQty는 한 입고 예정을 여러 배로 나눠 실었으면 그 배들의 합이다 */
export type ClaimItem = LossItem & { shippedQty?: Opt<number>; planReceivedQty?: Opt<number> };
export const allReceived = (i: ClaimItem) => i.shippedQty != null && i.planReceivedQty != null && i.planReceivedQty >= i.shippedQty;
export type ClaimDetail = ClaimRow & {
  items: ClaimItem[]; evidences: { sn: number; kind: string; uploadedAt: string }[];
  otherClaims: Pick<ClaimRow, "cargoLossClaimNo" | "lossClaimTypeCd" | "lossClaimStatusCd" | "currencyCd" | "claimForeignAmt" | "acceptedForeignAmt" | "receivedForeignAmt" | "receivedKrwAmt">[];
  requestedByMe: boolean; actions: Partial<Record<ClaimAction, boolean>>;
};
export type ClaimForm = {
  cargoShipmentId: number; lossClaimTypeCd: string; counterpartyVendorId: number; lossConfirmedDt: string; currencyCd: string; claimDueDt: string; claimDueBasis: string; responsibleAdminUserId: number; items: LossItem[];
};
export type ClaimOptions = { counterparties: { externalVendorId: number; vendorNm: string; vendorTypeCd: string }[]; admins: { adminUserId: number; adminNm: string }[] };
export type ShippedItem = { cargoShipmentItemId: number; purchaseOrderNo: string; styleNm: string; colorNm: string; sizeCd: string; skuNo: string; shippedQty: number };
export type Shipment = { cargoShipmentId: number; billOfLadingNo: string; departedAt?: Opt<string>; items: ShippedItem[] };

export const CLAIM_KEYS = ["status", "type", "dueWithinDays", "page", "size"] as const;
/** 청구 상대의 업체 유형: 서버도 같은 짝만 받는다 */
export const COUNTERPARTY_TYPE: Record<string, string> = { INSURANCE: "CARGO_INSURER", DUTY_REFUND: "CUSTOMS_BROKER", CARRIER_COMPENSATION: "FORWARDER" };

const A = "/api/admin/cargo-loss-claims";
const at = (no: string, rest = "") => `${A}/${encodeURIComponent(no)}${rest}`;
const send = (path: string, body: unknown, method = "POST"): Promise<ClaimDetail> => adminCall(path, { method, body: JSON.stringify(body) });

export const fetchClaims = (q: URLSearchParams): Promise<ClaimPage> => adminCall(`${A}?${q}`);
export const fetchClaim = (no: string): Promise<ClaimDetail> => adminCall(at(no));
export const fetchClaimOptions = (): Promise<ClaimOptions> => adminCall(`${A}/options`);
export const findShipments = (bl: string): Promise<{ items: { cargoShipmentId: number; billOfLadingNo: string }[] }> => adminCall(`/api/admin/cargo-shipments?billOfLadingNo=${encodeURIComponent(bl)}`);
export const fetchShipment = (id: number): Promise<Shipment> => adminCall(`/api/admin/cargo-shipments/${id}`);
export const createClaim = (f: ClaimForm) => send(A, f);
export const changeClaim = (no: string, rowVer: number, form: ClaimForm) => send(at(no), { rowVer, form }, "PUT");
/** 까닭이나 값을 함께 보내는 처리 */
export const claimStep = (no: string, step: "request" | "withdraw" | "reject" | "approve" | "submit" | "decision" | "cancel", body: Record<string, unknown>) => send(at(no, `/${step}`), body);
export const addClaimEvidence = (no: string, rowVer: number, kind: string, file: File) => {
  const f = new FormData();
  f.append("rowVer", String(rowVer));
  f.append("kind", kind);
  f.append("file", file);
  return adminCall<ClaimDetail>(at(no, "/evidences"), { method: "POST", body: f });
};
export const downloadClaimEvidence = (no: string, sn: number) => adminDownload(at(no, `/evidences/${sn}`));

export const useClaimAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["cargoLossClaim", "cargoLossClaims"], fn, onDone);

/** 청구하기 전의 기한까지 남은 날. 지났으면 음수 */
export const daysLeft = (dt: string, today = new Date()) => Math.round((Date.parse(`${dt.slice(0, 10)}T00:00:00`) - new Date(today.getFullYear(), today.getMonth(), today.getDate()).getTime()) / 86_400_000);
