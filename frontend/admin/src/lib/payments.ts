import { adminCall } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";
import type { Row } from "./orders";

// 관리자 결제 API (관리자 03, 구현 IM-495~IM-503 백엔드). 조회 응답 키는 DB 컬럼 이름 그대로 대문자 (IM-554 A).
// 목록·상세·가림 해제는 열람 사유 머리글이 필요하고(접속 기록), 예외 처리함과 처리 API는 머리글이 필요 없다.

export type Page = { page: number; size: number; totalCnt: number; items: Row[]; condition: string };

export type PaymentDetail = {
  payment: Row;
  processing: Row | null;
  methodDetail: Row | null;
  cancels: Row[];
  refundRequests: Row[];
};

export type RefundDetail = { refundRequest: Row; cancels: Row[] };

export type Exceptions = { payments: Row[]; cancels: Row[] };

export type PaymentUnmasked = {
  paymentNo: string;
  groups: string[];
  depositorNm?: string | null;
  mobilePhoneNumber?: string | null;
  refundAccounts?: { cancelNo: string; refundBankCd: string | null; refundAccountNumber: string | null; refundAccountHolderNm: string | null }[];
};

/** 결제 목록 검색 조건 (주소 ?… 와 같은 이름, 백엔드 조건 IM-562 A 포함) */
export const PAYMENT_KEYS = ["from", "to", "displayStatus", "status", "orderNo", "paymentNo", "memberNo", "method", "purpose", "failureReason", "manualOpen", "abnormal", "page", "size"] as const;

/** 환불 요청 목록 검색 조건 */
export const REFUND_KEYS = ["from", "to", "status", "holdReasonCd", "dueBy", "orderNo", "memberNo", "page", "size"] as const;

export function fetchPayments(params: URLSearchParams, reason: AccessReason): Promise<Page> {
  return adminCall(`/api/admin/payments?${params}`, { headers: reasonHeaders(reason) });
}

export function fetchPayment(paymentNo: string, reason: AccessReason): Promise<PaymentDetail> {
  return adminCall(`/api/admin/payments/${encodeURIComponent(paymentNo)}`, { headers: reasonHeaders(reason) });
}

export function unmaskPayment(paymentNo: string, groups: string[], reason: AccessReason): Promise<PaymentUnmasked> {
  return adminCall(`/api/admin/payments/${encodeURIComponent(paymentNo)}/unmask`, {
    method: "POST",
    headers: reasonHeaders(reason),
    body: JSON.stringify({ groups }),
  });
}

export function fetchRefunds(params: URLSearchParams, reason: AccessReason): Promise<Page> {
  return adminCall(`/api/admin/refund-requests?${params}`, { headers: reasonHeaders(reason) });
}

export function fetchRefund(id: string, reason: AccessReason): Promise<RefundDetail> {
  return adminCall(`/api/admin/refund-requests/${encodeURIComponent(id)}`, { headers: reasonHeaders(reason) });
}

export function fetchExceptions(includeResolved: boolean): Promise<Exceptions> {
  return adminCall(`/api/admin/payment-exceptions?includeResolved=${includeResolved}`);
}

/** 결제 처리 결과 (PaymentExceptionService.Done) */
export type Done = { paymentId: number; paymentNo: string; orderId: number; paymentStatusCd: string; abnormalApprovalYn: string; resolved: boolean; note: string | null };

export function inquirePayment(paymentNo: string, memo: string): Promise<Done> {
  return adminCall(`/api/admin/payments/${encodeURIComponent(paymentNo)}/inquire`, { method: "POST", body: JSON.stringify({ memo }) });
}

/** 이미 승인·실패로 정해진 결제의 예외만 닫음. 결과를 모르는 결제는 409 PAYMENT_EVIDENCE_REQUIRED (STB-105) */
export function resolvePaymentException(paymentNo: string, b: { memo: string; seenStatusCd: string }): Promise<Done> {
  return adminCall(`/api/admin/payments/${encodeURIComponent(paymentNo)}/manual-confirm`, { method: "POST", body: JSON.stringify({ resultCd: "NONE", ...b }) });
}

/** 취소 행 처리 결과 (RefundProcessor.ManualResult) */
export type Rejudged = { refundRequestId: number; refundRequestStatusCd: string; refundHoldReasonCd: string | null; shortageAmt: number };
export type ManualResult = { paymentRefundId: number; paymentRefundProcessStatusCd: string; refund: Rejudged | null; sent: string | null };

export type CancelAction = "resend" | "confirm-completed" | "confirm-failed";

export function cancelAction(cancelNo: string, action: CancelAction, b: { memo: string; seenStatusCd: string }): Promise<ManualResult> {
  return adminCall(`/api/admin/payment-cancels/${encodeURIComponent(cancelNo)}/${action}`, { method: "POST", body: JSON.stringify(b) });
}

export function rejudgeRefund(id: number, b: { memo: string; seenStatusCd: string }): Promise<Rejudged> {
  return adminCall(`/api/admin/refund-requests/${id}/rejudge`, { method: "POST", body: JSON.stringify(b) });
}

// ---------------------------------------------------------------- 운영 검토가 필요한 PG 웹훅 (결제 PYC-130 A, 화면 IM-904 A)
export const fetchWebhookReviews = (includeResolved: boolean) =>
  adminCall<Record<string, unknown>[]>(`/api/admin/pg-webhooks/reviews?includeResolved=${includeResolved}`);
export const reprocessWebhook = (id: number, memo: string) =>
  adminCall(`/api/admin/pg-webhooks/${id}/reprocess`, { method: "POST", body: JSON.stringify({ memo }) });
export const dismissWebhook = (id: number, memo: string) =>
  adminCall(`/api/admin/pg-webhooks/${id}/dismiss`, { method: "POST", body: JSON.stringify({ memo }) });


/** C38-014: counts missing from an older server remain unknown, never zero. */
export type PaymentEnvironment = {
  pg: "FAKE" | "TOSS_TEST";
  providers: { pgCd: string; pgEnvironmentCd: string; connectionStatus: string; lastSuccessAt: string | null; lastFailureAt: string | null; approvedCount: number | null; canceledCount: number | null; failedCount: number | null; webhookCount: number | null; lastResultCode: string | null }[];
  keys?: { secretKeyConfigured: boolean; clientKeyConfigured: boolean; webhookSecurityKeyConfigured: boolean };
  webhook: { limitPerMinute: number | null; rejectedLastHour: number | null; rejectedSinceStartup?: number };
};
export const fetchPaymentEnvironment = () => adminCall<PaymentEnvironment>("/api/admin/payments/environment");
export const paymentEnvironmentName = (code: unknown): string => code === "FAKE" ? "가짜 PG" : code === "PG_TEST" || code === "TOSS_TEST" ? "토스 테스트" : "미확인";
