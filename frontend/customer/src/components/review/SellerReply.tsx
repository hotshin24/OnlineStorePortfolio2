"use client";

import { day } from "@/lib/day";
import type { Reply } from "@/lib/reviews";
import form from "@/components/ui/Form.module.css";
import { Body } from "./ReviewItem";
import styles from "./ProductReviews.module.css";

// 판매자 답글 (PM-431 A). 쓴 관리자의 이름은 응답에도 없다. 신고로 답글이 숨어도 고객의 상품평은 그대로다.
export function SellerReply({ reply, reported, onReport, onCancel }: { reply: Reply; reported: boolean; onReport: () => void; /** 처리 전이라 신고를 거둘 수 있을 때만 */ onCancel?: () => void }) {
  return (
    <div className={styles.reply} role="group" aria-label="Reply from MONOWAVE">
      <p className={styles.sub}>
        <b>MONOWAVE</b> · <time dateTime={reply.repliedAt}>{day(reply.repliedAt)}</time>
        {reply.editedAt && " (edited)"}
      </p>
      <Body text={reply.text} />
      {reported ? (
        <span className={styles.reported}>
          <span className={styles.sub}>Reported</span>
          {onCancel && (
            <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onCancel())}>
              Cancel report<span className={styles.srOnly}> of this reply</span>
            </button>
          )}
        </span>
      ) : (
        <button type="button" className={form.textLink} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), onReport())}>
          Report<span className={styles.srOnly}> this reply</span>
        </button>
      )}
    </div>
  );
}
