import { adminCall } from "./api";
import { once } from "./once";
import type { Row } from "./orders";
import type { CodeList } from "../config/codes";

// 관리자 상품 등록·심사 API (관리자 07, 처리 IM-177~IM-188, 목록·고를 값·빠진 항목 IM-595 A·IM-596 A·IM-598 A).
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
  /** 맨 처음 상품과 다시 낸 상품들 (IM-837 A), 이은 것이 없으면 빈 목록 */
  generations: Row[];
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

export type Saved = { id: number; rowVer: number };
export type Decided = { id: number; statusCd: string; published: boolean; displayHistRows: number };

function send<T>(method: string, path: string, body?: unknown): Promise<T> {
  return adminCall(path, { method, body: body === undefined ? undefined : JSON.stringify(body) });
}

export type BasicBody = {
  rowVer?: number;
  styleNm: string;
  categoryId: number;
  targetGenderCd: string;
  styleOperationTypeCd: string;
  styleCompositionTypeCd: string;
  pieceQty: number;
  taxationTypeCd: string;
  responsibleMdAdminUserId: number | null;
  saleStartAt: string | null;
  saleEndAt: string | null;
  displayStartAt: string | null;
  pcExposureYn: string;
  mobileWebExposureYn: string;
  appExposureYn: string;
};

/** originalStyleNo: 시즌을 넘겨 다시 내는 상품이면 맨 처음 상품의 품번 (IM-837 A, 화면 IM-901~ 재출시 연결) */
export function createStyle(brandId: number, seasonId: number, basic: BasicBody, originalStyleNo: string | null = null): Promise<{ styleId: number; styleNo: string }> {
  return send("POST", "/api/admin/styles", { brandId, seasonId, basic, originalStyleNo });
}

/** 재출시 연결 바꾸기 (IM-837 A): 승인 전만, 같은 브랜드의 승인된 적 있는 맨 처음 상품, 비우면 끊음 */
export function updateOriginalStyle(id: number, rowVer: number, originalStyleNo: string | null): Promise<Saved> {
  return send("PUT", `/api/admin/styles/${id}/original-style`, { rowVer, originalStyleNo });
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

export function changeStage(id: number, rowVer: number, styleStageCd: string): Promise<Saved> {
  return send("POST", `/api/admin/styles/${id}/stage`, { rowVer, styleStageCd });
}

export function requestInspection(id: number, rowVer: number): Promise<Saved> {
  return send("POST", `/api/admin/styles/${id}/inspection-request`, { rowVer });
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
  return s.STYLE_STAGE_CD !== "PRE_LAUNCH_CANCELED" && (s.REGISTRATION_STATUS_CD === "DRAFT" || s.REGISTRATION_STATUS_CD === "REJECTED");
}

/** 최초 승인 뒤 기본 정보는 판매 기간·공개·채널·담당 MD만 (IM-191 A) */
export function approvedBasicEditable(s: Row): boolean {
  return s.STYLE_STAGE_CD !== "PRE_LAUNCH_CANCELED" && !!s.FIRST_REGISTRATION_APPROVED_AT
    && (s.REGISTRATION_STATUS_CD === "APPROVED" || s.REGISTRATION_STATUS_CD === "MODIFICATION_REQUESTED");
}

/** 컬러(와 그 SKU)를 모두 고칠 수 있는가: 스타일을 고칠 수 있거나, 최초 승인 뒤 더한 승인 전 컬러 (PC-135 A) */
export function colorEditable(s: Row, c: Row): boolean {
  if (s.STYLE_STAGE_CD === "PRE_LAUNCH_CANCELED") return false;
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
  REGISTRATION_STATUS_CD: "심사",
  SALE_STATUS_CD: "판매",
  FIRST_APPROVED_AT: "컬러 승인",
  DISPLAY_YN: "노출",
};

// ---------------------------------------------------------------- 관리자 08: 수정 심사·미디어·판매 상태·세트 구성 (IM-611~IM-616)

/** 수정안 (IM-611 A): 칸 이름은 물리명, JSON 칸은 JSON 값 그대로. 바꾸는 구역의 행 버전 필수, 서버가 지금 값과 같은 칸은 뺀다 */
export function requestRevision(id: number, b: {
  styleNm?: string; content?: Record<string, unknown>; saleDetail?: Record<string, unknown>; contentRowVersionNo?: number; saleDetailRowVersionNo?: number;
}): Promise<unknown> {
  return send("PUT", `/api/admin/styles/${id}/revision`, b);
}

export function approveRevision(id: number, comment: string): Promise<unknown> {
  return send("POST", `/api/admin/styles/${id}/revision/approve`, { comment: comment || null });
}

export function rejectRevision(id: number, reason: string): Promise<unknown> {
  return send("POST", `/api/admin/styles/${id}/revision/reject`, { reason });
}

export function withdrawRevision(id: number, comment: string): Promise<unknown> {
  return send("POST", `/api/admin/styles/${id}/revision/withdraw`, { comment: comment || null });
}

/** 관리자 07 창의 본문(camelCase) → 수정안 물리명. JSON 칸은 이름 끝에 _JSON */
const JSON_COLS: Record<string, string> = {
  manufacturingCountry: "MANUFACTURING_COUNTRY_JSON", itemNotice: "ITEM_NOTICE_JSON", careSymbol: "CARE_SYMBOL_JSON",
  sizeMeasurement: "SIZE_MEASUREMENT_JSON", detailAttribute: "DETAIL_ATTRIBUTE_JSON", tags: "TAG_JSON",
};

export function toRevisionColumns(b: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(b)) {
    if (k === "rowVer") continue;
    out[JSON_COLS[k] ?? k.replace(/([a-z0-9])([A-Z])/g, "$1_$2").toUpperCase()] = v;
  }
  return out;
}

/** 저장된 미디어 경로(styles/…, demo/…) → 화면 주소 (백엔드 /media/**, IM-343 A) */
export function mediaSrc(url: unknown): string {
  return typeof url === "string" && url !== "" ? (url.startsWith("/media/") || /^https?:\/\//.test(url) ? url : `/media/${url}`) : "";
}

export type MediaMeta = {
  styleColorId: number | null; mediaTitleNm: string; mediaTypeCd: string | null; mallDisplayChannelCd: string | null; alternativeTextCn: string | null;
  sortSn: number | null; capturedAt: string | null; usageValidFromAt: string | null; usageValidToAt: string | null; usageRightsNoteCn: string | null;
  sourceStyleMediaId: number | null; derivativeTypeCd: string | null; replacedStyleMediaId: number | null; videoDurationSecondVal: number | null;
  videoFramePerSecondVal: number | null; videoHasAudioYn: string | null; focalXRatioVal: number | null; focalYRatioVal: number | null;
};

/** 올리기 (multipart: file + meta JSON). adminCall은 JSON 본문 전용이라 따로 (CSRF 머리글은 같음). 두 번 누르기는 같은 파일과 같은 정보인지로 막는다 (STB-94) */
export function uploadMedia(styleId: number, file: File, meta: MediaMeta): Promise<{ styleMediaId: number }> {
  const path = `/api/admin/styles/${styleId}/media`;
  const same = JSON.stringify([file.name, file.size, file.lastModified, meta]);
  return once(path, { method: "POST", body: same }, () => sendMedia(path, file, meta));
}

async function sendMedia(path: string, file: File, meta: MediaMeta): Promise<{ styleMediaId: number }> {
  const fd = new FormData();
  fd.append("file", file);
  fd.append("meta", new Blob([JSON.stringify(meta)], { type: "application/json" }));
  const token = decodeURIComponent((document.cookie.match(/(?:^|;\s*)SHOP_ADMIN_CSRF=([^;]+)/) ?? [])[1] ?? "");
  const res = await fetch(path, { method: "POST", body: fd, credentials: "same-origin", headers: { "X-CSRF-Token": token } });
  if (!res.ok) {
    const body = (await res.json().catch(() => ({}))) as { code?: string; detail?: string };
    throw { status: res.status, code: body.code, detail: body.detail };
  }
  return res.json();
}

export function updateMedia(mediaId: number, b: Record<string, unknown>): Promise<unknown> {
  return send("PUT", `/api/admin/style-media/${mediaId}`, b);
}

/** 여러 장 한 번에 통과 (IM-198 A) */
export function approveMedia(mediaIds: number[]): Promise<unknown> {
  return send("POST", "/api/admin/style-media/review", { mediaIds });
}

export function rejectMedia(mediaId: number, reason: string): Promise<unknown> {
  return send("POST", `/api/admin/style-media/${mediaId}/reject`, { reason });
}

export function stopMedia(mediaId: number, usageStopReasonCd: string): Promise<unknown> {
  return send("POST", `/api/admin/style-media/${mediaId}/stop`, { usageStopReasonCd });
}

export function resumeMedia(mediaId: number): Promise<unknown> {
  return send("POST", `/api/admin/style-media/${mediaId}/resume`);
}

export function deleteMedia(mediaId: number): Promise<unknown> {
  return send("DELETE", `/api/admin/style-media/${mediaId}`);
}

export type SaleAction = "SUSPEND" | "RESUME" | "DISCONTINUE";
export type SaleTarget = "style" | "color" | "sku";

export function changeSaleStatus(target: SaleTarget, id: number, action: SaleAction, reasonCd: string | null, reasonDesc: string | null)
  : Promise<{ id: number; saleStatusCd: string; cascadedColorIds: number[]; cascadedSkuIds: number[] }> {
  const path = target === "style" ? `styles/${id}` : target === "color" ? `style-colors/${id}` : `skus/${id}`;
  return send("POST", `/api/admin/${path}/sale-status`, { action, reasonCd, reasonDesc });
}

export function dropStyle(id: number, reasonCd: string, reasonDesc: string | null): Promise<{ withdrawnPriceHistIds: number[] }> {
  return send("POST", `/api/admin/styles/${id}/drop`, { reasonCd, reasonDesc });
}

export function deleteStyle(id: number): Promise<{ reservedStyleNo: string }> {
  return send("DELETE", `/api/admin/styles/${id}`);
}

export function fetchSetComponents(skuId: number): Promise<Row[]> {
  return adminCall(`/api/admin/skus/${skuId}/set-components`);
}

export type SetLine = {
  componentSkuId: number | null; componentQty: number | null; pieceSn: number | null; componentRoleCd: string | null; breakdownLabelActionCd: string | null;
  breakdownLabelPositionCn: string | null; repackLabelActionCd: string | null; breakdownWorkSortSn: number | null; repackWorkSortSn: number | null;
  breakdownWorkInstructionCn: string | null; repackWorkInstructionCn: string | null; componentDisplayNm: string | null; componentDisplaySortSn: number | null;
  componentPurchaseLinkYn: string | null; setPurchaseLinkYn: string | null; componentPreviewStyleMediaId: number | null;
};

export function saveSetComponents(skuId: number, components: SetLine[]): Promise<{ lines: number; verificationCleared: number }> {
  return send("PUT", `/api/admin/skus/${skuId}/set-components`, { components });
}

export function verifySetComponents(skuId: number): Promise<{ verifiedLines: number }> {
  return send("POST", `/api/admin/skus/${skuId}/set-components/verify`);
}

/** 행위자가 지금 관리자인가 (자기 승인·확인 막기 안내용, 최종 판단은 서버) */
export function byMe(typeCd: unknown, by: unknown, adminUserId: number | undefined): boolean {
  return typeCd === "ADMIN" && adminUserId !== undefined && String(by) === String(adminUserId);
}

/** 승인된 스타일의 구역 편집은 수정안으로 (관리자 08, IM-611 A). 진행 중 수정안이 있으면 아님 */
export function revisionMode(s: Row): boolean {
  return s.STYLE_STAGE_CD !== "PRE_LAUNCH_CANCELED" && !!s.FIRST_REGISTRATION_APPROVED_AT && s.REGISTRATION_STATUS_CD === "APPROVED";
}

export const REVISION_SENT = "수정 심사로 보냈습니다. 요청한 사람이 아닌 승인 권한자가 승인하면 반영됩니다.";

/** 상품 등록 도우미가 주는 칸 이름(서버 StyleTools.DRAFTS) → 상세 콘텐츠의 칸. 없는 이름이면 넣지 않는다 */
export const AI_DRAFT_COLUMN: Record<string, string | undefined> = {
  summaryDesc: "SUMMARY_DESC", designerNote: "DESIGNER_NOTE_CN", stylingTip: "STYLING_TIP_CN", metaTitle: "META_TITLE_NM", metaDescription: "META_DESC",
};

export function updateSizeNotice(skuId: number, rowVer: number, sizeNotice: string | null): Promise<Saved> {
  return send("PUT", `/api/admin/skus/${skuId}/size-notice`, { rowVer, sizeNotice });
}
