"use client";

import Image from "next/image";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { addToBag, BAG_MAX_LINES } from "@/components/layout/bag";
import { useShell } from "@/components/layout/ShellProvider";
import { mediaSrc } from "@/config/site";
import { AGENT, SIZE_ENABLED, useAgents } from "@/lib/ai";
import { formatPrice } from "@/lib/format";
import { productHref, type ProductCardData } from "@/lib/product";
import type { Check } from "@/lib/productSearch";
import styles from "./CompactCard.module.css";

/**
 * 도우미 서랍의 작은 상품 카드 (새 공용: 상품 찾기, 뒤에 스타일리스트·이미지·음성도). 사진과 글이 나란하고 사이즈는 단추다.
 * 가격, 품절, 살 수 있는지는 서버 응답 그대로이고, 담기는 상품 목록 카드와 같은 장바구니 함수를 쓴다.
 * pick: 비교할 상품을 고르는 중일 때만 체크 상자가 보인다. focus: 더 보기로 처음 나온 카드.
 */
export function CompactCard({ product: p, colorCd, why, focus = false, pick, tall = false, checks }: {
  product: ProductCardData; colorCd?: string | null; why?: string; focus?: boolean; pick?: { on: boolean; off: boolean; toggle: (colorCd?: string) => void };
  /** 사진 검색: 넓은 화면에서 사진을 위에 크게 */ tall?: boolean; checks?: (price: number | undefined, sameColor: boolean) => Check[];
}) {
  const colors = p.colors ?? [];
  const [code, setCode] = useState(colorCd);
  const [skuId, setSkuId] = useState<number | null>(null);
  const [message, setMessage] = useState("");
  const name = useRef<HTMLAnchorElement>(null);
  const sizeBox = useRef<HTMLDivElement>(null);
  const { setBagOpen, openAi } = useShell();
  const agents = useAgents();
  const color = colors.find((c) => c.colorCd === code) ?? colors[0];
  const sizes = color?.sizes ?? [];
  const size = sizes.find((s) => s.skuId === skuId);
  const href = productHref(p.styleNo!, color?.colorCd);
  const photo = color?.thumbnailUrl ?? p.thumbnailUrl;
  const discount = color?.discountRt ?? 0;
  const price = size?.salePriceAmt ?? color?.salePriceAmt ?? p.salePriceAmt;
  const checked = checks?.(price, !colorCd || color?.colorCd === colorCd) ?? [];
  const soldOut = p.soldOut || !sizes.some((s) => s.purchasable);

  useEffect(() => {
    if (focus) name.current?.focus();
  }, [focus]);

  function add() {
    if (!size?.purchasable || size.skuId == null) {
      setMessage("Please select a size");
      sizeBox.current?.querySelector<HTMLButtonElement>("button:not(:disabled)")?.focus();
      return;
    }
    if (addToBag(size.skuId) === "full") return setMessage(`Your bag can hold up to ${BAG_MAX_LINES} items.`);
    setMessage("");
    setBagOpen(true);
  }

  return (
    <article className={`${styles.card} ${tall ? styles.tall : ""}`}>
      <Link href={href} className={styles.media} tabIndex={-1} aria-hidden="true">
        {photo && <Image src={mediaSrc(photo)!} alt="" fill sizes={tall ? "(min-width: 1024px) 220px, 88px" : "88px"} unoptimized />}
      </Link>
      <div className={styles.text}>
        {pick && (
          <label className={styles.pick}>
            <input type="checkbox" checked={pick.on} disabled={pick.off} onChange={() => pick.toggle(color?.colorCd)} />
            <span>
              Compare<span className={styles.srOnly}> {p.styleNm}</span>
            </span>
          </label>
        )}
        <h3 className={styles.name}>
          <Link ref={name} href={href}>
            {p.styleNm}
          </Link>
        </h3>
        {colors.length > 1 && !pick?.on ? (
          <ul className={styles.colors} aria-label="Colour">
            {colors.map((c) => (
              <li key={c.styleColorId}>
                <button type="button" className={styles.option} aria-pressed={c === color} onClick={() => (setCode(c.colorCd), setSkuId(null), setMessage(""))}>
                  {c.colorDisplayNm}
                </button>
              </li>
            ))}
          </ul>
        ) : (
          <p className={styles.small}>{color?.colorDisplayNm}</p>
        )}
        <p className={styles.price}>
          {discount > 0 && color?.compareBasePriceAmt != null && (
            <s>
              <span className={styles.srOnly}>Was </span>
              {formatPrice(color.compareBasePriceAmt)}
            </s>
          )}
          <span>{formatPrice(price)}</span>
          {discount > 0 && <em>-{discount}%</em>}
        </p>
        {checked.length > 0 && (
          <ul className={styles.checks} aria-label="Checked against our product data">
            {checked.map((c) => (
              <li key={c.label} className={c.met ? undefined : styles.unmet}>
                <span aria-hidden="true">{c.met ? "✓" : "–"}</span> {c.label}
                <span className={c.met ? styles.srOnly : undefined}>{c.met ? " matched" : " not matched"}</span>
              </li>
            ))}
          </ul>
        )}
        {why && <p className={styles.small}>{why}</p>}
        <div ref={sizeBox} role="group" aria-label={`Size of ${p.styleNm}`} className={styles.sizes}>
          {sizes.map((s) => (
            <button key={s.skuId} type="button" className={styles.option} aria-pressed={s.skuId === skuId} disabled={!s.purchasable} onClick={() => (setSkuId(s.skuId ?? null), setMessage(""))}>
              {s.sizeCd}
              {!s.purchasable && <span className={styles.srOnly}> {s.soldOut ? "sold out" : "unavailable"}</span>}
            </button>
          ))}
        </div>
        <button type="button" className={size || soldOut ? styles.add : styles.addWait} disabled={soldOut} onClick={add}>
          {soldOut ? "Sold out" : "Add to Bag"}
        </button>
        <p className={styles.message} aria-live="polite">
          {message}
        </p>
        {/* 도우미 사이는 고객이 눌러 넘어간다 (AI-271 A) */}
        {!pick && (
          <p className={styles.next}>
            {SIZE_ENABLED && (
              <button type="button" className={styles.link} onClick={() => openAi("size", p.styleNo!, p.styleNm)}>
                Find my size<span className={styles.srOnly}> for {p.styleNm}</span>
              </button>
            )}
            {agents.includes(AGENT.style) && (
              <button type="button" className={styles.link} onClick={() => openAi("style", p.styleNo!, p.styleNm)}>
                Style this item<span className={styles.srOnly}> with {p.styleNm}</span>
              </button>
            )}
          </p>
        )}
      </div>
    </article>
  );
}
