import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField } from "../../components/ui/DialogParts";
import { SectionCard } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { completePurgeReview, dt, fetchPurgeReview, lastMonth } from "../../lib/audit";
import { AccessTabs } from "./AuditTabs";
import { PeriodField } from "./AuditParts";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 개인정보 파기 결과 확인 (배치 BT-31 A, 시스템 SY-42 A, 화면 IM-905 A 접속 기록 메뉴의 탭). 기간은 ?from&to (기본 지난 달).
// 파기 작업(파기 작업 표시 Y)마다 실행·성공·실패·처리 건수. 개인정보가 없어 접속 기록은 남지 않고, 확인 완료는 작업 로그 PII_PURGE_REVIEW 1행.
export function PurgeReviewPage() {
  const [sp, setSp] = useSearchParams();
  const lm = lastMonth();
  const from = sp.get("from") ?? lm.from;
  const to = sp.get("to") ?? lm.to;
  const [draft, setDraft] = useState({ from, to });
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["purgeReview", from, to], queryFn: () => fetchPurgeReview(from, to) });
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const r = q.data;
  const n = (v: unknown) => Number(v ?? 0).toLocaleString();
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>개인정보 접속 기록 점검</h1>
        {can(me, "SYS_PII_ACCESS_LOG", "WRITE") && <div className={styles.buttons}><button type="button" className={styles.toolSmall} disabled={!r || q.isFetching || q.isError || r.from !== from || r.to !== to} onClick={() => setOpen(true)}>파기 확인 완료</button></div>}
      </div>
      <AccessTabs />
      <p className={form.small}>개인정보 보호책임자가 파기 작업이 제대로 돌았는지 정기적으로 확인합니다(주기 {String(r?.reviewCycleMonths ?? "-")}개월). 완료하면 작업 로그에 남습니다.</p>
      <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); if (draft.from === from && draft.to === to) void q.refetch(); else setSp({ from: draft.from, to: draft.to }); }}>
        <div className={styles.filterRow}>
          <PeriodField from={draft.from} to={draft.to} set={(k, v) => setDraft((d) => ({ ...d, [k]: v }))} hint="최대 366일, 기본 지난 달" />
          <button type="submit" className={styles.search}>{q.isFetching ? "읽는 중…" : "요약 보기"}</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {r && (
        <>
          <p className={styles.sub}>
            {r.from} ~ {r.to} · 실행 {n(r.runCnt)}번 · 실패 {n(r.failedCnt)}번 · 한 번도 안 돈 작업 {n(r.notRunJobCnt)}개 ·
            마지막 확인 {r.lastReview ? `${dt(r.lastReview.loggedAt)} (${String(r.lastReview.periodFrom ?? "")} ~ ${String(r.lastReview.periodTo ?? "")})` : "없음"} · 다음 확인 기한 {r.nextReviewDueDt ?? "-"}
          </p>
          {(r.failedCnt > 0 || r.notRunJobCnt > 0) && <p className={form.alert}>실패했거나 한 번도 돌지 않은 파기 작업이 있습니다. 배치 메뉴에서 실행 이력을 보고 조치 내용을 남겨 주세요.</p>}
          <p className={form.small}>아래는 작업별 합계입니다. 테이블별 건수와 보존·건너뜀 사유는 각 작업의 실행 이력에서 실행 번호를 선택한 뒤 ‘결과 요약’ 원문을 확인하세요. 이 합계만으로 10년 경계의 삭제·보존 검증이 끝나지는 않습니다.</p>
          {!can(me, "SYS_BATCH") && <p className={form.small}>테이블별 결과 원문을 보려면 배치 이력 조회 권한이 필요합니다.</p>}
          <SectionCard title={`파기 작업 ${r.jobs.length}개`}>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>작업</th><th className={table.nowrap}>사용</th><th className={table.num}>실행</th><th className={table.num}>성공</th><th className={table.num}>실패</th>
                  <th className={table.num}>건너뜀</th><th className={table.num}>처리 건수</th><th className={table.num}>실패 건수</th><th className={table.nowrap}>마지막 시작</th><th>상세 결과</th></tr></thead>
                <tbody>
                  {r.jobs.map((j) => (
                    <tr key={String(j.jobCd)}>
                      <td><b>{can(me, "SYS_BATCH") ? <Link to={`/batches/runs?${new URLSearchParams({ jobCd: String(j.jobCd), from: r.from, to: r.to })}`}>{String(j.jobNm)}</Link> : String(j.jobNm)}</b><div className={form.small}>{String(j.jobCd)}</div></td>
                      <td className={table.nowrap}>{j.useYn === "Y" ? "사용" : "중지"}</td>
                      <td className={table.num}>{Number(j.runCnt) === 0 ? <span className={table.badgeStrong}>0</span> : n(j.runCnt)}</td>
                      <td className={table.num}>{n(j.succeededCnt)}</td>
                      <td className={table.num}>{Number(j.failedCnt) > 0 ? <span className={table.badgeStrong}>{n(j.failedCnt)}</span> : "0"}</td>
                      <td className={table.num}>{n(j.skippedCnt)}</td><td className={table.num}>{n(j.processedCnt)}</td><td className={table.num}>{n(j.failureItemCnt)}</td>
                      <td className={table.nowrap}>{dt(j.lastStartedAt)}</td>
                      <td>{can(me, "SYS_BATCH") ? <Link to={`/batches/runs?${new URLSearchParams({ jobCd: String(j.jobCd), from: r.from, to: r.to })}`}>기간 내 실행·테이블별 결과</Link> : "배치 조회 권한 필요"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </SectionCard>
        </>
      )}
      {open && r && !q.isFetching && !q.isError && r.from === from && r.to === to && <CompleteDialog from={r.from} to={r.to} onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}

function CompleteDialog({ from, to, onClose, onDone }: { from: string; to: string; onClose: () => void; onDone: (t: string) => void }) {
  const qc = useQueryClient();
  const [cn, setCn] = useState("");
  const m = useMutation({
    mutationFn: () => completePurgeReview(from, to, cn.trim()),
    onSettled: () => qc.invalidateQueries({ queryKey: ["purgeReview"] }),
    onSuccess: (x) => onDone(`${from} ~ ${to} 파기 결과 확인을 남겼습니다 (작업 로그 #${x.adminActionLogId}, 다음 기한 ${x.nextReviewDueDt}).`),
  });
  return (
    <Dialog title="파기 결과 확인 완료" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={cn.trim().length > 0} okText="확인 완료" onCancel={onClose} formId="purge-review-form" />}>
      <form id="purge-review-form" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>{from} ~ {to} 기간의 파기 결과를 확인했다고 남깁니다. 건수는 서버가 저장할 때 다시 셉니다.</p>
        <MemoField label="확인·조치 내용 (필수, 500자)" value={cn} onChange={setCn} maxLength={500} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
