"use client";

import { useRef, useState } from "react";
import { faqFeedback, faqViewed, type InquiryError } from "@/lib/inquiries";
import form from "@/components/ui/Form.module.css";
import styles from "./Inquiry.module.css";

// FAQ 한 줄 (S2). 본 횟수와 도움됨은 서버가 브라우저마다 한 번만 센다. 실패해도 글 읽기에는 지장이 없다.
export function FaqItem({ faqId, question, answer }: { faqId: number; question: string; answer: string }) {
  const seen = useRef(false);
  const [voted, setVoted] = useState<boolean | null>(null);
  const [message, setMessage] = useState("");

  async function vote(helpful: boolean) {
    if (voted !== null) return;
    setVoted(helpful);
    try {
      await faqFeedback(faqId, helpful);
      setMessage("Thanks for your feedback.");
    } catch (e) {
      setVoted(null);
      setMessage((e as InquiryError).status === 0 ? "We couldn't send your feedback. Please try again." : "Something went wrong. Please try again.");
    }
  }

  return (
    <details
      className={styles.faq}
      onToggle={(e) => {
        if (!e.currentTarget.open || seen.current) return;
        seen.current = true;
        faqViewed(faqId).catch(() => {});
      }}
    >
      <summary>{question}</summary>
      <p className={styles.body}>{answer}</p>
      <p className={styles.vote} role="group" aria-label="Was this helpful?">
        Was this helpful?
        {[true, false].map((v) => (
          <button key={String(v)} type="button" className={form.textLink} aria-pressed={voted === v} disabled={voted !== null && voted !== v} onClick={() => vote(v)}>
            {v ? "Yes" : "No"}
          </button>
        ))}
      </p>
      <p className={styles.sub} role="status">
        {message}
      </p>
    </details>
  );
}
