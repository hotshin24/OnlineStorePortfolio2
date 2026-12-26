"use client";

import { useEffect, useState, type FormEvent } from "react";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Field } from "@/components/ui/Field";
import { Loading } from "@/components/ui/Loading";
import { getEmployee, requestEmployeeCode, verifyEmployee, type EmployeeView } from "@/lib/employee";
import type { ApiError } from "@/lib/auth";
import { ymd } from "@/lib/orderStatus";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";

function failure(error: unknown) {
  const e = error as ApiError;
  if (e.status === 403) return "You do not have permission to verify employee status. Please contact customer service.";
  if (e.status === 409) return e.detail ?? "Your employee status changed. Review the latest information and try again.";
  return e.detail ?? "We couldn't connect to the server. Please try again.";
}
const amount = (n: number) => `${n.toLocaleString("ko-KR")} KRW`;

export function EmployeePage() {
  const [view, setView] = useState<EmployeeView | null>(null);
  const [email, setEmail] = useState("");
  const [sentTo, setSentTo] = useState("");
  const [code, setCode] = useState("");
  const [agreed, setAgreed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [confirm, setConfirm] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    let active = true;
    getEmployee().then(v => { if (active) setView(v); }).catch(e => { if (active) setError(failure(e)); });
    return () => { active = false; };
  }, []);

  async function reload() {
    setBusy(true);
    setError("");
    try { setView(await getEmployee()); setAgreed(false); } catch (e) { setError(failure(e)); }
    finally { setBusy(false); }
  }

  async function send(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (busy || !view?.open || view.reviewing) return;
    setBusy(true); setError(""); setNotice("");
    try {
      await requestEmployeeCode(email.trim());
      setSentTo(email.trim()); setCode(""); setAgreed(false);
      setNotice("A verification code was sent to your company email. Use the newest code; requesting another code replaces the previous one.");
    } catch (e) { setError(failure(e)); }
    finally { setBusy(false); }
  }

  async function verify() {
    if (busy || !view?.open || !view.termsVer || !agreed || !/^\d{6}$/.test(code)) return;
    setBusy(true); setError(""); setNotice("");
    try {
      setView(await verifyEmployee(code, view.termsVer));
      setConfirm(false); setSentTo(""); setEmail(""); setCode(""); setAgreed(false);
      setNotice("Your employee status has been verified.");
    } catch (e) {
      setError(failure(e));
      const err = e as ApiError;
      if (err.status === 409 || err.code === "EMPLOYEE_TERMS_REQUIRED" || err.code === "EMPLOYEE_NOT_OPEN") {
        setConfirm(false); setAgreed(false);
        try { setView(await getEmployee()); } catch { /* 원래 처리 오류를 유지한다. */ }
      }
    } finally { setBusy(false); }
  }

  return <>
    <h1 className={styles.title}><strong>Employee Verification</strong><span>Company email and eligibility</span></h1>
    {!view && !error && <Loading />}
    {!confirm && error && <p className={form.alert} role="alert">{error}</p>}
    {notice && <p className={form.notice} role="status">{notice}</p>}
    {view && <>
      <dl className={styles.facts}>
        <div><dt>Employee status</dt><dd data-testid="employee-status">{view.reviewing ? "Under review — new employee discounts are paused" : view.employee ? "Verified" : "Not verified"}</dd></div>
        <div><dt>Last verified</dt><dd>{view.verifiedAt ? ymd(view.verifiedAt) : "Not verified yet"}</dd></div>
        <div><dt>Reverification due</dt><dd>{view.reverificationDueDt ? ymd(view.reverificationDueDt) : "Not scheduled"}</dd></div>
        {view.limit ? <>
          <div><dt>Discount year</dt><dd>{view.limit.year}</dd></div>
          <div><dt>Annual discount limit</dt><dd>{amount(view.limit.limitAmt)}</dd></div>
          <div><dt>Discount used</dt><dd>{amount(view.limit.usedAmt)}</dd></div>
          <div><dt>Discount remaining</dt><dd>{amount(view.limit.remainingAmt)}</dd></div>
        </> : <div><dt>Annual discount limit</dt><dd>No active limit information</dd></div>}
      </dl>
      {!view.open || !view.termsVer ? <p className={form.notice} role="status">Employee verification is not available yet.</p> : view.reviewing ? <p className={form.notice} role="status">Customer service is reviewing your status. Verification is paused until the review is complete.</p> : <section className={styles.prefs} aria-labelledby="employee-verify-title">
        <h2 id="employee-verify-title" className={styles.sectionTitle}>{view.employee ? "Verify again" : "Verify your company email"}</h2>
        <form onSubmit={send}>
          <Field label="Company email" type="email" autoComplete="email" required maxLength={254} value={email} onChange={e => setEmail(e.target.value)} disabled={busy} />
          <button className={styles.btnLine} type="submit" disabled={busy || !email.trim()}>{busy ? "Please wait…" : sentTo ? "Send a new code" : "Send verification code"}</button>
        </form>
        {sentTo && <form onSubmit={e => { e.preventDefault(); if (agreed && /^\d{6}$/.test(code)) { setError(""); setConfirm(true); } }}>
          <p className={styles.text}>Enter the latest code sent to {sentTo}. If it has expired, request a new one.</p>
          <Field label="6-digit code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required value={code} onChange={e => setCode(e.target.value.replace(/\D/g, ""))} disabled={busy} />
          <h3 className={styles.sectionTitle}>Employee purchase terms</h3>
          <p className={styles.text}>Employee purchases are for your own use. You must not resell items purchased with employee benefits.</p>
          <p className={styles.small}>Terms version: {view.termsVer}</p>
          <label className={form.check}><input type="checkbox" checked={agreed} onChange={e => setAgreed(e.target.checked)} disabled={busy} /><span>I agree to purchase for my own use and not to resell.</span></label>
          <button type="submit" className={styles.btnDark} disabled={busy || !agreed || !/^\d{6}$/.test(code)}>Review verification</button>
        </form>}
      </section>}
    </>}
    <button type="button" className={styles.textLink} onClick={reload} disabled={busy}>Refresh status</button>
    <ConfirmDialog open={confirm} title="Confirm employee verification" confirmLabel="Verify employee status" busy={busy} error={error || null} confirmDisabled={!agreed || !view?.termsVer || !view.open} onConfirm={verify} onClose={() => { if (!busy) { setConfirm(false); setError(""); } }}>
      <p>Verify access to {sentTo} and confirm your agreement to the employee purchase terms, version {view?.termsVer}.</p>
    </ConfirmDialog>
  </>;
}
