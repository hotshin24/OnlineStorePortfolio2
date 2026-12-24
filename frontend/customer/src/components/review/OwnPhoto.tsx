"use client";

import { useEffect, useState } from "react";
import { getMyPhoto } from "@/lib/reviews";

// 내 상품평의 사진. 숨긴 사진도 토큰으로 받아 blob: 주소로 보이고, 화면을 떠나면 주소를 지운다.
export function useOwnPhotos(reviewId: number, ids: number[]): Record<number, string> {
  const [urls, setUrls] = useState<Record<number, string>>({});
  const key = ids.join(",");
  useEffect(() => {
    let on = true;
    const made: string[] = [];
    for (const id of key ? key.split(",").map(Number) : [])
      getMyPhoto(reviewId, id)
        .then((b) => {
          if (!on) return;
          const url = URL.createObjectURL(b);
          made.push(url);
          setUrls((u) => ({ ...u, [id]: url }));
        })
        .catch(() => {}); // 못 읽으면 빈 자리
    return () => {
      on = false;
      made.forEach((u) => URL.revokeObjectURL(u));
    };
  }, [reviewId, key]);
  return urls;
}
