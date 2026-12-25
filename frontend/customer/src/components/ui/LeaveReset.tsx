"use client";

import { Fragment, useEffect, useState, type ReactNode } from "react";

/**
 * 쪽을 떠나면 안의 입력을 비운다 (새 공용). 로그인하지 않고도 개인정보를 적는 쪽에 두른다.
 * 비우기를 뒤로 미루지 않고 떠나는 자리에서 한다.
 * (개발 모드는 처음 붙일 때 한 번 떼었다 붙여 빈 입력을 한 번 더 그릴 뿐이다)
 */
export function LeaveReset({ children }: { children: ReactNode }) {
  const [n, setN] = useState(0);
  useEffect(() => {
    const clear = () => setN((x) => x + 1);
    // 다른 사이트로 갔다가 돌아와 브라우저가 화면을 통째로 되살린 때
    const back = (e: PageTransitionEvent) => e.persisted && clear();
    window.addEventListener("pageshow", back);
    return () => {
      window.removeEventListener("pageshow", back);
      clear();
    };
  }, []);
  return <Fragment key={n}>{children}</Fragment>;
}
