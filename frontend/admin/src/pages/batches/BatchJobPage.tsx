import { useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { shortDateTime } from "../../lib/format";
import { FAIL, fetchJob, fetchJobs, type BatchJob } from "../../lib/batches";
import { BATCH_RUN_STATUS, EXECUTION_MEANS, EXECUTION_TRIGGER, OWNER_DOMAIN, label } from "../../config/codes";
import { BatchTabs } from "./BatchTabs";
import { RunDialog, SettingsDialog, UseDialog } from "./BatchDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 14 배치 작업 목록 (설계 운영 ③ 11·13·14, BT-57 A, 구현 IM-429~IM-437·IM-654~IM-657, 화면 IM-716~IM-719).
// 왼쪽 목록(조건은 화면에서 거름) + 오른쪽 상세, 고른 작업은 ?job= (IM-717 A)
type Open = "run" | "settings" | "stop" | "resume" | null;

const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

export function RunBadge({ status }: { status: string | null | undefined }) {
  if (!status) return <span className={styles.muted}>실행 없음</span>;
  return <span className={FAIL.includes(status) ? table.badgeStrong : table.badge}>{label(BATCH_RUN_STATUS, status)}</span>;
}

export function BatchJobPage() {
  const [sp, setSp] = useSearchParams();
  const get = (k: string) => sp.get(k) ?? "";
  const jobCd = get("job");
  const { data: me } = useMe();
  const write = can(me, "SYS_BATCH", "WRITE");
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["batchJobs"], queryFn: fetchJobs });
  const one = useQuery({ queryKey: ["batchJob", jobCd], queryFn: () => fetchJob(jobCd), enabled: jobCd !== "" });
  const j = one.data;
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; });
  const q = get("q").trim().toLowerCase();
  const rows = (list.data ?? []).filter((r) =>
    (!get("domain") || r.ownerDomainCd === get("domain")) && (!get("means") || r.executionMeansCd === get("means"))
    && (!get("purge") || r.piiPurgeYn === "Y") && (!get("failed") || FAIL.includes(r.lastRun?.batchRunStatusCd ?? ""))
    && (!q || r.jobCd.toLowerCase().includes(q) || r.jobNm.toLowerCase().includes(q)));
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const btn = (text: string, k: Open, disabled = false) => (
    <button type="button" className={styles.toolSmall} disabled={disabled} onClick={() => { setNotice(""); setOpen(k); }}>{text}</button>
  );

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>배치</h1></div>
      <BatchTabs />
      <p className={form.small}>작업 행 추가·코드·주기는 Flyway로만 바꿉니다 (BT-9 A). 화면에서는 사용·한도·담당과 수동 실행만 합니다. 실행과 설정은 최고 관리자만 합니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SplitView
        list={
          <>
            <div className={styles.filters}>
              <div className={styles.filterRow}>
                <SelectField label="소유 도메인" value={get("domain")} onChange={(v) => set("domain", v)} list={OWNER_DOMAIN} empty="전체" />
                <SelectField label="실행 수단" value={get("means")} onChange={(v) => set("means", v)} list={EXECUTION_MEANS} empty="전체" />
                <label className={form.field}>
                  <span>코드·이름</span>
                  <input className={form.control} value={get("q")} onChange={(e) => set("q", e.target.value)} />
                </label>
              </div>
              <div className={styles.checks}>
                <label className={form.check}><input type="checkbox" checked={get("purge") === "Y"} onChange={(e) => set("purge", e.target.checked ? "Y" : "")} />개인정보 파기 작업만</label>
                <label className={form.check}><input type="checkbox" checked={get("failed") === "Y"} onChange={(e) => set("failed", e.target.checked ? "Y" : "")} />마지막 실행 실패만</label>
              </div>
            </div>
            <p className={styles.count}>작업 <b>{rows.length}</b>개 <span>전체 {list.data?.length ?? "-"}개</span></p>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>코드 · 이름</th><th className={table.nowrap}>수단</th><th>주기</th><th className={table.nowrap}>마지막 실행</th></tr></thead>
                <tbody>
                  {list.isPending && <LoadingRow cols={4} />}
                  {list.isError && <tr><td colSpan={4} className={table.empty}>{errorText(list.error)}</td></tr>}
                  {list.data && rows.length === 0 && <tr><td colSpan={4} className={table.empty}>조건에 맞는 작업이 없습니다.</td></tr>}
                  {rows.map((r) => (
                    <tr key={r.jobCd} className={`${table.clickable} ${r.jobCd === jobCd ? split.selected : ""}`} aria-selected={r.jobCd === jobCd}
                      onClick={() => set("job", r.jobCd)}>
                      <td className={table.nowrap}>
                        {r.jobCd}
                        {r.useYn !== "Y" && <span className={table.badgeStrong}>사용 중지</span>}
                        {r.piiPurgeYn === "Y" && <span className={table.badge}>파기</span>}
                        <br /><span className={styles.muted}>{r.jobNm}</span>
                      </td>
                      <td className={table.nowrap}>{label(EXECUTION_MEANS, r.executionMeansCd)}</td>
                      <td className={table.nowrap}>{s(r.scheduleDesc)}</td>
                      <td className={table.nowrap}><RunBadge status={r.lastRun?.batchRunStatusCd} /><br /><span className={styles.muted}>{shortDateTime(r.lastRun?.startedAt)}</span></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={!jobCd ? <p className={styles.muted}>목록에서 작업을 고르세요.</p> : !j ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
          <JobDetail j={j} write={write} btn={btn} />
        )}
      />
      {j && open === "run" && <RunDialog j={j} onClose={() => setOpen(null)} onDone={done} />}
      {j && open === "settings" && <SettingsDialog j={j} onClose={() => setOpen(null)} onDone={done} />}
      {j && (open === "stop" || open === "resume") && <UseDialog j={j} stop={open === "stop"} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}

function JobDetail({ j, write, btn }: { j: BatchJob; write: boolean; btn: (text: string, k: Open, disabled?: boolean) => ReactNode }) {
  const running = j.currentBatchRunId !== null;
  return (
    <>
      <div className={styles.head}>
        <h2 className={styles.title}>{j.jobCd} {j.useYn !== "Y" && <span className={table.badgeStrong}>사용 중지</span>} {running && <span className={table.badge}>실행 중</span>}</h2>
        <p className={styles.sub}>{j.jobNm}</p>
      </div>
      <SectionCard title="작업 정보">
        <dl className={table.dl}>
          <dt>설명</dt><dd>{s(j.jobDesc)}</dd>
          <dt>소유 도메인</dt><dd>{label(OWNER_DOMAIN, j.ownerDomainCd)}</dd>
          <dt>실행 수단</dt><dd>{label(EXECUTION_MEANS, j.executionMeansCd)}</dd>
          <dt>주기</dt><dd>{s(j.scheduleDesc)}{j.expectedIntervalMinuteCnt ? ` (기대 간격 ${j.expectedIntervalMinuteCnt}분)` : ""}</dd>
          <dt>하루 한 번</dt><dd>{j.oncePerBaseDateYn === "Y" ? "예 (기준 일자마다 한 번, 같은 날은 재실행만)" : "아니오"}</dd>
          <dt>자동 재시도</dt><dd>{j.autoRetryCnt}회</dd>
          <dt>개인정보 파기</dt><dd>{j.piiPurgeYn === "Y" ? "예 (실패하면 바로 알림, BT-27 A)" : "아니오"}</dd>
          {j.lastAlertedAt && <><dt>마지막 알림</dt><dd>{shortDateTime(j.lastAlertedAt)} · {s(j.lastAlertReasonCd)}</dd></>}
        </dl>
      </SectionCard>
      <SectionCard title="운영 칸" tools={write ? (
        <>
          {btn("설정 바꾸기", "settings")}
          {j.useYn === "Y" ? btn("사용 중지", "stop", !j.stoppable) : btn("다시 사용", "resume")}
        </>
      ) : null}>
        <dl className={table.dl}>
          <dt>사용</dt><dd>{j.useYn === "Y" ? "사용 중" : "사용 중지"}{j.useStatusChangedAt ? ` (${shortDateTime(j.useStatusChangedAt)} 바뀜)` : ""}</dd>
          {j.useYn !== "Y" && <><dt>중지 사유</dt><dd>{s(j.stopReasonCn)}</dd></>}
          <dt>실행 한도</dt><dd>{j.executionLimitMinuteCnt}분</dd>
          <dt>진행 없음 한도</dt><dd>{j.noProgressLimitMinuteCnt}분</dd>
          <dt>담당 관리자</dt><dd>{j.responsibleAdminUserId ? `${s(j.responsibleAdminNm)} (${j.responsibleAdminUserId})` : "(없음, 배치 조회 권한 관리자 모두에게 알림)"}</dd>
        </dl>
        {!j.stoppable && j.useYn === "Y" && <p className={form.small}>배치 감시 작업은 화면에서 멈출 수 없습니다 (IM-654 A).</p>}
      </SectionCard>
      <SectionCard title="수동 실행" tools={write ? btn("수동 실행", "run", !j.runnable || j.useYn !== "Y" || running) : null}>
        <p className={form.small}>
          {!j.runnable ? "이 작업은 아직 코드가 없어 실행할 수 없습니다." : j.useYn !== "Y" ? "사용 중지된 작업은 실행할 수 없습니다." : running ? "지금 실행 중입니다." :
            j.oncePerBaseDateYn === "Y" ? "기준 일자를 골라 실행합니다. 같은 기준 일자에 이미 실행됐으면 실행 이력에서 재실행하세요." : "지금 한 번 실행합니다. 실행은 뒤에서 돌고 결과는 실행 이력에 남습니다."}
        </p>
      </SectionCard>
      <SectionCard title="최근 실행" tools={<Link className={form.textLink} to={`/batches/runs?jobCd=${j.jobCd}`}>실행 이력 전체</Link>}>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>실행</th><th>계기</th><th>기준 일자</th><th>시작</th><th>결과</th><th className={table.num}>대상·성공·실패</th></tr></thead>
            <tbody>
              {(j.recentRuns ?? []).length === 0 && <tr><td colSpan={6} className={table.empty}>실행 기록이 없습니다.</td></tr>}
              {(j.recentRuns ?? []).map((r) => (
                <tr key={r.batchRunId}>
                  <td><Link to={`/batches/runs/${r.batchRunId}`}>#{r.batchRunId}</Link></td>
                  <td className={table.nowrap}>{label(EXECUTION_TRIGGER, r.executionTriggerCd)} {r.attemptSn > 1 && `· ${r.attemptSn}차`}</td>
                  <td>{s(r.baseDt)}</td>
                  <td className={table.nowrap}>{shortDateTime(r.startedAt)}</td>
                  <td><RunBadge status={r.batchRunStatusCd} /></td>
                  <td className={table.num}>{r.targetCnt} · {r.successCnt} · {r.failureCnt}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
    </>
  );
}
