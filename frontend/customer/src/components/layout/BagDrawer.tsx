"use client";

import Image from "next/image";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { channelFromUserAgent } from "@/lib/channel";
import { formatPrice } from "@/lib/format";
import { mediaSrc } from "@/config/site";
import { productHref } from "@/lib/product";
import { useShell } from "./ShellProvider";
import { BAG_MAX_QTY, removeFromBag, setBagQty, useBagLines } from "./bag";
import styles from "./BagDrawer.module.css";

// 장바구니 줄 상품 정보 (GET /api/products/skus, 구현 IM-383 A)
type BagSku = {
  skuId: number;
  styleNo: string;
  styleNm: string;
  colorCd: string;
  colorDisplayNm: string;
  sizeCd: string;
  thumbnailUrl: string | null;
  salePriceAmt: number | null;
  purchasable: boolean;
};

// 시안 panelMyCart (구현 IM-384 A): 상품 줄 + Subtotal + View Bag + Continue shopping, 추천 영역은 2차 전시 몫으로 뺌
export function BagDrawer() {
  const { bagOpen, setBagOpen } = useShell();
  const lines = useBagLines();
  const ref = useRef<HTMLDialogElement>(null);
  const [skus, setSkus] = useState<Record<number, BagSku>>({});
  const [loaded, setLoaded] = useState(false);
  const count = lines.reduce((sum, l) => sum + l.qty, 0);
  const idKey = lines.map((l) => l.skuId).join(",");

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (bagOpen && !d.open) d.showModal();
    if (!bagOpen && d.open) d.close();
  }, [bagOpen]);

  // 열 때마다, 담긴 SKU가 바뀔 때마다 다시 읽는다 (OC-369 A)
  useEffect(() => {
    if (!bagOpen || !idKey) return;
    let alive = true;
    fetch(`/api/products/skus?ids=${idKey}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } })
      .then((r) => (r.ok ? r.json() : []))
      .catch(() => [])
      .then((rows: BagSku[]) => {
        if (!alive) return;
        setSkus(Object.fromEntries(rows.map((r) => [r.skuId, r])));
        setLoaded(true);
      });
    return () => {
      alive = false;
    };
  }, [bagOpen, idKey]);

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
      {lines.length === 0 ? (
        <p className={styles.empty}>Your bag is empty.</p>
      ) : (
        <ol className={styles.lines}>
          {lines.map((l) => {
            const k = skus[l.skuId];
            const href = k ? productHref(k.styleNo, k.colorCd) : null;
            const unavailable = loaded && !k?.purchasable;
            return (
              <li key={l.skuId} className={styles.line}>
                {href && k?.thumbnailUrl ? (
                  <Link href={href} className={styles.thumb} onClick={() => setBagOpen(false)} tabIndex={-1} aria-hidden="true">
                    <Image src={mediaSrc(k.thumbnailUrl)!} alt="" width={96} height={96} unoptimized />
                  </Link>
                ) : (
                  <span className={styles.thumb} aria-hidden="true" />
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
                  <span className={styles.qty} role="group" aria-label={`Quantity of ${k?.styleNm ?? "item"}`}>
                    <button type="button" onClick={() => setBagQty(l.skuId, l.qty - 1)} disabled={l.qty <= 1} aria-label="Decrease quantity">
                      −
                    </button>
                    <output aria-live="polite">{l.qty}</output>
                    <button type="button" onClick={() => setBagQty(l.skuId, l.qty + 1)} disabled={l.qty >= BAG_MAX_QTY || unavailable} aria-label="Increase quantity">
                      +
                    </button>
                  </span>
                  <div className={styles.lineFoot}>
                    {unavailable ? (
                      <em className={styles.unavailable}>Unavailable</em>
                    ) : (
                      <strong className={styles.price}>{k?.salePriceAmt != null ? formatPrice(k.salePriceAmt * l.qty) : ""}</strong>
                    )}
                    <button type="button" className={styles.remove} onClick={() => removeFromBag(l.skuId)}>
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
