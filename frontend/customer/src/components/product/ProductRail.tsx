"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import type { FeaturedCard } from "@/lib/displayTypes";
import { ProductCard } from "./ProductCard";
import styles from "./ProductRail.module.css";

// 가로 스크롤 상품 줄 (시안 sliderNew + bxSlider, 구현 IM-357 A·IM-360 B): CSS scroll-snap, 라이브러리 없음.
// 화살표는 줄 양옆 바깥 세로 가운데(PC), 아래에 막대 페이저 (한 화면 = 한 쪽).
export function ProductRail({ products, label }: { products: FeaturedCard[]; label: string }) {
  const ref = useRef<HTMLUListElement>(null);
  const [page, setPage] = useState(0);
  const [pages, setPages] = useState(1);

  const measure = useCallback(() => {
    const el = ref.current;
    if (!el || el.clientWidth === 0) return; // 아직 그려지지 않음
    setPages(Math.max(1, Math.min(50, Math.round(el.scrollWidth / el.clientWidth))));
    setPage(Math.round(el.scrollLeft / el.clientWidth));
  }, []);

  useEffect(() => {
    measure();
    const el = ref.current;
    el?.addEventListener("scroll", measure, { passive: true });
    window.addEventListener("resize", measure);
    return () => {
      el?.removeEventListener("scroll", measure);
      window.removeEventListener("resize", measure);
    };
  }, [measure]);

  const go = (p: number) => {
    const el = ref.current;
    if (!el) return;
    const n = Math.min(Math.max(p, 0), pages - 1);
    el.scrollTo({ left: n * el.clientWidth, behavior: "smooth" });
  };

  return (
    <div className={styles.rail}>
      <ul ref={ref} className={styles.list} aria-label={label}>
        {products.map((p) => (
          <li key={p.styleId} className={styles.item}>
            <ProductCard product={p} sizeOpen="float" firstColorId={p.featuredStyleColorId} />
          </li>
        ))}
      </ul>
      <button type="button" className={`${styles.arrow} ${styles.prev}`} onClick={() => go(page - 1)} disabled={page === 0}>
        <span className={styles.srOnly}>Previous {label}</span>
      </button>
      <button type="button" className={`${styles.arrow} ${styles.next}`} onClick={() => go(page + 1)} disabled={page >= pages - 1}>
        <span className={styles.srOnly}>Next {label}</span>
      </button>
      {pages > 1 && (
        <div className={styles.pager}>
          {Array.from({ length: pages }, (_, i) => (
            <button key={i} type="button" className={styles.bar} aria-current={i === page} onClick={() => go(i)}>
              <span className={styles.srOnly}>
                Page {i + 1} of {pages}
              </span>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
