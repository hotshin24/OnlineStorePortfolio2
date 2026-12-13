"use client";

import { useEffect, useRef, useState } from "react";
import {
  completeVerification,
  startVerification,
  type IdentityMethod,
  type IdentityPurpose,
} from "@/lib/identity";
import styles from "@/components/ui/DemoDialog.module.css";

// 데모 본인인증 업체 창 (구현 IM-464 A). 실제 흐름과 같게 ① 시작 API → ② 업체 창 → ③ 완료 API 순서를 화면에 보인다.
// 지금 업체는 가짜(IM-24 A)라 창 안에서 "Complete verification"을 누르면 업체가 성공을 돌려준 것으로 본다.
type Props = {
  method: IdentityMethod | null;
  purpose: IdentityPurpose;
  onClose: () => void;
  onVerified: () => void;
};

const METHOD_LABEL: Record<IdentityMethod, string> = {
  MOBILE_PHONE: "Mobile phone",
  SIMPLE_AUTHENTICATION: "Simple authentication",
};

export function IdentityDialog({
  method,
  purpose,
  onClose,
  onVerified,
}: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const [txn, setTxn] = useState<string | null>(null);
  const [state, setState] = useState<
    "starting" | "ready" | "completing" | "error"
  >("starting");

  useEffect(() => {
    const d = ref.current;
    if (!d || !method) return;
    d.showModal();
    let alive = true;
    setState("starting");
    setTxn(null);
    startVerification(method, purpose)
      .then((t) => {
        if (!alive) return;
        setTxn(t);
        setState("ready");
      })
      .catch(() => alive && setState("error"));
    return () => {
      alive = false;
      if (d.open) d.close();
    };
  }, [method, purpose]);

  async function complete() {
    if (!txn) return;
    setState("completing");
    try {
      await completeVerification(txn);
      onVerified();
    } catch {
      setState("error");
    }
  }

  if (!method) return null;
  return (
    <dialog
      ref={ref}
      className={styles.dialog}
      aria-labelledby="idv-title"
      onCancel={onClose}
      onClose={onClose}
    >
      <div className={styles.head}>
        <h2 id="idv-title">Identity verification</h2>
        <span className={styles.demo}>Demo provider</span>
      </div>
      <p className={styles.method}>{METHOD_LABEL[method]}</p>
      <p className={styles.text}>
        This window stands in for the verification provider. A real provider
        would ask for your mobile number and a one-time code, then return the
        result to us. Your name, date of birth and mobile number come from the
        provider, not from this form.
      </p>
      {txn && <p className={styles.txn}>Transaction {txn.slice(0, 18)}…</p>}
      {state === "error" && (
        <p className={styles.error} role="alert">
          Verification failed. Please close this window and try again.
        </p>
      )}
      <div className={styles.buttons}>
        <button
          type="button"
          className={styles.primary}
          onClick={complete}
          disabled={state !== "ready"}
        >
          {state === "completing"
            ? "Verifying…"
            : state === "starting"
              ? "Connecting…"
              : "Complete verification"}
        </button>
        <button type="button" className={styles.secondary} onClick={onClose}>
          Cancel
        </button>
      </div>
    </dialog>
  );
}
