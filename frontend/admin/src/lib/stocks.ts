import { adminCall, adminDownload } from "./api";
import type { Row } from "./orders";

// 관리자 재고 API (관리자 05, 조회 구현 IM-504~IM-509·선택 목록 IM-583 A, 예외 처리 IM-300~IM-311). 개인정보가 없어 열람 사유 머리글이 없다.

export type StockPage = { page: number; size: number; totalCnt: number; totals: Row; items: Row[] };

export type StockDetail = { stock: Row; ledger: Row[]; commitments: Row[]; transfers: Row[]; exceptions: Row[]; otherWarehouses: Row[] };

export type More = { items: Row[]; nextBefore: number | null };

export type StockOptions = { brands: Row[]; seasons: Row[]; categories: Row[]; stocktakeApprovalQty: number };

/** 목록 검색 조건 (주소 ?… 와 같은 이름) */
export const STOCK_KEYS = [
  "warehouseId", "brandId", "seasonId", "category", "styleNo", "skuNo", "barcode", "saleStatus", "grade", "composition",
  "soldOut", "availableZero", "manualSafety", "inspectionPending", "defective", "hold", "openException", "sort", "page", "size",
] as const;

export function fetchStocks(params: URLSearchParams): Promise<StockPage> {
  return adminCall(`/api/admin/stocks?${params}`);
}

export function fetchStockOptions(): Promise<StockOptions> {
  return adminCall("/api/admin/stocks/options");
}

export function exportStocks(params: URLSearchParams): Promise<string> {
  const p = new URLSearchParams(params);
  p.delete("page");
  p.delete("size");
  return adminDownload(`/api/admin/stocks/export?${p}`);
}

export function fetchStock(id: string): Promise<StockDetail> {
  return adminCall(`/api/admin/stocks/${encodeURIComponent(id)}`);
}

export function fetchLedger(id: string, from: string, to: string, before: number | null): Promise<More> {
  return adminCall(`/api/admin/stocks/${encodeURIComponent(id)}/ledger?${query({ from, to, before })}`);
}

export function fetchCommitments(id: string | number, status: string, before: number | null): Promise<More> {
  return adminCall(`/api/admin/stocks/${encodeURIComponent(String(id))}/commitments?${query({ status, before })}`);
}

/** 재고 예외 (대상 상품·지금 수량 포함, IM-584 A) */
export type StockException = {
  stockExceptionId: number;
  stockExceptionTypeCd: string;
  stockId: number | null;
  inboundPlanId: number | null;
  warehouseId: number | null;
  stockExceptionStatusCd: string;
  /** 피킹 결품을 등록할 때 이미 뺀 수량. 없으면 0 (STB-121) */
  pickShortageQty?: number;
  detectedAt: string;
  firstReconciliationRunId: number | null;
  lastReconciliationRunId: number | null;
  reconciliationBucketCd: string | null;
  reconciliationDt: string | null;
  firstBookQty: number | null;
  firstComparedQty: number | null;
  firstDifferenceQty: number | null;
  lastBookQty: number | null;
  lastComparedQty: number | null;
  lastDifferenceQty: number | null;
  processedByAdminUserId: number | null;
  processedAt: string | null;
  handlingCn: string | null;
  rowVer: number;
  outdated: boolean | null;
  targetStockId: number | null;
  warehouseNm: string | null;
  skuId: number | null;
  skuNo: string | null;
  styleNo: string | null;
  styleNm: string | null;
  colorDisplayNm: string | null;
  sizeCd: string | null;
  normalQty: number | null;
  defectiveQty: number | null;
  reservedQty: number | null;
  allocatedQty: number | null;
};

export const EXCEPTION_KEYS = ["type", "status", "warehouseId", "from", "to"] as const;

/** 화면의 날짜(끝 날짜 포함)를 서버의 일시 범위(끝 미포함)로, 상태 ALL은 조건 없음으로 */
export function fetchStockExceptions(p: URLSearchParams): Promise<StockException[]> {
  const to = p.get("to");
  const next = to ? new Date(`${to}T00:00:00`) : null;
  next?.setDate(next.getDate() + 1);
  return adminCall(
    `/api/admin/stock-exceptions?${query({
      type: p.get("type"),
      status: p.get("status") === "ALL" ? null : p.get("status"),
      warehouseId: p.get("warehouseId"),
      from: p.get("from") ? `${p.get("from")}T00:00:00` : null,
      to: next ? `${next.toLocaleDateString("sv-SE")}T00:00:00` : null,
    })}`,
  );
}

export function fetchStockException(id: string): Promise<StockException> {
  return adminCall(`/api/admin/stock-exceptions/${encodeURIComponent(id)}`);
}

export function registerDiscovery(stockId: number, warehouseId: number, handlingCn: string): Promise<StockException> {
  return adminCall("/api/admin/stock-exceptions", { method: "POST", body: JSON.stringify({ stockId, warehouseId, handlingCn }) });
}

export type AdjustInput = {
  normalDelta: number;
  defectiveDelta: number;
  reasonCd: string;
  expectedNormalQty: number;
  expectedDefectiveQty: number;
  noteCn: string;
  requestedByAdminUserId: number | null;
};

export function adjustStock(id: number, input: AdjustInput): Promise<{ exception: StockException; stockLedgerId: number; approved: boolean }> {
  return adminCall(`/api/admin/stock-exceptions/${id}/stocktake-adjustment`, { method: "POST", body: JSON.stringify(input) });
}

export function correctCommitment(
  id: number,
  input: { stockCommitmentId: number; noteCn: string; requestedByAdminUserId: number | null },
): Promise<{ exception: StockException; bucketQtyReducedYn: string; exceptionClosed: boolean }> {
  return adminCall(`/api/admin/stock-exceptions/${id}/commitment-correction`, { method: "POST", body: JSON.stringify(input) });
}

export function closeException(id: number, kind: "no-adjustment" | "resolve", handlingCn: string, rowVer: number): Promise<StockException> {
  return adminCall(`/api/admin/stock-exceptions/${id}/${kind}`, { method: "POST", body: JSON.stringify({ handlingCn, rowVer }) });
}

/** 다시 찾아도 없는 피킹 결품을 닫는다. 재고는 바뀌지 않는다 (STB-121) */
export function closePickShortage(id: number, b: { locations: string[]; handlingCn: string; rowVer: number }): Promise<StockException> {
  return adminCall(`/api/admin/stock-exceptions/${id}/pick-shortage-close`, { method: "POST", body: JSON.stringify(b) });
}

export type ReconRun = {
  reconciliationRunId: number;
  reconciliationTypeCd: string;
  reconciliationDt: string;
  reconciliationRunStatusCd: string;
  runOutcomeCd: string | null;
  startedAt: string;
  endedAt: string | null;
  actualComparisonCnt: number | null;
  differenceCnt: number | null;
  newExceptionCnt: number | null;
  totalAbsDifferenceQty: number | null;
  failureReasonCd: string | null;
  failureCn: string | null;
};

export const RECON_KEYS = ["type", "from", "to"] as const;

export function fetchReconRuns(p: URLSearchParams): Promise<ReconRun[]> {
  return adminCall(`/api/admin/stock-reconciliation-runs?${p}`);
}

/** 승인할 때 고르는 요청 관리자 목록 (사용 중 관리자, (SYS_ADMIN_USER, READ) 필요) */
export function fetchActiveAdmins(): Promise<{ adminUserId: number; loginId: string; adminNm: string }[]> {
  return adminCall("/api/admin/admin-users?status=ACTIVE&limit=100");
}

/** 유형별로 할 수 있는 종결: 대사·현장 발견은 조정 없음, 감시 신호는 처리 완료 (서버 StockExceptionService와 같음) */
export function closeKind(typeCd: string): "no-adjustment" | "resolve" {
  return typeCd === "FIELD_DISCOVERY" || typeCd.startsWith("INTERNAL_RECON") || typeCd === "INV_WMS_RECONCILIATION" ? "no-adjustment" : "resolve";
}

/** "+3" / "-1" / "0" */
export function signed(n: unknown): string {
  return typeof n !== "number" ? "-" : n > 0 ? `+${n.toLocaleString("ko-KR")}` : n.toLocaleString("ko-KR");
}

function query(o: Record<string, string | number | null | undefined>): URLSearchParams {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(o)) if (v !== null && v !== undefined && v !== "") p.set(k, String(v));
  return p;
}
