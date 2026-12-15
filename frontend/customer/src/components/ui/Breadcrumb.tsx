import Link from "next/link";
import styles from "./Breadcrumb.module.css";

// 공용 경로 표시 (프론트엔드 공통 규칙): 시안 nav ol, 마지막 칸은 현재 쪽(aria-current). 목록·상세·내 계정이 함께 쓴다.
export type Crumb = { label: string; href?: string };

export function Breadcrumb({ items, className }: { items: Crumb[]; className?: string }) {
  return (
    <nav className={`${styles.breadcrumb} ${className ?? ""}`} aria-label="Breadcrumb">
      <ol>
        {items.map((c, i) =>
          i === items.length - 1 || !c.href ? (
            <li key={`${i}-${c.label}`} aria-current={i === items.length - 1 ? "page" : undefined}>
              {c.label}
            </li>
          ) : (
            <li key={`${i}-${c.label}`}>
              <Link href={c.href}>{c.label}</Link>
            </li>
          ),
        )}
      </ol>
    </nav>
  );
}
