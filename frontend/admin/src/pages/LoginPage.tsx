import { notifyAdminSessionChanged } from "../lib/adminTabs";
import { useEffect, useState, type FormEvent } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { useQueryClient } from "@tanstack/react-query";
import { adminCall, isApiError } from "../lib/api";
import { fetchMe, ME_KEY, type Me } from "../lib/session";
import { safeNext, SIGNED_IN } from "../lib/queryClient";
import { Field } from "../components/ui/Field";
import form from "../components/ui/Form.module.css";
import styles from "./LoginPage.module.css";

// 관리자 01 로그인 (설계 관리자_계정_화면.pdf ① ①~⑦, 관리자 AD-4·AD-5·AD-15·AD-16·AD-47, 구현 IM-114~IM-124, IM-538~IM-543).
// 단계: 로그인 → 2차 인증(로그인마다) → 비밀번호 변경(첫 로그인·90일 만료) → 원래 주소(next).
// 쪽을 새로 열면 /me로 지금 단계를 알아낸다: 401 = 로그인, 403 ADMIN_MFA_REQUIRED = 2차 인증, stage PASSWORD_CHANGE = 비밀번호 변경.
type Step = "checking" | "login" | "mfa" | "password";

const RESEND_SECONDS = 60;   // 같은 수신처 60초 간격 (시스템 SY-17 A, 구현 IM-122 A)

const NOTICE: Record<string, string> = {
  expired: "30분 동안 쓰지 않았거나 로그인 12시간이 지나 로그아웃됐습니다. 다시 로그인하세요.",
  logout: "로그아웃했습니다.",
};

function message(e: unknown): string {
  if (!isApiError(e)) return "서버에 연결할 수 없습니다. 잠시 뒤 다시 시도하세요.";
  switch (e.code) {
    case "ADMIN_LOGIN_FAILED":
      return "로그인 ID 또는 비밀번호가 맞지 않습니다.";
    case "ADMIN_LOCKED":
      return "계정이 잠겼습니다. 계정·권한 관리자에게 비밀번호 재설정이나 잠금 해제를 요청하세요.";
    case "ADMIN_PHONE_MISSING":
      return "휴대폰 번호가 없어 인증번호를 보낼 수 없습니다. 계정·권한 관리자에게 연락처 등록을 요청하세요.";
    case "ADMIN_MFA_INVALID":
      return "인증번호가 맞지 않습니다.";
    case "ADMIN_MFA_EXPIRED":
      return "인증번호가 만료됐거나 시도 횟수를 넘었습니다. 다시 보내기를 누르세요.";
    case "VERIFICATION_TOO_SOON":
      return "조금 뒤 다시 보낼 수 있습니다.";
    case "VERIFICATION_DAILY_LIMIT":
      return "오늘 보낼 수 있는 인증번호 수를 넘었습니다.";
    case "ADMIN_PASSWORD_MISMATCH":
      return "현재(임시) 비밀번호가 맞지 않습니다.";
    case "ADMIN_PASSWORD_RULE":
      return e.detail ?? "새 비밀번호가 작성 규칙에 맞지 않습니다.";
    default:
      return e.detail ?? "처리하지 못했습니다. 다시 시도하세요.";
  }
}

export function LoginPage({ onAuthenticated }: { onAuthenticated?: (me: Me) => void } = {}) {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const next = safeNext(params.get("next"));
  const reason = params.get("reason");
  const [step, setStep] = useState<Step>("checking");
  const [passwordChange, setPasswordChange] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function done() {
    sessionStorage.setItem(SIGNED_IN, "1");
    const me = await fetchMe();
    notifyAdminSessionChanged();
    if (onAuthenticated) { onAuthenticated(me); return; }
    qc.removeQueries();
    qc.setQueryData(ME_KEY, me);
    navigate(next, { replace: true });
  }

  // 지금 세션의 단계 (쪽을 새로 열었을 때)
  useEffect(() => {
    let alive = true;
    fetchMe()
      .then((me) => {
        if (!alive) return;
        if (me.stage === "PASSWORD_CHANGE") setStep("password");
        else {
          sessionStorage.setItem(SIGNED_IN, "1");
          if (onAuthenticated) onAuthenticated(me);
          else navigate(next, { replace: true });
        }
      })
      .catch((e) => {
        if (!alive) return;
        setStep(isApiError(e) && e.code === "ADMIN_MFA_REQUIRED" ? "mfa" : "login");
      });
    return () => {
      alive = false;
    };
  }, [navigate, next, onAuthenticated]);

  async function run(work: () => Promise<void>) {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      await work();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className={styles.page}>
      <section className={styles.panel} aria-labelledby="login-title">
        <h1 id="login-title" className={styles.brand}>
          MONOWAVE <span>관리자</span>
        </h1>
        <ol className={styles.steps} aria-label="로그인 단계">
          <li aria-current={step === "login" ? "step" : undefined}>로그인</li>
          <li aria-current={step === "mfa" ? "step" : undefined}>2차 인증</li>
          {(passwordChange || step === "password") && <li aria-current={step === "password" ? "step" : undefined}>비밀번호 변경</li>}
        </ol>
        {step === "login" && reason && NOTICE[reason] && (
          <p className={form.notice} role="status">
            {NOTICE[reason]}
          </p>
        )}
        {error && (
          <p className={form.alert} role="alert">
            {error}
          </p>
        )}
        {step === "checking" && <p className={form.small}>확인하는 중…</p>}
        {step === "login" && (
          <LoginForm
            busy={busy}
            onSubmit={(loginId, password) =>
              run(async () => {
                const r = await adminCall<{ passwordChangeRequired: boolean }>("/api/admin/auth/login", {
                  method: "POST",
                  body: JSON.stringify({ loginId, password }),
                });
                setPasswordChange(r.passwordChangeRequired);
                setStep("mfa");
              })
            }
          />
        )}
        {step === "mfa" && (
          <MfaForm
            busy={busy}
            onError={setError}
            onSubmit={(code) =>
              run(async () => {
                await adminCall("/api/admin/auth/mfa", { method: "POST", body: JSON.stringify({ code }) });
                const me = await fetchMe();
                if (me.stage === "PASSWORD_CHANGE") {
                  setPasswordChange(true);
                  setStep("password");
                } else await done();
              })
            }
          />
        )}
        {step === "password" && (
          <PasswordForm
            busy={busy}
            onSubmit={(currentPassword, newPassword) =>
              run(async () => {
                await adminCall("/api/admin/auth/password", { method: "POST", body: JSON.stringify({ currentPassword, newPassword }) });
                await done();
              })
            }
          />
        )}
      </section>
    </div>
  );
}

function LoginForm({ busy, onSubmit }: { busy: boolean; onSubmit: (loginId: string, password: string) => void }) {
  const [loginId, setLoginId] = useState("");
  const [password, setPassword] = useState("");
  const ready = loginId.trim() !== "" && password !== "";
  return (
    <form
      onSubmit={(e: FormEvent) => {
        e.preventDefault();
        if (ready) onSubmit(loginId.trim(), password);
      }}
    >
      <Field label="로그인 ID" autoComplete="username" value={loginId} onChange={(e) => setLoginId(e.target.value)} maxLength={50} autoFocus />
      <Field label="비밀번호" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} maxLength={128} />
      <button type="submit" className={`${styles.submit} ${ready ? styles.ready : ""}`} disabled={busy}>
        {busy ? "확인하는 중…" : "로그인"}
      </button>
      <p className={form.small}>비밀번호를 잊었거나 계정이 잠겼으면 계정·권한 관리자에게 재설정을 요청하세요.</p>
    </form>
  );
}

function MfaForm({ busy, onSubmit, onError }: { busy: boolean; onSubmit: (code: string) => void; onError: (m: string | null) => void }) {
  const [code, setCode] = useState("");
  const [wait, setWait] = useState(RESEND_SECONDS);
  const [demo, setDemo] = useState<string | null>(null);
  const [resent, setResent] = useState(false);
  const [sentCount, setSentCount] = useState(0);   // 다시 보낼 때마다 데모 번호를 다시 읽음

  // 데모 인증번호 (IM-542 B): 가짜 문자 업체일 때만 있는 API. 없으면(404) 아무것도 보이지 않음
  useEffect(() => {
    let alive = true;
    adminCall<{ code: string | null }>("/api/admin/auth/mfa/demo-code")
      .then((r) => alive && setDemo(r.code))
      .catch(() => alive && setDemo(null));
    return () => {
      alive = false;
    };
  }, [sentCount]);

  useEffect(() => {
    if (wait <= 0) return;
    const t = setTimeout(() => setWait((w) => w - 1), 1000);
    return () => clearTimeout(t);
  }, [wait]);

  async function resend() {
    onError(null);
    try {
      await adminCall("/api/admin/auth/mfa/resend", { method: "POST" });
      setWait(RESEND_SECONDS);
      setCode("");
      setResent(true);
      setSentCount((n) => n + 1);
    } catch (e) {
      onError(message(e));
    }
  }

  const ready = /^\d{6}$/.test(code);
  return (
    <form
      onSubmit={(e: FormEvent) => {
        e.preventDefault();
        if (ready) onSubmit(code);
      }}
    >
      <p className={styles.lead}>등록된 휴대폰으로 보낸 인증번호 6자리를 입력하세요. 3분 안에 입력해야 합니다.</p>
      {resent && (
        <p className={form.notice} role="status">
          새 인증번호를 보냈습니다. 앞서 받은 번호는 쓸 수 없습니다.
        </p>
      )}
      <Field
        label="인증번호"
        inputMode="numeric"
        autoComplete="one-time-code"
        value={code}
        onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 6))}
        autoFocus
      />
      {demo && (
        <p className={styles.demo}>
          데모 인증번호: <b>{demo}</b>
          <span>실제 문자 대신 보이는 번호입니다 (가짜 문자 업체).</span>
        </p>
      )}
      <button type="submit" className={`${styles.submit} ${ready ? styles.ready : ""}`} disabled={busy}>
        {busy ? "확인하는 중…" : "확인"}
      </button>
      <p className={styles.resend}>
        <button type="button" className={form.textLink} onClick={resend} disabled={wait > 0}>
          다시 보내기
        </button>
        {wait > 0 && <span> {wait}초 뒤</span>}
        <span className={styles.muted}> · 하루 20건까지</span>
      </p>
    </form>
  );
}

const RULES = [
  "10자 이상",
  "대문자·소문자·숫자·특수문자 중 3종류 이상",
  "로그인 ID를 넣지 않음",
  "같은 문자·연속 문자 3글자 이상 금지",
  "지금과 최근 3개 비밀번호는 다시 쓸 수 없음",
];

function PasswordForm({ busy, onSubmit }: { busy: boolean; onSubmit: (current: string, next: string) => void }) {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [again, setAgain] = useState("");
  const mismatch = again !== "" && again !== next;
  const ready = current !== "" && next.length >= 10 && next === again;
  return (
    <form
      onSubmit={(e: FormEvent) => {
        e.preventDefault();
        if (ready) onSubmit(current, next);
      }}
    >
      <p className={styles.lead}>첫 로그인이거나 90일이 지나 비밀번호를 바꿔야 합니다. 바꾸기 전에는 다른 화면을 쓸 수 없습니다.</p>
      <Field label="현재(임시) 비밀번호" type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} autoFocus />
      <Field label="새 비밀번호" type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} maxLength={128} />
      <Field
        label="새 비밀번호 확인"
        type="password"
        autoComplete="new-password"
        value={again}
        onChange={(e) => setAgain(e.target.value)}
        error={mismatch ? "새 비밀번호와 같지 않습니다." : undefined}
      />
      <ul className={styles.rules} aria-label="비밀번호 작성 규칙">
        {RULES.map((r) => (
          <li key={r}>{r}</li>
        ))}
      </ul>
      <button type="submit" className={`${styles.submit} ${ready ? styles.ready : ""}`} disabled={busy}>
        {busy ? "바꾸는 중…" : "변경"}
      </button>
    </form>
  );
}
