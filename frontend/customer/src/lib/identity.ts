"use client";

import { accessToken } from "@/components/layout/session";

// 본인인증 업체 어댑터 자리 (구현 IM-464 A). 지금은 가짜 업체(IM-24 A)라 화면 안 데모 창에서 완료를 누른다.
// 실제 업체를 계약하면 IdentityDialog의 데모 창 자리만 업체 창(팝업)을 여는 코드로 바꾼다. 시작·완료 API는 그대로.

export type IdentityMethod = "MOBILE_PHONE" | "SIMPLE_AUTHENTICATION";
export type IdentityPurpose =
  | "JOIN"
  | "FIND_EMAIL"
  | "RESET_PASSWORD"
  | "UNLOCK_LOGIN"
  | "UPDATE_IDENTITY_INFO";

/** ① 시작: 업체 거래번호를 받는다 */
export async function startVerification(
  method: IdentityMethod,
  purpose: IdentityPurpose,
): Promise<string> {
  const token = accessToken();
  const res = await fetch("/api/members/identity-verifications", {
    method: "POST",
    credentials: "same-origin",
    // 본인 정보 다시 인증(UPDATE_IDENTITY_INFO)은 로그인한 회원만 시작한다 (IM-377 A)
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: JSON.stringify({ method, purpose }),
  });
  if (!res.ok) throw new Error("start");
  return (await res.json()).transactionNo;
}

/** ③ 완료: 서버가 업체 결과를 조회해 기록하고 결과 쿠키(가입은 SHOP_JOIN)를 준다 */
export async function completeVerification(
  transactionNo: string,
): Promise<void> {
  const res = await fetch(
    `/api/members/identity-verifications/${encodeURIComponent(transactionNo)}/complete`,
    {
      method: "POST",
      credentials: "same-origin",
    },
  );
  if (!res.ok) throw new Error("complete");
}
