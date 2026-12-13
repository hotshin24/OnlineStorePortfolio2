"use client";

import { useSearchParams } from "next/navigation";
import { safeNext } from "@/lib/auth";
import { JoinForm } from "./JoinForm";
import { LoginForm } from "./LoginForm";

// /login·/join 주소로 바로 들어왔을 때 (메일 링크, 새로 고침, 직접 입력): 팝업과 같은 폼을 쪽으로 그린다 (구현 IM-467 A).
export function AuthPageForm({ mode }: { mode: "login" | "join" }) {
  const raw = useSearchParams().get("next");
  const next = raw ? safeNext(raw) : null;
  return mode === "join" ? <JoinForm next={next} /> : <LoginForm next={next} />;
}
