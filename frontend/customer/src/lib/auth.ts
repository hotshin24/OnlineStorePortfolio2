"use client";

import { channelFromUserAgent } from "@/lib/channel";

// 회원 인증 API 호출 (고객 06, 구현 IM-462~IM-466). 리프레시 토큰은 HttpOnly 쿠키라 화면이 다루지 않는다 (IM-25 A).

export type ApiError = { status: number; code?: string; detail?: string };

function channel() {
  return channelFromUserAgent(navigator.userAgent);
}

async function call<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await fetch(path, {
    ...init,
    credentials: "same-origin",
    headers: {
      "X-Sales-Channel": channel(),
      ...(init.body ? { "Content-Type": "application/json" } : {}),
      ...init.headers,
    },
  });
  if (!res.ok) {
    let body: { code?: string; detail?: string } = {};
    try {
      body = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw {
      status: res.status,
      code: body.code,
      detail: body.detail,
    } satisfies ApiError;
  }
  return (res.status === 204 ? undefined : await res.json()) as T;
}

/** 이 브라우저의 기기 식별값: 처음 로그인할 때 한 번 만들어 둔다 (기기·세션 행, C-205 A) */
function deviceIdentifier(): string {
  const KEY = "monowave.device";
  let id = localStorage.getItem(KEY);
  if (!id) {
    id = crypto.randomUUID();
    localStorage.setItem(KEY, id);
  }
  return id;
}

export type LoginResult = {
  accessToken: string;
  identityReverificationRequired: boolean;
};

export function login(email: string, password: string): Promise<LoginResult> {
  return call<LoginResult>("/api/members/login", {
    method: "POST",
    body: JSON.stringify({
      email,
      password,
      deviceIdentifier: deviceIdentifier(),
    }),
  });
}

export function logout(): Promise<void> {
  return call<void>("/api/members/token/logout", { method: "POST" });
}

export type ConsentItem = { item: string; agreed: boolean };

export function signup(
  email: string,
  password: string,
  nickname: string,
  consents: ConsentItem[],
): Promise<{ memberNo: string }> {
  return call("/api/members/signup", {
    method: "POST",
    body: JSON.stringify({
      email,
      password,
      nickname: nickname || null,
      consents,
    }),
  });
}

/** 가입 진행 쿠키의 본인인증 결과 (구현 IM-463 A) */
export type JoinIdentity = {
  maskedName: string;
  birthDate: string;
  maskedMobilePhone: string;
  under14: boolean;
  alreadyMember: boolean;
  maskedEmail: string | null;
};

export function joinIdentity(): Promise<JoinIdentity> {
  return call<JoinIdentity>("/api/members/signup/identity");
}

/** 안전한 돌아갈 주소: 이 사이트 안의 경로만 (열린 리다이렉트 막기) */
export function safeNext(next: string | null | undefined): string {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : "/";
}
