import { adminCall } from "./api";

// 1차 고객 반품 신청 조회·대리 신청 (클레임 CL-107~CL-116, 2026-12-20)

export type ClaimItem = {
  claimItemId?: number; orderItemId: number; orderItemNo: string; styleNm: string; colorNm: string; sizeNm: string;
  requestedQty: number; approvedQty: number; itemResultCd: string; reasonCd: string; reasonDetail: string | null;
};
export type Claim = {
  claimNo: string; claimStatusCd: string; applicantTypeCd: string; faultPartyCd: string;
  requestedAt: string; completedAt: string | null; withdrawnAt: string | null; withdrawable: boolean; items: ClaimItem[];
  /** 오지 않은 반품 (STB-103). closeBlocked가 null이면 지금 닫을 수 있고, 글이면 막힌 까닭 */
  rowVersion: number; closeBlocked: string | null; closableFrom: string | null; rejectionReasonCd: string | null; rejectionDetail: string | null; checks: ArrivalCheck[];
  /** 검수에서 사유를 확정한 기록, 오래된 것부터 (IM-1425 A). fromCd와 toCd가 같으면 그대로 확정한 것 */
  reasonChanges?: ReasonChange[];
};
export type ReasonChange = { at: string; adminNm: string | null; claimItemId: number; seq: number | null; fromCd: string; toCd: string; refundBefore: number | null; refundAfter: number | null; why: string | null; evidence: string | null };
export type ArrivalCheck = { loggedAt: string; adminNm: string | null; causeCd: string; evidence: string; resultCd: "CLOSED" | "KEPT" };
export type ProxyInput = { items: { orderItemNo: string; qty: number; reasonCd: string }[]; reasonDetail: string; receivedAt: string };

const base = (orderNo: string) => `/api/admin/orders/${encodeURIComponent(orderNo)}/return-requests`;

export function fetchClaims(orderNo: string): Promise<Claim[]> {
  return adminCall(base(orderNo));
}

export function proxyReturn(orderNo: string, b: ProxyInput): Promise<Claim[]> {
  return adminCall(base(orderNo), { method: "POST", body: JSON.stringify(b) });
}

/** 오지 않은 반품의 확인 기록. 고객이 보내지 않은 것(CUSTOMER)만 신청을 닫고 나머지는 기록만 남는다 */
export function recordNotArrived(orderNo: string, claimNo: string, b: { cause: string; evidence: string; rowVersion: number }): Promise<{ closed: boolean; claims: Claim[] }> {
  return adminCall(`${base(orderNo)}/${encodeURIComponent(claimNo)}/not-arrived`, { method: "POST", body: JSON.stringify(b) });
}

/** 진행 중 신청이 그 주문 상품에 남긴 수량과 가장 이른 신청 일시 (반품 확인 창의 접수 일시 미리 채우기) */
export function openClaimFor(claims: Claim[] | undefined, orderItemId: number): { qty: number; requestedAt: string | null; reasonCd: string | null } {
  let qty = 0, at: string | null = null, reasonCd: string | null = null;
  for (const c of claims ?? [])
    if (c.claimStatusCd === "APPROVED")
      for (const i of c.items)
        if (i.orderItemId === orderItemId && i.requestedQty > i.approvedQty) {
          qty += i.requestedQty - i.approvedQty;
          if (at === null || c.requestedAt < at) [at, reasonCd] = [c.requestedAt, i.reasonCd];
        }
  return { qty, requestedAt: at, reasonCd };
}

// 관리자 반품 목록 (관리자 35, 구현 IM-958 A): 신청 상품 1개 = 1행, 개인정보 없음(열람 사유·접속 기록 없음)
export const RETURN_KEYS = ["status", "reason", "fault", "from", "to", "orderNo", "claimNo", "late", "sort", "page", "size"] as const;
export type ReturnRow = {
  claimItemId: number; claimNo: string; orderNo: string; orderItemId: number; styleNm: string; colorNm: string; sizeNm: string;
  requestedAt: string; closedAt: string | null; applicantTypeCd: string; faultPartyCd: string; reasonCd: string;
  requestedQty: number; receivedQty: number; statusCd: "WAITING" | "COMPLETED" | "WITHDRAWN" | "NOT_ARRIVED";
  remainQty: number; rowVersion: number; deliveredAt: string | null; warehouseId: number | null;
  /** 택배로 회수하는 상품인지 (2차 서버) */
  pickup?: "Y" | "N"; pickupConfirmableQty?: number; pickupOpenQty?: number;
};
export type ReturnPage = {
  page: number; size: number; totalCnt: number; baseDt: string; lateDays: number;
  summary: { waitingCnt: number; lateCnt: number; monthCompletedCnt: number }; items: ReturnRow[];
};

/** 화면의 "전체"(ALL)는 보내지 않는다 */
export function fetchReturns(q: URLSearchParams): Promise<ReturnPage> {
  const p = new URLSearchParams(q);
  if (p.get("status") === "ALL") p.delete("status");
  return adminCall(`/api/admin/returns?${p}`);
}

/** 주문 상세와 출고 상세의 상품 줄에서 회수 정보 */
export const pickupOf = (r: Record<string, unknown>) => (r.RETURN_PICKUP_YN === "Y" ? { confirmable: Number(r.RETURN_PICKUP_CONFIRMABLE_QTY ?? 0), open: Number(r.RETURN_PICKUP_OPEN_QTY ?? 0) } : null);
