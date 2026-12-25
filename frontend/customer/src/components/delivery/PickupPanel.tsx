"use client";

import { useState } from "react";
import { ymd } from "@/lib/orderStatus";
import { PICKUP_FAILED, pickupStatus, type Pickup } from "@/lib/tracking";
import form from "@/components/ui/Form.module.css";
import { ParcelCard } from "./ParcelCard";
import { PickupAddressDialog } from "./PickupAddressDialog";
import styles from "./Delivery.module.css";

// 반품 한 건의 택배 회수 상태 (태그 트리 D2). "Return received"는 물건을 받았다는 뜻이고 환불은 주문 상세의 Refunds 구역이 보인다.

const OVER = ["ARRIVAL_CHECKING", "PICKUP_COMPLETED", "CANCELED"];

export function PickupPanel({ pickup: p, orderNo, claimNo, onChanged }: { pickup: Pickup; orderNo: string; claimNo: string; onChanged: () => void }) {
  const [editing, setEditing] = useState(false);
  const [saved, setSaved] = useState(false);
  const id = `pu-${claimNo}`;
  const over = OVER.includes(p.statusCd);
  const collected = p.parcels.some((x) => x.waybillStatusCd !== "INVOICE_ISSUED");
  return (
    <div className={styles.pickup} role="group" aria-labelledby={id}>
      <h3 id={id}>Pickup</h3>
      <p className={styles.status}>{pickupStatus(p)}</p>
      {p.statusCd === "PICKUP_FAILED" && p.failureReasonCd && PICKUP_FAILED[p.failureReasonCd] && <div className={form.notice}>{PICKUP_FAILED[p.failureReasonCd]}</div>}
      {p.autoCancelDt && <div className={form.notice}>We couldn&apos;t collect your return. Please contact us by {ymd(p.autoCancelDt)}, or this request will be canceled.</div>}
      {p.takeOutOfBox && <div className={form.notice}>Please take the canceled item out of the box before pickup.</div>}
      {p.lost && <div className={form.notice}>The carrier lost your return. We&apos;ll refund you for it.</div>}
      {!over && (
        <dl>
          {(p.scheduledVisitDt || p.preferredDt) && (
            <>
              <dt>Pickup date</dt>
              <dd>{p.scheduledVisitDt ? ymd(p.scheduledVisitDt) : `Preferred: ${ymd(p.preferredDt)}`}</dd>
            </>
          )}
          <dt>Collected from</dt>
          <dd>
            {p.senderNm} · {p.address}
          </dd>
        </dl>
      )}
      {p.addressChangeable && !p.confirming && (
        <button type="button" className={styles.change} aria-haspopup="dialog" onClick={() => (setSaved(false), setEditing(true))}>
          Change pickup address
        </button>
      )}
      {!p.addressChangeable && p.statusCd === "PICKUP_BOOKED" && !collected && <p className={styles.sub}>To change the address now, contact Customer Service.</p>}
      <p className={form.srOnly} role="status">
        {saved ? "Pickup address saved." : ""}
      </p>
      {p.parcels.map((x, i) => (
        <ParcelCard key={x.trackingNo} parcel={x} title={p.parcels.length > 1 ? `Return parcel ${i + 1} of ${p.parcels.length}` : "Return parcel"} historyOf={orderNo} returning />
      ))}
      <PickupAddressDialog
        open={editing}
        orderNo={orderNo}
        claimNo={claimNo}
        onClose={(stale) => {
          setEditing(false);
          if (stale) onChanged();
        }}
        onSaved={() => {
          setEditing(false);
          setSaved(true);
          onChanged();
        }}
      />
    </div>
  );
}
