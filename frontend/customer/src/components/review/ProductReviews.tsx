"use client";

import Link from "next/link";
import { useEffect, useMemo, useRef, useState } from "react";
import type { DetailColor } from "@/lib/product";
import { FITS, getReactions, getReviews, getSummary, setHelpful, SORTS, reviewErrorText, type Query, type Reaction, type ReviewError, type ReviewPage, type ReviewRow, type Summary } from "@/lib/reviews";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { StarRating } from "@/components/ui/StarRating";
import form from "@/components/ui/Form.module.css";
import sk from "@/components/ui/Skeleton.module.css";
import { PhotoViewer, type Viewing } from "./PhotoViewer";
import { CancelReportDialog, ReportDialog } from "./ReportDialog";
import { ReviewItem } from "./ReviewItem";
import styles from "./ProductReviews.module.css";

// 상품 상세의 상품평 구역 (R1, IM-1350 A·1354 A). 상품 이야기 다음, You may also like 앞.
// 목록은 모두에게 같은 공개 응답이고, 내가 누른 것(도움돼요·신고)은 로그인했을 때만 따로 읽는다. 여기가 실패해도 상품 구매는 그대로 된다.

const FIRST: Query = { sort: "NEW", colorId: "", sizeCd: "", photoOnly: false };

type Loaded = { key: string; items: ReviewRow[]; cursor: string | null; total: number | null; error?: boolean };

export function ProductReviews({ styleNo, colors }: { styleNo: string; colors: DetailColor[] }) {
  const session = useSession();
  const { openAuth } = useShell();
  const [summary, setSummary] = useState<Summary | null>(null);
  const [q, setQ] = useState<Query>(FIRST);
  const [tries, setTries] = useState(0);
  const [data, setData] = useState<Loaded | null>(null);
  const [more, setMore] = useState<"idle" | "busy" | "error">("idle");
  const [mine, setMine] = useState<Record<number, Reaction>>({});
  const [message, setMessage] = useState("");
  const [busyId, setBusyId] = useState<number | null>(null);
  const [report, setReport] = useState<{ id: number; reply: boolean } | null>(null);
  const [canceling, setCanceling] = useState<{ id: number; reply: boolean } | null>(null);
  const [viewing, setViewing] = useState<Viewing | null>(null);
  const focusId = useRef<number | null>(null);

  const key = `${styleNo}|${JSON.stringify(q)}|${tries}`;
  const latest = useRef(key);
  useEffect(() => {
    latest.current = key;
  }, [key]);

  useEffect(() => {
    let on = true;
    getSummary(styleNo)
      .then((s) => on && setSummary(s))
      .catch(() => {}); // 요약만 실패하면 목록은 그대로 보인다
    return () => {
      on = false;
    };
  }, [styleNo]);

  // 조건을 바꾸면 처음부터. 늦게 온 앞 조건의 답은 버린다
  useEffect(() => {
    const ctl = new AbortController();
    getReviews(styleNo, q, null, ctl.signal)
      .then((p) => {
        if (ctl.signal.aborted) return;
        setMore("idle");
        setData({ key, items: unique([], p), cursor: p.nextCursor, total: p.totalCount ?? null });
      })
      .catch(() => !ctl.signal.aborted && setData({ key, items: [], cursor: null, total: null, error: true }));
    return () => ctl.abort();
  }, [styleNo, q, key]);

  // 내가 누른 것: 아직 묻지 않은 상품평만, 한 번에 30개까지. 실패해도 목록은 그대로다
  const items = useMemo(() => data?.items ?? [], [data]);
  const signedIn = session.status === "signedIn";
  // 회원이 바뀌면 앞 사람이 누른 것과 신고 창을 바로 버린다
  const owner = session.owner ?? "";
  const [mineOf, setMineOf] = useState(owner);
  if (mineOf !== owner) {
    setMineOf(owner);
    setMine({});
    setReport(null);
    setCanceling(null);
  }
  const asked = useRef<Set<number>>(new Set());
  const askedBy = useRef("");
  useEffect(() => {
    if (!signedIn || askedBy.current !== owner) asked.current = new Set();
    askedBy.current = owner;
    if (!signedIn) return;
    const ids = items.filter((r) => r.notice === null && !asked.current.has(r.reviewId)).map((r) => r.reviewId).slice(0, 30);
    if (ids.length === 0) return;
    ids.forEach((i) => asked.current.add(i));
    getReactions(ids)
      .then((r) => askedBy.current === owner && setMine((m) => ({ ...m, ...Object.fromEntries(r.map((x) => [x.reviewId, x])) })))
      .catch(() => ids.forEach((i) => asked.current.delete(i)));
  }, [items, signedIn, owner]);

  // Load more 뒤 새로 온 첫 상품평으로 초점
  useEffect(() => {
    if (focusId.current == null) return;
    document.getElementById(`rv-${focusId.current}`)?.focus();
    focusId.current = null;
  }, [items]);

  async function loadMore() {
    if (!data?.cursor || more === "busy") return;
    const from = data.key;
    setMore("busy");
    try {
      const p = await getReviews(styleNo, q, data.cursor);
      if (latest.current !== from) return;
      const fresh = unique(data.items, p);
      focusId.current = fresh[data.items.length]?.reviewId ?? null;
      setData({ ...data, items: fresh, cursor: p.nextCursor });
      setMore("idle");
    } catch {
      if (latest.current === from) setMore("error");
    }
  }

  /** 로그인 전이면 로그인 창을 띄우고 멈춘다. 로그인한 뒤 다시 누른다 (자동으로 눌러 주지 않음) */
  function member(): boolean {
    if (session.status === "signedOut") openAuth("login");
    return signedIn;
  }

  function drop(id: number) {
    setData((d) => d && { ...d, items: d.items.filter((r) => r.reviewId !== id) });
  }

  async function helpful(id: number, on: boolean) {
    if (!member()) return;
    setBusyId(id);
    setMessage("");
    try {
      await setHelpful(id, on);
      const was = mine[id]?.helpfulByMe ?? false;
      setMine((m) => ({ ...m, [id]: { ...m[id], reviewId: id, mine: false, reportedByMe: m[id]?.reportedByMe ?? false, helpfulByMe: on } }));
      if (was !== on)
        setData((d) => d && { ...d, items: d.items.map((r) => (r.reviewId === id && r.notice === null ? { ...r, helpfulCount: Math.max(0, r.helpfulCount + (on ? 1 : -1)) } : r)) });
    } catch (e) {
      const err = e as ReviewError;
      if (err.status === 404) drop(id);
      setMessage(reviewErrorText(err));
    } finally {
      setBusyId(null);
    }
  }

  const loading = data?.key !== key;
  const filtered = q.colorId !== "" || q.sizeCd !== "" || q.photoOnly;
  const set = (p: Partial<Query>) => (setMessage(""), setQ((v) => ({ ...v, ...p })));
  const sizes = [...new Set(colors.flatMap((c) => (c.skus ?? []).map((k) => k.sizeCd)).filter((s): s is string => !!s))];
  const reporting = items.find((r) => r.reviewId === report?.id);
  const none = !!data && !data.error && !loading && items.length === 0;

  return (
    <section id="reviews" className={styles.reviews} aria-labelledby="reviews-title">
      <div className={styles.head}>
        <h2 id="reviews-title">Reviews</h2>
        <Link href="/review-policy" className={form.textLink}>
          Review Policy
        </Link>
      </div>

      {summary && summary.reviewCount > 0 && <SummaryBox s={summary} />}

      {(filtered || items.length > 0) && (
        <div className={styles.controls}>
          <ListboxSelect label="Sort by" options={SORTS} value={q.sort} onChange={(sort) => set({ sort })} />
          {colors.length > 1 && (
            <ListboxSelect
              label="Colour"
              options={[{ value: "", label: "All colours" }, ...colors.map((c) => ({ value: String(c.styleColorId), label: c.colorDisplayNm ?? "" }))]}
              value={q.colorId}
              onChange={(colorId) => set({ colorId })}
            />
          )}
          {sizes.length > 1 && (
            <ListboxSelect label="Size" options={[{ value: "", label: "All sizes" }, ...sizes.map((s) => ({ value: s, label: s }))]} value={q.sizeCd} onChange={(sizeCd) => set({ sizeCd })} />
          )}
          <label className={`${form.check} ${styles.photosOnly}`}>
            <input type="checkbox" checked={q.photoOnly} onChange={(e) => set({ photoOnly: e.target.checked })} />
            <span>With photos</span>
          </label>
        </div>
      )}

      <p className={styles.count} role="status">
        {items.length > 0 && !loading && (data?.total != null ? `Showing ${items.length} of ${Math.max(data.total, items.length)}` : `Showing ${items.length}`)}
      </p>
      <p className={styles.message} aria-live="polite">
        {message}
      </p>

      {!data && (
        <div aria-hidden className={styles.skeletons}>
          {[0, 1, 2].map((i) => (
            <div key={i} className={styles.skeleton}>
              <span className={`${sk.line} ${sk.short}`} />
              <span className={sk.line} />
              <span className={`${sk.line} ${sk.half}`} />
            </div>
          ))}
        </div>
      )}
      {data?.error && !loading && (
        <p className={form.alert} role="alert">
          Reviews couldn&apos;t be loaded.{" "}
          <button type="button" className={form.textLink} onClick={() => setTries(tries + 1)}>
            Try again
          </button>
        </p>
      )}
      {none && !filtered && <p className={styles.empty}>No reviews yet.</p>}
      {none && filtered && (
        <p className={styles.empty}>
          No reviews match your filters.{" "}
          <button type="button" className={form.textLink} onClick={() => setQ({ ...FIRST, sort: q.sort })}>
            Clear filters
          </button>
        </p>
      )}

      {items.length > 0 && (
        <ol className={styles.list} aria-busy={loading || more === "busy"}>
          {items.map((r) => (
            <li key={r.reviewId}>
              {r.notice !== null ? (
                <article id={`rv-${r.reviewId}`} tabIndex={-1} className={styles.notice}>
                  <p>This review is temporarily hidden following a rights infringement request.</p>
                </article>
              ) : (
                <ReviewItem
                  review={r}
                  reaction={signedIn ? mine[r.reviewId] : undefined}
                  busy={busyId === r.reviewId}
                  onHelpful={(on) => helpful(r.reviewId, on)}
                  onReport={(reply) => member() && setReport({ id: r.reviewId, reply: !!reply })}
                  onCancelReport={(reply) => setCanceling({ id: r.reviewId, reply: !!reply })}
                  onPhoto={(index) => setViewing({ review: r, index })}
                />
              )}
            </li>
          ))}
        </ol>
      )}
      {more === "error" && (
        <p className={form.alert} role="alert">
          More reviews couldn&apos;t be loaded. Please try again.
        </p>
      )}
      {data?.cursor && !loading && (
        <button type="button" className={styles.more} onClick={loadMore} disabled={more === "busy"}>
          {more === "busy" ? "Loading…" : "Load more"}
        </button>
      )}

      <PhotoViewer viewing={viewing} onChange={setViewing} />
      {reporting && reporting.notice === null && (
        <ReportDialog
          review={{ reviewId: reporting.reviewId, photos: reporting.photos, reply: !!reporting.sellerReply, own: mine[reporting.reviewId]?.mine, first: report?.reply ? "SELLER_REPLY" : undefined }}
          onClose={() => setReport(null)}
          onDone={(id, result, target, mediaId) => {
            setReport(null);
            if (result === "gone") {
              drop(id);
              setMessage("This review is no longer available.");
              return;
            }
            setMine((m) => {
              const had = m[id] ?? { reviewId: id, mine: false, helpfulByMe: false, reportedByMe: false };
              const sent = result === "sent"; // 이미 한 신고는 거둘 수 있는지 서버만 안다
              if (target === "SELLER_REPLY") return { ...m, [id]: { ...had, replyReportedByMe: true, replyReportCancelable: sent || had.replyReportCancelable } };
              // 사진을 신고해도 글이나 다른 사진은 따로 신고할 수 있다
              if (target === "MEDIA") return { ...m, [id]: { ...had, cancelablePhotoIds: mediaId ? [...(had.cancelablePhotoIds ?? []), mediaId] : had.cancelablePhotoIds } };
              return { ...m, [id]: { ...had, reportedByMe: true, reportCancelable: sent || had.reportCancelable } };
            });
            setMessage(result === "already" ? `You've already reported this ${target === "SELLER_REPLY" ? "reply" : "review"}.` : "Thanks. We'll look into it.");
          }}
        />
      )}
      {canceling && (
        <CancelReportDialog
          reviewId={canceling.id}
          targets={
            canceling.reply
              ? [{ target: "SELLER_REPLY" }]
              : [...(mine[canceling.id]?.reportCancelable ? [{ target: "BODY" as const }] : []), ...(mine[canceling.id]?.cancelablePhotoIds ?? []).map((mediaId) => ({ target: "MEDIA" as const, mediaId }))]
          }
          onClose={() => setCanceling(null)}
          onDone={(canceled) => {
            const { id, reply } = canceling;
            setCanceling(null);
            setMine((m) => ({ ...m, [id]: { ...m[id], ...(reply ? { replyReportCancelable: false } : { reportCancelable: false, cancelablePhotoIds: [] }) } }));
            setMessage(canceled ? "Your report was canceled." : "We've already checked this report.");
          }}
        />
      )}
    </section>
  );
}

/** 다음 쪽을 이어 붙이되 이미 있는 번호는 뺀다. 사이에 새 글이 올라와 밀려도 두 번 보이지 않는다 (빠짐은 서버의 커서가 막음) */
function unique(have: ReviewRow[], page: ReviewPage): ReviewRow[] {
  const seen = new Set(have.map((r) => r.reviewId));
  return [...have, ...page.items.filter((r) => !seen.has(r.reviewId) && seen.add(r.reviewId))];
}

function SummaryBox({ s }: { s: Summary }) {
  const n = { SMALL: s.sizeSmall, TRUE_TO_SIZE: s.sizeTrueToSize, LARGE: s.sizeLarge };
  const total = n.SMALL + n.TRUE_TO_SIZE + n.LARGE;
  return (
    <div className={styles.summary}>
      <p className={styles.average}>
        <b>
          <span className={styles.srOnly}>Rated </span>
          {(s.averageRating ?? 0).toFixed(1)}
          <span className={styles.srOnly}> out of 5</span>
        </b>
        <StarRating value={s.averageRating ?? 0} size="large" />
        <span>{s.reviewCount === 1 ? "1 review" : `${s.reviewCount} reviews`}</span>
      </p>
      {total > 0 && (
        <dl className={styles.fit} aria-label="How it fits">
          {FITS.map((f) => {
            const pct = Math.round((n[f.value] / total) * 100);
            return (
              <div key={f.value}>
                <dt>{f.label}</dt>
                <dd>
                  <span className={styles.bar} aria-hidden>
                    <i style={{ width: `${pct}%` }} />
                  </span>
                  {pct}%
                </dd>
              </div>
            );
          })}
        </dl>
      )}
    </div>
  );
}

/** 상품 이름 아래 별점 줄. 상품평이 없거나 읽지 못하면 자리도 없다 */
export function RatingLine({ styleNo }: { styleNo: string }) {
  const [s, setS] = useState<Summary | null>(null);
  useEffect(() => {
    let on = true;
    getSummary(styleNo)
      .then((v) => on && setS(v))
      .catch(() => {});
    return () => {
      on = false;
    };
  }, [styleNo]);
  if (!s || s.reviewCount < 1 || s.averageRating == null) return null;
  return (
    <a href="#reviews" className={styles.ratingLine}>
      <StarRating value={s.averageRating} />
      <span>
        <span className={styles.srOnly}>Rated </span>
        {s.averageRating.toFixed(1)}
        <span className={styles.srOnly}> out of 5</span> ({s.reviewCount === 1 ? "1 review" : `${s.reviewCount} reviews`})
      </span>
    </a>
  );
}
