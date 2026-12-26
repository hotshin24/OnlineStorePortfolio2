import type { ReactNode } from "react";
import styles from "./CouponPicker.module.css";

export function DiscountSection({ id, title, children }: { id: string; title: string; children: ReactNode }) {
  return <section className={styles.discounts} aria-labelledby={id}><h3 id={id}>{title}</h3>{children}</section>;
}
