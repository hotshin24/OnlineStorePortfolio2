import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { daysAgo } from "../../lib/format";
import { dt, fetchAccessLogs } from "../../lib/audit";
import { assignResponsible, changeStatus, CONTENT_FIELDS, DELAY_FOR, delayReasonsOf, downloadTargetTemplate, fetchResponsibleAdmins, FREE_STEPS, LEAK_STATUS, NOTICE_KIND, recordStep, registerBreach, requestNotice, RIGHTS_EXAMPLE, sendNotice, updateContent, type BreachDetail, type Content, type DelayFor, type DelayReason, type LeakStatus, type NoticeKind, type Pending } from "../../lib/breaches";
import { num } from "../../lib/format";
import { useMe } from "../../lib/session";
import { LoadingRow } from "../../components/ui/Loading";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 유출 대응 처리 창 7개 (API IM-898 A·IM-899 A, 화면 IM-902 A·IM-903 B, STB-99 유출화면-1 A)
const FORM = "breach-form";
const today = () => daysAgo(0);
/** 지금 시각을 datetime-local 값으로 (한국 시각) */
const nowLocal = () => new Date(Date.now() + 9 * 3_600_000).toISOString().slice(0, 16);
const EMPTY: Content = { leakedItems: "", leakedAtDesc: "", causeDesc: "", selfProtectionDesc: "", measuresDesc: "", remedyDesc: "", rightsDesc: "", contactDesc: "" };
const filled = (c: Content) => Object.fromEntries(Object.entries(c).filter(([, v]) => v.trim() !== "")) as Partial<Content>;

function ContentInputs({ v, onChange, rightsOptional }: { v: Content; onChange: (c: Content) => void; rightsOptional?: boolean }) {
  return (
    <>
      <p className={form.small}>유출된 값 자체(이름, 전화번호 등)를 적지 마세요. 항목 이름만 적습니다. 모두 채워 통지가 알림톡 1,000자나 문자 2,000바이트를 넘으면 보낼 수 없습니다.</p>
      {CONTENT_FIELDS.map(([k, n, max]) => {
        const name = `${n} (${max}자${k === "rightsDesc" && rightsOptional ? ", 확정하기 전에는 비워도 됨" : ""})`;
        return max <= 200
          ? <label key={k} className={form.field}><span>{name}</span><input className={form.control} maxLength={max} value={v[k]} onChange={(e) => onChange({ ...v, [k]: e.target.value })} /></label>
          : <MemoField key={k} label={name} value={v[k]} onChange={(x) => onChange({ ...v, [k]: x })} maxLength={max} />;
      })}
      <div className={styles.buttons}><button type="button" className={styles.toolSmall} onClick={() => onChange({ ...v, rightsDesc: RIGHTS_EXAMPLE })}>권리 안내 예시 넣기</button></div>
    </>
  );
}

/** 판단한 때. 기록하는 지금과 다를 수 있어 따로 적는다 */
function TimeField({ label, value, onChange, min }: { label: string; value: string; onChange: (v: string) => void; min?: string }) {
  return (
    <label className={form.field}><span>{label}</span>
      <input type="datetime-local" className={form.control} min={min?.slice(0, 16)} max={nowLocal()} value={value} onChange={(e) => onChange(e.target.value)} /></label>
  );
}

function useResponsibles() {
  const q = useQuery({ queryKey: ["breachResponsibles"], queryFn: fetchResponsibleAdmins });
  return (q.data?.responsibleAdmins ?? []).map((a) => [String(a.adminUserId), a.adminNm] as [string, string]);
}

export function RegisterDialog({ onClose, onDone }: { onClose: () => void; onDone: (incidentNo: string) => void }) {
  const { data: me } = useMe();
  const admins = useResponsibles();
  const [status, setStatus] = useState<LeakStatus | "">("");
  const [detectedAt, setDetectedAt] = useState(nowLocal);
  const [judgedAt, setJudgedAt] = useState(nowLocal);
  const [admin, setAdmin] = useState("");
  const [title, setTitle] = useState("");
  const [v, setV] = useState<Content>(EMPTY);
  const mine = me && admins.some(([id]) => id === String(me.adminUserId)) ? String(me.adminUserId) : "";
  const responsible = admin || mine;
  const m = useMutation({
    mutationFn: () => registerBreach({ detectedAt, judgedAt, leakStatus: status as LeakStatus, title, responsibleAdminUserId: responsible ? Number(responsible) : null, content: filled(v) }),
    onSuccess: (r) => onDone(r.incidentNo),
  });
  const ok = !!status && !!detectedAt && judgedAt >= detectedAt && !!title.trim() && CONTENT_FIELDS.every(([k]) => v[k].trim() !== "" || (k === "rightsDesc" && status === "SUSPECTED"));
  return (
    <Dialog title="유출 사고 등록" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="등록" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>상태</legend>
          {(["SUSPECTED", "CONFIRMED"] as const).map((k) => (
            <label key={k} className={form.check}><input type="radio" name="leakStatus" checked={status === k} onChange={() => setStatus(k)} /><span>{LEAK_STATUS[k]} — {k === "SUSPECTED" ? "낯선 접속이 있었으나 아직 확인하지 못함" : "유출된 것을 확인함"}</span></label>
          ))}
        </fieldset>
        <TimeField label="처음 안 때 (통지 기한 72시간은 여기서부터 셉니다)" value={detectedAt} onChange={setDetectedAt} />
        <TimeField label={status === "CONFIRMED" ? "유출을 확정한 때" : "유출을 의심한 때"} min={detectedAt} value={judgedAt} onChange={setJudgedAt} />
        <SelectField label="담당자" value={responsible} onChange={setAdmin} list={admins} empty="등록한 관리자" />
        <label className={form.field}><span>사고 제목 (100자)</span><input className={form.control} maxLength={100} value={title} onChange={(e) => setTitle(e.target.value)} /></label>
        <ContentInputs v={v} onChange={setV} rightsOptional={status !== "CONFIRMED"} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function ContentDialog({ d, onClose, onDone }: { d: BreachDetail; onClose: () => void; onDone: (t: string) => void }) {
  const [v, setV] = useState<Content>({ ...EMPTY, ...d.content });
  const changed = Object.fromEntries(CONTENT_FIELDS.filter(([k]) => v[k].trim() !== "" && v[k].trim() !== (d.content[k] ?? "")).map(([k]) => [k, v[k]])) as Partial<Content>;
  const emptied = CONTENT_FIELDS.some(([k]) => !!d.content[k] && v[k].trim() === "");
  const m = useMutation({ mutationFn: () => updateContent(d.incidentNo, changed), onSuccess: () => onDone("통지 내용을 고쳤습니다. 대상을 올려 두었으면 다시 올려 주세요.") });
  return (
    <Dialog title="통지 내용 고치기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={Object.keys(changed).length > 0 && !emptied} okText="고치기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>이미 보낸 통지는 바뀌지 않습니다. 다음에 보내는 통지부터 이 내용을 씁니다.</p>
        <ContentInputs v={v} onChange={setV} rightsOptional={d.leakStatus === "SUSPECTED"} />
        {emptied && <p className={form.alert} role="note">적혀 있던 항목은 비울 수 없습니다.</p>}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function StatusDialog({ d, to, onClose, onDone }: { d: BreachDetail; to: "CONFIRMED" | "NOT_LEAKED"; onClose: () => void; onDone: (t: string) => void }) {
  const [memo, setMemo] = useState("");
  const [judgedAt, setJudgedAt] = useState(nowLocal);
  const m = useMutation({ mutationFn: () => changeStatus(d.incidentNo, to, judgedAt, memo.trim()), onSuccess: () => onDone(`${LEAK_STATUS[to]}으로 바꿨습니다.`) });
  const text = to === "CONFIRMED" ? "유출로 확정" : "유출 아님으로 확인";
  return (
    <Dialog title={text} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={memo.trim() !== "" && !!judgedAt} okText={text} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>{to === "CONFIRMED" ? "확정 통지의 기한은 처음 안 때부터 72시간입니다. 확정했다고 다시 세지 않습니다. 의심으로 되돌릴 수 없습니다." : "의심 통지를 받은 회원에게 유출 아님 통지를 바로 보내야 합니다. 의심으로 되돌릴 수 없습니다."}</p>
        <TimeField label={to === "CONFIRMED" ? "유출을 확정한 때" : "유출이 아님을 확인한 때"} min={d.suspectedAt ?? d.detectedAt} value={judgedAt} onChange={setJudgedAt} />
        <MemoField label="판단 근거 (1~1000자)" value={memo} onChange={setMemo} maxLength={1000} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function AssignDialog({ d, onClose, onDone }: { d: BreachDetail; onClose: () => void; onDone: (t: string) => void }) {
  const admins = useResponsibles();
  const [id, setId] = useState("");
  const m = useMutation({ mutationFn: () => assignResponsible(d.incidentNo, Number(id)), onSuccess: () => onDone("담당자를 바꿨습니다.") });
  return (
    <Dialog title="담당자 바꾸기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={!!id} okText="바꾸기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>지금 담당자: {d.responsibleAdminNm ?? "-"}</p>
        <SelectField label="새 담당자" value={id} onChange={setId} list={admins.filter(([x]) => x !== String(d.responsibleAdminUserId))} empty="고르세요" />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 통지 대상: 회원번호 엑셀과 다운로드 접속 기록(최근 3개월, 성공, 대상 회원 있음)을 골라 함께 (IM-903 B) */
export function TargetDialog({ d, onClose, onDone }: { d: BreachDetail; onClose: () => void; onDone: (t: string) => void }) {
  // 확정된 사고에서는 확정 통지를 먼저 고른다
  const [kind, setKind] = useState<NoticeKind>(d.dues.some((x) => x.kind === "ADDITIONAL" && !x.sentAt) ? "ADDITIONAL" : d.allowedKinds.includes("CONFIRMED") ? "CONFIRMED" : d.allowedKinds[0]);
  const auto = kind === "ADDITIONAL" || kind === "NOT_LEAKED";
  const [includeSuspected, setIncludeSuspected] = useState(false);
  const [allConfirmedSent, setAllConfirmedSent] = useState(false);
  const [noticeDesc, setNoticeDesc] = useState("");
  const waiting = d.dues.find((x) => x.kind === "ADDITIONAL" && !x.sentAt);
  const [foundAt, setFoundAt] = useState(() => waiting?.dueAt.slice(0, 16) ?? nowLocal());
  const needAffirm = kind === "NOT_LEAKED" && d.leakStatus === "CONFIRMED";
  const canInclude = kind === "CONFIRMED" && d.notices.some((n) => n.kind === "SUSPECTED");
  const [file, setFile] = useState<File | null>(null);
  const [ids, setIds] = useState<number[]>([]);
  const logs = useQuery({
    enabled: !auto,
    queryKey: ["breachDownloadLogs"],
    queryFn: () => fetchAccessLogs(new URLSearchParams({ from: daysAgo(90), to: today(), accessTypeCd: "DOWNLOAD", resultCd: "SUCCESS", size: "100" })),
  });
  const rows = (logs.data?.page.items ?? []).filter((r) => Number(r.subjectCnt ?? 0) > 0);
  const tpl = useMutation({ mutationFn: downloadTargetTemplate });
  const m = useMutation({
    mutationFn: () => requestNotice(d.incidentNo, { kind, file: auto ? null : file, accessLogIds: auto ? [] : ids, includeSuspected: canInclude && includeSuspected, noticeDesc: auto ? noticeDesc : "", foundAt: kind === "ADDITIONAL" ? foundAt : null, allConfirmedSent: needAffirm && allConfirmedSent }),
    onSuccess: (r) => onDone(`${NOTICE_KIND[kind]} 대상 ${num(r.targetCnt)}명을 올렸습니다.${r.alreadyNotifiedCnt ? ` 이미 보낸 ${num(r.alreadyNotifiedCnt)}명은 뺐습니다.` : ""}${r.unreachableCnt ? ` 연락할 수 없는 회원이 ${num(r.unreachableCnt)}명 있습니다.` : ""}${r.unknownMemberNos.length ? ` 없는 회원번호 ${r.unknownMemberNos.length}개는 뺐습니다.` : ""} 다른 최고 관리자가 확인하고 보냅니다.`),
  });
  return (
    <Dialog title="통지 대상 올리기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={auto ? noticeDesc.trim() !== "" && (kind !== "ADDITIONAL" || !!foundAt) && (!needAffirm || allConfirmedSent) : !!file || ids.length > 0 || (canInclude && includeSuspected)} okText="올리기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <SelectField label="통지 종류" value={kind} onChange={(k) => setKind(k as NoticeKind)} list={d.allowedKinds.map((k) => [k, NOTICE_KIND[k]] as [string, string])} />
        {kind === "ADDITIONAL" && <><p>확정 통지를 받은 회원 모두에게 보냅니다.</p><TimeField label="추가로 확인한 때" min={d.detectedAt} value={foundAt} onChange={setFoundAt} /><MemoField label="추가로 확인된 내용 (1~1000자)" value={noticeDesc} onChange={setNoticeDesc} maxLength={1000} /></>}
        {kind === "NOT_LEAKED" && <><p>의심 통지를 받고 확정 통지를 받지 않은 회원에게 보냅니다. 지금 {num(d.awaitingResultCnt)}명이고, 확정 대상으로 올린 적이 있는 회원은 서버가 뺍니다.</p><MemoField label="유출이 아니라고 확인한 결과 (1~1000자)" value={noticeDesc} onChange={setNoticeDesc} maxLength={1000} /></>}
        {needAffirm && <label className={form.check}><input type="checkbox" checked={allConfirmedSent} onChange={(e) => setAllConfirmedSent(e.target.checked)} /><span>유출된 회원에게 확정 통지를 모두 보냈습니다. 남은 회원의 개인정보는 유출되지 않았습니다.</span></label>}
        {canInclude && <label className={form.check}><input type="checkbox" checked={includeSuspected} onChange={(e) => setIncludeSuspected(e.target.checked)} /><span>의심 통지를 받은 회원을 모두 넣기</span></label>}
        {!auto && <>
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
        </>}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function SendDialog({ d, pending, onClose, onDone, onStale }: { d: BreachDetail; pending: Pending; onClose: () => void; onDone: (t: string) => void; onStale: () => void }) {
  const kind = NOTICE_KIND[pending.kind], late = (pending.kind === "SUSPECTED" || pending.kind === "CONFIRMED") && d.dues.some((x) => x.kind === pending.kind && !x.sentAt && x.overdue);
  const m = useMutation({ mutationFn: () => sendNotice(d.incidentNo, pending), onSuccess: (r) => onDone(`${kind} ${num(r.requestedCnt)}명에게 발송을 요청했습니다. 결과는 아래 보낸 통지에 보입니다.`), onError: onStale });
  return (
    <Dialog title="통지 보내기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok okText={`${num(pending.targetCnt)}명에게 보내기`} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p><b>{kind}</b>를 {num(pending.targetCnt)}명에게 보냅니다. 보낸 뒤에는 되돌릴 수 없습니다.</p>
        {pending.kind === "NOT_LEAKED" && <p className={form.alert} role="note">이 회원들은 "유출되지 않았습니다"라는 말을 받습니다. 유출된 회원이 섞이지 않았는지 다시 확인해 주세요.</p>}
        {late && <p className={form.notice} role="note">처음 안 때부터 72시간이 지났습니다. 늦었어도 보낼 수 있습니다. 늦은 까닭은 단계로 남겨 주세요.</p>}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 단계 기록. 처음부터 고를 단계를 줄 수 있다 (늦은 까닭 남기기, 추가로 확인함) */
export function StepDialog({ d, first = "", onClose, onDone }: { d: BreachDetail; first?: string; onClose: () => void; onDone: (t: string) => void }) {
  const [step, setStep] = useState(first);
  const [memo, setMemo] = useState("");
  const [delayFor, setDelayFor] = useState<DelayFor | "">(d.delayReasonMissing[0] ?? "");
  const [reason, setReason] = useState<DelayReason | "">("");
  const [foundAt, setFoundAt] = useState(nowLocal);
  const late = step === "DELAY_REASON", found = step === "ADDITIONAL_FOUND";
  const reasons = delayFor ? delayReasonsOf(delayFor) : [];
  const picked = reasons.some(([r]) => r === reason);
  // 종결을 막지는 않는다. 남은 일을 하나씩 보이고 확인을 받는다
  const left = [
    ...d.dues.filter((x) => !x.sentAt).map((x) => `${NOTICE_KIND[x.kind]}를 보내지 않음`),
    ...(d.awaitingResultCnt > 0 ? [`발송 결과를 기다리는 회원 ${num(d.awaitingResultCnt)}명`] : []),
    ...(d.reportDueAt && !d.reportedAt ? ["기관 신고 기록이 없음 (신고할 사고가 아니면 내용에 적어 주세요)"] : []),
    ...d.delayReasonMissing.map((x) => `${DELAY_FOR[x]}가 늦은 까닭이 없음`),
  ];
  const [leftSeen, setLeftSeen] = useState(false);
  const m = useMutation({
    mutationFn: () => recordStep(d.incidentNo, { step, memo: memo.trim(), ...(late ? { delayFor: delayFor as DelayFor, delayReasonCd: reason as DelayReason } : {}), ...(found ? { foundAt } : {}) }),
    onSuccess: () => onDone(found ? "추가로 확인한 것을 남겼습니다. 추가 통지를 바로 보내 주세요." : "단계를 기록했습니다."),
  });
  const ok = !!step && memo.trim() !== "" && (!late || picked) && (!found || !!foundAt) && (step !== "CLOSED" || left.length === 0 || leftSeen);
  return (
    <Dialog title="단계 기록" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="기록" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <SelectField label="단계" value={step} onChange={setStep} list={FREE_STEPS} empty="고르세요" />
        {step === "CLOSED" && <p className={form.alert} role="note">종결하면 이 사고에는 더 기록하거나 보낼 수 없습니다.</p>}
        {step === "CLOSED" && left.length > 0 && <div className={form.alert} role="note">
          <b>남은 일 {left.length}개</b>
          <ul>{left.map((x) => <li key={x}>{x}</li>)}</ul>
          <label className={form.check}><input type="checkbox" checked={leftSeen} onChange={(e) => setLeftSeen(e.target.checked)} /> 남은 일을 확인했고 그대로 종결합니다</label>
        </div>}
        {late && <>
          <SelectField label="늦은 일" value={delayFor} onChange={(v) => setDelayFor(v as DelayFor)} list={Object.entries(DELAY_FOR) as [string, string][]} empty="고르세요" />
          {delayFor && <SelectField label="늦은 까닭" value={picked ? reason : ""} onChange={(v) => setReason(v as DelayReason)} list={reasons} empty="고르세요" />}
          <p className={form.small}>법이 정한 까닭은 통지마다 다릅니다. 맞는 것이 없으면 "법에 정한 까닭이 아님"을 고르고 사실대로 적으세요.</p>
        </>}
        {found && <>
          <TimeField label="추가로 확인한 때" min={d.detectedAt} value={foundAt} onChange={setFoundAt} />
          <p className={form.small}>추가로 확인한 것은 72시간을 기다리지 않고 바로 알려야 합니다. 추가 통지를 보낼 때까지 "지금 보내야 함"으로 남습니다.</p>
        </>}
        <MemoField label={found ? "확인한 내용 (1~1000자, 유출된 값 자체는 적지 마세요)" : "내용 (1~1000자, 게시 주소·신고 기관·접수 번호 등)"} value={memo} onChange={setMemo} maxLength={1000} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
