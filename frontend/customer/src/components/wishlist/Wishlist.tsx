"use client";

import Image from "next/image";
import Link from "next/link";
import { useRef, useState, type ReactNode } from "react";
import { mediaSrc } from "@/config/site";
import { ALERTS_ENABLED, PRICE_DROP_ENABLED } from "@/config/wishlist";
import { day } from "@/lib/day";
import { formatPrice } from "@/lib/format";
import { productHref } from "@/lib/product";
import { alertable } from "@/lib/productAlerts";
import type { ReviewError } from "@/lib/reviews";
import { getWishlist, savedErrorText, setWish, WISH_SOURCES, type Wish, type WishSource } from "@/lib/wishlist";
import { CursorList, useList } from "@/components/account/CursorList";
import { AlertButton } from "@/components/alerts/AlertButton";
import { addToBag, BAG_MAX_LINES } from "@/components/layout/bag";
import { useShell } from "@/components/layout/ShellProvider";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import card from "@/components/product/ProductCard.module.css";
import { WishButton } from "./WishButton";
import { PriceAlert } from "./PriceAlert";
import styles from "./Wishlist.module.css";

// 찜 목록 (W4, IM-1561 A). 찜했을 때보다 내린 금액(W5, IM-1570 A)은 글로만 적는다: 할인율(이전 20일 최저가와 견줌)과 다른 숫자다.

/** 되돌릴 때 처음 찜한 화면을 그대로 보낸다. 서버가 받지 않는 값(옛 자료)이면 되돌리기를 보이지 않는다 */
const back = (w: Wish) => (w.available && WISH_SOURCES.includes(w.source ?? "") ? { source: w.source as WishSource, preferredSkuId: w.preferredSkuId } : null);
const btn = (id: number) => `wl-${id}`;

export function Wishlist() {
  const [dropped, setDropped] = useState<boolean | null>(null); // null: 아직 누르지 않음
  return <List key={String(!!dropped)} dropped={!!dropped} focused={dropped !== null} onDropped={setDropped} />;
}

function List({ dropped, focused, onDropped }: { dropped: boolean; focused: boolean; onDropped: (v: boolean) => void }) {
  const list = useList<Wish>((c) => getWishlist(c, dropped), (w) => String(w.wishlistItemId));
  const [removed, setRemoved] = useState<Wish | null>(null);
  const [message, setMessage] = useState("");
  const title = useRef<HTMLHeadingElement>(null);
  const items = list.page?.items ?? [];
  const total = list.page?.totalCount;

  function drop(w: Wish) {
    const i = items.findIndex((x) => x.wishlistItemId === w.wishlistItemId);
    const next = items[i + 1] ?? items[i - 1];
    list.setPage((p) => p && { ...p, totalCount: p.totalCount == null ? null : p.totalCount - 1, items: p.items.filter((x) => x.wishlistItemId !== w.wishlistItemId) });
    setRemoved(w);
    setMessage("Removed from your wishlist.");
    requestAnimationFrame(() => (next ? document.getElementById(btn(next.styleColorId)) : title.current)?.focus()); // 누른 단추가 사라져도 초점이 쪽 맨 위로 튀지 않게
  }

  async function undo() {
    const w = removed!;
    try {
      if (!(await setWish(w.styleColorId, true, back(w)!))) return;
      setRemoved(null);
      setMessage("Saved to your wishlist.");
      list.retry(); // 찜한 때가 새로 잡혀 맨 앞에 온다
      title.current?.focus();
    } catch (e) {
      setMessage(savedErrorText(e as ReviewError));
    }
  }

  return (
    <>
      <h1 ref={title} tabIndex={-1} className={account.title}>
        <strong>Wishlist</strong>
      </h1>
      {!!total && (
        <p className={styles.count}>
          {total} {total === 1 ? "item" : "items"}
        </p>
      )}
      {PRICE_DROP_ENABLED && (
        <label className={`${form.check} ${styles.count}`}>
          <input type="checkbox" checked={dropped} autoFocus={focused} onChange={(e) => onDropped(e.target.checked)} />
          <span>Price dropped</span>
        </label>
      )}
      <div className={message ? `${form.notice} ${styles.undo}` : styles.quiet} role="status">
        {message}
        {removed && back(removed) && (
          <button type="button" className={form.textLink} onClick={undo}>
            Undo<span className={form.srOnly}> removing {removed.styleNm}</span>
          </button>
        )}
      </div>
      <CursorList list={list} className={styles.grid} failed="Your wishlist couldn't be loaded." empty={dropped ? "No saved items have dropped in price." : "You haven't saved anything yet."}>
        {items.map((w) => (
          <li key={w.wishlistItemId}>{w.available ? <Card w={w} onRemoved={() => drop(w)} /> : <Gone w={w} onRemoved={() => drop(w)} onMessage={setMessage} />}</li>
        ))}
      </CursorList>
      {!dropped && list.page && items.length === 0 && !list.page.nextCursor && (
        <Link href="/category?sort=NEW" className={account.btnLine}>
          Shop new in
        </Link>
      )}
    </>
  );
}

function Card({ w, onRemoved }: { w: Wish; onRemoved: () => void }) {
  const { setBagOpen } = useShell();
  const [skuId, setSkuId] = useState(w.preferredSkuId);
  const [message, setMessage] = useState<ReactNode>("");
  const selectRef = useRef<HTMLButtonElement>(null);
  const size = w.sizes.find((s) => s.skuId === skuId);
  const href = productHref(w.styleNo!, w.colorCd);
  const name = `${w.styleNm}, ${w.colorDisplayNm}`;
  const launch = w.saleState === "COMING_SOON";
  const ended = w.saleState === "ENDED";
  const discount = w.discountRt ?? 0;
  const can = (s: Wish["sizes"][number]) => s.purchasable || (ALERTS_ENABLED && alertable(s));

  function add() {
    if (!size?.purchasable) {
      setMessage("Please select a size");
      return selectRef.current?.focus();
    }
    if (addToBag(size.skuId) === "full") return setMessage(`Your bag can hold up to ${BAG_MAX_LINES} items.`);
    setMessage("");
    setBagOpen(true);
  }

  return (
    <article className={card.card}>
      <Link href={href} className={card.media} tabIndex={-1} aria-hidden="true">
        {w.thumbnailUrl && <Image src={mediaSrc(w.thumbnailUrl)!} alt="" fill sizes="(min-width: 1024px) 250px, 45vw" unoptimized />}
        {w.hoverImageUrl && <Image className={card.hover} src={mediaSrc(w.hoverImageUrl)!} alt="" fill sizes="(min-width: 1024px) 250px, 45vw" unoptimized />}
      </Link>
      <WishButton saved id={btn(w.styleColorId)} className={styles.onCard} styleColorId={w.styleColorId} name={name} from={back(w) ?? { source: "PRODUCT_LIST" }} onMessage={setMessage} onChange={(on) => on || onRemoved()} />
      <h2 className={card.name}>
        <Link href={href}>{w.styleNm}</Link>
      </h2>
      <p className={`${card.colorName} ${styles.color}`}>{w.colorDisplayNm}</p>
      {!ended && !launch && (
        <ListboxSelect
          className={card.sizeBox}
          label="Size"
          buttonRef={selectRef}
          value={skuId == null ? null : String(skuId)}
          options={w.sizes.map((s) => ({ value: String(s.skuId), label: `${s.sizeCd}${s.soldOut ? " — Sold out" : !s.purchasable ? " — Unavailable" : ""}`, disabled: !can(s) }))}
          onChange={(v) => (setSkuId(Number(v)), setMessage(""))}
        />
      )}
      <p className={card.price}>
        {discount > 0 && w.compareBasePriceAmt != null && (
          <s>
            <span className={form.srOnly}>Was </span>
            {formatPrice(w.compareBasePriceAmt)}
          </s>
        )}
        <span>{formatPrice(size?.salePriceAmt ?? w.salePriceAmt)}</span>
        {discount > 0 && <em>-{discount}%</em>}
      </p>
      {PRICE_DROP_ENABLED && !!w.droppedAmt && w.droppedAmt > 0 && w.savedPriceAmt != null && w.savedAt && (
        <p className={styles.drop}>
          <b>{formatPrice(w.droppedAmt)} less than when you saved it</b>
          Saved at {formatPrice(w.savedPriceAmt)} on {day(w.savedAt)}
        </p>
      )}
      {PRICE_DROP_ENABLED && !ended && !launch && w.priceAlert != null && <PriceAlert styleColorId={w.styleColorId} name={name} on={w.priceAlert} sending={!!w.priceAlertSending} paused={!!w.priceAlertPaused} onMessage={setMessage} />}
      {ended ? (
        <p className={styles.ended}>No longer on sale</p>
      ) : launch ? (
        ALERTS_ENABLED ? <AlertButton target={{ type: "LAUNCH", styleColorId: w.styleColorId }} name={name} source="WISHLIST" onMessage={setMessage} /> : <p className={styles.ended}>Coming soon</p>
      ) : ALERTS_ENABLED && size && alertable(size) ? (
        <AlertButton target={{ type: "RESTOCK", skuId: size.skuId }} name={`${name}, ${size.sizeCd}`} source="WISHLIST" onMessage={setMessage} />
      ) : (
        <button type="button" className={card.add} disabled={!w.sizes.some(can)} onClick={add}>
          {w.sizes.some(can) ? "Add to Bag" : "Sold out"}
        </button>
      )}
      <p className={card.message} aria-live="polite">
        {message}
      </p>
    </article>
  );
}

function Gone({ w, onRemoved, onMessage }: { w: Wish; onRemoved: () => void; onMessage: (m: string) => void }) {
  async function remove() {
    try {
      if (await setWish(w.styleColorId, false, { source: "PRODUCT_LIST" })) onRemoved();
    } catch (e) {
      onMessage(savedErrorText(e as ReviewError));
    }
  }
  return (
    <article className={`${card.card} ${styles.gone}`}>
      <div className={styles.noPhoto} />
      <h2 className={card.name}>{w.styleNm}</h2>
      <p>{w.colorDisplayNm}</p>
      <p>No longer available</p>
      <button id={btn(w.styleColorId)} type="button" className={form.textLink} onClick={remove}>
        Remove<span className={form.srOnly}> {w.styleNm}</span>
      </button>
    </article>
  );
}
