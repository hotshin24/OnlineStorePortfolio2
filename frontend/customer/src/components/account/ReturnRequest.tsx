"use client";

import { getOrder, type OrderView } from "@/lib/order";
import { validGiftReturn } from "@/lib/orderFreebies";
import { FreebieReturnChoice } from "@/lib/FreebieReturnChoice";
import Image from "next/image";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { mediaSrc } from "@/config/site";
import type { ApiError } from "@/lib/auth";
import { ymd } from "@/lib/orderStatus";
import { getReturns, requestReturn, returnErrorText, RETURN_ADDRESS, RETURN_REASONS, type ReturnsView } from "@/lib/returns";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";
import r from "./Returns.module.css";

// 고객 18 반품 신청 쪽 (클레임 CL-107~CL-116, 2026-12-20): 상품마다 고르기·수량·사유, 신청하면 바로 승인되고 고객이 직접 보낸다.

type Pick = { on: boolean; qty: string; reason: string | null };

export function ReturnRequest({ orderNo }: { orderNo: string }) {
  const router = useRouter();
  const [view, setView] = useState<ReturnsView | null>(null);
  const [order, setOrder] = useState<OrderView | null>(null);
  const [giftQty, setGiftQty] = useState("");
  const [failed, setFailed] = useState(false);
  const [picks, setPicks] = useState<Record<string, Pick>>({});
  const [detail, setDetail] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([getReturns(orderNo), getOrder(orderNo)])
      .then(([v, o]) => { setView(v); setOrder(o); })
      .catch(() => setFailed(true));
  }, [orderNo]);

  const back = `/account/orders/${encodeURIComponent(orderNo)}`;
  const EMPTY: Pick = { on: false, qty: "1", reason: null };
  const set = (no: string, p: Partial<Pick>) => setPicks((s) => ({ ...s, [no]: { ...(s[no] ?? EMPTY), ...p } }));
  const chosen = Object.entries(picks).filter(([, p]) => p.on);

  const gift = order?.freebie;
  const claims = view?.claims.filter(c => c.claimStatusCd !== "WITHDRAWN" && c.claimStatusCd !== "REJECTED") ?? [];
  const giftMax = Math.max(0, (gift?.qty ?? 0) - (view?.claims ?? []).filter(c => c.claimStatusCd !== "WITHDRAWN").reduce((sum, c) => sum + (c.freebieReturn?.returnQty ?? 0), 0));
  const allReturning = chosen.length > 0 && !!order?.items?.length && order.items.every(i => {
    const claimed = claims.reduce((sum, c) => sum + c.items.filter(x => x.orderItemNo === i.orderItemNo).reduce((n, x) => n + (c.claimStatusCd === "APPROVED" ? x.requestedQty : x.approvedQty), 0), 0);
    const pick = picks[i.orderItemNo ?? ""];
    return (i.canceledQty ?? 0) + claimed + (pick?.on ? Number(pick.qty) : 0) >= (i.orderQty ?? Infinity);
  });
  const askGift = gift?.statusCd === "SHIPPED" && giftMax > 0 && allReturning;
  const giftOK = !askGift || (validGiftReturn(giftQty, giftMax) && typeof gift?.unitValueAmt === "number");

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (chosen.length === 0) return setError("Choose at least one item to return.");
    if (chosen.some(([, p]) => !p.reason)) return setError("Choose a reason for each item.");
    if (!giftOK) return setError("Choose how many gifts you will send back.");
    setBusy(true);
    setError(null);
    try {
      await requestReturn(orderNo, chosen.map(([no, p]) => ({ orderItemNo: no, qty: Number(p.qty), reasonCd: p.reason! })), detail.trim(), askGift ? Number(giftQty) : undefined);
      router.push(back);
    } catch (e) {
      setError(returnErrorText((e as ApiError)?.code));
      setBusy(false);
    }
  }

  if (failed)
    return (
      <>
        <Link href={back} className={styles.back}>
          Back
        </Link>
        <p className={form.alert} role="alert">
          We couldn&apos;t find this order.
        </p>
      </>
    );
  if (!view) return <Loading />;

  return (
    <>
      <Link href={back} className={styles.back}>
        Back
      </Link>
      <h1 className={styles.title}>
        <strong>Order and Returns</strong>
        <span>Request a Return</span>
      </h1>
      <div className={styles.meta}>
        <i>Order number : {orderNo}</i>
        {view.returnBy && <i>Return by : {ymd(view.returnBy)}</i>}
      </div>

      {view.candidates.length === 0 ? (
        <p className={form.notice} role="status">
          <strong>No items to return</strong>
          There are no items you can return online. Items can be returned within 7 days of delivery. For anything else, please contact{" "}
          <Link href="/customer-service" className={form.textLink}>Customer Service</Link> or read <Link href="/shipping-returns" className={form.textLink}>Shipping &amp; Returns</Link>.
        </p>
      ) : (
        <form className={r.form} noValidate onSubmit={submit}>
          <fieldset className={form.fieldset}>
            <legend className={form.legend}>Items to return</legend>
            {view.candidates.map((c) => {
              const p = picks[c.orderItemNo];
              const reasons = RETURN_REASONS.map((o) => ({ ...o, disabled: c.restricted && !o.seller }));
              return (
                <div key={c.orderItemNo} className={r.line}>
                  <div className={r.thumb}>{c.imageUrl && <Image src={mediaSrc(c.imageUrl)!} alt="" fill sizes="80px" />}</div>
                  <div className={r.pick}>
                    <label className={form.check}>
                      <input type="checkbox" checked={!!p?.on} onChange={(e) => set(c.orderItemNo, { on: e.target.checked })} />
                      <span>
                        <span className={r.name}>{c.styleNm}</span>
                        <br />
                        <span className={r.sub}>
                          {c.colorNm} / {c.sizeNm} · You can return {c.returnableQty}
                        </span>
                      </span>
                    </label>
                    {c.restricted && <p className={r.sub}>This item can be returned only if it is defective, wrong or not as described.</p>}
                    {p?.on && (
                      <div className={r.selects}>
                        <ListboxSelect
                          size="form"
                          label="Quantity"
                          options={Array.from({ length: c.returnableQty }, (_, k) => ({ value: String(k + 1), label: String(k + 1) }))}
                          value={p.qty}
                          onChange={(v) => set(c.orderItemNo, { qty: v })}
                        />
                        <ListboxSelect size="form" label="Reason" placeholder="Reason" options={reasons} value={p.reason} onChange={(v) => set(c.orderItemNo, { reason: v })} />
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </fieldset>

          {askGift && gift && <FreebieReturnChoice gift={gift} max={giftMax} value={giftQty} onChange={setGiftQty} />}

          <textarea
            className={styles.textarea}
            aria-label="Tell us more (optional)"
            placeholder="Tell us more (optional)"
            maxLength={334}
            value={detail}
            onChange={(e) => setDetail(e.target.value)}
          />

          <div className={form.notice}>
            <strong>How returns work</strong>
            <ul>
              <li>Your return is accepted straight away. Please send the items yourself to: {RETURN_ADDRESS}.</li>
              <li>If the item is defective, wrong or not as described, send it cash on delivery and we pay. For any other reason you pay the cost of sending it back.</li>
              <li>We refund within 3 business days after the items reach us. You can cancel this request until they arrive.</li>
            </ul>
            <Link href="/shipping-returns" className={form.textLink}>Shipping &amp; Returns</Link>
          </div>

          {error && (
            <p className={form.alert} role="alert">
              {error}
            </p>
          )}
          <button type="submit" className={styles.btnDarkFull} disabled={busy || !giftOK}>
            {busy ? "Sending…" : "Request return"}
          </button>
        </form>
      )}
    </>
  );
}
