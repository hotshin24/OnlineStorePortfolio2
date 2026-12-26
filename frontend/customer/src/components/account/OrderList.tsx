"use client";

import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import type { ApiError } from "@/lib/auth";
import { formatPrice } from "@/lib/format";
import { listOrders, type OrderSummary } from "@/lib/order";
import { ORDER_STATUS, ymd, ymdHm } from "@/lib/orderStatus";
import { PayNowDialog, type PayTarget } from "@/components/payment/PayNowDialog";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";

// ③ Order and Returns (시안 .orderList, 설계 주문목록 화면, 구현 IM-510 A): 기간 1·3(기본)·6·12개월 (CM-45 A, ?months=),
// 결제 대기 주문은 결제 기한과 Pay now (IM-516 A). 목록은 주문 행만 읽어 취소·환불·배송 조회는 상세에서 본다.
const PERIODS = [1, 3, 6, 12];

function iso(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export function OrderList() {
  const params = useSearchParams();
  const router = useRouter();
  const path = usePathname();
  const months = PERIODS.includes(Number(params.get("months"))) ? Number(params.get("months")) : 3;
  const [orders, setOrders] = useState<OrderSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [pay, setPay] = useState<PayTarget | null>(null);

  // 결제 기한 비교 기준 시각 (쪽을 연 시각)
  const [now, setNow] = useState(0);
  useEffect(() => { setNow(Date.now()); }, []);

  useEffect(() => {
    const to = new Date();
    const from = new Date(to);
    from.setMonth(from.getMonth() - months);
    let alive = true;
    listOrders(iso(from), iso(to))
      .then((o) => {
        if (!alive) return;
        setOrders(o);
        setError(null);
      })
      .catch((e: ApiError) => {
        if (!alive) return;
        setOrders([]);
        setError(
          e?.code === "MEMBER_WITHDRAWAL_PENDING"
            ? "Your orders aren't available while account deletion is scheduled. Cancel the deletion in My Profile to see them."
            : e?.code === "IDENTITY_REVERIFICATION_REQUIRED"
              ? "Please verify your identity again to see your orders."
              : "We couldn't load your orders. Please try again.",
        );
      });
    return () => {
      alive = false;
    };
  }, [months]);

  return (
    <>
      <h1 className={styles.title}>
        <strong>Order and Returns</strong>
      </h1>
      <div className={styles.periods} role="group" aria-label="Period">
        {PERIODS.map((m) => (
          <button
            key={m}
            type="button"
            className={styles.period}
            aria-pressed={m === months}
            onClick={() => router.replace(`${path}?months=${m}`, { scroll: false })}
          >
            {m === 12 ? "1 year" : `${m} month${m > 1 ? "s" : ""}`}
          </button>
        ))}
      </div>
      {error && (
        <p className={form.alert} role="alert">
          {error}
        </p>
      )}
      {orders === null ? (
        <Loading />
      ) : orders.length === 0 ? (
        !error && <p className={styles.empty}>No orders in this period.</p>
      ) : (
        <table className={styles.table}>
          <thead>
            <tr>
              <th scope="col">Order date</th>
              <th scope="col">Order number</th>
              <th scope="col" className={styles.wide}>
                Item
              </th>
              <th scope="col" className={styles.wide}>
                Total amount
              </th>
              <th scope="col">Status</th>
              <th scope="col" className={styles.narrow}>
                <span className={form.srOnly}>Details</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {orders.map((o) => {
              const href = `/account/orders/${encodeURIComponent(o.orderNo!)}`;
              const payable = o.orderStatusCd === "PAYMENT_PENDING" && o.paymentDueAt && Date.parse(o.paymentDueAt) > now;
              return (
                <tr key={o.orderNo}>
                  <td>{ymd(o.orderedAt)}</td>
                  <td>
                    <Link href={href}>{o.orderNo}</Link>
                  </td>
                  <td className={`${styles.wide} ${styles.itemCell}`}>
                    {/* 주문 행의 대표 상품명은 " 외 N건"까지 저장돼 있어(10-6 A) 떼고 영문으로 */}
                    {(o.representativeProductNm ?? "").replace(/\s*외\s*\d+건$/, "")}
                    {o.orderItemCnt! > 1 && ` and ${o.orderItemCnt! - 1} more`}
                  </td>
                  <td className={styles.wide}>{formatPrice(o.paymentAmt)}</td>
                  <td>
                    {ORDER_STATUS[o.orderStatusCd ?? ""] ?? o.orderStatusCd}
                    {payable && (
                      <>
                        <span className={styles.due}>Pay by {ymdHm(o.paymentDueAt)}</span>
                        <button type="button" className={styles.payNow} onClick={() => setPay({ orderNo: o.orderNo!, amount: o.paymentAmt! })}>
                          Pay now
                        </button>
                      </>
                    )}
                  </td>
                  <td className={styles.narrow}>
                    <Link href={href} className={styles.rowLink} aria-label={`Order ${o.orderNo} details`} />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      )}
      <PayNowDialog target={pay} onClose={() => setPay(null)} onPaid={(no) => router.push(`/account/orders/${encodeURIComponent(no)}`)} />
    </>
  );
}
