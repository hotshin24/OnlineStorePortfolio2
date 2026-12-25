"use client";

import { useState } from "react";
import { putAlertSettings, type AlertError, type AlertSettings as Settings } from "@/lib/productAlerts";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import styles from "./ProductAlerts.module.css";

// 재입고와 발매 알림을 따로 켜고 끄는 자리 (IM-1578 A). 누르면 바로 저장한다.
const KINDS = [
  { key: "restock", label: "Back in stock" },
  { key: "launch", label: "Launch" },
] as const;

type Props = { settings: Settings; onChange: (s: Settings) => void; onStale: () => void };
export function AlertSettings({ settings, onChange, onStale }: Props) {
  const [busy, setBusy] = useState(false);
  const [said, setSaid] = useState("");
  const [error, setError] = useState("");

  async function set(key: "restock" | "launch", label: string, on: boolean) {
    if (busy) return;
    setBusy(true);
    setSaid("");
    setError("");
    try {
      onChange(await putAlertSettings({ ...settings, [key]: on }));
      setSaid(on ? `${label} alerts are on. We won't send the ones you missed while they were off.` : `${label} alerts are paused. Your list stays as it is.`);
    } catch (e) {
      if ((e as AlertError).status !== 409) return setError("Something went wrong. Please try again.");
      setError("This was changed on another device. Please check again.");
      onStale();
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className={styles.settings} aria-labelledby="alert-settings" aria-busy={busy}>
      <h2 id="alert-settings" className={account.sectionTitle}>
        Which alerts would you like?
      </h2>
      {KINDS.map((k) => (
        <label key={k.key} className={`${form.check} ${styles.switch}`}>
          <input type="checkbox" checked={settings[k.key]} onChange={(e) => void set(k.key, k.label, e.target.checked)} />
          <span>{k.label}</span>
        </label>
      ))}
      <p className={styles.sub}>Turning one off keeps your list, but we won&apos;t send those alerts. This is separate from marketing messages.</p>
      <p className={said ? form.notice : styles.quiet} role="status">
        {said}
      </p>
      {error && (
        <p className={form.alert} role="alert">
          {error}
        </p>
      )}
    </section>
  );
}
