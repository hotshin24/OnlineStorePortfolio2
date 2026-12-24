"use client";

import { useState } from "react";
import { contact } from "@/config/legal";
import { reportReview, REPORT_REASONS, reviewErrorText, type Review, type ReviewError } from "@/lib/reviews";
import { ChoiceChips } from "@/components/ui/ChoiceChips";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import form from "@/components/ui/Form.module.css";
import styles from "./ProductReviews.module.css";

// 신고 창 (R4, PM-410 A): 글과 사진(어느 사진)을 나눠 신고한다. 몇 명이 신고했는지는 알리지 않는다.
type Props = { review: Review; onClose: () => void; onDone: (reviewId: number, result: "sent" | "already" | "gone") => void };

export function ReportDialog({ review, onClose, onDone }: Props) {
  const [target, setTarget] = useState<"BODY" | "MEDIA">("BODY");
  const [mediaId, setMediaId] = useState<string | null>(review.photos.length === 1 ? String(review.photos[0].mediaId) : null);
  const [reason, setReason] = useState<string | null>(null);
  const [detail, setDetail] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function send() {
    if (target === "MEDIA" && !mediaId) return setError("Choose the photo you are reporting.");
    if (!reason) return setError("Choose a reason.");
    if (reason === "OTHER" && !detail.trim()) return setError("Tell us what is wrong with this review.");
    setBusy(true);
    setError(null);
    try {
      await reportReview(review.reviewId, { reason, target, ...(target === "MEDIA" ? { mediaId: Number(mediaId) } : {}), ...(detail.trim() ? { detail: detail.trim() } : {}) });
      onDone(review.reviewId, "sent");
    } catch (e) {
      const err = e as ReviewError;
      if (err.code === "REVIEW_ALREADY_REPORTED") return onDone(review.reviewId, "already");
      if (err.status === 404) return onDone(review.reviewId, "gone");
      setError(reviewErrorText(err));
      setBusy(false);
    }
  }

  return (
    <ConfirmDialog open title="Report this review" confirmLabel="Send report" busy={busy} error={error} onConfirm={send} onClose={onClose}>
      {review.photos.length > 0 && (
        <ChoiceChips
          name="report-target"
          legend="What are you reporting?"
          options={[{ value: "BODY", label: "Text" }, { value: "MEDIA", label: "Photo" }]}
          value={target}
          onChange={(v) => setTarget(v as "BODY" | "MEDIA")}
        />
      )}
      {target === "MEDIA" && review.photos.length > 1 && (
        <ChoiceChips name="report-photo" legend="Which photo?" options={review.photos.map((p, i) => ({ value: String(p.mediaId), label: `Photo ${i + 1}` }))} value={mediaId} onChange={setMediaId} />
      )}
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>Reason</legend>
        {REPORT_REASONS.map((r) => (
          <label key={r.value} className={form.check}>
            <input type="radio" name="report-reason" checked={reason === r.value} onChange={() => setReason(r.value)} />
            <span>{r.label}</span>
          </label>
        ))}
      </fieldset>
      <label className={styles.textLabel} htmlFor="report-detail">
        Details {reason === "OTHER" ? "(required)" : "(optional)"}
      </label>
      <textarea id="report-detail" className={styles.textarea} maxLength={167} value={detail} onChange={(e) => setDetail(e.target.value)} />
      <p className={styles.sub}>
        If the review violates your own rights, contact us at {contact.phone} or <a href={`mailto:${contact.email}`}>{contact.email}</a>.
      </p>
    </ConfirmDialog>
  );
}
