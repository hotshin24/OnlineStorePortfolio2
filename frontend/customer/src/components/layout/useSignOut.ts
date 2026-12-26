"use client";

import { useCallback } from "react";
import { logout } from "@/lib/auth";
import { clearAiStorage } from "@/lib/aiRun";
import { clearRecent } from "@/lib/recent";
import { clearWords } from "@/lib/search";
import { clearBag } from "./bag";
import { signedOut } from "./session";

/**
 * 로그아웃 (구현 IM-466 A): 로그아웃 API → 로그인 상태 비움 → 장바구니 비움(주문 OC-368 A) → 메인으로. 헤더와 내 계정 메뉴가 함께 쓴다.
 * 앱 안에서 옮겨 가지 않고 사이트를 새로 연다: 앱이 기억하던 쪽까지 함께 버린다 (STB-118).
 */
export function useSignOut(): () => Promise<void> {
  return useCallback(async () => {
    try {
      await logout();
    } catch {
      // 이미 끝난 토큰이어도 화면은 로그아웃
    }
    clearBag();
    clearAiStorage();
    clearRecent();
    clearWords();
    signedOut();
    window.location.assign("/");
  }, []);
}
