import { useState } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField } from "../../components/ui/DialogParts";
import { SectionCard } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { AUDIT_NOTE, completeReview, dt, fetchReview, lastMonth, menuName, useAuditAdmins } from "../../lib/audit";
import { PII_ACCESS_TYPE, label } from "../../config/codes";
import { AccessTabs } from "./AuditTabs";
import { PeriodField } from "./AuditParts";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 16 접속 기록 정기 점검 (설계 시스템 ① 4·6, SY-34 A·SY-70~SY-72·SY-77, 구현 IM-527~IM-529, 화면 IM-732 A). 기간은 ?from&to (기본 지난 달)
export function AccessReviewPage() {
  const [sp, setSp] = useSearchParams();
  const lm = lastMonth();
  const from = sp.get("from") ?? lm.from;
  const to = sp.get("to") ?? lm.to;
  const [draft, setDraft] = useState({ from, to });
  const navigate = useNavigate();
  const { data: me } = useMe();
  const canComplete = can(me, "SYS_PII_ACCESS_LOG", "WRITE");
  const q = useQuery({ queryKey: ["accessReview", from, to], queryFn: () => fetchReview(from, to) });
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const r = q.data;
  const admins = useAuditAdmins().data?.admins ?? [];
  const who = (id: unknown) => admins.find((a) => a.adminUserId === Number(id))?.adminNm ?? String(id ?? "-");
  const toLogs = (p: Record<string, string>) => navigate(`/pii-access-logs?${new URLSearchParams({ from, to, ...p })}`);
  const row = (t: string, n: number | undefined, go?: Record<string, string>) => (
    <tr key={t}>
      <td className={table.nowrap}>{t}</td>
      <td className={table.nowrap}>{n === undefined ? "-" : n.toLocaleString()}</td>
      <td>{go && n ? <button type="button" className={form.textLink} onClick={() => toLogs(go)}>기록 보기</button> : null}</td>
    </tr>
  );

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>개인정보 접속 기록 점검</h1>
        {canComplete && <div className={styles.buttons}><button type="button" className={styles.toolSmall} disabled={!r} onClick={() => setOpen(true)}>점검 완료</button></div>}
      </div>
      <AccessTabs />
      <p className={form.small}>{AUDIT_NOTE} 점검 주기는 정책값이고(지금 {String(r?.basis.reviewCycleMonths ?? "-")}개월), 완료하면 작업 로그에 남습니다.</p>
      <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); setSp({ from: draft.from, to: draft.to }); }}>
        <div className={styles.filterRow}>
          <PeriodField from={draft.from} to={draft.to} set={(k, v) => setDraft((d) => ({ ...d, [k]: v }))} hint="최대 3개월, 기본 지난 달" />
          <button type="submit" className={styles.search}>{q.isFetching ? "읽는 중…" : "요약 보기"}</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {r && (
        <>
          <p className={styles.sub}>
            {r.from} ~ {r.to} · 마지막 점검 {r.lastReview ? `${dt(r.lastReview.loggedAt)} (${who(r.lastReview.adminUserId)})` : "없음"} · 다음 점검 기한 {r.nextReviewDueDt ?? "-"}
          </p>
          <SectionCard title="점검 요약 (SY-70~SY-72 기준)">
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>항목</th><th className={table.nowrap}>건수</th><th /></tr></thead>
                <tbody>
                  {row("개인정보 처리 (성공)", r.piiAccessCnt)}
                  {row("다운로드", r.downloadCnt, { accessTypeCd: "DOWNLOAD", resultCd: "SUCCESS" })}
                  {row(`대량 다운로드 (${String(r.basis.bulkDownloadCnt)}명 이상)`, r.bulkDownloadCnt, { accessTypeCd: "DOWNLOAD", resultCd: "SUCCESS" })}
                  {row("사유 \"기타\"", r.otherReasonCnt)}
                  {row("로그인·2차 인증 실패", r.loginFailureCnt, { accessTypeCd: "LOGIN_FAILURE" })}
                  {row("권한 없음", r.noPermissionCnt, { resultCd: "FAILURE" })}
                  {row(`업무 시간 밖 (${String(r.basis.workStartTime)}~${String(r.basis.workEndTime)}, 휴일)`, r.offHoursCnt)}
                  {row(`연속 로그인 실패 (${String(r.basis.loginFailureCnt)}회 이상)`, r.loginFailureStreakCnt)}
                </tbody>
              </table>
            </div>
          </SectionCard>
          <SectionCard title={`업무 시간 밖 개인정보 처리 (${r.offHoursCnt}건 중 최대 ${String(r.basis.listLimit)}건)`}>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th className={table.nowrap}>일시</th><th>관리자</th><th>유형</th><th>화면</th><th>정보주체</th></tr></thead>
                <tbody>
                  {r.offHours.length === 0 && <tr><td colSpan={5} className={table.empty}>없습니다.</td></tr>}
                  {r.offHours.map((x) => (
                    <tr key={String(x.piiAccessLogId)} className={table.clickable} onClick={() => navigate(`/pii-access-logs?${new URLSearchParams({ from, to, adminUserId: String(x.adminUserId ?? ""), id: String(x.piiAccessLogId) })}`)}>
                      <td className={table.nowrap}>{dt(x.accessedAt)}</td><td>{String(x.adminNm ?? x.adminUserId ?? "-")}</td>
                      <td>{label(PII_ACCESS_TYPE, x.accessTypeCd)}</td><td>{menuName(x.screenFunctionCd)}</td>
                      <td>{x.subjectRefVal ? String(x.subjectRefVal) : "-"}{x.subjectCnt ? ` · ${String(x.subjectCnt)}명` : ""}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </SectionCard>
          <SectionCard title={`연속 로그인 실패 (${r.loginFailureStreakCnt}건)`}>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>로그인 ID</th><th>실패 수</th><th className={table.nowrap}>처음</th><th className={table.nowrap}>마지막</th><th>IP</th></tr></thead>
                <tbody>
                  {r.loginFailureStreaks.length === 0 && <tr><td colSpan={5} className={table.empty}>없습니다.</td></tr>}
                  {r.loginFailureStreaks.map((x, i) => (
                    <tr key={i}>
                      <td>{String(x.loginId ?? "-")}</td><td>{String(x.failureCnt)}</td>
                      <td className={table.nowrap}>{dt(x.firstFailedAt)}</td><td className={table.nowrap}>{dt(x.lastFailedAt)}</td>
                      <td>{Array.isArray(x.accessIps) ? (x.accessIps as string[]).join(", ") : "-"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </SectionCard>
        </>
      )}
      {open && r && <CompleteDialog from={r.from} to={r.to} onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}

function CompleteDialog({ from, to, onClose, onDone }: { from: string; to: string; onClose: () => void; onDone: (t: string) => void }) {
  const qc = useQueryClient();
  const [cn, setCn] = useState("");
  const m = useMutation({
    mutationFn: () => completeReview(from, to, cn.trim()),
    onSettled: () => qc.invalidateQueries({ queryKey: ["accessReview"] }),
    onSuccess: (x) => onDone(`${from} ~ ${to} 점검 완료를 남겼습니다 (작업 로그 #${String(x.adminActionLogId)}, 다음 기한 ${String(x.nextReviewDueDt)}).`),
  });
  return (
    <Dialog title="접속 기록 점검 완료" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={cn.trim().length > 0} okText="점검 완료" onCancel={onClose} formId="access-review-form" />}>
      <form id="access-review-form" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>{from} ~ {to} 기간을 점검했다고 남깁니다. 건수는 서버가 저장할 때 다시 셉니다. 같은 기간을 다시 완료하면 기록이 하나 더 생깁니다.</p>
        <MemoField label="처리·조치 내용 (필수, 500자)" value={cn} onChange={setCn} maxLength={500} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
