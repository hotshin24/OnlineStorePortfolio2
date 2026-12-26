"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useSession } from "@/components/layout/session";
import { PayNowDialog } from "@/components/payment/PayNowDialog";
import { getOrder, type OrderView } from "@/lib/order";
import { completeHref } from "@/lib/payment";
import { TEST_PAYMENT_NOTICE } from "@/lib/toss";
import { formatPrice } from "@/lib/format";

/** Retry the existing order; never create another order or consume coupons again. */
export function RetryCheckout({ orderNo, canceled = false }: { orderNo: string; canceled?: boolean }) {
  const session = useSession();
  const router = useRouter();
  const [order, setOrder] = useState<OrderView | null>(null);
  const [error, setError] = useState(false);
  const [pay, setPay] = useState(false);
  useEffect(() => {
    if (session.status !== "signedIn") return;
    let alive = true;
    void getOrder(orderNo).then((value) => { if (alive) setOrder(value); }).catch(() => { if (alive) setError(true); });
    return () => { alive = false; };
  }, [orderNo, session.status]);
  const visible = session.status === "signedIn" && order;
  return <section className="container" aria-label="Checkout payment retry">
    <h1>Checkout · Try payment again</h1><p>{TEST_PAYMENT_NOTICE}</p>
    <p role="status">{canceled ? "Payment canceled. You can try again." : "Your payment was canceled or declined. Review the existing order and choose a payment method again."}</p>
    {session.status === "signedOut" && <p>Please sign in through My Orders to continue.</p>}
    {error && <p role="alert">We could not load this order. Check My Orders before paying again.</p>}
    {visible && <><p>Order {orderNo} · {formatPrice(order.paymentAmt ?? 0)}</p>
      <ul>{order.items?.map((item, i) => <li key={i}>{item.styleNm} · {item.orderQty}</li>)}</ul>
      <button type="button" onClick={() => setPay(true)}>Choose payment method and retry</button>
      <PayNowDialog target={pay ? { orderNo, amount: order.paymentAmt ?? 0 } : null} onClose={() => setPay(false)} onPaid={() => router.replace(completeHref(orderNo))} />
    </>}
    <p><Link href="/account/orders">View my orders</Link></p>
  </section>;
}
