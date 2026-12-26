"use client";

import Image from "next/image";
import Link from "next/link";
import { useEffect, useRef } from "react";
import { formatPrice } from "@/lib/format";
import { mediaSrc } from "@/config/site";
import { productHref } from "@/lib/product";
import { useShell } from "./ShellProvider";
import { BAG_MAX_QTY, reloadBag, removeFromBag, setBagQty, useBagState } from "./bag";
import { BagNotes, BagWaiting, PriceDrop } from "./BagNotes";
import { useBagSkus } from "./useBagSkus";
import styles from "./BagDrawer.module.css";

// 시안 panelMyCart (구현 IM-384 A): 상품 줄 + Subtotal + View Bag + Continue shopping, 추천 영역은 2차 전시 몫으로 뺌
export function BagDrawer() {
  const { bagOpen, setBagOpen } = useShell();
  const { lines, status, busy } = useBagState();
  const { skus, loaded } = useBagSkus(lines, bagOpen);
  const ref = useRef<HTMLDialogElement>(null);
  const count = lines.reduce((sum, l) => sum + l.qty, 0);

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (bagOpen && !d.open) d.showModal();
    if (!bagOpen && d.open) d.close();
  }, [bagOpen]);

  // 다른 기기에서 바꾼 것까지 열 때 다시 읽는다
  useEffect(() => {
    if (bagOpen) reloadBag();
  }, [bagOpen]);

  // 구매할 수 없는 줄(판매 종료·품절·안 보임)은 Subtotal에서 뺀다 (OC-369 A)
  const subtotal = lines.reduce((sum, l) => {
    const k = skus[l.skuId];
    return k?.purchasable && k.salePriceAmt != null ? sum + k.salePriceAmt * l.qty : sum;
  }, 0);

  return (
    <dialog ref={ref} className={styles.drawer} aria-labelledby="bag-title" onClose={() => setBagOpen(false)}>
      <div className={styles.head}>
        <h2 id="bag-title">My Bag ({count})</h2>
        <button type="button" className={styles.close} onClick={() => setBagOpen(false)}>
          Close
        </button>
      </div>
      <BagNotes />
      {status !== "ready" ? (
        <BagWaiting />
      ) : lines.length === 0 ? (
        <p className={styles.empty}>Your bag is empty.</p>
      ) : (
        <ol className={styles.lines}>
          {lines.map((l) => {
            const k = skus[l.skuId];
            const href = k ? productHref(k.styleNo!, k.colorCd) : null;
            const unavailable = loaded && !k?.purchasable;
            const wait = busy.includes(l.skuId);
            return (
              <li key={l.skuId} className={styles.line} aria-busy={wait}>
                {href && k?.thumbnailUrl ? (
                  <Link href={href} className={styles.thumb} onClick={() => setBagOpen(false)} tabIndex={-1} aria-hidden="true">
                    <Image src={mediaSrc(k.thumbnailUrl)!} alt="" width={96} height={96} unoptimized />
                  </Link>
                ) : (
                  <span className={styles.thumb} aria-hidden="true">
                    {l.addedThumbnailUrl && <Image src={mediaSrc(l.addedThumbnailUrl)!} alt="" width={96} height={96} unoptimized />}
                  </span>
                )}
                <div className={styles.info}>
                  {href ? (
                    <Link href={href} className={styles.name} onClick={() => setBagOpen(false)}>
                      {k!.styleNm}
                    </Link>
                  ) : (
                    <span className={styles.name}>{loaded ? "This item is no longer available" : " "}</span>
                  )}
                  {k && (
                    <small className={styles.option}>
                      {k.colorDisplayNm} · {k.sizeCd}
                    </small>
                  )}
                  <PriceDrop line={l} />
                  {k?.remainingQty != null && <p role="status">Only {k.remainingQty} left{l.qty > k.remainingQty ? ". Please reduce the quantity." : ""}</p>}
                  <span className={styles.qty} role="group" aria-label={`Quantity of ${k?.styleNm ?? "item"}`}>
                    <button type="button" onClick={() => setBagQty(l.skuId, l.qty - 1)} disabled={wait || l.qty <= 1} aria-label="Decrease quantity">
                      −
                    </button>
                    <output aria-live="polite">{l.qty}</output>
                    <button type="button" onClick={() => setBagQty(l.skuId, l.qty + 1)} disabled={wait || l.qty >= Math.min(BAG_MAX_QTY, k?.perOrderLimitQty ?? BAG_MAX_QTY, k?.remainingQty ?? BAG_MAX_QTY) || unavailable} aria-label="Increase quantity">
                      +
                    </button>
                  </span>
                  <div className={styles.lineFoot}>
                    {unavailable ? (
                      <em className={styles.unavailable}>Unavailable</em>
                    ) : (
                      <strong className={styles.price}>{k?.salePriceAmt != null ? formatPrice(k.salePriceAmt * l.qty) : ""}</strong>
                    )}
                    <button type="button" className={styles.remove} disabled={wait} onClick={() => removeFromBag(l.skuId)}>
                      Remove
                    </button>
                  </div>
                </div>
              </li>
            );
          })}
        </ol>
      )}
      <div className={styles.foot}>
        {lines.length > 0 && (
          <p className={styles.subtotal}>
            <span>Subtotal</span>
            <strong>{formatPrice(subtotal)}</strong>
          </p>
        )}
        <Link href="/bag" className={styles.cta} onClick={() => setBagOpen(false)}>
          View Bag
        </Link>
        <button type="button" className={styles.continue} onClick={() => setBagOpen(false)}>
          Continue shopping
        </button>
      </div>
    </dialog>
  );
}
