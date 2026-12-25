"use client";

import { Fragment, useEffect, useState, type ReactNode } from "react";

/**
 * 쪽을 떠나면 안의 입력을 비운다 (새 공용). 로그인하지 않고도 개인정보를 적는 쪽에 두른다.
 * 비우기를 뒤로 미루지 않고 떠나는 자리에서 한다.
 * 개발 모드는 붙이자마자 한 번 떼었다 붙인다. 그것은 떠난 것이 아니라 건너뛴다 (주소의 재설정 표시를 읽고 지운 화면이 새로 그려지면 표시를 잃는다)
 */
export function LeaveReset({ children }: { children: ReactNode }) {
  const [n, setN] = useState(0);
  useEffect(() => {
    const clear = () => setN((x) => x + 1);
    // 다른 사이트로 갔다가 돌아와 브라우저가 화면을 통째로 되살린 때
    const back = (e: PageTransitionEvent) => e.persisted && clear();
    window.addEventListener("pageshow", back);
    let fresh = process.env.NODE_ENV === "development";
    if (fresh) setTimeout(() => (fresh = false), 0);
    return () => {
      window.removeEventListener("pageshow", back);
      if (!fresh) clear();
    };
  }, []);
  return <Fragment key={n}>{children}</Fragment>;
}
