"use client";

import Image from "next/image";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState } from "react";
import type { components } from "@/api/schema";
import { mediaSrc } from "@/config/site";
import { channelFromUserAgent } from "@/lib/channel";
import { formatPrice } from "@/lib/format";
import type { ApiError } from "@/lib/auth";
import { createOrder, getMe, quote as fetchQuote, rememberPlaced, startPayment, type Address, type OrderLine, type Quote } from "@/lib/order";
import { PAY_METHODS } from "@/lib/payment";
import { useBagLines } from "@/components/layout/bag";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import { PaymentDialog, type PendingPayment } from "./PaymentDialog";
import { PostcodeDialog } from "./PostcodeDialog";
import styles from "./Checkout.module.css";

type BagSku = components["schemas"]["BagSku"];

// 고객 07 체크아웃 (시안 checkout.html, 설계 주문서 화면, 구현 IM-490~IM-494).
// 시안처럼 1/2 배송지 → Continue → 2/2 결제 수단·동의 → Pay now, 오른쪽에 My bag 요약.
// 금액은 서버 미리 보기(IM-490 A)로 보이고 같은 금액으로 주문을 만든다(IM-50 A). 1차라 쿠폰·적립금·선물하기·도서산간 추가 배송비는 없다.

const PLACE = [
  { value: "DOOR", label: "At the door" },
  { value: "SECURITY_OFFICE", label: "Security office" },
  { value: "PARCEL_LOCKER", label: "Parcel locker" },
  { value: "IN_PERSON", label: "Hand it to me" },
  { value: "OTHER", label: "Other" },
];
const ENTRANCE = [
  { value: "PASSWORD", label: "Door code" },
  { value: "CALL_SECURITY", label: "Call security" },
  { value: "FREE_ACCESS", label: "No code needed" },
  { value: "OTHER", label: "Other" },
];

type Draft = {
  recipientNm: string;
  recipientPhone: string;
  postalCode: string;
  roadAddr: string;
  lotNumberAddr: string;
  legalDongCd: string;
  detailAddress: string;
  deliveryPlaceCd: string;
  entranceAccessMethodCd: string;
  entranceAccess: string;
  deliveryRequest: string;
};

const EMPTY: Draft = {
  recipientNm: "",
  recipientPhone: "",
  postalCode: "",
  roadAddr: "",
  lotNumberAddr: "",
  legalDongCd: "",
  detailAddress: "",
  deliveryPlaceCd: "DOOR",
  entranceAccessMethodCd: "FREE_ACCESS",
  entranceAccess: "",
  deliveryRequest: "",
};

const ERROR_TEXT: Record<string, string> = {
  OUT_OF_STOCK: "Some items just sold out. Please review your bag.",
  PRODUCT_NOT_ORDERABLE: "Some items are no longer available. Please review your bag.",
  PURCHASE_LIMIT_EXCEEDED: "You have reached the purchase limit for an item.",
  MINOR_ORDER_NOT_ALLOWED: "Members under 19 can't place orders yet.",
  MEMBER_NOT_ACTIVE: "This account can't place orders. Please contact Customer Service.",
  IDENTITY_REVERIFICATION_REQUIRED: "Please verify your mobile number in My Account before ordering.",
  ORDER_AMOUNT_CHANGED: "The total has changed. Please check the new amount and try again.",
  PAYMENT_ATTEMPT_LIMIT_EXCEEDED: "Too many payment attempts for this order. Please start again from your bag.",
  PG_ROUTING_NOT_FOUND: "Payment is temporarily unavailable. Please try again later.",
};
const errorText = (e: unknown) => ERROR_TEXT[(e as ApiError).code ?? ""] ?? "Something went wrong. Please try again in a moment.";

/** 주문 요청 키: 같은 내용으로 다시 누르면 같은 키 → 같은 주문 (IM-51 A) */
const newKey = () => crypto.randomUUID();

export function CheckoutPage() {
  const router = useRouter();
  const session = useSession();
  const { openAuth } = useShell();
  const bag = useBagLines();
  const [loadedSkus, setSkus] = useState<Record<number, BagSku> | null>(null);
  const [q, setQ] = useState<Quote | null>(null);
  const [quoteError, setQuoteError] = useState<string | null>(null);
  const [step, setStep] = useState<1 | 2>(1);
  const [d, setD] = useState<Draft>(EMPTY);
  const [touched, setTouched] = useState(false);
  const [method, setMethod] = useState("CARD");
  const [agreeOrder, setAgreeOrder] = useState(false);
  const [agreeTerms, setAgreeTerms] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [payment, setPayment] = useState<PendingPayment | null>(null);
  const [postcodeOpen, setPostcodeOpen] = useState(false);
  // 만든 주문: 같은 줄·배송지·금액이면 다시 누를 때 같은 주문에 결제만 다시 시작한다
  const pending = useRef<{ sig: string; orderNo: string; key: string } | null>(null);
  const asked = useRef(false);

  // 로그인 전이면 로그인 팝업을 열고, 끝나면 이 쪽으로 (IM-467 A)
  useEffect(() => {
    if (session.status === "signedOut" && !asked.current) {
      asked.current = true;
      openAuth("login", "/checkout");
    }
  }, [session.status, openAuth]);

  const idKey = bag.map((l) => l.skuId).join(",");
  const skus = useMemo(() => (idKey ? loadedSkus : {}), [idKey, loadedSkus]); // 빈 장바구니는 읽을 것이 없다
  useEffect(() => {
    if (!idKey) return;
    let alive = true;
    fetch(`/api/products/skus?ids=${idKey}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } })
      .then((r) => (r.ok ? r.json() : []))
      .catch(() => [])
      .then((rows: BagSku[]) => alive && setSkus(Object.fromEntries(rows.map((r) => [r.skuId!, r]))));
    return () => {
      alive = false;
    };
  }, [idKey]);

  // 구매할 수 있는 줄만 주문한다 (OC-369 A)
  const lines: OrderLine[] = useMemo(
    () => (skus ? bag.filter((l) => skus[l.skuId]?.purchasable).map((l) => ({ skuId: l.skuId, qty: l.qty })) : []),
    [bag, skus],
  );
  const linesKey = JSON.stringify(lines);

  useEffect(() => {
    if (session.status !== "signedIn" || !skus || lines.length === 0) return;
    let alive = true;
    fetchQuote(lines)
      .then((r) => alive && (setQ(r), setQuoteError(null)))
      .catch((e) => alive && (setQ(null), setQuoteError(errorText(e))));
    return () => {
      alive = false;
    };
    // linesKey가 줄 내용을 대신한다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [session.status, skus, linesKey]);

  // 받는 사람 이름은 회원 이름으로 채운다 (IM-494 A). 휴대폰·주소는 비워 둔다
  useEffect(() => {
    if (session.status !== "signedIn") return;
    getMe()
      .then((me) => setD((x) => (x.recipientNm ? x : { ...x, recipientNm: me.name ?? "" })))
      .catch(() => undefined);
  }, [session.status]);

  const set = (k: keyof Draft) => (v: string) => setD((x) => ({ ...x, [k]: v }));
  const needsCode = d.entranceAccessMethodCd === "PASSWORD" || d.entranceAccessMethodCd === "OTHER";
  const problems = {
    recipientNm: !d.recipientNm.trim() ? "Enter the recipient's name." : null,
    recipientPhone: !/^[0-9-]{9,20}$/.test(d.recipientPhone.trim()) ? "Enter a phone number (digits and hyphens)." : null,
    postalCode: !/^[0-9]{5}$/.test(d.postalCode) ? "Find your address to fill in the zip code." : null,
    detailAddress: !d.detailAddress.trim() ? "Enter the apartment, suite or floor." : null,
    entranceAccess: needsCode && !d.entranceAccess.trim() ? "Enter the entrance details." : null,
  };
  const addressOk = Object.values(problems).every((p) => !p) && !!d.roadAddr;

  if (session.status === "unknown") return <p className={styles.state}>Loading…</p>;
  if (session.status === "signedOut")
    return (
      <div className={styles.state}>
        <p>Please sign in to check out.</p>
        <button type="button" className={styles.btnDark} onClick={() => openAuth("login", "/checkout")}>
          Sign in
        </button>
      </div>
    );
  if (skus && lines.length === 0)
    return (
      <div className={styles.state}>
        <p>There is nothing to check out.</p>
        <Link href="/bag" className={styles.btnLine}>
          Back to bag
        </Link>
      </div>
    );

  const address = (): Address => ({
    recipientNm: d.recipientNm.trim(),
    recipientPhone: d.recipientPhone.trim(),
    postalCode: d.postalCode,
    roadAddr: d.roadAddr,
    lotNumberAddr: d.lotNumberAddr || undefined,
    detailAddress: d.detailAddress.trim(),
    deliveryPlaceCd: d.deliveryPlaceCd,
    entranceAccessMethodCd: d.entranceAccessMethodCd,
    entranceAccess: needsCode ? d.entranceAccess.trim() : undefined,
    deliveryRequest: d.deliveryRequest.trim() || undefined,
    legalDongCd: /^[0-9]{10}$/.test(d.legalDongCd) ? d.legalDongCd : undefined,
  });

  async function payNow() {
    if (!q || busy) return;
    setError(null);
    if (!agreeOrder || !agreeTerms) {
      setError("Please agree to the required items.");
      return;
    }
    setBusy(true);
    const pay = PAY_METHODS.find((m) => m.code === method)!;
    const addr = address();
    const sig = JSON.stringify([lines, addr, q.paymentAmt]);
    try {
      if (pending.current?.sig !== sig) pending.current = { sig, orderNo: "", key: newKey() };
      if (!pending.current.orderNo) {
        const o = await createOrder(pending.current.key, lines, q.paymentAmt!, addr, q.appliedTermsVer!);
        pending.current.orderNo = o.orderNo!;
      }
      const p = await startPayment(newKey(), pending.current.orderNo, pay.paymentMethodCd, pay.easyPayProviderCd);
      setPayment({ paymentNo: p.paymentNo!, orderNo: pending.current.orderNo, amount: p.requestAmt!, methodLabel: pay.label });
    } catch (e) {
      const code = (e as ApiError).code;
      if (code === "ORDER_AMOUNT_CHANGED") {
        pending.current = null;
        setQ(await fetchQuote(lines).catch(() => null));
      }
      if (code === "ORDER_NOT_PAYABLE") pending.current = null; // 기한이 지난 주문은 새로 만든다
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className={`container ${styles.page}`}>
      <h1 className={styles.title}>Checkout</h1>
      <div className={styles.layout}>
        <div className={styles.main}>
          <section className={styles.panel} aria-labelledby="co-address">
            <div className={styles.panelHead}>
              <h2 id="co-address">Delivery address</h2>
              <span>Step 1/2</span>
            </div>
            {step === 1 ? (
              <form
                noValidate
                onSubmit={(e) => {
                  e.preventDefault();
                  setTouched(true);
                  if (addressOk) setStep(2);
                }}
              >
                <div className={styles.grid2}>
                  <Field label="Recipient*" autoComplete="name" value={d.recipientNm} onChange={(e) => set("recipientNm")(e.target.value)} error={touched ? (problems.recipientNm ?? undefined) : undefined} />
                  <Field
                    label="Phone number*"
                    type="tel"
                    autoComplete="tel"
                    value={d.recipientPhone}
                    onChange={(e) => set("recipientPhone")(e.target.value)}
                    error={touched ? (problems.recipientPhone ?? undefined) : undefined}
                  />
                  <div className={styles.zipRow}>
                    <Field label="Zip code*" value={d.postalCode} readOnly onClick={() => setPostcodeOpen(true)} error={touched ? (problems.postalCode ?? undefined) : undefined} />
                    <button type="button" className={styles.btnLine} onClick={() => setPostcodeOpen(true)}>
                      Find address
                    </button>
                  </div>
                  <Field label="Street address*" value={d.roadAddr} readOnly onClick={() => setPostcodeOpen(true)} />
                  <Field
                    label="Apt, suite or floor*"
                    autoComplete="address-line2"
                    maxLength={200}
                    value={d.detailAddress}
                    onChange={(e) => set("detailAddress")(e.target.value)}
                    error={touched ? (problems.detailAddress ?? undefined) : undefined}
                  />
                  <div className={styles.select}>
                    <ListboxSelect label="Delivery place" options={PLACE} value={d.deliveryPlaceCd} onChange={set("deliveryPlaceCd")} />
                  </div>
                  <div className={styles.select}>
                    <ListboxSelect label="Building entrance" options={ENTRANCE} value={d.entranceAccessMethodCd} onChange={set("entranceAccessMethodCd")} />
                  </div>
                  {needsCode && (
                    <Field
                      label="Door code or entrance details*"
                      maxLength={100}
                      value={d.entranceAccess}
                      onChange={(e) => set("entranceAccess")(e.target.value)}
                      error={touched ? (problems.entranceAccess ?? undefined) : undefined}
                    />
                  )}
                </div>
                <Field label="Delivery request (optional)" maxLength={300} value={d.deliveryRequest} onChange={(e) => set("deliveryRequest")(e.target.value)} />
                <button type="submit" className={`${styles.btnLine} ${styles.full}`}>
                  Continue
                </button>
              </form>
            ) : (
              <div className={styles.summaryAddress}>
                <p>
                  <strong>{d.recipientNm}</strong> · {d.recipientPhone}
                  <br />({d.postalCode}) {d.roadAddr} {d.detailAddress}
                  <br />
                  {PLACE.find((p) => p.value === d.deliveryPlaceCd)?.label}
                  {d.deliveryRequest ? ` · ${d.deliveryRequest}` : ""}
                </p>
                <button type="button" className={styles.textLink} onClick={() => setStep(1)}>
                  Edit
                </button>
              </div>
            )}
          </section>

          <section className={`${styles.panel} ${step === 1 ? styles.closed : ""}`} aria-labelledby="co-payment">
            <div className={styles.panelHead}>
              <h2 id="co-payment">Payment method</h2>
              <span>Step 2/2</span>
            </div>
            {step === 2 && (
              <>
                <fieldset className={styles.methods}>
                  <legend className={styles.srOnly}>Payment method</legend>
                  {PAY_METHODS.map((m) => (
                    <label key={m.code} className={form.check}>
                      <input type="radio" name="pay" value={m.code} checked={method === m.code} onChange={() => setMethod(m.code)} />
                      {m.label}
                    </label>
                  ))}
                </fieldset>
                <fieldset className={styles.agree}>
                  <legend className={styles.srOnly}>Agreements</legend>
                  <label className={form.check}>
                    <input type="checkbox" checked={agreeOrder} onChange={(e) => setAgreeOrder(e.target.checked)} />
                    (Required) I have checked the items, prices, delivery fee, delivery date and cancellation terms of this order.
                  </label>
                  <label className={form.check}>
                    <input type="checkbox" checked={agreeTerms} onChange={(e) => setAgreeTerms(e.target.checked)} />
                    <span>
                      (Required) I agree to the Terms of Service{q?.appliedTermsVer ? ` (version ${q.appliedTermsVer})` : ""}.
                      <Link href="/terms" target="_blank">
                        View
                      </Link>
                    </span>
                  </label>
                  <p className={styles.small}>
                    We share your name, phone number and address with our delivery company to deliver your order. See our{" "}
                    <Link href="/privacy">privacy policy</Link>.
                  </p>
                </fieldset>
                {error && (
                  <p className={form.alert} role="alert">
                    {error}
                  </p>
                )}
                <button type="button" className={`${styles.btnDark} ${styles.full}`} onClick={payNow} disabled={busy || !q}>
                  {busy ? "Placing order…" : q ? `Pay now · ${formatPrice(q.paymentAmt!)}` : "Pay now"}
                </button>
              </>
            )}
          </section>
        </div>

        <aside className={styles.summary} aria-labelledby="co-bag">
          <div className={styles.panelHead}>
            <h2 id="co-bag">My bag</h2>
            <Link href="/bag" className={styles.textLink}>
              Modify bag
            </Link>
          </div>
          <ul className={styles.items}>
            {lines.map((l) => {
              const k = skus?.[l.skuId];
              const ql = q?.lines?.find((x) => x.skuId === l.skuId);
              return (
                <li key={l.skuId}>
                  <span className={styles.thumb}>{k?.thumbnailUrl && <Image src={mediaSrc(k.thumbnailUrl)!} alt="" fill sizes="80px" />}</span>
                  <span className={styles.itemInfo}>
                    <strong>{k?.styleNm}</strong>
                    <span>
                      {k?.colorDisplayNm} · Size {k?.sizeCd}
                    </span>
                    <span>Quantity: {l.qty}</span>
                  </span>
                  <span className={styles.itemPrice}>{ql ? formatPrice(ql.productAmt!) : k?.salePriceAmt != null ? formatPrice(k.salePriceAmt * l.qty) : ""}</span>
                </li>
              );
            })}
          </ul>
          {quoteError && (
            <p className={form.alert} role="alert">
              {quoteError}
            </p>
          )}
          {q && (
            <dl className={styles.totals}>
              <dt>Subtotal</dt>
              <dd>{formatPrice(q.productTotalAmt!)}</dd>
              {q.gradeDiscountAmt! > 0 && (
                <>
                  <dt>Member discount</dt>
                  <dd>−{formatPrice(q.gradeDiscountAmt!)}</dd>
                </>
              )}
              <dt>Shipping</dt>
              <dd>{q.deliveryFeeAmt === 0 ? "Free" : formatPrice(q.deliveryFeeAmt!)}</dd>
              <dt className={styles.total}>Total</dt>
              <dd className={styles.total}>{formatPrice(q.paymentAmt!)}</dd>
            </dl>
          )}
          {q && q.expectedPointAmt! > 0 && <p className={styles.small}>You will earn {formatPrice(q.expectedPointAmt!)} in points after purchase confirmation.</p>}
        </aside>
      </div>

      <PostcodeDialog
        open={postcodeOpen}
        onClose={() => setPostcodeOpen(false)}
        onPick={(r) => {
          setD((x) => ({ ...x, postalCode: r.postalCode, roadAddr: r.roadAddr, lotNumberAddr: r.lotNumberAddr, legalDongCd: r.legalDongCd }));
          setPostcodeOpen(false);
        }}
      />
      <PaymentDialog
        payment={payment}
        onClose={() => setPayment(null)}
        onApproved={(orderNo) => {
          rememberPlaced(
            orderNo,
            lines.map((l) => l.skuId),
          );
          router.push(`/checkout/complete?order=${encodeURIComponent(orderNo)}`);
        }}
        onFailed={(message) => {
          setPayment(null);
          setError(message);
        }}
      />
    </div>
  );
}
