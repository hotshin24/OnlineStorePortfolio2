"use client";

import Image from "next/image";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { AI_STUDIO_ON } from "@/config/aiStudio";
import { mediaSrc, navTiles } from "@/config/site";
import { assetKey, categoryHref, type CategoryNode } from "@/lib/category";
import { AiStudioLink } from "./AiStudioLink";
import { useShell } from "./ShellProvider";
import { useCategoryRecovery } from "./useCategoryRecovery";
import type { SalesChannel } from "@/lib/channel";
import styles from "./MegaMenu.module.css";

// 시안 헤더의 부서별 메가 메뉴 (IM-336 A). 메뉴 축은 관리 분류 대분류 (IM-347 A).
// 시안의 체크박스 토글 대신 button + aria-expanded라 키보드로 열고 Esc로 닫는다.
export function MegaMenu({ tree: initialTree, channel, links = [] }: { tree: CategoryNode[]; channel: SalesChannel; links?: { href: string; label: string }[] }) {
  const { tree, retry } = useCategoryRecovery(initialTree, channel);
  const { menuOpen, setMenuOpen } = useShell();
  const [open, setOpen] = useState<string | null>(null);
  const navRef = useRef<HTMLElement>(null);
  // 링크를 누르면 패널과 모바일 메뉴를 닫는다
  const close = () => {
    setOpen(null);
    setMenuOpen(false);
  };

  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      if (e.key === "Escape") {
        setOpen(null);
        setMenuOpen(false);
      }
    }
    function onClick(e: MouseEvent) {
      if (navRef.current && !navRef.current.contains(e.target as Node))
        setOpen(null);
    }
    document.addEventListener("keydown", onKey);
    document.addEventListener("click", onClick);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.removeEventListener("click", onClick);
    };
  }, [setMenuOpen]);

  return (
    <nav
      id="primary-nav"
      ref={navRef}
      className={`${styles.nav} ${menuOpen ? styles.navOpen : ""}`}
      aria-label="Main"
    >
      <ul
        className={`container ${styles.navList}`}
        onMouseLeave={() => setOpen(null)}
      >
        {tree.length === 0 && <li><button type="button" onClick={retry}>Reload shop categories</button></li>}
        {tree.map((top) => {
          const expanded = open === top.pathKey;
          const tiles = navTiles[assetKey(top.pathKey)];
          return (
            <li
              key={top.pathKey}
              className={styles.navItem}
              onMouseEnter={() => setOpen(top.pathKey ?? null)}
            >
              <button
                type="button"
                className={styles.trigger}
                aria-expanded={expanded}
                aria-controls={`mega-${top.pathKey}`}
                onClick={() => setOpen(expanded ? null : (top.pathKey ?? null))}
              >
                {top.name}
              </button>
              <div
                id={`mega-${top.pathKey}`}
                className={styles.panel}
                hidden={!expanded}
              >
                <div className={`container ${styles.panelInner}`}>
                  <div className={styles.catBlock}>
                    <Link
                      className={styles.seeAll}
                      href={categoryHref(top.pathKey!)}
                      onClick={close}
                    >
                      See all {top.name}
                    </Link>
                    <ul className={styles.columns}>
                      {(top.children ?? []).map((mid) => (
                        <li key={mid.pathKey} className={styles.group}>
                          <Link
                            className={styles.groupTitle}
                            href={categoryHref(mid.pathKey!)}
                            onClick={close}
                          >
                            {mid.name}
                          </Link>
                          <ul>
                            {(mid.children ?? []).map((leaf) => (
                              <li key={leaf.pathKey}>
                                <Link
                                  href={categoryHref(leaf.pathKey!)}
                                  onClick={close}
                                >
                                  {leaf.name}
                                </Link>
                              </li>
                            ))}
                          </ul>
                        </li>
                      ))}
                    </ul>
                  </div>
                  {tiles && (
                    <div className={styles.tiles}>
                      {tiles.map((t) => (
                        <Link key={t.href} className={styles.tile} onClick={close} href={t.href}>
                          <Image src={mediaSrc(t.image)!} alt={t.alt} width={240} height={300} unoptimized />
                          <span>{t.label}</span>
                        </Link>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            </li>
          );
        })}
        {AI_STUDIO_ON && (
          <li className={`${styles.navItem} ${styles.studio}`}>
            <AiStudioLink className={styles.trigger} onClick={close} />
          </li>
        )}
        {/* 진행 중인 기획전과 게시 중인 이야기가 있을 때만 (3차, IM-1564 A·1568 A) */}
        {links.map((l) => (
          <li key={l.href} className={styles.navItem} onMouseEnter={() => setOpen(null)}>
            <Link className={`${styles.trigger} ${styles.plain}`} href={l.href} onClick={close}>
              {l.label}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}
