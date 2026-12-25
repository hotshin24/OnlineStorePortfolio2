import { useState } from "react";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { COUPON_GRANT_RESULT, DISCOUNT_APPROVAL_TRIGGER, DISCOUNT_REJECTION_REASON, DISCOUNT_STOP_REASON, label } from "../../config/codes";
import { approvePolicy, benefitText, changedLabels, changePolicy, costText, formOf, grantCoupon, rejectPolicy, revokeRequest, runningInputOf, stopPolicy, useDiscountAction, type Approval, type Granted, type PolicyDetail, type PolicyForm } from "../../lib/discounts";
import { num, shortDateTime } from "../../lib/format";
import { TargetEditor } from "./TargetEditor";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 할인·쿠폰 처리 창 (22번, 태그 트리 05 3-8). 행 버전은 늘 지금 읽은 정책의 것을 보낸다.
type Props = { d: PolicyDetail; onClose: () => void; onDone: (text: string) => void };
const MAX = 334;

/** 승인·반려. 반려는 사유와 설명이 모두 필수 (PM-187 B) */
export function DecideDialog({ d, pending, reject, onClose, onDone }: Props & { pending: Approval; reject: boolean }) {
  const p = d.policy;
  const [reason, setReason] = useState("");
  const [comment, setComment] = useState("");
  const m = useDiscountAction(
    () => (reject ? rejectPolicy(p.discountPolicyNo, p.rowVer, reason, comment) : approvePolicy(p.discountPolicyNo, p.rowVer, comment)),
    () => onDone(reject ? "반려했습니다." : "승인했습니다. 발급 시작 일시에 시작합니다."),
  );
  return (
    <FormDialog id="discount-decide" title={reject ? "결재 반려" : "결재 승인"} okText={reject ? "반려" : "승인"} ok={!reject || (reason !== "" && comment.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <InfoList rows={[
        ["정책", `${p.discountPolicyNo} ${p.managementNm}`], ["혜택", benefitText(p)], ["발급 기간", `${shortDateTime(p.policyStartAt)} ~ ${shortDateTime(p.policyEndAt)}`],
        ["결재 까닭", label(DISCOUNT_APPROVAL_TRIGGER, pending.approvalTriggerCd)], ["최대 할인 비용", costText(pending.maxDiscountCostAmt, pending.discountCostBasisCd)],
      ]} />
      {reject && <SelectField label="반려 사유 (필수)" value={reason} onChange={setReason} list={DISCOUNT_REJECTION_REASON} empty="고르세요" />}
      <MemoField label={reject ? "설명 (필수)" : "의견"} value={comment} onChange={setComment} maxLength={MAX} />
    </FormDialog>
  );
}

export function RevokeRequestDialog({ d, onClose, onDone }: Props) {
  const m = useDiscountAction(() => revokeRequest(d.policy.discountPolicyNo, d.policy.rowVer), () => onDone("결재 요청을 거뒀습니다. 고친 뒤 다시 올릴 수 있습니다."));
  return (
    <FormDialog id="discount-revoke" title="결재 요청 거두기" okText="거두기" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>결재를 멈춥니다. 내용을 고쳐 저장하면 다시 결재를 올립니다.</p>
    </FormDialog>
  );
}

/** 중지. 이미 준 쿠폰까지 거두는 것은 되돌릴 수 없어 정책 번호를 따라 써야 한다. 거두다 끊긴 정책이면 이어서 거둔다 */
export function StopDialog({ d, onClose, onDone }: Props) {
  const p = d.policy;
  const resume = p.useYn !== "Y";
  const [reason, setReason] = useState(p.stopReasonCd ?? "");
  const [detail, setDetail] = useState(p.stopDetailDesc ?? "");
  const [revoke, setRevoke] = useState(resume);
  const [typed, setTyped] = useState("");
  const m = useDiscountAction(
    () => stopPolicy(p.discountPolicyNo, { rowVer: p.rowVer, reasonCd: reason, detail: detail.trim() || null, revokeIssued: revoke }),
    (r) => onDone(revoke ? `중지했습니다. 쿠폰 ${num(r.revokedCnt)}장을 거뒀습니다.` : "중지했습니다. 이미 준 쿠폰은 기한까지 쓸 수 있습니다."),
  );
  const ok = reason !== "" && (reason !== "OTHER" || detail.trim() !== "") && (!revoke || typed.trim() === p.discountPolicyNo);
  return (
    <FormDialog id="discount-stop" title={resume ? "남은 쿠폰 거두기" : "사용 중지"} okText={revoke ? "중지하고 거두기" : "중지"} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{resume ? "이미 중지한 정책입니다. 거두다 남은 쿠폰을 이어서 거둡니다." : "새 발급을 멈춥니다. 중지한 정책은 다시 켤 수 없습니다. 결제 중인 주문의 쿠폰은 그대로 쓰입니다."}</p>
      {!resume && (
        <>
          <SelectField label="까닭 (필수)" value={reason} onChange={setReason} list={DISCOUNT_STOP_REASON} empty="고르세요" />
          <MemoField label={reason === "OTHER" ? "설명 (필수)" : "설명"} value={detail} onChange={setDetail} maxLength={MAX} />
          <label className={form.check}><input type="checkbox" checked={revoke} onChange={(e) => setRevoke(e.target.checked)} />이미 준 쿠폰도 거두기</label>
        </>
      )}
      {revoke && (
        <>
          <p className={form.alert}>고객이 가진 쿠폰 {num(d.availableCouponCnt)}장을 쓸 수 없게 됩니다. 되돌릴 수 없습니다.</p>
          <label className={form.field}>
            <span>확인을 위해 정책 번호 {p.discountPolicyNo}를 쓰세요</span>
            <input className={form.control} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
          </label>
        </>
      )}
    </FormDialog>
  );
}

/**
 * 시작한 할인 고치기 (PM-37 A, PM-169 A). 할인 내용과 회원 조건은 칸이 없다. 결재가 필요한 변경은 서버가 거절한다.
 * 모든 칸을 함께 보내므로, 여는 사이 남이 고쳤으면 달라진 칸을 보이고 확인을 받은 뒤에만 보낸다.
 */
export function ChangeDialog({ d, onClose, onDone }: Props) {
  const p = d.policy;
  const [seen, setSeen] = useState(d);
  const [f, setF] = useState<PolicyForm>(() => formOf(d));
  const [withTargets, setWithTargets] = useState(false);
  const m = useDiscountAction(() => changePolicy(p.discountPolicyNo, seen.policy.rowVer, runningInputOf(f, withTargets)), () => onDone("고쳤습니다. 고객에게 바로 적용됩니다."));
  const set = (k: keyof PolicyForm) => (v: string) => setF({ ...f, [k]: v });
  const line = (k: "managementNm" | "customerDisplayNm" | "maxIssueQty" | "budgetAmt", text: string, maxLength: number) => (
    <label className={form.field}><span>{text}</span><input className={form.control} value={f[k]} maxLength={maxLength} onChange={(e) => set(k)(e.target.value)} autoComplete="off" inputMode={k === "maxIssueQty" || k === "budgetAmt" ? "numeric" : undefined} /></label>
  );
  const stale = seen.policy.rowVer !== p.rowVer;
  const diff = stale ? changedLabels(formOf(seen), formOf(d)) : [];
  const whole = (v: string) => /^[\d,]+$/.test(v.trim());
  const ok = !stale && f.managementNm.trim() !== "" && f.customerDisplayNm.trim() !== "" && f.endAt !== "" && (p.maxIssueQty === null || whole(f.maxIssueQty)) && (p.budgetAmt === null || whole(f.budgetAmt));
  return (
    <FormDialog id="discount-change" title="시작한 할인 고치기" okText="고치기" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>할인 내용과 회원 조건은 바꿀 수 없습니다. 결재가 필요한 변경이면 저장되지 않습니다.</p>
      {stale && (
        <div className={form.alert} role="alert">
          <p>다른 관리자가 먼저 고쳤습니다. {diff.length > 0 ? `달라진 칸: ${diff.join(", ")}.` : "이 창의 칸은 달라지지 않았습니다."}</p>
          <button type="button" className={styles.toolSmall} onClick={() => setSeen(d)}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>
        </div>
      )}
      {line("managementNm", "관리 이름 (필수)", 100)}
      {line("customerDisplayNm", "고객 표시 이름 (필수)", 50)}
      <MemoField label="유의 사항" value={f.noticeDesc} onChange={set("noticeDesc")} maxLength={667} />
      <label className={form.field}><span>발급 종료 (필수)</span><input type="datetime-local" className={form.control} value={f.endAt} onChange={(e) => set("endAt")(e.target.value)} /></label>
      {p.maxIssueQty !== null && line("maxIssueQty", `총 발급 수 (필수, 지금 ${num(p.maxIssueQty)}에서 늘리기만 됨)`, 13)}
      {p.budgetAmt !== null && line("budgetAmt", "예산 (필수)", 20)}
      <label className={form.check}><input type="checkbox" checked={withTargets} onChange={(e) => { setWithTargets(e.target.checked); if (!e.target.checked) setF({ ...f, targets: formOf(d).targets }); }} />대상 상품도 고치기</label>
      {withTargets && <TargetEditor value={f.targets} onChange={(targets) => setF({ ...f, targets })} />}
    </FormDialog>
  );
}

/** 지급. 요청 키는 창을 열 때 만들어, 끊긴 뒤 다시 보내도 같은 회원에게 두 번 주지 않는다 */
export function GrantDialog({ d, onClose, onDone }: Props) {
  const p = d.policy;
  const [key] = useState(() => crypto.randomUUID());
  const [text, setText] = useState("");
  const [reason, setReason] = useState("");
  const [result, setResult] = useState<Granted[] | null>(null);
  const nos = [...new Set(text.split(/[\s,]+/).filter(Boolean))];
  const m = useDiscountAction(() => grantCoupon(p.discountPolicyNo, { requestKey: key, memberNos: nos, reason: reason.trim() }), setResult);
  const issued = result?.filter((r) => r.resultCd === "ISSUED" || r.resultCd === "ALREADY_ISSUED").length ?? 0;
  const close = () => (result ? onDone(`쿠폰을 ${num(issued)}명에게 지급했습니다.${issued < result.length ? ` ${num(result.length - issued)}명은 받지 못했습니다.` : ""}`) : onClose());
  return (
    <FormDialog id="discount-grant" title="쿠폰 지급" okText={result ? "닫기" : `${num(nos.length)}명에게 지급`} ok={result !== null || (nos.length > 0 && nos.length <= 100 && reason.trim() !== "")} busy={m.isPending} error={m.error} onClose={close} onSubmit={() => (result ? close() : m.mutate(undefined))}>
      {result ? (
        <div className={table.wrap} tabIndex={0} role="region" aria-label="지급 결과">
          <table className={table.table}>
            <thead><tr><th>회원번호</th><th>결과</th></tr></thead>
            <tbody>{result.map((r) => <tr key={r.memberNo}><td className={table.nowrap}>{r.memberNo}</td><td>{label(COUPON_GRANT_RESULT, r.resultCd)}</td></tr>)}</tbody>
          </table>
        </div>
      ) : (
        <>
          <p className={styles.lead}>{p.customerDisplayNm}을(를) 회원마다 한 장씩 줍니다. 회원 조건과 한도는 고객이 스스로 받을 때와 같습니다.</p>
          <label className={form.field}>
            <span>회원번호 (한 줄에 하나, 100명까지)</span>
            <textarea className={form.control} rows={5} value={text} onChange={(e) => setText(e.target.value)} />
          </label>
          {nos.length > 100 && <p className={form.alert} role="alert">한 번에 100명까지 줄 수 있습니다. 지금 {num(nos.length)}명입니다.</p>}
          <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={167} />
        </>
      )}
    </FormDialog>
  );
}
