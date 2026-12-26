import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { PRICE_DROP_ENABLED } from "@/config/wishlist";
import { Unsubscribe } from "@/components/account/Unsubscribe";
import styles from "@/components/auth/Auth.module.css";

// 광고 이메일의 수신거부 링크가 여는 쪽 (IM-1579 A, 회원 C-268 A). 광고 이메일은 찜 가격 인하 알림뿐이라 그 스위치를 따른다.
export const metadata: Metadata = { title: "Unsubscribe", robots: { index: false }, referrer: "no-referrer" };

export default function Page() {
  if (!PRICE_DROP_ENABLED) notFound();
  return (
    <div className={`container ${styles.page}`}>
      <section className={styles.panel} aria-labelledby="unsub-title">
        <h1 id="unsub-title" className={styles.title}>
          Unsubscribe from marketing emails
        </h1>
        <Unsubscribe />
      </section>
    </div>
  );
}
