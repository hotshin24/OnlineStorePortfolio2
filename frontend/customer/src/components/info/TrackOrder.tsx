"use client";

import { PREVIEW_ENABLED } from "@/config/preview";
import Image from "next/image";
import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { mediaSrc } from "@/config/site";
import type { ApiError } from "@/lib/auth";
import { lookupOrder, type OrderLookup } from "@/lib/order";
import { ITEM_STATUS, ORDER_STATUS, ymd } from "@/lib/orderStatus";
import { useMemberSeq, useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { Field } from "@/components/ui/Field";
import account from "@/components/account/Account.module.css";
import { TRACKING_ENABLED } from "@/config/tracking";
import { ParcelCard } from "@/components/delivery/ParcelCard";
import form from "@/components/ui/Form.module.css";
import styles from "./TrackOrder.module.css";

// 고객 16 주문 조회 (시안 customerServiceTrackYourOrder.html, 구현 IM-954 A).
// 세 가지가 모두 맞아야 보이고 무엇이 틀렸는지는 말하지 않는다. 결과에는 이름·주소·금액이 없다. 전체 내용은 로그인 뒤 주문 상세에서 본다.
const ORDER_NO = /^\d{8}-[A-Z0-9]{6}$/;
const POSTAL = /^\d{5}$/;
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

type Values = { orderNo: string; postalCode: string; email: string };
type Errors = Partial<Record<keyof Values, string>>;

function check(v: Values): Errors {
  const e: Errors = {};
  if (!v.orderNo) e.orderNo = "Please enter your order number.";
  else if (!ORDER_NO.test(v.orderNo)) e.orderNo = "Order numbers look like 20261220-AB12CD.";
  if (!v.postalCode) e.postalCode = "Please enter the delivery postal code.";
  else if (!POSTAL.test(v.postalCode)) e.postalCode = "Please enter the 5-digit postal code.";
  if (!v.email) e.email = "Please enter your email address.";
  else if (!EMAIL.test(v.email)) e.email = "Please enter a valid email address.";
  return e;
}

/** 조회하던 사람과 다른 사람이 로그인하면 주문번호·우편번호·이메일과 결과를 지운다 (STB-118) */
export function TrackOrder() {
  return <Track key={useMemberSeq()} />;
}

function Track() {
  const [values, setValues] = useState<Values>({ orderNo: "", postalCode: "", email: "" });
  const [errors, setErrors] = useState<Errors>({});
  const [failed, setFailed] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [order, setOrder] = useState<OrderLookup | null>(null);
  const formRef = useRef<HTMLFormElement>(null);
  const resultRef = useRef<HTMLElement>(null);

  // 결과가 나오면 결과 제목으로 초점을 옮겨 화면 읽기 프로그램이 이어 읽게 한다
  useEffect(() => {
    if (order) resultRef.current?.focus();
  }, [order]);

  function set(k: keyof Values, v: string) {
    setValues((x) => ({ ...x, [k]: v }));
    setErrors((x) => ({ ...x, [k]: undefined }));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    const v = { orderNo: values.orderNo.trim().toUpperCase(), postalCode: values.postalCode.trim(), email: values.email.trim() };
    const bad = check(v);
    setErrors(bad);
    setFailed(null);
    setOrder(null);
    const first = (Object.keys(v) as (keyof Values)[]).find((k) => bad[k]);
    if (first) {
      formRef.current?.querySelector<HTMLInputElement>(`[name="${first}"]`)?.focus();
      return;
    }
    setBusy(true);
    try {
      setOrder(await lookupOrder(v));
    } catch (err) {
      const code = (err as ApiError)?.code;
      setFailed(
        code === "ORDER_NOT_FOUND"
          ? "We couldn't find an order with these details. Please check the order number, postal code and email address."
          : code === "ORDER_LOOKUP_LIMIT_EXCEEDED"
            ? "Too many attempts. Please try again in 30 minutes, or sign in to see your orders."
            : "Something went wrong. Please try again.",
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div className={styles.lead}>
        <p>You can check your order by entering the information below.</p>
        <p>Required fields are marked with an (*).</p>
      </div>
      <form ref={formRef} className={styles.form} onSubmit={submit} noValidate aria-label="Track your order">
        <Field
          label="Order number*"
          name="orderNo"
          value={values.orderNo}
          onChange={(e) => set("orderNo", e.target.value)}
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          maxLength={20}
          required
          hint="You can find it in your order confirmation message."
          error={errors.orderNo}
        />
        <Field
          label="Delivery postal code*"
          name="postalCode"
          value={values.postalCode}
          onChange={(e) => set("postalCode", e.target.value.replace(/\D/g, ""))}
          inputMode="numeric"
          autoComplete="postal-code"
          maxLength={5}
          required
          error={errors.postalCode}
        />
        <Field
          label="Email address*"
          name="email"
          type="email"
          value={values.email}
          onChange={(e) => set("email", e.target.value)}
          autoComplete="email"
          maxLength={254}
          required
          hint="The email address of your MONOWAVE account."
          error={errors.email}
        />
        {failed && (
          <p className={form.alert} role="alert">
            {failed}
          </p>
        )}
        <button type="submit" className={styles.submit} disabled={busy}>
          {busy ? "Checking…" : "Check order status"}
        </button>
      </form>
      {order && (
        <section ref={resultRef} tabIndex={-1} className={styles.result} aria-labelledby="track-result">
          <Result order={order} />
        </section>
      )}
    </>
  );
}

function Result({ order }: { order: OrderLookup }) {
  const session = useSession();
  const { openAuth } = useShell();
  const items = order.items ?? [];
  const waybills = order.waybills ?? [];
  const names = new Map(items.map((i) => [i.orderItemNo, i.styleNm]));
  const detail = `/account/orders/${encodeURIComponent(order.orderNo!)}`;
  const waiting = ["PAID", "SHIPMENT_REQUESTED"].includes(order.orderStatusCd ?? "");
  return (
    <>
      <h2 id="track-result" className={styles.heading}>
        {ORDER_STATUS[order.orderStatusCd ?? ""] ?? order.orderStatusCd}
      </h2>
      <div className={account.meta}>
        <i>Order date : {ymd(order.orderedAt)}</i>
        <i>Order number : {order.orderNo}</i>
      </div>
      {waybills.length > 0 ? (
        <ul className={styles.parcels} aria-label="Parcels">
          {TRACKING_ENABLED && // 상태와 3단계만. 기록과 위치는 로그인한 주문 상세에서 (IM-1357 A)
            waybills.map((w, i) => (
              <li key={w.trackingNo}>
                <ParcelCard parcel={w} title={waybills.length > 1 ? `Parcel ${i + 1} of ${waybills.length}` : "Your parcel"} items={waybills.length > 1 ? (w.orderItemNos ?? []).map((n) => names.get(n)).join(", ") : undefined} />
              </li>
            ))}
          {!TRACKING_ENABLED && waybills.map((w) => (
            <li key={w.trackingNo}>
              <p>
                {w.carrierNm} · Tracking number{" "}
                {PREVIEW_ENABLED ? (
                  <>Demo tracking number · {w.trackingNo}</>
                ) : w.trackingUrl ? (
                  <a href={w.trackingUrl} target="_blank" rel="noopener noreferrer">
                    {w.trackingNo}
                  </a>
                ) : (
                  w.trackingNo
                )}
              </p>
              <p>
                {w.deliveredAt
                  ? `Delivered ${ymd(w.deliveredAt)}`
                  : `Shipped ${ymd(w.shippedAt)}${w.expectedDeliveryDt ? ` · Expected by ${ymd(w.expectedDeliveryDt)}` : ""}`}
              </p>
              {waybills.length > 1 && <p>{(w.orderItemNos ?? []).map((n) => names.get(n)).join(", ")}</p>}
            </li>
          ))}
        </ul>
      ) : (
        waiting && <p className={form.notice}>Your order is being prepared. The tracking number appears here once it leaves our warehouse.</p>
      )}
      <ol className={account.items}>
        {items.map((i) => (
          <li key={i.orderItemNo} className={account.item}>
            <span className={account.thumb}>{i.productImageUrl && <Image src={mediaSrc(i.productImageUrl)!} alt="" fill sizes="100px" />}</span>
            <dl>
              <dt>{i.styleNm}</dt>
              <dd>
                {i.colorDisplayNm} · Size : {i.sizeNm}
              </dd>
              <dd>Quantity : {i.orderQty}</dd>
              <dd className={account.status}>
                {ITEM_STATUS[i.orderItemStatusCd ?? ""] ?? i.orderItemStatusCd}
                {i.deliveredAt && ` · Delivered ${ymd(i.deliveredAt)}`}
                {i.canceledQty! > 0 && i.orderItemStatusCd !== "CANCELED" && ` · ${i.canceledQty} canceled`}
              </dd>
            </dl>
          </li>
        ))}
      </ol>
      <p className={styles.more}>
        {session.status === "signedIn" ? (
          <Link href={detail}>View full order details</Link>
        ) : (
          <button type="button" className={form.textLink} onClick={() => openAuth("login", detail)}>
            Sign in to see full order details
          </button>
        )}
      </p>
    </>
  );
}
