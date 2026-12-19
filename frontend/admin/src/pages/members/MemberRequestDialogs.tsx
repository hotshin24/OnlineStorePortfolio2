import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { fetchRequestOptions, logoutAll, refuseAds, requestWithdrawal, setTestAccount, type Verification } from "../../lib/members";
import { shortDateTime } from "../../lib/format";
import { CONSENT_ITEM, label, WITHDRAWAL_REASON } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 회원 상세의 고객 요청 대신 처리 창 4개 (API IM-882~IM-885, 화면 IM-901 A). 본인 확인 방법과 메모는 셋이 같이 씀.
// 저장 뒤 회원 상세를 다시 읽고 결과 문구를 쪽 위에 보인다(onDone). 4xx는 창 안에 서버 문구.
const FORM = "member-request-form";

function useDone(onDone: (t: string) => void, onClose: () => void) {
  const qc = useQueryClient();
  return (t: string) => { void qc.invalidateQueries({ queryKey: ["member"] }); onDone(t); onClose(); };
}

function VerificationFields({ value, onChange }: { value: Verification; onChange: (v: Verification) => void }) {
  const opts = useQuery({ queryKey: ["memberRequestOptions"], queryFn: fetchRequestOptions, staleTime: 300_000 });
  const list = Object.entries(opts.data?.verificationMethods ?? {});
  return (
    <fieldset className={form.fieldset}>
      <legend className={form.legend}>본인 확인</legend>
      <SelectField label="확인 방법" value={value.method} onChange={(method) => onChange({ ...value, method })} list={list} empty="고르세요" />
      <MemoField label="확인 메모 (1~200자, 이름·연락처는 적지 마세요)" value={value.note} onChange={(note) => onChange({ ...value, note })} maxLength={200} />
    </fieldset>
  );
}

const verified = (v: Verification) => v.method !== "" && v.note.trim() !== "";
const empty: Verification = { method: "", note: "" };

type Props = { memberNo: string; onClose: () => void; onDone: (t: string) => void };

export function LogoutAllDialog({ memberNo, deviceCnt, onClose, onDone }: Props & { deviceCnt: number }) {
  const [v, setV] = useState(empty);
  const done = useDone(onDone, onClose);
  const m = useMutation({
    mutationFn: () => logoutAll(memberNo, { ...v, note: v.note.trim() }),
    onSuccess: (r) => done(r.loggedOut ? `${memberNo} 회원을 모든 기기에서 로그아웃했습니다. 열려 있던 화면도 바로 끊깁니다.` : `${memberNo} 회원은 로그인된 기기가 없었습니다. 작업 로그만 남겼습니다.`),
  });
  return (
    <Dialog title="모든 기기 로그아웃" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={verified(v)} okText="로그아웃" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>살아 있는 기기 {deviceCnt}대의 로그인을 모두 끊습니다. 회원은 다시 로그인하면 됩니다.</p>
        <VerificationFields value={v} onChange={setV} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function WithdrawalDialog({ memberNo, onClose, onDone }: Props) {
  const [v, setV] = useState(empty);
  const [reason, setReason] = useState("");
  const [desc, setDesc] = useState("");
  const done = useDone(onDone, onClose);
  const m = useMutation({
    mutationFn: () => requestWithdrawal(memberNo, { ...v, note: v.note.trim() }, reason || null, reason === "OTHER" ? desc.trim() : null),
    onSuccess: (r) => done(`${memberNo} 회원의 탈퇴를 접수했습니다. ${shortDateTime(r.scheduledAt)} 확정 예정이고, 철회는 회원이 직접 합니다.`),
  });
  const ok = verified(v) && (reason !== "OTHER" || desc.trim() !== "");
  return (
    <Dialog title="탈퇴 대리 접수" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="탈퇴 접수" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>정상 회원만 받습니다. 접수하면 탈퇴 유예가 시작되고, 끝나지 않은 거래가 있으면 배치가 확정을 미룹니다.</p>
        <VerificationFields value={v} onChange={setV} />
        <SelectField label="탈퇴 사유 (선택)" value={reason} onChange={setReason} list={WITHDRAWAL_REASON} empty="고르지 않음" />
        {reason === "OTHER" && <MemoField label="기타 내용 (167자)" value={desc} onChange={setDesc} maxLength={167} />}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function AdRefusalDialog({ memberNo, agreed, onClose, onDone }: Props & { agreed: string[] }) {
  const opts = useQuery({ queryKey: ["memberRequestOptions"], queryFn: fetchRequestOptions, staleTime: 300_000 });
  const items = (opts.data?.adItems ?? []).filter((i) => agreed.includes(i));
  const [v, setV] = useState(empty);
  const [chosen, setChosen] = useState<string[] | null>(null);
  const picked = chosen ?? items;
  const done = useDone(onDone, onClose);
  const m = useMutation({
    mutationFn: () => refuseAds(memberNo, { ...v, note: v.note.trim() }, picked),
    onSuccess: (r) => done(r.changedItems.length === 0 ? "이미 거부된 항목이라 바뀐 것이 없습니다."
      : `광고 수신을 거부했습니다: ${r.changedItems.map((c) => label(CONSENT_ITEM, c)).join(", ")}. 처리 결과 통지가 회원에게 나갑니다.`),
  });
  return (
    <Dialog title="광고 수신 대리 거부" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={verified(v) && picked.length > 0} okText="거부" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>관리자는 거부만 대신합니다. 다시 동의하는 것은 회원이 직접 합니다.</p>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>거부할 항목 (지금 동의한 것)</legend>
          <div className={styles.checkList}>
            {items.map((i) => (
              <label key={i} className={form.check}>
                <input type="checkbox" checked={picked.includes(i)} onChange={(e) => setChosen(e.target.checked ? [...picked, i] : picked.filter((x) => x !== i))} />
                {label(CONSENT_ITEM, i)}
              </label>
            ))}
          </div>
        </fieldset>
        <VerificationFields value={v} onChange={setV} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

export function TestAccountDialog({ memberNo, current, onClose, onDone }: Props & { current: boolean }) {
  const [reason, setReason] = useState("");
  const done = useDone(onDone, onClose);
  const m = useMutation({
    mutationFn: () => setTestAccount(memberNo, !current, reason.trim()),
    onSuccess: (r) => done(!r.changed ? "이미 그 상태라 바뀐 것이 없습니다." : r.testAccount ? `${memberNo} 회원을 테스트 계정으로 지정했습니다.` : `${memberNo} 회원의 테스트 계정을 해제했습니다.`),
  });
  return (
    <Dialog title={current ? "테스트 계정 해제" : "테스트 계정 지정"} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={reason.trim() !== ""} okText={current ? "해제" : "지정"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>테스트 계정은 가입·매출 통계에서 빠집니다. 지난 주문은 주문할 때 값 그대로입니다.</p>
        <MemoField label="사유 (1~200자)" value={reason} onChange={setReason} maxLength={200} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
