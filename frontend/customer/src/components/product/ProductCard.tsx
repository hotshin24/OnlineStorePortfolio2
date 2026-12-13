"use client";

import Image from "next/image";
import Link from "next/link";
import { useId, useState } from "react";
import { mediaSrc } from "@/config/site";
import { formatPrice } from "@/lib/format";
import { productHref, type ProductCardData } from "@/lib/product";
import { addToBag } from "@/components/layout/bag";
import { useShell } from "@/components/layout/ShellProvider";
import styles from "./ProductCard.module.css";

// 상품 카드 (시안 sliderNew li, 구현 IM-356 B): 컬러를 고르고 사이즈를 골라 카드에서 바로 담는다.
// 메인 New In 줄과 상품 목록 쪽이 같이 쓴다. 판정(품절·구매 가능)은 서버 응답 그대로.
export function ProductCard({ product }: { product: ProductCardData }) {
  const colors = product.colors ?? [];
  const [colorIdx, setColorIdx] = useState(0);
  const [skuId, setSkuId] = useState<number | null>(null);
  const [added, setAdded] = useState(false);
  const { setBagOpen } = useShell();
  const sizeId = useId();
  const color = colors[colorIdx];
  const sizes = color?.sizes ?? [];
  const size = sizes.find((s) => s.skuId === skuId);
  const href = productHref(product.styleNo!);
  const price = size?.salePriceAmt ?? color?.salePriceAmt ?? product.salePriceAmt;
  const discount = color?.discountRt ?? 0;

  function pickColor(i: number) {
    setColorIdx(i);
    setSkuId(null);
    setAdded(false);
  }

  function add() {
    if (!size?.purchasable || size.skuId == null) return;
    addToBag(size.skuId);
    setAdded(true);
    setBagOpen(true);
  }

  return (
    <article className={styles.card}>
      <Link href={href} className={styles.media} tabIndex={-1} aria-hidden="true">
        {product.thumbnailUrl && (
          <Image src={mediaSrc(product.thumbnailUrl)!} alt="" fill sizes="(min-width: 1024px) 25vw, (min-width: 768px) 33vw, 45vw" unoptimized />
        )}
        {product.soldOut && <span className={styles.badge}>Sold out</span>}
      </Link>
      <h3 className={styles.name}>
        <Link href={href}>{product.styleNm}</Link>
      </h3>
      {colors.length > 0 && (
        <div className={styles.colors}>
          <ul className={styles.chips} aria-label="Colour">
            {colors.map((c, i) => (
              <li key={c.styleColorId}>
                <button
                  type="button"
                  className={styles.chip}
                  aria-pressed={i === colorIdx}
                  title={c.colorDisplayNm}
                  onClick={() => pickColor(i)}
                  style={c.swatchImageUrl ? { backgroundImage: `url(${mediaSrc(c.swatchImageUrl)})` } : { background: c.swatchHexVal ?? undefined }}
                >
                  <span className={styles.srOnly}>{c.colorDisplayNm}</span>
                </button>
              </li>
            ))}
          </ul>
          <p className={styles.colorName}>{color?.colorDisplayNm}</p>
        </div>
      )}
      <p className={styles.price}>
        {discount > 0 && color?.compareBasePriceAmt != null && (
          <s>
            <span className={styles.srOnly}>Was </span>
            {formatPrice(color.compareBasePriceAmt)}
          </s>
        )}
        <strong>{formatPrice(price)}</strong>
        {discount > 0 && <em>-{discount}%</em>}
      </p>
      {!product.soldOut && sizes.length > 0 && (
        <div className={styles.buy}>
          <label htmlFor={sizeId} className={styles.srOnly}>
            Size
          </label>
          <select
            id={sizeId}
            className={styles.size}
            value={skuId ?? ""}
            onChange={(e) => {
              setSkuId(e.target.value ? Number(e.target.value) : null);
              setAdded(false);
            }}
          >
            <option value="">Size</option>
            {sizes.map((s) => (
              <option key={s.skuId} value={s.skuId} disabled={!s.purchasable}>
                {s.sizeCd}
                {s.soldOut ? " — Sold out" : !s.purchasable ? " — Unavailable" : ""}
              </option>
            ))}
          </select>
          <button type="button" className={styles.add} disabled={!size?.purchasable} onClick={add}>
            Add to Bag
          </button>
        </div>
      )}
      <p className={styles.srOnly} aria-live="polite">
        {added ? `${product.styleNm} added to your bag` : ""}
      </p>
    </article>
  );
}
