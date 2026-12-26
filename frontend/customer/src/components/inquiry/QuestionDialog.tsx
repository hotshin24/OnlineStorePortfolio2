"use client";

import Link from "next/link";
import { useState } from "react";
import { QUESTION_TYPES } from "@/config/inquiry";
import { inquiryErrorText, postQuestion, putQuestion, type InquiryError, type MyQuestion } from "@/lib/inquiries";
import type { DetailColor } from "@/lib/product";
import { ChoiceChips } from "@/components/ui/ChoiceChips";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import form from "@/components/ui/Form.module.css";
import { TextArea } from "./Parts";
import styles from "./Inquiry.module.css";

// 상품 질문 쓰기(상품 상세)와 고치기(내 상품 질문). 고칠 때는 컬러와 사이즈를 바꾸지 않는다.
type Props = { styleNo: string; colors?: DetailColor[]; editing?: MyQuestion; onClose: () => void; onDone: () => void; onStale?: () => void };

export function QuestionDialog({ styleNo, colors = [], editing, onClose, onDone, onStale }: Props) {
  const [type, setType] = useState<string | null>(editing?.type ?? null);
  const [colorId, setColorId] = useState(colors.length === 1 ? String(colors[0].styleColorId) : "");
  const [skuId, setSkuId] = useState("");
  const [body, setBody] = useState(editing?.question ?? "");
  const [secret, setSecret] = useState(editing?.secret ?? false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const sizes = colors.find((c) => String(c.styleColorId) === colorId)?.skus ?? [];

  async function send() {
    if (!type) return setError("Choose what your question is about.");
    if (!body.trim()) return setError("Enter your question.");
    setBusy(true);
    setError(null);
    const draft = { type, body: body.trim(), secret };
    try {
      if (editing) await putQuestion(editing.questionId, { ...draft, rowVersion: editing.rowVersion });
      else await postQuestion(styleNo, { ...draft, ...(skuId ? { skuId: Number(skuId) } : {}) });
      onDone();
    } catch (e) {
      const err = e as InquiryError;
      setBusy(false);
      setError(err.status === 0 ? "We couldn't confirm that this was sent. Please check Product questions in My Inquiries before sending it again." : inquiryErrorText(err));
      if (err.status === 409 || err.status === 404) onStale?.();
    }
  }

  return (
    <ConfirmDialog open title={editing ? "Edit your question" : "Ask about this item"} confirmLabel={editing ? "Save" : "Submit"} busy={busy} error={error} onConfirm={send} onClose={onClose}>
      <div className={styles.dialog}>
        <ChoiceChips name="qa-type" legend="About (required)" options={QUESTION_TYPES} value={type} onChange={setType} />
        {!editing && colors.length > 0 && (
          <div className={styles.pair}>
            <ListboxSelect label="Color" options={[{ value: "", label: "Any color" }, ...colors.map((c) => ({ value: String(c.styleColorId), label: c.colorDisplayNm ?? "" }))]} value={colorId} onChange={(v) => (setColorId(v), setSkuId(""))} />
            <ListboxSelect label="Size" disabled={!colorId} options={[{ value: "", label: "Any size" }, ...sizes.map((s) => ({ value: String(s.skuId), label: s.sizeCd ?? "" }))]} value={skuId} onChange={setSkuId} />
          </div>
        )}
        <TextArea id="qa-body" label="Your question (required)" max={1000} value={body} onChange={setBody} />
        <label className={form.check}>
          <input type="checkbox" checked={secret} onChange={(e) => setSecret(e.target.checked)} />
          <span>Only MONOWAVE and I can see this</span>
        </label>
        <p className={styles.sub}>
          For questions about your order, please use <Link href="/account/inquiries/new">My Inquiries</Link>. Don&apos;t include personal information.
        </p>
      </div>
    </ConfirmDialog>
  );
}
