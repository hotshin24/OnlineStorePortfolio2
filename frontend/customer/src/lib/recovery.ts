"use client";

import { call } from "@/lib/auth";
import { orLockText } from "@/lib/lockRetry";

// 계정 찾기·비밀번호 재설정 API (고객 09, 회원 30-1~30-3, C-294~C-296, 구현 IM-368~IM-372, IM-517~IM-520).
// 본인인증 결과는 HttpOnly 쿠키 SHOP_IDV로만 넘어가고(IM-368 A), 결과를 쓴 응답이 그 쿠키를 지운다.

export type FoundEmail = { found: boolean; maskedEmail?: string; joinedAt?: string };

/** 아이디 찾기 (목적 FIND_EMAIL): 못 찾으면 found = false */
export function findEmail(): Promise<FoundEmail> {
  return call("/api/members/account/find-email", { method: "POST" });
}

/** 잠금만 풀기 (목적 UNLOCK_LOGIN, IM-370 A): 비밀번호·로그인 기기는 그대로 */
export function unlockAccount(): Promise<void> {
  return call("/api/members/account/unlock", { method: "POST" });
}

/** 재설정 링크 메일 요청: 가입 여부와 관계없이 언제나 202 (IM-372 A) */
export function requestResetLink(email: string): Promise<void> {
  return call("/api/members/account/password-reset/link", {
    method: "POST",
    body: JSON.stringify({ email }),
  });
}

/** 링크로 재설정 (잠금은 그대로, C-296 B) */
export function confirmResetLink(token: string, newPassword: string): Promise<void> {
  return call("/api/members/account/password-reset/link/confirm", {
    method: "POST",
    body: JSON.stringify({ token, newPassword }),
  });
}

/** 본인인증으로 재설정 (목적 RESET_PASSWORD, 잠금도 해제, C-296 B) */
export function resetByIdentity(newPassword: string): Promise<void> {
  return call("/api/members/account/password-reset/identity", {
    method: "POST",
    body: JSON.stringify({ newPassword }),
  });
}

/** 계정 찾기 오류 코드 → 화면 문구 */
export function recoveryErrorText(code: string | undefined): string {
  switch (code) {
    case "PASSWORD_RULE_VIOLATION":
      return "Your new password doesn't meet the rules below.";
    case "PASSWORD_REUSED":
      return "You can't reuse your current or previous password.";
    case "IDENTITY_VERIFICATION_INVALID":
    case "IDENTITY_VERIFICATION_FAILED":
      return "Your verification has expired or was already used. Please verify again.";
    case "MEMBER_NOT_FOUND":
      return "We couldn't find an account for this verification.";
    case "MEMBER_NOT_ACTIVE":
      return "This account can't be changed online. Please contact Customer Service.";
    case "INVALID_REQUEST":
      return "This account doesn't use an email sign-in. Please contact Customer Service.";
    default:
      return orLockText(code, "Something went wrong. Please try again in a moment.");
  }
}
