"use client";

import { readTossAttempt, TEST_PAYMENT_NOTICE } from "@/lib/toss";
import { OrderFreebies } from "./OrderFreebies";

import Image from "next/image";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { mediaSrc } from "@/config/site";
import { formatPrice } from "@/lib/format";
import { getOrder, getPayment, takePlaced, type OrderView } from "@/lib/order";
import { MISMATCH } from "@/lib/paymentDiscount";
import { PayNowDialog } from "@/components/payment/PayNowDialog";
import { CardMismatch } from "@/components/payment/CardMismatch";
import { takeOrdered } from "@/components/layout/bag";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import styles from "./Checkout.module.css";
import { OrderDiscountRows } from "@/components/checkout/OrderDiscountRows";
import { Loading } from "@/components/ui/Loading";

// 고객 07 주문 완료 (시안 checkoutCompleted.html, 구현 IM-493 A): 주문 상세 API로 그리고,
// 결제를 마친 주문이면 그 SKU 줄을 장바구니에서 뺀다 (주문 OC-367 A). 새로 고침해도 주문 내용이 다시 보인다.
// 결제 결과를 아직 모르면(주소의 payment) 결제 상태만 15초마다 최대 5분 조회한다. PG는 다시 부르지 않는다.
// 5분이 지나도 확정되지 않으면 실패로 보지 않고 "확인 중"을 유지한다 (IM-1007 A).
const POLL_MS = 15_000;
const POLLS = 20;
const PAID = new Set(["PAID", "SHIPMENT_REQUESTED", "PREPARING", "SHIPPED", "DELIVERED", "PURCHASE_CONFIRMED"]);

const isPaid = (o: OrderView) => o.items?.some((i) => PAID.has(i.orderItemStatusCd ?? "")) ?? false;

export function OrderComplete() {
  const params = useSearchParams();
  const orderNo = params.get("order") ?? "";
  const paymentNo = params.get("payment") ?? "";
  const session = useSession();
  const { openAuth } = useShell();
  const [order, setOrder] = useState<OrderView | null>(null);
  const [freebieNotice, setFreebieNotice] = useState<string | null>(null);
  const [testPayment, setTestPayment] = useState(false);
  const [failed, setFailed] = useState(false);
  const [payStatus, setPayStatus] = useState<string | null>(null);
  const [wrongCard, setWrongCard] = useState(false); // 다른 카드로 낸 결제 (PYC-254 A)
  const [paying, setPaying] = useState(false);
  const [waited, setWaited] = useState(false); // 5분을 다 기다림
  const [checking, setChecking] = useState(false);

  const readOrder = useCallback(
    () =>
      getOrder(orderNo)
        .then((o) => {
          try { setFreebieNotice(sessionStorage.getItem(`monowave.freebie-notice:${orderNo}`)); } catch { setFreebieNotice(null); }
          setTestPayment(readTossAttempt()?.orderNo === orderNo);
          setFailed(false);
          setOrder(o);
          if (isPaid(o)) takeOrdered(takePlaced(orderNo)); // 결제가 확정된 주문만 장바구니에서 뺀다 (OC-367 A)
        })
        .catch(() => setFailed(true)),
    [orderNo],
  );

  useEffect(() => {
    if (session.status === "signedOut") openAuth("login", `/checkout/complete?order=${encodeURIComponent(orderNo)}`);
    if (session.status !== "signedIn" || !orderNo) return;
    void readOrder();
  }, [session.status, orderNo, openAuth, readOrder]);

  /** 결제 상태를 한 번 조회. 끝난 상태면 주문도 다시 읽고 true */
  const checkPayment = useCallback(async () => {
    const view = await getPayment(paymentNo).catch(() => null);
    const st = view?.paymentStatusCd ?? null;
    if (st !== "APPROVED" && st !== "FAILED" && st !== "EXPIRED") return false;
    const o = await getOrder(orderNo).catch(() => null);
    if (!o) return false;
    if (isPaid(o)) takeOrdered(takePlaced(orderNo));
    setOrder(o);
    setPayStatus(st);
    setWrongCard(view?.paymentFailureReasonCd === MISMATCH);
    return true;
  }, [orderNo, paymentNo]);

  const unresolved = !!order && !!paymentNo && !isPaid(order) && payStatus === null;
  useEffect(() => {
    if (!unresolved || waited) return;
    let left = POLLS;
    let timer: ReturnType<typeof setTimeout>;
    let alive = true;
    const next = () => {
      timer = setTimeout(async () => {
        const finished = await checkPayment();
        if (!alive || finished) return;
        if (--left > 0) next();
        else setWaited(true);
      }, POLL_MS);
    };
    next();
    return () => {
      alive = false;
      clearTimeout(timer);
    };
  }, [unresolved, waited, checkPayment]);

  if (failed || !orderNo)
    return (
      <div className={styles.state}>
        <p role="alert">We couldn&apos;t find this order. {orderNo && <button type="button" className={styles.textLink} onClick={() => void readOrder()}>Reload</button>}</p>
        <Link href="/" className={styles.btnLine}>
          Continue shopping
        </Link>
      </div>
    );
  // 로그인이 풀리면 로그인 창 뒤로도 배송지를 보이지 않는다
  if (session.status === "unknown") return <Loading />;
  if (session.status === "signedOut")
    return (
      <div className={styles.state}>
        <p>Please sign in to see your order.</p>
        <button type="button" className={styles.btnDark} onClick={() => openAuth("login", `/checkout/complete?order=${encodeURIComponent(orderNo)}`)}>
          Sign in
        </button>
      </div>
    );
  if (!order) return <Loading />;

  const paid = isPaid(order);
  const declined = payStatus === "FAILED" || payStatus === "EXPIRED";
  const shipping = (order.baseDeliveryFeeAmt ?? 0) + (order.remoteAreaDeliveryFeeAmt ?? 0) - (order.deliveryFeeDiscountAmt ?? 0);
  return (
    <div className={`container ${styles.page}`}>
      {testPayment && <p className={form.notice}>{TEST_PAYMENT_NOTICE}</p>}
      <h1 className={styles.thanks}>{paid ? "Thank you!" : unresolved ? "We're confirming your payment" : declined ? "Your payment didn't go through" : "Your order is waiting for payment"}</h1>
      <p className={styles.lead}>
        Your order #{order.orderNo} {paid ? "has been placed successfully." : "has been created."}
      </p>
      {paid ? (
        <p className={styles.small}>We will send you an order confirmation. You can check your order status in My Account.</p>
      ) : unresolved ? (
        <div className={form.notice} role="status">
          <p>
            {waited
              ? "This is taking longer than usual. We're still confirming your payment, so please don't pay again. You can check the result later in My Account."
              : "This can take a few minutes. Please don't pay again. This page updates by itself."}
          </p>
          {waited && (
            <button
              type="button"
              className={styles.btnLine}
              disabled={checking}
              onClick={async () => {
                setChecking(true);
                await checkPayment();
                setChecking(false);
              }}
            >
              {checking ? "Checking…" : "Check again"}
            </button>
          )}
        </div>
      ) : wrongCard ? (
        <>
          <CardMismatch paymentNo={paymentNo} condition={order.paymentCondition ?? null} dueAt={order.paymentDueAt} onPayAgain={() => setPaying(true)} />
          <PayNowDialog target={paying ? { orderNo, amount: order.paymentAmt! } : null} onClose={() => setPaying(false)} onPaid={() => (setPaying(false), setWrongCard(false), void readOrder())} />
        </>
      ) : payStatus === "APPROVED" ? (
        <p className={form.notice}>This order could not be completed. Your payment will be canceled automatically.</p>
      ) : (
        <p className={form.notice}>
          {declined ? "You have not been charged. " : ""}You can pay for this order from Order details before the payment deadline.
        </p>
      )}

      {freebieNotice && <p className={form.notice} role="status">{freebieNotice}</p>}
      <OrderFreebies item={order.freebie} />
      <h2 className={styles.sectionTitle}>Order confirmation</h2>
      <div className={styles.meta}>
        <span>Order date: {order.orderedAt?.slice(0, 10)}</span>
        <span>Order number: {order.orderNo}</span>
      </div>
      <div className={styles.layout}>
        <ul className={styles.doneItems}>
          {order.items?.map((i) => (
            <li key={i.orderItemNo}>
              <span className={styles.thumb}>{i.productImageUrl && <Image src={mediaSrc(i.productImageUrl)!} alt="" fill sizes="90px" />}</span>
              <span className={styles.itemInfo}>
                <strong>{i.styleNm}</strong>
                <span>
                  {i.colorDisplayNm} · Size {i.sizeNm}
                </span>
                <span>Quantity: {i.orderQty}</span>
                {i.itemPromotionDiscountAmt ? <span>{i.promotionNm ?? "Sale"} −{formatPrice(i.itemPromotionDiscountAmt)}</span> : null}
              </span>
              <span className={styles.itemPrice}>{formatPrice(i.itemPaymentAmt!)}</span>
            </li>
          ))}
        </ul>
        <aside className={styles.summary}>
          <div className={styles.facts}>
            <h3>1. Delivery address</h3>
            <p>
              {order.recipientNm} · {order.recipientMobilePhoneMasked}
              <br />({order.postalCodeVal}) {order.roadAddr} {order.detailAddress}
            </p>
          </div>
          <div className={styles.facts}>
            <h3>2. Shipping</h3>
            <p>Standard delivery · {shipping === 0 ? (order.deliveryFeeDiscountReasonCd === "COUPON" ? "Free (coupon)" : "Free") : formatPrice(shipping)}</p>
          </div>
          <dl className={styles.totals}>
            <dt>Subtotal</dt>
            <dd>{formatPrice(order.productTotalAmt!)}</dd>
            <OrderDiscountRows amounts={order} paymentDiscount={order.paymentCondition?.discountAmt} />
            <dt className={styles.total}>Total</dt>
            <dd className={styles.total}>{formatPrice(order.paymentAmt!)}</dd>
          </dl>
          <div className={styles.actions}>
            <Link href={`/account/orders/${encodeURIComponent(order.orderNo!)}`} className={`${styles.btnDark} ${styles.full}`}>
              Order details
            </Link>
            <Link href="/" className={`${styles.btnLine} ${styles.full}`}>
              Continue shopping
            </Link>
          </div>
        </aside>
      </div>
    </div>
  );
}
