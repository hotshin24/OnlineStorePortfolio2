"use client";

import { createContext, useContext, useState, type ReactNode } from "react";

// 화면 껍데기 상태: 모바일 메뉴와 장바구니 서랍 (공통 레이아웃 태그 트리)
type Shell = {
  menuOpen: boolean;
  setMenuOpen: (open: boolean) => void;
  bagOpen: boolean;
  setBagOpen: (open: boolean) => void;
};

const ShellContext = createContext<Shell | null>(null);

export function ShellProvider({ children }: { children: ReactNode }) {
  const [menuOpen, setMenuOpen] = useState(false);
  const [bagOpen, setBagOpen] = useState(false);
  return (
    <ShellContext value={{ menuOpen, setMenuOpen, bagOpen, setBagOpen }}>
      {children}
    </ShellContext>
  );
}

export function useShell(): Shell {
  const s = useContext(ShellContext);
  if (!s) throw new Error("ShellProvider가 없습니다");
  return s;
}
