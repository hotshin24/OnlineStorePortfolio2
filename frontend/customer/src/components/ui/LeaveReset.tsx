"use client";

import { Fragment, useEffect, useRef, useState, type ReactNode } from "react";

/** 쪽을 떠나면 안의 입력을 비운다 (새 공용). 로그인하지 않고도 개인정보를 적는 쪽에 두른다 */
export function LeaveReset({ children }: { children: ReactNode }) {
  const [n, setN] = useState(0);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  useEffect(() => {
    clearTimeout(timer.current);   // 개발 모드의 "떼었다 바로 붙이기"는 떠난 것이 아니다
    return () => {
      timer.current = setTimeout(() => setN((x) => x + 1), 0);
    };
  }, []);
  return <Fragment key={n}>{children}</Fragment>;
}
