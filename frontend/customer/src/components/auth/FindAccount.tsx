"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import type { ApiError } from "@/lib/auth";
import type { IdentityMethod, IdentityPurpose } from "@/lib/identity";
import { ymd } from "@/lib/orderStatus";
import {
  findEmail,
  recoveryErrorText,
  requestResetLink,
  resetByIdentity,
  unlockAccount,
  type FoundEmail,
} from "@/lib/recovery";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { Field } from "@/components/ui/Field";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import { IdentityDialog } from "./IdentityDialog";
import { NewPasswordFields, newPasswordReady } from "./NewPasswordFields";
import styles from "./Auth.module.css";

// 고객 09 계정 찾기 (설계 로그인·가입 화면 ③ ①~⑤, 시안 #popupForgottenPassword 문구, 구현 IM-517 A·IM-519 A·IM-520 B).
// 한 쪽에 탭 3개(아이디 찾기 · 비밀번호 재설정 · 잠금 풀기)를 두고 주소 해시(#email · #reset · #unlock)와 잇는다.
// 끝나면 같은 자리에 결과와 [Sign in](로그인 팝업)을 보인다. 로그인한 회원에게는 폼 대신 내 계정 안내를 보인다.
const TABS = [
  { id: "email", label: "Find email" },
  { id: "reset", label: "Reset password" },
  { id: "unlock", label: "Unlock account" },
];
const P = "fa";

function hashTab(): string {
  const h = window.location.hash.replace("#", "");
  return TABS.some((t) => t.id === h) ? h : "email";
}

export function FindAccount() {
  const session = useSession();
  const [tab, setTab] = useState("email");

  useEffect(() => {
    const sync = () => setTab(hashTab());
    sync();
    window.addEventListener("hashchange", sync);
    return () => window.removeEventListener("hashchange", sync);
  }, []);

  function choose(id: string) {
    setTab(id);
    history.replaceState(null, "", `#${id}`);
  }

  if (session.status === "unknown") return null;
  if (session.status === "signedIn")
    return (
      <div className={styles.notice} role="status">
        <strong>You&apos;re signed in.</strong>
        You can change your password in My Account → Edit information.
        <div className={styles.actionsOne}>
          <Link href="/account/edit#password" className={`${styles.btnForm} ${styles.ready}`}>
            Go to My Account
          </Link>
        </div>
      </div>
    );

  return (
    <>
      <Tabs label="Account recovery" tabs={TABS} value={tab} onChange={choose} idPrefix={P} />
      <TabPanel id="email" idPrefix={P} active={tab === "email"}>
        <FindEmailPanel onReset={() => choose("reset")} />
      </TabPanel>
      <TabPanel id="reset" idPrefix={P} active={tab === "reset"}>
        <ResetPanel />
      </TabPanel>
      <TabPanel id="unlock" idPrefix={P} active={tab === "unlock"}>
        <UnlockPanel />
      </TabPanel>
    </>
  );
}

/** 본인인증 수단 두 버튼 + 데모 업체 창 */
function VerifyButtons({ purpose, onVerified }: { purpose: IdentityPurpose; onVerified: () => void }) {
  const [method, setMethod] = useState<IdentityMethod | null>(null);
  return (
    <>
      <div className={styles.methods}>
        <button type="button" className={styles.btnForm} onClick={() => setMethod("MOBILE_PHONE")}>
          Mobile phone
        </button>
        <button type="button" className={styles.btnForm} onClick={() => setMethod("SIMPLE_AUTHENTICATION")}>
          Simple authentication
        </button>
      </div>
      <IdentityDialog
        method={method}
        purpose={purpose}
        onClose={() => setMethod(null)}
        onVerified={() => {
          setMethod(null);
          onVerified();
        }}
      />
    </>
  );
}

function SignInButton() {
  const { openAuth } = useShell();
  return (
    <button type="button" className={`${styles.btnForm} ${styles.ready}`} onClick={() => openAuth("login")}>
      Sign in
    </button>
  );
}

function errorOf(err: unknown): string {
  return recoveryErrorText((err as ApiError)?.code);
}

/** ① 아이디 찾기 (목적 FIND_EMAIL) */
function FindEmailPanel({ onReset }: { onReset: () => void }) {
  const [result, setResult] = useState<FoundEmail | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function verified() {
    setError(null);
    try {
      setResult(await findEmail());
    } catch (err) {
      setError(errorOf(err));
    }
  }

  if (result?.found)
    return (
      <div className={styles.notice} role="status">
        <strong>Your sign-in email</strong>
        {result.maskedEmail}
        {result.joinedAt ? ` · Joined ${ymd(result.joinedAt)}` : ""}
        <div className={styles.actions}>
          <SignInButton />
          <button type="button" className={styles.btnForm} onClick={onReset}>
            Reset password
          </button>
        </div>
      </div>
    );

  return (
    <>
      <p className={styles.lead}>Verify your identity to see the email address you signed up with.</p>
      {result && !result.found && (
        <p className={styles.alert} role="alert">
          We couldn&apos;t find an account for this verification. <Link href="/join">Create an account</Link>
        </p>
      )}
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <VerifyButtons purpose="FIND_EMAIL" onVerified={verified} />
    </>
  );
}

/** ② 이메일 링크 + ③④⑤ 본인인증 재설정 */
function ResetPanel() {
  return (
    <>
      <EmailLinkForm />
      <p className={styles.divider}>or</p>
      <IdentityResetForm />
    </>
  );
}

/** 재설정 링크 메일 (시안 #popupForgottenPassword). 가입 여부를 알리지 않으려고 언제나 같은 문구 (IM-372 A). 링크 쪽 만료 때도 쓴다 */
export function EmailLinkForm({ headingLevel = 2 }: { headingLevel?: 2 | 3 }) {
  const [email, setEmail] = useState("");
  const [sent, setSent] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const ok = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());
  const H = headingLevel === 2 ? "h2" : "h3";

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ok || busy) return;
    setBusy(true);
    setError(null);
    try {
      await requestResetLink(email.trim());
      setSent(email.trim());
    } catch (err) {
      setError(errorOf(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className={styles.form} onSubmit={submit} noValidate aria-labelledby="fa-link-title">
      <H id="fa-link-title" className={styles.sectionTitle}>
        Reset by email
      </H>
      <p className={styles.lead}>
        To have your password reset, enter your email address below. We will then send an email containing a link to reset
        your password.
      </p>
      {sent && (
        <p className={styles.notice} role="status">
          If an account exists for {sent}, we&apos;ve sent a link. It&apos;s valid for 30 minutes.
        </p>
      )}
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <Field
        label="Email address*"
        type="email"
        name="email"
        autoComplete="email"
        required
        value={email}
        onChange={(e) => setEmail(e.target.value)}
      />
      <p className={styles.small}>
        The link is valid for 30 minutes and a new request replaces the old link. Resetting by email doesn&apos;t unlock a
        locked account. Use identity verification instead.
      </p>
      <button type="submit" className={`${styles.btnForm} ${styles.spaced} ${ok ? styles.ready : ""}`} disabled={busy}>
        {busy ? "Sending…" : sent ? "Send again" : "Send email"}
      </button>
    </form>
  );
}

/** ③ 본인인증 → ④ 새 비밀번호 → ⑤ 변경 (목적 RESET_PASSWORD, 잠금도 풀림, C-296 B) */
function IdentityResetForm() {
  const [verified, setVerified] = useState(false);
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const ready = newPasswordReady(password, confirm);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready || busy) return;
    setBusy(true);
    setError(null);
    try {
      await resetByIdentity(password);
      setDone(true);
    } catch (err) {
      const code = (err as ApiError)?.code;
      // 인증 결과가 만료·사용됐거나 회원이 없으면 처음부터 (같은 결과로 다시 쓸 수 없음)
      if (code === "IDENTITY_VERIFICATION_INVALID" || code === "MEMBER_NOT_FOUND") setVerified(false);
      setError(errorOf(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-labelledby="fa-idv-title">
      <h2 id="fa-idv-title" className={styles.sectionTitle}>
        Reset with identity verification
      </h2>
      {done ? (
        <div className={styles.notice} role="status">
          <strong>Your password has been changed.</strong>
          Your account is unlocked and you&apos;ve been signed out on all devices.
          <div className={styles.actionsOne}>
            <SignInButton />
          </div>
        </div>
      ) : (
        <>
          {error && (
            <p className={styles.alert} role="alert">
              {error}
            </p>
          )}
          {!verified ? (
            <>
              <p className={styles.lead}>
                If your account is locked, it will be unlocked too. Signed up with Kakao, Naver, Google or Apple and lost
                access? Verify here to set a password and sign in with your email.
              </p>
              <VerifyButtons
                purpose="RESET_PASSWORD"
                onVerified={() => {
                  setError(null);
                  setVerified(true);
                }}
              />
            </>
          ) : (
            <form className={styles.form} onSubmit={submit} noValidate>
              <p className={styles.verified} role="status">
                <strong>Verified.</strong> Create a new password.
              </p>
              <NewPasswordFields password={password} confirm={confirm} onPassword={setPassword} onConfirm={setConfirm} />
              <p className={styles.small}>You&apos;ll be signed out on all devices.</p>
              <button type="submit" className={`${styles.btnForm} ${styles.spaced} ${ready ? styles.ready : ""}`} disabled={busy}>
                {busy ? "Changing…" : "Confirm new password"}
              </button>
            </form>
          )}
        </>
      )}
    </section>
  );
}

/** ③ 잠금만 풀기 (목적 UNLOCK_LOGIN, 비밀번호는 그대로, IM-370 A) */
function UnlockPanel() {
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function verified() {
    setError(null);
    try {
      await unlockAccount();
      setDone(true);
    } catch (err) {
      setError(errorOf(err));
    }
  }

  if (done)
    return (
      <div className={styles.notice} role="status">
        <strong>Your account is unlocked.</strong>
        Sign in with your current password.
        <div className={styles.actionsOne}>
          <SignInButton />
        </div>
      </div>
    );

  return (
    <>
      <p className={styles.lead}>
        After 5 failed sign-in attempts your account is locked. Verify your identity to unlock it without changing your
        password.
      </p>
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <VerifyButtons purpose="UNLOCK_LOGIN" onVerified={verified} />
    </>
  );
}
