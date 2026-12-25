"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { NOTICE_TYPE } from "@/config/display";
import { channelFromUserAgent } from "@/lib/channel";
import { day } from "@/lib/day";
import { period, type DisplayPage, type Exhibition, type Notice } from "@/lib/displayTypes";
import more from "@/components/listing/ProductGrid.module.css";
import { DisplayImage } from "./DisplayImage";
import styles from "./Display.module.css";

// 기획전 목록(E1)과 공지 목록(N1). 첫 쪽은 서버가 그리고 "Load more"만 브라우저가 읽는다. 순서는 서버가 준 그대로다.
type Props = { kind: "exhibition"; first: DisplayPage<Exhibition> } | { kind: "notice"; first: DisplayPage<Notice> };
const idOf = (x: Exhibition | Notice) => ("exhibitionNo" in x ? x.exhibitionNo : String(x.noticeId));

export function DisplayList({ kind, first }: Props) {
  const [items, setItems] = useState<(Exhibition | Notice)[]>(first.items);
  const [cursor, setCursor] = useState(first.nextCursor);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const list = useRef<HTMLUListElement>(null);
  const focusAt = useRef<number | null>(null);

  useEffect(() => {
    if (focusAt.current === null) return;
    list.current?.children[focusAt.current]?.querySelector<HTMLAnchorElement>("h2 a")?.focus();
    focusAt.current = null;
  }, [items]);

  async function next() {
    if (busy || !cursor) return;
    setBusy(true);
    setError(false);
    try {
      const res = await fetch(`/api/${kind}s?size=${kind === "notice" ? 20 : 12}&cursor=${encodeURIComponent(cursor)}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
      if (!res.ok) throw new Error(String(res.status));
      const page = (await res.json()) as DisplayPage<Exhibition | Notice>;
      const seen = new Set(items.map(idOf));
      const added = page.items.filter((x) => !seen.has(idOf(x)));
      if (added.length) focusAt.current = items.length;
      setItems([...items, ...added]);
      setCursor(page.nextCursor);
    } catch {
      setError(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <ul ref={list} className={kind === "notice" ? styles.notices : styles.exhibitions}>
        {items.map((x) => (
          <li key={idOf(x)}>{"exhibitionNo" in x ? <ExhibitionRow e={x} /> : <NoticeRow n={x} />}</li>
        ))}
      </ul>
      {(cursor || error) && (
        <div className={more.more}>
          {cursor && (
            <button type="button" className={more.button} onClick={next} disabled={busy} aria-busy={busy}>
              {busy ? "Loading…" : "Load more"}
            </button>
          )}
          {error && (
            <p className={more.error} role="alert">
              We couldn&apos;t load more. Please try again.
            </p>
          )}
        </div>
      )}
    </>
  );
}

function ExhibitionRow({ e }: { e: Exhibition }) {
  const href = `/exhibition/${e.exhibitionNo}`;
  return (
    <article>
      {(e.pcImageUrl || e.mobileImageUrl) && (
        <Link href={href} className={styles.media} tabIndex={-1} aria-hidden="true">
          <DisplayImage image={e} />
        </Link>
      )}
      <h2 className={styles.name}>
        <Link href={href}>{e.name}</Link>
      </h2>
      {e.summary && <p className={styles.lead}>{e.summary}</p>}
      <p className={styles.sub}>{period(e)}</p>
    </article>
  );
}

function NoticeRow({ n }: { n: Notice }) {
  return (
    <>
      <p className={styles.sub}>
        {n.topFixed && "Important · "}
        {NOTICE_TYPE[n.type] ?? "Notice"}
      </p>
      <h2>
        <Link href={`/notices/${n.noticeId}`}>{n.title}</Link>
      </h2>
      <time className={styles.sub} dateTime={n.postedAt.slice(0, 10)}>
        {day(n.postedAt)}
      </time>
    </>
  );
}
