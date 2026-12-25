import { useState } from "react";
import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { label, QUESTION_HIDDEN_REASON, QUESTION_TYPE } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { reasonReady, useAccessReason, type AccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { dateTime, num, shortDateTime } from "../../lib/format";
import { fetchQuestion, fetchQuestions, questionCall, useDetailAction, type QuestionDetail } from "../../lib/inquiries";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { InquiryTabs } from "./InquiryTabs";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Inquiries.module.css";

// 상품 Q&A (22번, 태그 트리 09 2-4): 왼쪽 목록, 오른쪽 상세와 답변. 목록에는 비밀글의 내용이 없고, 상세는 열람 사유를 고른 뒤에 읽는다.
const KEYS = ["state", "type", "styleNo", "id", "page", "size"] as const;
const STATES = [["", "답변 전"], ["ANSWERED", "답변함"], ["HIDDEN", "숨김"], ["ALL", "모두"]] as const;
const HEADS = ["쓴 때", "상품", "유형", "질문", "답변"];
const LISTS = ["productQuestions"];

export function ProductQuestionPage() {
  const reason = useAccessReason();
  const sf = useSearchForm(KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const state = query.get("state") ?? "";
  const id = query.get("id") ?? "";
  const q = new URLSearchParams(query);
  q.delete("id");
  if (state === "ALL") q.delete("state");
  else q.set("state", state || "WAITING");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["productQuestions", q.toString()], queryFn: () => fetchQuestions(q), placeholderData: keepPreviousData });

  return (
    <>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <h1 className={styles.title}>고객센터</h1>
        <AccessReasonBar />
      </div>
      <InquiryTabs />
      <div className={own.views} role="group" aria-label="보기">
        {STATES.map(([k, name]) => <button key={k} type="button" className={own.view} aria-pressed={state === k} onClick={() => go({ state: k, id: "", page: "" })}>{name}</button>)}
      </div>
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="상품 질문 검색">
        <div className={styles.filterRow}>
          <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={QUESTION_TYPE} empty="전체" />
          <label className={form.field}><span>품번</span><input className={form.control} value={draft.styleNo} placeholder="MW26FWKN101" autoComplete="off" onChange={(e) => set("styleNo", e.target.value)} /></label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <SplitView
        list={(data || isLoading) && (
          <>
            {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건</p>}
            <div className={table.wrap} tabIndex={0} role="region" aria-label="상품 질문 목록">
              <table className={table.table}>
                <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
                <tbody>
                  {!data && <LoadingRow cols={HEADS.length} />}
                  {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>조건에 맞는 질문이 없습니다.</td></tr>}
                  {data?.items.map((r) => (
                    <tr key={r.questionId} className={String(r.questionId) === id ? split.selected : undefined}>
                      <td className={table.nowrap}>{shortDateTime(r.createdAt)}</td>
                      <td>{r.productName}<div className={styles.muted}>{r.styleNo}</div></td>
                      <td className={table.nowrap}>{label(QUESTION_TYPE, r.type)}</td>
                      <td className={own.title}>
                        <button type="button" className={form.textLink} aria-current={String(r.questionId) === id ? "true" : undefined} onClick={() => go({ id: String(r.questionId) })}>{r.secret ? "비밀글" : (r.question ?? "질문 보기")}</button>
                        {r.hiddenReason && <div><span className={table.badge}>숨김: {label(QUESTION_HIDDEN_REASON, r.hiddenReason)}</span></div>}
                      </td>
                      <td className={table.nowrap}>{r.answeredAt ? <>{shortDateTime(r.answeredAt)}<div className={styles.muted}>{r.answeredByName}</div></> : "답변 전"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(x) => go({ page: String(x) })} onSize={(s) => go({ size: String(s), page: "" })} />}
          </>
        )}
        detail={!id ? <p className={styles.muted}>왼쪽에서 질문을 고르세요.</p> : !reasonReady(reason) ? <p className={form.small}>열람 사유를 고르면 질문의 내용이 보입니다.</p> : <Detail key={id} id={id} reason={reason} />}
      />
    </>
  );
}

function Detail({ id, reason }: { id: string; reason: AccessReason }) {
  const key = ["productQuestion", id, reason.code, reason.desc];
  const { data: d, error } = useQuery({ queryKey: key, queryFn: () => fetchQuestion(id, reason) });
  if (error && !d) return <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "질문을 찾을 수 없습니다." : errorText(error)}</p>;
  if (!d) return <Loading />;
  return <Body d={d} queryKey={key} reason={reason} />;
}

function Body({ d, queryKey, reason }: { d: QuestionDetail; queryKey: unknown[]; reason: AccessReason }) {
  const { data: me } = useMe();
  const [text, setText] = useState<string | null>(null);   // null: 아직 고치지 않음(서버의 답변을 보임)
  const [seen, setSeen] = useState(d.rowVersion);
  const [notice, setNotice] = useState("");
  const [hiding, setHiding] = useState(false);
  const answer = actionOf(d.actions, "ANSWER"), hide = actionOf(d.actions, "HIDE"), show = actionOf(d.actions, "SHOW");
  const done = (t: string) => (r: QuestionDetail) => {
    setSeen((v) => (v >= r.rowVersion - 1 ? r.rowVersion : v));
    setNotice(t);
  };
  const body = text ?? d.answer ?? "";
  const stale = text !== null && seen !== d.rowVersion;
  const save = useDetailAction(queryKey, LISTS, () => questionCall("PUT", d.questionId, "answer", { body: body.trim(), rowVersion: seen }, reason), (r) => {
    done("답변을 저장했습니다.")(r);
    setText(null);
  });
  const reveal = useDetailAction(queryKey, LISTS, () => questionCall("POST", d.questionId, "show", { rowVersion: d.rowVersion }, reason), done("다시 보이게 했습니다."));
  return (
    <>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SectionCard title="질문" tools={<>
        {hide.shown && hide.allowed && <button type="button" className={styles.toolSmall} onClick={() => setHiding(true)}>숨기기</button>}
        {show.shown && show.allowed && <button type="button" className={styles.toolSmall} disabled={reveal.isPending} onClick={() => reveal.mutate(undefined)}>다시 보이기</button>}
      </>}>
        {reveal.error ? <p className={form.alert} role="alert">{errorText(reveal.error)}</p> : null}
        <p className={own.text}>{d.question}</p>
        <div className={styles.gapTop}>
          <InfoList rows={[
            ["공개", d.secret ? "비밀글 (쓴 고객에게만 보임)" : "모두에게 보임"], ["유형", label(QUESTION_TYPE, d.type)], ["상품", <>{d.productName} ({d.styleNo}){[d.colorName, d.skuNo].filter(Boolean).map((x) => ` · ${x}`)}</>],
            ["회원번호", !d.memberNo ? "-" : can(me, "MBR_MEMBER") ? <Link to={`/members/${d.memberNo}`}>{d.memberNo}</Link> : d.memberNo], ["구매", d.purchased ? "이 상품을 받은 적이 있음" : "구매 기록 없음"],
            ["쓴 때", `${dateTime(d.createdAt)}${d.questionEditedAt ? ` (고침 ${dateTime(d.questionEditedAt)})` : ""}`],
            ...(d.hiddenReason ? [["숨김", `${label(QUESTION_HIDDEN_REASON, d.hiddenReason)}${d.hiddenDetail ? ` · ${d.hiddenDetail}` : ""}${d.hiddenAt ? ` · ${dateTime(d.hiddenAt)}` : ""}`] as [string, string]] : []),
          ]} />
        </div>
      </SectionCard>
      <SectionCard title="답변">
        {d.answeredAt && <p className={form.small}>{d.answeredByName} · {dateTime(d.answeredAt)}{d.answerEditedAt ? ` (고침 ${dateTime(d.answerEditedAt)})` : ""}</p>}
        {!answer.allowed ? <><p className={own.text}>{d.answer ?? "답변이 없습니다."}</p>{answer.why && <p className={form.small}>{answer.why}</p>}</> : (
          <form className={own.form} aria-label="답변 쓰기" onSubmit={(e) => { e.preventDefault(); if (body.trim() && !stale) save.mutate(undefined); }}>
            <label className={form.field}>
              <span>답변</span>
              <textarea className={form.control} rows={6} maxLength={5000} value={body} onChange={(e) => { if (text === null) setSeen(d.rowVersion); setText(e.target.value); }} />
            </label>
            {!d.secret && <p className={form.small}>이 답변은 모든 고객에게 보입니다. 이름, 주문번호, 연락처를 쓰지 마세요.</p>}
            {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}</p> : null}
            {stale && (
              <div className={form.alert} role="alert">
                <p>그사이 이 질문이 바뀌었습니다. 위의 내용과 지금 저장된 답변을 확인하세요.</p>
                {d.answer && <blockquote className={own.quote}>{d.answer}</blockquote>}
                <button type="button" className={styles.toolSmall} onClick={() => setSeen(d.rowVersion)}>확인했고, 내가 쓴 글로 저장하겠습니다</button>
              </div>
            )}
            <div><button type="submit" className={styles.search} disabled={!body.trim() || body === (d.answer ?? "") || stale || save.isPending}>{save.isPending ? "저장 중…" : "답변 저장"}</button></div>
          </form>
        )}
      </SectionCard>
      {hiding && <HideDialog d={d} queryKey={queryKey} reason={reason} onClose={() => setHiding(false)} onDone={(r) => { done("질문을 숨겼습니다.")(r); setHiding(false); }} />}
    </>
  );
}

function HideDialog({ d, queryKey, reason, onClose, onDone }: { d: QuestionDetail; queryKey: unknown[]; reason: AccessReason; onClose: () => void; onDone: (r: QuestionDetail) => void }) {
  const [why, setWhy] = useState("");
  const [detail, setDetail] = useState("");
  const m = useDetailAction(queryKey, LISTS, () => questionCall("POST", d.questionId, "hide", { reason: why, detail: detail.trim() || null, rowVersion: d.rowVersion }, reason), onDone);
  return (
    <FormDialog id="question-hide" title="질문 숨기기" okText="숨기기" ok={why !== "" && (why !== "OTHER" || detail.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>상품 화면에서 질문과 답변이 함께 사라집니다. 쓴 고객은 숨긴 까닭을 볼 수 있습니다.</p>
      <SelectField label="까닭 (필수)" value={why} onChange={setWhy} empty="고르세요" list={QUESTION_HIDDEN_REASON.filter(([c]) => c !== "WRITER_REQUEST")} />
      <MemoField label={why === "OTHER" ? "설명 (필수)" : "설명"} value={detail} onChange={setDetail} maxLength={167} />
    </FormDialog>
  );
}
