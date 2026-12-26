"use client";

import Image from "next/image";
import Link from "next/link";
import { useRef, useState } from "react";
import { mediaSrc } from "@/config/site";
import { WISHLIST_ENABLED } from "@/config/wishlist";
import type { WishFrom } from "@/lib/wishlist";
import { WishButton } from "@/components/wishlist/WishButton";
import wish from "@/components/wishlist/Wishlist.module.css";
import { formatPrice } from "@/lib/format";
import { productHref, type ProductCardData } from "@/lib/product";
import { addToBag } from "@/components/layout/bag";
import { useShell } from "@/components/layout/ShellProvider";
import { useAiFocus } from "@/lib/voiceStore";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import styles from "./ProductCard.module.css";

// 상품 카드 (시안 .sliderNew li, 구현 IM-356 B): 이미지(상품 부분을 자른 정사각형 썸네일 IM-364 A, 호버 때 제품 컷 IM-365 A) → 이름 → 컬러 → 사이즈 상자 → 가격 → 담기 버튼.
// 컬러는 시안처럼 "Black | Beige" 글자이고, 누르면 그 컬러의 사이즈로 바뀐다. 판정(품절·구매 가능)은 서버 응답 그대로.
// eager: 목록 첫 줄처럼 화면 위에 바로 보이는 카드는 썸네일을 미루지 않고 읽는다 (LCP)
// sizeOpen: 사이즈 목록이 열리는 쪽 — 목록 격자는 아래(down), 가로 줄 카드도 아래로 열되 스크롤 상자에 잘리지 않게 화면 기준으로 띄움(float, 2026-12-20 사용자 지시로 위 → 아래)
// from: 찜했을 때 남길 화면, firstColorId: 기획전 담당자가 정한 컬러 (3차)
export function ProductCard({ product, eager = false, sizeOpen = "down", from = { source: "PRODUCT_LIST" }, firstColorId }: { product: ProductCardData; eager?: boolean; sizeOpen?: "up" | "down" | "float"; from?: WishFrom; firstColorId?: number | null }) {
  const colors = product.colors ?? [];
  const [colorIdx, setColorIdx] = useState(() => Math.max(0, firstColorId == null ? 0 : colors.findIndex((c) => c.styleColorId === firstColorId)));
  const [skuId, setSkuId] = useState<number | null>(null);
  const [message, setMessage] = useState("");
  const selectRef = useRef<HTMLButtonElement>(null);
  const { setBagOpen } = useShell();
  const picked = useAiFocus()?.styleNo === product.styleNo;
  const color = colors[colorIdx];
  const sizes = color?.sizes ?? [];
  const size = sizes.find((s) => s.skuId === skuId);
  // 고른 컬러의 사진과 링크 (컬러 사진이 없으면 스타일 대표 사진)
  const href = productHref(product.styleNo!, color?.colorCd);
  const thumb = color?.thumbnailUrl ?? product.thumbnailUrl;
  const hover = color?.hoverImageUrl ?? product.hoverImageUrl;
  const price = size?.salePriceAmt ?? color?.salePriceAmt ?? product.salePriceAmt;
  const discount = color?.discountRt ?? 0;
  const soldOut = product.soldOut || sizes.length === 0;

  async function add() {
    if (!size?.purchasable || size.skuId == null) {
      setMessage("Please select a size");
      selectRef.current?.focus();
      return;
    }
    const problem = await addToBag(size.skuId);
    setMessage(problem);
    if (problem) return;
    setBagOpen(true);
  }

  return (
    <article className={styles.card} data-ai-focus={picked || undefined}>
      <Link href={href} className={styles.media} tabIndex={-1} aria-hidden="true">
        {thumb && (
          <Image
            src={mediaSrc(thumb)!}
            alt=""
            fill
            sizes="(min-width: 1024px) 25vw, (min-width: 768px) 33vw, 40vw"
            unoptimized
            loading={eager ? "eager" : undefined}
          />
        )}
        {/* 마우스를 올리면 제품 컷 (구현 IM-365 A) */}
        {hover && (
          <Image
            className={styles.hover}
            src={mediaSrc(hover)!}
            alt=""
            fill
            sizes="(min-width: 1024px) 25vw, (min-width: 768px) 33vw, 40vw"
            unoptimized
          />
        )}
        {product.soldOut && <span className={`${styles.badge} ${WISHLIST_ENABLED ? styles.badgeRight : ""}`}>Sold out</span>}
      </Link>
      {WISHLIST_ENABLED && color?.styleColorId != null && (
        <WishButton className={wish.onCard} styleColorId={color.styleColorId} name={`${product.styleNm}, ${color.colorDisplayNm}`} from={{ ...from, preferredSkuId: skuId }} onMessage={setMessage} />
      )}
      <h3 className={styles.name}>
        <Link href={href}>{product.styleNm}</Link>
      </h3>
      {/* 컬러칩: 원단 칩 이미지 → 스타일별 HEX → 컬러 마스터 HEX (PC-134 A), 아래에 고른 컬러 이름 */}
      <div className={styles.colors}>
        <ul className={styles.chips} aria-label="Colour">
          {colors.map((c, i) => (
            <li key={c.styleColorId}>
              <button
                type="button"
                className={styles.chip}
                aria-pressed={i === colorIdx}
                title={c.colorDisplayNm}
                onClick={() => {
                  setColorIdx(i);
                  setSkuId(null);
                  setMessage("");
                }}
                style={c.swatchImageUrl ? { backgroundImage: `url(${mediaSrc(c.swatchImageUrl)})` } : { background: c.swatchHexVal ?? undefined }}
              >
                <span className={styles.srOnly}>{c.colorDisplayNm}</span>
              </button>
            </li>
          ))}
        </ul>
        <p className={styles.colorName}>{color?.colorDisplayNm}</p>
      </div>
      <ListboxSelect
        className={styles.sizeBox}
        label="Size"
        direction={sizeOpen}
        buttonRef={selectRef}
        disabled={soldOut}
        value={skuId == null ? null : String(skuId)}
        options={sizes.map((z) => ({
          value: String(z.skuId),
          label: `${z.sizeCd}${z.soldOut ? " — Sold out" : !z.purchasable ? " — Unavailable" : ""}`,
          disabled: !z.purchasable,
        }))}
        onChange={(v) => {
          setSkuId(Number(v));
          setMessage("");
        }}
      />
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
      <button type="button" className={styles.add} disabled={soldOut} onClick={add}>
        {soldOut ? "Sold out" : "Add to Bag"}
      </button>
      <p className={styles.message} aria-live="polite">
        {message}
      </p>
    </article>
  );
}
