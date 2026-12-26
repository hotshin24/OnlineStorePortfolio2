"use client";

import { useSearchParams } from "next/navigation";
import type { Relation, Relations } from "@/lib/displayTypes";
import { ProductCard } from "@/components/product/ProductCard";
import form from "@/components/ui/Form.module.css";
import styles from "@/app/products/[styleNo]/page.module.css";

/** 유형의 기본 말. 담당자가 제목을 적었으면 그것을 쓴다 */
const TITLE: Record<string, string> = { COORDINATION: "Wear it with", SETUP_PAIR: "Complete the set", SUBSTITUTE: "Available instead", SUCCESSOR: "The newer version" };

// 담당자가 고른 연관 상품 (P1, IM-1571 A): 지금 고른 컬러의 것만. 모자라도 다른 상품으로 채우지 않는다. 아래의 "You may also like"는 따로 그대로 있다.
// 고른 컬러는 상세가 주소(?color=)에 적으므로 거기서 읽는다. 모르는 유형은 건너뛴다.
export function Pairings({ relations, colors, first }: { relations: Relations; colors: { colorCd?: string; colorDisplayNm?: string }[]; first: string | null }) {
  const cd = useSearchParams().get("color");
  const color = colors.find((c) => c.colorCd === cd) ?? colors[0];
  const groups = new Map<string, Relation[]>();
  for (const r of relations[color?.colorCd ?? ""] ?? []) {
    const title = r.title || TITLE[r.type];
    if (title) groups.set(title, [...(groups.get(title) ?? []), r]);
  }
  return (
    <>
      <p className={form.srOnly} role="status">
        {cd !== first && groups.size > 0 && `Showing items to wear with ${color?.colorDisplayNm}`}
      </p>
      {[...groups].map(([title, rows], i) => (
        <section key={title} className={`container ${styles.pairings}`} aria-labelledby={`pairings-${i}`}>
          <h2 id={`pairings-${i}`} className={styles.relatedTitle}>
            {title}
          </h2>
          <ul className={styles.relatedGrid}>
            {rows.map(({ product: p, colorCd }) => {
              const open = p.colors?.find((c) => c.colorCd === colorCd)?.styleColorId;
              return (
                <li key={`${p.styleId}-${colorCd ?? ""}`}>
                  <ProductCard product={p} firstColorId={open} from={{ source: "RECOMMENDATION" }} />
                </li>
              );
            })}
          </ul>
        </section>
      ))}
    </>
  );
}
