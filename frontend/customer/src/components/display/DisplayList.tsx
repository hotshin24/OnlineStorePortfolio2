"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { NOTICE_TYPE } from "@/config/display";
import { STORY_TYPE } from "@/config/stories";
import { channelFromUserAgent } from "@/lib/channel";
import { day } from "@/lib/day";
import { period, type DisplayPage, type Exhibition, type Notice, type Story, type StoryPage } from "@/lib/displayTypes";
import more from "@/components/listing/ProductGrid.module.css";
import { DisplayImage } from "./DisplayImage";
import styles from "./Display.module.css";

// 기획전 목록(E1), 공지 목록(N1), 이야기 목록(S1). 첫 쪽은 서버가 그리고 "Load more"만 브라우저가 읽는다. 순서는 서버가 준 그대로다.
type Props = { kind: "exhibition"; first: DisplayPage<Exhibition> } | { kind: "notice"; first: DisplayPage<Notice> } | { kind: "story"; first: StoryPage; type: string | null };
type Item = Exhibition | Notice | Story;
const idOf = (x: Item) => ("exhibitionNo" in x ? x.exhibitionNo : "contentNo" in x ? x.contentNo : String(x.noticeId));

export function DisplayList(props: Props) {
  const { kind, first } = props;
  const path = props.kind === "story" ? `stories?size=12${props.type ? `&type=${props.type}` : ""}` : kind === "notice" ? "notices?size=20" : "exhibitions?size=12";
  const [items, setItems] = useState<Item[]>(first.items);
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
      const res = await fetch(`/api/${path}&cursor=${encodeURIComponent(cursor)}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
      if (!res.ok) throw new Error(String(res.status));
      const page = (await res.json()) as DisplayPage<Item>;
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
      <ul ref={list} className={kind === "notice" ? styles.notices : kind === "story" ? styles.stories : styles.exhibitions}>
        {items.map((x) => (
          <li key={idOf(x)}>{"exhibitionNo" in x ? <ExhibitionRow e={x} /> : "contentNo" in x ? <StoryRow s={x} /> : <NoticeRow n={x} />}</li>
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

/** level: 메인에서는 구역 제목 아래라 h3 */
export function ExhibitionRow({ e, level = 2 }: { e: Exhibition; level?: 2 | 3 }) {
  const Heading = `h${level}` as const;
  const href = `/exhibition/${e.exhibitionNo}`;
  return (
    <article>
      {(e.pcImageUrl || e.mobileImageUrl) && (
        <Link href={href} className={styles.media} tabIndex={-1} aria-hidden="true">
          <DisplayImage image={e} />
        </Link>
      )}
      <Heading className={styles.name}>
        <Link href={href}>{e.name}</Link>
      </Heading>
      {e.summary && <p className={styles.lead}>{e.summary}</p>}
      <p className={styles.sub}>{period(e)}</p>
    </article>
  );
}

function StoryRow({ s }: { s: Story }) {
  const href = `/stories/${s.contentNo}`;
  return (
    <article>
      <Link href={href} className={`${styles.media} ${styles.storyMedia}`} tabIndex={-1} aria-hidden="true">
        {s.imageUrl && <DisplayImage image={{ pcImageUrl: null, mobileImageUrl: s.imageUrl }} />}
      </Link>
      <p className={styles.sub}>
        {STORY_TYPE[s.type]?.one ?? "Story"}
        {s.disclosure && ` · ${s.disclosure}`}
      </p>
      <h2 className={styles.name}>
        <Link href={href}>{s.title}</Link>
      </h2>
      {s.summary && <p className={styles.lead}>{s.summary}</p>}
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
