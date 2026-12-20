"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { login, type ApiError } from "@/lib/auth";
import { signedIn, useSession } from "@/components/layout/session";
import { Field } from "@/components/ui/Field";
import { useAuthFlow } from "./flow";
import { SocialButtons } from "./SocialButtons";
import styles from "./Auth.module.css";

// 고객 06 로그인 (시안 #popupSignIn, 설계 로그인·가입 화면 ①, 구현 IM-462 A·IM-467 A).
// 팝업(modal)이 기본이고 /login 주소로 들어오면 쪽으로 그린다. 끝나면 useAuthFlow.finish. 휴대폰 본인인증 재요구 회원은 안내를 먼저 보인다 (IM-465 A).
// 소셜 로그인은 1차 (회원 C-309, 고객 15 SocialButtons). 로그인 유지 체크는 2차라 그리지 않는다.
export function LoginForm({
  next,
  modal = false,
}: {
  next: string | null;
  modal?: boolean;
}) {
  const router = useRouter();
  const flow = useAuthFlow(modal, next);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<
    "failed" | "locked" | "inactive" | "other" | null
  >(null);
  const [reverify, setReverify] = useState(false);
  const session = useSession();

  // 쪽으로 들어왔는데 이미 로그인했으면 돌아갈 주소로 바로 보낸다
  useEffect(() => {
    if (!modal && session.status === "signedIn" && !reverify && !busy)
      router.replace(next ?? "/");
  }, [modal, session.status, reverify, busy, next, router]);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      const r = await login(email.trim(), password);
      signedIn(r.accessToken, r.identityReverificationRequired);
      if (r.identityReverificationRequired) setReverify(true);
      else flow.finish();
    } catch (err) {
      const code = (err as ApiError).code;
      setError(
        code === "LOGIN_FAILED"
          ? "failed"
          : code === "LOGIN_LOCKED"
            ? "locked"
            : code === "MEMBER_NOT_ACTIVE"
              ? "inactive"
              : "other",
      );
      setPassword("");
    } finally {
      setBusy(false);
    }
  }

  if (reverify) {
    return (
      <div className={styles.notice} role="status">
        <strong>Please verify your mobile number</strong>
        Your mobile number was verified by another account, so we need to
        confirm it is still yours. Until then you can only view your account
        details. You can verify it in My Account.
        <div className={styles.actions}>
          <Link href="/account" className={`${styles.btnForm} ${styles.ready}`}>
            Go to My Account
          </Link>
          <button
            type="button"
            className={styles.btnForm}
            onClick={() => flow.finish()}
          >
            Continue shopping
          </button>
        </div>
      </div>
    );
  }

  const ready = email.trim() !== "" && password !== "";
  return (
    <>
      <p className={styles.lead}>Required fields are marked with an (*).</p>
      {error && (
        <p className={styles.alert} role="alert">
          {error === "failed" &&
            "The email address or password is incorrect. After 5 failed attempts your account will be locked."}
          {error === "locked" && (
            <>
              Your account is locked after too many failed attempts. Verify your
              identity to unlock it.{" "}
              <Link href="/find-account#unlock">Unlock account</Link>
            </>
          )}
          {error === "inactive" &&
            "This account cannot sign in. Please contact Customer Service."}
          {error === "other" &&
            "We couldn't sign you in. Please try again in a moment."}
        </p>
      )}
      <form className={styles.form} onSubmit={onSubmit} noValidate>
        <Field
          label="Email address*"
          type="email"
          name="email"
          autoComplete="username"
          required
          value={email}
          onChange={(e) => setEmail(e.target.value)}
        />
        <Field
          label="Password*"
          type="password"
          name="password"
          autoComplete="current-password"
          required
          value={password}
          onChange={(e) => setPassword(e.target.value)}
        />
        <p className={styles.row}>
          <Link href="/find-account" className={styles.textLink}>
            Forgotten email or password?
          </Link>
        </p>
        <button
          type="submit"
          className={`${styles.btnForm} ${ready ? styles.ready : ""}`}
          disabled={busy}
        >
          {busy ? "Signing in…" : "Sign in"}
        </button>
      </form>
      <p className={styles.legal}>
        By signing in, you are agreeing to our{" "}
        <Link href="/privacy">privacy policy</Link> and{" "}
        <Link href="/terms">terms and conditions</Link>.
      </p>
      <p className={styles.divider}>or</p>
      <SocialButtons next={next} modal={modal} />
      <p className={styles.switch}>
        New to MONOWAVE?
        <Link {...flow.switchProps("join")}>Create an account</Link>
      </p>
    </>
  );
}
