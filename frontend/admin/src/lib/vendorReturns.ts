import { adminCall, adminDownload } from "./api";
import type { Actions } from "./purchaseOrders";
import { useSafeAction } from "./useSafeAction";

// 업체 반품·차감과 반출 관리자 API (4차, 30번. 계약 4차대금_API계약_28번.md, 서버 AdminVendorReturnController·AdminVendorReturnCarryOutController).
// 반출 API의 응답에는 금액이 없다. 물류 화면에서 금액을 보이려 하지 않는다.

type Opt<T> = T | null;
type Item = { skuNo: string; sizeCd: string; colorNm: string; styleNm: string };

export type VendorReturnRow = Item & {
  vendorReturnNo: string; vendorReturnStatusCd: string; vendorReturnTypeCd: string; supplierVendorId: number; supplierNm: string; purchaseOrderNo: string; receiptNo?: Opt<string>; returnQty: number; supplierReceivedQty?: Opt<number>;
  /** 금액의 통화 */ currencyCd?: Opt<string>; deductionAmt: number; agreedDeductionAmt?: Opt<number>; subcontractActAppliedYn: string; processedByAdminNm: string; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; createdAt: string; rowVer: number;
};
export type VendorReturnPage = { page: number; size: number; totalCnt: number; items: VendorReturnRow[] };
export type VendorReturnLedger = { purchaseLedgerId: number; purchaseLedgerEventCd: string; currencyCd?: Opt<string>; foreignAmt?: Opt<number>; krwAmt: number; occurredAt: string; supplierPaymentNo?: Opt<string> };
export type Disposal = { disposalNo: string; disposalStatusCd: string; carriedOutAt?: Opt<string>; stockLotNo?: Opt<string>; disposedQty: number; stockLedgerKeyVal?: Opt<string>; carriedOutByAdminNm?: Opt<string> };
export type VendorReturnDetail = VendorReturnRow & {
  faultCd: string; returnReasonCn: string; supplierAgreedAt?: Opt<string>; cancelReasonCn?: Opt<string>; supplierReceivedAt?: Opt<string>; qtyDifferenceResolutionCn?: Opt<string>; differenceApprovedByAdminNm?: Opt<string>;
  /** 외화만: 산 날(원장에 적는 환율)과 협력사가 동의한 날의 환율 (WC-451 조건부 A) */ purchaseRateVal?: Opt<number>; agreedRateVal?: Opt<number>;
  /** 볼 수 없는 사람의 응답에는 아래 셋이 없다 */ deductionConditionKeyVal?: Opt<string>; deductionNoticeIssuedAt?: Opt<string>; deductionNoticeFileYn?: string;
  disposal: Disposal[]; ledgers: VendorReturnLedger[]; statusHistory: { changedAt: string; beforeStatusCd?: Opt<string>; afterStatusCd: string; reasonCn?: Opt<string>; adminNm?: Opt<string> }[]; actions: Actions;
};
export type Returnable = Item & { deliveryReceiptId: number; receiptNo: string; receivedAt: string; receivedQty: number; failedQty: number; returnedQty: number; returnableQty: number; unitPriceAmt: number; deductibleAmt: number; subcontractActAppliedYn: string; supplierVendorId: number; currencyCd?: Opt<string> };
export type ReturnForm = { deliveryReceiptId: number; vendorReturnTypeCd: string; faultCd: string; returnReasonCn: string; returnQty: number; deductionAmt: number; replacementDueDt: Opt<string> };
export type Notice = { issuedAt: string; conditionKey: string; file: File };
export type CarryOutRow = Item & { vendorReturnNo: string; vendorReturnTypeCd: string; supplierNm: string; purchaseOrderNo: string; receiptNo: string; warehouseId: number; returnQty: number; returnReasonCn: string; approvedAt: string; rowVer: number };
export type CarryOutView = Item & {
  vendorReturnNo: string; vendorReturnStatusCd: string; supplierNm: string; purchaseOrderNo: string; returnQty: number; rowVer: number; lots: { stockLotId: number; stockLotNo: string; manufacturedYm?: Opt<string>; defectiveQty: number }[];
  defectiveLocations: { warehouseLocationId: number; locationCd: string }[];
};

export const RETURN_KEYS = ["no", "supplierId", "purchaseOrderNo", "status", "waitingForMe", "page", "size"] as const;

const VR = "/api/admin/vendor-returns", OUT = "/api/admin/vendor-return-carry-outs";
const at = (no: string, rest = "") => `${VR}/${encodeURIComponent(no)}${rest}`;
const send = <T>(path: string, body: unknown): Promise<T> => adminCall(path, { method: "POST", body: JSON.stringify(body) });
/** 하도급 발주의 감액 서면은 승인·차이 승인과 함께 보낸다 */
const withNotice = (path: string, values: Record<string, string>, n: Opt<Notice>) => {
  const f = new FormData();
  Object.entries(values).forEach(([k, v]) => f.append(k, v));
  if (n) {
    f.append("noticeIssuedAt", n.issuedAt);
    f.append("conditionKey", n.conditionKey);
    f.append("noticeFile", n.file);
  }
  return adminCall<VendorReturnDetail>(path, { method: "POST", body: f });
};

export const fetchVendorReturns = (q: URLSearchParams): Promise<VendorReturnPage> => adminCall(`${VR}?${q}`);
export const fetchVendorReturn = (no: string): Promise<VendorReturnDetail> => adminCall(at(no));
export const fetchReturnable = (orderNo: string): Promise<Returnable[]> => adminCall(`${VR}/returnable?purchaseOrderNo=${encodeURIComponent(orderNo)}`);
export const createVendorReturn = (b: ReturnForm) => send<VendorReturnDetail>(VR, b);
export const agreeReturn = (no: string, rowVer: number, agreedAt: string) => send<VendorReturnDetail>(at(no, "/agreement"), { rowVer, agreedAt });
export const cancelReturn = (no: string, rowVer: number, reason: string) => send<VendorReturnDetail>(at(no, "/cancel"), { rowVer, reason });
export const receivedBySupplier = (no: string, b: { rowVer: number; receivedQty: number; receivedAt: string; resolution: Opt<string> }) => send<VendorReturnDetail>(at(no, "/supplier-receipt"), b);
export const approveReturn = (no: string, rowVer: number, n: Opt<Notice>) => withNotice(at(no, "/approve"), { rowVer: String(rowVer) }, n);
export const settleReturn = (no: string, rowVer: number, amt: Opt<number>, n: Opt<Notice>) => withNotice(at(no, "/settle"), { rowVer: String(rowVer), ...(amt === null ? {} : { finalDeductionAmt: String(amt) }) }, n);
export const downloadDeductionNotice = (no: string) => adminDownload(at(no, "/deduction-notice"));

export const fetchCarryOuts = (): Promise<CarryOutRow[]> => adminCall(OUT);
export const fetchCarryOut = (no: string): Promise<CarryOutView> => adminCall(`${OUT}/${encodeURIComponent(no)}`);
export const carryOut = (no: string, rowVer: number, lots: { stockLotId: number; fromWarehouseLocationId: number; qty: number }[], evidence: File) => {
  const f = new FormData();
  f.append("carryOut", new Blob([JSON.stringify({ rowVer, lots })], { type: "application/json" }));
  f.append("evidence", evidence);
  return adminCall<{ disposalNo: string }>(`${OUT}/${encodeURIComponent(no)}`, { method: "POST", body: f });
};

export const useReturnAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["vendorReturn", "vendorReturns", "vendorReturnCarryOut", "vendorReturnCarryOuts"], fn, onDone);

export const itemName = (x: Item) => `${x.styleNm} ${x.colorNm} / ${x.sizeCd}`;
