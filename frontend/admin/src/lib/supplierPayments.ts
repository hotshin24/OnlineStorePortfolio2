import { adminCall, adminDownload } from "./api";
import type { Actions } from "./purchaseOrders";
import { money } from "./format";
import { useSafeAction } from "./useSafeAction";

// 협력사 대금 관리자 API (4차, 30번. 계약 4차대금_API계약_28번.md, 서버 AdminSupplierPaymentController).
// 금액 합계·세액·기한·담을 수 있는 수량·할 수 있는 일은 서버 값만 쓴다. 이 화면과 서버는 돈을 보내지 않는다.

type Opt<T> = T | null;

export type LedgerRow = {
  purchaseLedgerId: number; purchaseLedgerEventCd: string; occurredAt: string; ledgerQty: number; /** 거래 통화와 그 금액. 원화면 krwAmt와 같다 */ currencyCd?: Opt<string>; foreignAmt?: Opt<number>; exchangeRateVal?: Opt<number>; billOfLadingNo?: Opt<string>; krwAmt: number; subcontractActAppliedYn: string; originalPurchaseLedgerId?: Opt<number>; correctedByLedgerId?: Opt<number>;
  purchaseOrderNo: string; skuNo?: Opt<string>; sizeCd?: Opt<string>; colorNm?: Opt<string>; styleNo?: Opt<string>; styleNm?: Opt<string>; receiptNo?: Opt<string>; arrivedAt?: Opt<string>; vendorReturnNo?: Opt<string>;
  deductionReasonCd?: Opt<string>; deliveryKey?: Opt<string>; originalPaymentNo?: Opt<string>;
  /** 협력사 반환만. 보낸 계좌는 뒤 네 자리만 온다 */ bankReceivedAmt?: Opt<number>; companyAccountCd?: Opt<string>; counterpartLast4?: Opt<string>;
};
/** 아직 지급에 담지 않은 대금. preselect와 blockedReason은 서버 판정 */
export type PayableRow = LedgerRow & { payableQty: number; deemedQty: number; preselect: boolean; blockedReason?: Opt<string>; legalDueDt?: Opt<string> };
export type Delivery = { receiptNo: string; received: number; inspected: number; defective: number; undecided: number; deemed: number; payable: number; inPayment: number };
export type CurrencyAmount = { currencyCd: string; payableAmt: number; uninspectedAmt: number; /** 다 치른 뒤 생겨 돌려받아야 하는 돈 */ refundableAmt?: number };
export type Payable = { nearestLegalDueDt?: Opt<string>; legalOverdue: boolean; /** 원화만 */ payableAmt: number; uninspectedAmt: number; amounts?: CurrencyAmount[]; deliveries: Record<string, Delivery>; ledgers: PayableRow[] };
export type PayableSupplier = { supplierVendorId: number; supplierNm: string; ledgerCnt: number; payableAmt: number; uninspectedAmt: number; amounts?: CurrencyAmount[]; nearestLegalDueDt?: Opt<string>; legalOverdue: boolean };
export type SettlementRow = {
  currencyCd?: Opt<string>;  purchaseOrderNo: string; purchaseOrderLineSn: number; styleNo: string; styleNm: string; colorNm: string; sizeCd: string; orderedQty: number; receivedQty: number; inspectedQty: number; uninspectedQty: number; defectiveQty: number;
  replacementQty: number; purchasedAmt: number; deductedAmt: number; netAmt: number; paidAmt: number; inProgressAmt: number; unpaidAmt: number;
};

export type PaymentRow = {
  supplierPaymentNo: string; supplierVendorId: number; supplierNm: string; supplierPaymentTypeCd: string; supplierPaymentStatusCd: string; currencyCd?: Opt<string>; paymentForeignAmt?: Opt<number>; ledgerTotalKrwAmt: number; supplyAmt?: Opt<number>; vatAmt?: Opt<number>;
  paymentKrwAmt?: Opt<number>; agreedPaymentDt: string; subcontractActAppliedYn: string; dueBaseTypeCd?: Opt<string>; dueBaseDt?: Opt<string>; legalDueDt?: Opt<string>; legalDueRemainingDays?: Opt<number>;
  requestedByAdminNm?: Opt<string>; requestedAt?: Opt<string>; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; paidAt?: Opt<string>; paidByAdminNm?: Opt<string>; rowVer: number;
  /** 외화로 실제 나간 원화 ÷ 외화 */ paidRateVal?: Opt<number>; /** 법정 기한을 넘겨 지연 이자가 생김. 금액은 아직 계산하지 않는다 */ lateInterestArisen?: boolean;
};
export type PaymentPage = { page: number; size: number; totalCnt: number; alerts: { legalOverdueCnt: number; resultUnknownCnt: number }; items: PaymentRow[] };
export type TransferAttempt = { transferReferenceNo: string; startedAt: string; startedByAdminUserId: number; startedByAdminNm?: Opt<string>; endedAt: string; /** 성공한 뒤 돌아온 돈은 같은 번호로 PAID와 RETURNED 두 줄 */ result: "PAID" | "FAILED" | "RETURNED"; reason?: Opt<string>; evidenceSha256?: Opt<string>; confirmedByAdminUserId: number; confirmedByAdminNm?: Opt<string> };
/** 요청할 때 적힌 계좌. 요청 전이면 없다. 번호는 서버가 가려서 주고, 개인정보를 파기한 계좌면 번호와 예금주가 없다 */
export type PaymentAccount = { supplierBankAccountId?: Opt<number>; accountSn?: Opt<number>; accountVer?: Opt<number>; bankCd?: Opt<string>; bankIdentifierCd?: Opt<string>; maskedAccountNo?: Opt<string>; accountHolderNm?: Opt<string>; supplierBankAccountStatusCd?: Opt<string> };
export type PaymentHist = { changedAt: string; beforeStatusCd?: Opt<string>; afterStatusCd: string; reasonCn?: Opt<string>; adminNm?: Opt<string> };
export type PaymentDetail = PaymentRow & PaymentAccount & {
  evidenceTypeCd?: Opt<string>; evidenceNo?: Opt<string>; evidenceIssuedDt?: Opt<string>; vatBasisCn?: Opt<string>; transferReferenceNo?: Opt<string>; transferStartedByMe: boolean; transferAttempt?: Opt<TransferAttempt[]>;
  ledgers: LedgerRow[]; deemedQty: number; correctedLedgerCnt: number; statusHistory: PaymentHist[]; actions: Actions;
  /** 승인한 계좌나 지급 내용이 그 뒤에 바뀌어 지급이 막힘 (WC-457 A) */ /* null = 볼 수 없음. 승인과 송금이 함께 막힌다 */ accountProofFailed?: boolean | null;
};
export type Quote = {
  supplyAmt: number; suggestedVatAmt: number; paymentAmt: number; subcontractActApplied: boolean; dueBaseTypeCd?: Opt<string>; dueBaseDt?: Opt<string>; legalDueDt?: Opt<string>; purchasedAmt: number; deductedAmt: number;
  deemedQty: number; currencyCd?: Opt<string>; ledgerTotalKrwAmt?: Opt<number>;
};
export type PaymentForm = { supplierVendorId: number; supplierPaymentTypeCd: string; agreedPaymentDt: Opt<string>; purchaseLedgerIds: number[]; seenSupplyAmt: Opt<number> };
export type Evidence = { evidenceTypeCd: string; evidenceNo: string; evidenceIssuedDt: string; /** 외화면 넣지 않는다 */ vatAmt: Opt<number>; vatBasisCn: Opt<string> };

export const PAYMENT_KEYS = ["no", "supplierId", "status", "from", "to", "waitingForMe", "dueWithinDays", "page", "size"] as const;

const LEDGER = "/api/admin/purchase-ledger", PAY = "/api/admin/supplier-payments";
const at = (no: string, rest = "") => `${PAY}/${encodeURIComponent(no)}${rest}`;
const send = <T>(path: string, body: unknown, method = "POST"): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });

export const fetchPayableSuppliers = (): Promise<PayableSupplier[]> => adminCall(`${LEDGER}/payable-suppliers`);
export const fetchPayable = (supplierId: string): Promise<Payable> => adminCall(`${LEDGER}/payable?supplierId=${encodeURIComponent(supplierId)}`);
export const fetchSettlement = (supplierId: string, orderNo: string): Promise<SettlementRow[]> =>
  adminCall(`${LEDGER}/settlement?${new URLSearchParams({ supplierId, ...(orderNo ? { purchaseOrderNo: orderNo } : {}) })}`);
/** 검수한 수량만 담으려고 대금을 나눈다. 돌려주는 셋(원래, 되돌림, 나눈 것)을 함께 담는다 */
export const splitLedger = (id: number, qty: number) => send<{ purchaseLedgerIds: number[] }>(`${LEDGER}/${id}/split`, { qty });

export const fetchPayments = (q: URLSearchParams): Promise<PaymentPage> => adminCall(`${PAY}?${q}`);
export const fetchPayment = (no: string): Promise<PaymentDetail> => adminCall(at(no));
/** 저장하지 않는 미리 계산. 고치는 중이면 paymentNo를 함께 보내 이미 이 지급에 담긴 대금을 셀 수 있게 한다 */
export const quotePayment = (b: PaymentForm, paymentNo?: string) => send<Quote>(`${PAY}/quote${paymentNo ? `?paymentNo=${encodeURIComponent(paymentNo)}` : ""}`, b);
export const createPayment = (b: PaymentForm) => send<PaymentDetail>(PAY, b);
export const editPayment = (no: string, rowVer: number, payment: PaymentForm) => send<PaymentDetail>(at(no), { rowVer, payment }, "PUT");
export const confirmBySupplier = (no: string, rowVer: number, evidence: Evidence) => send<PaymentDetail>(at(no, "/supplier-confirmation"), { rowVer, evidence });
export type PaymentStep = "request" | "cancel" | "reopen" | "retry" | "approve" | "send-back" | "transfer" | "transfer/unknown";
export const paymentStep = (no: string, step: PaymentStep, b: { rowVer: number; reason?: string; supplierBankAccountId?: number }) => send<PaymentDetail>(at(no, `/${step}`), b);
export const failTransfer = (no: string, rowVer: number, reason: string) => send<PaymentDetail>(at(no, "/transfer/failed"), { rowVer, reason, checkedAtBank: true });
/** 은행에서 나간 것을 보여 주는 PDF가 있어야 완료로 적을 수 있다 */
export const completeTransfer = (no: string, rowVer: number, bankProof: File, paidKrwAmt?: number) => {
  const f = new FormData();
  f.append("rowVer", String(rowVer));
  f.append("checkedAtBank", "true");
  f.append("bankProof", bankProof);
  if (paidKrwAmt !== undefined) f.append("paidKrwAmt", String(paidKrwAmt));   // 외화 지급에서 실제로 나간 원화
  return adminCall<PaymentDetail>(at(no, "/transfer/paid"), { method: "POST", body: f });
};
export type RefundForm = { supplierVendorId: string; amt: number; receivedAmt: number; receivedAt: string; companyAccountCd: string; bankTransactionNo: string; counterpartLast4: string; bankProof: File };
/** 협력사가 돌려준 돈을 은행 증빙과 함께 적는다. 지금은 원화만 (WC-446 A) */
export const recordRefund = ({ bankProof, ...b }: RefundForm) => {
  const f = new FormData();
  Object.entries({ ...b, currencyCd: "KRW" }).forEach(([k, v]) => f.append(k, String(v)));
  f.append("bankProof", bankProof);
  return adminCall<{ purchaseLedgerId: number }>(`${LEDGER}/supplier-refunds`, { method: "POST", body: f });
};
export const reverseRefund = (id: number, reason: string) => send<{ purchaseLedgerId: number }>(`${LEDGER}/supplier-refunds/${id}/reverse`, { rowVer: 0, reason });
export const downloadRefundProof = (id: number) => adminDownload(`${LEDGER}/${id}/bank-proof`);
export const isNetting = (p: { supplierPaymentTypeCd: string }) => p.supplierPaymentTypeCd === "NETTING";
export const downloadBankProof = (no: string) => adminDownload(at(no, "/bank-proof"));

export const usePaymentAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["supplierPayment", "supplierPayments", "payable", "payableSuppliers", "settlement"], fn, onDone);

export const productName = (l: { styleNm?: Opt<string>; colorNm?: Opt<string>; sizeCd?: Opt<string> }) => `${l.styleNm ?? "-"} ${l.colorNm ?? ""} / ${l.sizeCd ?? "-"}`;

/** 대금 한 줄의 거래 통화 금액 */
export const ledgerMoney = (l: LedgerRow) => money(l.foreignAmt ?? l.krwAmt, l.currencyCd);
export const currencyOf = (x: { currencyCd?: Opt<string> }) => x.currencyCd ?? "KRW";
/** 지급의 보낼 돈. 외화면 그 통화 */
export const paymentMoney = (p: PaymentRow) => (currencyOf(p) === "KRW" ? money(p.paymentKrwAmt) : money(p.paymentForeignAmt, p.currencyCd));
