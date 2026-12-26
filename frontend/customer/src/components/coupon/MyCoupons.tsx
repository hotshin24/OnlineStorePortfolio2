"use client";

import Link from "next/link";
import { useRef, useState, type FormEvent } from "react";
import type { ApiError } from "@/lib/auth";
import { benefitText, COUPON_FROM, COUPON_KIND, couponErrorText, enterCode, getCoupons, type CodeResult, type Coupon } from "@/lib/coupons";
import { day, daysLeft } from "@/lib/day";
import { formatPrice } from "@/lib/format";
import { CursorList, useList } from "@/components/account/CursorList";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Field } from "@/components/ui/Field";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import styles from "./MyCoupons.module.css";

// 고객 쿠폰함 (K1, PM-10 B). 끝났는지는 서버가 정한 묶음(AVAILABLE·ENDED)을 따르고, 화면의 시계는 "며칠 남음"에만 쓴다.

export function MyCoupons() {
  const [tab, setTab] = useState("available");
  const available = useList<Coupon>((c) => getCoupons("AVAILABLE", c), (c) => String(c.memberCouponId));
  const ended = useList<Coupon>((c) => getCoupons("ENDED", c), (c) => String(c.memberCouponId));
  const [code, setCode] = useState("");
  const [error, setError] = useState<string>();
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [more, setMore] = useState<CodeResult | null>(null);
  const formRef = useRef<HTMLFormElement>(null);

  async function send(ownedCnt: number) {
    setBusy(true);
    setError(undefined);
    setMessage("");
    try {
      const r = await enterCode(code.trim().toUpperCase(), ownedCnt);
      if (!r.issued && r.canReceiveMore) return setMore(r); // 한 장 더 받을지는 고객이 고른다
      setMore(null);
      setCode("");
      setMessage(r.issued ? `${r.coupon.name} was added to your coupons.` : r.coupon.status === "AVAILABLE" ? "This coupon is already in your coupons." : "You've already received this coupon.");
      setTab("available");
      available.retry();
    } catch (e) {
      setMore(null);
      setError(couponErrorText(e as ApiError));
      formRef.current?.querySelector("input")?.focus();
    } finally {
      setBusy(false);
    }
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    if (busy || more !== null) return;
    if (!/^[A-Z0-9]{4,30}$/.test(code.trim().toUpperCase())) {
      setMessage("");
      setError("Enter a code of 4 to 30 letters and numbers.");
      return formRef.current?.querySelector("input")?.focus();
    }
    void send(0);
  }

  return (
    <>
      <h1 className={account.title}>
        <strong>My Coupons</strong>
      </h1>
      <form ref={formRef} className={styles.code} noValidate onSubmit={submit}>
        <Field label="Coupon code" name="coupon-code" disabled={busy || more !== null} maxLength={30} autoCapitalize="characters" autoComplete="off" spellCheck={false} value={code} error={error} onChange={(e) => setCode(e.target.value)} />
        <button type="submit" className={styles.add} disabled={busy || more !== null}>
          {busy ? "Adding…" : "Add coupon"}
        </button>
      </form>
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>

      <Tabs
        label="My Coupons"
        idPrefix="cp"
        value={tab}
        onChange={setTab}
        tabs={[
          { id: "available", label: available.page?.totalCount == null ? "Available" : `Available (${available.page.totalCount})` },
          { id: "ended", label: "Used and expired" },
        ]}
      />
      <TabPanel id="available" idPrefix="cp" active={tab === "available"}>
        <CursorList list={available} className={styles.list} failed="Your coupons couldn't be loaded." empty="You don't have any coupons right now.">
          {available.page?.items.map((c) => (
            <li key={c.memberCouponId}>
              <Item c={c} />
            </li>
          ))}
        </CursorList>
      </TabPanel>
      <TabPanel id="ended" idPrefix="cp" active={tab === "ended"}>
        <CursorList list={ended} className={styles.list} failed="Your coupons couldn't be loaded." empty="No used or expired coupons.">
          {ended.page?.items.map((c) => (
            <li key={c.memberCouponId}>
              <Item c={c} ended />
            </li>
          ))}
        </CursorList>
        <p className={styles.sub}>Unused coupons are removed from this list a year after they expire.</p>
      </TabPanel>

      <ConfirmDialog open={more !== null} title="Get another one?" confirmLabel="Get one more" busy={busy} onConfirm={() => send(more!.ownedCnt)} onClose={() => setMore(null)}>
        <p>You already have {more?.coupon.name}. You can get one more.</p>
      </ConfirmDialog>
    </>
  );
}

function Item({ c, ended = false }: { c: Coupon; ended?: boolean }) {
  const left = daysLeft(c.expiresAt);
  const later = daysLeft(c.usageStartAt) > 0;
  const order = c.orderNo && <Link href={`/account/orders/${encodeURIComponent(c.orderNo)}`}>Order {c.orderNo}</Link>;
  return (
    <article className={styles.coupon} aria-labelledby={`cp-${c.memberCouponId}`}>
      <p className={styles.sub}>{COUPON_KIND[c.kind] ?? "Coupon"}</p>
      <h2 id={`cp-${c.memberCouponId}`}>{c.name}</h2>
      <p className={styles.benefit}>{benefitText(c.benefit)}</p>
      {c.minPurchaseAmt > 0 && <p className={styles.sub}>On orders over {formatPrice(c.minPurchaseAmt)}</p>}
      {ended ? (
        <p className={styles.state}>
          {c.status === "USED" ? (
            <>
              Used{c.usedAt && ` on ${day(c.usedAt)}`} {order}
            </>
          ) : c.status === "REVOKED" ? (
            "No longer available"
          ) : (
            // 만료 배치가 아직 돌지 않은 쿠폰도 서버가 끝난 묶음으로 준다
            `Expired on ${day(c.expiresAt)}`
          )}
        </p>
      ) : (
        <>
          <p className={styles.state}>
            {later ? `Can be used from ${day(c.usageStartAt)} to ${day(c.expiresAt)}` : `Use by ${day(c.expiresAt)}`}
            {!later && left >= 0 && left <= 7 && <span className={styles.soon}>{left === 0 ? "Ends today" : left === 1 ? "Ends tomorrow" : `Ends in ${left} days`}</span>}
          </p>
          {c.status === "RESERVED" && order && <p className={styles.sub}>Being used in {order}</p>}
        </>
      )}
      {COUPON_FROM[c.issueRoute] && <p className={styles.sub}>{COUPON_FROM[c.issueRoute]}</p>}
      {c.notice && (
        <details>
          <summary>
            Conditions<span className={styles.srOnly}> of {c.name}</span>
          </summary>
          <p>{c.notice}</p>
        </details>
      )}
    </article>
  );
}
