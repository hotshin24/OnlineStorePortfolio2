"use client";

import { useEffect, useSyncExternalStore } from "react";
import { clearAiStorage } from "@/lib/aiRun";
import { channelFromUserAgent } from "@/lib/channel";

// 회원 로그인 상태 (구현 IM-382 A): 앱을 열 때 재발급 API를 한 번 불러 성공하면 로그인.
// 리프레시 토큰은 HttpOnly 쿠키(IM-25 A)라 화면이 읽지 못하고, 액세스 토큰은 메모리에만 둔다.
// identityReverificationRequired: 휴대폰 본인인증을 다시 해야 하는 회원 (C-15, 구현 IM-379 B·IM-465 A)
export type Session = {
  status: "unknown" | "signedIn" | "signedOut";
  accessToken?: string;
  identityReverificationRequired?: boolean;
  /** 로그인한 회원의 번호. 화면이 앞 사람의 내용을 다음 사람에게 보이지 않으려고 쓴다. 저절로 풀린 뒤에도 남는다 */
  owner?: string;
  /** 로그인이 저절로 풀림(기한 등). 직접 로그아웃한 것은 아님 (STB-97) */
  expired?: boolean;
};

const UNKNOWN: Session = { status: "unknown" };
let state: Session = UNKNOWN;
let started = false;
const listeners = new Set<() => void>();

function set(next: Session) {
  state = next;
  listeners.forEach((l) => l());
}

async function refresh(retry: boolean): Promise<void> {
  const before = state;
  try {
    const res = await fetch("/api/members/token/refresh", {
      method: "POST",
      credentials: "same-origin",
      headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) },
    });
    if (res.ok) {
      const body = await res.json();
      if (state !== before) return;   // 기다리는 사이 로그인하거나 로그아웃했으면 그쪽이 맞다
      set({
        status: "signedIn",
        accessToken: body.accessToken,
        identityReverificationRequired: body.identityReverificationRequired,
        owner: memberOf(body.accessToken) ?? undefined,
      });
      return;
    }
    // 다른 탭이 같은 순간 재발급하면 409 REFRESH_RETRY: 잠깐 뒤 한 번 더 (C-111 B)
    if (res.status === 409 && retry) {
      await new Promise((r) => setTimeout(r, 1500));
      return refresh(false);
    }
    // 로그인이 저절로 풀림(기한, 다른 기기에서 로그아웃): 같은 탭의 다음 사람에게 앞 사람의 질문이 이어지지 않게 지운다. 서버 오류(5xx)면 아직 모르므로 둔다
    if (res.status < 500) clearAiStorage();
    else if (before.status === "signedIn") return;
  } catch {
    // 백엔드가 꺼져 있으면 로그인하지 않은 것으로 본다. 이미 로그인한 화면은 그대로 둔다
    if (before.status === "signedIn") return;
  }
  if (state === before) set(before.status === "signedIn" ? { status: "signedOut", expired: true, owner: before.owner } : { status: "signedOut" });
}

let renewing: Promise<void> | null = null;

/** 토큰의 회원 번호. 읽지 못하면 null */
export function memberOf(token: string | undefined): string | null {
  try {
    return JSON.parse(atob(token!.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))).sub ?? null;
  } catch {
    return null;
  }
}

/**
 * 회원 토큰으로 보내고, 토큰이 만료됐으면(15분) 새로 받아 한 번만 다시 보낸다.
 * 401 UNAUTHORIZED는 서버가 처리하기 전에 막은 것이라 다시 보내도 두 번 처리되지 않는다. 비밀번호가 틀린 401은 코드가 달라 다시 보내지 않는다.
 * 다른 탭에서 다른 회원으로 로그인했으면 그 회원의 이름으로 보내지 않는다.
 */
export async function withToken(request: (token: string | null) => Promise<Response>): Promise<Response> {
  const used = accessToken();
  const res = await request(used);
  if (!used || res.status !== 401) return res;
  const body = await res.clone().json().catch(() => null);
  if (body?.code !== "UNAUTHORIZED") return res;
  if (accessToken() === used) {
    renewing ??= refresh(true).finally(() => (renewing = null));   // 여러 요청이 함께 만료되어도 한 번만 받는다
    await renewing;
  }
  const next = accessToken();
  if (!next || next === used) return res;
  const who = memberOf(used);
  if (who === null || memberOf(next) !== who) {
    clearAiStorage();
    return res;
  }
  return request(next);
}

/** 로그인 상태. 처음 쓰는 컴포넌트가 재발급을 한 번 시작한다 */
export function useSession(): Session {
  useEffect(() => {
    if (!started) {
      started = true;
      void refresh(true);
    }
  }, []);
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state,
    // 서버 그림과 하이드레이션은 언제나 "모름"으로 맞춘다. 헤더가 재발급을 먼저 끝내도 쪽 하이드레이션이 어긋나지 않는다
    () => UNKNOWN,
  );
}

/** 로그인·가입 뒤 (구현 IM-462 A): 받은 액세스 토큰으로 로그인 상태를 바꾼다 */
export function signedIn(
  accessToken: string,
  identityReverificationRequired: boolean,
): void {
  started = true;
  clearAiStorage();   // 앞에 누가 썼든 새로 로그인하면 도우미는 빈 화면에서 시작한다
  set({ status: "signedIn", accessToken, identityReverificationRequired, owner: memberOf(accessToken) ?? undefined });
}

/** 로그아웃 (구현 IM-466 A) */
export function signedOut(): void {
  started = true;
  set({ status: "signedOut" });
}

/** 회원 API 머리글용 액세스 토큰 (메모리에만 있음). 로그인 전이면 null */
export function accessToken(): string | null {
  return state.status === "signedIn" ? (state.accessToken ?? null) : null;
}
