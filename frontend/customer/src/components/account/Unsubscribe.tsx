"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { call, type ReviewError } from "@/lib/reviews";
import button from "@/components/ui/Button.module.css";
import form from "@/components/ui/Form.module.css";
import account from "./Account.module.css";

// 수신거부 (IM-1579 A). 메일 프로그램이 링크를 미리 열어도 거부되지 않게, 단추를 눌러야만 보낸다.
// 토큰은 비밀번호 재설정 링크처럼 읽자마자 주소에서 지우고 어디에도 저장하지 않는다. 회원이 누구인지는 보이지 않는다.
// 이미 거부한 회원도, 두 번 누른 경우도 서버가 204로 답하고 화면은 같은 글이다. 광고 이메일만 끊고 다른 설정은 그대로라고 적는다.
export function Unsubscribe() {
  const [token, setToken] = useState<string | null | undefined>(undefined);
  const [state, setState] = useState<"ask" | "busy" | "done" | "invalid">("ask");
  const [failed, setFailed] = useState(false);
  const taken = useRef(false); // 개발 모드는 효과를 두 번 부른다. 두 번째는 이미 지운 주소라 건너뛴다
  const result = useRef<HTMLParagraphElement>(null);

  useEffect(() => {
    if (taken.current) return;
    taken.current = true;
    const take = () => {
      const m = /(?:^#|&)token=([^&]+)/.exec(location.hash);
      if (location.hash) history.replaceState(null, "", location.pathname);
      setToken(m ? m[1] : null);
      if (!m) setState("invalid");
    };
    take();
  }, []);
  useEffect(() => {
    if (state === "done") result.current?.focus(); // 누른 단추가 사라지므로 결과로 옮긴다
  }, [state]);

  async function send() {
    if (state === "busy") return;
    setState("busy");
    setFailed(false);
    try {
      await call("/api/members/unsubscribe", { method: "POST", body: JSON.stringify({ token }), open: true });
      setToken(null);
      setState("done");
    } catch (e) {
      if ((e as ReviewError).code === "UNSUBSCRIBE_LINK_INVALID") return setState("invalid");
      setFailed(true);
      setState("ask");
    }
  }

  if (token === undefined) return null;
  const preferences = <Link href="/account#preferences">Communication Preferences</Link>;
  if (state === "invalid")
    return (
      <div className={form.alert} role="alert">
        <p>This link has expired or isn&apos;t valid.</p>
        <p>Sign in to change your marketing emails in {preferences}.</p>
      </div>
    );
  if (state === "done")
    return (
      <div className={form.notice}>
        <p ref={result} role="status" tabIndex={-1}>
          <b>You&apos;ve been unsubscribed from marketing emails.</b>
        </p>
        <p>Your other settings haven&apos;t changed. You can change this anytime in {preferences}.</p>
      </div>
    );
  return (
    <>
      <p className={account.text}>You won&apos;t get marketing emails from MONOWAVE, including price drop alerts.</p>
      <p className={account.text}>We&apos;ll still email you about your orders, deliveries, refunds and account security. Your other alerts and personalization settings won&apos;t change.</p>
      {failed && (
        <p className={form.alert} role="alert">
          Something went wrong. Please try again.
        </p>
      )}
      <button type="button" className={`${button.btn} ${button.dark} ${button.full}`} onClick={send} aria-busy={state === "busy"}>
        {state === "busy" ? "Please wait…" : "Unsubscribe"}
      </button>
    </>
  );
}
