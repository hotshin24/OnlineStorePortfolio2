import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { Loading } from "../../components/ui/Loading";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchBreach, INCIDENT_FIELDS, STEP_NAME, type BreachStep } from "../../lib/breaches";
import { dt } from "../../lib/audit";
import { SendDialog, StepDialog, TargetDialog } from "./BreachDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 유출 사고 상세: 사고 내용(등록 단계 8칸), 통지(대상 올리기 WRITE → 발송 APPROVE, 올린 사람은 못 보냄), 단계 기록 (IM-898 A·IM-899 A, 화면 IM-902 A)
export function BreachDetailPage() {
  const { incidentNo = "" } = useParams();
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["breach", incidentNo], queryFn: () => fetchBreach(incidentNo) });
  const [open, setOpen] = useState<"" | "target" | "send" | "step">("");
  const [notice, setNotice] = useState("");
  const back = <Link className={styles.back} to="/pii-breaches">← 사고 목록</Link>;
  if (q.isError) return (<>{back}<p className={form.alert} role="alert">{errorText(q.error)}</p></>);
  if (!q.data) return (<>{back}<Loading /></>);
  const d = q.data;
  const first = d.steps.find((s) => s.step === "DETECTED");
  const lastRequest = [...d.steps].reverse().find((s) => s.step === "NOTICE_REQUESTED");
  const sentStep = d.steps.find((s) => s.step === "NOTICE_SENT");
  const write = can(me, "SYS_PII_BREACH", "WRITE");
  const approve = can(me, "SYS_PII_BREACH", "APPROVE");
  const mine = me && d.pendingRequestedBy === me.adminUserId;
  const done = (t: string) => { setOpen(""); setNotice(t); void q.refetch(); };
  return (
    <>
      {back}
      <div className={styles.pageHead}>
        <h1 className={styles.title}>{d.incidentNo} {first ? `· ${String(first.ref.title ?? "")}` : ""}
          <span className={d.sent ? table.badge : table.badgeStrong}>{d.sent ? "통지 보냄" : "통지 전"}</span></h1>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={styles.grid}>
        <SectionCard title="사고 내용 (개인정보 보호법 34조 1항 통지 항목)">
          <dl className={table.dl}>
            <dt>인지 일자</dt><dd>{String(first?.ref.detectedDt ?? "-")}</dd>
            {INCIDENT_FIELDS.map(([k, n]) => (<FieldRow key={k} name={n} value={first?.ref[k]} />))}
            <dt>등록</dt><dd>{first ? `${dt(first.loggedAt)} · ${first.adminNm ?? first.adminUserId}` : "-"}</dd>
          </dl>
        </SectionCard>
        <SectionCard title="통지">
          <dl className={table.dl}>
            <dt>대상</dt>
            <dd>{d.pendingTargetCnt == null ? "아직 올리지 않음" : `${d.pendingTargetCnt.toLocaleString()}명`}
              {lastRequest && ` (${dt(lastRequest.loggedAt)} · ${lastRequest.adminNm ?? lastRequest.adminUserId})`}</dd>
            {lastRequest && Array.isArray(lastRequest.ref.unknownMemberNos) && (lastRequest.ref.unknownMemberNos as string[]).length > 0 && (
              <><dt>없는 회원번호</dt><dd>{(lastRequest.ref.unknownMemberNos as string[]).join(", ")}</dd></>
            )}
            <dt>발송</dt><dd>{sentStep ? `${dt(sentStep.loggedAt)} · ${sentStep.adminNm ?? sentStep.adminUserId} · ${String(sentStep.ref.requestedCnt ?? "-")}명` : "보내지 않음"}</dd>
          </dl>
          {!d.sent && (
            <div className={styles.buttons}>
              {write && <button type="button" className={styles.tool} onClick={() => setOpen("target")}>{d.pendingTargetCnt == null ? "통지 대상 올리기" : "통지 대상 다시 올리기"}</button>}
              {approve && d.pendingTargetCnt != null && (
                <button type="button" className={styles.tool} disabled={!!mine} onClick={() => setOpen("send")}>통지 보내기</button>
              )}
            </div>
          )}
          {!d.sent && approve && mine && <p className={form.small}>대상을 올린 관리자는 보낼 수 없습니다. 다른 최고 관리자가 확인하고 보냅니다.</p>}
          {d.sent && <p className={form.small}>이미 통지를 보냈습니다. 다른 대상은 새 사고로 등록합니다.</p>}
        </SectionCard>
      </div>
      <SectionCard title="단계 기록" tools={write ? <button type="button" className={styles.toolSmall} onClick={() => setOpen("step")}>단계 기록</button> : undefined}>
        <div className={table.wrap}>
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
      {open === "target" && <TargetDialog incidentNo={d.incidentNo} onClose={() => setOpen("")} onDone={done} />}
      {open === "send" && d.pendingTargetCnt != null && <SendDialog incidentNo={d.incidentNo} targetCnt={d.pendingTargetCnt} onClose={() => setOpen("")} onDone={done} />}
      {open === "step" && <StepDialog incidentNo={d.incidentNo} onClose={() => setOpen("")} onDone={done} />}
    </>
  );
}

function FieldRow({ name, value }: { name: string; value: unknown }) {
  return (<><dt>{name}</dt><dd className={styles.lines}>{String(value ?? "-")}</dd></>);
}

function summary(s: BreachStep): string {
  const r = s.ref;
  if (s.step === "DETECTED") return `인지 ${String(r.detectedDt ?? "")} · ${String(r.title ?? "")}`;
  if (s.step === "NOTICE_REQUESTED") {
    const n = Array.isArray(r.targetMemberIds) ? r.targetMemberIds.length : 0;
    const logs = Array.isArray(r.downloadAccessLogIds) ? r.downloadAccessLogIds.length : 0;
    return `대상 ${n.toLocaleString()}명${logs ? ` (다운로드 기록 ${logs}건 포함)` : ""}`;
  }
  if (s.step === "NOTICE_SENT") return `통지 요청 ${String(r.requestedCnt ?? "-")}명`;
  return String(r.memo ?? "-");
}
