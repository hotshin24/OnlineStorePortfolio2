import { useState } from "react";
import { FormDialog } from "../../components/ui/FormDialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { SectionCard } from "../../components/ui/SectionCard";
import type { AccessReason } from "../../lib/accessReason";
import { reasonHeaders } from "../../lib/accessReason";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { dateTime } from "../../lib/format";
import { inquiryCall, useDetailAction, type InquiryDetail } from "../../lib/inquiries";
import { can, useMe } from "../../lib/session";
import { useSafeAction } from "../../lib/useSafeAction";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

const RESULTS = [["ACCEPTED", "수용"], ["PARTIALLY_LIMITED", "일부 제한"], ["DEFERRED", "연기"], ["REFUSED", "거절"]] as const;
const resultName = (v: string | null | undefined) => RESULTS.find(([k]) => k === v)?.[1] ?? v ?? "아직 없음";
type Props = { d: InquiryDetail; queryKey: unknown[]; reason: AccessReason };
export function LegalRequestPanel(p: Props) {
  const { d, reason } = p;
  const { data: me } = useMe();
  const [open, setOpen] = useState<"decision" | "representative" | "unlock" | null>(null);
  const [notice, setNotice] = useState("");
  const [contact, setContact] = useState<{ name: string | null; mobile: string | null } | null>(null);
  const unmask = useSafeAction([], () => adminCall<{ name: string | null; mobile: string | null }>(`/api/admin/inquiries/${d.inquiryId}/applicant/unmask`, { method: "POST", headers: reasonHeaders(reason) }), setContact);
  const r = d.legalRequest, a = d.applicant;
  if (!r && !a) return null;
  const active = !["CLOSED", "WITHDRAWN"].includes(d.status) && !r?.settled;
  const representative = a?.type === "LEGAL_REPRESENTATIVE" || a?.type === "DELEGATE";
  return <SectionCard title={r ? "법정 요구" : "신청인"}>
    {notice && <p className={form.notice} role="status">{notice}</p>}
    {r && <InfoList rows={[["요구 종류", r.request], ["요구 범위", r.scope ?? "-"], ["법정 기한", dateTime(r.legalDueAt)], ["본인·대리권 확인", r.identityVerifiedAt ? dateTime(r.identityVerifiedAt) : "확인 전"], ["대리권 근거", r.representationBasis ?? "-"], ["결과", resultName(r.result)], ["결과 사유", r.resultReason ?? "-"], ["결정 일시", dateTime(r.resultAt)], ["결과 통지 일시", r.notifiedAt ? dateTime(r.notifiedAt) : "아직 통지되지 않음"], ["연기 종료일", r.deferredUntil ?? "-"]]} />}
    {a && <InfoList rows={[["신청인", `${a.nameMasked ?? "-"} (${a.type})`], ["휴대폰 확인", dateTime(a.mobileVerifiedAt)], ["문의 조회 잠금", a.lookupLocked ? "잠김" : "없음"]]} />}
    <div className={styles.buttons}>
      {r && d.kind === "PRIVACY_REQUEST" && active && can(me, "CLM_INQUIRY", "APPROVE") && <button className={styles.toolSmall} type="button" onClick={() => setOpen("decision")}>요구 결과 정하기</button>}
      {r && representative && active && can(me, "CLM_INQUIRY", "WRITE") && <button className={styles.toolSmall} type="button" onClick={() => setOpen("representative")}>대리권 확인</button>}
      {a?.lookupLocked && can(me, "CLM_INQUIRY", "WRITE") && <button className={styles.toolSmall} type="button" onClick={() => setOpen("unlock")}>조회 잠금 풀기</button>}
      {a && can(me, "CLM_INQUIRY", "PII_UNMASK") && <button className={styles.toolSmall} type="button" disabled={unmask.isPending} onClick={() => unmask.mutate(undefined)}>신청인 원문 보기</button>}
      {contact && <button className={styles.toolSmall} type="button" onClick={() => setContact(null)}>원문 닫기</button>}
    </div>
    {contact && <InfoList rows={[["신청인 이름", contact.name ?? "-"], ["휴대폰", contact.mobile ?? "-"]]} />}
    {unmask.error && <p className={form.alert} role="alert">{errorText(unmask.error)}</p>}
    {open && <LegalDialog key={open} {...p} mode={open} onClose={() => setOpen(null)} onDone={() => { setOpen(null); setNotice("처리 결과를 저장했습니다. 통지 일시를 확인해 주세요."); }} />}
  </SectionCard>;
}
function LegalDialog({ d, queryKey, reason, mode, onClose, onDone }: Props & { mode: "decision" | "representative" | "unlock"; onClose: () => void; onDone: () => void }) {
  const [result, setResult] = useState("");
  const [text, setText] = useState("");
  const [until, setUntil] = useState("");
  const [called, setCalled] = useState(false);
  const decision = mode === "decision", unlock = mode === "unlock";
  const needsReason = result !== "ACCEPTED";
  const identityOk = !["ACCEPTED", "PARTIALLY_LIMITED"].includes(result) || !!d.legalRequest?.identityVerifiedAt;
  const body = unlock ? { calledBack: called } : decision ? { result, reason: needsReason ? text.trim() : null, deferredUntil: result === "DEFERRED" ? until : null, rowVersion: d.legalRequest!.rowVersion } : { basis: text.trim(), rowVersion: d.legalRequest!.rowVersion };
  const path = unlock ? "lookup-unlock" : `legal-request/${decision ? "decision" : "representative-check"}`;
  const m = useDetailAction(queryKey, ["inquiries", "inquiryCounts"], () => inquiryCall(d.inquiryId, path, body, reason), onDone);
  const ok = unlock ? called : decision ? !!result && identityOk && (!needsReason || !!text.trim()) && (result !== "DEFERRED" || !!until) : !!text.trim();
  return <FormDialog id="legal-request" title={unlock ? "문의 조회 잠금 풀기" : decision ? "개인정보 요구 결과" : "대리권 확인"} okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
    <fieldset className={form.fieldset} disabled={m.isPending}>
    {unlock ? <label className={form.check}><input type="checkbox" checked={called} onChange={(e) => setCalled(e.target.checked)} />접수 때 적은 번호로 다시 걸어 확인했습니다.</label> : <>
      {decision && <SelectField label="처리 결과" value={result} onChange={setResult} list={RESULTS} empty="고르세요" />}
      {!identityOk && <p className={form.alert}>본인이나 대리권을 확인한 뒤에 수용·일부 제한을 정할 수 있습니다.</p>}
      {(!decision || needsReason) && <MemoField label={decision ? "결과 사유 (필수)" : "확인한 서류와 근거 (서류 번호·주민등록번호 제외)"} value={text} onChange={setText} maxLength={334} />}
      {result === "DEFERRED" && <label className={form.field}><span>연기 종료일 (내일 이후)</span><input type="date" className={form.control} value={until} onChange={(e) => setUntil(e.target.value)} /></label>}
      {decision && <p className={form.small}>결과와 필요한 사유를 저장하고 고객 통지를 요청합니다. 연기 뒤에는 최종 결과를 정할 수 있습니다.</p>}
    </>}
    </fieldset>
  </FormDialog>;
}
