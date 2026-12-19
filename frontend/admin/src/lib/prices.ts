import { adminCall } from "./api";
import type { Row } from "./orders";

// 관리자 09 가격 변경 요청·결재 API (구현 IM-147~IM-165, 화면 IM-626~IM-631). 개인정보가 없어 열람 사유 머리글이 없다.
// 할인율·결재 필요 여부·겹침은 서버가 정한다 (IM-629 A). 화면은 입력을 모아 보내고 결과를 보인다.

export type PricePage = { page: number; size: number; totalCnt: number; items: Row[] };

export const PRICE_KEYS = ["from", "to", "approvalStatusCd", "styleNo", "status", "waitingForMe", "page", "size"] as const;

/** 목록 (IM-627 A): 담당 브랜드 범위, status = ACTIVE(기본)·ALL, waitingForMe = 내가 결재할 것 */
export function fetchPriceRequests(p: URLSearchParams): Promise<PricePage> {
  const q = new URLSearchParams(p);
  for (const k of ["from", "to"]) {
    const v = q.get(k);
    if (v) q.set(k, `${v}T00:00:00`);
  }
  if (q.get("to")) {
    const d = new Date(`${p.get("to")}T00:00:00`);
    d.setDate(d.getDate() + 1);
    q.set("to", `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}T00:00:00`);
  }
  return adminCall(`/api/admin/price-change-requests?${q}`);
}

/** 상세: 요청·결재 근거·가격 행·종료 변경 */
export type PriceRequestDetail = Row & {
  requestNo: string;
  title: string;
  desc: string | null;
  approvalStatusCd: string;
  approvalRequired: boolean;
  uploadFile?: boolean;   // 엑셀로 만든 요청이면 원본 파일이 있음 (IM-785 A)
  requestedByAdminUserId: number;
  requestedByAdminNm: string | null;
  approvalBasis: Row[] | null;
  rows: Row[];
  endChanges: Row[];
};

export function fetchPriceRequest(no: string): Promise<PriceRequestDetail> {
  return adminCall(`/api/admin/price-change-requests/${encodeURIComponent(no)}`);
}

/** 스타일 가격 행 (IM-628 A) */
export function fetchStylePrices(styleId: number | string): Promise<Row[]> {
  return adminCall(`/api/admin/styles/${encodeURIComponent(String(styleId))}/prices`);
}

/** 가격 행 상태: 철회 · 끝남 · 반영 중 · 결재 대기 · 반려 · 예약 */
export function priceRowState(r: Row): { text: string; strong?: boolean } {
  if (r.withdrawnAt) return { text: "철회" };
  if (r.endedAt) return { text: "끝남" };
  if (r.appliedAt) return { text: "반영 중", strong: true };
  if (r.approvalStatusCd === "PENDING") return { text: "결재 대기", strong: true };
  return { text: "예약" };
}

/** 가격 행 대상 글자: SKU 번호 / 컬러 코드 이름 / 스타일 전체 */
export function targetText(r: Row): string {
  if (r.skuNo) return String(r.skuNo);
  if (r.colorNm) return `컬러 ${r.colorNm}`;
  return "스타일 전체";
}

/** 종료를 바꿀 수 있는 행: 판매가 행, 철회·끝남 아님, 결재 대기 아님, 복귀 행 아님 */
export function endChangeable(r: Row): boolean {
  return r.priceRowTypeCd === "SALE_PRICE" && !r.withdrawnAt && !r.endedAt && r.approvalStatusCd !== "PENDING" && r.priceChangeReasonCd !== "RESTORE";
}

// ---------------------------------------------------------------- 처리

export type LineBody = {
  priceRowTypeCd: string;
  styleId: number;
  styleColorId: number | null;
  skuId: number | null;
  amount: number;
  applyStartAt: string;
  applyEndAt: string | null;
  priceChangeReasonCd: string;
};

export type EndChangeBody = { priceHistId: number; newApplyEndAt: string; reasonCd: string; reasonCn: string | null; retryOfEndChangeId: null };

export type CreateBody = {
  title: string;
  desc: string | null;
  lines: LineBody[];
  endChanges: EndChangeBody[];
  overlapChoices?: Record<number, "EXCLUDE" | "WITHDRAW_EXISTING">;
};

export type Created = {
  requestNo: string;
  approvalStatusCd: string;
  approvalRequired: boolean;
  targetStyleCnt: number;
  targetPriceRowCnt: number;
  maxRequestedDiscountRt: number;
  overLimitStyleCnt: number;
  endChanges: Row[];
};

function send<T>(path: string, body?: unknown): Promise<T> {
  return adminCall(path, { method: "POST", body: body === undefined ? undefined : JSON.stringify(body) });
}

export function createPriceRequest(b: CreateBody): Promise<Created> {
  return send("/api/admin/price-change-requests", b);
}

export function approvePriceRequest(no: string, comment: string | null) {
  return send(`/api/admin/price-change-requests/${encodeURIComponent(no)}/approve`, { comment });
}

export function rejectPriceRequest(no: string, comment: string) {
  return send(`/api/admin/price-change-requests/${encodeURIComponent(no)}/reject`, { comment });
}

export type WithdrawKind = "request" | "row" | "endChange";

export function withdrawPrice(kind: WithdrawKind, id: string | number, reasonCd: string, reasonCn: string | null): Promise<Row> {
  const path =
    kind === "request" ? `/api/admin/price-change-requests/${encodeURIComponent(String(id))}/withdraw`
      : kind === "row" ? `/api/admin/price-hists/${id}/withdraw` : `/api/admin/price-end-changes/${id}/withdraw`;
  return send(path, { reasonCd, reasonCn });
}

/** 겹침 409의 한 줄 (서버 PRICE_SCHEDULE_OVERLAP properties.overlaps) */
export type Overlap = Row & { styleId: number };

/** "2026-12-20T00:00" → "2026-12-20T00:00:00" (서버 LocalDateTime) */
export function toServerTime(v: string): string {
  return v.length === 16 ? `${v}:00` : v;
}

// ---- 엑셀 일괄 업로드 (관리자 21 IM-782~IM-786, 백엔드 IM-773~IM-781): 양식 → 검사(저장 안 함) → 저장, 파일 하나 = 요청 하나

export const PRICE_UPLOAD_TEMPLATE = "/api/admin/price-change-requests/excel-template";

/** 품번 → EXCLUDE(이 품번 빼기) | WITHDRAW_EXISTING(겹친 기존 예약 철회) */
export type UploadChoices = Record<string, "EXCLUDE" | "WITHDRAW_EXISTING">;

export type UploadOverlap = { styleNo: string; detail: Row };
export type UploadStyle = { styleNo: string; maxDiscountRt: number | null; limitRt: number; overLimit: boolean };
/** 검사 결과. errors가 있거나 overlaps를 아직 고르지 않았으면 판정 칸(approvalRequired 등)이 빈다 */
export type UploadCheck = {
  lineCnt: number;
  styleCnt: number;
  errors: { rowNo: number; message: string }[];
  problem: string | null;
  overlaps: UploadOverlap[];
  approvalRequired: boolean | null;
  maxRequestedDiscountRt: number | null;
  overLimitStyleNos: string[];
  styles: UploadStyle[];
};
export type UploadSaved = { created: { requestNo: string }; uploadFileUrl: string; lineCnt: number };

function uploadForm(file: File, fields: Record<string, string | null | undefined>, choices: UploadChoices): FormData {
  const f = new FormData();
  f.append("file", file);
  for (const [k, v] of Object.entries(fields)) if (v) f.append(k, v);
  if (Object.keys(choices).length) f.append("overlapChoices", JSON.stringify(choices));
  return f;
}

export function checkPriceUpload(file: File, title: string, choices: UploadChoices): Promise<UploadCheck> {
  return adminCall("/api/admin/price-change-requests/excel/check", { method: "POST", body: uploadForm(file, { title }, choices) });
}

export function savePriceUpload(file: File, title: string, desc: string, choices: UploadChoices): Promise<UploadSaved> {
  return adminCall("/api/admin/price-change-requests/excel", { method: "POST", body: uploadForm(file, { title, desc }, choices) });
}

export const priceUploadFile = (requestNo: string) => `/api/admin/price-change-requests/${encodeURIComponent(requestNo)}/upload-file`;
