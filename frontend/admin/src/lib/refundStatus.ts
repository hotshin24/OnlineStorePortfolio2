import { adminCall, isApiError } from "./api";

/** 환불 요청의 지금 상태 (환불화면 승인 조건 ⑦). 물류 담당은 결제 조회 권한이 없어 상태와 금액만 주는 곳을 따로 읽는다 */
export type RefundStatus = { refundRequestId: number; refundRequestKeyVal: string; stateCd: string; refundAmt: number; holdReasonCd: string | null };

export function fetchRefundStatus(id: number): Promise<RefundStatus> {
  return adminCall(`/api/admin/shipments/refund-status/${id}`);
}

/** 이 박스에서 만든 못 받은 수량의 환불 모두 */
export function fetchMissingRefunds(waybillId: number): Promise<RefundStatus[]> {
  return adminCall(`/api/admin/waybills/${waybillId}/missing-refunds`);
}

/** 서버가 저장했는지 알 수 없는 실패: 응답을 못 받았거나 서버 오류. 409처럼 까닭이 있는 거절은 저장되지 않은 것이다 */
export const isUnknownResult = (e: unknown) => !isApiError(e) || e.status >= 500;
