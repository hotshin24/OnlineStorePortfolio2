import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { Loading } from "../../components/ui/Loading";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { CONTENT_FIELDS, DELAY_FOR, DELAY_REASON, fetchBreach, LEAK_STATUS, NOTICE_KIND, STEP_NAME, type BreachDetail, type BreachStep, type DelayFor, type DelayReason, type LeakStatus, type NoticeKind } from "../../lib/breaches";
import { dt } from "../../lib/audit";
import { num, shortDateTime } from "../../lib/format";
import { AssignDialog, ContentDialog, SendDialog, StatusDialog, StepDialog, TargetDialog } from "./BreachDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

type Open = "" | "target" | "send" | "step" | "DELAY_REASON" | "ADDITIONAL_FOUND" | "content" | "assign" | "CONFIRMED" | "NOT_LEAKED";

/** 서버 시각(한국)까지 남은 시간. 지났는지는 서버의 판단을 쓴다 */
const hoursLeft = (at: string) => Math.max(0, Math.floor((Date.parse(`${at.slice(0, 19)}+09:00`) - Date.now()) / 3_600_000));

// 유출 사고 상세 (IM-898 A·IM-899 A, 화면 IM-902 A, STB-99 유출화면-1 A): 상태와 기한, 통지 내용 8칸, 통지(대상 올리기 WRITE → 발송 APPROVE, 올린 사람은 못 보냄), 보낸 통지, 단계 기록
export function BreachDetailPage() {
  const { incidentNo = "" } = useParams();
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["breach", incidentNo], queryFn: () => fetchBreach(incidentNo) });
  const [open, setOpen] = useState<Open>("");
  const [notice, setNotice] = useState("");
  const back = <Link className={styles.back} to="/pii-breaches">← 사고 목록</Link>;
  if (q.isError) return (<>{back}<p className={form.alert} role="alert">{errorText(q.error)}</p></>);
  if (!q.data) return (<>{back}<Loading /></>);
  const d = q.data, p = d.pending;
  const title = d.steps.find((s) => s.step === "DETECTED")?.ref.title;
  const write = !d.closed && can(me, "SYS_PII_BREACH", "WRITE"), approve = !d.closed && can(me, "SYS_PII_BREACH", "APPROVE");
  const mine = !!p && !!me && p.requestedBy === me.adminUserId;
  const requested = [...d.steps].reverse().find((s) => s.step === "NOTICE_REQUESTED");
  const unknown = p && Array.isArray(requested?.ref.unknownMemberNos) ? (requested.ref.unknownMemberNos as string[]) : [];
  const missing = Object.entries(d.missingItems).filter(([, v]) => v && v.length > 0) as [NoticeKind, string[]][];
  const close = () => setOpen("");
  const done = (t: string) => { close(); setNotice(t); void q.refetch(); };
  const stale = () => void q.refetch();
  return (
    <>
      {back}
      <div className={styles.pageHead}>
        <h1 className={styles.title}>{d.incidentNo} · {String(title ?? "")} <span className={table.badgeStrong}>{LEAK_STATUS[d.leakStatus]}</span>{d.closed && <> <span className={table.badge}>종결</span></>}</h1>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {d.closed && <p className={form.notice} role="note">종결한 사고입니다. 더 고치거나 보낼 수 없습니다.</p>}
      <div className={styles.grid}>
        <SectionCard title="상태와 기한" tools={write ? <button type="button" className={styles.toolSmall} onClick={() => setOpen("assign")}>담당자 바꾸기</button> : undefined}>
          <dl className={table.dl}>
            <dt>처음 안 때</dt><dd>{dt(d.detectedAt)}</dd>
            <dt>유출을 의심한 때</dt><dd>{d.suspectedAt ? dt(d.suspectedAt) : "-"}</dd>
            <dt>유출을 확정한 때</dt><dd>{d.confirmedAt ? dt(d.confirmedAt) : d.leakStatus === "CONFIRMED" ? "기록 없음" : "-"}</dd>
            <dt>추가로 확인한 때</dt><dd>{d.lastFoundAt ? dt(d.lastFoundAt) : "-"}</dd>
            <dt>담당자</dt><dd>{d.responsibleAdminNm ?? d.responsibleAdminUserId ?? "-"}</dd>
          </dl>
          <Dues d={d} />
          {d.delayReasonMissing.length > 0 && (
            <p className={form.alert} role="note">{d.delayReasonMissing.map((x) => DELAY_FOR[x]).join(", ")}의 72시간을 넘겼는데 늦은 까닭이 없습니다. 통지는 까닭이 없어도 보낼 수 있습니다.{write && <> <button type="button" className={styles.toolSmall} onClick={() => setOpen("DELAY_REASON")}>늦은 까닭 남기기</button></>}</p>
          )}
          {write && d.leakStatus === "SUSPECTED" && (
            <div className={`${styles.buttons} ${styles.gapTop}`}>
              <button type="button" className={styles.tool} onClick={() => setOpen("CONFIRMED")}>유출로 확정</button>
              <button type="button" className={styles.tool} onClick={() => setOpen("NOT_LEAKED")}>유출 아님으로 확인</button>
            </div>
          )}
        </SectionCard>
        <SectionCard title="통지">
          {p ? (
            <>
              <dl className={table.dl}>
                <dt>올린 통지</dt><dd>{NOTICE_KIND[p.kind]}</dd>
                <dt>대상</dt><dd>{num(p.targetCnt)}명{requested && ` (${dt(requested.loggedAt)} · ${requested.adminNm ?? requested.adminUserId})`}</dd>
                {p.unreachableCnt > 0 && <><dt>연락할 수 없는 회원</dt><dd>{num(p.unreachableCnt)}명 (탈퇴해 연락처가 없음)</dd></>}
                {unknown.length > 0 && <><dt>없는 회원번호</dt><dd>{unknown.join(", ")}</dd></>}
              </dl>
              {!p.usable && <p className={form.alert} role="note">대상을 올린 뒤 통지 내용이나 상태가 바뀌었습니다. 대상을 다시 올려 주세요.</p>}
            </>
          ) : <p>올려 둔 대상이 없습니다.</p>}
          <div className={`${styles.buttons} ${styles.gapTop}`}>
            {write && d.allowedKinds.length > 0 && <button type="button" className={styles.tool} onClick={() => setOpen("target")}>{p ? "통지 대상 다시 올리기" : "통지 대상 올리기"}</button>}
            {write && d.allowedKinds.includes("ADDITIONAL") && <button type="button" className={styles.tool} onClick={() => setOpen("ADDITIONAL_FOUND")}>추가로 확인함</button>}
            {approve && p && <button type="button" className={styles.tool} disabled={mine || !p.usable} onClick={() => setOpen("send")}>통지 보내기</button>}
          </div>
          {approve && mine && <p className={form.small}>대상을 올린 관리자는 보낼 수 없습니다. 다른 최고 관리자가 확인하고 보냅니다.</p>}
          {d.awaitingResultCnt > 0 && d.leakStatus !== "SUSPECTED" && <p className={form.alert} role="note">의심 통지를 받고 결과를 아직 받지 못한 회원이 {num(d.awaitingResultCnt)}명입니다. 확정 대상에 잘못 올렸다가 뺀 회원에게는 유출 아님 통지도 가지 않으니, 홈페이지에 게시하거나 따로 연락하고 단계로 남기세요.</p>}
          {!!p?.unreachableCnt && <p className={form.small}>연락할 수 없는 회원이 있으면 홈페이지에 30일 이상 게시해야 합니다. 지금은 게시 화면이 없어 따로 올리고 단계로 남깁니다.</p>}
        </SectionCard>
      </div>
      <SectionCard title="통지 내용" tools={write ? <button type="button" className={styles.toolSmall} onClick={() => setOpen("content")}>내용 고치기</button> : undefined}>
        {missing.map(([k, v]) => <p key={k} className={form.alert} role="note">{NOTICE_KIND[k]}에 빠진 항목: {v.join(", ")}. 채워야 대상을 올릴 수 있습니다.</p>)}
        <dl className={table.dl}>{CONTENT_FIELDS.map(([k, n]) => <Field key={k} name={n} value={d.content[k]} />)}</dl>
      </SectionCard>
      <SectionCard title="보낸 통지">
        <div className={table.wrap} role="group" aria-label="보낸 통지" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">차수</th><th scope="col">종류</th><th scope="col" className={table.nowrap}>보낸 때</th><th scope="col" className={table.num}>대상</th><th scope="col" className={table.num}>도달</th><th scope="col" className={table.num}>기다림</th><th scope="col" className={table.num}>실패</th></tr></thead>
            <tbody>
              {d.notices.length === 0 && <tr><td colSpan={7} className={table.empty}>보낸 통지가 없습니다.</td></tr>}
              {d.notices.map((n) => <tr key={n.noticeSn}><td>{n.noticeSn}</td><td className={table.nowrap}>{NOTICE_KIND[n.kind]}</td><td className={table.nowrap}>{dt(n.sentAt)}</td><td className={table.num}>{num(n.requestedCnt)}</td><td className={table.num}>{num(n.deliveredCnt)}</td><td className={table.num}>{num(n.waitingCnt)}</td><td className={table.num}>{num(n.failedCnt)}</td></tr>)}
            </tbody>
          </table>
        </div>
        <p className={form.small}>도달·기다림·실패는 회원마다 마지막 시도의 결과입니다. 같은 통지를 여러 번에 나눠 보냈으면 그 통지 전체의 수입니다. 이메일은 업체가 접수한 것까지만 압니다.</p>
      </SectionCard>
      <SectionCard title="단계 기록" tools={write ? <button type="button" className={styles.toolSmall} onClick={() => setOpen("step")}>단계 기록</button> : undefined}>
        <div className={table.wrap} role="group" aria-label="단계 기록" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th className={table.nowrap}>일시</th><th className={table.nowrap}>단계</th><th className={table.nowrap}>관리자</th><th>내용</th></tr></thead>
            <tbody>
              {d.steps.map((s) => (
                <tr key={s.adminActionLogId}>
                  <td className={table.nowrap}>{dt(s.loggedAt)}</td><td className={table.nowrap}>{STEP_NAME[s.step] ?? s.step}</td>
                  <td className={table.nowrap}>{s.adminNm ?? s.adminUserId}</td><td>{summary(s)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {open === "target" && <TargetDialog d={d} onClose={close} onDone={done} />}
      {open === "send" && p && <SendDialog d={d} pending={p} onClose={close} onDone={done} onStale={stale} />}
      {(open === "step" || open === "DELAY_REASON" || open === "ADDITIONAL_FOUND") && <StepDialog key={open} d={d} first={open === "step" ? "" : open} onClose={close} onDone={done} />}
      {open === "content" && <ContentDialog d={d} onClose={close} onDone={done} />}
      {open === "assign" && <AssignDialog d={d} onClose={close} onDone={done} />}
      {(open === "CONFIRMED" || open === "NOT_LEAKED") && <StatusDialog d={d} to={open} onClose={close} onDone={done} />}
    </>
  );
}

function Dues({ d }: { d: BreachDetail }) {
  return (
    <>
      <div className={`${table.wrap} ${styles.gapTop}`} role="group" aria-label="통지 기한" tabIndex={0}>
        <table className={table.table}>
          <thead><tr><th scope="col">할 일</th><th scope="col">기한</th><th scope="col">한 때</th><th scope="col">상태</th></tr></thead>
          <tbody>
            {d.dues.map((x) => <DueRow key={x.kind} name={NOTICE_KIND[x.kind]} dueAt={x.dueAt} doneAt={x.sentAt} overdue={x.overdue} now={x.kind === "NOT_LEAKED" || x.kind === "ADDITIONAL"} />)}
            {d.reportDueAt && <DueRow name="기관 신고 (대상일 때)" dueAt={d.reportDueAt} doneAt={d.reportedAt} overdue={d.reportedAt ? d.reportedAt > d.reportDueAt : hoursLeft(d.reportDueAt) === 0} />}
          </tbody>
        </table>
      </div>
      <p className={form.small}>기한은 모두 처음 안 때부터 72시간입니다. 유출을 확정했다고 다시 세지 않습니다. 추가로 확인한 것과 유출 아님은 확인한 즉시 알립니다.</p>
      <p className={form.small}>기관 신고는 1천 명 이상, 민감정보나 고유식별정보, 외부의 불법 접근일 때 72시간 안에 합니다. 신고한 뒤 단계로 남깁니다.</p>
    </>
  );
}

function DueRow({ name, dueAt, doneAt, overdue, now }: { name: string; dueAt: string; doneAt: string | null; overdue: boolean; now?: boolean }) {
  return (
    <tr>
      <th scope="row">{name}</th><td className={table.nowrap}>{now ? "확인한 즉시" : `${shortDateTime(dueAt)}까지`}</td><td className={table.nowrap}>{doneAt ? shortDateTime(doneAt) : "아직"}</td>
      <td className={table.nowrap}>{doneAt ? (now || !overdue ? "✓ 함" : "▲ 늦게 함") : now ? <span className={table.badgeStrong}>지금 보내야 함</span> : overdue ? <span className={table.badgeStrong}>기한 지남</span> : `남음 ${num(hoursLeft(dueAt))}시간`}</td>
    </tr>
  );
}

function Field({ name, value }: { name: string; value: string | undefined }) {
  return (<><dt>{name}</dt><dd className={styles.lines}>{value ?? "(비어 있음)"}</dd></>);
}

function summary(s: BreachStep): string {
  const r = s.ref, kind = NOTICE_KIND[(r.noticeKind ?? "CONFIRMED") as NoticeKind];
  switch (s.step) {
    case "DETECTED": return `${LEAK_STATUS[(r.leakStatus ?? "CONFIRMED") as LeakStatus]} · ${String(r.title ?? "")}`;
    case "CONTENT_UPDATED": return `고친 항목: ${CONTENT_FIELDS.filter(([k]) => k in r).map(([, n]) => n).join(", ")}`;
    case "STATUS_CHANGED": return `${LEAK_STATUS[r.leakStatus as LeakStatus]}: ${String(r.memo ?? "")}`;
    case "ASSIGNED": return `새 담당자: 관리자 ${String(r.responsibleAdminUserId)}번`;
    case "NOTICE_REQUESTED": return `${kind} 대상 ${num(Number(r.targetCnt ?? 0))}명${r.alreadyNotifiedCnt ? ` (이미 보낸 ${num(Number(r.alreadyNotifiedCnt))}명은 뺌)` : ""}${r.allConfirmedSent ? " · 유출된 회원에게 확정 통지를 모두 보냈다고 확인함" : ""}`;
    case "NOTICE_SENT": return `${kind} ${num(Number(r.requestedCnt ?? 0))}명${r.late ? " · 72시간을 넘겨 보냄" : ""}`;
    case "DELAY_REASON": return `${DELAY_FOR[r.delayFor as DelayFor] ?? "통지"} · ${DELAY_REASON[r.delayReasonCd as DelayReason] ?? "종류 기록 없음"}: ${String(r.memo ?? "")}`;
    case "ADDITIONAL_FOUND": return `${String(r.foundAt ?? "").slice(0, 16).replace("T", " ")}에 확인: ${String(r.memo ?? "")}`;
    default: return String(r.memo ?? "-");
  }
}
