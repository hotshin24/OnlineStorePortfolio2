"use client";

import { useEffect, useRef, useState } from "react";
import type { ApiError } from "@/lib/auth";
import { getPickupAddress, pickupErrorText, savePickupAddress, type PickupAddress } from "@/lib/tracking";
import { AddressFields, addressOk, type AddressDraft } from "@/components/address/AddressFields";
import styles from "@/components/account/AddressBook.module.css";

// 회수 주소 바꾸기 창 (태그 트리 D3, DC-257 A). 창의 모양과 칸은 주소록과 같다. 저장할 때 서버가 접수됐는지 다시 본다.

type Props = { open: boolean; orderNo: string; claimNo: string; onClose: (stale: boolean) => void; onSaved: () => void };

export function PickupAddressDialog({ open, orderNo, claimNo, onClose, onSaved }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const busy = useRef(false);
  const stale = useRef(false);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) {
      stale.current = false;
      d.showModal();
    }
    if (!open && d.open) d.close();
  }, [open]);
  const close = () => busy.current || onClose(stale.current);
  return (
    <dialog ref={ref} className={styles.popup} aria-labelledby={`pickup-title-${claimNo}`} onCancel={(e) => (e.preventDefault(), close())}>
      {open && (
        <div className={styles.inner}>
          <button type="button" className={styles.close} aria-label="Close" onClick={close} />
          <h2 id={`pickup-title-${claimNo}`} className={styles.popupTitle}>
            Change pickup address
          </h2>
          <p className={styles.lead}>Required fields are marked with an (*).</p>
          <Form orderNo={orderNo} claimNo={claimNo} onBusy={(b) => (busy.current = b)} onStale={() => (stale.current = true)} onSaved={onSaved} />
        </div>
      )}
    </dialog>
  );
}

function Form({ orderNo, claimNo, onBusy, onStale, onSaved }: { orderNo: string; claimNo: string; onBusy: (b: boolean) => void; onStale: () => void; onSaved: () => void }) {
  const [from, setFrom] = useState<PickupAddress | null>(null);
  const [d, setD] = useState<AddressDraft | null>(null);
  const [touched, setTouched] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let on = true;
    getPickupAddress(orderNo, claimNo)
      .then((a) => {
        if (!on) return;
        setFrom(a);
        setD({ ...a, lotNumberAddr: a.lotNumberAddr ?? "", legalDongCd: a.legalDongCd ?? "", detailAddress: a.detailAddress ?? "", entranceAccessMethodCd: "FREE_ACCESS", entranceAccess: "", deliveryRequest: a.deliveryRequest ?? "" });
      })
      .catch((e) => on && setError(pickupErrorText((e as ApiError).code)));
    return () => {
      on = false;
    };
  }, [orderNo, claimNo]);

  async function save() {
    if (!d || !from || saving) return;
    setTouched(true);
    if (!addressOk(d)) return;
    setSaving(true);
    onBusy(true);
    setError(null);
    try {
      await savePickupAddress(orderNo, claimNo, {
        recipientNm: d.recipientNm.trim(),
        recipientPhone: d.recipientPhone.trim(),
        postalCode: d.postalCode,
        roadAddr: d.roadAddr,
        lotNumberAddr: d.lotNumberAddr || null,
        legalDongCd: d.legalDongCd,
        detailAddress: d.detailAddress.trim(),
        deliveryPlaceCd: d.deliveryPlaceCd,
        deliveryRequest: d.deliveryRequest.trim() || null,
        rowVersion: from.rowVersion,
      });
      onBusy(false);
      onSaved();
    } catch (e) {
      const x = e as ApiError;
      if (x.status === 409) onStale();
      setError(pickupErrorText(x.code));
      setSaving(false);
      onBusy(false);
    }
  }

  return (
    <form
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      {d ? <AddressFields d={d} touched={touched} onChange={setD} single pickup /> : !error && <p role="status">Loading…</p>}
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <button type="submit" className={styles.save} disabled={!d || saving}>
        {saving ? "Saving…" : "Save address"}
      </button>
    </form>
  );
}
