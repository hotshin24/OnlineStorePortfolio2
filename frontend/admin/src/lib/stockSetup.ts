import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";
import type { CodeList } from "../config/codes";

// 관리자 11 창고·로케이션 · 기초 재고 · 재고 등급 기준 (API IM-619~IM-625, IM-632~IM-638, 화면 IM-658~IM-663).
// 응답 키는 camelCase. 변경 본문에 화면에서 본 수정 일시 expectUpdatedAt.

export type R = Record<string, unknown>;
export type RowError = { rowNo: number; message: string };
export type Page<T = R> = { page: number; size: number; totalCnt: number; items: T[] };

const toList = (x: string[][] | undefined): CodeList => (x ?? []).map(([c, n]) => [c, n] as const);

// ---------------------------------------------------------------- 창고·로케이션

export type WarehouseOptions = { usages: string[][]; stopReasons: string[][]; roles: string[][]; admins: { adminUserId: number; adminNm: string; loginId: string }[] };

export function useWarehouseOptions() {
  const q = useQuery({ queryKey: ["warehouseOptions"], queryFn: () => adminCall<WarehouseOptions>("/api/admin/warehouses/options"), staleTime: 60_000 });
  return {
    ...q,
    usages: toList(q.data?.usages),
    stopReasons: toList(q.data?.stopReasons),
    roles: toList(q.data?.roles),
    admins: (q.data?.admins ?? []).map((a) => [String(a.adminUserId), `${a.adminNm} (${a.loginId})`] as const) as CodeList,
  };
}

export const fetchWarehouses = () => adminCall<R[]>("/api/admin/warehouses");
export const fetchWarehouse = (id: string) => adminCall<R>(`/api/admin/warehouses/${id}`);
export const fetchLocations = (id: string, q: URLSearchParams) => adminCall<Page>(`/api/admin/warehouses/${id}/locations?${q}`);

const json = (method: string, body: unknown): RequestInit => ({ method, body: JSON.stringify(body) });

export const updateWarehouse = (id: string, body: R) => adminCall<R>(`/api/admin/warehouses/${id}`, json("PUT", body));
export const warehouseAct = (id: string, act: "stop" | "resume", expectUpdatedAt: unknown) =>
  adminCall<R>(`/api/admin/warehouses/${id}/${act}`, json("POST", { expectUpdatedAt: expectUpdatedAt ?? null }));
export const addLocation = (warehouseId: string, body: R) => adminCall<R>(`/api/admin/warehouses/${warehouseId}/locations`, json("POST", body));
export const changeUsage = (id: unknown, usage: string, expectUpdatedAt: unknown) =>
  adminCall<R>(`/api/admin/locations/${id}`, json("PUT", { locationUsageCd: usage, expectUpdatedAt: expectUpdatedAt ?? null }));
export const stopLocation = (id: unknown, reasonCd: string, reasonCn: string, expectUpdatedAt: unknown) =>
  adminCall<R>(`/api/admin/locations/${id}/stop`, json("POST", { locationStopReasonCd: reasonCd, locationStopReasonCn: reasonCn || null, expectUpdatedAt: expectUpdatedAt ?? null }));
export const resumeLocation = (id: unknown, expectUpdatedAt: unknown) =>
  adminCall<R>(`/api/admin/locations/${id}/resume`, json("POST", { expectUpdatedAt: expectUpdatedAt ?? null }));

// ---------------------------------------------------------------- 엑셀 (검사 → 저장, IM-660 A)

export type ExcelKind = { template: string; check: string; save: string; name: string };
export const LOCATION_EXCEL: ExcelKind = { name: "로케이션", template: "/api/admin/locations/excel-template", check: "/api/admin/locations/excel/check", save: "/api/admin/locations/excel" };
export const OPENING_EXCEL: ExcelKind = { name: "기초 재고", template: "/api/admin/opening-stocks/excel-template", check: "/api/admin/opening-stocks/excel/check", save: "/api/admin/opening-stocks/excel" };

export function uploadExcel<T>(path: string, file: File): Promise<T> {
  const f = new FormData();
  f.append("file", file);
  return adminCall<T>(path, { method: "POST", body: f });
}

// ---------------------------------------------------------------- 기초 재고

export const fetchTargets = (warehouseId: string, keyword: string) =>
  adminCall<R[]>(`/api/admin/opening-stocks/targets?${new URLSearchParams({ warehouseId, keyword })}`);
export const fetchOpenings = (q: URLSearchParams) => adminCall<Page>(`/api/admin/opening-stocks?${q}`);
export type OpeningItem = { skuId: number; normalQty: number; defectiveQty: number };
export type OpeningSaved = { savedCnt: number; zeroCnt: number; stockLedgerIds: number[] };
export const registerOpening = (body: { warehouseId: number; items: OpeningItem[]; businessDt: string; reasonNoteCn: string | null }) =>
  adminCall<OpeningSaved>("/api/admin/opening-stocks", json("POST", body));
export const correctOpening = (ledgerId: unknown, normalQty: number, defectiveQty: number, reasonNoteCn: string) =>
  adminCall<R>(`/api/admin/opening-stocks/${ledgerId}/correction`, json("POST", { normalQty, defectiveQty, reasonNoteCn }));
export const assignLocation = (stockId: unknown, warehouseLocationId: number | null, seenLocationId: unknown) =>
  adminCall<R>(`/api/admin/stocks/${stockId}/location`, json("PUT", { warehouseLocationId, seenLocationId: seenLocationId ?? null }));

// ---------------------------------------------------------------- 재고 등급 기준

export type GradeOptions = { codes: Record<string, string[][]>; reasons: string[][] };

export function useGradeOptions() {
  const q = useQuery({ queryKey: ["gradeOptions"], queryFn: () => adminCall<GradeOptions>("/api/admin/stock-grade-standards/options"), staleTime: 60_000 });
  return { ...q, code: (g: string) => toList(q.data?.codes[g]), reasons: toList(q.data?.reasons) };
}

export const fetchGrades = (q: URLSearchParams) => adminCall<R[]>(`/api/admin/stock-grade-standards?${q}`);
export const fetchGrade = (id: string) => adminCall<R>(`/api/admin/stock-grade-standards/${id}`);
export const previewGrade = (q: URLSearchParams) => adminCall<R>(`/api/admin/stock-grade-standards/preview?${q}`);
export const issueGrade = (body: R) => adminCall<R>("/api/admin/stock-grade-standards", json("POST", body));
export const cancelGrade = (id: unknown, reason: string) => adminCall<R>(`/api/admin/stock-grade-standards/${id}/cancel`, json("POST", { reason }));

export const VERSION: Record<string, string> = { CURRENT: "지금", SCHEDULED: "예약", ENDED: "끝남", CANCELED: "취소" };

/** 처리 뒤 다시 읽을 쿼리 */
export function useSetupRefresh() {
  const qc = useQueryClient();
  return (...keys: string[]) => keys.forEach((k) => void qc.invalidateQueries({ queryKey: [k] }));
}

export function txt(v: unknown): string {
  return v === null || v === undefined || v === "" ? "-" : String(v);
}

export function when(v: unknown): string {
  return typeof v === "string" ? v.slice(0, 16).replace("T", " ") : "-";
}

export function num(v: unknown): string {
  return typeof v === "number" ? v.toLocaleString() : txt(v);
}
