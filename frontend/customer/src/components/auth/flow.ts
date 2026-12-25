"use client";

import { useRouter } from "next/navigation";
import type { MouseEvent } from "react";
import { afterSignIn } from "@/lib/paying";
import { useShell } from "@/components/layout/ShellProvider";

// 로그인·가입이 끝난 뒤와 서로 오갈 때의 동작 (구현 IM-467 A).
// 팝업이면 팝업을 닫고 보던 쪽에 남는다(next가 있으면 그 주소로, 예: Checkout에서 열면 /checkout).
// 쪽(/login, /join 주소로 바로 들어옴)이면 next 주소로, 없으면 메인으로 간다.
export function authHref(mode: "login" | "join", next: string | null): string {
  return `/${mode}${next ? `?next=${encodeURIComponent(next)}` : ""}`;
}

export function useAuthFlow(modal: boolean, next: string | null) {
  const router = useRouter();
  const { closeAuth, openAuth } = useShell();
  return {
    finish() {
      if (modal) {
        closeAuth();
        const to = afterSignIn(next);
        if (to) router.push(to);
      } else router.push(afterSignIn(next) ?? "/");
    },
    /** 로그인 ↔ 가입 링크: 팝업이면 같은 자리에서 바꾸고, 쪽이면 주소로 이동 */
    switchProps(mode: "login" | "join") {
      const href = authHref(mode, next);
      return modal
        ? {
            href,
            onClick: (e: MouseEvent) => {
              e.preventDefault();
              openAuth(mode, next);
            },
          }
        : { href };
    },
  };
}
