"use client";

import Link from "next/link";
import { useEffect } from "react";
import { StatePage } from "@/components/ui/StatePage";
import state from "@/components/ui/StatePage.module.css";

// 고객 12 오류 쪽 (IM-750 B): 쪽의 주인 데이터(상품 상세·목록 첫 쪽)를 읽지 못했거나 그리다 오류가 난 경우.
// 루트 레이아웃 안이라 헤더·푸터는 그대로. Try again은 그 구간을 다시 읽어 그린다(retry).
export default function Error({ error, retry }: { error: unknown; retry: () => void }) {
  useEffect(() => {
    console.error(error);
  }, [error]);

  return (
    <StatePage
      title="Something went wrong"
      text="We couldn't load this page. Please try again in a moment."
      actions={
        <>
          <button type="button" className={state.primary} onClick={() => retry()}>
            Try again
          </button>
          <Link className={state.secondary} href="/">
            Back to Home
          </Link>
        </>
      }
    />
  );
}
