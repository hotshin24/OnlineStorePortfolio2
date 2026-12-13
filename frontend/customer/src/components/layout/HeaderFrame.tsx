"use client";

import { usePathname } from "next/navigation";
import { useEffect, useState, type ReactNode } from "react";
import styles from "./SiteHeader.module.css";

// 헤더 겉 상자 (구현 IM-361 A): 메인에서만 히어로 위에 겹쳐 투명 배경·흰 글자로 두고,
// 스크롤하거나 메뉴를 열거나 마우스를 올리면 다른 쪽과 같은 헤더 모양으로 바뀐다(CSS가 판정).
export function HeaderFrame({ children }: { children: ReactNode }) {
  const overlay = usePathname() === "/";
  const [atTop, setAtTop] = useState(true);

  useEffect(() => {
    if (!overlay) return;
    const onScroll = () => setAtTop(window.scrollY < 10);
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, [overlay]);

  const cls = [styles.header, overlay ? styles.overlay : "", overlay && atTop ? styles.clear : ""].join(" ");
  return <header className={cls}>{children}</header>;
}
