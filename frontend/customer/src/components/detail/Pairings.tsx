"use client";

import { useSearchParams } from "next/navigation";
import type { Pairing } from "@/lib/displayTypes";
import { ProductCard } from "@/components/product/ProductCard";
import form from "@/components/ui/Form.module.css";
import styles from "@/app/products/[styleNo]/page.module.css";

// 어울리는 상품 (P1, IM-1571 A): 지금 고른 컬러에 담당자가 고른 것만. 모자라도 다른 상품으로 채우지 않는다. 아래의 "You may also like"는 따로 그대로 있다.
// 고른 컬러는 상세가 주소(?color=)에 적으므로 거기서 읽는다.
export function Pairings({ pairings, colors, first }: { pairings: Pairing[]; colors: { styleColorId?: number; colorCd?: string; colorDisplayNm?: string }[]; first: string | null }) {
  const cd = useSearchParams().get("color");
  const color = colors.find((c) => c.colorCd === cd) ?? colors[0];
  const items = pairings.find((p) => p.styleColorId === color?.styleColorId)?.items ?? [];
  return (
    <>
      <p className={form.srOnly} role="status">
        {cd !== first && items.length > 0 && `Showing items to wear with ${color?.colorDisplayNm}`}
      </p>
      {items.length > 0 && (
        <section className={`container ${styles.pairings}`} aria-labelledby="pairings-title">
          <h2 id="pairings-title" className={styles.relatedTitle}>
            Wear it with
          </h2>
          <ul className={styles.relatedGrid}>
            {items.map((p) => (
              <li key={`${p.styleId}-${p.featuredStyleColorId ?? ""}`}>
                <ProductCard product={p} firstColorId={p.featuredStyleColorId} from={{ source: "RECOMMENDATION" }} />
              </li>
            ))}
          </ul>
        </section>
      )}
    </>
  );
}
