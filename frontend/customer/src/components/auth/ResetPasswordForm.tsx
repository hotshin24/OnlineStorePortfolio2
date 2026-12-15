"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import type { ApiError } from "@/lib/auth";
import { confirmResetLink, recoveryErrorText } from "@/lib/recovery";
import { useShell } from "@/components/layout/ShellProvider";
import { EmailLinkForm } from "./FindAccount";
import { NewPasswordFields, newPasswordReady } from "./NewPasswordFields";
import styles from "./Auth.module.css";

// 고객 09 재설정 링크 도착 쪽 (시안 #popupNewPassword, 설계 로그인·가입 화면 ③ ②④⑤, 구현 IM-518 A·IM-519 A).
// 메일 링크 /reset-password#token=… 의 토큰을 메모리로 읽고 바로 주소에서 지운다(주소창·방문 기록에 남기지 않음, 저장소에도 두지 않음).
// 링크가 없거나 만료·이미 씀(PASSWORD_RESET_TOKEN_INVALID)이면 같은 쪽에서 메일을 다시 요청한다. 링크 재설정은 잠금을 풀지 않는다(C-296 B).
export function ResetPasswordForm() {
  const { openAuth } = useShell();
  const [token, setToken] = useState<string | null | undefined>(undefined);
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [busy, setBusy] = useState(false);
  const [state, setState] = useState<"form" | "done" | "invalid">("form");
  const [error, setError] = useState<string | null>(null);
  const ready = newPasswordReady(password, confirm);

  // 주소(브라우저 밖 상태)에서 한 번만 읽어 옮긴다. 개발 모드는 효과를 두 번 부르는데, 두 번째는 이미 지운 주소를 읽으므로 건너뛴다
  const taken = useRef(false);
  useEffect(() => {
    if (taken.current) return;
    taken.current = true;
    const take = () => {
      const m = /(?:^|[#&])token=([^&]+)/.exec(window.location.hash);
      const t = m ? decodeURIComponent(m[1]) : null;
      if (window.location.hash) history.replaceState(null, "", window.location.pathname);
      setToken(t);
      if (!t) setState("invalid");
    };
    take();
  }, []);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready || busy || !token) return;
    setBusy(true);
    setError(null);
    try {
      await confirmResetLink(token, password);
      setToken(null);
      setState("done");
    } catch (err) {
      const code = (err as ApiError)?.code;
      if (code === "PASSWORD_RESET_TOKEN_INVALID") {
        setToken(null);
        setState("invalid");
      } else setError(recoveryErrorText(code));
    } finally {
      setBusy(false);
    }
  }

  if (token === undefined) return null;

  if (state === "done")
    return (
      <div className={styles.notice} role="status">
        <strong>Your password has been changed.</strong>
        You&apos;ve been signed out on all devices. If your account is locked, it stays locked until you{" "}
        <Link href="/find-account#unlock">unlock it with identity verification</Link>.
        <div className={styles.actionsOne}>
          <button type="button" className={`${styles.btnForm} ${styles.ready}`} onClick={() => openAuth("login")}>
            Sign in
          </button>
        </div>
      </div>
    );

  if (state === "invalid")
    return (
      <>
        <p className={styles.alert} role="alert">
          This link has expired or has already been used. Request a new link below.
        </p>
        <EmailLinkForm />
      </>
    );

  return (
    <form className={styles.form} onSubmit={submit} noValidate>
      <p className={styles.lead}>
        Create a new password to keep your account secure. Make sure your password is unique and not used on other sites.
      </p>
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      <NewPasswordFields password={password} confirm={confirm} onPassword={setPassword} onConfirm={setConfirm} />
      <p className={styles.small}>You&apos;ll be signed out on all devices.</p>
      <button type="submit" className={`${styles.btnForm} ${styles.spaced} ${ready ? styles.ready : ""}`} disabled={busy}>
        {busy ? "Changing…" : "Confirm new password"}
      </button>
    </form>
  );
}
