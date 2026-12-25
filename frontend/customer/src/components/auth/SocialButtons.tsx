"use client";

import Image from "next/image";
import { afterSignIn } from "@/lib/paying";
import { useRouter } from "next/navigation";
import { useState } from "react";
import type { ApiError } from "@/lib/auth";
import { PROVIDER_NAME, PROVIDERS, runSocial, socialErrorText, type Provider } from "@/lib/social";
import { signedIn } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import styles from "./SocialButtons.module.css";

// 새 공용: 소셜 로그인 버튼 4개 (고객 15, 구현 IM-930 A 각 제공자 브랜드 지침의 색·로고·문구).
// 누르면 제공자 동의 화면을 작은 브라우저 창으로 열고(IM-931 A), 결과는 이 자리에서 이어간다:
// 로그인됨 → 팝업을 닫고 보던 쪽(next가 있으면 그 주소), 가입 필요 → 같은 쪽 위 가입 팝업 소셜 갈래.
// 팝업(modal)이 아닌 /login·/join 쪽에서는 끝난 뒤 next(없으면 메인) · /join?social=1로 간다.
export function SocialButtons({
  next,
  modal = false,
  verb = "Continue",
}: {
  next: string | null;
  modal?: boolean;
  verb?: "Continue" | "Sign up";
}) {
  const router = useRouter();
  const { openAuth, closeAuth } = useShell();
  const [busy, setBusy] = useState<Provider | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function go(p: Provider) {
    if (busy) return;
    setBusy(p);
    setError(null);
    try {
      const r = await runSocial(p, "LOGIN", next);
      if (!r) return; // 작은 창이 막혀 쪽 이동으로 대신함
      if (r.result === "SIGNED_IN" && r.accessToken) {
        signedIn(r.accessToken, r.identityReverificationRequired);
        const to = r.identityReverificationRequired ? "/account" : afterSignIn(next);
        if (modal) {
          closeAuth();
          if (to) router.push(to);
        } else router.push(to ?? "/");
      } else if (r.result === "SIGNUP_REQUIRED") {
        if (modal) openAuth("join", next, true);
        else router.push(`/join?social=1${next ? `&next=${encodeURIComponent(next)}` : ""}`);
      }
    } catch (e) {
      const code = (e as ApiError).code;
      setError(code === "cancelled" ? null : socialErrorText(code, p));
    } finally {
      setBusy(null);
    }
  }

  return (
    <div className={styles.group} role="group" aria-label="Sign in with another account">
      {error && (
        <p className={styles.alert} role="alert">
          {error}
        </p>
      )}
      {PROVIDERS.map((p) => (
        <button
          key={p}
          type="button"
          className={`${styles.button} ${styles[p.toLowerCase()]}`}
          onClick={() => go(p)}
          disabled={busy !== null}
          aria-busy={busy === p}
        >
          {/* 로고는 꾸밈: 글자가 이름을 말한다 */}
          <Image src={`/icons/social/${p.toLowerCase()}.svg`} alt="" className={styles.logo} width={18} height={18} unoptimized />
          {busy === p ? `Waiting for ${PROVIDER_NAME[p]}…` : `${verb} with ${PROVIDER_NAME[p]}`}
        </button>
      ))}
    </div>
  );
}
