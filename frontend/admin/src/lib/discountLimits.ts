import { adminCall } from "./api";
import type { Row } from "./orders";

// 상품별 할인 한도 (STB-123). 늘리면 다른 사람의 승인을 기다리고, 줄이면 바로 적용된다. 방향과 영향은 서버가 정한다.

export type LimitChange = Row & {
  id: number; styleId: number; sn: number; directionCd: string; statusCd: string; beforeEffectiveRt: number; afterEffectiveRt: number; afterLimitRt: number | null; afterEndAt: string | null;
  reasonCd: string; reasonCn: string; requestedBy: number; requestedByNm: string; requestedAt: string; decidedByNm: string | null; commentCn: string | null; appliedAt: string | null;
  runningOverCnt: number; reservedOverCnt: number;
};
export type LimitState = { styleId: number; styleNo: string; limitRt: number | null; endAt: string | null; ended: boolean; effectiveRt: number; companyDefaultRt: number; basisRt: number; history: LimitChange[] };
export type LimitBody = { limitRt: number | null; endAt: string | null; reasonCd: string; reasonCn: string; seenLimitRt: number | null; seenEndAt: string | null };
export type OverItem = { priceHistId: number; styleColorId: number | null; salePriceAmt: number; discountRt: number; limitRt: number; startAt: string; endAt: string | null; running: boolean };
export type LimitImpact = { directionCd: "EXPAND" | "REDUCE"; beforeEffectiveRt: number; afterEffectiveRt: number; basisRt: number; items: OverItem[] };

export const LIMIT_REASON: [string, string][] = [
  ["SEASON_OFF", "시즌오프"], ["STOCK_CLEARANCE", "재고 정리"], ["PROMOTION", "행사"], ["MARGIN_PROTECTION", "이익 보호"], ["INPUT_CORRECTION", "잘못 넣은 값 고침"], ["OTHER", "기타"],
];
export const LIMIT_STATUS: [string, string][] = [["PENDING", "승인 대기"], ["APPLIED", "적용"], ["REJECTED", "반려"], ["REVOKED", "철회"]];

export const fetchLimit = (styleId: number): Promise<LimitState> => adminCall(`/api/admin/styles/${styleId}/discount-limit`);
export const fetchPendingLimits = (): Promise<(LimitChange & { styleNo: string; styleNm: string })[]> => adminCall("/api/admin/discount-limit-changes/pending");
export const previewLimit = (styleId: number, body: LimitBody): Promise<LimitImpact> => adminCall(`/api/admin/styles/${styleId}/discount-limit/preview`, { method: "POST", body: JSON.stringify(body) });
export const changeLimit = (styleId: number, body: LimitBody): Promise<{ id: number; statusCd: string }> => adminCall(`/api/admin/styles/${styleId}/discount-limit`, { method: "POST", body: JSON.stringify(body) });
export const decideLimit = (id: number, kind: "approve" | "reject" | "revoke", comment: string | null): Promise<unknown> =>
  adminCall(`/api/admin/discount-limit-changes/${id}/${kind}`, { method: "POST", body: JSON.stringify({ comment }) });
