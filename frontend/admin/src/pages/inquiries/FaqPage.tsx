import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { LoadingRow } from "../../components/ui/Loading";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { INQUIRY_GROUP, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { deleteFaq, fetchFaqs, saveFaq, type Faq, type FaqInput } from "../../lib/inquiries";
import { can, useMe } from "../../lib/session";
import { useSafeAction } from "../../lib/useSafeAction";
import { InquiryTabs } from "./InquiryTabs";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Inquiries.module.css";

// 자주 묻는 질문 (22번, 태그 트리 09 2-5). 개인정보가 없어 열람 사유를 묻지 않는다. 저장하면 고객 화면에 바로 보인다.
const HEADS = ["분류", "질문", "보임", "순서", "본 수", "도움 됨 / 안 됨"];

export function FaqPage() {
  const { data: me } = useMe();
  const write = can(me, "CLM_FAQ", "WRITE");
  const [params, setParams] = useSearchParams();
  const id = params.get("id") ?? "";
  const [notice, setNotice] = useState("");
  const { data, error } = useQuery({ queryKey: ["faqs"], queryFn: fetchFaqs });
  const picked = data?.find((f) => String(f.faqId) === id);
  const pick = (v: string) => {
    setNotice("");
    setParams(v ? { id: v } : {});
  };
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>고객센터</h1>
        {write && <button type="button" className={styles.search} onClick={() => pick("new")}>새 질문</button>}
      </div>
      <InquiryTabs />
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <SplitView
        list={(
          <div className={table.wrap} tabIndex={0} role="region" aria-label="자주 묻는 질문 목록">
            <table className={table.table}>
              <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
              <tbody>
                {!data && !error && <LoadingRow cols={HEADS.length} />}
                {data?.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>등록한 질문이 없습니다.</td></tr>}
                {data?.map((f) => (
                  <tr key={f.faqId} className={String(f.faqId) === id ? split.selected : undefined}>
                    <td className={table.nowrap}>{label(INQUIRY_GROUP, f.group)}</td>
                    <td className={own.title}><button type="button" className={form.textLink} aria-current={String(f.faqId) === id ? "true" : undefined} onClick={() => pick(String(f.faqId))}>{f.question}</button></td>
                    <td className={table.nowrap}>{f.use ? "보임" : "안 보임"}{f.top && <div><span className={table.badge}>맨 위 고정</span></div>}</td>
                    <td>{num(f.sort)}</td>
                    <td>{num(f.viewCount)}</td>
                    <td className={table.nowrap}>{num(f.helpfulCount)} / {num(f.notHelpfulCount)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        detail={id === "new" && write ? <FaqForm key="new" faq={null} write onDone={(t, next) => { pick(next); setNotice(t); }} />
          : picked ? <FaqForm key={picked.faqId} faq={picked} write={write} onDone={(t, next) => { pick(next); setNotice(t); }} />
          : <p className={styles.muted}>{id && data ? "질문을 찾을 수 없습니다. 지웠을 수 있습니다." : "왼쪽에서 질문을 고르세요."}</p>}
      />
    </>
  );
}

const valueOf = (f: Faq | null): Omit<FaqInput, "rowVersion"> => ({ group: f?.group ?? "", question: f?.question ?? "", answer: f?.answer ?? "", use: f?.use ?? true, sort: f?.sort ?? 0, top: f?.top ?? false });

function FaqForm({ faq, write, onDone }: { faq: Faq | null; write: boolean; onDone: (text: string, next: string) => void }) {
  const [seen, setSeen] = useState(faq);
  const [v, setV] = useState(() => ({ ...valueOf(faq), sort: String(faq?.sort ?? 0) }));
  const [removing, setRemoving] = useState(false);
  const input = { ...v, group: v.group, question: v.question.trim(), answer: v.answer.trim(), sort: Number(v.sort) };
  // 내가 저장해 하나 오른 버전은 남이 고친 것이 아니다. 새 값을 읽기 전에는 다시 저장하지 않는다
  const [saved, setSaved] = useState<number | null>(null);
  const mine = faq !== null && saved !== null && faq.rowVersion === saved + 1, waiting = faq !== null && saved === faq.rowVersion;
  const base = mine ? faq : seen;
  const stale = faq !== null && base !== null && faq.rowVersion !== base.rowVersion;
  const m = useSafeAction<undefined, { faqId: number } | undefined>(["faqs"], () => saveFaq(faq?.faqId ?? null, { ...input, rowVersion: base?.rowVersion ?? null }), (r) => {
    if (base) { setSeen(base); setSaved(base.rowVersion); }
    onDone(v.use ? "저장했습니다. 고객 화면에 바로 보입니다." : "저장했습니다. 고객에게는 보이지 않습니다.", String(r?.faqId ?? faq?.faqId ?? ""));   // 고치기의 답은 비어 있다(204)
  });
  const ok = write && !stale && !waiting && input.group !== "" && input.question !== "" && input.answer !== "" && /^\d{1,4}$/.test(v.sort.trim());
  return (
    <SectionCard title={faq ? "질문 고치기" : "새 질문"} tools={faq && write && <button type="button" className={styles.toolSmall} onClick={() => setRemoving(true)}>삭제</button>}>
      <form className={own.form} aria-label="자주 묻는 질문" onSubmit={(e) => { e.preventDefault(); if (ok) m.mutate(undefined); }}>
        <SelectField label="분류 (필수)" value={v.group} onChange={(group) => setV({ ...v, group })} list={INQUIRY_GROUP} empty="고르세요" disabled={!write} />
        <label className={form.field}><span>질문 (필수)</span><input className={form.control} value={v.question} maxLength={200} readOnly={!write} onChange={(e) => setV({ ...v, question: e.target.value })} /></label>
        <label className={form.field}><span>답변 (필수)</span><textarea className={form.control} rows={8} maxLength={5000} value={v.answer} readOnly={!write} onChange={(e) => setV({ ...v, answer: e.target.value })} /></label>
        <label className={form.field}><span>순서 (0~9999, 작은 것이 먼저)</span><input className={form.control} value={v.sort} inputMode="numeric" readOnly={!write} onChange={(e) => setV({ ...v, sort: e.target.value })} /></label>
        <label className={form.check}><input type="checkbox" checked={v.use} disabled={!write} onChange={(e) => setV({ ...v, use: e.target.checked })} />고객에게 보임</label>
        <label className={form.check}><input type="checkbox" checked={v.top} disabled={!write} onChange={(e) => setV({ ...v, top: e.target.checked })} />맨 위에 고정</label>
        {faq && <p className={form.small}>쓴 사람 {faq.writtenByName}{faq.editedByName ? ` · 마지막으로 고친 사람 ${faq.editedByName}` : ""} · {dateTime(faq.updatedAt ?? faq.createdAt)}</p>}
        {m.error ? <p className={form.alert} role="alert">{errorText(m.error)}</p> : null}
        {stale && (
          <div className={form.alert} role="alert">
            <p>다른 관리자가 먼저 고쳤습니다. 지금 저장된 답변:</p>
            <blockquote className={own.quote}>{faq.answer}</blockquote>
            <button type="button" className={styles.toolSmall} onClick={() => setSeen(faq)}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>
          </div>
        )}
        {write && <><p className={form.small}>저장하면 고객 화면에 바로 보입니다.</p><div><button type="submit" className={styles.search} disabled={!ok || m.isPending}>{m.isPending ? "저장 중…" : "저장"}</button></div></>}
      </form>
      {removing && faq && <RemoveDialog faq={faq} onClose={() => setRemoving(false)} onDone={() => onDone("질문을 지웠습니다.", "")} />}
    </SectionCard>
  );
}

function RemoveDialog({ faq, onClose, onDone }: { faq: Faq; onClose: () => void; onDone: () => void }) {
  const m = useSafeAction<undefined, void>(["faqs"], () => deleteFaq(faq.faqId, faq.rowVersion), onDone);
  return (
    <FormDialog id="faq-delete" title="질문 삭제" okText="삭제" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>"{faq.question}"을(를) 고객 화면에서 지웁니다. 잠시 감추려면 "고객에게 보임"을 끄세요.</p>
    </FormDialog>
  );
}
