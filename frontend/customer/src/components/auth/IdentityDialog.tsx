"use client";

import { useEffect, useRef, useState } from "react";
import {
  completeVerification,
  setDemoSubject,
  startVerification,
  type DemoSubject,
  type IdentityMethod,
  type IdentityPurpose,
} from "@/lib/identity";
import styles from "@/components/ui/DemoDialog.module.css";
import form from "@/components/ui/Form.module.css";

// 데모 본인인증 업체 창 (구현 IM-464 A). 실제 흐름과 같게 ① 시작 API → ② 업체 창 → ③ 완료 API 순서를 화면에 보인다.
// 지금 업체는 가짜(IM-24 A)라 창 안에서 "Complete verification"을 누르면 업체가 성공을 돌려준 것으로 본다.
// "Verify as"로 데모 회원(demo@monowave.test) 또는 새 사람을 고른다 (IM-521 A): 가입은 새 사람, 계정 찾기는 데모 회원이 처음 값.
// 본인 정보 다시 인증(UPDATE_IDENTITY_INFO)은 로그인한 회원 자신이라 고르지 않는다 (IM-513 A).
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
  const pick = purpose !== "UPDATE_IDENTITY_INFO";
  const [subject, setSubject] = useState<DemoSubject>(
    purpose === "JOIN" ? "NEW_PERSON" : "DEMO_MEMBER",
  );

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
      if (pick) await setDemoSubject(txn, subject);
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
      {pick && (
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>Verify as</legend>
          <label className={form.check}>
            <input
              type="radio"
              name="demo-subject"
              checked={subject === "DEMO_MEMBER"}
              onChange={() => setSubject("DEMO_MEMBER")}
            />
            Demo member (demo@monowave.test)
          </label>
          <label className={form.check}>
            <input
              type="radio"
              name="demo-subject"
              checked={subject === "NEW_PERSON"}
              onChange={() => setSubject("NEW_PERSON")}
            />
            New person (not a member yet)
          </label>
        </fieldset>
      )}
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
