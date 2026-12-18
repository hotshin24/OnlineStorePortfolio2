"use client";

import { useEffect } from "react";
import { usePathname, useSearchParams } from "next/navigation";
import { capture } from "@/lib/attribution";

// 가입 유입 경로 수집 (새, 고객 13 IM-768 A): 화면 없이 쪽 주소가 바뀔 때마다 UTM·유입 주소를 저장소에 적는다. useSearchParams라 layout에서 Suspense 안에 둔다.
export function AttributionCapture() {
  const pathname = usePathname();
  const search = useSearchParams();
  useEffect(() => {
    capture(new URLSearchParams(search.toString()), document.referrer, window.location.origin);
  }, [pathname, search]);
  return null;
}
