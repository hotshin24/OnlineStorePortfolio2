"use client";

import { ISLAND_NOTE } from "@/config/delivery";
import Image from "next/image";
import Link from "next/link";
import { useEffect, useState, type ReactNode } from "react";
import type { components } from "@/api/schema";
import { channelFromUserAgent } from "@/lib/channel";
import { formatPrice } from "@/lib/format";
import { productHref } from "@/lib/product";
import { mediaSrc } from "@/config/site";
import { BAG_MAX_QTY, reloadBag, removeFromBag, replaceBagSku, setBagQty, useBagState } from "@/components/layout/bag";
import { BagNotes, BagWaiting, PriceDrop } from "@/components/layout/BagNotes";
import { useBagSkus } from "@/components/layout/useBagSkus";
import { useAiFocus } from "@/lib/voiceStore";
import { ALERTS_ENABLED } from "@/config/wishlist";
import { alertable } from "@/lib/productAlerts";
import { AlertButton } from "@/components/alerts/AlertButton";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import styles from "./BagPage.module.css";

type DeliveryPolicy = components["schemas"]["DeliveryPolicy"];

// 고객 05 장바구니 쪽 (시안 cartContainer cartFull): 왼쪽 상품 줄, 오른쪽 주문 요약과 안내 2칸.
// 2차 항목(위시리스트, 쿠폰, 담았을 때보다 할인, 셋업 할인, 발송 예정일 지연)은 뺐다.
export function BagPage() {
  const { lines, status, busy } = useBagState();
  const { skus, loaded } = useBagSkus(lines);
  const aiSku = useAiFocus()?.skuId;
  const session = useSession();
  const { openAuth } = useShell();
  const [policy, setPolicy] = useState<DeliveryPolicy | null>(null);
  const [notes, setNotes] = useState<Record<number, ReactNode>>({}); // 줄마다 알림 신청의 결과
  const idKey = lines.map((l) => l.skuId).join(",");

  useEffect(() => reloadBag(), []); // 다른 기기에서 바꾼 것까지

  // 배송비·반품 안내 값: 주문 생성과 같은 설정값 (IM-451 A, IM-453 A)
  useEffect(() => {
    fetch("/api/products/delivery-policy", { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } })
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null)
      .then(setPolicy);
  }, []);

  const usable = (skuId: number) => {
    const k = skus[skuId];
    return !!k?.purchasable && k.salePriceAmt != null;
  };
  // 구매할 수 없는 줄(판매 종료·품절·안 보임)은 합계에서 뺀다 (OC-369 A)
  const subtotal = lines.reduce((sum, l) => (usable(l.skuId) ? sum + skus[l.skuId].salePriceAmt! * l.qty : sum), 0);
  const itemCount = lines.reduce((sum, l) => sum + l.qty, 0);
  const unavailable = loaded ? lines.filter((l) => !usable(l.skuId)) : [];
  const anyUsable = lines.some((l) => usable(l.skuId));
  const threshold = policy?.freeShippingThresholdAmt ?? null;
  // 예상 배송비: 기본 배송비, 무료 기준 이상이면 0 (IM-451 A). 등급 무료배송·도서산간은 주문서에서
  const shipping = !policy || subtotal === 0 ? 0 : threshold != null && subtotal >= threshold ? 0 : policy.baseDeliveryFeeAmt!;
  const checkoutHref = session.status === "signedIn" ? "/checkout" : "/login?next=%2Fcheckout";

  return (
    <div className={`container ${styles.bag}`}>
      <div className={styles.head}>
        <h1>Your bag</h1>
        {lines.length > 0 && <span className={styles.count}>({itemCount} {itemCount === 1 ? "item" : "items"})</span>}
      </div>

      <BagNotes />
      {status !== "ready" ? (
        <BagWaiting />
      ) : lines.length === 0 ? (
        <div className={styles.empty}>
          <p>Your bag is empty.</p>
          <Link href="/category" className={styles.btnLine}>
            Continue shopping
          </Link>
        </div>
      ) : (
        <div className={styles.body}>
          <ol className={styles.lines}>
            {lines.map((l) => {
              const k = skus[l.skuId];
              const href = k ? productHref(k.styleNo!, k.colorCd) : null;
              const off = loaded && !usable(l.skuId);
              const wait = busy.includes(l.skuId);
              const max = Math.min(BAG_MAX_QTY, k?.perOrderLimitQty ?? BAG_MAX_QTY, k?.remainingQty ?? BAG_MAX_QTY);
              return (
                <li key={l.skuId} className={`${styles.line} ${off ? styles.off : ""}`} aria-busy={wait} data-ai-focus={aiSku === l.skuId || undefined}>
                  {href && k?.thumbnailUrl ? (
                    <Link href={href} className={styles.thumb} tabIndex={-1} aria-hidden="true">
                      <Image src={mediaSrc(k.thumbnailUrl)!} alt="" fill sizes="170px" unoptimized />
                    </Link>
                  ) : (
                    <span className={styles.thumb} aria-hidden="true">
                      {l.addedThumbnailUrl && <Image src={mediaSrc(l.addedThumbnailUrl)!} alt="" fill sizes="170px" unoptimized />}
                    </span>
                  )}
                  <div className={styles.info}>
                    <div className={styles.top}>
                      <div>
                        {href ? (
                          <Link href={href} className={styles.name}>
                            {k!.styleNm}
                          </Link>
                        ) : (
                          <span className={styles.name}>{loaded ? "This item is no longer available" : " "}</span>
                        )}
                        {k && <small className={styles.option}>{k.colorDisplayNm}</small>}
                        <PriceDrop line={l} />
                      </div>
                      <button type="button" className={styles.remove} disabled={wait} onClick={() => removeFromBag(l.skuId)} aria-label={`Remove ${k?.styleNm ?? "item"}`}>
                        <TrashIcon />
                      </button>
                    </div>
                    <div className={styles.bottom}>
                      {k && (k.sizes?.length ?? 0) > 0 && (
                        <ul className={styles.sizes} role="radiogroup" aria-label={`Size of ${k.styleNm}`}>
                          {k.sizes!.map((z) => {
                            const on = z.skuId === l.skuId;
                            const can = on || z.purchasable;
                            return (
                              <li key={z.skuId} role="none">
                                <button
                                  type="button"
                                  role="radio"
                                  aria-checked={on}
                                  disabled={wait || !can}
                                  className={`${on ? styles.sizeOn : ""} ${z.soldOut ? styles.soldOut : ""}`}
                                  onClick={() => replaceBagSku(l.skuId, z.skuId!)}
                                  title={z.soldOut ? `${z.sizeCd} — sold out` : undefined}
                                >
                                  {z.sizeCd}
                                </button>
                              </li>
                            );
                          })}
                        </ul>
                      )}
                      <span className={styles.qty} role="group" aria-label={`Quantity of ${k?.styleNm ?? "item"}`}>
                        <i>Quantity</i>
                        <button type="button" onClick={() => setBagQty(l.skuId, l.qty - 1)} disabled={wait || l.qty <= 1} aria-label="Decrease quantity">
                          −
                        </button>
                        <output aria-live="polite">{l.qty}</output>
                        <button type="button" onClick={() => setBagQty(l.skuId, Math.min(l.qty + 1, max))} disabled={wait || l.qty >= max || off} aria-label="Increase quantity">
                          +
                        </button>
                      </span>
                      {off ? (
                        <em className={styles.unavailable}>Unavailable</em>
                      ) : (
                        <strong className={styles.price}>{k?.salePriceAmt != null ? formatPrice(k.salePriceAmt * l.qty) : ""}</strong>
                      )}
                    </div>
                    {k?.remainingQty != null && <p role="status">Only {k.remainingQty} left{l.qty > k.remainingQty ? ". Please reduce the quantity before checkout." : ""}</p>}
                    {ALERTS_ENABLED && off && k && alertable(k) && (
                      <div className={styles.alert}>
                        <AlertButton link target={{ type: "RESTOCK", skuId: l.skuId }} name={`${k.styleNm}, ${k.colorDisplayNm}, ${k.sizeCd}`} source="CART" onMessage={(m) => setNotes((n) => ({ ...n, [l.skuId]: m }))} />
                        <span role="status">{notes[l.skuId]}</span>
                      </div>
                    )}
                  </div>
                </li>
              );
            })}
          </ol>

          <aside className={styles.aside}>
            <div className={styles.summary}>
              <h2>Order summary</h2>
              <dl>
                <dt>Subtotal</dt>
                <dd>{formatPrice(subtotal)}</dd>
                <dt>Shipping</dt>
                <dd>{shipping === 0 ? "Free" : formatPrice(shipping)}</dd>
              </dl>
              {threshold != null && subtotal > 0 && subtotal < threshold && (
                <p className={styles.note}>Add {formatPrice(threshold - subtotal)} more for free delivery.</p>
              )}
              <hr />
              <dl className={styles.total}>
                <dt>Estimated total</dt>
                <dd>
                  <strong>{formatPrice(subtotal + shipping)}</strong>
                </dd>
              </dl>
              <p className={styles.note}>VAT included. Member benefits are applied at checkout. {ISLAND_NOTE}</p>
              {unavailable.length > 0 && (
                <div className={styles.unavailableBox}>
                  <p>Unavailable items are not included.</p>
                  <button type="button" onClick={() => removeFromBag(...unavailable.map((l) => l.skuId))}>
                    Remove unavailable items
                  </button>
                </div>
              )}
              {anyUsable ? (
                <Link
                  href={checkoutHref}
                  className={styles.btnConfirm}
                  onClick={(e) => {
                    // 로그인 전이면 로그인 팝업을 열고 끝나면 /checkout으로 (구현 IM-452 A·IM-467 A)
                    if (session.status === "signedIn" || e.metaKey || e.ctrlKey || e.shiftKey) return;
                    e.preventDefault();
                    openAuth("login", "/checkout");
                  }}
                >
                  Proceed to secure checkout
                </Link>
              ) : (
                <span className={`${styles.btnConfirm} ${styles.disabled}`} aria-disabled="true">
                  Proceed to secure checkout
                </span>
              )}
            </div>
            <div className={styles.info2}>
              <DeliveryIcon />
              <div>
                <h3>Free standard delivery</h3>
                <p>{threshold != null ? `On orders over ${formatPrice(threshold)}.` : "On every order."}</p>
              </div>
            </div>
            <div className={styles.info2}>
              <ReturnIcon />
              <div>
                <h3>Easy returns</h3>
                <p>
                  Within {policy?.withdrawalDays ?? 7} days of delivery. <Link href="/shipping-returns">Shipping &amp; Returns</Link>
                </p>
              </div>
            </div>
          </aside>
        </div>
      )}
    </div>
  );
}

function TrashIcon() {
  return (
    <svg width="22" height="22" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.5">
      <path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6M14 11v6" />
    </svg>
  );
}

function DeliveryIcon() {
  return (
    <svg className={styles.icon} width="34" height="34" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.2">
      <path d="M2 6h12v10H2zM14 10h4l3 3v3h-7zM5.5 18.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM17.5 18.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3z" />
    </svg>
  );
}

function ReturnIcon() {
  return (
    <svg className={styles.icon} width="34" height="34" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.2">
      <path d="M9 14L4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3" />
    </svg>
  );
}
