"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { getConsents, saveConsents, type ConsentView } from "@/lib/account";
import type { ApiError } from "@/lib/auth";
import { ymd } from "@/lib/orderStatus";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";
import { orLockText } from "@/lib/lockRetry";

// My Profile Communication Preferences (시안 .myProfile 마지막 div, 구현 IM-534 A~IM-537 A).
// 가입 때 받은 선택 동의 8개 + 이용·제공 내역 통지 (IM-535 C), Save 버튼으로 바뀐 것만 한 번에 (IM-536 A),
// 야간 광고는 문자·앱 푸시가 하나라도 켜져 있을 때만 (IM-537 A, 서버도 같은 규칙). 광고 항목을 바꾸면 서버가 처리 결과 통지를 보낸다 (C-301 A).

const ADS: { item: string; label: string; text: string }[] = [
  { item: "ADVERTISING_EMAIL", label: "Email", text: "News, offers and new arrivals by email." },
  { item: "ADVERTISING_SMS", label: "SMS", text: "Offers and reminders by text message." },
  { item: "ADVERTISING_PUSH", label: "App push", text: "Offers by app notification (when the app is available)." },
  { item: "NIGHT_ADVERTISING", label: "At night (9 pm – 8 am)", text: "Also send SMS and app offers at night. Emails are not limited by time." },
];

// 해외 분석: 쓰지 않아 새로 받지 않는다. 예전에 동의한 회원에게만 보여 거둘 수 있게 한다 (대기-48 B)
const ANALYTICS = { item: "ANALYTICS_OVERSEAS_TRANSFER", label: "Transfer abroad for analytics", text: "We do not send this data now. Clear this box to withdraw the consent you gave earlier." };

const DATA: { item: string; label: string; text: string }[] = [
  { item: "MARKETING_PRIVACY_COLLECTION", label: "Marketing use of my information", text: "Use my purchase and browsing history to tailor offers." },
  { item: "BODY_INFORMATION", label: "Body measurements", text: "Keep my height and weight for size advice (coming soon)." },
  { item: "ADVERTISING_PLATFORM_SHARE", label: "Sharing with ad platforms", text: "Share data with advertising platforms for tailored ads (coming soon)." },
  { item: "PRIVACY_USAGE_NOTICE", label: "Yearly notice of how my data is used", text: "Receive a yearly summary of how your personal information is used and shared." },
];

type State = Record<string, ConsentView>;

function toState(items: ConsentView[]): State {
  return Object.fromEntries(items.map((c) => [c.item, c]));
}

export function CommunicationPreferences() {
  const [saved, setSaved] = useState<State | null>(null);
  const [draft, setDraft] = useState<Record<string, boolean>>({});
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: "ok" | "error"; text: string } | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    getConsents()
      .then((r) => {
        const s = toState(r.items);
        setSaved(s);
        setDraft(Object.fromEntries(r.items.map((c) => [c.item, c.agreed])));
      })
      .catch(() => setFailed(true));
  }, []);

  if (failed) return null;   // 탈퇴 유예 중 등 조회가 막히면 구역을 그리지 않음
  if (!saved) return <Loading />;

  const nightAllowed = !!draft.ADVERTISING_SMS || !!draft.ADVERTISING_PUSH;
  const value = (item: string) => (item === "NIGHT_ADVERTISING" ? !!draft[item] && nightAllowed : !!draft[item]);
  const changed = Object.keys(saved).filter((k) => saved[k].agreed !== value(k));
  const set = (item: string, on: boolean) => {
    setMessage(null);
    setDraft((d) => ({ ...d, [item]: on }));
  };

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    if (!saved || changed.length === 0 || busy) return;
    setBusy(true);
    setMessage(null);
    try {
      const r = await saveConsents(changed.map((k) => ({ item: k, agreed: value(k), seenChangedAt: saved[k].changedAt })));
      const s = toState(r.items);
      setSaved(s);
      setDraft(Object.fromEntries(r.items.map((c) => [c.item, c.agreed])));
      const ads = changed.some((k) => ADS.some((a) => a.item === k));
      setMessage({ kind: "ok", text: ads ? "Saved. We'll send you a confirmation of the change." : "Saved." });
    } catch (err) {
      const code = (err as ApiError).code;
      setMessage({
        kind: "error",
        text: code === "CONSENT_CHANGED" ? "Your preferences were changed elsewhere. Please reload the page and try again." : orLockText(code, "We couldn't save your preferences. Please try again."),
      });
    } finally {
      setBusy(false);
    }
  }

  const row = (c: { item: string; label: string; text: string }) => {
    const v = saved[c.item];
    const disabled = c.item === "NIGHT_ADVERTISING" && !nightAllowed;
    return (
      <label key={c.item} className={`${form.check} ${styles.prefRow}`}>
        <input type="checkbox" checked={value(c.item)} disabled={disabled || busy} onChange={(e) => set(c.item, e.target.checked)} />
        <span>
          <b className={styles.prefLabel}>{c.label}</b>
          {c.text}
          <span className={styles.prefDate}>{v?.changedAt ? `${v.agreed ? "Agreed" : "Not agreed"} · updated ${ymd(v.changedAt)}` : "Not agreed"}</span>
        </span>
      </label>
    );
  };

  return (
    <section id="preferences" className={styles.prefs} aria-labelledby="prefs-title">
      <h2 id="prefs-title" className={styles.sectionTitle}>
        Communication Preferences
      </h2>
      <p className={styles.text}>
        Choose what we may send you and how we may use your information. You can change these at any time. See our{" "}
        <Link href="/privacy" className={styles.textLink}>
          Privacy &amp; Cookies Policy
        </Link>{" "}
        and{" "}
        <Link href="/terms" className={styles.textLink}>
          Terms &amp; Conditions
        </Link>
        . Order and delivery notices are always sent.
      </p>
      <form onSubmit={onSubmit}>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>Promotional messages</legend>
          {ADS.map(row)}
        </fieldset>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>Use of personal information</legend>
          {DATA.map(row)}
          {saved[ANALYTICS.item]?.agreed && row(ANALYTICS)}
        </fieldset>
        {message && (
          <p className={message.kind === "ok" ? form.notice : form.alert} role={message.kind === "ok" ? "status" : "alert"}>
            {message.text}
          </p>
        )}
        <button type="submit" className={styles.btnDark} disabled={changed.length === 0 || busy}>
          {busy ? "Saving…" : "Save preferences"}
        </button>
      </form>
    </section>
  );
}
