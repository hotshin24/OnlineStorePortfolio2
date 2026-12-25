import { adminCall, adminDownload } from "./api";
import type { Row } from "./orders";
import type { Actions } from "./purchaseOrders";
import { fetchStocks } from "./stocks";
import { useSafeAction } from "./useSafeAction";

// 입고·검수 관리자 API (4차, 30번. 계약 4차핵심_API계약_19번.md, 서버 AdminReceiptController). 메뉴 SCM_WAREHOUSE_WORK, 담당 창고만.
// 남은 검수 수량, 통지 기한, 할 수 있는 일은 서버 값만 쓴다. 값이 없는 칸은 응답에서 빠질 수 있다.

type Opt<T> = T | null;
export type ExpectedPlan = {
  inboundPlanId: number; plannedDt: string; plannedQty: number; receivedQty: number; remainingQty: number; warehouseId: number; skuNo: string; sizeCd: string; colorNm: string; styleNo: string; styleNm: string;
  purchaseOrderNo: string; supplierVendorId: number; supplierNm: string; subcontractActAppliedYn: string; vendorReturnNo?: Opt<string>; overdue: boolean;
};
export type ReceiptRow = {
  receiptNo: string; warehouseId: number; warehouseNm: string; workStatusCd: string; expectedArrivalDt?: Opt<string>; arrivedAt?: Opt<string>; responsibleAdminNm?: Opt<string>; uninspectedQty: number; plannedQty: number;
  countedQty: number; pendingQty: number; supplierNm?: Opt<string>;
};
export type ReceiptPage = { page: number; size: number; totalCnt: number; items: ReceiptRow[] };
export type ReceiptLine = {
  receiptLineId: number; receiptLineHandlingCd: string; skuId: number; skuNo: string; sizeCd: string; colorNm: string; styleNo: string; styleNm: string; inboundPlanId?: Opt<number>; plannedQty?: Opt<number>; countedQty: number;
  receivedQty: number; decidedAt?: Opt<string>; decidedByAdminNm?: Opt<string>; purchaseOrderNo?: Opt<string>; currentReceivedQty?: Opt<number>; normalQty?: Opt<number>; defectiveQty?: Opt<number>; uninspectedQty?: Opt<number>; actions?: Actions;
};
export type InspectionRow = { inspectionNo: string; workStatusCd: string; originalReceiptInspectionId?: Opt<number>; completedAt?: Opt<string>; normalQty: number; defectiveQty: number };
export type DeliveryReceipt = {
  deliveryReceiptId: number; purchaseOrderNo: string; skuNo: string; subcontractActAppliedYn: string; receivedAt: string; receivedQty: number; receiptCertificateIssuedAt?: Opt<string>; hasCertificate: number | boolean;
  inspectionPassedQty?: Opt<number>; inspectionFailedQty?: Opt<number>; inspectionCompletedDt?: Opt<string>; inspectionNotifiedAt?: Opt<string>; hasNotice: number | boolean;
};
export type ReceiptDetail = {
  receiptNo: string; warehouseNm: string; workStatusCd: string; originalReceiptId?: Opt<number>; incomingWaybillNo?: Opt<string>; expectedArrivalDt?: Opt<string>; arrivedAt?: Opt<string>; arrivedBoxCnt?: Opt<number>; targetAt?: Opt<string>;
  responsibleAdminNm?: Opt<string>; completedAt?: Opt<string>; canceledAt?: Opt<string>; cancelReasonCn?: Opt<string>; rowVer: number; lines: ReceiptLine[]; corrections: { receiptNo: string; completedAt?: Opt<string> }[];
  inspections: InspectionRow[]; deliveryReceipts: DeliveryReceipt[]; certificateRequired: boolean; noticeDueAt?: Opt<string>; noticeOverdue?: boolean; actions: Actions; applied?: boolean;
};
export type InspectionLine = {
  receiptInspectionLineId: number; inboundPlanId: number; skuNo: string; sizeCd: string; stockLotNo: string; manufacturedYm?: Opt<string>; inspectedQty: number; normalQty: number; defectiveQty: number;
  defectReason?: Opt<Record<string, number>>; defectPhotoCnt: number; reversedReceiptInspectionLineId?: Opt<number>;
};
export type InspectionDetail = {
  inspectionNo: string; receiptNo: string; arrivedAt: string; workStatusCd: string; originalReceiptInspectionId?: Opt<number>; targetAt?: Opt<string>; responsibleAdminNm?: Opt<string>; startedAt?: Opt<string>; completedAt?: Opt<string>;
  canceledAt?: Opt<string>; cancelReasonCn?: Opt<string>; rowVer: number; lines: InspectionLine[]; targets: ReceiptLine[]; actions: Actions; applied?: boolean;
};
export type CheckedLine = { inboundPlanId: number; manufacturedYm: Opt<string>; normalQty: number; defectiveQty: number; defectReasons: Record<string, number> };

export const RECEIPT_KEYS = ["receiptNo", "orderNo", "warehouseId", "stage", "pendingOnly", "noticeSoon", "page", "size"] as const;

const R = "/api/admin/receipts", I = "/api/admin/receipt-inspections";
const at = (no: string, rest = "") => `${R}/${encodeURIComponent(no)}${rest}`;
const ins = (no: string, rest = "") => `${I}/${encodeURIComponent(no)}${rest}`;
const send = <T>(path: string, body: unknown, method = "POST"): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });
const form = (name: string, file?: Opt<File>, extra: Record<string, string> = {}) => {
  const f = new FormData();
  if (file) f.append(name, file);
  for (const [k, v] of Object.entries(extra)) f.append(k, v);
  return f;
};

export const fetchExpected = (orderNo = ""): Promise<ExpectedPlan[]> => adminCall(`${R}/expected${orderNo ? `?orderNo=${encodeURIComponent(orderNo)}` : ""}`);
export const fetchReceipts = (q: URLSearchParams): Promise<ReceiptPage> => adminCall(`${R}?${q}`);
export const fetchReceipt = (no: string): Promise<ReceiptDetail> => adminCall(at(no));
export const createReceipt = (b: { warehouseId: number; inboundPlanIds: number[]; expectedArrivalDt: Opt<string>; targetAt: null; responsibleAdminUserId: null }) => send<ReceiptDetail>(R, b);
export const arriveReceipt = (no: string, b: { rowVer: number; arrivedAt: string; arrivedBoxCnt: Opt<number>; incomingWaybillNo: Opt<string> }) => send<ReceiptDetail>(at(no, "/arrive"), b);
export const countReceipt = (no: string, b: { rowVer: number; lines: { receiptLineId: number; countedQty: number }[]; extras: { skuId: number; countedQty: number }[] }) => send<ReceiptDetail>(at(no, "/count"), b, "PUT");
export const cancelReceipt = (no: string, b: { rowVer: number; reason: string }) => send<ReceiptDetail>(at(no, "/cancel"), b);
export const completeReceipt = (no: string, rowVer: number, issuedAt: Opt<string>, file: Opt<File>): Promise<ReceiptDetail> => {
  const q = new URLSearchParams({ rowVer: String(rowVer), ...(issuedAt ? { certificateIssuedAt: issuedAt } : {}) });
  // 증명서가 없을 때 빈 multipart를 보내면 서버가 본문을 읽지 못하므로 아예 본문 없이 보낸다
  return adminCall(at(no, `/complete?${q}`), { method: "POST", ...(file ? { body: form("certificate", file) } : {}) });
};
export const decideLine = (lineId: number, accept: boolean) => send<{ receiptNo: string; createdReceiptNo?: Opt<string> }>(`/api/admin/receipt-lines/${lineId}/decide`, { accept });
export const correctReceipt = (no: string, b: { reason: string; lines: { inboundPlanId: number; receivedQty: number }[] }) => send<ReceiptDetail>(at(no, "/correct"), b);
export const notifyInspection = (no: string, notifiedAt: string, file: File): Promise<ReceiptDetail> => adminCall(at(no, `/inspection-notice?notifiedAt=${encodeURIComponent(notifiedAt)}`), { method: "POST", body: form("file", file) });
export const downloadReceiptFile = (no: string, kind: "certificate" | "inspection-notice") => adminDownload(at(no, `/${kind}`));

export const startInspection = (no: string) => send<InspectionDetail>(at(no, "/inspections"), { targetAt: null, responsibleAdminUserId: null });
export const fetchInspection = (no: string): Promise<InspectionDetail> => adminCall(ins(no));
export const saveInspection = (no: string, b: { rowVer: number; lines: CheckedLine[] }) => send<InspectionDetail>(ins(no), b, "PUT");
export const addDefectPhoto = (no: string, lineId: number, reason: string, file: File): Promise<InspectionDetail> => adminCall(ins(no, `/lines/${lineId}/photos${reason ? `?defectReasonCd=${reason}` : ""}`), { method: "POST", body: form("file", file) });
export const defectPhotoUrl = (no: string, lineId: number, n: number) => ins(no, `/lines/${lineId}/photos/${n}`);
export const completeInspection = (no: string, rowVer: number) => send<InspectionDetail>(ins(no, "/complete"), { rowVer });
export const cancelInspection = (no: string, b: { rowVer: number; reason: string }) => send<InspectionDetail>(ins(no, "/cancel"), b);
export const correctInspection = (no: string, b: { reason: string; lines: { receiptInspectionLineId: number; normalQty: number; defectiveQty: number; defectReasons: Record<string, number> }[] }) => send<InspectionDetail>(ins(no, "/correct"), b);

export const useReceiptAction = <V, X = unknown>(fn: (v: V) => Promise<X>, onDone: (r: X) => void) => useSafeAction(["receipt", "receipts", "receiptsExpected", "inspection", "purchaseOrder", "stocks", "stock"], fn, onDone);

export type FoundSku = { skuId: number; skuNo: string; styleNo: string; name: string };
/** 바코드, SKU 코드, 품번 차례로 상품 찾기. 재고 목록 API를 쓴다 (재고 조회 권한). 둘 이상이면 담당자가 고른다 (IM-1409 A) */
export async function findSkus(code: string): Promise<FoundSku[]> {
  for (const key of ["barcode", "skuNo", "styleNo"]) {
    const p = await fetchStocks(new URLSearchParams({ [key]: code, size: "100" }));
    const found = new Map(p.items.map((r: Row) => [Number(r.SKU_ID), { skuId: Number(r.SKU_ID), skuNo: String(r.SKU_NO), styleNo: String(r.STYLE_NO ?? ""), name: `${r.STYLE_NM ?? ""} ${r.COLOR_DISPLAY_NM ?? ""} / ${r.SIZE_CD ?? ""}`.trim() }]));
    if (found.size) return [...found.values()];
  }
  return [];
}
