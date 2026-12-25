"use client";

import Link from "next/link";
import { useEffect, useId, useRef, useState, type CSSProperties } from "react";
import { mediaSrc } from "@/config/site";
import type { StoryImage, StoryProduct } from "@/lib/displayTypes";
import { formatPrice } from "@/lib/format";
import { productHref } from "@/lib/product";
import form from "./Form.module.css";
import styles from "./ShopImage.module.css";

// 상품이 표시된 사진 (S3, IM-1569 A). 점의 자리는 사진에 대한 비율(%)이라 PC와 모바일에서 같은 곳을 가리킨다.
// 상품이 내려가 products에 없으면 점도 그리지 않는다. 같은 상품이 아래 "Shop this story"에 카드로 모두 있다.
const inside = (n: number) => n >= 0 && n <= 100;

export function ShopImage({ image, products, eager = false }: { image: StoryImage; products: StoryProduct[]; eager?: boolean }) {
  const id = useId();
  const [open, setOpen] = useState<number | null>(null);
  const root = useRef<HTMLDivElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const tags = image.tags.flatMap((t) => {
    const product = products.find((p) => p.colors?.some((c) => c.styleColorId === t.styleColorId));
    const color = product?.colors?.find((c) => c.styleColorId === t.styleColorId);
    return product && color && inside(t.x) && inside(t.y) ? [{ ...t, product, color, name: `${product.styleNm}, ${color.colorDisplayNm}` }] : [];
  });
  const tag = tags.find((t) => t.styleColorId === open);

  const dot = (n: number) => `${id}-${n}`;
  const close = (back: boolean) => {
    if (back && open !== null) document.getElementById(dot(open))?.focus();
    setOpen(null);
  };

  useEffect(() => {
    if (open === null) return;
    panel.current?.focus({ preventScroll: true }); // 연 상자의 이름을 바로 듣고, 탭을 누르면 상자 안의 링크로 간다
    const away = (e: PointerEvent) => root.current?.contains(e.target as Node) || setOpen(null);
    document.addEventListener("pointerdown", away);
    return () => document.removeEventListener("pointerdown", away);
  }, [open]);

  const sizes = tag?.color.sizes ?? [];
  const soldOut = sizes.length > 0 && sizes.every((s) => s.soldOut);
  const can = sizes.some((s) => s.purchasable);
  const side: CSSProperties & Record<string, string> = tag
    ? { "--left": tag.x > 50 ? "auto" : `${tag.x}%`, "--right": tag.x > 50 ? `${100 - tag.x}%` : "auto", "--top": tag.y > 60 ? "auto" : `calc(${tag.y}% + 24px)`, "--bottom": tag.y > 60 ? `calc(${100 - tag.y}% + 24px)` : "auto" }
    : {};
  const thumb = mediaSrc(tag?.color.thumbnailUrl ?? tag?.product.thumbnailUrl);

  return (
    <figure className={styles.figure}>
      <div ref={root} className={styles.photo} onKeyDown={(e) => e.key === "Escape" && open !== null && (e.stopPropagation(), close(true))}>
        <div className={styles.frame}>
          <img src={mediaSrc(image.url)} alt={image.alt} width={image.width} height={image.height} loading={eager ? undefined : "lazy"} fetchPriority={eager ? "high" : undefined} />
          {tags.length > 0 && (
            <ul className={styles.dots} aria-label="Products in this photo">
              {tags.map((t) => (
                <li key={t.styleColorId}>
                  <button
                    type="button"
                    id={dot(t.styleColorId)}
                    className={styles.dot}
                    style={{ left: `${t.x}%`, top: `${t.y}%` }}
                    aria-expanded={open === t.styleColorId}
                    aria-controls={open === t.styleColorId ? `${id}-tag` : undefined}
                    aria-label={t.name}
                    onClick={() => setOpen(open === t.styleColorId ? null : t.styleColorId)}
                  />
                </li>
              ))}
            </ul>
          )}
        </div>
        {tag && (
          <div ref={panel} id={`${id}-tag`} className={styles.tag} style={side} role="group" aria-label={tag.name} tabIndex={-1}>
            {thumb ? <img src={thumb} alt="" width={60} height={60} /> : <span />}
            <div>
              <p>
                <Link href={productHref(tag.product.styleNo!, tag.color.colorCd)}>{tag.product.styleNm}</Link>
              </p>
              <p className={styles.sub}>
                {tag.color.colorDisplayNm}
                {tag.wornSize && ` · Model wears ${tag.wornSize}`}
              </p>
              {can ? (
                <p className={styles.price}>
                  {(tag.color.discountRt ?? 0) > 0 && tag.color.compareBasePriceAmt != null && (
                    <>
                      <s>
                        <span className={form.srOnly}>Was </span>
                        {formatPrice(tag.color.compareBasePriceAmt)}
                      </s>{" "}
                    </>
                  )}
                  {formatPrice(tag.color.salePriceAmt ?? tag.product.salePriceAmt)} {(tag.color.discountRt ?? 0) > 0 && <em>-{tag.color.discountRt}%</em>}
                </p>
              ) : (
                <p>{soldOut ? "Sold out" : "Not available to buy right now"}</p>
              )}
              {!can && tag.similarStyleNo && (
                <p>
                  <Link href={productHref(tag.similarStyleNo)}>See a similar item</Link>
                </p>
              )}
            </div>
            <button type="button" className={styles.close} aria-label="Close" onClick={() => close(true)}>
              ×
            </button>
          </div>
        )}
      </div>
      {image.caption && <figcaption className={styles.caption}>{image.caption}</figcaption>}
    </figure>
  );
}
