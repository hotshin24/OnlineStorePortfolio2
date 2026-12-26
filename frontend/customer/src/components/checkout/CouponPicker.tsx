"use client";

import Link from "next/link";
import { DiscountSection } from "./DiscountSection";
import { benefitText, COUPON_UNUSED, type OrderCoupon } from "@/lib/coupons";
import type { CouponPicks } from "@/lib/order";
import { day } from "@/lib/day";
import { formatPrice } from "@/lib/format";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import styles from "./CouponPicker.module.css";

// 체크아웃의 쿠폰 고르기 (구현 IM-1363 A: 처음에는 비어 있고 고객이 고른다). 고를 수 있는 쿠폰, 쓰지 못한 까닭, 금액은 모두 서버의 미리 보기가 정한다.

type Props = {
  coupons: OrderCoupon[];
  lines: { skuId: number; name: string }[];
  picks: CouponPicks;
  onChange: (next: CouponPicks) => void;
  /** 고른 쿠폰 가운데 쓰지 못한 것과 까닭 */
  unused: Record<string, string>;
  /** 쿠폰이 없어도 무료배송인 주문 */
  freeAlready: boolean;
  /** 결제를 끝내지 않아 이 쿠폰들을 잡고 있는 주문 */
  held: { orderNo: string; ids: number[] } | null;
  /** 화면 낭독기에 알리는 금액 상태 */
  status: string;
};

export function CouponPicker({ coupons, lines, picks, onChange, unused, freeAlready, held, status }: Props) {
  const of = (kind: string) => coupons.filter((c) => c.kind === kind);
  const items = lines.map((l) => ({ ...l, coupons: of("PRODUCT_COUPON").filter((c) => c.skuIds.includes(l.skuId)) })).filter((l) => l.coupons.length > 0);
  const bag = of("CART_COUPON");
  const shipping = of("DELIVERY_FEE_COUPON");

  const pickItem = (skuId: number, id: number | null) => {
    // 쿠폰 한 장은 한 상품에만: 다른 상품에 고른 것이면 그쪽에서 뺀다
    const next = Object.fromEntries(Object.entries(picks.items).filter(([k, v]) => Number(k) !== skuId && v !== id));
    onChange({ ...picks, items: id == null ? next : { ...next, [skuId]: id } });
  };

  const slot = (label: string, options: OrderCoupon[], value: number | null, set: (id: number | null) => void) => {
    const chosen = options.find((c) => c.memberCouponId === value);
    const why = value == null ? undefined : unused[value];
    const holding = why && value != null && held?.ids.includes(value) ? held.orderNo : null;
    return (
      <div className={styles.slot} role="group" aria-label={label}>
        <ListboxSelect
          size="form"
          label={label}
          options={[{ value: "", label: "No coupon" }, ...options.map((c) => ({ value: String(c.memberCouponId), label: `${c.name} · ${benefitText(c.benefit)}${c.minPurchaseAmt > 0 ? ` · Min ${formatPrice(c.minPurchaseAmt)}` : ""}` }))]}
          value={value == null ? "" : String(value)}
          onChange={(v) => set(v ? Number(v) : null)}
        />
        {chosen && !why && (
          <p className={styles.sub}>
            {benefitText(chosen.benefit)}
            {chosen.minPurchaseAmt > 0 && ` · On orders over ${formatPrice(chosen.minPurchaseAmt)}`} · Use by {day(chosen.expiresAt)}
          </p>
        )}
        {why && (
          <p className={styles.why} role="alert">
            {holding ? (
              <>
                This coupon is being used in <Link href={`/account/orders/${encodeURIComponent(holding)}`}>order {holding}</Link>. You can finish paying for it there.
              </>
            ) : (
              (COUPON_UNUSED[why] ?? COUPON_UNUSED.NOT_USABLE)
            )}
            <button type="button" className={form.textLink} aria-label={`Remove ${chosen?.name ?? "coupon"}`} onClick={() => set(null)}>
              Remove
            </button>
          </p>
        )}
      </div>
    );
  };

  const showShipping = shipping.length > 0 && (!freeAlready || picks.delivery != null);
  const none = items.length === 0 && bag.length === 0 && shipping.length === 0;
  return (
    <DiscountSection id="co-discount" title="Discounts">
      {none ? (
        <p className={styles.sub}>
          You don&apos;t have any coupons for this order.{" "}
          <Link href="/account/coupons" target="_blank">
            My Coupons
          </Link>
        </p>
      ) : (
        <p className={styles.sub}>{coupons.length === 1 ? "You have 1 coupon for this order." : `You have ${coupons.length} coupons for this order.`}</p>
      )}
      {items.map((l) => (
        <div key={l.skuId}>{slot(l.name, l.coupons, picks.items[l.skuId] ?? null, (id) => pickItem(l.skuId, id))}</div>
      ))}
      {bag.length > 0 && slot("Bag coupon", bag, picks.cart, (id) => onChange({ ...picks, cart: id }))}
      {showShipping && slot("Shipping coupon", shipping, picks.delivery, (id) => onChange({ ...picks, delivery: id }))}
      {shipping.length > 0 && !showShipping && <p className={styles.sub}>Your delivery is already free.</p>}
      <p className={form.srOnly} role="status">
        {status}
      </p>
    </DiscountSection>
  );
}

/** 쿠폰을 바꾼 뒤 읽어 줄 글 */
export const totalStatus = (ready: boolean, amt?: number) => (ready ? (amt == null ? "" : `Total updated: ${formatPrice(amt)}`) : "Updating total…");
