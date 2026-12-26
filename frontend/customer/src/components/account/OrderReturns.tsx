"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import type { ApiError } from "@/lib/auth";
import { ymd } from "@/lib/orderStatus";
import { getReturns, returnErrorText, RETURN_ADDRESS, RETURN_REASON, hasRejectedReturnItems, returnStatusText, withdrawReturn, type ReturnClaim, type ReturnsView } from "@/lib/returns";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { TRACKING_ENABLED } from "@/config/tracking";
import { PickupPanel } from "@/components/delivery/PickupPanel";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";
import r from "./Returns.module.css";

// 주문 상세의 반품 구역 (클레임 CL-112 A·CL-113 A): 신청 목록과 도착 전 신청 취소. 반품할 수 있는 상품이 있는지는 onView로 알린다.

export function OrderReturns({ orderNo, onView }: { orderNo: string; onView: (v: ReturnsView) => void }) {
  const [view, setView] = useState<ReturnsView | null>(null);
  const [target, setTarget] = useState<ReturnClaim | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const show = useCallback(
    (v: ReturnsView) => {
      setView(v);
      onView(v);
    },
    [onView],
  );

  useEffect(() => {
    getReturns(orderNo)
      .then(show)
      .catch(() => {});
  }, [orderNo, show]);

  async function withdraw() {
    if (!target) return;
    setBusy(true);
    setError(null);
    try {
      show(await withdrawReturn(orderNo, target.claimNo));
      setTarget(null);
    } catch (e) {
      setError(returnErrorText((e as ApiError)?.code));
    } finally {
      setBusy(false);
    }
  }

  if (!view || view.claims.length === 0) return null;
  return (
    <section className={styles.block} aria-labelledby="od-returns">
      <h2 id="od-returns" className={styles.sectionTitle}>
        Returns
      </h2>
      <ul className={r.claims}>
        {view.claims.map((c) => (
          <li key={c.claimNo} className={r.claim}>
            <div className={r.claimHead}>
              <span>
                Return {c.claimNo} · Requested {ymd(c.requestedAt)}
              </span>
              <span>{returnStatusText(c)}</span>
            </div>
            <ul className={r.claimItems}>
              {c.items.map((i) => (
                <li key={i.orderItemNo}>
                  {i.styleNm} ({i.colorNm} / {i.sizeNm}) · Qty {i.requestedQty} · {RETURN_REASON[i.reasonCd] ?? i.reasonCd} · Received {i.approvedQty}/{i.requestedQty}
                  {(i.itemResultCd === "REJECTED" || i.itemResultCd === "PARTIALLY_APPROVED") && ` · Rejected ${i.requestedQty - i.approvedQty} – item not received`}
                </li>
              ))}
            </ul>
            {TRACKING_ENABLED && c.pickup && <PickupPanel pickup={c.pickup} orderNo={orderNo} claimNo={c.claimNo} onChanged={() => void getReturns(orderNo).then(show).catch(() => {})} />}
            {c.claimStatusCd === "APPROVED" && !c.pickup && (
              <p className={r.sub}>
                Please send the items to {RETURN_ADDRESS}.{" "}
                {c.faultPartyCd === "SELLER" ? "Send them cash on delivery; we pay the return cost." : "You pay the cost of sending them back."}
              </p>
            )}
            {hasRejectedReturnItems(c) && (
              <p className={r.sub}>
                The items not received were rejected and will not be refunded. Any refund for received items is handled separately. If you have already sent the rejected items or disagree with this decision, ask for a review through <Link href="/customer-service" className={form.textLink}>Customer Service</Link> and provide your order number, return number and tracking details.
              </p>
            )}
            {c.withdrawable && (
              <button type="button" className={`${styles.itemButton} ${r.claimButton}`} onClick={() => setTarget(c)}>
                Cancel return request
              </button>
            )}
          </li>
        ))}
      </ul>
      <ConfirmDialog
        open={target !== null}
        title="Cancel this return request?"
        confirmLabel="Cancel request"
        cancelLabel="Close"
        busy={busy}
        error={error}
        onConfirm={withdraw}
        onClose={() => {
          setTarget(null);
          setError(null);
        }}
      >
        <p>Return {target?.claimNo} will be cancelled. If you have already sent the items, please keep this request open.</p>
      </ConfirmDialog>
      {error && !target && (
        <p className={form.alert} role="alert">
          {error}
        </p>
      )}
    </section>
  );
}
