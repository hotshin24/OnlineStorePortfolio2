"use client";

import { useEffect, useRef, useState } from "react";
import { AddressFields, EMPTY_ADDRESS, addressOk, draftFrom, needsCode, type AddressDraft } from "@/components/address/AddressFields";
import { Field } from "@/components/ui/Field";
import form from "@/components/ui/Form.module.css";
import { addressErrorText, createAddress, getAddress, updateAddress, type AddressInput } from "@/lib/addresses";
import styles from "./AddressBook.module.css";

// 주소록 추가·수정 창 (시안 #popupAddNewAddress·#popupEditAddressHome, 구현 IM-955 A). 칸은 체크아웃과 같은 공용 AddressFields.
// 첫 배송지는 기본으로 저장되므로(C-47) 체크를 켠 채 막는다. 저장하면 onSaved로 목록을 다시 읽는다.
type Props = {
  open: boolean;
  /** 수정할 배송지 ID, 새로 추가면 null */
  editId: number | null;
  first: boolean;
  defaultName: string;
  onClose: () => void;
  onSaved: (message: string) => void;
};

export function AddressDialog({ open, editId, first, defaultName, onClose, onSaved }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const dlg = ref.current;
    if (!dlg) return;
    if (open && !dlg.open) dlg.showModal();
    if (!open && dlg.open) dlg.close();
  }, [open]);

  const title = editId == null ? "Add new address" : "Edit address";
  return (
    <dialog
      ref={ref}
      className={styles.popup}
      aria-labelledby="address-dialog-title"
      onClose={onClose}
      onCancel={(e) => (e.preventDefault(), busy || onClose())}
    >
      {open && (
        <div className={styles.inner}>
          <button type="button" className={styles.close} aria-label="Close" onClick={() => busy || onClose()} />
          <h2 id="address-dialog-title" className={styles.popupTitle}>
            {title}
          </h2>
          <p className={styles.lead}>Required fields are marked with an (*).</p>
          <AddressForm key={editId ?? "new"} editId={editId} first={first} defaultName={defaultName} onBusy={setBusy} onSaved={onSaved} />
        </div>
      )}
    </dialog>
  );
}

/** 창을 열 때마다 새로 그려 처음 값을 정한다(수정이면 원문을 읽어 채움) */
function AddressForm({ editId, first, defaultName, onBusy, onSaved }: { editId: number | null; first: boolean; defaultName: string; onBusy: (b: boolean) => void; onSaved: (m: string) => void }) {
  const [d, setD] = useState<AddressDraft>({ ...EMPTY_ADDRESS, recipientNm: defaultName });
  const [alias, setAlias] = useState("");
  const [makeDefault, setMakeDefault] = useState(first);
  const [wasDefault, setWasDefault] = useState(false);
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(editId != null);

  useEffect(() => {
    if (editId == null) return;
    let alive = true;
    getAddress(editId)
      .then((a) => {
        if (!alive) return;
        setD(draftFrom(a));
        setAlias(a.aliasNm ?? "");
        setMakeDefault(a.defaultYn);
        setWasDefault(a.defaultYn);
      })
      .catch((e) => alive && setError(addressErrorText(e)))
      .finally(() => alive && setLoading(false));
    return () => {
      alive = false;
    };
  }, [editId]);

  async function save() {
    setTouched(true);
    if (!addressOk(d) || busy) return;
    setBusy(true);
    onBusy(true);
    setError(null);
    const body: AddressInput = {
      aliasNm: alias.trim() || undefined,
      recipientNm: d.recipientNm.trim(),
      recipientPhone: d.recipientPhone.trim(),
      postalCode: d.postalCode,
      roadAddr: d.roadAddr,
      lotNumberAddr: d.lotNumberAddr || undefined,
      detailAddress: d.detailAddress.trim(),
      legalDongCd: d.legalDongCd,
      deliveryPlaceCd: d.deliveryPlaceCd,
      entranceAccessMethodCd: d.entranceAccessMethodCd,
      entranceAccess: needsCode(d) ? d.entranceAccess.trim() : undefined,
      deliveryRequest: d.deliveryRequest.trim() || undefined,
      makeDefault,
    };
    try {
      if (editId == null) await createAddress(body);
      else await updateAddress(editId, body);
      onSaved(editId == null ? "Address saved." : "Address updated.");
    } catch (e) {
      setError(addressErrorText(e));
    } finally {
      setBusy(false);
      onBusy(false);
    }
  }

  if (loading) return <p role="status">Loading…</p>;
  return (
    <form
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <AddressFields d={d} touched={touched} onChange={setD} single />
      <Field label="Address nickname (optional)" maxLength={20} value={alias} onChange={(e) => setAlias(e.target.value)} hint="For example, Home or Office." />
      <label className={form.check}>
        <input type="checkbox" checked={makeDefault} disabled={first || wasDefault} onChange={(e) => setMakeDefault(e.target.checked)} />
        <span>{first ? "This will be your default address" : "Make this my default address"}</span>
      </label>
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <button type="submit" className={styles.save} disabled={busy}>
        {busy ? "Saving…" : "Save address"}
      </button>
    </form>
  );
}
