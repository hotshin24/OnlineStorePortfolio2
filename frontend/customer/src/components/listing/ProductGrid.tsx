"use client";

import { useEffect, useRef, useState } from "react";
import { LIST_PATH_PARAM } from "@/config/display";
import { channelFromUserAgent } from "@/lib/channel";
import { LIST_PAGE_SIZE, type Gender, type ProductSort } from "@/lib/product";
import type { FeaturedCard, FeaturedPage } from "@/lib/displayTypes";
import type { SearchSort } from "@/lib/search";
import { ProductCard } from "@/components/product/ProductCard";
import styles from "./ProductGrid.module.css";

// 상품 목록 격자와 더 보기 (고객 03, IM-395 A). 첫 40개는 서버가 넘기고, 버튼을 누르면 같은 조건의 다음 40개를 커서로 읽어 붙인다(IM-35 B).
// 조건(분류·성별·정렬)이 바뀌면 부모가 key를 바꿔 처음부터 다시 그린다.
// exhibition: 기획전의 탭 (3차, IM-1565 A). 같은 스타일의 두 컬러가 따로 올 수 있어 컬러까지 보고 겹침을 거른다.
const keyOf = (p: FeaturedCard) => `${p.styleId}-${p.featuredStyleColorId ?? ""}`;
type Props = {
  heading?: string;
  exhibition?: { no: string; sectionId: number };
  initialItems: FeaturedCard[];
  initialCursor: string | null;
  total: number;
  /** 검색한 말 (3차) */
  search?: string;
  query: { category: string | null; gender: Gender | null; sort: ProductSort | SearchSort | null };
};

export function ProductGrid({ initialItems, initialCursor, total, query, heading = "Products", exhibition, search }: Props) {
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
    const qs = new URLSearchParams({ size: String(LIST_PAGE_SIZE), cursor });
    if (query.sort) qs.set("sort", query.sort);
    if (query.category) qs.set(LIST_PATH_PARAM, query.category);
    if (query.gender) qs.set("gender", query.gender);
    if (search) qs.set("q", search);
    try {
      const res = await fetch(`/api/${exhibition ? `exhibitions/${exhibition.no}/sections/${exhibition.sectionId}/products` : search ? "search" : "products"}?${qs}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
      if (exhibition && res.status === 404) {
        setCursor(null);
        return setError("This exhibition has ended.");
      }
      if (!res.ok) throw new Error(String(res.status));
      const page = (await res.json()) as FeaturedPage;
      const firstNew = items.length;
      // 같은 스타일이 두 번 오지 않게 (커서 사이에 데이터가 바뀐 경우)
      const seen = new Set(items.map(keyOf));
      const added = (page.items ?? []).filter((p) => !seen.has(keyOf(p)));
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
      <h2 className={styles.heading}>{heading}</h2>
      <ul ref={listRef} className={styles.grid}>
        {items.map((p, i) => (
          <li key={keyOf(p)}>
            <ProductCard product={p} eager={i < 4} firstColorId={p.featuredStyleColorId} from={exhibition && { source: "EXHIBITION", exhibitionNo: exhibition.no }} />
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
