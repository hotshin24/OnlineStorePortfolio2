import { formatPrice } from "@/lib/format";

/** 금액 표(dl)의 할인 줄. 0이거나 없으면 그리지 않는다 */
export function MinusRow({ label, amt }: { label: string; amt?: number | null }) {
  if (!amt) return null;
  return (
    <>
      <dt>{label}</dt>
      <dd>−{formatPrice(amt)}</dd>
    </>
  );
}
