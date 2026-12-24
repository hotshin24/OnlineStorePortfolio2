"use client";

import Image from "next/image";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { mediaSrc } from "@/config/site";
import {
  day, deleteReview, detailLines, FITS, getMyReviews, getWritable, hiddenReason, objectTo, reviewErrorText, setPhotoConsent,
  type MyPhoto, type MyReview, type MyReviewPage, type Objection, type ReviewError, type Writable, type WritablePage,
} from "@/lib/reviews";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Loading } from "@/components/ui/Loading";
import { StarRating } from "@/components/ui/StarRating";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { useOwnPhotos } from "./OwnPhoto";
import { Body } from "./ReviewItem";
import styles from "./Reviews.module.css";

// 내 상품평 (R3, IM-1352 A): 쓸 것과 쓴 것. 고치기만 기간이 있고, 지우기·이의·사진 활용 동의 끄기는 언제나 된다 (07:35 조건 1).

const SAVED: Record<string, string> = {
  posted: "Your review is posted. The overall rating updates within about 10 minutes.",
  updated: "Your changes are saved. The overall rating updates within about 10 minutes.",
  hidden: "Your review was saved, but it isn't visible. It looks like it contains personal information. You can ask us to check it, or delete it.",
};

type Page<T> = { items: T[]; nextCursor: string | null; totalCount?: number };
type Asking = { review: MyReview; photo: MyPhoto | null } | null;

/** 커서 목록: 처음 읽기, 더 읽기(겹치는 것은 뺌), 다시 읽기 */
function useList<T>(load: (cursor: string | null) => Promise<Page<T>>, id: (t: T) => string) {
  const [page, setPage] = useState<Page<T> | null>(null);
  const [state, setState] = useState<"idle" | "busy" | "error" | "moreError">("idle");
  const [tries, setTries] = useState(0);
  const fn = useRef({ load, id });
  useEffect(() => {
    let on = true;
    fn.current
      .load(null)
      .then((p) => on && (setPage(p), setState("idle")))
      .catch(() => on && setState("error"));
    return () => {
      on = false;
    };
  }, [tries]);
  return {
    page,
    state,
    setPage,
    retry: () => (setState("idle"), setTries(tries + 1)),
    more: async () => {
      if (!page?.nextCursor || state === "busy") return;
      setState("busy");
      try {
        const next = await fn.current.load(page.nextCursor);
        setPage((p) => {
          const seen = new Set(p?.items.map(fn.current.id));
          return { totalCount: p?.totalCount, nextCursor: next.nextCursor, items: [...(p?.items ?? []), ...next.items.filter((t) => !seen.has(fn.current.id(t)))] };
        });
        setState("idle");
      } catch {
        setState("moreError");
      }
    },
  };
}

export function MyReviews({ tab: first, saved }: { tab: string; saved: string | null }) {
  const [tab, setTab] = useState(first);
  const todo = useList<Writable>((cursor) => getWritable({ cursor }) as Promise<WritablePage>, (w) => `${w.orderNo}/${w.orderItemNo}`);
  const done = useList<MyReview>((cursor) => getMyReviews(cursor) as Promise<MyReviewPage>, (r) => String(r.reviewId));
  const [message, setMessage] = useState(saved ? (SAVED[saved] ?? "") : "");
  const [asking, setAsking] = useState<Asking>(null);
  const [content, setContent] = useState("");
  const [deleting, setDeleting] = useState<MyReview | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const replace = (r: MyReview) => done.setPage((p) => p && { ...p, items: p.items.map((x) => (x.reviewId === r.reviewId ? r : x)) });
  const label = (text: string, n?: number) => (n == null ? text : `${text} (${n})`);

  async function run(work: () => Promise<void>) {
    setBusy(true);
    setError(null);
    try {
      await work();
      return true;
    } catch (e) {
      setError(reviewErrorText(e as ReviewError));
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    const r = deleting!;
    const ok = await run(async () => {
      await deleteReview(r.reviewId).catch((e: ReviewError) => {
        if (e.status !== 404) throw e; // 이미 지워졌으면 목록에서만 뺀다
      });
      done.setPage((p) => p && { ...p, totalCount: p.totalCount == null ? undefined : p.totalCount - 1, items: p.items.filter((x) => x.reviewId !== r.reviewId) });
    });
    if (ok) {
      setDeleting(null);
      setMessage("Your review is deleted.");
    }
  }

  async function send() {
    if (!content.trim()) return setError("Tell us why it should be shown.");
    const { review, photo } = asking!;
    if (await run(async () => replace(await objectTo(review.reviewId, photo?.mediaId ?? null, content.trim())))) {
      setAsking(null);
      setMessage("Thanks. We'll review it and show the result here.");
    }
  }

  return (
    <>
      <h1 className={account.title}>
        <strong>My Reviews</strong>
      </h1>
      <p className={message ? form.notice : styles.hidden} role="status">
        {message}
      </p>
      <Tabs
        label="My Reviews"
        idPrefix="rv"
        value={tab}
        onChange={(t) => {
          setTab(t);
          window.history.replaceState(null, "", `?tab=${t}`);
        }}
        tabs={[
          { id: "todo", label: label("To review", todo.page?.totalCount) },
          { id: "reviewed", label: label("Reviewed", done.page?.totalCount) },
        ]}
      />

      <TabPanel id="todo" idPrefix="rv" active={tab === "todo"}>
        <List list={todo} empty="Nothing to review right now. You can review items after they are delivered.">
          {todo.page?.items.map((w) => (
            <li key={`${w.orderNo}/${w.orderItemNo}`} className={styles.item}>
              <Thumb url={w.imageUrl} />
              <div>
                <p className={styles.name}>{w.productName}</p>
                <p className={styles.sub}>
                  {w.colorName} / {w.sizeName}
                </p>
                <p className={styles.sub}>
                  {w.deliveredAt && <>Delivered {day(w.deliveredAt)} · </>}Review by {day(w.writableUntil)}
                </p>
                <Link href={`/account/reviews/new?order=${encodeURIComponent(w.orderNo)}&item=${encodeURIComponent(w.orderItemNo)}`} className={styles.write} aria-label={`Write a review for ${w.productName}`}>
                  Write a review
                </Link>
              </div>
            </li>
          ))}
        </List>
      </TabPanel>

      <TabPanel id="reviewed" idPrefix="rv" active={tab === "reviewed"}>
        <List list={done} empty="You haven't written any reviews yet.">
          {done.page?.items.map((r) => (
            <li key={r.reviewId}>
              <Mine
                r={r}
                onChanged={replace}
                onDelete={() => (setError(null), setDeleting(r))}
                onAsk={(photo) => (setError(null), setContent(""), setAsking({ review: r, photo }))}
              />
            </li>
          ))}
        </List>
      </TabPanel>

      <ConfirmDialog open={deleting !== null} title="Delete this review?" confirmLabel="Delete" busy={busy} error={error} onConfirm={remove} onClose={() => setDeleting(null)}>
        <p>You can&apos;t write another review for the same item.</p>
      </ConfirmDialog>
      <ConfirmDialog open={asking !== null} title={asking?.photo ? "Ask for a review of this photo" : "Ask for a review"} confirmLabel="Send" busy={busy} error={error} onConfirm={send} onClose={() => setAsking(null)}>
        {asking && (
          <>
            {asking.photo && <OnePhoto reviewId={asking.review.reviewId} mediaId={asking.photo.mediaId} />}
            <label className={styles.label} htmlFor="appeal">
              Why should this {asking.photo ? "photo" : "review"} be shown?
            </label>
            <textarea id="appeal" className={account.textarea} maxLength={334} value={content} onChange={(e) => setContent(e.target.value)} />
            <p className={styles.sub}>You can ask once.</p>
          </>
        )}
      </ConfirmDialog>
    </>
  );
}

function List<T>({ list, empty, children }: { list: ReturnType<typeof useList<T>>; empty: string; children: React.ReactNode }) {
  if (!list.page)
    return list.state === "error" ? (
      <p className={form.alert} role="alert">
        Your reviews couldn&apos;t be loaded.{" "}
        <button type="button" className={form.textLink} onClick={list.retry}>
          Try again
        </button>
      </p>
    ) : (
      <Loading />
    );
  return (
    <>
      {list.page.items.length === 0 ? <p className={account.empty}>{empty}</p> : <ul className={styles.list}>{children}</ul>}
      {list.state === "moreError" && (
        <p className={form.alert} role="alert">
          More couldn&apos;t be loaded. Please try again.
        </p>
      )}
      {list.page.nextCursor && (
        <button type="button" className={account.btnLineFull} onClick={list.more} disabled={list.state === "busy"}>
          {list.state === "busy" ? "Loading…" : "Load more"}
        </button>
      )}
    </>
  );
}

function Thumb({ url }: { url?: string | null }) {
  return <div className={styles.thumb}>{url && <Image src={mediaSrc(url)!} alt="" fill sizes="80px" />}</div>;
}

function OnePhoto({ reviewId, mediaId }: { reviewId: number; mediaId: number }) {
  const urls = useOwnPhotos(reviewId, [mediaId]);
  // eslint-disable-next-line @next/next/no-img-element -- 토큰으로 받은 blob: 주소
  return <div className={styles.photo}>{urls[mediaId] && <img src={urls[mediaId]} alt="The hidden photo" />}</div>;
}

/** 이의의 진행과 결과 한 줄 */
function Appeal({ o }: { o?: Objection }) {
  if (!o?.at) return null;
  return (
    <p className={styles.sub}>
      {o.result === null ? `Under review since ${day(o.at)}` : o.result === "ACCEPTED" ? "Restored" : `Not restored${o.resultReason ? `: ${o.resultReason}` : ""}`}
    </p>
  );
}

function Mine({ r, onChanged, onDelete, onAsk }: { r: MyReview; onChanged: (r: MyReview) => void; onDelete: () => void; onAsk: (photo: MyPhoto | null) => void }) {
  const urls = useOwnPhotos(r.reviewId, r.photos.map((p) => p.mediaId));
  const [saving, setSaving] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const hidden = r.status === "HIDDEN";
  const gone = r.status === "DELETED_BY_ADMIN";
  const fit = FITS.find((f) => f.value === r.sizeFeedback);

  async function consent(p: MyPhoto, on: boolean) {
    setSaving(p.mediaId);
    setError(null);
    try {
      onChanged(await setPhotoConsent(r.reviewId, p.mediaId, on));
    } catch (e) {
      setError(reviewErrorText(e as ReviewError));
    } finally {
      setSaving(null);
    }
  }

  return (
    <article className={styles.item} aria-labelledby={`my-${r.reviewId}`}>
      <Thumb url={r.imageUrl} />
      <div className={styles.mine}>
        <h2 id={`my-${r.reviewId}`} className={styles.name}>
          <Link href={`/products/${encodeURIComponent(r.styleNo)}`}>{r.productName}</Link>
        </h2>
        <p className={styles.sub}>
          {r.colorName} / {r.sizeName}
        </p>
        <p className={styles.sub}>
          <StarRating value={r.rating} />
          <span className={styles.srOnly}>{r.rating} out of 5</span> {day(r.createdAt)}
          {r.editedAt && " · Edited"}
        </p>
        <p className={styles.state}>{hidden ? `Hidden: ${hiddenReason(r.hiddenReason)}` : gone ? `Removed: ${hiddenReason(r.hiddenReason)}` : "Posted"}</p>
        <Appeal o={r.objection} />
        {fit && <p className={styles.sub}>Fit: {fit.label}</p>}
        {detailLines(r.detailRatings).map((d) => (
          <p key={d.label} className={styles.sub}>
            {d.label}: {d.value}
          </p>
        ))}
        <Body text={r.body} />
        {r.photos.length > 0 && (
          <ul className={styles.photos} aria-label="Your photos">
            {r.photos.map((p, i) => (
              <li key={p.mediaId}>
                <div className={styles.photo}>
                  {/* eslint-disable-next-line @next/next/no-img-element -- 토큰으로 받은 blob: 주소 */}
                  {urls[p.mediaId] && <img src={urls[p.mediaId]} alt={`Your photo ${i + 1}`} />}
                </div>
                <div>
                  {p.status === "HIDDEN" ? (
                    <p className={styles.state}>This photo is hidden: {hiddenReason(p.hiddenReason)}</p>
                  ) : p.inspection === "BLOCKED" ? (
                    <p className={styles.state}>We couldn&apos;t use this photo. Please try another one.</p>
                  ) : (
                    p.inspection !== "PASSED" && <p className={styles.state}>Not visible</p>
                  )}
                  <Appeal o={p.objection} />
                  {p.status === "HIDDEN" && p.objection?.allowed && (
                    <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onAsk(p))}>
                      Ask for a review of this photo
                    </button>
                  )}
                  {/* 끄기는 언제나, 켜기는 보이는 사진만 (PM-147 A) */}
                  {!gone && (p.marketingUse || (p.status !== "HIDDEN" && !hidden && r.editable)) && (
                    <label className={form.check}>
                      <input type="checkbox" checked={p.marketingUse} disabled={saving !== null} onChange={(e) => consent(p, e.target.checked)} />
                      <span>
                        Allow MONOWAVE to use this photo<span className={styles.srOnly}> {i + 1}</span>
                      </span>
                    </label>
                  )}
                </div>
              </li>
            ))}
          </ul>
        )}
        {error && (
          <p className={form.alert} role="alert">
            {error}
          </p>
        )}
        {!gone && (
          <div className={styles.buttons}>
            {r.editable && !hidden && (
              <Link href={`/account/reviews/${r.reviewId}/edit`} className={form.textLink}>
                Edit<span className={styles.srOnly}> your review of {r.productName}</span>
              </Link>
            )}
            {hidden && r.objection.allowed && (
              <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onAsk(null))}>
                Ask for a review<span className={styles.srOnly}> of this decision</span>
              </button>
            )}
            <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onDelete())}>
              Delete<span className={styles.srOnly}> your review of {r.productName}</span>
            </button>
          </div>
        )}
      </div>
    </article>
  );
}
