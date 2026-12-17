import { adminCall } from "./api";
import type { Row } from "./orders";
import type { CodeList } from "../config/codes";

// 관리자 상품 등록·검수 API (관리자 07, 처리 IM-177~IM-188, 목록·고를 값·빠진 항목 IM-595 A·IM-596 A·IM-598 A).
// 미디어·수정 검수·판매 상태·세트 구성은 관리자 08 (IM-593 B). 개인정보가 없어 열람 사유 머리글이 없다.

export type StylePage = { page: number; size: number; totalCnt: number; items: Row[] };

export const STYLE_KEYS = ["brandId", "seasonId", "stage", "status", "saleStatus", "mdAdminId", "keyword", "page", "size"] as const;

export function fetchStyles(p: URLSearchParams): Promise<StylePage> {
  return adminCall(`/api/admin/styles?${p}`);
}

/** 컬러 행: SKUS는 그 컬러의 SKU */
export type ColorRow = Row & { SKUS: Row[] };

export type StyleDetail = {
  style: Row;
  content: Row & Record<string, unknown>;
  saleDetail: Row;
  colors: ColorRow[];
  media: Row[];
  pendingRevision: unknown;
  history: Row[];
  names: Row;
  missing: string[];
  priceReady: boolean;
  inspectionRequestedBy: { typeCd: string; id: string } | null;
};

export function fetchStyle(id: string): Promise<StyleDetail> {
  return adminCall(`/api/admin/styles/${encodeURIComponent(id)}`);
}

/** 고를 값 (IM-596 A). codes: 그룹 → [코드, 이름, ATTR1], columns: "테이블.컬럼" → 그룹 */
export type StyleOptions = {
  brands: Row[];
  seasons: Row[];
  categories: Row[];
  colors: Row[];
  mds: Row[];
  columns: Record<string, string>;
  codes: Record<string, [string, string, string | null][]>;
};

export function fetchStyleOptions(): Promise<StyleOptions> {
  return adminCall("/api/admin/styles/options");
}

/** 공통코드 그룹 값을 [코드, 이름] 목록으로 */
export function groupCodes(o: StyleOptions | undefined, group: string | null | undefined): CodeList {
  if (!o || !group) return [];
  return (o.codes[group] ?? []).map(([c, n]) => [c, n] as const);
}

/** "테이블.컬럼"에 연결된 그룹의 값 */
export function columnCodes(o: StyleOptions | undefined, column: string): CodeList {
  return groupCodes(o, o?.columns[column]);
}

// ---------------------------------------------------------------- 처리

export type Saved = { id: number; rowVersionNo: number };
export type Decided = { id: number; statusCd: string; published: boolean; displayHistRows: number };

function send<T>(method: string, path: string, body?: unknown): Promise<T> {
  return adminCall(path, { method, body: body === undefined ? undefined : JSON.stringify(body) });
}

export type BasicBody = {
  rowVersionNo?: number;
  styleNm: string;
  categoryId: number;
  targetGenderCd: string;
  styleOperationTypeCd: string;
  styleCompositionTypeCd: string;
  pieceQty: number;
  taxationTypeCd: string;
  responsibleMdAdminId: number | null;
  saleStartAt: string | null;
  saleEndAt: string | null;
  displayStartAt: string | null;
  pcExposureYn: string;
  mobileWebExposureYn: string;
  appExposureYn: string;
};

export function createStyle(brandId: number, seasonId: number, basic: BasicBody): Promise<{ styleId: number; styleNo: string }> {
  return send("POST", "/api/admin/styles", { brandId, seasonId, basic });
}

export function updateBasic(id: number, b: BasicBody): Promise<Saved> {
  return send("PUT", `/api/admin/styles/${id}/basic`, b);
}

export function updateContent(id: number, b: Record<string, unknown>): Promise<Saved> {
  return send("PUT", `/api/admin/styles/${id}/content`, b);
}

export function updateSaleDetail(id: number, b: Record<string, unknown>): Promise<Saved> {
  return send("PUT", `/api/admin/styles/${id}/sale-detail`, b);
}

export function changeStage(id: number, rowVersionNo: number, styleStageCd: string): Promise<Saved> {
  return send("POST", `/api/admin/styles/${id}/stage`, { rowVersionNo, styleStageCd });
}

export function requestInspection(id: number, rowVersionNo: number): Promise<Saved> {
  return send("POST", `/api/admin/styles/${id}/inspection-request`, { rowVersionNo });
}

export function approveStyle(id: number, comment: string): Promise<Decided> {
  return send("POST", `/api/admin/styles/${id}/approve`, { comment: comment || null });
}

export function rejectStyle(id: number, reason: string): Promise<Decided> {
  return send("POST", `/api/admin/styles/${id}/reject`, { reason });
}

export function addColor(styleId: number, b: Record<string, unknown>): Promise<Saved> {
  return send("POST", `/api/admin/styles/${styleId}/colors`, b);
}

export function updateColor(styleColorId: number, b: Record<string, unknown>): Promise<Saved> {
  return send("PUT", `/api/admin/style-colors/${styleColorId}`, b);
}

export function approveColor(styleColorId: number, comment: string): Promise<Decided> {
  return send("POST", `/api/admin/style-colors/${styleColorId}/approve`, { comment: comment || null });
}

export function rejectColor(styleColorId: number, reason: string): Promise<Decided> {
  return send("POST", `/api/admin/style-colors/${styleColorId}/reject`, { reason });
}

export function addSku(styleColorId: number, b: Record<string, unknown>): Promise<Saved> {
  return send("POST", `/api/admin/style-colors/${styleColorId}/skus`, b);
}

export function updateSku(skuId: number, b: Record<string, unknown>): Promise<Saved> {
  return send("PUT", `/api/admin/skus/${skuId}`, b);
}

// ---------------------------------------------------------------- 화면 판단 (미리 알려 주는 것, 최종 판단은 서버)

/** 스타일을 고칠 수 있는가: 출시 전 취소가 아니고 작성 중·반려 (IM-177 A) */
export function styleEditable(s: Row): boolean {
  return s.STYLE_STAGE_CD !== "DROPPED" && (s.REGISTRATION_STATUS_CD === "DRAFT" || s.REGISTRATION_STATUS_CD === "REJECTED");
}

/** 최초 승인 뒤 기본 정보는 판매 기간·공개·채널·담당 MD만 (IM-191 A) */
export function approvedBasicEditable(s: Row): boolean {
  return s.STYLE_STAGE_CD !== "DROPPED" && !!s.FIRST_REGISTRATION_APPROVED_AT
    && (s.REGISTRATION_STATUS_CD === "APPROVED" || s.REGISTRATION_STATUS_CD === "MODIFICATION_REQUESTED");
}

/** 컬러(와 그 SKU)를 모두 고칠 수 있는가: 스타일을 고칠 수 있거나, 최초 승인 뒤 더한 승인 전 컬러 (PC-135 A) */
export function colorEditable(s: Row, c: Row): boolean {
  if (s.STYLE_STAGE_CD === "DROPPED") return false;
  if (styleEditable(s)) return true;
  return !!s.FIRST_REGISTRATION_APPROVED_AT && !c.FIRST_APPROVED_AT;
}

/** 서버 일시 "2026-12-08T10:00:00" → datetime-local 값 "2026-12-08T10:00" */
export function toLocal(v: unknown): string {
  return typeof v === "string" && v.length >= 16 ? v.slice(0, 16) : "";
}

/** JSON 칸 (문자열이면 풀고, 이미 값이면 그대로) */
export function parseJson<T>(v: unknown, fallback: T): T {
  if (v === null || v === undefined || v === "") return fallback;
  if (typeof v !== "string") return v as T;
  try {
    return JSON.parse(v) as T;
  } catch {
    return fallback;
  }
}

/** 상태 이력 컬럼 이름 */
export const HIST_COLUMN: Record<string, string> = {
  STYLE_STAGE_CD: "단계",
  REGISTRATION_STATUS_CD: "검수",
  SALE_STATUS_CD: "판매",
  FIRST_APPROVED_AT: "컬러 승인",
  DISPLAY_YN: "노출",
};
