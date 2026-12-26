"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";

// 이야기를 열어 둔 채 한참 뒤에 돌아오면 서버에 다시 묻는다: 그사이 게시가 끝났으면 404, 판매가 멈춘 상품은 점과 카드가 사라진다 (승인 조건 14)
export function StoryFresh({ after = 60_000 }: { after?: number }) {
  const router = useRouter();
  useEffect(() => {
    let read = Date.now();
    const back = () => {
      if (document.hidden || Date.now() - read < after) return;
      read = Date.now();
      router.refresh();
    };
    document.addEventListener("visibilitychange", back);
    window.addEventListener("pageshow", back);
    return () => {
      document.removeEventListener("visibilitychange", back);
      window.removeEventListener("pageshow", back);
    };
  }, [router, after]);
  return null;
}
