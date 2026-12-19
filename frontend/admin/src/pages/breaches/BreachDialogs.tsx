import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { daysAgo } from "../../lib/format";
import { dt, fetchAccessLogs } from "../../lib/audit";
import { downloadTargetTemplate, FREE_STEPS, INCIDENT_FIELDS, recordStep, registerBreach, requestNotice, sendNotice, type Incident } from "../../lib/breaches";
import { LoadingRow } from "../../components/ui/Loading";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 유출 대응 처리 창 4개 (API IM-898 A·IM-899 A, 화면 IM-902 A·IM-903 B)
const FORM = "breach-form";
const today = () => daysAgo(0);

export function RegisterDialog({ onClose, onDone }: { onClose: () => void; onDone: (incidentNo: string) => void }) {
  const [v, setV] = useState<Incident>({ detectedDt: today(), title: "", leakedItems: "", leakedAtDesc: "", causeDesc: "", measuresDesc: "", remedyDesc: "", contactDesc: "" });
  const m = useMutation({ mutationFn: () => registerBreach(v), onSuccess: (r) => onDone(r.incidentNo) });
  const ok = !!v.detectedDt && INCIDENT_FIELDS.every(([k]) => v[k].trim() !== "");
  return (
    <Dialog title="유출 사고 등록" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="등록" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>이 내용이 회원에게 보내는 통지 본문이 됩니다(법 34조 1항 항목). 등록 뒤에는 고칠 수 없으니 확인하고 등록하세요.</p>
        <label className={form.field}><span>인지 일자 (오늘이나 그 전)</span>
          <input type="date" className={form.control} max={today()} value={v.detectedDt} onChange={(e) => setV({ ...v, detectedDt: e.target.value })} /></label>
        {INCIDENT_FIELDS.map(([k, n, max]) => (
          max <= 200
            ? <label key={k} className={form.field}><span>{n} ({max}자)</span><input className={form.control} maxLength={max} value={v[k]} onChange={(e) => setV({ ...v, [k]: e.target.value })} /></label>
            : <MemoField key={k} label={`${n} (${max}자)`} value={v[k]} onChange={(x) => setV({ ...v, [k]: x })} maxLength={max} />
        ))}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 통지 대상: 회원번호 엑셀과 다운로드 접속 기록(최근 3개월, 성공, 대상 회원 있음)을 골라 함께 (IM-903 B) */
export function TargetDialog({ incidentNo, onClose, onDone }: { incidentNo: string; onClose: () => void; onDone: (t: string) => void }) {
  const [file, setFile] = useState<File | null>(null);
  const [ids, setIds] = useState<number[]>([]);
  const logs = useQuery({
    queryKey: ["breachDownloadLogs"],
    queryFn: () => fetchAccessLogs(new URLSearchParams({ from: daysAgo(90), to: today(), accessTypeCd: "DOWNLOAD", resultCd: "SUCCESS", size: "100" })),
  });
  const rows = (logs.data?.page.items ?? []).filter((r) => Number(r.subjectCnt ?? 0) > 0);
  const tpl = useMutation({ mutationFn: downloadTargetTemplate });
  const m = useMutation({
    mutationFn: () => requestNotice(incidentNo, file, ids),
    onSuccess: (r) => onDone(`통지 대상 ${r.targetCnt.toLocaleString()}명을 올렸습니다.${r.unknownMemberNos.length ? ` 없는 회원번호 ${r.unknownMemberNos.length}개는 뺐습니다.` : ""} 다른 최고 관리자가 확인하고 보냅니다.`),
  });
  return (
    <Dialog title="통지 대상 올리기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={!!file || ids.length > 0} okText="올리기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>회원번호 엑셀과 유출된 다운로드 기록을 합쳐 대상으로 씁니다(중복은 한 번). 다시 올리면 마지막에 올린 대상이 쓰입니다. 최대 100,000명.</p>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>회원번호 엑셀 (선택)</legend>
          <div className={styles.buttons}>
            <button type="button" className={styles.cancel} disabled={tpl.isPending} onClick={() => tpl.mutate()}>양식 받기</button>
            <input type="file" accept=".xlsx" aria-label="회원번호 엑셀" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
          </div>
        </fieldset>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>유출된 다운로드 기록 (선택, 최근 3개월)</legend>
          {logs.isError && <p className={form.alert} role="alert">{errorText(logs.error)}</p>}
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th /><th className={table.nowrap}>일시</th><th className={table.nowrap}>관리자</th><th className={table.nowrap}>대상 수</th><th>조건</th></tr></thead>
              <tbody>
                {logs.isLoading && <LoadingRow cols={5} />}
                {logs.data && rows.length === 0 && <tr><td colSpan={5} className={table.empty}>대상 회원이 있는 다운로드 기록이 없습니다.</td></tr>}
                {rows.map((r) => {
                  const id = Number(r.piiAccessLogId);
                  return (
                    <tr key={id}>
                      <td><input type="checkbox" aria-label={`다운로드 기록 ${id}`} checked={ids.includes(id)} onChange={(e) => setIds((s) => (e.target.checked ? [...s, id] : s.filter((x) => x !== id)))} /></td>
                      <td className={table.nowrap}>{dt(r.accessedAt)}</td><td className={table.nowrap}>{String(r.adminNm ?? r.adminUserId ?? "-")}</td>
                      <td className={table.nowrap}>{Number(r.subjectCnt).toLocaleString()}명</td><td>{String(r.queryConditionCn ?? "-")}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <p className={form.small}>이 목록을 여는 것도 개인정보 접속 기록 조회로 남습니다.</p>
        </fieldset>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function SendDialog({ incidentNo, targetCnt, onClose, onDone }: { incidentNo: string; targetCnt: number; onClose: () => void; onDone: (t: string) => void }) {
  const m = useMutation({ mutationFn: () => sendNotice(incidentNo, targetCnt), onSuccess: (r) => onDone(`${r.requestedCnt.toLocaleString()}명에게 유출 통지 발송을 요청했습니다. 결과는 알림 발송 메뉴에서 봅니다.`) });
  return (
    <Dialog title="유출 통지 보내기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok okText={`${targetCnt.toLocaleString()}명에게 보내기`} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>대상 {targetCnt.toLocaleString()}명에게 사고 내용 7항목으로 통지를 보냅니다. 보낸 뒤에는 되돌릴 수 없고, 이 사고에 대상을 더 올릴 수 없습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function StepDialog({ incidentNo, onClose, onDone }: { incidentNo: string; onClose: () => void; onDone: (t: string) => void }) {
  const [step, setStep] = useState("");
  const [memo, setMemo] = useState("");
  const m = useMutation({ mutationFn: () => recordStep(incidentNo, step, memo.trim()), onSuccess: () => onDone("단계를 기록했습니다.") });
  return (
    <Dialog title="단계 기록" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={!!step && memo.trim() !== ""} okText="기록" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <SelectField label="단계" value={step} onChange={setStep} list={FREE_STEPS} empty="고르세요" />
        <MemoField label="내용 (1~1000자, 게시 주소·신고 기관·접수 번호 등)" value={memo} onChange={setMemo} maxLength={1000} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
