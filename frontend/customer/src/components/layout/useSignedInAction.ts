"use client";

import { useEffect, useRef } from "react";
import { useSession } from "./session";
import { useShell } from "./ShellProvider";

/**
 * 로그인해야 하는 단추의 누름 (찜, 상품 알림). 로그아웃이면 로그인 창을 연다: 로그인한 뒤 저절로 하지 않고 다시 누른다.
 * 로그인 여부를 아직 모를 때(쪽이 막 열린 때) 누른 것은 버리지 않고, 알게 되면 이어서 한다.
 */
export function useSignedInAction(run: () => void): () => void {
  const { status } = useSession();
  const { openAuth } = useShell();
  const waiting = useRef(false);
  const press = () => {
    waiting.current = status === "unknown";
    if (status === "signedOut") openAuth("login");
    else if (status === "signedIn") run();
  };
  useEffect(() => {
    if (waiting.current && status !== "unknown") press();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status]);
  return press;
}
