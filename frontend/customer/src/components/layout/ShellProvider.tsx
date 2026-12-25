"use client";

import type { AiTab } from "@/lib/ai";
import { createContext, useCallback, useContext, useState, type ReactNode } from "react";

// 화면 껍데기 상태: 모바일 메뉴, 장바구니 서랍, 로그인·가입 팝업 (공통 레이아웃 태그 트리, 구현 IM-467 A)
export type AuthPopup = { mode: "login" | "join"; next: string | null; social?: boolean } | null;
type Shell = {
  menuOpen: boolean;
  setMenuOpen: (open: boolean) => void;
  bagOpen: boolean;
  setBagOpen: (open: boolean) => void;
  /** 로그인·가입 팝업. next가 있으면 성공 뒤 그 주소로, 없으면 보던 쪽에 그대로 */
  auth: AuthPopup;
  /** social: 소셜 로그인에서 가입이 필요해 연 가입 팝업 (고객 15, 구현 IM-931 A) */
  openAuth: (mode: "login" | "join", next?: string | null, social?: boolean) => void;
  closeAuth: () => void;
  /** AI 도우미 서랍 (IM-1001 A). styleNo: 상품 상세에서 연 사이즈 도우미의 상품 */
  ai: { tab: AiTab; styleNo?: string; styleNm?: string; /** 사진 고르기부터 연다 */ photo?: boolean } | null;
  openAi: (tab: AiTab, styleNo?: string, styleNm?: string, photo?: boolean) => void;
  closeAi: () => void;
};

const ShellContext = createContext<Shell | null>(null);

export function ShellProvider({ children }: { children: ReactNode }) {
  const [menuOpen, setMenuOpen] = useState(false);
  const [bagOpen, setBagOpen] = useState(false);
  const [auth, setAuth] = useState<AuthPopup>(null);
  const [ai, setAi] = useState<Shell["ai"]>(null);
  // 함수는 그릴 때마다 새로 만들지 않는다: 효과의 의존 값으로 쓰는 쪽(내 계정 틀이 로그아웃이면 팝업을 엶)이 끝없이 다시 돌지 않게
  const openAuth = useCallback((mode: "login" | "join", next: string | null = null, social = false) => {
    setMenuOpen(false);
    setBagOpen(false);
    setAi(null);
    setAuth({ mode, next, social });
  }, []);
  const openAi = useCallback((tab: AiTab, styleNo?: string, styleNm?: string, photo?: boolean) => setAi({ tab, styleNo, styleNm, photo }), []);
  const closeAi = useCallback(() => setAi(null), []);
  const closeAuth = useCallback(() => setAuth(null), []);
  return (
    <ShellContext
      value={{
        menuOpen,
        setMenuOpen,
        bagOpen,
        setBagOpen,
        auth,
        openAuth,
        closeAuth,
        ai,
        openAi,
        closeAi,
      }}
    >
      {children}
    </ShellContext>
  );
}

export function useShell(): Shell {
  const s = useContext(ShellContext);
  if (!s) throw new Error("ShellProvider가 없습니다");
  return s;
}
