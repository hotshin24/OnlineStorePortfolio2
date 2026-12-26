"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { REVIEWS_ENABLED } from "@/config/reviews";
import { getWritable, type WritablePage } from "@/lib/reviews";
import account from "@/components/account/Account.module.css";

// 주문 상세의 [Write a review] (R6). 쓸 수 있는지는 서버가 정한다. 읽지 못하면 단추만 없다.
export function useOrderReviews(orderNo: string): WritablePage | null {
  const [page, setPage] = useState<WritablePage | null>(null);
  useEffect(() => {
    if (!REVIEWS_ENABLED) return;
    let on = true;
    getWritable({ orderNo })
      .then((p) => on && setPage(p))
      .catch(() => {});
    return () => {
      on = false;
    };
  }, [orderNo]);
  return page;
}

export function OrderItemReview({ page, orderNo, orderItemNo, name }: { page: WritablePage | null; orderNo: string; orderItemNo: string; name: string }) {
  const can = page?.items.some((w) => w.orderNo === orderNo && w.orderItemNo === orderItemNo);
  const did = page?.written?.some((w) => w.orderItemNo === orderItemNo);
  if (!can && !did) return null;
  return (
    <dd>
      <Link
        className={account.itemButton}
        href={can ? `/account/reviews/new?order=${encodeURIComponent(orderNo)}&item=${encodeURIComponent(orderItemNo)}` : "/account/reviews?tab=reviewed"}
        aria-label={can ? `Write a review for ${name}` : `View your review of ${name}`}
      >
        {can ? "Write a review" : "View your review"}
      </Link>
    </dd>
  );
}
