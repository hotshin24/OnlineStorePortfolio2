"use client";

import { useEffect, useRef } from "react";
import { photoSrc, writer, type Review } from "@/lib/reviews";
import styles from "./ProductReviews.module.css";

// 상품평 사진 크게 보기 (R1). ←/→로 넘기고 Esc로 닫는다. 닫으면 브라우저가 누른 사진으로 초점을 돌려준다.
export type Viewing = { review: Review; index: number };

export function PhotoViewer({ viewing, onChange }: { viewing: Viewing | null; onChange: (v: Viewing | null) => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const open = viewing !== null;
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);

  const photos = viewing?.review.photos ?? [];
  const go = (step: number) => {
    const index = (viewing?.index ?? 0) + step;
    if (viewing && index >= 0 && index < photos.length) onChange({ ...viewing, index });
  };
  const p = viewing && photos[viewing.index];

  return (
    <dialog
      ref={ref}
      className={styles.viewer}
      aria-label="Review photos"
      onCancel={(e) => (e.preventDefault(), onChange(null))}
      onClick={(e) => e.target === e.currentTarget && onChange(null)}
      onKeyDown={(e) => {
        if (e.key === "ArrowLeft") go(-1);
        if (e.key === "ArrowRight") go(1);
      }}
    >
      {viewing && p && (
        <div className={styles.viewerBox}>
          <div className={styles.viewerBar}>
            <p role="status">
              Photo {viewing.index + 1} of {photos.length}
            </p>
            <button type="button" className={styles.close} onClick={() => onChange(null)}>
              Close
            </button>
          </div>
          {/* eslint-disable-next-line @next/next/no-img-element -- ReviewItem과 같은 까닭 */}
          <img key={p.mediaId} src={photoSrc(viewing.review.reviewId, p.mediaId)} alt={`Photo ${viewing.index + 1} of ${photos.length} from ${writer(viewing.review)}'s review`} width={p.width} height={p.height} />
          {photos.length > 1 && (
            <div className={styles.viewerNav}>
              <button type="button" className={styles.turn} onClick={() => go(-1)} disabled={viewing.index === 0}>
                Previous photo
              </button>
              <button type="button" className={styles.turn} onClick={() => go(1)} disabled={viewing.index === photos.length - 1}>
                Next photo
              </button>
            </div>
          )}
        </div>
      )}
    </dialog>
  );
}
