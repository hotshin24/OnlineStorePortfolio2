import Image from "next/image";
import Link from "next/link";
import { mediaSrc } from "@/config/site";
import { productHref, type PartOfSetData, type SetComponentData } from "@/lib/product";
import styles from "./SetLinks.module.css";

// 세트·낱개 구매 링크 (상품 PC-109 A·PC-157 A, 화면 결정은 태그 트리 ⑤): 구매 칸 아래.
// 세트 상품이면 고른 SKU(없으면 첫 세트 SKU)의 구성품, 낱개 상품이면 이 상품이 든 세트 목록.
export function SetIncludes({ components, setSkuId }: { components: SetComponentData[]; setSkuId: number | null }) {
  const first = components[0]?.setSkuId ?? null;
  const target = setSkuId != null && components.some((c) => c.setSkuId === setSkuId) ? setSkuId : first;
  const list = components.filter((c) => c.setSkuId === target);
  if (list.length === 0) return null;
  return (
    <section className={styles.box} aria-labelledby="set-includes">
      <h2 id="set-includes" className={styles.title}>
        Set includes
      </h2>
      <ul className={styles.list}>
        {list.map((c) => (
          <li key={`${c.setSkuId}-${c.pieceSn}`} className={styles.item}>
            {c.previewImageUrl ? (
              <Image className={styles.thumb} src={mediaSrc(c.previewImageUrl)!} alt="" width={64} height={80} unoptimized />
            ) : (
              <span className={styles.thumb} aria-hidden="true" />
            )}
            <div className={styles.text}>
              <p className={styles.name}>
                {c.displayNm}
                {(c.componentQty ?? 1) > 1 && <span className={styles.qty}> × {c.componentQty}</span>}
              </p>
              <p className={styles.meta}>
                {[c.colorDisplayNm, c.sizeCd].filter(Boolean).join(" · ")}
                {c.soldOut && <span className={styles.soldOut}> · Sold out</span>}
              </p>
              {c.linkStyleNo && (
                <Link className={styles.link} href={productHref(c.linkStyleNo, c.colorCd)}>
                  Shop this item
                </Link>
              )}
            </div>
          </li>
        ))}
      </ul>
    </section>
  );
}

export function PartOfSets({ sets }: { sets: PartOfSetData[] }) {
  if (sets.length === 0) return null;
  return (
    <section className={styles.box} aria-labelledby="part-of-sets">
      <h2 id="part-of-sets" className={styles.title}>
        Also in a set
      </h2>
      <ul className={styles.links}>
        {sets.map((s) => (
          <li key={s.styleNo}>
            <Link className={styles.link} href={productHref(s.styleNo!, s.colorCd)}>
              {s.styleNm}
              {s.colorDisplayNm ? ` [${s.colorDisplayNm}]` : ""}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
