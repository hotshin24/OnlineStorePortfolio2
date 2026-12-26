"use client";

import form from "@/components/ui/Form.module.css";
import { Loading } from "@/components/ui/Loading";
import { formatPrice } from "@/lib/format";
import { reloadBag, useBagState, type BagLine } from "./bag";

/** 옮긴 결과와 바꾸지 못한 까닭. 서랍과 장바구니 쪽이 함께 쓴다 */
export function BagNotes() {
  const { notice, error } = useBagState();
  return (
    <>
      <div role="status">{notice && <p className={form.notice}>{notice}</p>}</div>
      {error && (
        <p className={form.alert} role="alert">
          {error}
        </p>
      )}
    </>
  );
}

/** 읽는 중이거나 읽지 못함. 비었다고 하지 않는다 */
export function BagWaiting() {
  const { status } = useBagState();
  if (status === "loading") return <Loading />;
  return (
    <p className={form.alert} role="alert">
      Your bag couldn&apos;t be loaded.{" "}
      <button type="button" className={form.textLink} onClick={reloadBag}>
        Try again
      </button>
    </p>
  );
}

/** 담을 때보다 내린 금액 (회원만) */
export const PriceDrop = ({ line }: { line: BagLine }) => (line.priceDropAmt ? <small>Price dropped {formatPrice(line.priceDropAmt)} since you added it</small> : null);
