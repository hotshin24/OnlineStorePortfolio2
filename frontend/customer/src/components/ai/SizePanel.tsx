"use client";

import { useSession } from "@/components/layout/session";
import { FitNotes } from "./FitNotes";
import { SizeCheck } from "./SizeCheck";
import styles from "./Size.module.css";

/** "Find my size" 탭 (사이즈-화면 A, 2026-12-25). 위는 우리 서버의 셈, 아래는 AI의 일반 설명. 아래에는 품번만 넘긴다: 위에 넣은 치수가 지나갈 길을 두지 않는다 */
export function SizePanel({ styleNo, styleNm }: { styleNo?: string; styleNm?: string }) {
  const { status, owner } = useSession();
  if (!styleNo) return <p>Open a product and choose Find my size.</p>;
  return (
    <div className={styles.panel}>
      {/* 상품이나 회원이 바뀌면 넣은 치수를 버린다 */}
      <SizeCheck key={`${styleNo}.${status}.${owner ?? ""}`} styleNo={styleNo} styleNm={styleNm} />
      <FitNotes key={`notes.${styleNo}`} styleNo={styleNo} />
    </div>
  );
}
