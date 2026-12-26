"use client";

import { POINTS } from "@/config/points";
import { PointsPicker } from "./PointsPicker";
import { OrderFreebies } from "./OrderFreebies";

import Image from "next/image";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { RetryCheckout } from "./RetryCheckout";
import { useSyncExternalStore, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { mediaSrc } from "@/config/site";
import { formatPrice } from "@/lib/format";
import type { ApiError } from "@/lib/auth";
import { paying } from "@/lib/paying";
import { PayingNotice } from "@/components/payment/PayingNotice";
import { createOrder, getMe, NO_COUPONS, pickedIds, quote as fetchQuote, rememberPlaced, startPayment, type Address, type CouponPicks, type OrderLine, type PaymentView, type Quote, type MyInfo } from "@/lib/order";
import type { OrderCoupon } from "@/lib/coupons";
import { COUPONS_ENABLED } from "@/config/coupons";
import { PAYMENT_DISCOUNT } from "@/config/paymentDiscount";
import { choiceOf, type PayCondition } from "@/lib/paymentDiscount";
import { AREA_UNVERIFIED, ISLAND_NOTE } from "@/config/delivery";
import { completeHref, LOCK_RETRY_TEXT, PAY_METHODS, startKeyFor, type StartKey } from "@/lib/payment";
import { DELIVERY_PLACES as PLACE } from "@/lib/orderStatus";
import { useBagState } from "@/components/layout/bag";
import { BagWaiting } from "@/components/layout/BagNotes";
import { useBagSkus } from "@/components/layout/useBagSkus";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import { cameByVoice, markVoiceCheckout } from "@/lib/voiceStore";
import { OrderReview } from "./OrderReview";
import { TossCheckout } from "@/components/payment/TossCheckout";
import { paymentPg } from "@/lib/toss";
import { isSafari, tossUnavailable } from "@/lib/tossWindow";
import { PaymentDialog, type PendingPayment } from "@/components/payment/PaymentDialog";
import { AddressFields, EMPTY_ADDRESS, addressOk as draftOk, draftFrom, needsCode as draftNeedsCode, type AddressDraft } from "@/components/address/AddressFields";
import { getAddress, listAddresses, type AddressItem } from "@/lib/addresses";
import { CouponPicker, totalStatus } from "./CouponPicker";
import { PaymentMethodSection, type CheckoutPaymentMode, type CheckoutPaymentTarget, type TossWidgetSlotProps } from "./PaymentMethodSection";
import choices from "@/components/ui/ChoiceCards.module.css";
import { PaymentMethods } from "@/components/checkout/PaymentMethods";
import { CardMismatch } from "@/components/payment/CardMismatch";
import { OrderDiscountRows } from "@/components/checkout/OrderDiscountRows";
import styles from "./Checkout.module.css";
import { Loading } from "@/components/ui/Loading";


// 화면 배치만 변경. 주문·금액·할인·주소록 계약은 기존 서버 API를 유지한다.

type Draft = AddressDraft;
const EMPTY: Draft = EMPTY_ADDRESS;

const ERROR_TEXT: Record<string, string> = {
  DELIVERY_AREA_NOT_SUPPORTED: "We can't deliver to this address yet. Please use a different delivery address.",
  DELIVERY_AREA_UNVERIFIED: `${AREA_UNVERIFIED} Please use a different address, or contact Customer Service.`,
  DELIVERY_AREA_CHECK_UNAVAILABLE: "We couldn't check whether we deliver to this address. Please try again in a moment.",
  OUT_OF_STOCK: "Some items just sold out. Please review your bag.",
  PRODUCT_NOT_ORDERABLE: "Some items are no longer available. Please review your bag.",
  PURCHASE_LIMIT_EXCEEDED: "You have reached the purchase limit for an item.",
  MINOR_ORDER_NOT_ALLOWED: "Members under 19 can't place orders yet.",
  MEMBER_NOT_ACTIVE: "This account can't place orders. Please contact Customer Service.",
  IDENTITY_REVERIFICATION_REQUIRED: "Please verify your mobile number in My Account before ordering.",
  COUPON_NOT_USABLE: "One of your coupons can't be used anymore. Please check your discounts.",
  ORDER_AMOUNT_CHANGED: "The total has changed. Please check the new amount and try again.",
  PAYMENT_ATTEMPT_LIMIT_EXCEEDED: "Too many payment attempts for this order. Please start again from your bag.",
  LOCK_CONFLICT_RETRY: LOCK_RETRY_TEXT,
  PAYMENT_IN_PROGRESS: "A payment for this order is already in progress. Please check again in a moment.",
  PG_ROUTING_NOT_FOUND: "Payment is temporarily unavailable. Please try again later.",
};
const errorText = (e: unknown) => (((e as ApiError).code?.startsWith("POINT_") || (e as ApiError).code === "ORDER_AMOUNT_BELOW_MIN") ? (e as ApiError).detail : undefined) ?? ERROR_TEXT[(e as ApiError).code ?? ""] ?? "Something went wrong. Please try again in a moment.";

/** 주문 요청 키: 같은 내용으로 다시 누르면 같은 키 → 같은 주문 (IM-51 A) */
const newKey = () => crypto.randomUUID();

type CheckoutProps = {
  paymentMode?: CheckoutPaymentMode;
  paymentUsesWidget?: boolean;
  tossWidget?: (props: TossWidgetSlotProps) => ReactNode;
  onTossPay?: (target: CheckoutPaymentTarget) => Promise<void>;
};

function CheckoutContent({ paymentMode = "FAKE", paymentUsesWidget = false, tossWidget, onTossPay }: CheckoutProps = {}) {
  const router = useRouter();
  const session = useSession();
  const { openAuth } = useShell();
  const { lines: bag, status: bagStatus } = useBagState();
  const read = useBagSkus(bag);
  const skus = read.loaded || bag.length === 0 ? read.skus : null; // 빈 장바구니는 읽을 것이 없다
  const safari = useSyncExternalStore(subscribeBrowser, browserSafari, () => false);
  const unavailable = (code: string) => paymentMode === "TOSS_TEST" ? tossUnavailable(code, safari) : null;
  const [tossReadyAmount, setTossReadyAmount] = useState<number | null>(null);
  const [orderer, setOrderer] = useState<MyInfo | null>(null);
  const [ordererError, setOrdererError] = useState(false);
  const [q, setQ] = useState<Quote | null>(null);
  // 쿠폰: 고른 것, 고를 수 있는 것, 결제를 끝내지 않은 주문이 잡고 있는 것
  const [pointUseAmt, setPointUseAmt] = useState(0);
  const [pointMax, setPointMax] = useState<number>();
  const [picks, setPicks] = useState<CouponPicks>(NO_COUPONS);
  const [coupons, setCoupons] = useState<OrderCoupon[]>([]);
  const [held, setHeld] = useState<{ orderNo: string; ids: number[] } | null>(null);
  const [qKey, setQKey] = useState(""); // q가 어떤 줄과 쿠폰의 금액인지. 지금 것과 다르면 다시 세는 중
  const [again, setAgain] = useState(0);
  const [quoteError, setQuoteError] = useState<string | null>(null);
  const [addressExpanded, setAddressExpanded] = useState(false);
  const [step, setStep] = useState<1 | 2>(1);
  const [d, setD] = useState<Draft>(EMPTY);
  const [touched, setTouched] = useState(false);
  const [areaError, setAreaError] = useState<string | null>(null);   // 배송할 수 없는 지역 (STB-47 A)
  const [checking, setChecking] = useState(false);
  const [method, setMethod] = useState("CARD");
  // 결제 수단 할인 (IM-1367 A): 고른 카드사, 달라진 금액, 다른 카드로 낸 결제
  const [card, setCard] = useState("");
  const [changed, setChanged] = useState<{ from: number; to: number } | null>(null);
  const [mismatch, setMismatch] = useState<{ paymentNo: string; view: PaymentView | null; condition: PayCondition } | null>(null);
  const shownAmt = useRef<number | null>(null);
  const choice = !paymentUsesWidget && PAYMENT_DISCOUNT ? choiceOf(method, card) : undefined;
  const [agreeOrder, setAgreeOrder] = useState(false);
  const [agreeTerms, setAgreeTerms] = useState(false);
  const [busy, setBusy] = useState(false);
  const [freebieNotice, setFreebieNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [payment, setPayment] = useState<PendingPayment | null>(null);
  const [review, setReview] = useState(false);   // 음성으로 온 주문만: 주문을 만들기 전에 한 번 더 보여 주고 손으로 누르게 한다 (AI-97 A 모양)
  // 주소록 (구현 IM-956 A): 고른 배송지 ID, 새 주소를 주소록에 저장, 기본으로
  const [book, setBook] = useState<{ max: number; items: AddressItem[] } | null>(null);
  const [chosen, setChosen] = useState<number | null>(null);
  const [saveAddr, setSaveAddr] = useState(false);
  const [saveDefault, setSaveDefault] = useState(false);
  // 만든 주문: 같은 줄·배송지·금액이면 다시 누를 때 같은 주문에 결제만 다시 시작한다
  const pending = useRef<{ sig: string; orderNo: string; key: string } | null>(null);
  const startKey = useRef<StartKey>(null); // 결제 시작 요청 키 (STB-37)
  const asked = useRef(false);

  // 로그인 전이면 로그인 팝업을 열고, 끝나면 이 쪽으로 (IM-467 A)
  useEffect(() => {
    if (session.status === "signedOut" && !asked.current) {
      asked.current = true;
      openAuth("login", "/checkout");
    }
  }, [session.status, openAuth]);

  useEffect(() => {
    if (session.status !== "signedIn") return;
    let alive = true;
    void getMe().then((me) => { if (alive) setOrderer(me); }).catch(() => { if (alive) setOrdererError(true); });
    return () => { alive = false; };
  }, [session.status]);

  // 구매할 수 있는 줄만 주문한다 (OC-369 A)
  const lines: OrderLine[] = useMemo(
    () => (skus ? bag.filter((l) => skus[l.skuId]?.purchasable).map((l) => ({ skuId: l.skuId, qty: l.qty })) : []),
    [bag, skus],
  );
  const linesKey = JSON.stringify(lines);
  const askKey = linesKey + pointUseAmt + JSON.stringify(picks) + (choice ? JSON.stringify(choice) : "");
  const ready = !!q && qKey === askKey;
  const pointsInvalid = POINTS === "on" && ready && pointMax != null && pointUseAmt > pointMax;

  function applyQuote(r: Quote, key: string) {
    setQ(r);
    setPointMax(r.maxPointUseAmt);
    setQKey(key);
    // 금액이 달라지면 앞의 동의는 무효다. 새 금액을 알리고 다시 받는다 (IM-1367 A)
    const to = r.paymentAmt!;
    if (shownAmt.current !== null && shownAmt.current !== to) {
      setChanged({ from: shownAmt.current, to });
      setAgreeOrder(false);
    }
    shownAmt.current = to;
    const fresh = r.availableCoupons ?? [];
    // 고른 쿠폰이 목록에서 빠져도 이름과 까닭을 보이도록 남긴다
    setCoupons((old) => [...fresh, ...old.filter((c) => pickedIds(picks).includes(c.memberCouponId) && !fresh.some((f) => f.memberCouponId === c.memberCouponId))]);
  }

  useEffect(() => {
    if (session.status !== "signedIn" || !skus || lines.length === 0) return;
    let alive = true;
    fetchQuote(lines, undefined, picks, choice, POINTS === "on" ? pointUseAmt : undefined)
      .then((r) => alive && (applyQuote(r, askKey), setQuoteError(null)))
      .catch((e) => alive && (setQ(null), setQuoteError(errorText(e))));
    return () => {
      alive = false;
    };
    // askKey가 줄과 고른 쿠폰을 대신한다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [session.status, skus, askKey, again]);

  // 주소록에 기본 배송지가 있으면 그것으로 채우고, 없으면 받는 사람 이름만 회원 이름으로 (IM-494 A, 주소록 IM-956 A)
  useEffect(() => {
    if (session.status !== "signedIn") return;
    let alive = true;
    listAddresses()
      .then(async (b) => {
        if (!alive) return;
        setBook({ max: b.maxCount, items: b.items });
        const def = b.items.find((x) => x.defaultYn);
        if (def) {
          const a = await getAddress(def.deliveryAddressId);
          if (alive) {
            setD(draftFrom(a));
            setChosen(a.deliveryAddressId);
            setAddressExpanded(false);
          }
        } else {
          const me = await getMe();
          if (alive) setD((x) => (x.recipientNm ? x : { ...x, recipientNm: me.name ?? "" }));
        }
      })
      .catch(() => getMe().then((me) => alive && setD((x) => (x.recipientNm ? x : { ...x, recipientNm: me.name ?? "" }))).catch(() => undefined));
    return () => {
      alive = false;
    };
  }, [session.status]);

  async function pickSaved(v: string) {
    setAreaError(null);
    if (v === "NEW") {
      setChosen(null);
      setAddressExpanded(true);
      setD((x) => ({ ...EMPTY, recipientNm: x.recipientNm }));
      return;
    }
    const a = await getAddress(Number(v)).catch(() => null);
    if (a) {
      setD(draftFrom(a));
      setChosen(a.deliveryAddressId);
      setAddressExpanded(false);
      setSaveAddr(false);
    }
  }

  const needsCode = draftNeedsCode(d);
  const addressOk = draftOk(d);
  const unusable = Object.keys(q?.unusedCoupons ?? {}).length > 0;
  const bookFull = !!book && book.items.length >= book.max;

  function finish(orderNo: string, paymentNo?: string) {
    markVoiceCheckout(false);
    rememberPlaced(
      orderNo,
      lines.map((l) => l.skuId),
    );
    router.push(completeHref(orderNo, paymentNo));
  }

  if (session.status === "unknown") return <Loading />;
  if (session.status === "signedOut" && paying()) return <PayingNotice next="/checkout" />;
  if (session.status === "signedOut")
    return (
      <div className={styles.state}>
        <p>Please sign in to check out.</p>
        <button type="button" className={styles.btnDark} onClick={() => openAuth("login", "/checkout")}>
          Sign in
        </button>
      </div>
    );
  if (bagStatus !== "ready") return <BagWaiting />;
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

  /** 결제 단계로: 배송할 수 있는 지역인지 먼저 확인한다. 막는 것은 지역 오류뿐이고, 다른 오류는 전처럼 주문할 때 알린다 */
  async function toPayment() {
    setAreaError(null);
    setChecking(true);
    try {
      applyQuote(await fetchQuote(lines, d.postalCode, picks, choice, POINTS === "on" ? pointUseAmt : undefined), askKey);
    } catch (e) {
      if ((e as ApiError).code?.startsWith("DELIVERY_AREA_")) return setAreaError(errorText(e));
      if ((e as ApiError).code?.startsWith("POINT_") || (e as ApiError).code === "ORDER_AMOUNT_BELOW_MIN") {
        setQ(null);
        setQuoteError(errorText(e));
        return;
      }
    } finally {
      setChecking(false);
    }
    setStep(2);
  }

  async function payNow() {
    if (!q || !ready || pointsInvalid || busy || checking || step !== 2 || quoteError || (paymentMode === "TOSS_TEST" && (tossReadyAmount !== q?.paymentAmt || !tossWidget || !onTossPay))) return;
    setError(null);
    if (!paymentUsesWidget && unavailable(method)) { setError(unavailable(method)); return; }
    if (!agreeOrder || !agreeTerms) {
      setError("Please agree to the required items.");
      return;
    }
    if (unusable) {
      setError("Remove the coupons that can't be used.");
      return;
    }
    setBusy(true);
    const pay = PAY_METHODS.find((m) => m.code === method)!;
    const addr = address();
    // 할인을 받은 때만 고른 수단을 주문에 넣는다. 할인이 없으면 수단을 바꿔도 같은 주문이다
    const paid = choice && q.paymentMethodDiscountAmt ? choice : undefined;
    const sig = JSON.stringify([lines, addr, q.paymentAmt, picks, paid, pointUseAmt]);
    try {
      if (await paymentPg() !== paymentMode) throw new Error("Payment environment changed; reload checkout");
      if (pending.current?.sig !== sig) pending.current = { sig, orderNo: "", key: newKey() };
      if (!pending.current.orderNo) {
        const o = await createOrder(pending.current.key, lines, q.paymentAmt!, addr, q.appliedTermsVer!, picks, {
          deliveryAddressId: chosen,
          saveAddress: chosen == null && saveAddr && !bookFull,
          makeDefaultAddress: chosen == null && saveAddr && saveDefault,
        }, paid, POINTS === "on" ? pointUseAmt : undefined);
        setFreebieNotice(o.freebieNotice ?? null);
        pending.current.orderNo = o.orderNo!;
        setHeld({ orderNo: o.orderNo!, ids: pickedIds(picks) });
      }
      if (paymentMode === "TOSS_TEST") {
        rememberPlaced(pending.current.orderNo, lines.map((line) => line.skuId));
        await onTossPay!({ orderNo: pending.current.orderNo, amount: q.paymentAmt!, orderName: skus?.[lines[0]?.skuId]?.styleNm ?? "Order", method: pay });
        return;
      }
      startKey.current = startKeyFor(startKey.current, pending.current.orderNo, pay.code);
      const p = await startPayment(startKey.current.key, pending.current.orderNo, pay.paymentMethodCd, pay.easyPayProviderCd, PAYMENT_DISCOUNT ? q.paymentAmt : undefined);
      startKey.current = null;
      if (PAYMENT_DISCOUNT && p.requestAmt !== q.paymentAmt) throw { status: 409, code: "ORDER_AMOUNT_CHANGED" } as ApiError; // 보인 금액과 다르면 결제창을 열지 않는다
      setMismatch(null);
      setPayment({ paymentNo: p.paymentNo!, orderNo: pending.current.orderNo, amount: p.requestAmt!, methodLabel: pay.label });
    } catch (e) {
      const code = (e as ApiError).code;
      if (code === "ORDER_AMOUNT_CHANGED" || code === "COUPON_NOT_USABLE") {
        pending.current = null;
        const r = await fetchQuote(lines, undefined, picks, choice, POINTS === "on" ? pointUseAmt : undefined).catch(() => null);
        if (r) applyQuote(r, askKey);
        else setQ(null);
      }
      const canceling = (e as { paymentNo?: string }).paymentNo;
      if (code === "PAYMENT_CANCEL_UNCONFIRMED" && canceling && choice) return setMismatch({ paymentNo: canceling, view: null, condition: choice });
      if (code === "ORDER_NOT_PAYABLE") pending.current = null; // 기한이 지난 주문은 새로 만든다
      setError(errorText(e));
    } finally {
      setBusy(false);
      setReview(false);
    }
  }

  const payBlockedReason = busy ? "Placing your order…" : checking ? "Checking your delivery address…"
    : step !== 2 ? "Check your delivery address with Continue before paying."
    : quoteError ? "Reload the total above before paying." : !ready ? "Waiting for the updated total…"
    : pointsInvalid ? "Reduce your points to the available amount."
    : mismatch ? "Resolve the previous payment before paying again."
    : !paymentUsesWidget && unavailable(method) ? unavailable(method)
    : paymentMode === "TOSS_TEST" && (tossReadyAmount !== q?.paymentAmt || !tossWidget || !onTossPay) ? "Waiting for test payment to be ready. If this continues, reload checkout." : null;

  return (
    <div className={`container ${styles.page}`}>
      <header className={styles.pageHead}>
        <Link href="/bag" className={styles.textLink}>Back to bag</Link>
        <h1 className={styles.title}>Checkout</h1>
      </header>
      <div className={styles.layout}>
        <div className={styles.main}>
          <section className={styles.panel} aria-labelledby="co-orderer">
            <div className={styles.panelHead}><h2 id="co-orderer">Orderer</h2></div>
            <p className={styles.orderer} role="status">{orderer ? [orderer.name, orderer.maskedEmail, orderer.maskedMobilePhone].filter(Boolean).join(" · ") || "Account details unavailable." : ordererError ? "Your account details could not be loaded." : "Loading account details…"}</p>
          </section>
          <section className={styles.panel} aria-labelledby="co-address">
            <div className={styles.panelHead}>
              <h2 id="co-address">Delivery address</h2>
            </div>
            {step === 1 ? (
              <form
                noValidate
                onSubmit={(e) => {
                  e.preventDefault();
                  setTouched(true);
                  if (addressOk && !checking) void toPayment();
                }}
              >
                {book && book.items.length > 0 && (
                  <div className={styles.select}>
                    <ListboxSelect
                      size="form"
                      label="Saved addresses"
                      options={[...book.items.map((a) => ({ value: String(a.deliveryAddressId), label: `${a.aliasNm ?? a.recipientNm}${a.defaultYn ? " (Default)" : ""} · ${a.roadAddr}` })), { value: "NEW", label: "Use a new address" }]}
                      value={chosen == null ? "NEW" : String(chosen)}
                      onChange={(v) => void pickSaved(v)}
                    />
                  </div>
                )}
                {chosen != null && !addressExpanded && <div className={styles.summaryAddress}>
                  <p><strong>{d.recipientNm}</strong> · {d.recipientPhone}<br />({d.postalCode}) {d.roadAddr} {d.detailAddress}<br />{d.deliveryRequest}</p>
                  <button type="button" className={styles.textLink} onClick={() => setAddressExpanded(true)}>Edit</button>
                </div>}
                {(chosen == null || addressExpanded) && <AddressFields
                  d={d}
                  touched={touched}
                  onChange={(next) => {
                    setD(next);
                    setAreaError(null);
                    if (chosen != null && JSON.stringify(next) !== JSON.stringify(d)) setChosen(null); // 고친 주소는 새 주소로 본다
                  }}
                />}
                {chosen == null && (
                  <div className={styles.saveAddress}>
                    <label className={form.check}>
                      <input type="checkbox" checked={saveAddr} disabled={bookFull} onChange={(e) => setSaveAddr(e.target.checked)} />
                      <span>{bookFull ? `Your address book is full (${book!.max} addresses)` : "Save to address book"}</span>
                    </label>
                    {saveAddr && !bookFull && (
                      <label className={form.check}>
                        <input type="checkbox" checked={saveDefault} onChange={(e) => setSaveDefault(e.target.checked)} />
                        <span>Make this my default address</span>
                      </label>
                    )}
                  </div>
                )}
                <p className={styles.small}>{ISLAND_NOTE}</p>
                {areaError && (
                  <p className={form.alert} role="alert">
                    {areaError}
                  </p>
                )}
                <button type="submit" className={`${styles.btnLine} ${styles.full}`} disabled={checking}>
                  {checking ? "Checking…" : "Continue"}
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
                <button type="button" className={styles.textLink} onClick={() => { setStep(1); setAgreeOrder(false); }}>
                  Edit
                </button>
              </div>
            )}
          </section>

          <section className={styles.panel} aria-labelledby="co-items">
            <div className={styles.panelHead}><h2 id="co-items">Order items</h2><Link href="/bag" className={styles.textLink}>Modify bag</Link></div>
          {skus && bag.some((l) => !skus[l.skuId]?.purchasable) && <p className={form.alert} role="alert">Some items are unavailable and cannot be ordered. <Link href="/bag">Review your bag</Link></p>}
          <ul className={styles.items}>
            {lines.map((l) => {
              const k = skus?.[l.skuId];
              const ql = q?.lines?.find((x) => x.skuId === l.skuId);
              return (
                <li key={l.skuId}>
                  <span className={styles.thumb}>{k?.thumbnailUrl && <Image src={mediaSrc(k.thumbnailUrl)!} alt="" fill sizes="104px" />}</span>
                  <span className={styles.itemInfo}>
                    <strong>{k?.styleNm}</strong>
                    <span>
                      {k?.colorDisplayNm} · Size {k?.sizeCd} · Qty {l.qty}
                    </span>
                    {ql?.promotionDiscountAmt ? <span>{ql.promotionNm ?? "Sale"} −{formatPrice(ql.promotionDiscountAmt)}</span> : null}
                  </span>
                  <span className={styles.itemPrice}>{ql ? formatPrice(ql.productAmt!) : k?.salePriceAmt != null ? formatPrice(k.salePriceAmt * l.qty) : ""}</span>
                </li>
              );
            })}
          </ul>
          </section>
          {(q?.freebie || freebieNotice) && <section className={styles.panel} aria-labelledby="co-gifts">
            <div className={styles.panelHead}><h2 id="co-gifts">Gifts</h2></div>
          {freebieNotice && <p className={form.notice} role="status">{freebieNotice}</p>}
          {q && <OrderFreebies item={ready && !quoteError ? q.freebie : undefined} preview />}
          </section>}
          {(COUPONS_ENABLED || POINTS === "on") && <section className={styles.panel} aria-labelledby="co-discounts">
            <div className={styles.panelHead}><h2 id="co-discounts">Coupons &amp; points</h2></div>
                {COUPONS_ENABLED && (
                  <CouponPicker
                    coupons={coupons}
                    lines={lines.map((l) => ({ skuId: l.skuId, name: skus?.[l.skuId]?.styleNm ?? "" }))}
                    picks={picks}
                    onChange={(next) => {
                      setPicks(next);
                      setError(null);
                    }}
                    unused={ready ? (q.unusedCoupons ?? {}) : {}}
                    freeAlready={q?.deliveryFeeAmt === 0 && q.deliveryFeeDiscountReasonCd !== "COUPON"}
                    held={held}
                    status={quoteError || picks === NO_COUPONS ? "" : totalStatus(ready, q?.paymentAmt)}
                  />
                )}
          {ready && ((q.couponDiscountAmt ?? 0) > 0 || (q.pointUsedAmt ?? 0) > 0) && <p className={styles.small} role="status">{[q.couponDiscountAmt ? `Coupons applied: −${formatPrice(q.couponDiscountAmt)}` : null, q.pointUsedAmt ? `Points applied: −${formatPrice(q.pointUsedAmt)}` : null].filter(Boolean).join(" · ")}</p>}
          {POINTS === "on" && <PointsPicker value={pointUseAmt} max={pointMax} busy={!ready} onChange={(n) => { setPointUseAmt(n); setAgreeOrder(false); setError(null); }} status={quoteError ?? totalStatus(ready, q?.paymentAmt)} />}
          </section>}
          <section className={styles.panel} aria-labelledby="co-payment">
            <div className={styles.panelHead}>
              <h2 id="co-payment">Payment method</h2>
            </div>
            <PaymentMethodSection mode={paymentMode} widgetOnly={paymentUsesWidget} tossWidget={paymentMode === "TOSS_TEST" ? tossWidget?.({ amount: ready ? q.paymentAmt! : null, onReady: setTossReadyAmount }) : undefined}>
                {PAYMENT_DISCOUNT ? (
                  <PaymentMethods
                    method={method}
                    unavailable={unavailable}
                    card={card}
                    onChange={(m, c) => {
                      setMethod(m);
                      setCard(c);
                      setError(null);
                    }}
                    offers={q?.paymentOffers ?? []}
                    applied={ready && q.paymentMethodDiscountAmt ? { name: q.paymentMethodDiscountNm ?? "Payment discount", amt: q.paymentMethodDiscountAmt } : null}
                    better={ready ? (q.betterPayment ?? null) : null}
                    changed={ready ? changed : null}
                    locked={!!mismatch}
                  />
                ) : (
                <fieldset className={choices.group} disabled={!!mismatch}>
                  <legend className={styles.srOnly}>Payment method</legend>
                  {(["CARD", "EASY_PAY"] as const).map((kind) => <div key={kind}>
                    <h3 className={choices.heading}>{kind === "CARD" ? "Card" : "Easy pay"}</h3>
                    <div className={choices.cards}>{PAY_METHODS.filter((m) => m.paymentMethodCd === kind).map((m) => (
                      <label key={m.code} className={choices.choice} data-selected={method === m.code}>
                        <input type="radio" name="pay" value={m.code} checked={method === m.code} disabled={!!unavailable(m.code)} onChange={() => setMethod(m.code)} />
                        <span className={choices.details}>{m.code === "CARD" && <svg aria-hidden="true" width="28" height="20" viewBox="0 0 28 20" fill="none"><rect x="1" y="1" width="26" height="18" rx="3" stroke="currentColor"/><path d="M1 6h26M5 14h7" stroke="currentColor"/></svg>}{m.code === "TOSS_PAY" ? <span className={choices.logo}><Image src="/payments/toss-pay.png" alt={m.label} width={7501} height={2500} unoptimized /></span> : <strong>{m.label}</strong>}<small className={choices.description}>{unavailable(m.code) ?? (m.code === "CARD" ? "All major Korean cards" : "Continue with your wallet")}</small></span><span className={choices.tick} aria-hidden="true">{method === m.code ? "✓" : ""}</span>
                      </label>
                    ))}</div>
                  </div>)}
                </fieldset>
                )}
            </PaymentMethodSection>
          </section>
          <section className={styles.panel} aria-labelledby="co-agreements">
            <div className={styles.panelHead}><h2 id="co-agreements">Agreements</h2></div>
                <fieldset className={styles.agree}>
                  <legend className={styles.srOnly}>Agreements</legend>
                  <label className={form.check}>
                    <input type="checkbox" checked={agreeOrder} onChange={(e) => (setAgreeOrder(e.target.checked), setChanged(null))} />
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
                    {error} <button type="button" className={styles.textLink} onClick={() => window.location.reload()}>Reload</button>{" "}<button type="button" className={styles.textLink} onClick={() => { setError(null); void payNow(); }} disabled={busy || !ready || step !== 2}>Try again</button>
                  </p>
                )}
                {mismatch && <CardMismatch key={mismatch.paymentNo} paymentNo={mismatch.paymentNo} first={mismatch.view} condition={mismatch.condition} onPayAgain={payNow} busy={busy} />}
          </section>
        </div>

        <aside className={styles.summary} aria-labelledby="co-bag" aria-busy={!ready && !quoteError}>
          <div className={styles.panelHead}><h2 id="co-bag">My bag</h2></div>
          <ul className={styles.miniItems}>{lines.map((line) => { const sku = skus?.[line.skuId]; return <li key={line.skuId}>{sku?.thumbnailUrl && <Image src={mediaSrc(sku.thumbnailUrl)!} alt="" width={48} height={60} unoptimized />}<span>{sku?.styleNm ?? "Item"}<small>Qty {line.qty}</small></span></li>; })}</ul>
          <p className={styles.small}>Delivery · {d.roadAddr ? `${d.roadAddr} ${d.detailAddress}` : "Choose a delivery address"}</p>
          <p className={styles.small}>Payment · {paymentUsesWidget ? "Choose in the payment widget" : PAY_METHODS.find((m) => m.code === method)?.label}</p>
          <p className={styles.quoteStatus} role="status" aria-live="polite">{!ready && !quoteError ? "Updating total…" : ""}</p>
          {quoteError && (
            <p className={form.alert} role="alert">
              {quoteError}{" "}
              <button type="button" className={styles.textLink} onClick={() => setAgain((n) => n + 1)}>Reload</button>
            </p>
          )}
          {!q && !quoteError && <div className={styles.skeleton} aria-hidden="true"><span /><span /><span /></div>}
          {q && (
            <dl className={styles.totals}>
              <dt>Subtotal</dt>
              <dd>{formatPrice(q.productTotalAmt!)}</dd>
            <OrderDiscountRows amounts={{ ...q, depositUsedAmt: undefined }} paymentDiscount={q.paymentMethodDiscountAmt} />
              <dt>Shipping</dt>
              <dd>{q.deliveryFeeAmt === 0 ? (q.deliveryFeeDiscountReasonCd === "COUPON" ? "Free (coupon)" : "Free") : formatPrice(q.deliveryFeeAmt!)}</dd>
              <dt className={styles.total}>Total</dt>
              <dd className={styles.total}>{formatPrice(q.paymentAmt!)}</dd>
            </dl>
          )}
          {q && q.expectedPointAmt! > 0 && <p className={styles.small}>You will earn {formatPrice(q.expectedPointAmt!)} in points after purchase confirmation.</p>}
          {changed && <p className={form.notice} role="status">Total updated: {formatPrice(changed.from)} → {formatPrice(changed.to)}. Please review and agree again.</p>}
          <div className={styles.payDock}>
            <p className={styles.dockTotal}>Total <strong>{ready ? formatPrice(q.paymentAmt!) : "Updating…"}</strong></p>
            {payBlockedReason && <p id="checkout-pay-reason" className={styles.dockHint} role="status">{payBlockedReason}</p>}
                <button type="button" className={`${styles.btnDark} ${styles.full}`} aria-describedby={payBlockedReason ? "checkout-pay-reason" : undefined} onClick={() => (cameByVoice() && agreeOrder && agreeTerms ? setReview(true) : void payNow())} disabled={(!paymentUsesWidget && !!unavailable(method)) || busy || checking || step !== 2 || !ready || !!quoteError || pointsInvalid || !!mismatch || (paymentMode === "TOSS_TEST" && (tossReadyAmount !== q?.paymentAmt || !tossWidget || !onTossPay))}>
                  {busy ? "Placing order…" : q && !ready && !quoteError ? "Updating total…" : q ? `Pay now · ${formatPrice(q.paymentAmt!)}` : "Pay now"}
                </button>
          </div>
          <p className={styles.small}><Link href="/shipping-returns">Shipping information</Link> · <Link href="/shipping-returns">Returns &amp; exchanges</Link></p>
        </aside>
      </div>

      {q && (
        <OrderReview
          open={review}
          quote={q}
          items={lines.map((l) => ({ ...l, sku: skus?.[l.skuId] }))}
          to={{ name: d.recipientNm, phone: d.recipientPhone, address: `(${d.postalCode}) ${d.roadAddr} ${d.detailAddress}`, note: d.deliveryRequest }}
          onClose={() => setReview(false)}
          // 결제 창이 뜰 때까지 닫지 않는다: 두 번 누르면 두 번째가 뒤의 링크에 떨어져 결제 창 없이 쪽을 떠났다
          busy={busy}
          onConfirm={() => void payNow()}
        />
      )}
      {paymentMode === "FAKE" && <PaymentDialog
        payment={payment}
        onClose={() => setPayment(null)}
        onApproved={(orderNo) => finish(orderNo)}
        onUnresolved={finish}
        onFailed={(message) => {
          setPayment(null);
          setError(message);
        }}
        onMismatch={(p, view) => {
          setPayment(null);
          setMismatch({ paymentNo: p.paymentNo, view, condition: choice ?? choiceOf(method, "") });
        }}
      />}
    </div>
  );
}

const subscribeBrowser = () => () => {};
const browserSafari = () => isSafari(navigator.userAgent);

export function CheckoutPage(props: CheckoutProps = {}) {
  const params = useSearchParams();
  const retryOrder = params.get("retryOrder");
  if (retryOrder) return <RetryCheckout key={retryOrder} orderNo={retryOrder} canceled={params.get("paymentCanceled") === "1"} />;
  if (props.paymentMode) return <CheckoutContent {...props} />;
  return <TossCheckout render={(paymentProps) => <CheckoutContent {...paymentProps} />} />;
}
