"use client";

import { useRef } from "react";
import type { ProductCardData } from "@/lib/product";
import { ProductCard } from "./ProductCard";
import styles from "./ProductRail.module.css";

// 가로 스크롤 상품 줄 (시안 sliderNew, 구현 IM-357 A): CSS scroll-snap, 라이브러리 없음. PC에는 좌우 버튼
export function ProductRail({ products, label }: { products: ProductCardData[]; label: string }) {
  const ref = useRef<HTMLUListElement>(null);
  const move = (dir: 1 | -1) => ref.current?.scrollBy({ left: dir * ref.current.clientWidth, behavior: "smooth" });

  return (
    <div className={styles.rail}>
      <ul ref={ref} className={styles.list} aria-label={label}>
        {products.map((p) => (
          <li key={p.styleId} className={styles.item}>
            <ProductCard product={p} />
          </li>
        ))}
      </ul>
      <div className={styles.arrows}>
        <button type="button" onClick={() => move(-1)} aria-label={`Previous ${label}`}>
          ‹
        </button>
        <button type="button" onClick={() => move(1)} aria-label={`Next ${label}`}>
          ›
        </button>
      </div>
    </div>
  );
}
