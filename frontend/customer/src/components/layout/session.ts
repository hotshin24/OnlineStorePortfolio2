"use client";

import { useEffect, useSyncExternalStore } from "react";
import { channelFromUserAgent } from "@/lib/channel";

// 회원 로그인 상태 (구현 IM-382 A): 앱을 열 때 재발급 API를 한 번 불러 성공하면 로그인.
// 리프레시 토큰은 HttpOnly 쿠키(IM-25 A)라 화면이 읽지 못하고, 액세스 토큰은 메모리에만 둔다.
export type Session = { status: "unknown" | "signedIn" | "signedOut"; accessToken?: string };

let state: Session = { status: "unknown" };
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
      set({ status: "signedIn", accessToken: (await res.json()).accessToken });
      return;
    }
    // 다른 탭이 같은 순간 재발급하면 409 REFRESH_RETRY: 잠깐 뒤 한 번 더 (C-111 B)
    if (res.status === 409 && retry) {
      await new Promise((r) => setTimeout(r, 1500));
      return refresh(false);
    }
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
    () => state,
  );
}
