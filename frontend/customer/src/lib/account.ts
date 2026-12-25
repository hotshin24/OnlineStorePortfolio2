"use client";

import type { components } from "@/api/schema";
import { memberCall } from "@/lib/order";

// 내 계정 API (고객 08, 구현 IM-510~IM-516). 회원 API 호출 규칙은 lib/order.ts의 memberCall 하나를 쓴다.

export type WithdrawalView = components["schemas"]["WithdrawalView"];

export function getWithdrawal(): Promise<WithdrawalView> {
  return memberCall("/api/members/me/withdrawal");
}

/** 탈퇴 신청 (C-297 A, C-298 A): 비밀번호를 다시 받고, 끝나지 않은 거래가 있으면 확정이 미뤄진다 */
export function requestWithdrawal(password: string | null, reasonCd: string | null, reasonDesc: string | null): Promise<WithdrawalView> {
  return memberCall("/api/members/me/withdrawal", { method: "POST", body: JSON.stringify({ password, reasonCd, reasonDesc }) });
}

export function revokeWithdrawal(): Promise<void> {
  return memberCall("/api/members/me/withdrawal/revoke", { method: "POST" });
}

export function changeNickname(nickname: string): Promise<void> {
  return memberCall("/api/members/me", { method: "PATCH", body: JSON.stringify({ nickname }) });
}

/** 바꾸면 전에 나간 토큰이 이 기기 것까지 모두 끊기고, 답에 새 토큰이 온다 (비밀번호-토큰 수정 A) */
export function changePassword(currentPassword: string, newPassword: string): Promise<{ accessToken?: string } | undefined> {
  return memberCall("/api/members/me/password", { method: "POST", body: JSON.stringify({ currentPassword, newPassword }) });
}

/** 비밀번호 변경 안내 "나중에" (90일 뒤 다시 안내) */
export function passwordNoticeLater(): Promise<{ nextNoticeDt?: string }> {
  return memberCall("/api/members/me/password/notice-later", { method: "POST" });
}

export function requestEmailChange(email: string): Promise<void> {
  return memberCall("/api/members/me/email-change", { method: "POST", body: JSON.stringify({ email }) });
}

export function confirmEmailChange(code: string): Promise<void> {
  return memberCall("/api/members/me/email-change/confirm", { method: "POST", body: JSON.stringify({ code }) });
}

/** 본인 정보 다시 인증 결과(쿠키 SHOP_IDV)를 회원 정보에 반영 (IM-377 A) */
export function updateIdentity(): Promise<void> {
  return memberCall("/api/members/me/identity-update", { method: "POST" });
}

/** 회원 탈퇴 사유 (본인 사유 14개, C-153 B). 고르지 않아도 된다 */
export const WITHDRAWAL_REASONS: { value: string; label: string }[] = [
  { value: "LOW_USAGE", label: "I don't shop here often" },
  { value: "PRICE_BENEFIT_DISSATISFACTION", label: "Prices or benefits" },
  { value: "PRODUCT_DISSATISFACTION", label: "Product quality" },
  { value: "SIZE_FIT_DISSATISFACTION", label: "Size or fit" },
  { value: "PRODUCT_ASSORTMENT_LACK", label: "Not enough products I like" },
  { value: "DELIVERY_DISSATISFACTION", label: "Delivery" },
  { value: "RETURN_REFUND_DISSATISFACTION", label: "Returns or refunds" },
  { value: "SERVICE_DISSATISFACTION", label: "Customer service" },
  { value: "APP_WEB_INCONVENIENCE", label: "The website or app is hard to use" },
  { value: "SWITCH_TO_OTHER_MALL", label: "I shop elsewhere now" },
  { value: "PRIVACY_CONCERN", label: "Privacy concerns" },
  { value: "TOO_MANY_NOTIFICATIONS", label: "Too many messages" },
  { value: "REJOIN_PLANNED", label: "I will sign up again later" },
  { value: "OTHER", label: "Other" },
];

/** 내 동의 한 항목 (GET·PUT /api/members/me/consents, 구현 IM-534 A). changedAt은 그 항목 현재 행의 의사 표시 일시 */
export type ConsentView = { item: string; agreed: boolean; changedAt: string | null };

export function getConsents(): Promise<{ items: ConsentView[] }> {
  return memberCall("/api/members/me/consents");
}

/** 저장 한 번 (Save preferences, IM-536 A): 바뀐 항목만 보낸다. seenChangedAt이 지금 값과 다르면 409 CONSENT_CHANGED */
export function saveConsents(items: { item: string; agreed: boolean; seenChangedAt: string | null }[]): Promise<{ items: ConsentView[] }> {
  return memberCall("/api/members/me/consents", { method: "PUT", body: JSON.stringify({ items }) });
}
