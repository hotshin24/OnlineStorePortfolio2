"use client";

import Link from "next/link";
import { useState } from "react";
import { PRIVACY_REQUESTS_ENABLED, INQUIRY_STATUS, questionType, TOPIC } from "@/config/inquiry";
import { day } from "@/lib/day";
import { deleteQuestion, getInquiries, getMyQuestions, inquiryErrorText, type InquiryError, type InquiryRow, type MyQuestion } from "@/lib/inquiries";
import { CursorList, useList } from "@/components/account/CursorList";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { Answer } from "./ProductQuestions";
import { QuestionDialog } from "./QuestionDialog";
import styles from "./Inquiry.module.css";

// 내 문의 (S3)와 내 상품 질문 (S8, IM-1567 A)
export function MyInquiries({ tab: first }: { tab: string }) {
  const [tab, setTab] = useState(first);
  return (
    <>
      <h1 className={account.title}>
        <strong>My Inquiries</strong>
      </h1>
      <Tabs label="My Inquiries" idPrefix="iq" value={tab} onChange={setTab} tabs={[{ id: "inquiries", label: "Inquiries" }, { id: "products", label: "Product questions" }]} />
      <TabPanel id="inquiries" idPrefix="iq" active={tab === "inquiries"}>
        <Inquiries />
      </TabPanel>
      <TabPanel id="products" idPrefix="iq" active={tab === "products"}>
        <Questions />
      </TabPanel>
    </>
  );
}

function Inquiries() {
  const list = useList<InquiryRow>(getInquiries, (i) => i.inquiryNo);
  return (
    <>
      <Link href="/account/inquiries/new" className={styles.ask}>
        Ask a question
      </Link>
      {PRIVACY_REQUESTS_ENABLED && (
        <p className={styles.sub}>
          About your personal data? <Link href="/privacy-request">Make a privacy request</Link>.
        </p>
      )}
      <CursorList list={list} className={styles.rows} failed="Your inquiries couldn't be loaded." empty="You haven't asked us anything yet.">
        {list.page?.items.map((i) => (
          <li key={i.inquiryNo}>
            <Link href={`/account/inquiries/${encodeURIComponent(i.inquiryNo)}`} prefetch={false}>
              <span className={styles.status}>
                {INQUIRY_STATUS[i.status] ?? i.status}
                {i.unread && <b>New reply</b>}
              </span>
              <strong>{i.title}</strong>
              <span className={styles.sub}>
                {TOPIC[i.type] ?? "Inquiry"} · {day(i.receivedAt)} · {i.inquiryNo}
              </span>
            </Link>
          </li>
        ))}
      </CursorList>
    </>
  );
}

function Questions() {
  const list = useList<MyQuestion>(getMyQuestions, (q) => String(q.questionId));
  const [editing, setEditing] = useState<MyQuestion | null>(null);
  const [deleting, setDeleting] = useState<MyQuestion | null>(null);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function remove() {
    setBusy(true);
    setError(null);
    try {
      await deleteQuestion(deleting!.questionId);
      setDeleting(null);
      setMessage("Your question is deleted.");
      list.retry();
    } catch (e) {
      setError(inquiryErrorText(e as InquiryError));
      if ((e as InquiryError).status === 409) list.retry();
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <p className={message ? form.notice : styles.quiet} role="status">
        {message}
      </p>
      <CursorList list={list} className={styles.questions} failed="Your questions couldn't be loaded." empty="You haven't asked about any products yet.">
        {list.page?.items.map((q) => (
          <li key={q.questionId}>
            <article aria-labelledby={`mq-${q.questionId}`}>
              <h2 id={`mq-${q.questionId}`}>
                <Link href={`/products/${encodeURIComponent(q.styleNo)}`}>{q.productName}</Link>
              </h2>
              <p className={styles.sub}>{[questionType(q.type), q.secret && "Private", day(q.createdAt)].filter(Boolean).join(" · ")}</p>
              <p className={styles.body}>{q.question}</p>
              {q.hiddenReason && <p className={styles.sub}>This question isn&apos;t visible to other customers.</p>}
              <Answer answer={q.answer} at={q.answeredAt} />
              {!q.answeredAt && (
                <div className={styles.buttons}>
                  <button type="button" className={form.textLink} onClick={() => (setMessage(""), setEditing(q))}>
                    Edit
                  </button>
                  <button type="button" className={form.textLink} onClick={() => (setMessage(""), setError(null), setDeleting(q))}>
                    Delete
                  </button>
                </div>
              )}
            </article>
          </li>
        ))}
      </CursorList>
      {/* 409 뒤 다시 읽으면 새 버전으로 저장할 수 있게 목록의 최신 것을 넘긴다. 쓴 글은 창에 남는다 */}
      {editing && <QuestionDialog styleNo={editing.styleNo} editing={list.page?.items.find((q) => q.questionId === editing.questionId) ?? editing} onClose={() => setEditing(null)} onStale={list.retry} onDone={() => (setEditing(null), setMessage("Your changes are saved."), list.retry())} />}
      <ConfirmDialog open={deleting !== null} title="Delete this question?" confirmLabel="Delete" busy={busy} error={error} onConfirm={remove} onClose={() => setDeleting(null)}>
        <p>You can&apos;t get it back.</p>
      </ConfirmDialog>
    </>
  );
}
