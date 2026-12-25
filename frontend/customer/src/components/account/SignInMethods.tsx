"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import type { ApiError } from "@/lib/auth";
import { ymd } from "@/lib/orderStatus";
import {
  loginMethods,
  PROVIDER_NAME,
  runSocial,
  socialErrorText,
  unlinkLoginMethod,
  type LoginMethod,
  type Provider,
} from "@/lib/social";
import form from "@/components/ui/Form.module.css";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Loading } from "@/components/ui/Loading";
import styles from "./Account.module.css";
import { orLockText } from "@/lib/lockRetry";

// 고객 15 My Profile 로그인 수단 (회원 C-309, 구현 IM-925 A): 이메일과 소셜 4개, 연결·해제.
// 마지막 남은 수단은 해제할 수 없다(서버 409 LOGIN_METHOD_LAST). 소셜만 쓰는 회원은 비밀번호를 계정 찾기에서 정해 이메일 로그인을 더한다.
export function SignInMethods() {
  const params = useSearchParams();
  const linked = params.get("linked");
  const [rows, setRows] = useState<LoginMethod[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [confirm, setConfirm] = useState<string | null>(null);
  const [message, setMessage] = useState<{ kind: "ok" | "error"; text: string } | null>(
    linked ? { kind: "ok", text: `${PROVIDER_NAME[linked] ?? linked} is now connected to your account.` } : null,
  );

  useEffect(() => {
    loginMethods()
      .then(setRows)
      .catch(() => setFailed(true));
  }, []);

  if (failed) return null;
  if (!rows) return <Loading />;
  const connected = rows.filter((r) => r.connected).length;

  // 제공자 동의는 작은 브라우저 창 (구현 IM-931 A): 끝나면 이 자리에서 목록을 다시 읽는다
  async function link(p: string) {
    setBusy(p);
    setMessage(null);
    try {
      const r = await runSocial(p as Provider, "LINK", "/account");
      if (r?.result === "LINKED") {
        setRows(await loginMethods());
        setMessage({ kind: "ok", text: `${PROVIDER_NAME[p]} is now connected to your account.` });
      }
    } catch (e) {
      const code = (e as ApiError).code;
      if (code !== "cancelled") setMessage({ kind: "error", text: socialErrorText(code, p) });
    } finally {
      setBusy(null);
    }
  }

  async function unlink(p: string) {
    setConfirm(null);
    setBusy(p);
    setMessage(null);
    try {
      setRows(await unlinkLoginMethod(p));
      setMessage({ kind: "ok", text: `${PROVIDER_NAME[p]} has been disconnected.` });
    } catch (e) {
      setMessage({
        kind: "error",
        text:
          (e as ApiError).code === "LOGIN_METHOD_LAST"
            ? "Add another sign-in method first."
            : orLockText((e as ApiError).code, "We couldn't disconnect it. Please try again."),
      });
    } finally {
      setBusy(null);
    }
  }

  return (
    <section id="sign-in-methods" className={styles.prefs} aria-labelledby="sim-title">
      <h2 id="sim-title" className={styles.sectionTitle}>
        Sign-in methods
      </h2>
      <p className={styles.text}>Connect a social account to sign in with one click. Keep at least one way to sign in.</p>
      {message && (
        <p className={message.kind === "ok" ? form.notice : form.alert} role={message.kind === "ok" ? "status" : "alert"}>
          {message.text}
        </p>
      )}
      <ul className={styles.methods}>
        {rows.map((r) => (
          <li key={r.loginTypeCd} className={styles.method}>
            <span className={styles.prefLabel}>{PROVIDER_NAME[r.loginTypeCd]}</span>
            <span className={styles.prefDate}>
              {r.connected
                ? `Connected${r.connectedAt ? ` · ${ymd(r.connectedAt)}` : ""}${r.lastLoginAt ? ` · last sign-in ${ymd(r.lastLoginAt)}` : ""}`
                : r.pendingRevoke
                  ? "Disconnecting with the provider…"
                  : "Not connected"}
            </span>
            {r.loginTypeCd === "EMAIL" ? (
              !r.connected && (
                <Link href="/find-account#reset" className={styles.textLink}>
                  Set a password
                </Link>
              )
            ) : r.connected ? (
              <button
                type="button"
                className={styles.textLink}
                disabled={busy !== null || connected <= 1}
                aria-describedby={connected <= 1 ? "sim-last" : undefined}
                onClick={() => setConfirm(r.loginTypeCd)}
              >
                Disconnect
              </button>
            ) : (
              !r.pendingRevoke && (
                <button type="button" className={styles.textLink} disabled={busy !== null} onClick={() => link(r.loginTypeCd)}>
                  {busy === r.loginTypeCd ? `Waiting for ${PROVIDER_NAME[r.loginTypeCd]}…` : "Connect"}
                </button>
              )
            )}
          </li>
        ))}
      </ul>
      {connected <= 1 && (
        <p id="sim-last" className={styles.small}>
          This is your only way to sign in. Add another sign-in method first.
        </p>
      )}
      <ConfirmDialog
        open={confirm !== null}
        title={`Disconnect ${confirm ? PROVIDER_NAME[confirm] : ""}?`}
        confirmLabel="Disconnect"
        onConfirm={() => confirm && unlink(confirm)}
        onClose={() => setConfirm(null)}
      >
        You won&apos;t be able to sign in with this account any more. You can connect it again later.
      </ConfirmDialog>
    </section>
  );
}
