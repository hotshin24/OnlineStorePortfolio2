import { adminCall, isApiError } from "./api";

/** 환불 요청의 지금 상태 (환불화면 승인 조건 ⑦). 물류 담당은 결제 조회 권한이 없어 상태와 금액만 주는 곳을 따로 읽는다 */
export type RefundStatus = { stateCd: string; refundRequestId: number | null; refundAmt: number | null; holdReasonCd: string | null };

export function fetchRefundStatus(id: number): Promise<RefundStatus> {
  return adminCall(`/api/admin/shipments/refund-status/${id}`);
}

/** 저장의 답을 놓쳤을 때: 요청 키로 서버의 처리 상태를 읽는다. 저장이 도는 중이면 서버가 끝날 때까지 기다렸다 답한다. NONE이면 saved가 false */
export function fetchRefundByKey(requestKey: string): Promise<RefundStatus & { saved: boolean }> {
  return adminCall(`/api/admin/shipments/refund-status?requestKey=${encodeURIComponent(requestKey)}`);
}

/** 서버가 저장했는지 알 수 없는 실패: 응답을 못 받았거나 서버 오류. 409처럼 까닭이 있는 거절은 저장되지 않은 것이다 */
export const isUnknownResult = (e: unknown) => !isApiError(e) || e.status >= 500;
