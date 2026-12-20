"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import {
  joinIdentity,
  login,
  signup,
  type ApiError,
  type JoinIdentity,
} from "@/lib/auth";
import type { IdentityMethod } from "@/lib/identity";
import {
  PROVIDER_NAME,
  socialSignup,
  socialSignupPreview,
  type SocialSignupPreview,
} from "@/lib/social";
import { deviceIdentifier } from "@/lib/auth";
import { signedIn } from "@/components/layout/session";
import { Field } from "@/components/ui/Field";
import { PASSWORD_HINT, passwordProblem } from "@/lib/password";
import { useAuthFlow } from "./flow";
import { IdentityDialog } from "./IdentityDialog";
import { SocialButtons } from "./SocialButtons";
import styles from "./Auth.module.css";

// 고객 06 가입 (시안 #popupCreateAccount 모양, 설계 로그인·가입 화면 ②, 구현 IM-462 A·IM-463 A·IM-464 A).
// ① 본인인증(데모 업체 창) → 결과 미리 보기(가린 이름·생년월일·휴대폰, 이미 가입한 회원이면 가린 이메일)
// → ② 이메일·비밀번호·닉네임 → ③ 동의 12항목 → 가입 → 같은 이메일·비밀번호로 로그인 → useAuthFlow.finish (팝업이 기본, /join 주소면 쪽, IM-467 A).
// 이름·생년월일·휴대폰은 본인인증 결과에서만 받는다(화면 입력 없음, C-183). 동의 문서 버전은 서버 설정값 (C-299 A).
// 소셜 갈래 (고객 15, 구현 IM-926 A·IM-927 B): 소셜 로그인 → 본인인증 → 약관. 비밀번호 없음, 이메일은 제공자 값(없으면 입력).
// 같은 사람이 이미 가입했으면 그 계정에 소셜을 연결하고 로그인한다.
// 첫 화면은 소셜 단추 4개와 [Sign up with email]만 (IM-932 C). 이메일을 고르면 본인인증 → 이메일·비밀번호 → 약관이 펼쳐진다.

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

export function JoinForm({
  next,
  modal = false,
  social = false,
}: {
  next: string | null;
  modal?: boolean;
  social?: boolean;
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
  const [emailMode, setEmailMode] = useState(false);
  const verifyTitle = useRef<HTMLHeadingElement>(null);
  const [preview, setPreview] = useState<SocialSignupPreview | null>(null);
  const [socialGone, setSocialGone] = useState(false);

  // 소셜 가입 진행 쿠키(30분)의 제공자·가린 이메일
  useEffect(() => {
    if (!social) return;
    socialSignupPreview()
      .then((p) => {
        setPreview(p);
        if (p.nickname) setNickname(p.nickname.slice(0, 20));
      })
      .catch(() => setSocialGone(true));
  }, [social]);
  const providerName = preview ? PROVIDER_NAME[preview.provider] : "";

  // /join 쪽을 새로 고쳐도 가입 진행 쿠키(30분)가 살아 있으면 결과를 다시 보인다.
  // 팝업은 닫았다 다시 열면 1단계부터 (2026-12-20 사용자 지시): 이전 인증 결과를 읽지 않고, 다시 인증하면 쿠키가 새로 바뀐다
  useEffect(() => {
    if (modal) return;
    joinIdentity()
      .then(setIdentity)
      .catch(() => undefined);
  }, [modal]);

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
  const ready = social
    ? !!identity && !!preview && (!preview.emailRequired || emailOk) && requiredOk
    : !!identity && emailOk && !pwProblem && confirm === password && requiredOk;

  function consentList() {
    return [
      ...SHOWN.map((k) => ({
        item: k,
        agreed: !!consents[k] && (k !== "NIGHT_ADVERTISING" || anyAd),
      })),
      { item: "PRIVACY_USAGE_NOTICE", agreed: true },
      { item: "REFUND_ACCOUNT_STORAGE", agreed: false },
    ];
  }

  /** 소셜 가입 또는 (이미 가입한 사람이면) 기존 계정에 연결하고 로그인 */
  async function submitSocial(list: { item: string; agreed: boolean }[]) {
    const r = await socialSignup(
      preview?.emailRequired ? email.trim() : null,
      nickname.trim(),
      list,
      deviceIdentifier(),
    );
    signedIn(r.accessToken, r.identityReverificationRequired);
    flow.finish();
  }

  async function onLinkExisting() {
    if (busy) return;
    setBusy(true);
    setFormError(null);
    try {
      await submitSocial([
        { item: "TERMS_OF_SERVICE", agreed: true },
        { item: "PRIVACY_NOTICE", agreed: true },
      ]);
    } catch (err) {
      const code = (err as ApiError).code;
      if (code === "SOCIAL_ACCOUNT_IN_USE")
        setFormError(
          `Your account already has another ${providerName} account linked.`,
        );
      else if (code === "SOCIAL_SIGNUP_INVALID") setSocialGone(true);
      else setFormError("We couldn't link your account. Please try again.");
    } finally {
      setBusy(false);
    }
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (!ready || busy) return;
    setBusy(true);
    setFormError(null);
    setEmailError(null);
    try {
      const list = consentList();
      if (social) {
        await submitSocial(list);
        return;
      }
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
      else if (code === "SOCIAL_SIGNUP_INVALID") setSocialGone(true);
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
    : social
      ? 2
      : !emailOk || pwProblem || confirm !== password
        ? 2
        : 3;

  if (social && socialGone)
    return (
      <div className={styles.notice} role="alert">
        <strong>Your social sign-up has expired</strong>
        Please start again with your social account. Nothing was saved.
        <div className={styles.actions}>
          <Link
            {...flow.switchProps("login")}
            className={`${styles.btnForm} ${styles.ready}`}
          >
            Back to sign in
          </Link>
        </div>
      </div>
    );

  const footer = (
    <>
      <p className={styles.divider}>or</p>
      <p className={styles.switch}>
        Already have an account?
        <Link {...flow.switchProps("login")}>Sign in</Link>
      </p>
    </>
  );

  // 첫 화면: 소셜로 할지 이메일로 할지만 고른다 (IM-932 C). /join 쪽에서 본인인증 결과가 남아 있으면 바로 이메일 갈래
  if (!social && !identity && !emailMode)
    return (
      <>
        <SocialButtons next={next} modal={modal} verb="Sign up" />
        <button
          type="button"
          className={styles.btnForm}
          onClick={() => {
            setEmailMode(true);
            window.requestAnimationFrame(() => verifyTitle.current?.focus());
          }}
        >
          Sign up with email
        </button>
        {footer}
      </>
    );

  return (
    <>
      <ol className={styles.steps}>
        {(social ? ["Verify identity", "Agreements"] : ["Verify identity", "Your details", "Agreements"]).map((s, i) => (
          <li key={s} aria-current={step === i + 1 ? "step" : undefined}>
            {i + 1}. {s}
          </li>
        ))}
      </ol>

      {social && preview && (
        <p className={styles.socialBadge} role="status">
          <strong>Signing up with {providerName}</strong>
          {preview.maskedEmail ? ` · ${preview.maskedEmail}` : ""}
          <br />
          No password needed: you will sign in with {providerName}.
        </p>
      )}

      <section className={styles.section} aria-labelledby="verify-title">
        <h2 id="verify-title" className={styles.sectionTitle} ref={verifyTitle} tabIndex={-1}>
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
        ) : identity.alreadyMember && social ? (
          <div className={styles.notice} role="status">
            <strong>You already have an account</strong>
            {identity.maskedEmail
              ? `We'll link ${providerName} to ${identity.maskedEmail} and sign you in.`
              : `We'll link ${providerName} to your account and sign you in.`}
            {formError && (
              <span className={styles.alert} role="alert">
                {formError}
              </span>
            )}
            <div className={styles.actions}>
              <button
                type="button"
                className={`${styles.btnForm} ${styles.ready}`}
                onClick={onLinkExisting}
                disabled={busy}
              >
                {busy ? "Linking…" : `Link ${providerName} and sign in`}
              </button>
            </div>
          </div>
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
          <h2 className={styles.sectionTitle}>{social ? "Agreements" : "Your details"}</h2>
          {formError && (
            <p className={styles.alert} role="alert">
              {formError}
            </p>
          )}
          {(!social || preview?.emailRequired) && (
          <Field
            label={social ? "Email*" : "Email* (your sign-in ID)"}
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
          )}
          {!social && (
            <>
          <Field
            label="Password*"
            type="password"
            name="new-password"
            autoComplete="new-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            hint={PASSWORD_HINT}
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
            </>
          )}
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
              <p className={styles.consentError}>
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

      {footer}

      <IdentityDialog
        method={method}
        purpose="JOIN"
        onClose={() => setMethod(null)}
        onVerified={onVerified}
      />
    </>
  );
}
