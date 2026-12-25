"use client";

import { useEffect, useState } from "react";
import { getMyPhoto } from "@/lib/reviews";

type Load = (owner: string | number, id: number) => Promise<Blob>;
const reviewPhoto: Load = (reviewId, id) => getMyPhoto(Number(reviewId), id);

// 본인만 보는 사진(내 상품평, 내 문의). 토큰으로 받아 blob: 주소로 보이고, 화면을 떠나면 주소를 지운다. load는 모듈에 있는 함수를 넘긴다.
export function useOwnPhotos(owner: string | number, ids: number[], load: Load = reviewPhoto): Record<number, string> {
  const [urls, setUrls] = useState<Record<number, string>>({});
  const key = ids.join(",");
  useEffect(() => {
    let on = true;
    const made: string[] = [];
    for (const id of key ? key.split(",").map(Number) : [])
      load(owner, id)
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
  }, [owner, key, load]);
  return urls;
}
