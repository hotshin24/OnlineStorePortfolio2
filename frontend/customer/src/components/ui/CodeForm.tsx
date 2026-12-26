"use client";

import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { Field } from "./Field";
import styles from "./Form.module.css";
import button from "./Button.module.css";

// 문자로 받은 6자리 번호 넣기 (비회원 문의, 문의 다시 보기, 권리 요청이 함께 쓴다). 남은 시간은 30초 전에 한 번만 소리로 알린다.
type Props = { intro: ReactNode; expiresInSec: number; resendInSec: number; label: string; busy: boolean; error?: ReactNode; onSubmit: (code: string) => void; onResend: () => void };
const clock = (s: number) => `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;

/** 새 번호를 보내면 key를 바꿔 처음부터 센다 */
export function CodeForm({ intro, expiresInSec, resendInSec, label, busy, error, onSubmit, onResend }: Props) {
  const [code, setCode] = useState("");
  const [empty, setEmpty] = useState(false);
  const [passed, setPassed] = useState(0);
  useEffect(() => {
    const from = Date.now();
    const t = setInterval(() => setPassed(Math.floor((Date.now() - from) / 1000)), 1000);
    return () => clearInterval(t);
  }, []);
  const left = Math.max(0, expiresInSec - passed), wait = Math.max(0, resendInSec - passed);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (busy) return;
    const ok = /^\d{6}$/.test(code);
    setEmpty(!ok);
    if (ok) onSubmit(code);
    else (e.currentTarget as HTMLFormElement).querySelector("input")?.focus();
  }

  return (
    <form noValidate onSubmit={submit} className={styles.stack}>
      <div>{intro}</div>
      <Field label="6-digit code" inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))} error={empty ? "Enter the 6-digit code." : undefined} />
      <p className={styles.hint} role="timer" aria-live="off">
        {left > 0 ? `Expires in ${clock(left)}` : "This code has expired. Send a new one."}
      </p>
      <p className={styles.srOnly} role="status">
        {left > 0 && left <= 30 ? "This code expires in less than 30 seconds." : ""}
      </p>
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <button type="submit" className={`${button.btn} ${button.dark} ${button.full}`} disabled={busy || left === 0} aria-busy={busy}>
        {busy ? "Checking…" : label}
      </button>
      <button type="button" className={styles.textLink} disabled={busy || wait > 0} onClick={onResend}>
        Send a new code{wait > 0 && ` (${wait}s)`}
      </button>
    </form>
  );
}
