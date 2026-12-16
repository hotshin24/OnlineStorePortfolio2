"use client";

import Link from "next/link";
import { useState, type ReactNode } from "react";
import styles from "./SideMenu.module.css";

// 공용 왼쪽 메뉴 (프론트엔드 공통 규칙, 시안 aside): 모바일은 메뉴 이름 단추로 펼치고, 1024px부터 늘 보인다.
// 지금 쪽(active)은 부르는 쪽이 정한다. heading은 메뉴 제목, children은 메뉴 아래 덧붙일 것(내 계정의 Sign out).
export type SideMenuItem = { href: string; label: string; active: boolean };

export function SideMenu({
  id,
  toggleLabel,
  navLabel,
  heading,
  items,
  children,
}: {
  id: string;
  toggleLabel: string;
  navLabel: string;
  heading: ReactNode;
  items: SideMenuItem[];
  children?: ReactNode;
}) {
  const [open, setOpen] = useState(false);
  return (
    <aside>
      <button type="button" className={styles.toggle} aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
        {toggleLabel}
      </button>
      <div id={id} className={`${styles.menu} ${open ? styles.menuOpen : ""}`}>
        {heading}
        <nav aria-label={navLabel}>
          <ul className={styles.nav}>
            {items.map((m) => (
              <li key={m.href} className={m.active ? styles.active : undefined}>
                <Link href={m.href} aria-current={m.active ? "page" : undefined} onClick={() => setOpen(false)}>
                  {m.label}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
        {children}
      </div>
    </aside>
  );
}
