"use client";

import Link from "next/link";
import { useState } from "react";
import { questionType } from "@/config/inquiry";
import { day } from "@/lib/day";
import { getQuestions, type Question } from "@/lib/inquiries";
import type { DetailColor } from "@/lib/product";
import { CursorList, useList } from "@/components/account/CursorList";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import reviews from "@/components/review/ProductReviews.module.css";
import { QuestionDialog } from "./QuestionDialog";
import styles from "./Inquiry.module.css";

// 상품 상세의 상품 Q&A (S6, IM-1361 A). 비밀글은 서버가 본문을 주지 않는다. 내 질문을 고치고 지우는 곳은 내 계정이다 (IM-1567 A).
export function ProductQuestions({ styleNo, colors }: { styleNo: string; colors: DetailColor[] }) {
  const session = useSession();
  const { openAuth } = useShell();
  const list = useList<Question>((c) => getQuestions(styleNo, c), (q) => String(q.questionId));
  const [asking, setAsking] = useState(false);
  const [sent, setSent] = useState(false);
  const total = list.page?.totalCount;
  return (
    <section id="questions" className={reviews.reviews} aria-labelledby="questions-title">
      <div className={reviews.head}>
        <h2 id="questions-title">Questions{total ? ` (${total})` : ""}</h2>
      </div>
      <button type="button" className={styles.ask} onClick={() => (session.status === "signedIn" ? (setSent(false), setAsking(true)) : session.status === "signedOut" && openAuth("login"))}>
        Ask a question
      </button>
      <p className={reviews.message} role="status">
        {sent && (
          <>
            Your question was sent. You can see it in <Link href="/account/inquiries?tab=products">My Inquiries</Link>.
          </>
        )}
      </p>
      <CursorList list={list} className={styles.questions} failed="Questions couldn't be loaded." empty="No questions yet. Be the first to ask.">
        {list.page?.items.map((q) => (
          <li key={q.questionId}>
            <article>
              <p className={styles.sub}>{[questionType(q.type), q.secret ? "Private" : (q.nickname ?? "MONOWAVE member"), q.purchased && "Purchased", day(q.createdAt)].filter(Boolean).join(" · ")}</p>
              <p className={styles.body}>{q.secret ? <i>Private question</i> : q.question}</p>
              <Answer answer={q.answer} at={q.answeredAt} secret={q.secret} />
            </article>
          </li>
        ))}
      </CursorList>
      {asking && <QuestionDialog styleNo={styleNo} colors={colors} onClose={() => setAsking(false)} onDone={() => (setAsking(false), setSent(true), list.retry())} />}
    </section>
  );
}

export function Answer({ answer, at, secret }: { answer: string | null; at: string | null; secret?: boolean }) {
  if (!at) return <p className={styles.sub}>Not answered yet</p>;
  if (secret) return <p className={styles.sub}>Answered on {day(at)}</p>;
  return (
    <div className={styles.answer}>
      <h3>
        MONOWAVE <time dateTime={at}>{day(at)}</time>
      </h3>
      <p className={styles.body}>{answer}</p>
    </div>
  );
}
