"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import {
  joinIdentity,
  login,
  signup,
  type ApiError,
  type JoinIdentity,
} from "@/lib/auth";
import type { IdentityMethod } from "@/lib/identity";
import { signedIn } from "@/components/layout/session";
import { Field } from "./Field";
import { useAuthFlow } from "./flow";
import { IdentityDialog } from "./IdentityDialog";
import styles from "./Auth.module.css";

// 고객 06 가입 (시안 #popupCreateAccount 모양, 설계 로그인·가입 화면 ②, 구현 IM-462 A·IM-463 A·IM-464 A).
// ① 본인인증(데모 업체 창) → 결과 미리 보기(가린 이름·생년월일·휴대폰, 이미 가입한 회원이면 가린 이메일)
// → ② 이메일·비밀번호·닉네임 → ③ 동의 12항목 → 가입 → 같은 이메일·비밀번호로 로그인 → useAuthFlow.finish (팝업이 기본, /join 주소면 쪽, IM-467 A).
// 이름·생년월일·휴대폰은 본인인증 결과에서만 받는다(화면 입력 없음, C-183). 동의 문서 버전은 서버 설정값 (C-299 A).

type Consents = Record<string, boolean>;

const REQUIRED = ["TERMS_OF_SERVICE", "PRIVACY_NOTICE"] as const;
const ADS = [
  "ADVERTISING_SMS",
  "ADVERTISING_EMAIL",
  "ADVERTISING_PUSH",
  "NIGHT_ADVERTISING",
] as const;
const OPTIONAL = [
  "MARKETING_PRIVACY_COLLECTION",
  ...ADS,
  "BODY_INFORMATION",
  "ADVERTISING_PLATFORM_SHARE",
  "ANALYTICS_OVERSEAS_TRANSFER",
] as const;
const SHOWN = [...REQUIRED, ...OPTIONAL];

const LABEL: Record<string, string> = {
  TERMS_OF_SERVICE: "(Required) Terms of Service",
  PRIVACY_NOTICE: "(Required) Collection and use of personal information",
  MARKETING_PRIVACY_COLLECTION:
    "(Optional) Collection and use of personal information for marketing",
  ADVERTISING_SMS: "SMS",
  ADVERTISING_EMAIL: "Email",
  ADVERTISING_PUSH: "App push",
  NIGHT_ADVERTISING: "At night (9 pm – 8 am)",
  BODY_INFORMATION: "(Optional) Body measurements for size advice",
  ADVERTISING_PLATFORM_SHARE:
    "(Optional) Sharing with advertising platforms for tailored ads",
  ANALYTICS_OVERSEAS_TRANSFER:
    "(Optional) Transfer of browsing data abroad for analytics",
};

/** 비밀번호 작성 규칙 (C-294 A): 8자 이상, 영문·숫자·특수문자 중 2종류, 이메일과 다름. 최종 판정은 서버 */
function passwordProblem(pw: string, email: string): string | null {
  if (pw.length < 8) return "Use at least 8 characters.";
  const kinds = [/[A-Za-z]/, /[0-9]/, /[^A-Za-z0-9\s]/].filter((r) =>
    r.test(pw),
  ).length;
  if (kinds < 2) return "Use at least 2 of letters, numbers and symbols.";
  if (/\s/.test(pw)) return "Spaces can't be used.";
  if (email && pw.toLowerCase() === email.trim().toLowerCase())
    return "Your password can't be the same as your email.";
  return null;
}

export function JoinForm({
  next,
  modal = false,
}: {
  next: string | null;
  modal?: boolean;
}) {
  const flow = useAuthFlow(modal, next);
  const [method, setMethod] = useState<IdentityMethod | null>(null);
  const [identity, setIdentity] = useState<JoinIdentity | null>(null);
  const [expired, setExpired] = useState(false);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [nickname, setNickname] = useState("");
  const [consents, setConsents] = useState<Consents>({});
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [emailError, setEmailError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  // 새로 고침해도 가입 진행 쿠키(30분)가 살아 있으면 결과를 다시 보인다
  useEffect(() => {
    joinIdentity()
      .then(setIdentity)
      .catch(() => undefined);
  }, []);

  async function onVerified() {
    setMethod(null);
    setExpired(false);
    try {
      setIdentity(await joinIdentity());
    } catch {
      setExpired(true);
    }
  }

  const allChecked = SHOWN.every((k) => consents[k]);
  const toggleAll = (on: boolean) =>
    setConsents(Object.fromEntries(SHOWN.map((k) => [k, on])));
  const toggle = (k: string, on: boolean) =>
    setConsents((c) => ({ ...c, [k]: on }));
  const anyAd = ADS.some((k) => k !== "NIGHT_ADVERTISING" && consents[k]);

  const pwProblem = passwordProblem(password, email);
  const confirmProblem =
    confirm && confirm !== password ? "Passwords don't match." : null;
  const requiredOk = REQUIRED.every((k) => consents[k]);
  const emailOk = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());
  const ready =
    !!identity && emailOk && !pwProblem && confirm === password && requiredOk;

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (!ready || busy) return;
    setBusy(true);
    setFormError(null);
    setEmailError(null);
    try {
      const list = [
        ...SHOWN.map((k) => ({
          item: k,
          agreed: !!consents[k] && (k !== "NIGHT_ADVERTISING" || anyAd),
        })),
        { item: "PRIVACY_USAGE_NOTICE", agreed: true },
        { item: "REFUND_ACCOUNT_STORAGE", agreed: false },
      ];
      await signup(email.trim(), password, nickname.trim(), list);
      const r = await login(email.trim(), password);
      signedIn(r.accessToken, r.identityReverificationRequired);
      flow.finish();
    } catch (err) {
      const code = (err as ApiError).code;
      if (code === "EMAIL_IN_USE")
        setEmailError("This email address is already registered.");
      else if (code === "PASSWORD_RULE_VIOLATION")
        setFormError("Your password doesn't meet the rules below.");
      else if (code === "REQUIRED_CONSENT_MISSING")
        setFormError("Please agree to the required terms.");
      else if (code === "UNDER_14")
        setFormError("You must be 14 or older to create an account.");
      else if (code === "ALREADY_MEMBER")
        setIdentity((i) => (i ? { ...i, alreadyMember: true } : i));
      else if (code === "IDENTITY_VERIFICATION_INVALID") {
        setIdentity(null);
        setExpired(true);
      } else
        setFormError(
          "We couldn't create your account. Please try again in a moment.",
        );
    } finally {
      setBusy(false);
    }
  }

  const step = !identity
    ? 1
    : !emailOk || pwProblem || confirm !== password
      ? 2
      : 3;

  return (
    <>
      <ol className={styles.steps}>
        {["Verify identity", "Your details", "Agreements"].map((s, i) => (
          <li key={s} aria-current={step === i + 1 ? "step" : undefined}>
            {i + 1}. {s}
          </li>
        ))}
      </ol>

      <section className={styles.section} aria-labelledby="verify-title">
        <h2 id="verify-title" className={styles.sectionTitle}>
          Verify your identity
        </h2>
        {!identity ? (
          <>
            <p className={styles.lead}>
              We verify your name, date of birth and mobile number with a
              verification provider.
            </p>
            {expired && (
              <p className={styles.alert} role="alert">
                Your verification has expired or was already used. Please verify
                again.
              </p>
            )}
            <div className={styles.methods}>
              <button
                type="button"
                className={styles.btnForm}
                onClick={() => setMethod("MOBILE_PHONE")}
              >
                Mobile phone
              </button>
              <button
                type="button"
                className={styles.btnForm}
                onClick={() => setMethod("SIMPLE_AUTHENTICATION")}
              >
                Simple authentication
              </button>
            </div>
          </>
        ) : identity.alreadyMember ? (
          <div className={styles.notice} role="status">
            <strong>You already have an account</strong>
            {identity.maskedEmail
              ? `Your sign-in email is ${identity.maskedEmail}.`
              : "Please sign in or find your email address."}
            <div className={styles.actions}>
              <Link
                {...flow.switchProps("login")}
                className={`${styles.btnForm} ${styles.ready}`}
              >
                Sign in
              </Link>
              <Link href="/find-account" className={styles.btnForm}>
                Find my email
              </Link>
            </div>
          </div>
        ) : identity.under14 ? (
          <p className={styles.alert} role="alert">
            You must be 14 or older to create an account.
          </p>
        ) : (
          <p className={styles.verified} role="status">
            <strong>Verified:</strong> {identity.maskedName} ·{" "}
            {identity.birthDate} · {identity.maskedMobilePhone}
          </p>
        )}
      </section>

      {identity && !identity.alreadyMember && !identity.under14 && (
        <form className={styles.form} onSubmit={onSubmit} noValidate>
          <h2 className={styles.sectionTitle}>Your details</h2>
          {formError && (
            <p className={styles.alert} role="alert">
              {formError}
            </p>
          )}
          <Field
            label="Email* (your sign-in ID)"
            type="email"
            name="email"
            autoComplete="email"
            required
            value={email}
            onChange={(e) => {
              setEmail(e.target.value);
              setEmailError(null);
            }}
            error={
              emailError ??
              (touched && !emailOk ? "Enter a valid email address." : undefined)
            }
          />
          <Field
            label="Password*"
            type="password"
            name="new-password"
            autoComplete="new-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            hint="8+ characters with at least 2 of letters, numbers and symbols. It can't be the same as your email."
            error={
              (touched || password.length >= 8) && password
                ? (pwProblem ?? undefined)
                : touched && !password
                  ? "Enter a password."
                  : undefined
            }
          />
          <Field
            label="Confirm password*"
            type="password"
            name="confirm-password"
            autoComplete="new-password"
            required
            value={confirm}
            onChange={(e) => setConfirm(e.target.value)}
            error={confirmProblem ?? undefined}
          />
          <Field
            label="Nickname (optional)"
            name="nickname"
            maxLength={20}
            value={nickname}
            onChange={(e) => setNickname(e.target.value)}
            hint="Shown with your reviews and questions."
          />

          <fieldset className={styles.consents}>
            <legend>Agreements</legend>
            <label className={`${styles.check} ${styles.all}`}>
              <input
                type="checkbox"
                checked={allChecked}
                onChange={(e) => toggleAll(e.target.checked)}
              />
              Agree to all
            </label>
            {REQUIRED.map((k) => (
              <label key={k} className={styles.check}>
                <input
                  type="checkbox"
                  checked={!!consents[k]}
                  onChange={(e) => toggle(k, e.target.checked)}
                />
                <span>
                  {LABEL[k]}
                  <Link
                    href={k === "TERMS_OF_SERVICE" ? "/terms" : "/privacy"}
                    target="_blank"
                  >
                    View
                  </Link>
                </span>
              </label>
            ))}
            <label className={styles.check}>
              <input
                type="checkbox"
                checked={!!consents.MARKETING_PRIVACY_COLLECTION}
                onChange={(e) =>
                  toggle("MARKETING_PRIVACY_COLLECTION", e.target.checked)
                }
              />
              {LABEL.MARKETING_PRIVACY_COLLECTION}
            </label>
            <p className={styles.check} id="ads-label">
              (Optional) Promotional messages by
            </p>
            <div
              className={styles.sub}
              role="group"
              aria-labelledby="ads-label"
            >
              {ADS.map((k) => (
                <label key={k} className={styles.check}>
                  <input
                    type="checkbox"
                    checked={
                      !!consents[k] && (k !== "NIGHT_ADVERTISING" || anyAd)
                    }
                    disabled={k === "NIGHT_ADVERTISING" && !anyAd}
                    onChange={(e) => toggle(k, e.target.checked)}
                  />
                  {LABEL[k]}
                </label>
              ))}
            </div>
            {(
              [
                "BODY_INFORMATION",
                "ADVERTISING_PLATFORM_SHARE",
                "ANALYTICS_OVERSEAS_TRANSFER",
              ] as const
            ).map((k) => (
              <label key={k} className={styles.check}>
                <input
                  type="checkbox"
                  checked={!!consents[k]}
                  onChange={(e) => toggle(k, e.target.checked)}
                />
                {LABEL[k]}
              </label>
            ))}
            <p className={styles.small}>
              You will still receive notices of how your personal information is
              used and provided. You can change optional choices any time in My
              Account.
            </p>
            {touched && !requiredOk && (
              <p className={styles.fieldError} style={{ margin: "10px 0 0" }}>
                Please agree to the required terms.
              </p>
            )}
          </fieldset>

          <button
            type="submit"
            className={`${styles.btnForm} ${ready ? styles.ready : ""}`}
            disabled={busy}
          >
            {busy ? "Creating account…" : "Create account"}
          </button>
        </form>
      )}

      <p className={styles.divider}>or</p>
      <p className={styles.switch}>
        Already have an account?
        <Link {...flow.switchProps("login")}>Sign in</Link>
      </p>

      <IdentityDialog
        method={method}
        purpose="JOIN"
        onClose={() => setMethod(null)}
        onVerified={onVerified}
      />
    </>
  );
}
