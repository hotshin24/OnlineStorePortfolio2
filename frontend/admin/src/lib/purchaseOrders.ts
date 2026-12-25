import { adminCall, adminDownload } from "./api";
import type { StatusHist } from "./suppliers";
import { useSafeAction } from "./useSafeAction";

// 발주·발주 변경 관리자 API (4차, 30번. 계약 4차핵심_API계약_19번.md, 서버 AdminSourcingController).
// 수량·금액·남은 수량·빠진 조건·할 수 있는 일은 서버 값만 쓴다. 값이 없는 칸은 응답에서 빠질 수 있다.

type Opt<T> = T | null;
/** 일 이름 → null이면 할 수 있음, 글이면 막힌 까닭, 키가 없으면 단추를 두지 않음 */
export type Actions = Record<string, string | null>;
export type OrderAction = "edit" | "submit" | "withdraw" | "cancel" | "confirm" | "sendBack" | "requestChange" | "requestCancel" | "sign";
export type ChangeAction = "edit" | "agree" | "uploadFile" | "approve" | "reject";

export type OrderRow = {
  purchaseOrderNo: string; supplierVendorId: number; supplierNm: string; styleNo?: Opt<string>; styleNm?: Opt<string>; dueDt: string; purchaseOrderStatusCd: string; plannedTotalAmt: number; currencyCd?: Opt<string>;
  writtenByAdminNm: string; /** MySQL의 참·거짓은 1·0으로 온다 */ overdue: number | boolean; orderQty: number; receivedQty: number; canceledQty: number; issuedDocumentVer?: Opt<number>;
};
export type OrderPage = { page: number; size: number; totalCnt: number; items: OrderRow[] };
export type OrderLine = {
  purchaseOrderLineSn: number; skuId: number; skuNo: string; sizeCd: string; colorNm: string; supplierItemNo?: Opt<string>; orderQty: number; canceledQty: number; receivedQty: number; remainingQty: number;
  normalQty: number; defectiveQty: number; unitPriceAmt: number; lineAmt: number;
};
export type Deduction = { key: string; content: string };
export type OrderDocument = {
  documentVer: number; documentKindCd: string; documentStatusCd: string; purchaseOrderChangeId?: Opt<number>; changeSn?: Opt<number>; hasFile: number | boolean; issuedAt?: Opt<string>; issueMethodCd?: Opt<string>;
  issuedByAdminNm?: Opt<string>; signMethodCd?: Opt<string>; companySignedAt?: Opt<string>; supplierSignedAt?: Opt<string>; supplierReceivedAt?: Opt<string>; inspectionMethodCn?: Opt<string>; paymentMethodCn?: Opt<string>;
  deductionCondition?: Opt<Deduction[]>; priceLinkageCd?: Opt<string>; priceLinkageReasonCn?: Opt<string>; priceLinkage?: Opt<Record<string, unknown>>; subcontractActAppliedYn: string; missing: string[];
};
export type ChangeValues = { dueDt?: string; delayReasonCd?: string; canceled?: boolean; lines?: { lineSn: number; orderQty?: number; canceledQty?: number; unitPriceAmt?: number }[] };
export type OrderChange = {
  purchaseOrderChangeId: number; purchaseOrderNo: string; supplierNm: string; changeSn: number; changeStatusCd: string; purchaseOrderChangeReasonCd: string; changeReasonCn: string; requestedBySideCd: string;
  before?: Opt<ChangeValues>; after?: Opt<ChangeValues>; amountChangeAmt?: Opt<number>; requestedByAdminNm: string; requestReceivedAt: string; supplierAgreedAt?: Opt<string>; approvedByAdminNm?: Opt<string>;
  approvedAt?: Opt<string>; appliedAt?: Opt<string>; rejectionReasonCn?: Opt<string>; documentVer?: Opt<number>; actions: Actions; /** 발주의 통화. 없으면 원화 */ currencyCd?: Opt<string>;
};
export type OrderReceipt = { receiptNo: string; arrivedAt?: Opt<string>; workStatusCd: string; receivedQty?: Opt<number>; receiptCertificateIssuedAt?: Opt<string>; inspectionNotifiedAt?: Opt<string> };
export type OrderDetail = {
  purchaseOrderNo: string; purchaseOrderStatusCd: string; supplierVendorId: number; supplierNm: string; styleId?: Opt<number>; styleNo?: Opt<string>; styleNm?: Opt<string>; productionMethodCd: string; supplierStyleNo?: Opt<string>;
  manufacturingCountryCd: string; paymentTermCd: string; paymentDayCnt: number; dueDt: string; deliveryWarehouseId: number; deliveryWarehouseNm: string; subcontractActAppliedYn: string; plannedTotalAmt: number;
  /** 없으면 원화 */ currencyCd?: Opt<string>; incotermsCd?: Opt<string>; productionPlanId?: Opt<number>; /** 1단위당 원화. 확정 전에는 어림값 */ planExchangeRateVal?: Opt<number>; planRateBaseDt?: Opt<string>; plannedTotalKrwAmt?: Opt<number>;
  writtenByAdminNm: string; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; confirmedAt?: Opt<string>; canceledAt?: Opt<string>; cancelReasonCn?: Opt<string>; rowVer: number; createdAt: string;
  lines: OrderLine[]; documents: OrderDocument[]; changes: OrderChange[]; receipts: OrderReceipt[]; statusHistory: StatusHist[]; overdue: boolean; returnedReasonCn?: Opt<string>; actions: Actions;
};
export type OrderStyle = { styleNo: string; styleNm: string; manufacturingCountry?: Opt<string[]>; skus: { skuId: number; skuNo: string; sizeCd: string; colorCd: string; colorNm: string }[] };

export type TermsForm = {
  inspectionMethodCn: Opt<string>; paymentMethodCn: Opt<string>; deductions: Deduction[]; priceLinkageCd: Opt<string>; priceLinkageReasonCn: Opt<string>; priceLinkage: Opt<Record<string, unknown>>;
  issueMethodCd: Opt<string>; signMethodCd: Opt<string>;
};
/** 꺼 둔 값(발주 종류, 선급)은 보내지 않는다. 보내면 400 PURCHASE_ORDER_NOT_OPENED */
export type OrderForm = {
  supplierVendorId: number; styleNo: string; productionMethodCd: string; manufacturingCountryCd: string; supplierStyleNo: Opt<string>; dueDt: string; deliveryWarehouseId: number; paymentTermCd: string; paymentDayCnt: number;
  lines: { skuId: number; supplierItemNo: Opt<string>; orderQty: number; unitPriceAmt: number }[]; terms: TermsForm;
  /** 외화 거래이거나 생산 계획을 붙일 때만 보낸다. 비우면 서버가 협력사의 통화와 인도 조건을 쓴다 */ currencyCd?: string; incotermsCd?: string; productionPlanId?: number;
};
export type ChangeForm = {
  reasonCd: string; reasonCn: string; requestedBySideCd: string; requestReceivedAt: string; dueDt: Opt<string>; delayReasonCd: Opt<string>;
  lines: { lineSn: number; orderQty?: number; cancelQty?: number; unitPriceAmt?: number }[];
};

export const ORDER_KEYS = ["orderNo", "styleNo", "supplierId", "status", "dueFrom", "dueTo", "waitingForMe", "overdue", "unissued", "page", "size"] as const;

const PO = "/api/admin/purchase-orders", CH = "/api/admin/purchase-order-changes";
const at = (no: string, rest = "") => `${PO}/${encodeURIComponent(no)}${rest}`;
const send = <T>(path: string, body?: unknown, method = "POST"): Promise<T> => adminCall(path, { method, ...(body === undefined ? {} : { body: JSON.stringify(body) }) });
const upload = <T>(path: string, file: File): Promise<T> => {
  const f = new FormData();
  f.append("file", file);
  return adminCall(path, { method: "POST", body: f });
};

export const fetchOrders = (q: URLSearchParams): Promise<OrderPage> => adminCall(`${PO}?${q}`);
export const fetchPurchaseOrder = (no: string): Promise<OrderDetail> => adminCall(at(no));
export const fetchOrderStyle = (styleNo: string): Promise<OrderStyle> => adminCall(`${PO}/styles/${encodeURIComponent(styleNo)}`);
export const createOrder = (b: OrderForm) => send<OrderDetail>(PO, b);
export const editOrder = (no: string, rowVer: number, order: OrderForm) => send<OrderDetail>(at(no), { rowVer, order }, "PUT");
export const uploadOrderDocument = (no: string, file: File) => upload<OrderDetail>(at(no, "/document"), file);
export const downloadOrderDocument = (no: string, ver: number) => adminDownload(at(no, `/documents/${ver}/file`));
export const orderStep = (no: string, step: "submit" | "withdraw" | "send-back" | "confirm" | "cancel", b: { rowVer: number; reason?: string }) => send<OrderDetail>(at(no, `/${step}`), b);
export const signDocument = (no: string, ver: number, b: { companySignedAt: Opt<string>; supplierSignedAt: Opt<string>; supplierReceivedAt: Opt<string>; reason: Opt<string> }) => send<OrderDetail>(at(no, `/documents/${ver}/sign`), b);

export const fetchChanges = (view: string): Promise<OrderChange[]> => adminCall(`${CH}?view=${view}`);
export const createChange = (no: string, b: ChangeForm) => send<OrderDetail>(at(no, "/changes"), b);
/** 바꿀 것만 보낸다 (변경 내용 또는 새 판의 조건) */
export const editChange = (id: number, b: { change?: ChangeForm; terms?: TermsForm }) => send<OrderDetail>(`${CH}/${id}`, b, "PUT");
export const uploadChangeDocument = (id: number, file: File) => upload<OrderDetail>(`${CH}/${id}/document`, file);
export const agreeChange = (id: number, agreedAt: string) => send<OrderDetail>(`${CH}/${id}/agree`, { agreedAt });
/** 결재와 반영을 한 번에 */
export const approveChange = (id: number) => send<OrderDetail>(`${CH}/${id}/approve`);
export const rejectChange = (id: number, reason: string) => send<OrderDetail>(`${CH}/${id}/reject`, { reason });

export const useOrderAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["purchaseOrder", "purchaseOrders", "purchaseOrderChanges", "supplier"], fn, onDone);

/** 까닭마다 바꿀 수 있는 것 (계약의 표). 화면은 칸을 보이고 감추는 데만 쓰고 판정은 서버 */
export const CHANGE_FIELDS: Record<string, readonly ("orderQty" | "cancelQty" | "unitPriceAmt" | "dueDt")[]> = {
  QTY_CHANGE: ["orderQty"], OVER_DELIVERY_ACCEPTED: ["orderQty"], REMAINDER_CANCELED: ["cancelQty"], DUE_CHANGE: ["dueDt"], PRICE_CHANGE: ["unitPriceAmt"], COST_ADJUSTMENT_REQUEST: ["unitPriceAmt"],
  ORDER_CANCEL: [], OTHER: ["orderQty", "unitPriceAmt", "dueDt"],
};

export const lineName = (l: { colorNm: string; sizeCd: string }) => `${l.colorNm} / ${l.sizeCd}`;
