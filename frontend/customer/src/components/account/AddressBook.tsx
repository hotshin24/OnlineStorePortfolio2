"use client";

import { useCallback, useEffect, useState } from "react";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Loading } from "@/components/ui/Loading";
import { DELIVERY_PLACES } from "@/lib/orderStatus";
import { addressErrorText, deleteAddress, listAddresses, makeDefaultAddress, type AddressBook as Book, type AddressItem } from "@/lib/addresses";
import { useAccount } from "./AccountShell";
import { AddressDialog } from "./AddressDialog";
import styles from "./AddressBook.module.css";

// 고객 17 Address Book (시안 accountAddressBook.html, 회원 배송지 1차 C-311 A, 구현 IM-955 A).
// 카드마다 라디오가 기본 배송지(누르면 바로 저장), Edit·Delete. 기본 먼저, 그다음 최근 사용 순(C-57 A). 20개까지(C-64).
export function AddressBook() {
  const { me } = useAccount();
  const [book, setBook] = useState<Book | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [status, setStatus] = useState<{ text: string; error?: boolean } | null>(null);
  const [dialog, setDialog] = useState<{ editId: number | null } | null>(null);
  const [toDelete, setToDelete] = useState<AddressItem | null>(null);
  const [busy, setBusy] = useState(false);

  // 처음과 저장·삭제 뒤에 다시 읽는다 (version을 올리면 다시 읽음)
  const [version, setVersion] = useState(0);
  const load = useCallback(() => setVersion((v) => v + 1), []);
  useEffect(() => {
    let alive = true;
    listAddresses()
      .then((b) => {
        if (!alive) return;
        setBook(b);
        setLoadError(null);
      })
      .catch((e) => alive && setLoadError(addressErrorText(e)));
    return () => {
      alive = false;
    };
  }, [version]);

  const name = (a: AddressItem, i: number) => a.aliasNm ?? `Address ${i + 1}`;

  async function choose(a: AddressItem, i: number) {
    if (a.defaultYn || busy) return;
    setBusy(true);
    try {
      await makeDefaultAddress(a.deliveryAddressId);
      setStatus({ text: `${name(a, i)} is now your default address.` });
      load();
    } catch (e) {
      setStatus({ text: addressErrorText(e), error: true });
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!toDelete) return;
    setBusy(true);
    try {
      await deleteAddress(toDelete.deliveryAddressId);
      setStatus({ text: "Address deleted." });
      setToDelete(null);
      load();
    } catch (e) {
      setStatus({ text: addressErrorText(e), error: true });
      setToDelete(null);
    } finally {
      setBusy(false);
    }
  }

  if (loadError)
    return (
      <p className={styles.alert} role="alert">
        {loadError}
      </p>
    );
  if (!book) return <Loading />;

  const full = book.items.length >= book.maxCount;
  return (
    <section aria-labelledby="ab-title">
      <h1 id="ab-title" className={styles.title}>
        Address Book
      </h1>
      <p className={styles.count}>
        {book.items.length} of {book.maxCount} addresses
      </p>
      {book.items.length === 0 ? (
        <p className={styles.empty}>You haven&apos;t saved any addresses yet.</p>
      ) : (
        <ul className={styles.list} role="radiogroup" aria-label="Default address">
          {book.items.map((a, i) => (
            <li key={a.deliveryAddressId} className={styles.card}>
              <div>
                <div className={styles.head}>
                  <input
                    type="radio"
                    name="defaultAddress"
                    id={`addr-${a.deliveryAddressId}`}
                    checked={a.defaultYn}
                    disabled={busy}
                    onChange={() => void choose(a, i)}
                  />
                  <label htmlFor={`addr-${a.deliveryAddressId}`}>{name(a, i)}</label>
                  {a.defaultYn && <span className={styles.badge}>Default</span>}
                </div>
                <dl className={styles.info}>
                  <dt>Name</dt>
                  <dd>{a.recipientNm}</dd>
                  <dt>Address</dt>
                  <dd>
                    {a.roadAddr}
                    {a.detailAddress ? `, ${a.detailAddress}` : ""}
                  </dd>
                  <dt>Zip code</dt>
                  <dd>{a.postalCode}</dd>
                  <dt>Phone number</dt>
                  <dd>{a.maskedPhone}</dd>
                  <dt>Delivery place</dt>
                  <dd>{DELIVERY_PLACES.find((p) => p.value === a.deliveryPlaceCd)?.label ?? a.deliveryPlaceCd}</dd>
                </dl>
              </div>
              <div className={styles.actions}>
                <button type="button" className={styles.btnLine} aria-label={`Edit ${name(a, i)}`} onClick={() => (setStatus(null), setDialog({ editId: a.deliveryAddressId }))}>
                  Edit
                </button>
                <button type="button" className={styles.btnLine} aria-label={`Delete ${name(a, i)}`} onClick={() => (setStatus(null), setToDelete(a))}>
                  Delete
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
      {status && (
        <p className={status.error ? styles.alert : styles.notice} role={status.error ? "alert" : "status"}>
          {status.text}
        </p>
      )}
      <button type="button" className={styles.btnAdd} disabled={full} onClick={() => (setStatus(null), setDialog({ editId: null }))}>
        Add new address
      </button>
      {full && <p className={styles.count}>Your address book is full. Delete an address to add another.</p>}

      <AddressDialog
        open={!!dialog}
        editId={dialog?.editId ?? null}
        first={book.items.length === 0}
        defaultName={me?.name ?? ""}
        onClose={() => setDialog(null)}
        onSaved={async (msg) => {
          setDialog(null);
          setStatus({ text: msg });
          load();
        }}
      />
      <ConfirmDialog
        open={!!toDelete}
        title="Delete address"
        confirmLabel="Delete"
        busy={busy}
        onConfirm={() => void remove()}
        onClose={() => setToDelete(null)}
      >
        {toDelete && (
          <p>
            Delete {toDelete.aliasNm ?? "this address"} ({toDelete.roadAddr})?
            {toDelete.defaultYn && book.items.length > 1 ? " Your most recently used address will become the default." : ""}
          </p>
        )}
      </ConfirmDialog>
    </section>
  );
}
