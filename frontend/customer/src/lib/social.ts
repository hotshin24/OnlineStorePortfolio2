"use client";

import { attributionBody, clearFirstVisit } from "@/lib/attribution";
import { call, deviceIdentifier, type ApiError, type ConsentItem } from "@/lib/auth";
import { memberCall } from "@/lib/order";
import { SOCIAL_WINDOW } from "@/lib/socialWindow";

// 소셜 로그인 호출 (고객 15, 회원 C-309, 구현 IM-925 A~IM-930 A).
// 시작 → 제공자 동의 쪽(데모는 백엔드 데모 쪽, IM-928 A) → /auth/callback → 돌아옴 API. 리프레시 토큰은 HttpOnly 쿠키.

export const PROVIDERS = ["KAKAO", "NAVER", "GOOGLE", "APPLE"] as const;
export type Provider = (typeof PROVIDERS)[number];

export const PROVIDER_NAME: Record<string, string> = {
  EMAIL: "Email",
  KAKAO: "Kakao",
  NAVER: "Naver",
  GOOGLE: "Google",
  APPLE: "Apple",
};

/** 로그인·가입(LOGIN)은 누구나, 연결(LINK)·탈퇴 전 재확인(REAUTH)은 로그인한 회원만 */
async function startUrl(provider: Provider, intent: "LOGIN" | "LINK" | "REAUTH", next: string | null): Promise<string> {
  const p = provider.toLowerCase();
  const r =
    intent === "LOGIN"
      ? await call<{ authorizeUrl: string }>(`/api/members/social/${p}/start`, {
          method: "POST",
          body: JSON.stringify({ next }),
        })
      : await memberCall<{ authorizeUrl: string }>(`/api/members/me/social/${p}/start`, {
          method: "POST",
          body: JSON.stringify({ intent, next }),
        });
  return r.authorizeUrl;
}

/** 쪽 이동으로 시작 (작은 창이 막혔을 때, 구현 IM-931 A의 대신 경로) */
export async function startSocial(provider: Provider, intent: "LOGIN" | "LINK" | "REAUTH", next: string | null): Promise<void> {
  window.location.assign(await startUrl(provider, intent, next));
}

/** 작은 창이 원래 쪽에 넘기는 값 (돌아온 주소의 provider·code·state·error) */
export type SocialReturn = { type: "monowave-social"; provider: string; code: string | null; state: string | null; error: string | null };

/**
 * 제공자 동의 화면을 작은 브라우저 창으로 열고 (구현 IM-931 A, 실제 업체 웹 로그인과 같은 방식) 돌아온 코드로 돌아옴 API를 부른다.
 * 창을 닫거나 취소하면 code "cancelled"로 거절. 창이 막히면 쪽 이동으로 대신하고(돌아오지 않음) null.
 * 창은 클릭 처리 안에서 바로 열어야 막히지 않으므로 시작 API보다 먼저 빈 창을 연다.
 */
export async function runSocial(provider: Provider, intent: "LOGIN" | "LINK" | "REAUTH", next: string | null): Promise<CallbackResult | null> {
  const w = 480, h = 640;
  const left = Math.max(0, window.screenX + (window.outerWidth - w) / 2);
  const top = Math.max(0, window.screenY + (window.outerHeight - h) / 2);
  const popup = window.open("about:blank", SOCIAL_WINDOW, `popup=yes,width=${w},height=${h},left=${left},top=${top}`);
  let url: string;
  try {
    url = await startUrl(provider, intent, next);
  } catch (e) {
    popup?.close();
    throw e;
  }
  if (!popup) {
    window.location.assign(url);
    return null;
  }
  popup.location.href = url;
  const back = await new Promise<SocialReturn | null>((resolve) => {
    const onMessage = (e: MessageEvent) => {
      if (e.origin !== window.location.origin || e.source !== popup || (e.data as SocialReturn)?.type !== "monowave-social") return;
      done(e.data as SocialReturn);
    };
    // 창이 닫힌 것을 본 뒤에도 잠깐 기다린다: 창은 결과를 보내고 바로 닫혀, 닫힘을 메시지보다 먼저 볼 수 있다 (WebKit)
    let closedAt = 0;
    const timer = window.setInterval(() => {
      if (!popup.closed) return;
      if (!closedAt) closedAt = Date.now();
      else if (Date.now() - closedAt > 800) done(null);
    }, 200);
    function done(v: SocialReturn | null) {
      window.clearInterval(timer);
      window.removeEventListener("message", onMessage);
      resolve(v);
    }
    window.addEventListener("message", onMessage);
  });
  if (!back || back.error || !back.code || !back.state) throw { status: 0, code: "cancelled" } satisfies ApiError;
  return socialCallback(back.provider || provider, back.code, back.state, deviceIdentifier());
}

/** 소셜 오류 문구 (작은 창 흐름과 돌아오는 쪽이 같이 씀) */
export function socialErrorText(code: string | undefined, provider: string): string {
  const name = PROVIDER_NAME[provider.toUpperCase()] ?? "the provider";
  switch (code) {
    case "cancelled":
      return `Sign-in with ${name} was cancelled. Nothing was changed.`;
    case "SOCIAL_ACCOUNT_IN_USE":
      return `This ${name} account is already connected to another MONOWAVE account.`;
    case "SOCIAL_REAUTH_REQUIRED":
      return `Please use the ${name} account connected to your MONOWAVE account.`;
    case "MEMBER_NOT_ACTIVE":
      return "This account cannot sign in. Please contact Customer Service.";
    default:
      return "We couldn't finish signing you in. Please try again.";
  }
}

export type CallbackResult = {
  result: "SIGNED_IN" | "SIGNUP_REQUIRED" | "LINKED" | "REAUTHED";
  provider: string;
  next: string | null;
  accessToken: string | null;
  identityReverificationRequired: boolean;
};

export function socialCallback(
  provider: string,
  code: string,
  state: string,
  deviceIdentifier: string,
): Promise<CallbackResult> {
  return call<CallbackResult>(
    `/api/members/social/${provider.toLowerCase()}/callback`,
    {
      method: "POST",
      body: JSON.stringify({ code, state, deviceIdentifier }),
    },
  );
}

export type SocialSignupPreview = {
  provider: string;
  maskedEmail: string | null;
  emailRequired: boolean;
  nickname: string | null;
};

export function socialSignupPreview(): Promise<SocialSignupPreview> {
  return call<SocialSignupPreview>("/api/members/signup/social");
}

export function socialSignup(
  email: string | null,
  nickname: string,
  consents: ConsentItem[],
  deviceIdentifier: string,
): Promise<{
  accessToken: string;
  identityReverificationRequired: boolean;
}> {
  return call<{ accessToken: string; identityReverificationRequired: boolean }>(
    "/api/members/signup/social",
    {
      method: "POST",
      body: JSON.stringify({
        email,
        nickname: nickname || null,
        consents,
        attribution: attributionBody(),
        deviceIdentifier,
      }),
    },
  ).then((r) => {
    clearFirstVisit();
    return r;
  });
}

export type LoginMethod = {
  loginTypeCd: string;
  connected: boolean;
  connectedAt: string | null;
  lastLoginAt: string | null;
  pendingRevoke: boolean;
};

export function loginMethods(): Promise<LoginMethod[]> {
  return memberCall<LoginMethod[]>("/api/members/me/login-methods");
}

export function unlinkLoginMethod(provider: string): Promise<LoginMethod[]> {
  return memberCall<LoginMethod[]>(
    `/api/members/me/login-methods/${provider.toLowerCase()}`,
    { method: "DELETE" },
  );
}
