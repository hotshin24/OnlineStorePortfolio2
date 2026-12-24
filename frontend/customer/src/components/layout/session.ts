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
  try {
    const res = await fetch("/api/members/token/refresh", {
      method: "POST",
      credentials: "same-origin",
      headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) },
    });
    if (res.ok) {
      const body = await res.json();
      set({
        status: "signedIn",
        accessToken: body.accessToken,
        identityReverificationRequired: body.identityReverificationRequired,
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
  } catch {
    // 백엔드가 꺼져 있으면 로그인하지 않은 것으로 본다
  }
  set({ status: "signedOut" });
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
  set({ status: "signedIn", accessToken, identityReverificationRequired });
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
