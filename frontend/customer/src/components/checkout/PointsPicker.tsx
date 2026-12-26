"use client";

import { Field } from "@/components/ui/Field";
import button from "@/components/ui/Button.module.css";
import { DiscountSection } from "./DiscountSection";
import { formatPrice } from "@/lib/format";
import form from "@/components/ui/Form.module.css";
import styles from "./CouponPicker.module.css";

/** 한도에는 잔액·할인 뒤 상품 금액·최소 결제액이 반영되어 있다. 정책 금액을 화면에서 만들지 않는다. */
export function PointsPicker({ value, max, onChange, status, busy }: { value: number; max?: number; onChange: (value: number) => void; status: string; busy: boolean }) {
  if (max === 0 && value === 0) return <DiscountSection id="co-points" title="Points"><p className={styles.sub}>No points available for this order.</p></DiscountSection>;
  return <DiscountSection id="co-points" title="Points">
    <p className={styles.sub}>{max == null ? "Checking available points…" : `Available for this order: ${formatPrice(max)}`}</p>
    <Field label="Points to use" type="number" inputMode="numeric" min={0} max={max} step={1} value={value} onChange={(e) => { const n = Number(e.target.value); if (Number.isSafeInteger(n) && n >= 0) onChange(n); }} />
    <button type="button" className={`${button.btn} ${button.line}`} disabled={max == null || busy} onClick={() => onChange(max!)}>Use all</button>
    {max != null && !busy && value > max && <p className={form.alert} role="alert">You can use up to {formatPrice(max)} for this order.</p>}
    <p className={styles.sub}>Points apply to items only. A minimum payment must remain.</p>
    <p className={form.srOnly} role="status">{status}</p>
  </DiscountSection>;
}
