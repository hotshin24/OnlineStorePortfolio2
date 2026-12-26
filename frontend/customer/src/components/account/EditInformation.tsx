"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { changeNickname, changePassword, confirmEmailChange, requestEmailChange, updateIdentity } from "@/lib/account";
import type { ApiError } from "@/lib/auth";
import type { IdentityMethod } from "@/lib/identity";
import { accessToken, signedIn, useSession, renewed } from "@/components/layout/session";
import { IdentityDialog } from "@/components/auth/IdentityDialog";
import { Field } from "@/components/ui/Field";
import { PASSWORD_HINT, passwordProblem } from "@/lib/password";
import form from "@/components/ui/Form.module.css";
import { useAccount } from "./AccountShell";
import styles from "./Account.module.css";
import { Loading } from "@/components/ui/Loading";
import { orLockText } from "@/lib/lockRetry";

// ② Edit Information (시안 .editInformation, 구현 IM-513 A): 폼 4개. 이름·휴대폰은 본인인증 값이라 읽기만 하고 다시 인증으로 바꾼다.
// 성별 칸은 회원 칸이 없어 두지 않음. 각 폼은 따로 저장한다.
type Msg = { kind: "ok" | "error"; text: string } | null;

function errorText(e: unknown, fallback: string): string {
  const code = (e as ApiError)?.code;
  switch (code) {
    case "NICKNAME_IN_USE":
      return "This nickname is already in use.";
    case "EMAIL_IN_USE":
      return "This email address is already in use.";
    case "VERIFICATION_TOO_SOON":
      return "Please wait a minute before requesting another code.";
    case "PASSWORD_MISMATCH":
      return "Your current password is incorrect.";
    case "PASSWORD_REUSED":
      return "Please choose a password you haven't used recently.";
    case "LOGIN_LOCKED":
      return "Your account is locked after too many attempts. Unlock it with identity verification.";
    case "IDENTITY_MISMATCH":
      return "The verified person does not match this account.";
    case "EMAIL_CHANGE_CODE_INVALID":
      return "The code is incorrect.";
    case "EMAIL_CHANGE_CODE_EXPIRED":
      return "The code has expired. Please request a new one.";
    case "VERIFICATION_DAILY_LIMIT":
      return "You've requested too many codes today. Please try again tomorrow.";
    default:
      return (e as ApiError)?.status === 400 ? ((e as ApiError).detail ?? fallback) : orLockText((e as ApiError)?.code, fallback);
  }
}

function Message({ msg }: { msg: Msg }) {
  if (!msg) return null;
  return (
    <p className={msg.kind === "ok" ? form.notice : form.alert} role={msg.kind === "ok" ? "status" : "alert"}>
      {msg.text}
    </p>
  );
}

export function EditInformation() {
  const { me, reloadMe } = useAccount();
  const session = useSession();

  // 주소 # 자리(password, identity)로 내려간다 (내 정보 쪽 Change password, 재인증 안내)
  useEffect(() => {
    if (me && location.hash) document.getElementById(location.hash.slice(1))?.scrollIntoView();
  }, [me]);

  if (!me) return <Loading />;
  const blocked = session.identityReverificationRequired === true;
  return (
    <>
      <Link href="/account" className={styles.back}>
        Back
      </Link>
      <h1 className={styles.title}>
        <strong>My Profile</strong>
        <span>Edit Information</span>
      </h1>
      {blocked && (
        <p className={form.notice} role="status">
          <strong>Please verify your identity first</strong>
          Other changes are available after you verify your identity below.
        </p>
      )}
      {!blocked && <NicknameForm current={me.nickname ?? ""} onSaved={reloadMe} />}
      {!blocked && <EmailForm current={me.maskedEmail ?? ""} onSaved={reloadMe} />}
      {!blocked && <PasswordForm onSaved={reloadMe} />}
      <IdentitySection name={me.name ?? ""} mobile={me.maskedMobilePhone ?? null} onSaved={reloadMe} />
    </>
  );
}

function NicknameForm({ current, onSaved }: { current: string; onSaved: () => Promise<void> }) {
  const [value, setValue] = useState(current);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<Msg>(null);
  const changed = value.trim() !== current;

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!changed || busy) return;
    setBusy(true);
    setMsg(null);
    try {
      await changeNickname(value.trim());
      await onSaved();
      setMsg({ kind: "ok", text: "Your nickname has been saved." });
    } catch (err) {
      setMsg({ kind: "error", text: errorText(err, "We couldn't save your nickname.") });
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className={`${styles.block} ${styles.form}`} onSubmit={submit} aria-labelledby="ed-nick">
      <h2 id="ed-nick" className={styles.sectionTitle}>
        Nickname
      </h2>
      <Message msg={msg} />
      <Field label="Nickname" value={value} maxLength={20} onChange={(e) => setValue(e.target.value)} hint="Shown with your reviews and questions." />
      <button type="submit" className={changed ? styles.btnDarkFull : styles.btnLineFull} disabled={!changed || busy}>
        {busy ? "Saving…" : "Save nickname"}
      </button>
    </form>
  );
}

function EmailForm({ current, onSaved }: { current: string; onSaved: () => Promise<void> }) {
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [sent, setSent] = useState(false);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<Msg>(null);

  async function send() {
    if (!email || busy) return;
    setBusy(true);
    setMsg(null);
    try {
      await requestEmailChange(email.trim());
      setSent(true);
      setMsg({ kind: "ok", text: `We sent a verification code to ${email.trim()}.` });
    } catch (err) {
      setMsg({ kind: "error", text: errorText(err, "We couldn't send the code.") });
    } finally {
      setBusy(false);
    }
  }

  async function confirm(e: FormEvent) {
    e.preventDefault();
    if (!sent) return send();
    if (!code || busy) return;
    setBusy(true);
    setMsg(null);
    try {
      await confirmEmailChange(code.trim());
      await onSaved();
      setSent(false);
      setEmail("");
      setCode("");
      setMsg({ kind: "ok", text: "Your email address has been changed. Use it the next time you sign in." });
    } catch (err) {
      setMsg({ kind: "error", text: errorText(err, "We couldn't change your email address.") });
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className={`${styles.block} ${styles.form}`} onSubmit={confirm} aria-labelledby="ed-email">
      <h2 id="ed-email" className={styles.sectionTitle}>
        Email Address
      </h2>
      <p className={styles.text}>Current: {current}</p>
      <Message msg={msg} />
      <div className={styles.row}>
        <Field label="New email address" type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} />
        <button type="button" className={styles.btnLineFull} onClick={send} disabled={!email || busy}>
          {sent ? "Resend code" : "Send code"}
        </button>
      </div>
      {sent && (
        <>
          <Field label="Verification code" inputMode="numeric" autoComplete="one-time-code" maxLength={10} value={code} onChange={(e) => setCode(e.target.value)} />
          <button type="submit" className={code ? styles.btnDarkFull : styles.btnLineFull} disabled={!code || busy}>
            {busy ? "Confirming…" : "Change email address"}
          </button>
        </>
      )}
    </form>
  );
}

function PasswordForm({ onSaved }: { onSaved: () => Promise<void> }) {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [again, setAgain] = useState("");
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<Msg>(null);
  const mismatch = again.length > 0 && again !== next;
  const problem = next ? passwordProblem(next) : null;
  const ready = current && next && !problem && again === next;

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready || busy) return;
    setBusy(true);
    setMsg(null);
    try {
      const r = await changePassword(current, next);
      if (r?.accessToken) renewed(r.accessToken);
      await onSaved();
      setCurrent("");
      setNext("");
      setAgain("");
      setMsg({ kind: "ok", text: "Your password has been changed. Other devices have been signed out." });
    } catch (err) {
      setMsg({ kind: "error", text: errorText(err, "We couldn't change your password.") });
    } finally {
      setBusy(false);
    }
  }

  return (
    <form id="password" className={`${styles.block} ${styles.form}`} onSubmit={submit} aria-labelledby="ed-pw">
      <h2 id="ed-pw" className={styles.sectionTitle}>
        Password
      </h2>
      <Message msg={msg} />
      <Field label="Current password" type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} />
      <Field
        label="New password"
        type="password"
        autoComplete="new-password"
        maxLength={64}
        value={next}
        onChange={(e) => setNext(e.target.value)}
        hint={PASSWORD_HINT}
        error={next.length >= 8 ? (problem ?? undefined) : undefined}
      />
      <Field
        label="Confirm new password"
        type="password"
        autoComplete="new-password"
        maxLength={64}
        value={again}
        onChange={(e) => setAgain(e.target.value)}
        error={mismatch ? "Passwords don't match." : undefined}
      />
      <button type="submit" className={ready ? styles.btnDarkFull : styles.btnLineFull} disabled={!ready || busy}>
        {busy ? "Changing…" : "Change password"}
      </button>
    </form>
  );
}

function IdentitySection({ name, mobile, onSaved }: { name: string; mobile: string | null; onSaved: () => Promise<void> }) {
  const [method, setMethod] = useState<IdentityMethod | null>(null);
  const [msg, setMsg] = useState<Msg>(null);

  async function verified() {
    setMethod(null);
    setMsg(null);
    try {
      await updateIdentity();
      // 재인증 표시를 내린다 (IM-379 B): 토큰은 그대로
      const token = accessToken();
      if (token) signedIn(token, false);
      await onSaved();
      setMsg({ kind: "ok", text: "Your identity details have been updated." });
    } catch (err) {
      setMsg({ kind: "error", text: errorText(err, "We couldn't update your identity details.") });
    }
  }

  return (
    <section id="identity" className={styles.block} aria-labelledby="ed-id">
      <h2 id="ed-id" className={styles.sectionTitle}>
        Name and Mobile
      </h2>
      <p className={styles.text}>
        Your name, mobile number and date of birth come from identity verification. If they have changed, verify your identity
        again to update them.
      </p>
      <Message msg={msg} />
      <dl className={styles.facts}>
        <div>
          <dt>Name</dt>
          <dd>{name}</dd>
        </div>
        <div>
          <dt>Mobile</dt>
          <dd>{mobile ?? "Not registered"}</dd>
        </div>
      </dl>
      <div className={styles.actions}>
        <button type="button" className={styles.btnLineFull} onClick={() => setMethod("MOBILE_PHONE")}>
          Verify with mobile phone
        </button>
        <button type="button" className={styles.btnLineFull} onClick={() => setMethod("SIMPLE_AUTHENTICATION")}>
          Verify with simple authentication
        </button>
      </div>
      <IdentityDialog method={method} purpose="UPDATE_IDENTITY_INFO" onClose={() => setMethod(null)} onVerified={verified} />
    </section>
  );
}
