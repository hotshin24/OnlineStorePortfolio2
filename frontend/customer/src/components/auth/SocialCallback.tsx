"use client";

import Link from "next/link";
import { afterSignIn } from "@/lib/paying";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { deviceIdentifier, safeNext, type ApiError } from "@/lib/auth";
import { socialCallback, socialErrorText, type SocialReturn } from "@/lib/social";
import { inSocialWindow } from "@/lib/socialWindow";
import { signedIn } from "@/components/layout/session";
import { Loading } from "@/components/ui/Loading";
import styles from "./Auth.module.css";

// 고객 15 소셜 돌아옴 (구현 IM-925 A~IM-928 A, IM-931 A).
// 작은 창 안이면(원래 쪽이 연 창) 돌아온 값을 원래 쪽에 넘기고 창을 닫는다. 처리는 원래 쪽이 한다.
// 쪽 이동으로 왔으면(작은 창이 막힘) 여기서 처리: 로그인됨 → next, 가입 필요 → /join?social=1,
// 연결됨 → 내 계정, 탈퇴 전 재확인 → 탈퇴 쪽. 코드는 한 번만 쓸 수 있어 두 번 부르지 않는다(개발 모드 이중 실행 막음).
export function SocialCallback() {
  const params = useSearchParams();
  const router = useRouter();
  const started = useRef(false);
  const missing = !!params.get("error") || !params.get("code") || !params.get("state");
  const [failed, setFailed] = useState<string | null>(null);
  const [handedOver, setHandedOver] = useState(false);
  const error = missing ? "cancelled" : failed;

  useEffect(() => {
    if (started.current) return;
    started.current = true;
    const provider = params.get("provider") ?? "";
    const code = params.get("code");
    const state = params.get("state");
    const opener = window.opener as Window | null;
    if (opener && inSocialWindow()) {
      const msg: SocialReturn = { type: "monowave-social", provider, code, state, error: params.get("error") };
      opener.postMessage(msg, window.location.origin);
      window.setTimeout(() => {
        window.close();
        setHandedOver(true); // 창이 닫히지 않는 브라우저용 안내
      }, 150);
      return;
    }
    if (params.get("error") || !code || !state) return;
    socialCallback(provider, code, state, deviceIdentifier())
      .then((r) => {
        const next = r.next ? safeNext(r.next) : null;
        if (r.result === "SIGNED_IN" && r.accessToken) {
          signedIn(r.accessToken, r.identityReverificationRequired);
          router.replace(r.identityReverificationRequired ? "/account" : (afterSignIn(next) ?? "/"));
        } else if (r.result === "SIGNUP_REQUIRED") {
          router.replace(`/join?social=1${next ? `&next=${encodeURIComponent(next)}` : ""}`);
        } else if (r.result === "LINKED") {
          router.replace(`/account?linked=${r.provider}#sign-in-methods`);
        } else {
          router.replace("/account/delete?reauth=1");
        }
      })
      .catch((e) => setFailed((e as ApiError).code ?? "other"));
  }, [params, router]);

  if (handedOver) return <p className={styles.lead}>You can close this window.</p>;
  if (!error) return <Loading label="Signing you in…" />;
  const provider = params.get("provider") ?? "";
  return (
    <div className={styles.notice} role="alert">
      <strong>{error === "cancelled" ? "Sign-in was cancelled" : "We couldn't finish signing you in"}</strong>
      {socialErrorText(error, provider)}
      <div className={styles.actions}>
        <Link href="/login" className={`${styles.btnForm} ${styles.ready}`}>
          Back to sign in
        </Link>
        <Link href="/" className={styles.btnForm}>
          Continue shopping
        </Link>
      </div>
    </div>
  );
}
