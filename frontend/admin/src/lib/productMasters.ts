import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";
import type { CodeList } from "../config/codes";

// 관리자 10 상품 마스터 (설계 관리자_상품마스터_화면.pdf ①~③, API IM-481~IM-489, 화면 IM-639~IM-644).
// 응답 키는 camelCase(서버 MasterRows.view). 값이 NULL인 칸은 응답에 없다. 모든 변경 본문에 화면에서 본 수정 일시 expectUpdatedAt (IM-483 A).

export type MRow = Record<string, unknown>;
export type Kind = "brands" | "seasons" | "categories" | "colors";

const BASE = "/api/admin/product-masters";

export type MasterOptions = {
  columns: Record<string, string>;
  codes: Record<string, [string, string][]>;
  admins: { ADMIN_USER_ID: number; ADMIN_NM: string }[];
  allBrandScope: boolean;
  scopeBrandIds: number[];
};

export function fetchMasterOptions(): Promise<MasterOptions> {
  return adminCall(`${BASE}/options`);
}

export function useMasterOptions() {
  return useQuery({ queryKey: ["masterOptions"], queryFn: fetchMasterOptions, staleTime: 60_000 });
}

/** "테이블.컬럼"에 연결된 코드 그룹 값 (IM-641 A) */
export function mcodes(o: MasterOptions | undefined, column: string, only?: string[]): CodeList {
  const g = o?.columns[column];
  const list = (g ? o?.codes[g] : undefined) ?? [];
  return list.filter(([c]) => !only || only.includes(c)).map(([c, n]) => [c, n] as const);
}

export function adminList(o: MasterOptions | undefined): CodeList {
  return (o?.admins ?? []).map((a) => [String(a.ADMIN_USER_ID), a.ADMIN_NM] as const);
}

export function fetchList(kind: Kind, q: URLSearchParams): Promise<MRow[]> {
  const s = q.toString();
  return adminCall(`${BASE}/${kind}${s ? `?${s}` : ""}`);
}

export function fetchOne(kind: Kind, id: number): Promise<MRow> {
  return adminCall(`${BASE}/${kind}/${id}`);
}

function send<T>(path: string, method: string, body: unknown): Promise<T> {
  return adminCall<T>(`${BASE}/${path}`, { method, body: JSON.stringify(body) });
}

export function createRow(kind: Kind, body: MRow): Promise<MRow> {
  return send(kind, "POST", { ...body, expectUpdatedAt: null });
}

export function updateRow(kind: Kind, row: MRow, body: MRow): Promise<MRow> {
  return send(`${kind}/${row[idKey(kind)]}`, "PUT", { ...body, expectUpdatedAt: row.updatedAt ?? null });
}

/** 상태 처리: stop·resume·status·plan-confirmation·review·approve·reject */
export function actRow(kind: Kind, row: MRow, action: string, body: MRow = {}): Promise<MRow | undefined> {
  return send(`${kind}/${row[idKey(kind)]}/${action}`, "POST", { ...body, expectUpdatedAt: row.updatedAt ?? null });
}

export function idKey(kind: Kind): string {
  return { brands: "brandId", seasons: "seasonId", categories: "categoryId", colors: "colorId" }[kind];
}

/** 처리 뒤 목록·상세·탭 건수를 다시 읽음 (성공·실패 모두: 409 MASTER_CHANGED면 최신을 보여 줌) */
export function useMasterRefresh() {
  const qc = useQueryClient();
  return () => {
    void qc.invalidateQueries({ queryKey: ["masterList"] });
    void qc.invalidateQueries({ queryKey: ["masterOne"] });
  };
}

export function txt(v: unknown): string {
  if (v === null || v === undefined || v === "") return "-";
  if (Array.isArray(v)) return v.length ? v.join(", ") : "-";
  return String(v);
}

export function day(v: unknown): string {
  return typeof v === "string" ? v.slice(0, 10) : "-";
}

export function when(v: unknown): string {
  return typeof v === "string" ? v.slice(0, 16).replace("T", " ") : "-";
}

// 서버가 받는 사용 중지·종료 사유 (서버 상수와 같음, PREPARING은 서버가 새 행에 넣는 값이라 고르지 않음)
export const BRAND_STOP = ["TEMPORARY_HOLD", "REBRANDING", "OPERATION_ENDED", "OTHER"];
export const CATEGORY_STOP = ["TEMPORARY_REVIEW", "MERGED", "RETIRED", "OTHER"];
export const COLOR_STOP = ["DUPLICATE_MERGED", "PALETTE_RETIRED", "REFERENCE_REVIEW", "OTHER"];
export const SEASON_NEXT: Record<string, string[]> = { PLANNING: ["OPERATING", "CANCELLED"], OPERATING: ["CLOSING"], CLOSING: ["CLOSED"] };
export const SEASON_END: Record<string, string[]> = { CLOSED: ["PLANNED_CLOSE", "EARLY_CLOSE", "OTHER"], CANCELLED: ["PLAN_CANCELLED", "OTHER"] };
