import { adminCall } from "./api";
import { useSafeAction } from "./useSafeAction";

// 운영자재: 박스, 테이프, 수선 부자재 (4차, 30번, IM-1597 A, 태그 트리 관리자화면_4차확장/03 4-7. 서버 AdminSupplyController, 메뉴 INV_STOCK).
type Opt<T> = T | null;
export type SupplyStock = {
  supplyStockId: number; warehouseId: number; warehouseNm: string; supplyItemId: number; supplyItemCd: string; supplyItemNm: string; supplyItemTypeCd: string; stockUnitCd: string; boxSizeCd?: Opt<string>; useYn: string; normalQty: number;
  /** 사기로 하고 아직 오지 않은 수량. 부족 판단은 이것까지 더해 서버가 한다 */ incomingQty: number; reorderPointQty?: Opt<number>; orderLotQty?: Opt<number>; warehouseLocationId?: Opt<number>; locationCd?: Opt<string>; lastUsedAt?: Opt<string>; lastCountedAt?: Opt<string>; rowVer: number; lowYn: string;
};
export type SupplyLedger = {
  supplyLedgerId: number; supplyLedgerReasonCd: string; businessDt: string; normalDeltaQty: number; adjustmentDetailReasonCd?: Opt<string>; reasonNoteCn?: Opt<string>; reversedSupplyLedgerId?: Opt<number>; stockTransferNo?: Opt<string>;
  requestedByAdminUserId?: Opt<number>; approvedByAdminUserId?: Opt<number>; createdByTypeCd: string; createdBy: string; createdAt: string; correctableYn: string;
};
export type SupplyItem = {
  supplyItemId: number; supplyItemCd: string; supplyItemNm: string; supplyItemTypeCd: string; stockUnitCd: string; inboundPackQty?: Opt<number>; boxSizeCd?: Opt<string>; defaultVendorId?: Opt<number>; defaultVendorNm?: Opt<string>; useYn: string;
  useStatusChangedAt?: Opt<string>; itemStopReasonCd?: Opt<string>; itemStopReasonCn?: Opt<string>; totalQty: number; rowVer: number;
};
export type SupplySettings = { rowVer: number; reorderPointQty: Opt<number>; orderLotQty: Opt<number>; warehouseLocationId: Opt<number> };
export type SupplyCount = { seenQty: number; countedQty: number; reasonCd: Opt<string>; note: string; requestedByAdminUserId: Opt<number> };

const S = "/api/admin/supply-stocks", I = "/api/admin/supply-items";
const send = <T>(path: string, body: unknown, method = "POST"): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });

export const fetchSupplyStocks = (type: string, lowOnly: boolean): Promise<SupplyStock[]> => adminCall(`${S}?${new URLSearchParams({ ...(type ? { type } : {}), ...(lowOnly ? { lowOnly: "true" } : {}) })}`);
export const fetchSupplyLedgers = (id: number, before?: number): Promise<SupplyLedger[]> => adminCall(`${S}/${id}/ledgers${before ? `?before=${before}` : ""}`);
export const openSupplyStock = (b: { warehouseId: number; supplyItemId: number; openingQty: number; businessDt: string; reorderPointQty: Opt<number>; orderLotQty: Opt<number>; warehouseLocationId: null }) => send<unknown>(S, b);
export const saveSupplySettings = (id: number, b: SupplySettings) => send<void>(`${S}/${id}`, b, "PUT");
export const countSupply = (id: number, b: SupplyCount) => send<{ diff: number; approved: boolean }>(`${S}/${id}/count`, b);
export const correctSupplyLedger = (id: number, ledgerId: number, qty: number, reason: string) => send<unknown>(`${S}/${id}/ledgers/${ledgerId}/correction`, { qty, reason });

export const fetchSupplyItems = (type: string, useYn: string, q: string): Promise<SupplyItem[]> => adminCall(`${I}?${new URLSearchParams({ ...(type ? { type } : {}), ...(useYn ? { useYn } : {}), ...(q ? { q } : {}) })}`);
export const createSupplyItem = (b: { supplyItemNm: string; supplyItemTypeCd: string; stockUnitCd: string; inboundPackQty: Opt<number>; boxSizeCd: Opt<string>; defaultVendorId: Opt<number> }) => send<SupplyItem>(I, b);
export const editSupplyItem = (id: number, b: { rowVer: number; supplyItemNm: string; inboundPackQty: Opt<number>; defaultVendorId: Opt<number> }) => send<SupplyItem>(`${I}/${id}`, b, "PUT");
export const startSupplyItem = (id: number, rowVer: number) => send<SupplyItem>(`${I}/${id}/start`, { rowVer });
export const stopSupplyItem = (id: number, b: { rowVer: number; reasonCd: string; reason: Opt<string> }) => send<SupplyItem>(`${I}/${id}/stop`, b);

// 구매 입고 (AdminSupplyPurchaseController). 받은 수량은 화면에서 본 값과 함께 보내 두 번 적히지 않게 한다
export type SupplyPurchase = {
  inboundPlanId: number; supplyStockId: number; warehouseId: number; warehouseNm: string; supplyItemId: number; supplyItemCd: string; supplyItemNm: string; stockUnitCd: string; statusCd: string; closeReasonCd?: Opt<string>; plannedDt: string; initialPlannedDt: string; delayReasonCd?: Opt<string>;
  plannedQty: number; receivedQty: number; unreceivedCanceledQty?: Opt<number>; lastReceivedAt?: Opt<string>; closedAt?: Opt<string>; rowVer: number; plannedBy: string; plannedAt: string;
};
export type SupplyReceipt = { receiptId: number; receiptNo: string; arrivedAt: string; incomingWaybillNo?: Opt<string>; originalReceiptId?: Opt<number>; receivedQty: number; /** DB가 참·거짓을 숫자로 줄 수 있다 */ correctable: boolean | number; receivedBy: string; recordedAt: string };
export type SupplyPurchaseDetail = SupplyPurchase & { receipts: SupplyReceipt[] };
const P = "/api/admin/supply-purchases", T = "/api/admin/supply-transfers";
export const fetchSupplyPurchases = (openOnly: boolean): Promise<SupplyPurchase[]> => adminCall(`${P}?openOnly=${openOnly}`);
export const fetchSupplyPurchase = (id: number): Promise<SupplyPurchaseDetail> => adminCall(`${P}/${id}`);
export const planSupplyPurchase = (stockId: number, b: { qty: number; plannedDt: string }) => send<SupplyPurchaseDetail>(`${S}/${stockId}/purchases`, b);
export const changeSupplyPurchase = (id: number, b: { rowVer: number; plannedQty: number; plannedDt: string; delayReasonCd: Opt<string> }) => send<SupplyPurchaseDetail>(`${P}/${id}`, b, "PUT");
export const receiveSupplyPurchase = (id: number, b: { seenReceivedQty: number; qty: number; arrivedAt: string; incomingWaybillNo: Opt<string> }) => send<SupplyPurchaseDetail>(`${P}/${id}/receipts`, b);
export const correctSupplyReceipt = (id: number, receiptId: number, qty: number, reason: string) => send<SupplyPurchaseDetail>(`${P}/${id}/receipts/${receiptId}/correction`, { qty, reason });
export const stopSupplyPurchase = (id: number, b: { rowVer: number; reason: string }) => send<SupplyPurchaseDetail>(`${P}/${id}/stop`, b);

// 창고 이동 (AdminSupplyTransferController, IC-603 A). 보내기와 취소는 보내는 창고, 받기·정정·분실은 받는 창고 담당이 한다
export type SupplyTransfer = {
  stockTransferNo: string; fromSupplyStockId: number; toSupplyStockId: number; fromWarehouseId: number; fromWarehouseNm: string; toWarehouseId: number; toWarehouseNm: string; supplyItemId: number; supplyItemCd: string; supplyItemNm: string; stockUnitCd: string;
  sentAt: string; sentBy: string; reasonNoteCn?: Opt<string>; sentQty: number; canceledYn: string; /** 분실로 정리한 수량까지 들어 있다 */ receivedQty: number; lostQty: number; inTransitQty: number; statusCd: string;
};
export type SupplyTransferLine = {
  supplyLedgerId: number; warehouseId: number; supplyLedgerReasonCd: string; adjustmentDetailReasonCd?: Opt<string>; businessDt: string; normalDeltaQty: number; reasonNoteCn?: Opt<string>; reversedSupplyLedgerId?: Opt<number>;
  requestedByAdminUserId?: Opt<number>; approvedByAdminUserId?: Opt<number>; createdBy: string; createdAt: string; correctableYn: string;
};
export type SupplyTransferDetail = SupplyTransfer & { lines: SupplyTransferLine[] };
const at = (no: string, rest = "") => `${T}/${encodeURIComponent(no)}${rest}`;
const keyed = <R>(path: string, body: unknown, key: string): Promise<R> => adminCall(path, { method: "POST", body: JSON.stringify(body), headers: { "Idempotency-Key": key } });
export const fetchSupplyTransfers = (openOnly: boolean): Promise<SupplyTransfer[]> => adminCall(`${T}?openOnly=${openOnly}`);
export const fetchSupplyTransfer = (no: string): Promise<SupplyTransferDetail> => adminCall(at(no));
export const sendSupply = (b: { fromSupplyStockId: number; toWarehouseId: number; qty: number; seenQty: number; note: Opt<string> }) => send<SupplyTransferDetail>(T, b);
export const receiveSupply = (no: string, b: { qty: number; note: Opt<string> }, key: string) => keyed<SupplyTransferDetail>(at(no, "/arrivals"), b, key);
export const correctSupplyArrival = (no: string, ledgerId: number, qty: number, reason: string) => send<SupplyTransferDetail>(at(no, `/arrivals/${ledgerId}/correction`), { qty, reason });
export const settleSupplyLoss = (no: string, b: { inTransitQty: number; reason: string; requestedByAdminUserId: Opt<number> }, key: string) => keyed<SupplyTransferDetail>(at(no, "/loss"), b, key);
export const cancelSupplyTransfer = (no: string, reason: string) => send<SupplyTransferDetail>(at(no, "/cancel"), { reason });

/** 폐기. 승인 권한이 있는 사람이 요청한 관리자를 골라 확인서와 함께 넣는다 */
export const disposeSupply = (id: number, b: { seenQty: number; qty: number; reason: string; requestedByAdminUserId: number }, evidence: File) => {
  const f = new FormData();
  f.append("disposal", new Blob([JSON.stringify(b)], { type: "application/json" }));
  f.append("evidence", evidence);
  return adminCall<{ disposalNo: string; leftQty: number }>(`${S}/${id}/disposal`, { method: "POST", body: f });
};

export const useSupplyAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["supplyStocks", "supplyLedgers", "supplyItems", "supplyPurchases", "supplyPurchase", "supplyTransfers", "supplyTransfer"], fn, onDone);
