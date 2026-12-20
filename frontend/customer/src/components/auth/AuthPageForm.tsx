"use client";

import { useSearchParams } from "next/navigation";
import { safeNext } from "@/lib/auth";
import { JoinForm } from "./JoinForm";
import { LoginForm } from "./LoginForm";

// /login·/join 주소로 바로 들어왔을 때 (메일 링크, 새로 고침, 직접 입력): 팝업과 같은 폼을 쪽으로 그린다 (구현 IM-467 A).
export function AuthPageForm({ mode }: { mode: "login" | "join" }) {
  const params = useSearchParams();
  const raw = params.get("next");
  const next = raw ? safeNext(raw) : null;
  // ?social=1: 소셜 로그인에서 가입이 필요해 넘어옴 (고객 15, 구현 IM-926 A)
  return mode === "join" ? (
    <JoinForm next={next} social={params.get("social") === "1"} />
  ) : (
    <LoginForm next={next} />
  );
}
