import { useRef, useState, type ReactNode } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { INQUIRY_ABUSE_REASON, INQUIRY_CLOSE_REASON, INQUIRY_KIND, INQUIRY_STATUS, INQUIRY_TYPE, INQUIRY_WRITER, label, REQUEST_CHANNEL, SALES_CHANNEL } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { reasonReady, useAccessReason, type AccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { eventText, fetchInquiry, inquiryCall, useDetailAction, type InquiryDetail, type InquiryMessage } from "../../lib/inquiries";
import { can, useMe } from "../../lib/session";
import { LegalRequestPanel } from "./LegalRequestPanel";
import { AbuseMarkDialog, AbuseUnmarkDialog, AssignDialog, CloseDialog, DeleteFileDialog, HideMessageDialog, HoldDialog, PhotoDialog } from "./InquiryDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Inquiries.module.css";

// 1:1 문의 상세 (22번, 태그 트리 09 2-3, IM-1412 A: 답변 칸은 글 아래에 늘 둔다). 고객 글은 글자 그대로 보인다(HTML로 그리지 않음).
const LISTS = ["inquiries", "inquiryCounts"];
type Open = { k: "assign" | "close" | "hold" | "abuse" | "abuseRemove" } | { k: "hide"; id: number } | { k: "photo" | "delete"; id: number; no: number } | null;

export function InquiryDetailPage() {
  const { id = "" } = useParams();
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  const key = ["inquiry", id, reason?.code, reason?.desc];
  const { data: d, error } = useQuery({ queryKey: key, queryFn: () => fetchInquiry(id, reason!), enabled: ready });
  const title = (
    <>
      <Link to="/inquiries" className={styles.back}>← 문의 목록</Link>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <h1 className={styles.title}>{d ? <>{d.title} <span className={table.badge}>{label(INQUIRY_STATUS, d.status)}</span>{d.abuse && <> <span className={table.badgeStrong}>악성 표시</span></>}</> : "문의"}</h1>
        <AccessReasonBar />
      </div>
    </>
  );
  if (!ready) return <>{title}<p className={form.small}>열람 사유를 고르면 내용이 보입니다.</p></>;
  if (error && !d) return <>{title}<p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "문의를 찾을 수 없습니다. 탈퇴한 회원의 문의는 이 화면에서 볼 수 없습니다." : errorText(error)}</p></>;
  if (!d) return <>{title}<Loading /></>;
  return <>{title}{error && <p className={form.alert} role="alert">{errorText(error)}</p>}<Body key={d.inquiryId} d={d} queryKey={key} reason={reason} /></>;
}

function Body({ d, queryKey, reason }: { d: InquiryDetail; queryKey: unknown[]; reason: AccessReason }) {
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  // 답변을 쓰기 시작할 때 본 판. 그사이 고객의 새 글이나 다른 상담원의 처리로 판이 바뀌면 확인을 받은 뒤에만 보낸다
  const [seen, setSeen] = useState(d.rowVersion);
  const [fixing, setFixing] = useState<number | null>(null);
  // 창 밖의 처리(답변, 보류 풀기)가 늦게 끝나도 그사이 연 창은 닫지 않는다. 닫으면 그 창의 오류를 못 보고 된 줄 안다
  const done = (text: string) => (r: InquiryDetail) => {
    setSeen((v) => (v >= r.rowVersion - 1 ? r.rowVersion : v));   // 아직 확인하지 않은 고객의 새 글이 있으면 그대로 두어 경고를 남긴다
    setNotice(text);
  };
  const closing = (text: string) => (r: InquiryDetail) => {
    done(text)(r);
    setOpen(null);
  };
  const act = (n: string) => actionOf(d.actions, n);
  const button = (n: string, text: ReactNode, k: "assign" | "close" | "hold" | "abuse" | "abuseRemove") => act(n).shown && <button type="button" className={styles.toolSmall} disabled={!act(n).allowed} onClick={() => setOpen({ k })}>{text}</button>;
  const blocked = ["ASSIGN", "CLOSE", "AUTO_CLOSE_HOLD"].map((n) => act(n)).find((a) => a.shown && !a.allowed);
  const photos = d.messages.flatMap((m) => m.photos);
  const dialog = { d, queryKey, reason, onClose: () => setOpen(null) };
  const release = useDetailAction(queryKey, LISTS, () => inquiryCall(d.inquiryId, "auto-close-hold", { reason: null, rowVersion: d.rowVersion }, reason), done("자동 종료 보류를 풀었습니다."));
  const link = (menu: string, to: string, text: string) => (can(me, menu) ? <Link to={to}>{text}</Link> : text);

  return (
    <>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {release.error ? <p className={form.alert} role="alert">{errorText(release.error)}</p> : null}
      <div className={own.columns}>
        <div className={own.talk}>
          <section aria-label="주고받은 글">
            <ol className={own.messages}>
              {d.messages.map((m) => (
                <Message key={m.messageId} m={m} d={d} photoNo={(pid) => photos.findIndex((p) => p.attachmentId === pid) + 1} onOpen={setOpen} onFix={act("ANSWER").allowed ? () => { setFixing(m.messageId); document.getElementById("inquiry-answer")?.focus(); } : undefined} />
              ))}
            </ol>
          </section>
          <AnswerForm d={d} queryKey={queryKey} reason={reason} seen={seen} onSeen={() => setSeen(d.rowVersion)} fixing={fixing} onFixEnd={() => setFixing(null)} onDone={(text) => done(text)} />
        </div>
        <div className={own.side}>
          <SectionCard title="처리" tools={<>{button("ASSIGN", d.assignedAdminUserId ? "담당 바꾸기" : "담당 정하기", "assign")}{button("CLOSE", "문의 끝내기", "close")}
            {!d.autoCloseHoldReason ? button("AUTO_CLOSE_HOLD", "자동 종료 보류", "hold") : act("AUTO_CLOSE_HOLD").shown && <button type="button" className={styles.toolSmall} disabled={!act("AUTO_CLOSE_HOLD").allowed || release.isPending} onClick={() => release.mutate(undefined)}>보류 풀기</button>}
            {d.abuse ? button("ABUSE_UNMARK", "악성 표시 거두기", "abuseRemove") : button("ABUSE_MARK", "악성 표시", "abuse")}</>}>
            {blocked && <p className={form.small}>{blocked.why}</p>}
            <InfoList rows={[
              ["문의 번호", d.inquiryNo], ["유형", `${label(INQUIRY_TYPE, d.type)}${d.kind === "GENERAL" ? "" : ` · ${label(INQUIRY_KIND, d.kind)}`}`], ["접수", dateTime(d.receivedAt)], [d.legalRequest ? "법정 답변 기한" : "답변 목표", dateTime(d.legalRequest ? d.legalRequest.legalDueAt : d.dueAt)], ["첫 답변", d.firstRespondedAt ? dateTime(d.firstRespondedAt) : "아직 없음"],
              ["담당", d.assignedAdminName ? `${d.assignedAdminName}${d.assignedAt ? ` (${dateTime(d.assignedAt)})` : ""}` : "없음"],
              ...(d.closedAt ? [["끝난 때", `${dateTime(d.closedAt)}${d.closeReason ? ` · ${label(INQUIRY_CLOSE_REASON, d.closeReason)}` : ""}`] as [string, string]] : []),
              ...(d.autoCloseHoldReason ? [["자동 종료", `보류: ${d.autoCloseHoldReason}`] as [string, string]] : []),
              ...(d.abuse ? [["악성 표시", <>{label(INQUIRY_ABUSE_REASON, d.abuse.reason)}{d.abuse.detail && ` · ${d.abuse.detail}`}<div className={styles.muted}><a href={`#message-${d.abuse.messageId}`}>그 글 보기</a> · {d.abuse.markedByName ?? "-"} · {dateTime(d.abuse.markedAt)}</div></>] as [string, ReactNode]] : []),
            ]} />
          </SectionCard>
          <LegalRequestPanel d={d} queryKey={queryKey} reason={reason} />
          <SectionCard title="고객과 주문">
            <InfoList rows={[
              ["회원번호", d.memberNo ? link("MBR_MEMBER", `/members/${d.memberNo}`, d.memberNo) : "-"], ["주문번호", d.orderNo ? link("ORD_ORDER", `/orders/${d.orderNo}`, d.orderNo) : "-"], ...(d.claimNo ? [["반품 번호", d.claimNo] as [string, string]] : []),
              ["상품", d.productName ? `${d.productName}${d.styleNo ? ` (${d.styleNo})` : ""}` : "-"], ["접수 경로", [label(REQUEST_CHANNEL, d.requestChannel), d.salesChannel && label(SALES_CHANNEL, d.salesChannel)].filter(Boolean).join(" · ")], ...(d.parentInquiryNo ? [["이어진 문의", d.parentInquiryNo] as [string, string]] : []),
            ]} />
            {d.deliveryReport && d.deliveryReport.length > 0 && (
              <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="배송 신고">
                <table className={table.table}>
                  <thead><tr><th>상품</th><th>사이즈</th><th>신고</th><th>수량</th></tr></thead>
                  <tbody>{d.deliveryReport.map((x, i) => <tr key={i}><td>{x.productName ?? "-"}</td><td className={table.nowrap}>{x.sizeName ?? "-"}</td><td className={table.nowrap}>{x.kind === "SHORTAGE" ? "받지 못함" : "훼손"}</td><td>{num(x.qty)}</td></tr>)}</tbody>
                </table>
              </div>
            )}
          </SectionCard>
          {d.satisfaction && (
            <SectionCard title="상담 만족도">
              {d.satisfaction.score != null ? <InfoList rows={[["점수", `${d.satisfaction.score}점 (5점 가운데)`], ["의견", d.satisfaction.comment ? <span className={own.text}>{d.satisfaction.comment}</span> : "없음"], ["남긴 때", dateTime(d.satisfaction.submittedAt)]]} />
                : <p className={styles.muted}>{d.satisfaction.until ? `아직 남기지 않았습니다. ${dateTime(d.satisfaction.until)}까지 남길 수 있습니다.` : "남기지 않았습니다."}</p>}
            </SectionCard>
          )}
          <SectionCard title="이 회원의 다른 문의">
            {d.otherInquiries.length === 0 ? <p className={styles.muted}>없습니다.</p> : (
              <ul className={own.others}>{d.otherInquiries.map((x) => <li key={x.inquiryId}><Link to={`/inquiries/${x.inquiryId}`}>{x.title}</Link><span className={styles.muted}>{dateTime(x.receivedAt)} · {label(INQUIRY_STATUS, x.status)}</span></li>)}</ul>
            )}
          </SectionCard>
          <details className={styles.card}>
            <summary>상태 이력 {num(d.history.length)}건</summary>
            <ul className={own.others}>{d.history.map((h, i) => <li key={i}>{h.beforeStatus ? `${label(INQUIRY_STATUS, h.beforeStatus)} → ` : ""}{label(INQUIRY_STATUS, h.afterStatus)}<span className={styles.muted}>{dateTime(h.at)} · {h.byType === "ADMIN" ? "관리자" : h.byType === "MEMBER" ? "고객" : "자동"}</span></li>)}</ul>
          </details>
        </div>
      </div>
      {open?.k === "assign" && <AssignDialog {...dialog} onDone={closing("담당을 정했습니다.")} />}
      {open?.k === "close" && <CloseDialog {...dialog} onDone={closing("문의를 끝냈습니다.")} />}
      {open?.k === "hold" && <HoldDialog {...dialog} onDone={closing("자동 종료를 보류했습니다.")} />}
      {open?.k === "abuse" && <AbuseMarkDialog {...dialog} onDone={closing("악성 표시를 남겼습니다. 고객에게는 보이지 않습니다.")} />}
      {open?.k === "abuseRemove" && <AbuseUnmarkDialog {...dialog} onDone={closing("악성 표시를 거두었습니다.")} />}
      {open?.k === "hide" && <HideMessageDialog {...dialog} m={d.messages.find((x) => x.messageId === open.id)!} onDone={closing("고객 화면에서 숨겼습니다.")} />}
      {open?.k === "photo" && <PhotoDialog {...dialog} id={open.id} no={open.no} />}
      {open?.k === "delete" && <DeleteFileDialog {...dialog} id={open.id} no={open.no} onDone={closing("파일을 지웠습니다.")} />}
    </>
  );
}

function Message({ m, d, photoNo, onOpen, onFix }: { m: InquiryMessage; d: InquiryDetail; photoNo: (id: number) => number; onOpen: (o: Open) => void; onFix?: () => void }) {
  const who = m.writer === "AGENT" ? `상담원 ${m.adminName ?? ""}`.trim() : label(INQUIRY_WRITER, m.writer);
  const canDelete = actionOf(d.actions, "DELETE_FILE").allowed;
  return (
    <li id={`message-${m.messageId}`} className={`${own.message} ${m.memo ? own.memo : m.writer === "AGENT" ? own.agent : ""}`}>
      <p className={own.meta}>
        <b>{who}</b> {dateTime(m.sentAt)}
        {m.memo && <span className={table.badgeStrong}>내부 메모, 고객에게 보이지 않음</span>}
        {m.writer === "AGENT" && !m.memo && !m.hiddenAt && <span>{m.customerReadAt ? `고객이 읽음 ${dateTime(m.customerReadAt)}` : "아직 읽지 않음"}</span>}
      </p>
      {m.correctedMessageId && <p className={form.small}><a href={`#message-${m.correctedMessageId}`}>앞의 답변</a>을 바로잡은 글</p>}
      {m.hiddenAt && <p className={form.small}>고객 화면에서 숨김 ({dateTime(m.hiddenAt)}): {m.hiddenReason}</p>}
      <p className={own.text}>{m.writer === "SYSTEM" ? eventText(m) : (m.body ?? "")}</p>
      {(m.roughWords?.length ?? 0) > 0 && <p className={form.small}>거친 말로 표시된 낱말: {m.roughWords!.join(", ")}. 상담원에게만 보입니다. 뜻은 글 전체를 읽고 판단하세요.</p>}
      {m.photos.length > 0 && (
        <ul className={own.files}>
          {m.photos.map((p) => (
            <li key={p.attachmentId}>
              {p.deleted ? <span className={form.small}>사진 {photoNo(p.attachmentId)}: 지운 파일</span> : (
                <>
                  <button type="button" className={styles.toolSmall} onClick={() => onOpen({ k: "photo", id: p.attachmentId, no: photoNo(p.attachmentId) })}>사진 {photoNo(p.attachmentId)} 보기</button>
                  {canDelete && <button type="button" className={form.textLink} onClick={() => onOpen({ k: "delete", id: p.attachmentId, no: photoNo(p.attachmentId) })}>받지 않는 서류로 지우기</button>}
                </>
              )}
            </li>
          ))}
        </ul>
      )}
      <div className={own.acts}>
        {m.writer === "AGENT" && !m.memo && onFix && <button type="button" className={form.textLink} onClick={onFix}>바로잡는 답변 쓰기</button>}
        {m.hideable && actionOf(d.actions, "HIDE_MESSAGE").allowed && <button type="button" className={form.textLink} onClick={() => onOpen({ k: "hide", id: m.messageId })}>고객 화면에서 숨기기</button>}
      </div>
    </li>
  );
}

const MODES = { answer: ["답변", "답변 보내기", "답변을 보냈습니다."], ask: ["되묻기 (고객 답을 기다림)", "되묻기 보내기", "되묻는 글을 보냈습니다."], memo: ["내부 메모 (고객에게 보이지 않음)", "메모 남기기", "메모를 남겼습니다."] } as const;
type Mode = keyof typeof MODES;

function AnswerForm({ d, queryKey, reason, seen, onSeen, fixing, onFixEnd, onDone }: {
  d: InquiryDetail; queryKey: unknown[]; reason: AccessReason; seen: number; onSeen: () => void; fixing: number | null; onFixEnd: () => void; onDone: (text: string) => (r: InquiryDetail) => void;
}) {
  const can = { answer: actionOf(d.actions, "ANSWER"), ask: actionOf(d.actions, "ASK_BACK"), memo: actionOf(d.actions, "MEMO") };
  const [picked, setMode] = useState<Mode>("answer");
  const mode: Mode = can[picked].allowed ? picked : "memo";   // 끝난 문의면 메모만 남길 수 있다
  const [text, setText] = useState("");
  const submittedMode = useRef<Mode>("memo");
  const m = useDetailAction(queryKey, LISTS, () => {
    submittedMode.current = mode;
    return mode === "memo" ? inquiryCall(d.inquiryId, "memos", { body: text.trim() }, reason)
    : inquiryCall(d.inquiryId, "answer", { body: text.trim(), askBack: mode === "ask", correctedMessageId: fixing, rowVersion: seen }, reason);
  }, (r) => {
    onDone(MODES[submittedMode.current][2])(r);
    setText("");
    onFixEnd();
  });
  if (!can.memo.shown) return null;
  const stale = mode !== "memo" && text !== "" && seen !== d.rowVersion;
  return (
    <form className={`${styles.card} ${mode === "memo" ? own.memo : ""} ${own.answer}`} aria-label="답변 쓰기" onSubmit={(e) => { e.preventDefault(); if (text.trim() && !stale && !m.isPending) m.mutate(undefined); }}>
      {!can.answer.allowed && <p className={form.small}>{can.answer.why} 내부 메모만 남길 수 있습니다.</p>}
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>무엇을 쓸까요</legend>
        {(Object.keys(MODES) as Mode[]).map((k) => <label key={k} className={form.check}><input type="radio" name="mode" checked={mode === k} disabled={m.isPending || !can[k].allowed} onChange={() => { setMode(k); if (k === "memo") onFixEnd(); }} />{MODES[k][0]}</label>)}
      </fieldset>
      {fixing !== null && <p className={form.small}>앞의 답변을 바로잡는 글로 보냅니다. <button type="button" className={form.textLink} disabled={m.isPending} onClick={onFixEnd}>그냥 답변으로 쓰기</button></p>}
      <label className={form.field}>
        <span>{mode === "memo" ? "메모" : "고객에게 보낼 글"}</span>
        <textarea disabled={m.isPending} id="inquiry-answer" className={form.control} rows={6} maxLength={5000} value={text} onChange={(e) => { if (text === "") onSeen(); setText(e.target.value); }} />
      </label>
      {mode !== "memo" && <p className={form.small}>신분증 같은 서류를 이메일이나 사진으로 보내 달라고 적지 마세요.</p>}
      {m.error ? <p className={form.alert} role="alert">{errorText(m.error)}{!isApiError(m.error) || m.error.status >= 500 ? " 보내졌는지 위의 글에서 먼저 확인하세요." : ""}</p> : null}
      {stale && (
        <div className={form.alert} role="alert">
          <p>그사이 이 문의가 바뀌었습니다. 위의 새 글과 처리를 확인하세요. 쓴 글은 그대로 있습니다.</p>
          <button type="button" className={styles.toolSmall} onClick={onSeen}>확인했습니다</button>
        </div>
      )}
      <div><button type="submit" className={styles.search} disabled={!text.trim() || stale || m.isPending}>{m.isPending ? "보내는 중…" : MODES[mode][1]}</button></div>
    </form>
  );
}
