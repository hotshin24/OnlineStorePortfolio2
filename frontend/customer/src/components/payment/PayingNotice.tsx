"use client";

import { useShell } from "@/components/layout/ShellProvider";
import form from "@/components/ui/Form.module.css";
import styles from "@/components/checkout/Checkout.module.css";

/** 결제를 보내는 사이 로그아웃됨 (STB-118): 다시 결제하라고 하지 않고, 로그인하면 주문 상세에서 결과를 보게 한다. 주문번호도 적지 않는다. 가는 곳은 로그인한 회원을 보고 정한다(lib/paying) */
export function PayingNotice({ next }: { next: string }) {
  const { openAuth } = useShell();
  return (
    <div className={styles.state}>
      <p className={form.notice} role="status">
        You were signed out while we were confirming your payment. Please don&apos;t pay again. Sign in to see the result in your order details.
      </p>
      <button type="button" className={styles.btnDark} onClick={() => openAuth("login", next)}>
        Sign in
      </button>
    </div>
  );
}
