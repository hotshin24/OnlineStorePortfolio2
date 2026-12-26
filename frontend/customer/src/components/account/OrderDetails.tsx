"use client";

import { OrderFreebies } from "../checkout/OrderFreebies";

import { PREVIEW_ENABLED } from "@/config/preview";
import Image from "next/image";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { mediaSrc } from "@/config/site";
import type { ApiError } from "@/lib/auth";
import { formatPrice } from "@/lib/format";
import { paying, payingPayment, setPaying } from "@/lib/paying";
import { cancelOrder, confirmPurchase, getOrder, getPayment, type OrderView } from "@/lib/order";
import { POINTS } from "@/config/points";
import { TRACKING_ENABLED } from "@/config/tracking";
import { ParcelCard } from "@/components/delivery/ParcelCard";
import { OrderDiscountRows } from "@/components/checkout/OrderDiscountRows";
import { DELIVERY_PLACES, ITEM_STATUS, ORDER_STATUS, REFUND_STATUS, ymd, ymdHm } from "@/lib/orderStatus";
import { PayNowDialog, type PayTarget } from "@/components/payment/PayNowDialog";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { OrderItemReview, useOrderReviews } from "@/components/review/OrderItemReview";
import { OrderReturns } from "./OrderReturns";
import type { ReturnsView } from "@/lib/returns";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";
import { orLockText } from "@/lib/lockRetry";

// ④ Order Details (시안 .orderDetails 상태별, 설계 주문상세 화면, 구현 IM-510~IM-512·IM-516).
// 취소 버튼은 서버 판정 cancelable일 때만 (IM-512 A), 운송장은 창고를 떠난 출고만 (IM-511 A), 결제 대기는 Pay now (IM-516 A).
type Pending = { kind: "cancel" } | { kind: "confirm"; itemNo: string; name: string } | null;

const PLACE: Record<string, string> = Object.fromEntries(DELIVERY_PLACES.map((p) => [p.value, p.label]));

export function OrderDetails({ orderNo }: { orderNo: string }) {
  const [order, setOrder] = useState<OrderView | null>(null);
  const [failed, setFailed] = useState<string | null>(null);
  const [pending, setPending] = useState<Pending>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [pay, setPay] = useState<PayTarget | null>(null);
  const [returns, setReturns] = useState<ReturnsView | null>(null);
  const onReturns = useCallback((v: ReturnsView) => setReturns(v), []);

  const reviews = useOrderReviews(orderNo);
  const [now, setNow] = useState(0);
  useEffect(() => { setNow(Date.now()); }, []);

  const load = useCallback(
    () =>
      getOrder(orderNo)
        .then(setOrder)
        .catch((e: ApiError) =>
          setFailed(
            e?.code === "MEMBER_WITHDRAWAL_PENDING"
              ? "Your orders aren't available while account deletion is scheduled."
              : e?.code === "IDENTITY_REVERIFICATION_REQUIRED"
                ? "Please verify your identity again to see your orders."
                : "We couldn't find this order.",
          ),
        ),
    [orderNo],
  );

  useEffect(() => {
    void load();
  }, [load]);

  // 결제를 보내는 사이 로그인이 바뀌었다 돌아옴 (STB-118): 결과가 정해질 때까지 묻고, 그 전에는 다시 결제하는 단추를 두지 않는다
  const asked = useSearchParams().get("payment");
  const [own, setOwn] = useState<string | null>(null);
  useEffect(() => { setOwn(paying() === orderNo ? payingPayment() : null); }, [orderNo]);
  const [settled, setSettled] = useState<string | null>(null);
  // 같은 쪽에 있던 채 로그인하면 결제번호가 주소에 나중에 붙으므로 그릴 때마다 본다
  const waiting = asked ?? own;
  const confirming = waiting !== settled ? waiting : null;
  const [late, setLate] = useState(false);
  useEffect(() => {
    if (paying() === orderNo) setPaying(null);
    if (!confirming) return;
    let ready = 0;
    let left = 40;   // 2분. 그 뒤에는 묻지 않고 안내만 남긴다
    const timer = setInterval(async () => {
      if (--left <= 0) {
        clearInterval(timer);
        setLate(true);
      }
      const st = (await getPayment(confirming).catch((e: ApiError) => (e?.status === 404 ? { paymentStatusCd: "EXPIRED" } : null)))?.paymentStatusCd;   // 없는 결제번호면 더 묻지 않는다
      ready = st === "READY" ? ready + 1 : 0;   // 결제사에 보낸 적이 없는 결제: 늦게 닿는 요청이 있을 수 있어 세 번 본다
      if (st !== "APPROVED" && st !== "FAILED" && st !== "EXPIRED" && ready < 3) return;
      clearInterval(timer);
      await load();
      setSettled(confirming);
    }, 3000);
    return () => clearInterval(timer);
  }, [confirming, orderNo, load]);

  async function act() {
    if (!pending || !order) return;
    setBusy(true);
    setError(null);
    try {
      setOrder(pending.kind === "cancel" ? await cancelOrder(orderNo) : await confirmPurchase(orderNo, pending.itemNo));
      setPending(null);
    } catch (e) {
      const code = (e as ApiError)?.code;
      setError(
        code === "ORDER_NOT_CANCELABLE"
          ? "Your order is already being prepared at our warehouse, so it can no longer be canceled. You can return it after delivery."
          : code === "ORDER_ITEM_NOT_CONFIRMABLE"
            ? "Purchase can be confirmed only after delivery."
            : orLockText(code, "Something went wrong. Please try again."),
      );
      if (code === "ORDER_NOT_CANCELABLE") void load();
    } finally {
      setBusy(false);
    }
  }

  if (failed)
    return (
      <>
        <Link href="/account/orders" className={styles.back}>
          Back
        </Link>
        <p className={form.alert} role="alert">
          {failed}
        </p>
      </>
    );
  if (!order) return <Loading />;

  const items = order.items ?? [];
  const waybills = order.waybills ?? [];
  const shipping = (order.baseDeliveryFeeAmt ?? 0) + (order.remoteAreaDeliveryFeeAmt ?? 0) - (order.deliveryFeeDiscountAmt ?? 0);
  const itemName = new Map(items.map((i) => [i.orderItemNo!, i.styleNm ?? ""]));
  // 결과 불명 결제가 있으면 새 결제가 막히므로 결제 기한 안내와 결제 단추를 함께 숨긴다 (PYC-243)
  const payable = !confirming && order.orderStatusCd === "PAYMENT_PENDING" && !order.paymentRetryBlocked && order.paymentDueAt && Date.parse(order.paymentDueAt) > now;
  const delivered = items.some((i) => ["DELIVERED", "PURCHASE_CONFIRMED"].includes(i.orderItemStatusCd ?? ""));
  // 처리 중인 반품이 있는 상품은 그날 저절로 확정되지 않으므로 날짜를 적지 않는다
  const returning = new Set((returns?.claims ?? []).filter((c) => !c.completedAt && !c.withdrawnAt && c.claimStatusCd !== "REJECTED").flatMap((c) => c.items.map((i) => i.orderItemNo)));
  const notices = items.filter((i) => i.withdrawalRestrictionNoticeCn);

  return (
    <>
      <Link href="/account/orders" className={styles.back}>
        Back
      </Link>
      <h1 className={styles.title}>
        <strong>Order and Returns</strong>
        <span>
          Order Details
          {order.orderStatusCd === "ALL_CANCELED" && <em>Cancellation completed</em>}
        </span>
      </h1>
      {order.freebie && <section aria-label="Complimentary gift">
        <h2>Complimentary gift</h2>
        <p>{order.freebie.name} × {order.freebie.qty} · {({ RESERVED: "Reserved", PREPARING: "Preparing shipment", SHIPPED: "Shipped", RELEASED: "Released", FOLLOW_UP_WAITING: "Awaiting a separate shipment" } as Record<string, string>)[order.freebie.statusCd] ?? order.freebie.statusCd}</p>
        <ul>{order.freebie.waybills.map((w) => <li key={w.trackingNo}>{w.trackingNo} · {w.statusCd} · {ymdHm(w.shippedAt)}</li>)}</ul>
      </section>}
      <div className={styles.meta}>
        <i>Order date : {ymd(order.orderedAt)}</i>
        <i>Order number : {order.orderNo}</i>
        <i>Status : {ORDER_STATUS[order.orderStatusCd ?? ""] ?? order.orderStatusCd}</i>
      </div>
      {confirming && order.orderStatusCd === "PAYMENT_PENDING" && (
        <p className={form.notice} role="status">
          We&apos;re confirming your payment. Please don&apos;t pay again.{late && " This is taking longer than usual. Please check back later."}
        </p>
      )}
      {payable && (
        <p className={form.notice} role="status">
          <strong>Awaiting payment</strong>
          Please complete your payment by {ymdHm(order.paymentDueAt)}. After that the order is canceled automatically.
        </p>
      )}

      <div className={styles.detail}>
        <ol className={styles.items}>
          {items.map((i) => (
            <li key={i.orderItemNo} className={styles.item}>
              <Link href={`/products/${encodeURIComponent(i.styleNo!)}`} className={styles.thumb} tabIndex={-1} aria-hidden>
                {i.productImageUrl && <Image src={mediaSrc(i.productImageUrl)!} alt="" fill sizes="100px" />}
              </Link>
              <dl>
                <dt>
                  <Link href={`/products/${encodeURIComponent(i.styleNo!)}`}>{i.styleNm}</Link>
                </dt>
                <dd>
                  {i.colorDisplayNm} · Size : {i.sizeNm}
                </dd>
                <dd>Quantity : {i.orderQty}</dd>
                <dd className={styles.status}>
                  {i.orderItemStatusCd === "DELIVERED" && i.deliveredAt
                    ? `Delivered ${ymd(i.deliveredAt)}`
                    : `${ITEM_STATUS[i.orderItemStatusCd ?? ""] ?? i.orderItemStatusCd}${i.deliveredAt ? ` · Delivered ${ymd(i.deliveredAt)}` : ""}`}
                  {i.purchaseConfirmedAt && ` · Confirmed ${ymd(i.purchaseConfirmedAt)}`}
                </dd>
                {i.canceledQty! > 0 && i.orderItemStatusCd !== "CANCELED" && (
                  <dd className={styles.status}>
                    {i.canceledQty} canceled{i.cancelReasonCd === "OUT_OF_STOCK" ? " (out of stock)" : ""}
                  </dd>
                )}
                {i.itemPromotionDiscountAmt ? <dd>{i.promotionNm ?? "Sale"} −{formatPrice(i.itemPromotionDiscountAmt)}</dd> : null}
                <dd className={styles.price}>Total price : {formatPrice(i.itemPaymentAmt)}</dd>
                {i.orderItemStatusCd === "DELIVERED" && i.autoPurchaseConfirmDueDt && !returning.has(i.orderItemNo!) && Date.parse(`${i.autoPurchaseConfirmDueDt}T23:59:59+09:00`) >= now && (
                  <dd className={styles.status}>This purchase will be confirmed automatically on {ymd(i.autoPurchaseConfirmDueDt)}.</dd>
                )}
                {i.orderItemStatusCd === "DELIVERED" && (
                  <dd>
                    <button type="button" className={styles.itemButton} onClick={() => setPending({ kind: "confirm", itemNo: i.orderItemNo!, name: i.styleNm ?? "" })}>
                      Confirm purchase
                    </button>
                  </dd>
                )}
                <OrderItemReview page={reviews} orderNo={orderNo} orderItemNo={i.orderItemNo!} name={i.styleNm ?? ""} />
              </dl>
            </li>
          ))}
        </ol>

        <div className={styles.box}>
          <ol>
            <li>
              <h2>1. Shipping option</h2>
              <p>Standard delivery</p>
              <address>
                {order.recipientNm}
                <br />({order.postalCodeVal}) {order.roadAddr} {order.detailAddress}
                <br />
                {order.recipientMobilePhoneMasked}
                {order.deliveryPlaceCd && PLACE[order.deliveryPlaceCd] && (
                  <>
                    <br />
                    {PLACE[order.deliveryPlaceCd]}
                  </>
                )}
              </address>
            </li>
            <li>
              <h2>2. Shipping method</h2>
              <p>{waybills[0]?.carrierNm ?? "Parcel delivery"} : {shipping === 0 ? (order.deliveryFeeDiscountReasonCd === "COUPON" ? "Free (coupon)" : "Free") : formatPrice(shipping)}</p>
              {TRACKING_ENABLED
                ? waybills.map((w, i) => (
                    <ParcelCard
                      key={w.trackingNo}
                      parcel={w}
                      title={waybills.length > 1 ? `Parcel ${i + 1} of ${waybills.length}` : "Your parcel"}
                      items={waybills.length > 1 ? w.orderItemNos?.map((n) => itemName.get(n)).join(", ") : undefined}
                      historyOf={orderNo}
                    />
                  ))
                : waybills.map((w) => (
                    <p key={w.trackingNo} className={styles.waybill}>
                      Tracking number{" "}
                      {PREVIEW_ENABLED ? (
                        <>Demo tracking number · {w.trackingNo}</>
                      ) : w.trackingUrl ? (
                        <a href={w.trackingUrl} target="_blank" rel="noopener noreferrer">
                          {w.trackingNo}
                        </a>
                      ) : (
                        w.trackingNo
                      )}
                      <br />
                      {w.deliveredAt ? `Delivered ${ymd(w.deliveredAt)}` : w.expectedDeliveryDt ? `Expected by ${ymd(w.expectedDeliveryDt)}` : ""}
                      {waybills.length > 1 && w.orderItemNos!.length > 0 && <> · {w.orderItemNos!.map((n) => itemName.get(n)).join(", ")}</>}
                    </p>
                  ))}
            </li>
            <li>
              <h2>3. Payment</h2>
              <p>
                {order.paymentUnconfirmed
                  ? order.orderStatusCd === "PAYMENT_EXPIRED"
                    ? "We're still confirming your payment. This order has closed, so if the payment went through we'll refund it in full."
                    : "We're confirming your payment. Please don't pay again."
                  : order.paymentCanceledNoCharge
                    ? `This payment was canceled. Nothing is left to be charged.${order.paymentRetryBlocked && order.orderStatusCd === "PAYMENT_PENDING" ? " To buy these items, please place a new order." : ""}`
                    : order.orderStatusCd === "PAYMENT_PENDING" || order.orderStatusCd === "PAYMENT_EXPIRED"
                    ? "Not paid"
                    : "Paid"}
              </p>
            </li>
          </ol>
          <dl className={styles.totals}>
            <dt>Subtotal</dt>
            <dd>{formatPrice(order.productTotalAmt)}</dd>
            <OrderDiscountRows amounts={order} paymentDiscount={order.paymentCondition?.discountAmt} />
            <dt>Shipping</dt>
            <dd>{shipping === 0 ? (order.deliveryFeeDiscountReasonCd === "COUPON" ? "Free (coupon)" : "Free") : formatPrice(shipping)}</dd>
            <dt className={styles.total}>Total</dt>
            <dd className={styles.total}>{formatPrice(order.paymentAmt)}</dd>
          </dl>
          {POINTS !== "off" && !!order.expectedPointAmt && !["PAYMENT_EXPIRED", "ALL_CANCELED", "ALL_RETURNED", "CANCELED_RETURNED"].includes(order.orderStatusCd ?? "") && (
            <p className={styles.waybill}>
              {order.orderStatusCd === "COMPLETED" ? `You earned ${formatPrice(order.expectedPointAmt)} in points.` : `You'll earn ${formatPrice(order.expectedPointAmt)} in points when you confirm your purchase.`}
            </p>
          )}
        </div>
      </div>

      <OrderFreebies item={order.freebie} />
      {(order.refunds ?? []).length > 0 && (
        <section className={styles.block} aria-labelledby="od-refunds">
          <h2 id="od-refunds" className={styles.sectionTitle}>
            Refunds
          </h2>
          <ul className={styles.refunds}>
            {order.refunds!.map((r, k) => (
              <li key={k}>
                <span>{formatPrice(r.refundAmt)}</span>
                <span>{REFUND_STATUS[r.customerStatusCd ?? ""] ?? r.customerStatusCd}</span>
                <span>{r.completedAt ? `Refunded ${ymd(r.completedAt)}` : `Requested ${ymd(r.requestedAt)}`}</span>
              </li>
            ))}
          </ul>
        </section>
      )}

      <OrderReturns orderNo={orderNo} onView={onReturns} />

      {notices.length > 0 && (
        <details className={styles.notice}>
          <summary>Return restrictions</summary>
          {notices.map((i) => (
            <p key={i.orderItemNo}>
              {i.styleNm}: {i.withdrawalRestrictionNoticeCn}
            </p>
          ))}
        </details>
      )}

      <div className={styles.bottomButtons}>
        {payable && (
          <button type="button" className={styles.btnDarkFull} onClick={() => setPay({ orderNo: order.orderNo!, amount: order.paymentAmt! })}>
            Pay now
          </button>
        )}
        {!PREVIEW_ENABLED && waybills.length === 1 && waybills[0].trackingUrl && (
          <a href={waybills[0].trackingUrl} target="_blank" rel="noopener noreferrer" className={styles.btnDarkFull}>
            Track order
          </a>
        )}
        {order.cancelable && (
          <button type="button" className={styles.btnLineFull} onClick={() => setPending({ kind: "cancel" })}>
            Cancel order
          </button>
        )}
        {/* 반품 단추는 하나 (CL-112 A): 신청할 상품이 남았거나, 배송이 끝났는데 아직 신청이 없을 때 */}
        {returns && (returns.candidates.length > 0 || (delivered && returns.claims.length === 0)) && (
          <Link href={`/account/orders/${encodeURIComponent(orderNo)}/return`} className={styles.btnDarkFull}>
            Request a return
          </Link>
        )}
      </div>

      <ConfirmDialog
        open={pending !== null}
        title={pending?.kind === "cancel" ? "Cancel this order?" : "Confirm purchase?"}
        confirmLabel={pending?.kind === "cancel" ? "Cancel order" : "Confirm purchase"}
        cancelLabel="Close"
        busy={busy}
        error={error}
        onConfirm={act}
        onClose={() => {
          setPending(null);
          setError(null);
        }}
      >
        {pending?.kind === "cancel" ? (
          <p>All items in this order will be canceled and {formatPrice(order.paymentAmt)} will be refunded to your original payment method.
            {(order.couponDiscountAmt || order.deliveryFeeDiscountReasonCd === "COUPON") && " Coupons you used are returned unless they have expired."}
          </p>
        ) : (
          <p>
            Confirm that you received {pending?.kind === "confirm" ? pending.name : ""}. This can&apos;t be undone. You can still request a return
            within the return period after delivery.
          </p>
        )}
      </ConfirmDialog>
      <PayNowDialog
        target={pay}
        onClose={() => setPay(null)}
        onPaid={() => {
          setPay(null);
          void load();
        }}
      />
    </>
  );
}
