"use client";

import { useRouter } from "next/navigation";
import { useSyncExternalStore, useEffect, useRef, useState } from "react";
import type { ApiError } from "@/lib/auth";
import { formatPrice } from "@/lib/format";
import { getOrder, startPayment, type PaymentView } from "@/lib/order";
import { PAYMENT_DISCOUNT } from "@/config/paymentDiscount";
import { fits, payName, pickOf, type OrderPayCondition } from "@/lib/paymentDiscount";
import { AREA_UNVERIFIED } from "@/config/delivery";
import { completeHref, LOCK_RETRY, LOCK_RETRY_TEXT, PAY_METHODS, startKeyFor, type StartKey } from "@/lib/payment";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import form from "@/components/ui/Form.module.css";
import { CardMismatch } from "./CardMismatch";
import { TossPaymentDialog, type TossTarget } from "./TossPaymentDialog";
import { paymentPg } from "@/lib/toss";
import { isSafari, tossUnavailable } from "@/lib/tossWindow";
import { PaymentDialog, type PendingPayment } from "./PaymentDialog";

// 결제 대기 주문 다시 결제 (구현 IM-516 A): 결제 수단을 고르고 → 결제 시작 API(주문번호로) → 체크아웃과 같은 데모 PG 창.
// 결제 창을 닫아도 주문은 결제 대기로 남아 결제 기한까지 다시 할 수 있다.
const subscribeBrowser = () => () => {};
const browserSafari = () => isSafari(navigator.userAgent);

export type PayTarget = { orderNo: string; amount: number };

type Props = { target: PayTarget | null; onClose: () => void; onPaid: (orderNo: string) => void };

export function PayNowDialog({ target, onClose, onPaid }: Props) {
  const router = useRouter();
  const [error, setError] = useState<string | null>(null);
  const [pg, setPg] = useState<"FAKE" | "TOSS_TEST" | null>(null);
  const safari = useSyncExternalStore(subscribeBrowser, browserSafari, () => false);
  useEffect(() => {
    let alive = true;
    void paymentPg().then((value) => { if (alive) setPg(value); }).catch(() => { if (alive) setError("Payment configuration is unavailable. Close and try again."); });
    return () => { alive = false; };
  }, []);
  const unavailable = (code: string) => pg === "TOSS_TEST" ? tossUnavailable(code, safari) : null;
  const [toss, setToss] = useState<TossTarget | null>(null);
  const [method, setMethod] = useState("CARD");
  const [busy, setBusy] = useState(false);
  const [payment, setPayment] = useState<PendingPayment | null>(null);
  const startKey = useRef<StartKey>(null); // 결제 시작 요청 키 (STB-37)
  // 결제 수단 할인을 받은 주문은 그 수단으로만 낸다 (M6). 취소를 기다리는 앞 결제가 있으면 그것부터 (M5)
  const [terms, setTerms] = useState<{ orderNo: string; condition: OrderPayCondition | null; dueAt: string | null } | null>(null);
  const [mismatch, setMismatch] = useState<{ paymentNo: string; view: PaymentView | null } | null>(null);
  const orderNo = target?.orderNo;
  useEffect(() => {
    if (!PAYMENT_DISCOUNT || !orderNo) return;
    let on = true;
    getOrder(orderNo)
      .then((o) => {
        if (!on) return;
        setTerms({ orderNo, condition: o.paymentCondition ?? null, dueAt: o.paymentDueAt ?? null });
        if (o.paymentCondition) setMethod(pickOf(o.paymentCondition).method);
        if (o.cancelingPaymentNo) setMismatch({ paymentNo: o.cancelingPaymentNo, view: null });
      })
      .catch(() => on && setError("We couldn't load this order. Please close this window and try again."));
    return () => {
      on = false;
    };
  }, [orderNo]);
  const known = !PAYMENT_DISCOUNT || terms?.orderNo === orderNo;
  const condition = known ? (terms?.condition ?? null) : null;

  async function start() {
    if (!target || !pg || busy) return;
    if (unavailable(method)) { setError(unavailable(method)); return; }
    const pay = PAY_METHODS.find((m) => m.code === method)!;
    setBusy(true);
    setError(null);
    try {
      if (await paymentPg() === "TOSS_TEST") {
        const order = await getOrder(target.orderNo);
        setToss({ orderNo: target.orderNo, amount: target.amount, orderName: order.items?.[0]?.styleNm || "MONOWAVE products", method: pay });
        return;
      }
      startKey.current = startKeyFor(startKey.current, target.orderNo, pay.code);
      const p = await startPayment(startKey.current.key, target.orderNo, pay.paymentMethodCd, pay.easyPayProviderCd, PAYMENT_DISCOUNT ? target.amount : undefined);
      startKey.current = null;
      if (PAYMENT_DISCOUNT && p.requestAmt !== target.amount) throw { status: 409, code: "ORDER_AMOUNT_CHANGED" } as ApiError;
      setMismatch(null);
      setPayment({ paymentNo: p.paymentNo!, orderNo: target.orderNo, amount: p.requestAmt!, methodLabel: pay.label });
    } catch (e) {
      const code = (e as ApiError)?.code;
      const canceling = (e as { paymentNo?: string }).paymentNo;
      if (code === "PAYMENT_CANCEL_UNCONFIRMED" && canceling) return setMismatch({ paymentNo: canceling, view: null });
      if (code === "ORDER_AMOUNT_CHANGED") return setError("The total for this order has changed. Please close this window and check the new amount.");
      if (code === "PAYMENT_METHOD_NOT_ALLOWED") return setError("This order can only be paid with the method its discount is for.");
      setError(
        code === "ORDER_NOT_PAYABLE"
          ? "This order can no longer be paid. The payment deadline may have passed."
          : code === "PAYMENT_IN_PROGRESS"
            ? "A payment for this order is already in progress. Please check again in a moment."
            : code === "DELIVERY_AREA_NOT_SUPPORTED"
              ? "We can't deliver to this order's address yet, so it can't be paid. Please place a new order with a different address."
              : code === "DELIVERY_AREA_UNVERIFIED"
                ? `${AREA_UNVERIFIED} This order can't be paid until then. Please contact Customer Service.`
                : code === LOCK_RETRY
                  ? LOCK_RETRY_TEXT
                  : "We couldn't start the payment. Please try again.",
      );
    } finally {
      setBusy(false);
    }
  }

  function close() {
    setError(null);
    setToss(null);
    setPayment(null);
    setMismatch(null);
    setTerms(null);
    onClose();
  }

  return (
    <>
      <ConfirmDialog
        open={target !== null && payment === null && toss === null}
        title="Pay for your order"
        confirmLabel={target ? `Continue to pay ${formatPrice(target.amount)}` : "Continue"}
        busy={busy}
        error={error}
        confirmDisabled={!pg || !known || !!mismatch || !!unavailable(method)}
        onConfirm={start}
        onClose={close}
      >
        <p>Order {target?.orderNo}</p>
        {mismatch && known && <CardMismatch key={mismatch.paymentNo} paymentNo={mismatch.paymentNo} first={mismatch.view} condition={condition} dueAt={terms?.dueAt} onPayAgain={start} busy={busy} />}
        {condition && (
          <p>
            This order includes a payment discount of {formatPrice(condition.discountAmt)}, so it can only be paid with {payName(condition, true)}. To pay another way, cancel this order and place a new one.
          </p>
        )}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>Payment method</legend>
          {PAY_METHODS.map((m) => (
            <label key={m.code} className={form.check}>
              <input type="radio" name="paynow" value={m.code} checked={method === m.code} disabled={!!unavailable(m.code) || (!!condition && !fits(condition, m))} onChange={() => setMethod(m.code)} />
              {m.label}{unavailable(m.code) && <small> · {unavailable(m.code)}</small>}
            </label>
          ))}
        </fieldset>
      </ConfirmDialog>
      {toss && <TossPaymentDialog key={toss.orderNo} target={toss} onClose={() => setToss(null)} onUnresolved={(orderNo, paymentNo) => { close(); router.push(completeHref(orderNo, paymentNo)); }} />}
      <PaymentDialog
        payment={payment}
        onClose={close}
        onApproved={(orderNo) => {
          setPayment(null);
          onPaid(orderNo);
        }}
        onUnresolved={(orderNo, paymentNo) => {
          close();
          router.push(completeHref(orderNo, paymentNo));
        }}
        onFailed={(message) => {
          setPayment(null);
          setError(message);
        }}
        onMismatch={(p, view) => {
          setPayment(null);
          setMismatch({ paymentNo: p.paymentNo, view });
        }}
      />
    </>
  );
}
