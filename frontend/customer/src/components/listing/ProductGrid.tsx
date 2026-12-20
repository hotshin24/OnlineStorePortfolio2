"use client";

import { useEffect, useRef, useState } from "react";
import { channelFromUserAgent } from "@/lib/channel";
import { LIST_PAGE_SIZE, type Gender, type ProductCardData, type ProductPage, type ProductSort } from "@/lib/product";
import { ProductCard } from "@/components/product/ProductCard";
import styles from "./ProductGrid.module.css";

// 상품 목록 격자와 더 보기 (고객 03, IM-395 A). 첫 40개는 서버가 넘기고, 버튼을 누르면 같은 조건의 다음 40개를 커서로 읽어 붙인다(IM-35 B).
// 조건(분류·성별·정렬)이 바뀌면 부모가 key를 바꿔 처음부터 다시 그린다.
type Props = {
  initialItems: ProductCardData[];
  initialCursor: string | null;
  total: number;
  query: { category: string | null; gender: Gender | null; sort: ProductSort };
};

export function ProductGrid({ initialItems, initialCursor, total, query }: Props) {
  const [items, setItems] = useState(initialItems);
  const [cursor, setCursor] = useState(initialCursor);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const listRef = useRef<HTMLUListElement>(null);
  const focusIndex = useRef<number | null>(null);

  // 키보드 사용자는 새로 붙은 첫 상품 이름으로 옮긴다 (그린 뒤에)
  useEffect(() => {
    if (focusIndex.current == null) return;
    listRef.current?.children[focusIndex.current]?.querySelector<HTMLAnchorElement>("h3 a")?.focus();
    focusIndex.current = null;
  }, [items]);

  async function loadMore() {
    if (!cursor || loading) return;
    setLoading(true);
    setError("");
    const qs = new URLSearchParams({ sort: query.sort, size: String(LIST_PAGE_SIZE), cursor });
    if (query.category) qs.set("category", query.category);
    if (query.gender) qs.set("gender", query.gender);
    try {
      const res = await fetch(`/api/products?${qs}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
      if (!res.ok) throw new Error(String(res.status));
      const page = (await res.json()) as ProductPage;
      const firstNew = items.length;
      // 같은 스타일이 두 번 오지 않게 (커서 사이에 데이터가 바뀐 경우)
      const seen = new Set(items.map((p) => p.styleId));
      const added = (page.items ?? []).filter((p) => !seen.has(p.styleId));
      if (added.length > 0) focusIndex.current = firstNew;
      setItems([...items, ...added]);
      setCursor(page.nextCursor ?? null);
    } catch {
      setError("We couldn't load more products. Please try again.");
    } finally {
      setLoading(false);
    }
  }

  return (
    <>
      {/* 화면에 안 보이는 제목: 쪽 제목(h1) 다음 카드 제목(h3)으로 건너뛰지 않게 (웹접근성) */}
      <h2 className={styles.heading}>Products</h2>
      <ul ref={listRef} className={styles.grid}>
        {items.map((p, i) => (
          <li key={p.styleId}>
            <ProductCard product={p} eager={i < 4} />
          </li>
        ))}
      </ul>
      <div className={styles.more}>
        <p className={styles.progress} aria-live="polite">
          Showing {items.length} of {Math.max(total, items.length)}
        </p>
        {cursor && (
          <button type="button" className={styles.button} onClick={loadMore} disabled={loading} aria-busy={loading}>
            {loading ? "Loading…" : "Load more"}
          </button>
        )}
        {error && (
          <p className={styles.error} role="alert">
            {error}
          </p>
        )}
      </div>
    </>
  );
}
