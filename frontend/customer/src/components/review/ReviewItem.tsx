"use client";

import Link from "next/link";
import { useEffect, useId, useRef, useState } from "react";
import { bodyText, detailLines, FITS, photoSrc, writer, type Reaction, type Review } from "@/lib/reviews";
import { day } from "@/lib/day";
import { StarRating } from "@/components/ui/StarRating";
import form from "@/components/ui/Form.module.css";
import { SellerReply } from "./SellerReply";
import styles from "./ProductReviews.module.css";

// 상품평 한 개 (R1). 고객이 쓴 글은 글자 그대로 보인다 (React가 태그를 글자로 바꿈). 적립금·영상은 자리도 두지 않는다.
type Props = { review: Review; reaction?: Reaction; busy: boolean; onHelpful: (on: boolean) => void; onReport: (reply?: boolean) => void; onCancelReport: (reply?: boolean) => void; onPhoto: (index: number) => void };

export function ReviewItem({ review: r, reaction, busy, onHelpful, onReport, onCancelReport, onPhoto }: Props) {
  const fit = FITS.find((f) => f.value === r.sizeFeedback);
  const details = detailLines(r.detailRatings);
  return (
    <article id={`rv-${r.reviewId}`} tabIndex={-1} className={styles.review} aria-labelledby={`rv-${r.reviewId}-by`}>
      <header>
        <StarRating value={r.rating} />
        <span className={styles.srOnly}>{r.rating} out of 5</span>
        <h3 id={`rv-${r.reviewId}-by`}>{writer(r)}</h3>
        <p className={styles.meta}>
          <time dateTime={r.createdAt}>{day(r.createdAt)}</time>
          <span>
            {r.colorName} / {r.sizeName}
          </span>
          {r.gradeName && <span>{r.gradeName}</span>}
          {r.edited && <span>Edited</span>}
        </p>
      </header>
      {r.compensationText && <p className={styles.disclosure}>{r.compensationText}</p>}
      {r.previousGeneration && <p className={styles.sub}>Review of an earlier edition of this item</p>}
      {r.bodyInfo && <p className={styles.sub}>{bodyText(r.bodyInfo)} · Bought {r.sizeName}</p>}
      {fit && <p className={styles.sub}>Fit: {fit.label}</p>}
      {details.length > 0 && (
        <dl className={styles.details}>
          {details.map((d) => (
            <div key={d.label}>
              <dt>{d.label}:</dt>
              <dd>{d.value}</dd>
            </div>
          ))}
        </dl>
      )}
      <Body text={r.body} />
      {r.photos.length > 0 && (
        <ul className={styles.photos} aria-label="Photos in this review">
          {r.photos.map((p, i) => (
            <li key={p.mediaId}>
              <button type="button" aria-haspopup="dialog" aria-label={`Open photo ${i + 1} of ${r.photos.length}`} onClick={() => onPhoto(i)}>
                {/* eslint-disable-next-line @next/next/no-img-element -- 숨기면 바로 닫히게 서버가 매번 확인하는 주소라 next/image의 사본을 만들지 않음 */}
                <img src={photoSrc(r.reviewId, p.mediaId)} alt="" width={p.width} height={p.height} loading="lazy" />
              </button>
            </li>
          ))}
        </ul>
      )}
      <footer className={styles.actions}>
        {reaction?.mine ? (
          <>
            <span className={styles.sub}>Your review · Helpful ({r.helpfulCount})</span>
            <Link href="/account/reviews?tab=reviewed" className={form.textLink}>
              Manage<span className={styles.srOnly}> your review</span>
            </Link>
          </>
        ) : (
          <>
            <button type="button" className={styles.helpful} aria-pressed={reaction?.helpfulByMe ?? false} disabled={busy} onClick={() => onHelpful(!reaction?.helpfulByMe)}>
              Helpful ({r.helpfulCount})
            </button>
            {reaction?.reportedByMe ? (
              <span className={styles.sub}>Reported</span>
            ) : (
              <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onReport())}>
                Report<span className={styles.srOnly}> {writer(r)}&apos;s review</span>
              </button>
            )}
            {(reaction?.reportCancelable || !!reaction?.cancelablePhotoIds?.length) && (
              <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onCancelReport())}>
                Cancel report<span className={styles.srOnly}> of {writer(r)}&apos;s review</span>
              </button>
            )}
          </>
        )}
      </footer>
      {r.sellerReply && <SellerReply reply={r.sellerReply} reported={reaction?.replyReportedByMe ?? false} onReport={() => onReport(true)} onCancel={reaction?.replyReportCancelable ? () => onCancelReport(true) : undefined} />}
    </article>
  );
}

/** 6줄까지 보이고, 실제로 넘칠 때만 Read more. 폭이 바뀌면 다시 잰다 */
export function Body({ text }: { text: string }) {
  const id = useId();
  const ref = useRef<HTMLParagraphElement>(null);
  const [open, setOpen] = useState(false);
  const [long, setLong] = useState(false);
  useEffect(() => {
    const el = ref.current;
    if (!el || open) return;
    const o = new ResizeObserver(() => setLong(el.scrollHeight > el.clientHeight + 1));
    o.observe(el);
    return () => o.disconnect();
  }, [open, text]);
  return (
    <div className={styles.bodyBox}>
      <p ref={ref} id={id} className={`${styles.body} ${open ? "" : styles.clamp}`}>
        {text}
      </p>
      {(long || open) && (
        <button type="button" className={form.textLink} aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
          {open ? "Show less" : "Read more"}
        </button>
      )}
    </div>
  );
}
