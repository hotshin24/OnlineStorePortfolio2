"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { RECENT_ON_DETAIL } from "@/config/recent";
import { channelFromUserAgent } from "@/lib/channel";
import type { FeaturedCard } from "@/lib/displayTypes";
import { clearRecent, forgetSeen, useRecent, useRemember, type Seen } from "@/lib/recent";
import form from "@/components/ui/Form.module.css";
import { Loading } from "@/components/ui/Loading";
import listing from "@/app/category/[[...path]]/page.module.css";
import detail from "@/app/products/[styleNo]/page.module.css";
import { ProductCard } from "./ProductCard";
import { ProductRail } from "./ProductRail";
import styles from "./RecentlyViewed.module.css";

// 최근 본 상품 (R1, IM-1577 B): 상품 상세 아래 한 줄(12개)과 /recent(30개). 목록은 이 브라우저에만 있고, 카드(지금 가격과 품절)만 서버에서 읽는다.
// 보이지 않게 된 상품은 서버가 빼고 준다.
function useCards(seen: Seen[] | null) {
  const key = seen?.map((s) => `${s.styleNo}:${s.colorCd ?? ""}`).join(",") ?? "";
  const [got, setGot] = useState<{ key: string; cards: FeaturedCard[] | "failed" } | null>(null);
  const [tries, setTries] = useState(0);
  useEffect(() => {
    if (!key) return;
    let on = true;
    fetch(`/api/products/cards?items=${encodeURIComponent(key)}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } })
      .then((r) => (r.ok ? (r.json() as Promise<FeaturedCard[]>) : Promise.reject(new Error(String(r.status)))))
      .then((cards) => on && setGot({ key, cards }))
      .catch(() => on && setGot({ key, cards: "failed" }));
    return () => {
      on = false;
    };
  }, [key, tries]);
  const has = new Set(seen?.map((s) => s.styleNo));
  // 하나를 지운 뒤 다시 읽는 동안에도 나머지는 그대로 보인다. 다른 사람의 목록이면 품번이 겹치지 않는 한 보이지 않는다
  const cards: FeaturedCard[] | "failed" | null = !seen ? null : seen.length === 0 ? [] : got === null ? null : got.cards === "failed" ? "failed" : got.cards.filter((c) => has.has(c.styleNo!));
  return { cards, retry: () => setTries(tries + 1) };
}

export function RecentRail({ styleNo, colorCd }: { styleNo: string; colorCd: string | null }) {
  useRemember(styleNo, colorCd);
  const seen = useRecent();
  const others = seen?.filter((s) => s.styleNo !== styleNo).slice(0, RECENT_ON_DETAIL) ?? null;
  const { cards } = useCards(others);
  if (!cards || cards === "failed" || cards.length === 0) return null; // 곁들이는 줄이라 읽지 못하면 없는 채로
  return (
    <section className={`container ${styles.recent}`} aria-labelledby="recent-title">
      <h2 id="recent-title" className={detail.relatedTitle}>
        Recently viewed
      </h2>
      <ProductRail products={cards} label="Recently viewed" />
      <p className={styles.actions}>
        <Link href="/recent">View all</Link>
        <button type="button" className={form.textLink} onClick={clearRecent}>
          Clear all<span className={form.srOnly}> recently viewed items</span>
        </button>
      </p>
    </section>
  );
}

export function RecentPage() {
  const seen = useRecent();
  const { cards, retry } = useCards(seen);
  const [message, setMessage] = useState("");
  const title = useRef<HTMLHeadingElement>(null);
  const done = (text: string) => {
    setMessage(text);
    title.current?.focus(); // 누른 단추가 사라지므로
  };
  return (
    <>
      <header className={listing.head}>
        <h1 ref={title} tabIndex={-1} className={listing.title}>
          Recently viewed
        </h1>
        <p className={listing.lead}>Up to 30 items, kept only in this browser. Signing out clears them.</p>
      </header>
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>
      {cards === null ? (
        <Loading />
      ) : cards === "failed" ? (
        <p className={form.alert} role="alert">
          These items couldn&apos;t be loaded.{" "}
          <button type="button" className={form.textLink} onClick={retry}>
            Try again
          </button>
        </p>
      ) : cards.length === 0 ? (
        <div className={listing.empty}>
          <p>You haven&apos;t viewed anything yet.</p>
          <Link href="/category?sort=NEW">Shop new in</Link>
        </div>
      ) : (
        <>
          <p className={styles.actions}>
            <button type="button" className={form.textLink} onClick={() => (clearRecent(), done("All recently viewed items were removed."))}>
              Clear all
            </button>
          </p>
          <h2 className={form.srOnly}>Products</h2>
          <ul className={detail.relatedGrid}>
            {cards.map((p) => (
              <li key={p.styleNo}>
                <ProductCard product={p} firstColorId={p.featuredStyleColorId} />
                <button type="button" className={`${form.textLink} ${styles.remove}`} onClick={() => (forgetSeen(p.styleNo!), done(`${p.styleNm} was removed.`))}>
                  Remove<span className={form.srOnly}> {p.styleNm}</span>
                </button>
              </li>
            ))}
          </ul>
        </>
      )}
    </>
  );
}
