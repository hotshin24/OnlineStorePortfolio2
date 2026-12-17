import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { assignManualGrade, endManualGrade, fetchGradeState, fetchGrades, unmaskMember, type GradeState, type MemberUnmasked } from "../../lib/members";
import { ACCESS_REASON, label } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 12 회원 처리 창: 가림 해제 (IM-681 A, 관리자 02와 같은 방식), 수동 등급 지정·끝내기 (IM-680 C, 수동 등급 쪽에서 엶).
const FORM = "member-dialog-form";
const GROUPS: [string, string][] = [["CONTACT", "연락처 (이메일·휴대폰)"], ["IDENTITY", "이름·생년월일"]];

export function UnmaskDialog({ memberNo, onClose, onDone }: { memberNo: string; onClose: () => void; onDone: (u: MemberUnmasked) => void }) {
  const reason = useAccessReason();
  const [groups, setGroups] = useState<string[]>([]);
  const m = useMutation({ mutationFn: () => unmaskMember(memberNo, groups, reason!), onSuccess: (u) => { onDone(u); onClose(); } });
  return (
    <Dialog title="개인정보 가림 해제" open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={groups.length > 0 && reasonReady(reason)} okText="가림 해제" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>고른 항목만 원문을 보입니다. 열람 사유 "{reason ? label(ACCESS_REASON, reason.code) : "없음"}"로 개인정보 접속 기록(가림 해제)에 남고, 쪽을 떠나면 다시 가려집니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>볼 항목</legend>
          <div className={styles.checkList}>
            {GROUPS.map(([g, n]) => (
              <label key={g} className={form.check}>
                <input type="checkbox" checked={groups.includes(g)} onChange={(e) => setGroups((s) => (e.target.checked ? [...s, g] : s.filter((x) => x !== g)))} />
                {n}
              </label>
            ))}
          </div>
        </fieldset>
      </form>
    </Dialog>
  );
}

const day = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

/** 수동 등급 지정·연장·바꾸기 (회원 C-302·C-303, IM-673~IM-675 A): 정상 회원, 원래 등급보다 높은 등급, 만료일 내일 ~ 1년, 사유 1~140자.
 *  회원번호를 넣어 지금 상태를 읽고(이름·연락처 없음) 그 값(seen)으로 저장. 다르면 409 → 다시 읽음 */
export function ManualGradeDialog({ start, onClose, onDone }: { start?: GradeState; onClose: () => void; onDone: (t: string) => void }) {
  const qc = useQueryClient();
  const grades = useQuery({ queryKey: ["memberGrades"], queryFn: fetchGrades, staleTime: 300_000 });
  const [no, setNo] = useState(start?.memberNo ?? "");
  const [state, setState] = useState<GradeState | undefined>(start);
  const [grade, setGrade] = useState(start?.manualGradeYn === "Y" ? start.gradeCd : "");
  const [endDt, setEndDt] = useState(start?.manualGradeEndDt ?? "");
  const [reason, setReason] = useState(start?.manualGradeReasonDesc ?? "");
  const [limits] = useState(() => { const t = new Date(); return { min: day(new Date(t.getTime() + 864e5)), max: day(new Date(t.getFullYear() + 1, t.getMonth(), t.getDate())) }; });
  const find = useMutation({ mutationFn: () => fetchGradeState(no.trim().toUpperCase()), onSuccess: (s) => { setState(s); setGrade(s.manualGradeYn === "Y" ? s.gradeCd : ""); } });
  const order = new Map((grades.data ?? []).map((g) => [g.gradeCd, g.gradeOrderSn]));
  const base = state?.baseGradeCd ? order.get(state.baseGradeCd) ?? -1 : -1;
  const higher = [...new Map((grades.data ?? []).filter((g) => g.gradeOrderSn > base).map((g) => [g.gradeCd, `${g.gradeNm} (${g.gradeCd})`])).entries()];
  const m = useMutation({
    mutationFn: () => assignManualGrade(state!, grade, endDt, reason.trim()),
    onSettled: () => { void qc.invalidateQueries({ queryKey: ["manualGrades"] }); void qc.invalidateQueries({ queryKey: ["member"] }); },
    onSuccess: () => onDone(`${state!.memberNo}에 ${grade} 등급을 ${endDt}까지 지정했습니다.`),
    onError: (e) => { if (isApiError(e) && e.code === "MEMBER_GRADE_CHANGED") find.mutate(); },
  });
  const ok = !!state && state.memberStatusCd === "ACTIVE" && !!grade && !!endDt && reason.trim().length > 0;
  return (
    <Dialog title={state?.manualGradeYn === "Y" ? "수동 등급 연장·바꾸기" : "수동 등급 지정"} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={ok} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {!start && (
          <div className={styles.zip}>
            <label className={form.field}><span>회원번호</span><input className={form.control} value={no} onChange={(e) => setNo(e.target.value)} placeholder="M0000000000" /></label>
            <button type="button" className={styles.cancel} disabled={no.trim().length < 5 || find.isPending} onClick={() => find.mutate()}>찾기</button>
          </div>
        )}
        {find.error && <p className={form.alert} role="alert">{errorText(find.error)}</p>}
        {state && (
          <>
            <p className={form.notice}>
              {state.memberNo} · 지금 {state.gradeCd}{state.manualGradeYn === "Y" ? ` (수동, ${state.manualGradeEndDt}까지)` : ""} · 원래 등급 {state.baseGradeCd ?? "-"}
              {state.memberStatusCd !== "ACTIVE" && " · 정상 회원이 아니라 지정할 수 없습니다"}
            </p>
            <SelectField label="등급 (원래 등급보다 높은 것만)" value={grade} onChange={setGrade} list={higher} empty="고르세요" />
            <label className={form.field}><span>만료일 (내일 ~ 1년 뒤)</span>
              <input type="date" className={form.control} min={limits.min} max={limits.max} value={endDt} onChange={(e) => setEndDt(e.target.value)} /></label>
            <MemoField label="사유 (필수, 140자)" value={reason} onChange={setReason} maxLength={140} />
            <p className={form.small}>만료일 다음 날 00:10 배치가 원래 등급으로 되돌립니다. 저장하면 등급 변경 이력과 작업 로그가 남습니다.</p>
          </>
        )}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}{isApiError(m.error) && m.error.code === "MEMBER_GRADE_CHANGED" ? " 최신 상태를 다시 읽었습니다." : ""}</p>}
      </form>
    </Dialog>
  );
}

/** 수동 등급 끝내기 (IM-675 A): 바로 원래 등급으로, 사유 필수 */
export function EndGradeDialog({ state, onClose, onDone }: { state: GradeState; onClose: () => void; onDone: (t: string) => void }) {
  const qc = useQueryClient();
  const [reason, setReason] = useState("");
  const m = useMutation({
    mutationFn: () => endManualGrade(state, reason.trim()),
    onSettled: () => { void qc.invalidateQueries({ queryKey: ["manualGrades"] }); void qc.invalidateQueries({ queryKey: ["member"] }); },
    onSuccess: () => onDone(`${state.memberNo}의 수동 등급을 끝내고 ${state.baseGradeCd ?? "원래 등급"}으로 되돌렸습니다.`),
  });
  return (
    <Dialog title={`${state.memberNo} 수동 등급 끝내기`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={reason.trim() !== ""} okText="끝내기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>지금 {state.gradeCd} ({state.manualGradeEndDt}까지) → 원래 등급 {state.baseGradeCd ?? "-"}로 바로 바뀝니다.</p>
        <MemoField label="사유 (필수, 140자)" value={reason} onChange={setReason} maxLength={140} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
