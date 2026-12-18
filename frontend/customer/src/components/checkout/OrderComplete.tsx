"use client";

import Image from "next/image";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { mediaSrc } from "@/config/site";
import { formatPrice } from "@/lib/format";
import { getOrder, takePlaced, type OrderView } from "@/lib/order";
import { removeFromBag } from "@/components/layout/bag";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import styles from "./Checkout.module.css";
import { Loading } from "@/components/ui/Loading";

// 고객 07 주문 완료 (시안 checkoutCompleted.html, 구현 IM-493 A): 주문 상세 API로 그리고,
// 결제를 마친 주문이면 그 SKU 줄을 장바구니에서 뺀다 (주문 OC-367 A). 새로 고침해도 주문 내용이 다시 보인다.
const PAID = new Set(["PAID", "SHIPMENT_REQUESTED", "PREPARING", "SHIPPED", "DELIVERED", "PURCHASE_CONFIRMED"]);

export function OrderComplete() {
  const orderNo = useSearchParams().get("order") ?? "";
  const session = useSession();
  const { openAuth } = useShell();
  const [order, setOrder] = useState<OrderView | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (session.status === "signedOut") openAuth("login", `/checkout/complete?order=${encodeURIComponent(orderNo)}`);
    if (session.status !== "signedIn" || !orderNo) return;
    getOrder(orderNo)
      .then((o) => {
        setOrder(o);
        takePlaced(orderNo).forEach(removeFromBag);
      })
      .catch(() => setFailed(true));
  }, [session.status, orderNo, openAuth]);

  if (failed || !orderNo)
    return (
      <div className={styles.state}>
        <p>We couldn&apos;t find this order.</p>
        <Link href="/" className={styles.btnLine}>
          Continue shopping
        </Link>
      </div>
    );
  if (!order) return <Loading />;

  const paid = order.items?.some((i) => PAID.has(i.orderItemStatusCd ?? "")) ?? false;
  const shipping = (order.baseDeliveryFeeAmt ?? 0) - (order.deliveryFeeDiscountAmt ?? 0);
  return (
    <div className={`container ${styles.page}`}>
      <h1 className={styles.thanks}>{paid ? "Thank you!" : "Your order is waiting for payment"}</h1>
      <p className={styles.lead}>
        Your order #{order.orderNo} {paid ? "has been placed successfully." : "has been created."}
      </p>
      {paid ? (
        <p className={styles.small}>We will send you an order confirmation. You can check your order status in My Account.</p>
      ) : (
        <p className={form.notice}>We are still confirming your payment. Please check your order again in a few minutes.</p>
      )}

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
            <p>Standard delivery · {shipping === 0 ? "Free" : formatPrice(shipping)}</p>
          </div>
          <dl className={styles.totals}>
            <dt>Subtotal</dt>
            <dd>{formatPrice(order.productTotalAmt!)}</dd>
            {order.gradeDiscountAmt! > 0 && (
              <>
                <dt>Member discount</dt>
                <dd>−{formatPrice(order.gradeDiscountAmt!)}</dd>
              </>
            )}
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
